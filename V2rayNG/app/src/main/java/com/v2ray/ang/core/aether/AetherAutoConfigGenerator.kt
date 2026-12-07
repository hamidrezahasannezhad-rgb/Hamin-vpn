package com.v2ray.ang.core.aether

import com.v2ray.ang.core.AetherAutoConfig
import com.v2ray.ang.core.AetherAutoConfigAttempt
import com.v2ray.ang.core.AetherAutoConfigFailure
import com.v2ray.ang.core.AetherAutoConfigSource
import com.v2ray.ang.core.AetherScanResult
import com.v2ray.ang.dto.entities.ProfileItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * HAMIN Aether Lab: how far one combination got. Each stage is its own claim and is never inferred from another:
 * a found endpoint is not a working config, a validated config is not a connection, a connection is not internet
 * access, and internet access is not a measured speed.
 */
enum class AetherLabStage {
    /** The core's scan named an endpoint (handshake; plus a data check in verified/ironclad modes). */
    ENDPOINT_FOUND,

    /** A profile was made of it ([AetherAutoConfig.resultProfile] accepted the result). */
    CONFIG_GENERATED,

    /** The profile passes the Aether editor's checks (AetherFmt.normalize). */
    CONFIG_VALIDATED,

    /** A tunnel of the profile came up (its SOCKS listener answered). */
    CONNECTED,

    /** A request went through that tunnel and was answered. */
    INTERNET_VERIFIED,

    /** Its latency was measured ([AetherLiveCheck.latencyMs]). */
    BENCHMARKED,
}

/** HAMIN Aether Lab: what a live check of a profile showed, stage by stage; see [AetherLiveVerifier]. */
data class AetherLiveCheck(
    val connected: Boolean,
    val internetVerified: Boolean,
    val latencyMs: Long? = null,
    /** Why it could not be checked at all (for example beside a live session, which holds the core's port), or what failed. */
    val detail: String? = null,
    /** True when it was not checked (not a failure of the profile). */
    val skipped: Boolean = false,
)

/** HAMIN Aether Lab: checks a profile through a real tunnel. Android: see vm/AetherLabRepository.kt (uncompiled). */
interface AetherLiveVerifier {
    suspend fun check(profile: ProfileItem): AetherLiveCheck
}

/** HAMIN Aether Lab: the user's limits on a run. */
data class AetherLabLimits(
    /** The whole run, all combinations; the run stops when it is spent. */
    val maxDurationMs: Long = 15 * 60_000L,
    /** One combination's scan; never more than what is left of [maxDurationMs]. */
    val attemptTimeoutMs: Long = 3 * 60_000L,
    /** How many combinations (candidates) of the plan are tried at most; the rest are reported as not tried. */
    val maxCandidates: Int = AetherAutoConfig.MAX_ATTEMPTS,
    /** Stop once this many profiles were saved; 1 is "stop after the first success". 0 means no such stop. */
    val stopAfterSuccesses: Int = 0,
    /** The stage a combination must reach to be saved; above [AetherLabStage.CONFIG_VALIDATED] needs a verifier. */
    val saveAt: AetherLabStage = AetherLabStage.CONFIG_VALIDATED,
    /** Whether to run the live check (needs a verifier); forced on when [saveAt] needs it. */
    val liveCheck: Boolean = false,
) {
    fun problem(): String? = when {
        maxDurationMs <= 0 -> "maxDurationMs must be positive"
        attemptTimeoutMs <= 0 -> "attemptTimeoutMs must be positive"
        maxCandidates !in 1..AetherAutoConfig.MAX_ATTEMPTS -> "maxCandidates must be 1..${AetherAutoConfig.MAX_ATTEMPTS}"
        stopAfterSuccesses < 0 -> "stopAfterSuccesses must not be negative"
        saveAt < AetherLabStage.CONFIG_VALIDATED -> "nothing is saved before it is validated"
        else -> null
    }
}

/** HAMIN Aether Lab: the record of one combination. */
data class AetherLabAttemptReport(
    val index: Int,
    val attempt: AetherAutoConfigAttempt,
    val reached: List<AetherLabStage>,
    val failure: AetherAutoConfigFailure? = null,
    /** The stage that failed: the one after the last of [reached]. */
    val failedAt: AetherLabStage? = null,
    /** Redacted. */
    val detail: String? = null,
    val savedGuid: String? = null,
    val latencyMs: Long? = null,
    val scanResult: AetherScanResult? = null,
) {
    val highest: AetherLabStage? get() = reached.lastOrNull()
}

