package com.v2ray.ang.hamin.netlab.ipmanager

import com.v2ray.ang.hamin.netlab.core.ProfileRef

enum class FallbackPolicy {
    /** Default: never switch; only suggest and wait for the user. */
    ASK_USER,
    /** User explicitly opted in: switch temporarily, always with a visible notice, and revert when the selection recovers. */
    AUTO_TEMPORARY_WITH_NOTICE,
}

sealed class FallbackEvent {
    data class SuggestFallback(val userSelected: ProfileRef, val candidate: ProfileRef, val reason: String) : FallbackEvent()
    data class SwitchedTemporarily(val userSelected: ProfileRef, val active: ProfileRef, val reason: String) : FallbackEvent()
    data class RevertedToUserSelection(val userSelected: ProfileRef) : FallbackEvent()
    data class NoCandidate(val userSelected: ProfileRef, val reason: String) : FallbackEvent()
}

data class FallbackState(
    /** What the user chose. Only [FallbackController.userSelects] changes it. */
    val userSelected: ProfileRef,
    /** What is actually connected right now. */
    val active: ProfileRef,
    val consecutiveFailures: Int = 0,
    val pendingSuggestion: ProfileRef? = null,
) {
    val onFallback: Boolean get() = active != userSelected
}

/**
 * Controlled fallback. Invariant: the user-selected profile is never replaced silently. In
 * ASK_USER mode it only emits a suggestion; in AUTO_TEMPORARY_WITH_NOTICE mode (explicit opt-in)
 * it switches the ACTIVE profile but keeps [FallbackState.userSelected], emits a notice event, and
 * goes back as soon as the user's selection is healthy again.
 */
class FallbackController(
    initial: ProfileRef,
    private val policy: FallbackPolicy = FallbackPolicy.ASK_USER,
    private val failureThreshold: Int = 3,
) {
    var state: FallbackState = FallbackState(initial, initial)
        private set

    /** User picks a profile. The only way userSelected changes. */
    fun userSelects(p: ProfileRef) { state = FallbackState(p, p) }

    /** User accepts a pending suggestion: this is an explicit user choice. */
    fun userAcceptsSuggestion(): FallbackEvent? {
        val c = state.pendingSuggestion ?: return null
        state = state.copy(active = c, pendingSuggestion = null, consecutiveFailures = 0)
        return FallbackEvent.SwitchedTemporarily(state.userSelected, c, "accepted by user")
    }

    /**
     * Report a health check result for the user-selected profile.
     * [candidates] are healthy alternatives ranked by the caller (e.g. Balanced ranking).
     */
    fun reportUserSelectionHealth(healthy: Boolean, candidates: List<ProfileRef>, reason: String = "connectivity check failed"): FallbackEvent? {
        if (healthy) {
            val wasOnFallback = state.onFallback
            state = state.copy(active = state.userSelected, consecutiveFailures = 0, pendingSuggestion = null)
            return if (wasOnFallback) FallbackEvent.RevertedToUserSelection(state.userSelected) else null
        }
        state = state.copy(consecutiveFailures = state.consecutiveFailures + 1)
        if (state.consecutiveFailures < failureThreshold || state.onFallback || state.pendingSuggestion != null) return null
        val candidate = candidates.firstOrNull { it != state.userSelected }
            ?: return FallbackEvent.NoCandidate(state.userSelected, reason)
        val why = "$reason (${state.consecutiveFailures} consecutive failures)"
        return when (policy) {
            FallbackPolicy.ASK_USER -> {
                state = state.copy(pendingSuggestion = candidate)
                FallbackEvent.SuggestFallback(state.userSelected, candidate, why)
            }
            FallbackPolicy.AUTO_TEMPORARY_WITH_NOTICE -> {
                state = state.copy(active = candidate)
                FallbackEvent.SwitchedTemporarily(state.userSelected, candidate, why)
            }
        }
    }
}
