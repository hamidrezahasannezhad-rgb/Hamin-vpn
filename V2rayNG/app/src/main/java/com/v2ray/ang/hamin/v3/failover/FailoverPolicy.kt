package com.v2ray.ang.hamin.v3.failover

data class FailoverConfig(
    val maxAttemptsPerWindow: Int = 2,
    val windowMillis: Long = 10 * 60_000L,
    val cooldownMillis: Long = 120_000L,
    val confirmFailures: Int = 2,
) {
    init {
        require(maxAttemptsPerWindow >= 1) { "maxAttemptsPerWindow must be at least 1" }
        require(confirmFailures >= 1) { "confirmFailures must be at least 1" }
        require(windowMillis > 0 && cooldownMillis >= 0) { "window must be positive and cooldown non-negative" }
    }
}

data class FailoverState(
    val consecutiveFailures: Int = 0,
    val attemptsUsed: Int = 0,
    val windowStartMillis: Long? = null,
    val lastAttemptAtMillis: Long? = null,
)

sealed interface FailoverDecision {
    data class Healthy(val state: FailoverState) : FailoverDecision
    data class NotConfirmed(val state: FailoverState, val failures: Int) : FailoverDecision
    data class Wait(val state: FailoverState, val resumeAtMillis: Long) : FailoverDecision
    data class Exhausted(val state: FailoverState) : FailoverDecision
    data class Switch(val state: FailoverState, val nextCandidateIndex: Int) : FailoverDecision
}

/**
 * Smart failover rules: switch only after [FailoverConfig.confirmFailures] failed checks, wait out the cooldown,
 * and stop after [FailoverConfig.maxAttemptsPerWindow] switches inside one window. The caller owns the list of
 * allowed candidates and the actual connection switch.
 */
object FailoverPolicy {
    fun onOutcome(
        state: FailoverState,
        config: FailoverConfig,
        healthy: Boolean,
        nowMillis: Long,
        candidateCount: Int,
        currentIndex: Int,
    ): FailoverDecision {
        val expired = state.windowStartMillis?.let { nowMillis - it >= config.windowMillis } ?: false
        val effective = if (expired) state.copy(attemptsUsed = 0, windowStartMillis = null) else state

        if (healthy) {
            return FailoverDecision.Healthy(effective.copy(consecutiveFailures = 0))
        }

        val failures = effective.consecutiveFailures + 1
        val failed = effective.copy(consecutiveFailures = failures)
        if (failures < config.confirmFailures) {
            return FailoverDecision.NotConfirmed(failed, failures)
        }
        if (candidateCount <= 1) {
            return FailoverDecision.Exhausted(failed)
        }
        val last = effective.lastAttemptAtMillis
        if (last != null && nowMillis - last < config.cooldownMillis) {
            return FailoverDecision.Wait(failed, last + config.cooldownMillis)
        }
        if (effective.attemptsUsed >= config.maxAttemptsPerWindow) {
            return FailoverDecision.Exhausted(failed)
        }
        val nextIndex = if (currentIndex + 1 < candidateCount) currentIndex + 1 else 0
        if (nextIndex == currentIndex) {
            return FailoverDecision.Exhausted(failed)
        }
        val switched = failed.copy(
            consecutiveFailures = 0,
            attemptsUsed = effective.attemptsUsed + 1,
            windowStartMillis = effective.windowStartMillis ?: nowMillis,
            lastAttemptAtMillis = nowMillis,
        )
        return FailoverDecision.Switch(switched, nextIndex)
    }
}