sealed interface AetherLabEvent {
    data class Started(val total: Int, val notTried: Int) : AetherLabEvent
    data class Trying(val index: Int, val total: Int, val attempt: AetherAutoConfigAttempt) : AetherLabEvent
    data class Output(val index: Int, val line: String) : AetherLabEvent
    data class Reached(val index: Int, val stage: AetherLabStage) : AetherLabEvent
    data class Saved(val index: Int, val guid: String) : AetherLabEvent
    data class Done(val report: AetherLabAttemptReport) : AetherLabEvent
}

sealed interface AetherLabOutcome {
    data class Refused(val reason: Reason, val detail: String? = null) : AetherLabOutcome

    /** [stoppedBy]: why the run ended before the plan did, or null when every allowed combination was tried. */
    data class Finished(val reports: List<AetherLabAttemptReport>, val saved: List<String>, val notTried: Int, val stoppedBy: StopReason?) : AetherLabOutcome

    enum class Reason { CORE_MISSING, INVALID_BASE, INVALID_PLAN, INVALID_LIMITS, NO_VERIFIER, SESSION_WOULD_BE_DISTURBED }
    enum class StopReason { ENOUGH_SUCCESSES, RUN_TIMEOUT, SESSION_STARTED }
}

/**
 * HAMIN Aether Lab: the auto-configuration generator. It builds on [AetherAutoConfig] (plan, candidate, result
 * profile, unique remarks) and [AetherAutoConfigSource] (scan, editor checks, add-only storage) and adds what the first
 * runner ([com.v2ray.ang.core.AetherAutoConfigRunner], kept unchanged) does not: distinct stages up to a live check,
 * a whole-run time limit, a candidate limit, stop after N successes, and a report per combination. Cancelling the
 * calling coroutine cancels the scan in flight and saves nothing more. Profiles are only ever added.
 */
