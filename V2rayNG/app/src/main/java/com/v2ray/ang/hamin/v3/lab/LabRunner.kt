package com.v2ray.ang.hamin.v3.lab

import com.v2ray.ang.hamin.v3.auto.AutoActions
import com.v2ray.ang.hamin.v3.auto.AutoCandidate
import com.v2ray.ang.hamin.v3.routing.ChangeKind
import com.v2ray.ang.hamin.v3.routing.GuardResult
import com.v2ray.ang.hamin.v3.routing.SecureRoutingGuard
import kotlin.coroutines.cancellation.CancellationException

/** Result of one lab trial; [guardRejected] means nothing was applied. */
data class LabTrial(
    val candidate: AutoCandidate,
    val baseline: LabMeasurement,
    val measured: LabMeasurement,
    val decision: TrialDecision,
    val guardRejected: Boolean,
)

/**
 * Network Lab: single-variable experiments on the real connection. For each candidate it measures the current
 * setup, checks the routing guard on the preview, applies exactly one variable, checks the guard on the applied
 * policy, measures, records [LabEngine.decide], and then ALWAYS restores the previous value. The lab only reports;
 * keeping a change is the automatic optimizer's job. [shouldStop] is checked between trials.
 */
object LabRunner {
    fun run(
        candidates: List<AutoCandidate>,
        actions: AutoActions,
        shouldStop: () -> Boolean,
        onTrial: (index: Int, trial: LabTrial) -> Unit = { _, _ -> },
    ): List<LabTrial> {
        val trials = ArrayList<LabTrial>()
        for ((index, candidate) in candidates.withIndex()) {
            if (shouldStop()) break
            val baseline = actions.measure(candidate)
            val before = actions.currentPolicy()
            val preview = try {
                actions.preview(candidate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val kind = changeKind(candidate.variable)
            if (preview == null || SecureRoutingGuard.validate(before, preview, kind) is GuardResult.Rejected) {
                val t = LabTrial(candidate, baseline, LabMeasurement(), rejected(), guardRejected = true)
                trials.add(t)
                onTrial(index, t)
                continue
            }
            var trial: LabTrial
            try {
                val applied = actions.apply(candidate)
                trial = if (applied == null || SecureRoutingGuard.validate(before, applied, kind) is GuardResult.Rejected) {
                    LabTrial(candidate, baseline, LabMeasurement(), rejected(), guardRejected = applied != null)
                } else {
                    val measured = actions.measure(candidate)
                    LabTrial(candidate, baseline, measured, LabEngine.decide(baseline, measured), guardRejected = false)
                }
            } catch (e: CancellationException) {
                restore(actions, candidate)
                throw e
            } catch (e: Exception) {
                trial = LabTrial(
                    candidate, baseline, LabMeasurement(errorCode = "apply_failed"),
                    TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, LabEngine.score(baseline), null),
                    guardRejected = false,
                )
            }
            restore(actions, candidate)
            trials.add(trial)
            onTrial(index, trial)
        }
        return trials
    }

    private fun rejected() = TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, null, null)

    private fun restore(actions: AutoActions, candidate: AutoCandidate) {
        try {
            actions.rollback(candidate)
        } catch (e: Exception) {
            // A failed restore must not stop the remaining trials; the next trial re-measures the current state.
        }
    }

    private fun changeKind(variable: TrialVariable): ChangeKind = when (variable) {
        TrialVariable.PROFILE -> ChangeKind.PROFILE
        TrialVariable.DNS -> ChangeKind.DNS
        TrialVariable.MUX -> ChangeKind.MUX
        TrialVariable.IP_VERSION -> ChangeKind.IP_VERSION
    }
}

/** Builds candidate lists from real stored profiles and the fixed, validated values the engine actions accept. */
object CandidatePlanner {
    const val MAX_PROFILES = 4
    val DNS_VALUES = listOf("cloudflare", "google", "quad9")
    val IP_VALUES = listOf("ipv4", "dual")

    /** Lab candidates for one variable. [rankedProfiles] are other profiles, best first; the current one is skipped. */
    fun forLab(variable: TrialVariable, currentProfileId: String?, rankedProfiles: List<String>, muxOn: Boolean): List<AutoCandidate> =
        when (variable) {
            TrialVariable.PROFILE -> rankedProfiles.filter { it != currentProfileId }.distinct().take(MAX_PROFILES)
                .map { AutoCandidate(TrialVariable.PROFILE, it) }
            TrialVariable.MUX -> listOf(AutoCandidate(TrialVariable.MUX, if (muxOn) "off" else "on"))
            TrialVariable.DNS -> DNS_VALUES.map { AutoCandidate(TrialVariable.DNS, it) }
            TrialVariable.IP_VERSION -> IP_VALUES.map { AutoCandidate(TrialVariable.IP_VERSION, it) }
        }

    /** Optimizer candidates: the best two other profiles that are not known to be slow, then the Mux flip. */
    fun forOptimizer(currentProfileId: String?, rankedProfiles: List<String>, slowProfiles: Set<String>, muxOn: Boolean): List<AutoCandidate> {
        val profiles = rankedProfiles.filter { it != currentProfileId && it !in slowProfiles }.distinct().take(2)
            .map { AutoCandidate(TrialVariable.PROFILE, it) }
        return profiles + AutoCandidate(TrialVariable.MUX, if (muxOn) "off" else "on")
    }
}
