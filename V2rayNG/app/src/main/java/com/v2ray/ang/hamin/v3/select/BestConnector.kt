package com.v2ray.ang.hamin.v3.select

import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.hamin.v3.health.HealthThresholds
import kotlinx.coroutines.CancellationException

/** Side effects of a "connect best" run, owned by the caller (the view model). Every call is bounded by the caller. */
interface BestConnectActions {
    /** Runs one real-delay round over [guids] (bounded concurrency, per-profile timeout) and returns its request ID, or null on failure. */
    suspend fun testRealDelay(guids: List<String>): String?

    /** The candidates of the scope as they stand after the round (history includes the round's results). */
    suspend fun candidatesAfterTest(): List<SelectionCandidate>

    /** Selects [guid] and starts (or restarts) the connection; true when the core reported a successful start. */
    suspend fun connect(guid: String): Boolean

    /** One independent check through the running daemon. Only a response for this profile can verify it. */
    suspend fun verify(guid: String): ConnectionTestResult?

    /** Restore the original selection only if the caller still owns the last attempted profile. */
    suspend fun restorePrevious()

    fun onProgress(step: BestConnectStep) {}
}

sealed interface BestConnectStep {
    data class Testing(val count: Int) : BestConnectStep
    data class Connecting(val guid: String, val attempt: Int, val maxAttempts: Int) : BestConnectStep
    data class Verifying(val guid: String, val attempt: Int) : BestConnectStep
}

enum class BestConnectFailure {
    /** The scope had no profile to test. */
    EMPTY_SCOPE,

    /** The real-delay round did not run or was cut off. */
    TEST_FAILED,

    /** No profile passed the real-delay round. */
    NONE_REACHABLE,

    /** Every attempted profile failed to connect or failed the post-connect check. */
    ALL_ATTEMPTS_FAILED,
}

sealed interface BestConnectResult {
    data class Connected(val chosen: ScoredCandidate, val attempt: Int, val tried: List<String>) : BestConnectResult
    data class Failed(val reason: BestConnectFailure, val tried: List<String>) : BestConnectResult
}

/**
 * HAMIN "connect best" flow: plan a bounded test round over the scope, test with real delay, rank with
 * [BestServerSelector], then connect to the best and verify it with the post-connect check; on a failed start or
 * check, try the next one, at most [maxAttempts] in total. Cancellation propagates (the caller cancels the test round).
 */
object BestConnector {
    suspend fun run(
        scope: List<SelectionCandidate>,
        actions: BestConnectActions,
        nowMillis: () -> Long,
        preferFavorites: Boolean = false,
        maxTests: Int = BestServerSelector.DEFAULT_MAX_TESTS,
        maxAttempts: Int = BestServerSelector.DEFAULT_MAX_ATTEMPTS,
    ): BestConnectResult {
        if (scope.isEmpty()) return BestConnectResult.Failed(BestConnectFailure.EMPTY_SCOPE, emptyList())
        val unique = scope.filter { it.guid.isNotBlank() }.distinctBy { it.guid }
        val start = nowMillis()
        val first = BestServerSelector.planTests(unique, start, maxTests, preferFavorites)
        if (first.isEmpty()) return BestConnectResult.Failed(BestConnectFailure.EMPTY_SCOPE, emptyList())
        val tried = ArrayList<String>()
        val limit = maxAttempts.coerceAtLeast(0)
        var plan = first
        var canExpand = first.size < minOf(maxTests, unique.size)
        var failure = BestConnectFailure.NONE_REACHABLE
        while (plan.isNotEmpty() && tried.size < limit) {
            val roundStart = nowMillis()
            actions.onProgress(BestConnectStep.Testing(plan.size))
            val round = attempt { actions.testRealDelay(plan) }
            if (round.isNullOrBlank()) {
                failure = BestConnectFailure.TEST_FAILED
                break
            }
            val tested = plan.toHashSet()
            val after = attempt { actions.candidatesAfterTest() }?.filter { it.guid in tested }
            if (after == null) {
                failure = BestConnectFailure.TEST_FAILED
                break
            }
            val ranked = BestServerSelector.rank(after, nowMillis(), roundStart, preferFavorites, roundId = round)
            val attempts = minOf(limit, tried.size + ranked.size)
            for (candidate in ranked.take(limit - tried.size)) {
                tried += candidate.guid
                actions.onProgress(BestConnectStep.Connecting(candidate.guid, tried.size, attempts))
                if (attempt { actions.connect(candidate.guid) } != true) continue
                actions.onProgress(BestConnectStep.Verifying(candidate.guid, tried.size))
                if (verified(actions, candidate.guid)) return BestConnectResult.Connected(candidate, tried.size, tried)
            }
            // Only a shortened round has a remainder. Never exceed either original budget or repeat a test.
            if (!canExpand || tried.size >= limit) break
            canExpand = false
            plan = BestServerSelector.fullPlan(unique.filterNot { it.guid in tested }, start, maxTests - first.size, preferFavorites)
        }
        if (tried.isNotEmpty()) {
            actions.restorePrevious()
            failure = BestConnectFailure.ALL_ATTEMPTS_FAILED
        }
        return BestConnectResult.Failed(failure, tried)
    }

    /** Allow one transient failure before data arrives, then require a fresh, independent quality check. */
    private suspend fun verified(actions: BestConnectActions, guid: String): Boolean {
        var first: ConnectionTestResult? = null
        repeat(3) {
            val result = attempt { actions.verify(guid) }
            if (result == null || result.profileId != guid || result.delayMillis !in 1..Int.MAX_VALUE.toLong() ||
                (result.ipAddress.isNullOrBlank() && (result.receivedBytes ?: 0L) <= 0L)
            ) {
                if (first != null || it == 1) return false
            } else {
                val previous = first
                if (previous != null) {
                    val weak = HealthThresholds().weakLatencyMillis
                    return result.delayMillis <= weak ||
                        (previous.delayMillis <= weak && result.delayMillis <= previous.delayMillis * 2 + 200)
                }
                first = result
            }
        }
        return false
    }

    private suspend fun <T> attempt(action: suspend () -> T): T? = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