class AetherAutoConfigGenerator(
    private val source: AetherAutoConfigSource,
    private val verifier: AetherLiveVerifier? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun run(
        base: ProfileItem,
        plan: AetherAutoConfig.Plan,
        limits: AetherLabLimits,
        pinEndpoint: Boolean,
        subscriptionId: String = "",
        remarksPrefix: String = AetherAutoConfig.DEFAULT_REMARKS_PREFIX,
        onEvent: (AetherLabEvent) -> Unit = {},
    ): AetherLabOutcome {
        limits.problem()?.let { return AetherLabOutcome.Refused(AetherLabOutcome.Reason.INVALID_LIMITS, it) }
        val live = limits.liveCheck || limits.saveAt > AetherLabStage.CONFIG_VALIDATED
        if (live && verifier == null) return AetherLabOutcome.Refused(AetherLabOutcome.Reason.NO_VERIFIER)
        if (AetherAutoConfig.baseProblem(base) != null) return AetherLabOutcome.Refused(AetherLabOutcome.Reason.INVALID_BASE)
        val all = (plan as? AetherAutoConfig.Plan.Ready)?.attempts?.takeIf { it.isNotEmpty() }
            ?: return AetherLabOutcome.Refused(AetherLabOutcome.Reason.INVALID_PLAN)
        val attempts = all.take(limits.maxCandidates)
        val notTried = all.size - attempts.size
        if (!source.isCoreAvailable()) return AetherLabOutcome.Refused(AetherLabOutcome.Reason.CORE_MISSING)
        if (attempts.map { it.protocol }.distinct().any { source.scanDisturbsSession(it) }) {
            return AetherLabOutcome.Refused(AetherLabOutcome.Reason.SESSION_WOULD_BE_DISTURBED)
        }

        val deadline = clock() + limits.maxDurationMs
        val taken = source.takenRemarks().toMutableSet()
        val reports = mutableListOf<AetherLabAttemptReport>()
        val saved = mutableListOf<String>()
        onEvent(AetherLabEvent.Started(attempts.size, notTried))

        for ((i, attempt) in attempts.withIndex()) {
            val index = i + 1
            val left = deadline - clock()
            if (left <= 0) return finish(reports, saved, notTried + attempts.size - i, AetherLabOutcome.StopReason.RUN_TIMEOUT)
            if (source.scanDisturbsSession(attempt.protocol)) {
                return finish(reports, saved, notTried + attempts.size - i, AetherLabOutcome.StopReason.SESSION_STARTED)
            }
            onEvent(AetherLabEvent.Trying(index, attempts.size, attempt))
            val report = tryOne(index, attempt, base, limits, live, minOf(limits.attemptTimeoutMs, left), pinEndpoint, subscriptionId, remarksPrefix, taken, onEvent)
            reports += report
            report.savedGuid?.let { saved += it }
            onEvent(AetherLabEvent.Done(report))
            if (limits.stopAfterSuccesses > 0 && saved.size >= limits.stopAfterSuccesses) {
                return finish(reports, saved, notTried + attempts.size - index, AetherLabOutcome.StopReason.ENOUGH_SUCCESSES)
            }
        }
        return finish(reports, saved, notTried, null)
    }

    private fun finish(reports: List<AetherLabAttemptReport>, saved: List<String>, notTried: Int, stop: AetherLabOutcome.StopReason?) =
        AetherLabOutcome.Finished(reports.toList(), saved.toList(), notTried, stop)

    private suspend fun tryOne(
        index: Int,
        attempt: AetherAutoConfigAttempt,
        base: ProfileItem,
        limits: AetherLabLimits,
        live: Boolean,
        timeoutMs: Long,
        pinEndpoint: Boolean,
        subscriptionId: String,
        remarksPrefix: String,
        taken: MutableSet<String>,
        onEvent: (AetherLabEvent) -> Unit,
    ): AetherLabAttemptReport {
        val reached = mutableListOf<AetherLabStage>()
        fun reach(stage: AetherLabStage) {
            reached += stage
            onEvent(AetherLabEvent.Reached(index, stage))
        }

        fun fail(failure: AetherAutoConfigFailure, detail: String?, result: AetherScanResult? = null, latency: Long? = null) =
            AetherLabAttemptReport(
                index, attempt, reached.toList(), failure,
                failedAt = AetherLabStage.entries.getOrNull(reached.size), detail = AetherRedactor.redact(detail),
                latencyMs = latency, scanResult = result,
            )

        val candidate = AetherAutoConfig.candidate(base, attempt)
        val scanned: ScanAnswer? = try {
            withTimeoutOrNull(timeoutMs) { ScanAnswer(source.scan(candidate) { onEvent(AetherLabEvent.Output(index, AetherRedactor.redact(it)!!)) }) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(AetherAutoConfigFailure.ERROR, e.message ?: e.javaClass.simpleName)
        }
        val result = when {
            scanned == null -> return fail(AetherAutoConfigFailure.TIMED_OUT, "no endpoint within ${timeoutMs / 1000}s")
            scanned.result == null -> return fail(AetherAutoConfigFailure.NOT_FOUND, null)
            else -> scanned.result
        }
        reach(AetherLabStage.ENDPOINT_FOUND)

        val remarks = AetherAutoConfig.uniqueRemarks(attempt, taken, remarksPrefix)
        val profile = AetherAutoConfig.resultProfile(candidate, result, pinEndpoint, remarks, subscriptionId, clock())
            ?: return fail(AetherAutoConfigFailure.INVALID_RESULT, result.endpoint.toString(), result)
        reach(AetherLabStage.CONFIG_GENERATED)

        source.problemOf(profile)?.let { return fail(AetherAutoConfigFailure.INVALID_PROFILE, it, result) }
        reach(AetherLabStage.CONFIG_VALIDATED)

        var latency: Long? = null
        var liveDetail: String? = null
        if (live) {
            // A pinned profile is checked as saved; an automatic one has no endpoint, so it is checked on the found one.
            val checked = if (pinEndpoint) profile else profile.copy(server = result.endpoint.host, serverPort = result.endpoint.port.toString())
            val check = try {
                withTimeout(LIVE_CHECK_TIMEOUT_MS) { verifier!!.check(checked) }
            } catch (e: TimeoutCancellationException) {
                AetherLiveCheck(connected = false, internetVerified = false, detail = "live check timed out")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AetherLiveCheck(connected = false, internetVerified = false, detail = e.message ?: e.javaClass.simpleName)
            }
            liveDetail = check.detail
            if (check.connected) reach(AetherLabStage.CONNECTED)
            if (check.connected && check.internetVerified) reach(AetherLabStage.INTERNET_VERIFIED)
            if (check.connected && check.internetVerified && check.latencyMs != null && check.latencyMs > 0) {
                latency = check.latencyMs
                reach(AetherLabStage.BENCHMARKED)
            }
            if (reached.last() < limits.saveAt) {
                val why = if (check.skipped) "not checked: ${check.detail}" else check.detail ?: "did not reach ${limits.saveAt}"
                return fail(AetherAutoConfigFailure.ERROR, why, result, latency)
            }
        }

        val guid = try {
            source.addProfile(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(AetherAutoConfigFailure.ERROR, "save failed: ${e.message}", result, latency)
                .copy(failedAt = null)
        }
        taken += remarks
        onEvent(AetherLabEvent.Saved(index, guid))
        return AetherLabAttemptReport(index, attempt, reached.toList(), savedGuid = guid, latencyMs = latency, scanResult = result, detail = AetherRedactor.redact(liveDetail))
    }

    private class ScanAnswer(val result: AetherScanResult?)

    companion object {
        /** AetherDelayTester's whole budget is 12 s (TEST_BUDGET_MS); a little more for the tunnel to stop. */
        const val LIVE_CHECK_TIMEOUT_MS = 20_000L
    }
}
