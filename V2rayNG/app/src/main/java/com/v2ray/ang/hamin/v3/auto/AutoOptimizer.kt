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
import kotlin.coroutines.cancellation.CancellationException

/** One validated single-variable change. [value] is already checked by OnlineAnalysisPolicy or the local planner. */
data class AutoCandidate(val variable: TrialVariable, val value: String)

data class AutoRecord(
    val candidate: AutoCandidate,
    val decision: TrialDecision,
    val applied: Boolean,
    val kept: Boolean,
    val guardRejected: Boolean = false,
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

/**
 * Side effects owned by the caller: apply a change, measure it with real traffic, and restore the previous value.
 * [preview] returns the routing policy that [apply] would produce, without changing anything yet. The guard checks
 * this preview before any change is applied. Returning null means the result cannot be predicted, so the change is
 * refused.
 */
interface AutoActions {
    fun currentPolicy(): RoutingPolicy
    fun preview(candidate: AutoCandidate): RoutingPolicy?
    fun apply(candidate: AutoCandidate): RoutingPolicy?
    fun rollback(candidate: AutoCandidate)
    fun measure(candidate: AutoCandidate): LabMeasurement
}

/**
 * HAMIN AI automatic button logic. Steps: verify baseline, then for each candidate check the routing guard on the
 * previewed policy, apply one variable, check the guard again on the real policy, measure with real traffic, and keep
 * only a clear verified improvement; otherwise roll back. Stops with Evaluating when a measurement is not ready.
 * At most [maxTrials] candidates are attempted in total, including failed and rolled-back attempts.
 * Every failure path rolls back the change. Cancellation rolls back and is then rethrown.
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
        if (maxTrials <= 0) {
            return AutoOutcome.Finished(
                AutoReport(baseline, null, records, 0, 0, 0, evidenceSufficient = true),
            )
        }
        var currentBaseline = baseline
        var kept = 0
        var attempted = 0
        for (candidate in candidates) {
            if (attempted >= maxTrials) break
            attempted += 1
            val beforeScore = LabEngine.score(currentBaseline) ?: baseScore
            val policyBefore = actions.currentPolicy()

            // Safeguards are checked on the previewed policy before anything is applied.
            val preview = try {
                actions.preview(candidate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (preview == null) {
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, beforeScore, null),
                        applied = false,
                        kept = false,
                        guardRejected = true,
                    ),
                )
                continue
            }
            if (isRejected(policyBefore, preview, candidate.variable)) {
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.NO_MEASURABLE_GAIN, beforeScore, null),
                        applied = false,
                        kept = false,
                        guardRejected = true,
                    ),
                )
                continue
            }

            val policyAfter: RoutingPolicy? = try {
                actions.apply(candidate)
            } catch (e: CancellationException) {
                safeRollback(actions, candidate)
                throw e
            } catch (e: Exception) {
                safeRollback(actions, candidate)
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, beforeScore, null),
                        applied = false,
                        kept = false,
                    ),
                )
                continue
            }
            if (policyAfter == null) {
                safeRollback(actions, candidate)
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, beforeScore, null),
                        applied = false,
                        kept = false,
                    ),
                )
                continue
            }
            // The applied policy must still pass the guard; an unexpected policy is rolled back at once.
            if (isRejected(policyBefore, policyAfter, candidate.variable)) {
                safeRollback(actions, candidate)
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.NO_MEASURABLE_GAIN, beforeScore, null),
                        applied = false,
                        kept = false,
                        guardRejected = true,
                    ),
                )
                continue
            }

            val measured = try {
                val first = actions.measure(candidate)
                // A short burst can make a weak profile appear better. Recheck on a disjoint traffic
                // window before committing, with the same original baseline and routing policy.
                if (candidate.variable == TrialVariable.PROFILE &&
                    LabEngine.decide(currentBaseline, first).action == DecisionAction.KEEP
                ) {
                    val followUp = actions.measure(candidate)
                    if (isRejected(policyBefore, actions.currentPolicy(), candidate.variable)) {
                        safeRollback(actions, candidate)
                        records.add(AutoRecord(
                            candidate, TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, beforeScore, null),
                            applied = true, kept = false, guardRejected = true,
                        ))
                        break
                    }
                    followUp
                } else first
            } catch (e: CancellationException) {
                safeRollback(actions, candidate)
                throw e
            } catch (e: Exception) {
                safeRollback(actions, candidate)
                records.add(
                    AutoRecord(
                        candidate,
                        TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, beforeScore, null),
                        applied = true,
                        kept = false,
                    ),
                )
                continue
            }

            val decision = LabEngine.decide(currentBaseline, measured)
            when (decision.action) {
                DecisionAction.EVALUATING -> {
                    safeRollback(actions, candidate)
                    return AutoOutcome.Evaluating(records, candidate)
                }
                DecisionAction.KEEP -> {
                    kept += 1
                    currentBaseline = measured
                    records.add(AutoRecord(candidate, decision, applied = true, kept = true))
                }
                DecisionAction.ROLLBACK -> {
                    safeRollback(actions, candidate)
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
                guardRejectedCount = records.count { it.guardRejected },
                evidenceSufficient = true,
            ),
        )
    }

    private fun isRejected(before: RoutingPolicy, after: RoutingPolicy, variable: TrialVariable): Boolean =
        SecureRoutingGuard.validate(before, after, changeKind(variable)) is GuardResult.Rejected

    /** Rollback must not hide the original failure or a cancellation. */
    private fun safeRollback(actions: AutoActions, candidate: AutoCandidate) {
        try {
            actions.rollback(candidate)
        } catch (e: CancellationException) {
            // Ignore: the caller's cancellation or original failure is the error to report.
        } catch (e: Exception) {
            // Ignore: rollback error must not stop the remaining cleanup or mask the original failure.
        }
    }

    private fun changeKind(variable: TrialVariable): ChangeKind = when (variable) {
        TrialVariable.PROFILE -> ChangeKind.PROFILE
        TrialVariable.DNS -> ChangeKind.DNS
        TrialVariable.MUX -> ChangeKind.MUX
        TrialVariable.IP_VERSION -> ChangeKind.IP_VERSION
    }
}
