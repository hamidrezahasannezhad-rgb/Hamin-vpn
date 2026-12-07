package com.v2ray.ang.core

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * HAMIN: what the Aether auto-configuration needs from the app: a scan, whether a scan would disturb a live session,
 * whether a profile passes the editor's checks, and storage that only ever adds profiles.
 * See [com.v2ray.ang.vm.AetherAutoConfigRepository] for the Android one.
 */
interface AetherAutoConfigSource {
    /** Whether the Aether core ships with this build. */
    suspend fun isCoreAvailable(): Boolean

    /** Whether a scan on [protocol]'s key would disturb a live Aether session (see AetherSession.disturbedByScanOf). */
    suspend fun scanDisturbsSession(protocol: AetherProtocol): Boolean

    /** One endpoint scan of [profile], see [AetherScanner.scan]; null when the core found none. */
    suspend fun scan(profile: ProfileItem, onOutput: (String) -> Unit): AetherScanResult?

    /** Why [profile] fails the Aether editor's checks (see AetherFmt.normalize), or null when it passes. */
    suspend fun problemOf(profile: ProfileItem): String?

    /** The remarks of every profile there is, so that no new name repeats one. */
    suspend fun takenRemarks(): Set<String>

    /** Stores [profile] as a NEW profile and returns its id; never replaces an existing one. */
    suspend fun addProfile(profile: ProfileItem): String
}

/** HAMIN: why one combination of an auto-configuration run gave no profile. */
enum class AetherAutoConfigFailure {
    /** The core ran and found no endpoint. */
    NOT_FOUND,

    /** The scan took longer than the run allows for one combination; its core was ended. */
    TIMED_OUT,

    /** The core named something the combination cannot use. */
    INVALID_RESULT,

    /** The profile the scan gave fails the editor's checks, so it was not saved. */
    INVALID_PROFILE,

    /** The scan or the save failed with an error. */
    ERROR,
}

/** HAMIN: what an auto-configuration run reports, in order. */
sealed interface AetherAutoConfigEvent {
    data class Started(val total: Int) : AetherAutoConfigEvent
    data class Trying(val index: Int, val total: Int, val attempt: AetherAutoConfigAttempt) : AetherAutoConfigEvent
    data class Saved(val index: Int, val attempt: AetherAutoConfigAttempt, val guid: String, val profile: ProfileItem) : AetherAutoConfigEvent
    data class Failed(val index: Int, val attempt: AetherAutoConfigAttempt, val failure: AetherAutoConfigFailure, val detail: String? = null) :
        AetherAutoConfigEvent

    /** A line the core wrote while it scanned [attempt], for a log view. */
    data class Output(val index: Int, val line: String) : AetherAutoConfigEvent
}

/** HAMIN: how a run ended. */
sealed interface AetherAutoConfigOutcome {
    /** Nothing was scanned: [reason] says why. */
    data class Refused(val reason: Reason) : AetherAutoConfigOutcome

    /** Every combination was tried, or the run stopped at the first success when asked to. */
    data class Done(val saved: List<String>, val failed: Int, val tried: Int) : AetherAutoConfigOutcome

    enum class Reason { CORE_MISSING, INVALID_BASE, INVALID_PLAN, SESSION_WOULD_BE_DISTURBED }
}

/**
 * HAMIN: runs an Aether auto-configuration: tries each combination of a plan one after another with an endpoint scan,
 * each bounded by [attemptTimeoutMs], and saves every one that finds an endpoint and passes the editor's checks as a
 * NEW profile. Nothing existing is changed. Cancelling the calling coroutine cancels the scan in flight, whose core
 * [AetherCoreManager.runUntil] ends, and lets the CancellationException through after nothing more is saved.
 *
 * The run refuses to start while a live Aether session uses a key one of its scans would use: a scan opens a second
 * tunnel on that key, which disturbs the session, the same rule the editor's Scan button follows. A session of
 * another protocol, or a non-Aether VPN session, does not stop it: the scan core is a child process of the app, and the
 * app's own package is left out of its VPN (CoreVpnService.configurePerAppProxy), so it dials WARP directly, through
 * the Aether exit-node of the app's Xray.
 */
