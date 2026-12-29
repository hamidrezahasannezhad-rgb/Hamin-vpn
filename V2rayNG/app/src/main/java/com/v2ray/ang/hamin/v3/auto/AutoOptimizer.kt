package com.v2ray.ang.hamin.v3.auto

import com.v2ray.ang.hamin.v3.lab.DecisionAction
import com.v2ray.ang.hamin.v3.lab.DecisionReason
import com.v2ray.ang.hamin.v3.lab.LabEngine
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.TrialDecision
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import com.v2ray.ang.hamin.v3.routing.ChangeKind
import com.v2ray.ang.hamin.v3.routing.GuardResult
import com.v2ray.ang.hamin.v3.routing.RoutingPolicy
import com.v2ray.ang.hamin.v3.routing.SecureRoutingGuard

/** One validated single-variable change. [value] is already checked by OnlineAnalysisPolicy or the local planner. */
data class AutoCandidate(val variable: TrialVariable, val value: String)

data class AutoRecord(
    val candidate: AutoCandidate,
    val decision: TrialDecision,
    val applied: Boolean,
    val kept: Boolean,
)

/** Short data report; UI text is built from these measured fields, never from fixed sample numbers. */
data class AutoReport(
    val baseline: LabMeasurement,
    val finalMeasurement: LabMeasurement?,
    val records: List<AutoRecord>,
    val keptCount: Int,
    val rolledBackCount: Int,
    val guardRejectedCount: Int,
    val evidenceSufficient: Boolean,
)

sealed interface AutoOutcome {
    data class Evaluating(val records: List<AutoRecord>, val pending: AutoCandidate) : AutoOutcome
    data class Finished(val report: AutoReport) : AutoOutcome
}

/** Side effects owned by the caller: apply a change, measure it with real traffic, and restore the previous value. */
interface AutoActions {
    fun currentPolicy(): RoutingPolicy
    fun apply(candidate: AutoCandidate): RoutingPolicy?
    fun rollback(candidate: AutoCandidate)
    fun measure(candidate: AutoCandidate): LabMeasurement
}

/**
 * HAMIN AI automatic button logic. Steps: verify baseline, then for each candidate apply one variable, check the
 * routing guard, measure with real traffic, and keep only a clear verified improvement; otherwise roll back.
 * Stops with Evaluating when a measurement is not ready. Keeps at most [maxTrials] changes.
 */
object AutoOptimizer {
    const val DEFAULT_MAX_TRIALS = 3

    fun run(
        baseline: LabMeasurement,
        candidates: List<AutoCandidate>,
        actions: AutoActions,
        maxTrials: Int = DEFAULT_MAX_TRIALS,
    ): AutoOutcome {
        val records = ArrayList<AutoRecord>()
        val baseScore = LabEngine.score(baseline)
        if (baseScore == null) {
            return AutoOutcome.Finished(
                AutoReport(baseline, null, records, 0, 0, 0, evidenceSufficient = false),
            )
        }
        var currentBaseline = baseline
        var kept = 0
        for (candidate in candidates) {
            if (kept >= maxTrials) break
            val policyBefore = actions.currentPolicy()
            val policyAfter = actions.apply(candidate)
            if (policyAfter == null) {
                actions.rollback(candidate)
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, baseScore, null),
                        applied = false,
                        kept = false,
                    ),
                )
                continue
            }
            val guard = SecureRoutingGuard.validate(policyBefore, policyAfter, changeKind(candidate.variable))
            if (guard is GuardResult.Rejected) {
                actions.rollback(candidate)
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.NO_MEASURABLE_GAIN, null, null),
                        applied = false,
                        kept = false,
                    ),
                )
                continue
            }
            val measured = actions.measure(candidate)
            val decision = LabEngine.decide(currentBaseline, measured)
            when (decision.action) {
                DecisionAction.EVALUATING -> {
                    actions.rollback(candidate)
                    return AutoOutcome.Evaluating(records, candidate)
                }
                DecisionAction.KEEP -> {
                    kept += 1
                    currentBaseline = measured
                    records.add(AutoRecord(candidate, decision, applied = true, kept = true))
                }
                DecisionAction.ROLLBACK -> {
                    actions.rollback(candidate)
                    records.add(AutoRecord(candidate, decision, applied = true, kept = false))
                }
            }
        }
        return AutoOutcome.Finished(
            AutoReport(
                baseline = baseline,
                finalMeasurement = if (kept > 0) currentBaseline else null,
                records = records,
                keptCount = kept,
                rolledBackCount = records.count { it.applied && !it.kept },
                guardRejectedCount = records.count { !it.applied },
                evidenceSufficient = true,
            ),
        )
    }

    private fun changeKind(variable: TrialVariable): ChangeKind = when (variable) {
        TrialVariable.PROFILE -> ChangeKind.PROFILE
        TrialVariable.DNS -> ChangeKind.DNS
        TrialVariable.MUX -> ChangeKind.MUX
        TrialVariable.IP_VERSION -> ChangeKind.IP_VERSION
    }
}
