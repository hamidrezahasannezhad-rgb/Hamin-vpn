package com.v2ray.ang.hamin.v3.select

import kotlinx.coroutines.CancellationException

/** Side effects of a "connect best" run, owned by the caller (the view model). Every call is bounded by the caller. */
interface BestConnectActions {
    /** Runs one real-delay round over [guids] (bounded concurrency, per-profile timeout) and returns when it ends. */
    suspend fun testRealDelay(guids: List<String>): Boolean

    /** The candidates of the scope as they stand after the round (history includes the round's results). */
    suspend fun candidatesAfterTest(): List<SelectionCandidate>

    /** Selects [guid] and starts (or restarts) the connection; true when the core reported a successful start. */
    suspend fun connect(guid: String): Boolean

    /** The app's own post-connect check through the running tunnel; true when real data came back. */
    suspend fun verify(guid: String): Boolean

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
        val roundStart = nowMillis()
        val toTest = BestServerSelector.planTests(scope, roundStart, maxTests, preferFavorites)
        if (toTest.isEmpty()) return BestConnectResult.Failed(BestConnectFailure.EMPTY_SCOPE, emptyList())
        actions.onProgress(BestConnectStep.Testing(toTest.size))
        val tested = try {
            actions.testRealDelay(toTest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (!tested) return BestConnectResult.Failed(BestConnectFailure.TEST_FAILED, emptyList())
        val testedSet = toTest.toHashSet()
        val after = actions.candidatesAfterTest().filter { it.guid in testedSet }
        val ranked = BestServerSelector.rank(after, nowMillis(), roundStart, preferFavorites)
        if (ranked.isEmpty()) return BestConnectResult.Failed(BestConnectFailure.NONE_REACHABLE, emptyList())
        val tried = ArrayList<String>()
        val attempts = maxAttempts.coerceAtLeast(1)
        for ((index, candidate) in ranked.take(attempts).withIndex()) {
            val attempt = index + 1
            tried += candidate.guid
            actions.onProgress(BestConnectStep.Connecting(candidate.guid, attempt, minOf(attempts, ranked.size)))
            val started = try {
                actions.connect(candidate.guid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!started) continue
            actions.onProgress(BestConnectStep.Verifying(candidate.guid, attempt))
            val verified = try {
                actions.verify(candidate.guid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (verified) return BestConnectResult.Connected(candidate, attempt, tried)
        }
        return BestConnectResult.Failed(BestConnectFailure.ALL_ATTEMPTS_FAILED, tried)
    }
}