class AetherAutoConfigRunner(
    private val source: AetherAutoConfigSource,
    private val attemptTimeoutMs: Long = DEFAULT_ATTEMPT_TIMEOUT_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun run(
        base: ProfileItem,
        plan: AetherAutoConfig.Plan,
        pinEndpoint: Boolean,
        stopAtFirst: Boolean,
        subscriptionId: String = "",
        remarksPrefix: String = AetherAutoConfig.DEFAULT_REMARKS_PREFIX,
        onEvent: (AetherAutoConfigEvent) -> Unit,
    ): AetherAutoConfigOutcome {
        if (AetherAutoConfig.baseProblem(base) != null) return AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.INVALID_BASE)
        val attempts = (plan as? AetherAutoConfig.Plan.Ready)?.attempts
            ?: return AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.INVALID_PLAN)
        if (attempts.isEmpty()) return AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.INVALID_PLAN)
        if (!source.isCoreAvailable()) return AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.CORE_MISSING)
        if (attempts.map { it.protocol }.distinct().any { source.scanDisturbsSession(it) }) {
            return AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.SESSION_WOULD_BE_DISTURBED)
        }

        val taken = source.takenRemarks().toMutableSet()
        val saved = mutableListOf<String>()
        var failed = 0
        var tried = 0
        onEvent(AetherAutoConfigEvent.Started(attempts.size))
        for ((i, attempt) in attempts.withIndex()) {
            val index = i + 1
            // A session may have started since the last combination; it is not to be disturbed either.
            if (source.scanDisturbsSession(attempt.protocol)) {
                return AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.SESSION_WOULD_BE_DISTURBED)
            }
            tried++
            onEvent(AetherAutoConfigEvent.Trying(index, attempts.size, attempt))
            val candidate = AetherAutoConfig.candidate(base, attempt)
            val scanned = try {
                withTimeoutOrNull(attemptTimeoutMs) {
                    ScanAnswer(source.scan(candidate) { line -> onEvent(AetherAutoConfigEvent.Output(index, line)) })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                onEvent(AetherAutoConfigEvent.Failed(index, attempt, AetherAutoConfigFailure.ERROR, e.message))
                continue
            }
            val result = when {
                scanned == null -> {
                    failed++
                    onEvent(AetherAutoConfigEvent.Failed(index, attempt, AetherAutoConfigFailure.TIMED_OUT))
                    continue
                }

                scanned.result == null -> {
                    failed++
                    onEvent(AetherAutoConfigEvent.Failed(index, attempt, AetherAutoConfigFailure.NOT_FOUND))
                    continue
                }

                else -> scanned.result
            }
            val remarks = AetherAutoConfig.uniqueRemarks(attempt, taken, remarksPrefix)
            val profile = AetherAutoConfig.resultProfile(candidate, result, pinEndpoint, remarks, subscriptionId, clock())
            if (profile == null) {
                failed++
                onEvent(AetherAutoConfigEvent.Failed(index, attempt, AetherAutoConfigFailure.INVALID_RESULT, result.endpoint.toString()))
                continue
            }
            val problem = source.problemOf(profile)
            if (problem != null) {
                failed++
                onEvent(AetherAutoConfigEvent.Failed(index, attempt, AetherAutoConfigFailure.INVALID_PROFILE, problem))
                continue
            }
            val guid = try {
                source.addProfile(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                onEvent(AetherAutoConfigEvent.Failed(index, attempt, AetherAutoConfigFailure.ERROR, e.message))
                continue
            }
            taken += remarks
            saved += guid
            onEvent(AetherAutoConfigEvent.Saved(index, attempt, guid, profile))
            if (stopAtFirst) break
        }
        return AetherAutoConfigOutcome.Done(saved.toList(), failed, tried)
    }

    /** A scan that ended within its time, with [result] null when it found nothing; null itself means it timed out. */
    private class ScanAnswer(val result: AetherScanResult?)

    companion object {
        /** How long one combination may scan: shorter than the 8 minutes of [AetherScanner], so that a plan ends in bounded time. */
        const val DEFAULT_ATTEMPT_TIMEOUT_MS = 3 * 60_000L
    }
}
