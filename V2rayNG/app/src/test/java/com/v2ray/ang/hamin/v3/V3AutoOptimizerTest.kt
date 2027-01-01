package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.auto.AutoActions
import com.v2ray.ang.hamin.v3.auto.AutoCandidate
import com.v2ray.ang.hamin.v3.auto.AutoOptimizer
import com.v2ray.ang.hamin.v3.auto.AutoOutcome
import com.v2ray.ang.hamin.v3.auto.AutoReport
import com.v2ray.ang.hamin.v3.lab.DecisionAction
import com.v2ray.ang.hamin.v3.lab.DecisionReason
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import com.v2ray.ang.hamin.v3.routing.RoutingPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CancellationException

class V3AutoOptimizerTest {
    private fun measured(success: Int, fail: Int, latency: Int) =
        LabMeasurement(TrialStatus.VERIFIED, success, fail, latency, 30, 5000, 0)

    private class FakeActions(
        var policy: RoutingPolicy,
        val results: Map<String, LabMeasurement>,
        val previewPolicy: (AutoCandidate, RoutingPolicy) -> RoutingPolicy? = { _, p -> p },
        val applyPolicy: ((AutoCandidate, RoutingPolicy) -> RoutingPolicy?)? = null,
        val applyFails: Set<String> = emptySet(),
        val applyReturnsNull: Set<String> = emptySet(),
        val measureFails: Set<String> = emptySet(),
        val measureCancels: Set<String> = emptySet(),
        val rollbackFails: Set<String> = emptySet(),
    ) : AutoActions {
        val previewed = ArrayList<String>()
        val applied = ArrayList<String>()
        val rolledBack = ArrayList<String>()
        val measured = ArrayList<String>()

        override fun currentPolicy(): RoutingPolicy = policy
        override fun preview(candidate: AutoCandidate): RoutingPolicy? {
            previewed.add(candidate.value)
            return previewPolicy(candidate, policy)
        }

        override fun apply(candidate: AutoCandidate): RoutingPolicy? {
            applied.add(candidate.value)
            if (candidate.value in applyFails) throw IllegalStateException("apply failed")
            if (candidate.value in applyReturnsNull) return null
            val next = (applyPolicy ?: previewPolicy)(candidate, policy) ?: policy
            policy = next
            return policy
        }

        override fun rollback(candidate: AutoCandidate) {
            rolledBack.add(candidate.value)
            if (candidate.value in rollbackFails) throw IllegalStateException("rollback failed")
        }

        override fun measure(candidate: AutoCandidate): LabMeasurement {
            measured.add(candidate.value)
            if (candidate.value in measureCancels) throw CancellationException("cancelled")
            if (candidate.value in measureFails) throw IllegalStateException("measure failed")
            return results.getValue(candidate.value)
        }
    }

    @Test fun profileNeedsASecondVerifiedImprovementOnUnchangedPolicy() {
        val baseline = measured(8, 2, 500)
        val better = measured(10, 0, 80)
        val profile = AutoCandidate(TrialVariable.PROFILE, "trial")
        for (case in listOf("good", "slow", "policy", "missing")) {
            val storage = FakeActions(RoutingPolicy(true), mapOf("trial" to better))
            val actions = object : AutoActions by storage {
                override fun measure(candidate: AutoCandidate): LabMeasurement {
                    val sample = storage.measure(candidate)
                    if (storage.measured.size == 1) return sample
                    return when (case) {
                        "slow" -> sample.copy(throughputKbps = 100)
                        "missing" -> LabMeasurement()
                        "policy" -> sample.also { storage.policy = RoutingPolicy(false) }
                        else -> sample
                    }
                }
            }
            val report = finished(AutoOptimizer.run(baseline, listOf(profile), actions))
            assertEquals(2, storage.measured.size)
            assertEquals(case == "good", report.records.single().kept)
            assertEquals(case == "policy", report.records.single().guardRejected)
            assertEquals(if (case == "good") emptyList() else listOf("trial"), storage.rolledBack)
        }
    }

    private fun finished(out: AutoOutcome): AutoReport = (out as AutoOutcome.Finished).report

    @Test fun keepsImprovementRollsBackRegressionAndReports() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to measured(10, 0, 220), "on" to measured(1, 9, 1200)),
        )
        val out = AutoOptimizer.run(
            measured(9, 1, 400),
            listOf(AutoCandidate(TrialVariable.DNS, "cloudflare"), AutoCandidate(TrialVariable.MUX, "on")),
            actions,
        )
        assertTrue(out is AutoOutcome.Finished)
        val report = finished(out)
        assertEquals(1, report.keptCount)
        assertEquals(1, report.rolledBackCount)
        assertEquals(0, report.guardRejectedCount)
        assertTrue(report.evidenceSufficient)
        assertEquals(2, report.records.size)
        assertEquals(DecisionAction.KEEP, report.records[0].decision.action)
        assertEquals(DecisionAction.ROLLBACK, report.records[1].decision.action)
        assertEquals(listOf("on"), actions.rolledBack)
        assertEquals(listOf("cloudflare", "on"), actions.applied)
    }

    @Test fun guardBlocksUnsafeChangeBeforeApplyAndWithoutMeasuring() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to measured(10, 0, 200)),
            previewPolicy = { _, p -> p.copy(killSwitchEnabled = false) },
        )
        val out = AutoOptimizer.run(
            measured(9, 1, 400),
            listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
            actions,
        )
        val report = finished(out)
        assertEquals(0, report.keptCount)
        assertEquals(0, report.rolledBackCount)
        assertEquals(1, report.guardRejectedCount)
        assertTrue(report.records[0].guardRejected)
        assertFalse(report.records[0].applied)
        assertEquals(DecisionAction.ROLLBACK, report.records[0].decision.action)
        assertEquals(DecisionReason.NO_MEASURABLE_GAIN, report.records[0].decision.reason)
        assertEquals(listOf("cloudflare"), actions.previewed)
        assertTrue(actions.applied.isEmpty())
        assertTrue(actions.rolledBack.isEmpty())
        assertTrue(actions.measured.isEmpty())
    }

    @Test fun unknownPreviewPolicyIsRefusedBeforeApply() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to measured(10, 0, 200)),
            previewPolicy = { _, _ -> null },
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
                actions,
            ),
        )
        assertEquals(1, report.guardRejectedCount)
        assertTrue(actions.applied.isEmpty())
        assertTrue(actions.rolledBack.isEmpty())
        assertTrue(actions.measured.isEmpty())
    }

    @Test fun appliedPolicyThatFailsGuardIsRolledBackWithoutMeasuring() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true, allowedPackages = setOf("a.b")),
            mapOf("cloudflare" to measured(10, 0, 200)),
            previewPolicy = { _, p -> p },
            applyPolicy = { _, p -> p.copy(killSwitchEnabled = false) },
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
                actions,
            ),
        )
        assertEquals(1, report.guardRejectedCount)
        assertEquals(listOf("cloudflare"), actions.applied)
        assertEquals(listOf("cloudflare"), actions.rolledBack)
        assertTrue(actions.measured.isEmpty())
        assertEquals(0, report.keptCount)
    }

    @Test fun maxTrialsCountsTotalAttemptsIncludingRollbacks() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf(
                "cloudflare" to measured(1, 9, 1200),
                "on" to measured(1, 9, 1200),
                "ipv6" to measured(10, 0, 100),
            ),
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(
                    AutoCandidate(TrialVariable.DNS, "cloudflare"),
                    AutoCandidate(TrialVariable.MUX, "on"),
                    AutoCandidate(TrialVariable.IP_VERSION, "ipv6"),
                ),
                actions,
                maxTrials = 2,
            ),
        )
        assertEquals(2, actions.applied.size)
        assertEquals(listOf("cloudflare", "on"), actions.applied)
        assertEquals(2, actions.rolledBack.size)
        assertEquals(2, report.records.size)
        assertEquals(0, report.keptCount)
        assertEquals(2, report.rolledBackCount)
    }

    @Test fun zeroMaxTrialsDoesNoWork() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to measured(10, 0, 200)),
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
                actions,
                maxTrials = 0,
            ),
        )
        assertTrue(actions.applied.isEmpty())
        assertTrue(actions.previewed.isEmpty())
        assertEquals(0, report.records.size)
        assertTrue(report.evidenceSufficient)
    }

    @Test fun applyExceptionRollsBackAndProcessingContinues() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("on" to measured(10, 0, 200)),
            applyFails = setOf("cloudflare"),
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare"), AutoCandidate(TrialVariable.MUX, "on")),
                actions,
            ),
        )
        assertEquals(2, report.records.size)
        assertEquals(DecisionAction.ROLLBACK, report.records[0].decision.action)
        assertEquals(DecisionReason.CANDIDATE_FAILED, report.records[0].decision.reason)
        assertFalse(report.records[0].applied)
        assertEquals(listOf("cloudflare"), actions.rolledBack)
        assertEquals(1, report.keptCount)
        assertEquals("on", report.records.first { it.kept }.candidate.value)
    }

    @Test fun applyReturningNullOrThrowingOnPreviewFailsClosed() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to measured(10, 0, 200), "on" to measured(10, 0, 200)),
            applyReturnsNull = setOf("cloudflare"),
            previewPolicy = { c, p ->
                if (c.value == "on") throw IllegalStateException("preview failed") else p
            },
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare"), AutoCandidate(TrialVariable.MUX, "on")),
                actions,
            ),
        )
        assertEquals(2, report.records.size)
        assertEquals(listOf("cloudflare"), actions.rolledBack)
        assertEquals(listOf("cloudflare"), actions.applied)
        assertEquals(1, report.guardRejectedCount)
        assertEquals(0, report.keptCount)
        assertTrue(actions.measured.isEmpty())
    }

    @Test fun measureExceptionRollsBackRecordsFailureAndContinues() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("on" to measured(10, 0, 200)),
            measureFails = setOf("cloudflare"),
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare"), AutoCandidate(TrialVariable.MUX, "on")),
                actions,
            ),
        )
        assertEquals(listOf("cloudflare"), actions.rolledBack)
        assertEquals(2, report.records.size)
        assertEquals(DecisionAction.ROLLBACK, report.records[0].decision.action)
        assertEquals(DecisionReason.CANDIDATE_FAILED, report.records[0].decision.reason)
        assertTrue(report.records[0].applied)
        assertFalse(report.records[0].kept)
        assertEquals(1, report.rolledBackCount)
        assertEquals(1, report.keptCount)
        assertEquals("on", report.records.first { it.kept }.candidate.value)
    }

    @Test fun measurementFailureStatusRollsBack() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to LabMeasurement(TrialStatus.NOT_DONE)),
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
                actions,
            ),
        )
        assertEquals(listOf("cloudflare"), actions.rolledBack)
        assertEquals(DecisionReason.CANDIDATE_FAILED, report.records[0].decision.reason)
        assertEquals(1, report.rolledBackCount)
    }

    @Test fun cancellationRollsBackAndIsRethrownEvenWhenRollbackFails() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            emptyMap(),
            measureCancels = setOf("cloudflare"),
            rollbackFails = setOf("cloudflare"),
        )
        var thrown = false
        try {
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare"), AutoCandidate(TrialVariable.MUX, "on")),
                actions,
            )
        } catch (e: CancellationException) {
            thrown = true
        }
        assertTrue(thrown)
        assertEquals(listOf("cloudflare"), actions.rolledBack)
        assertEquals(listOf("cloudflare"), actions.applied)
    }

    @Test fun rollbackFailureDoesNotMaskMeasurementFailure() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("on" to measured(10, 0, 200)),
            measureFails = setOf("cloudflare"),
            rollbackFails = setOf("cloudflare"),
        )
        val report = finished(
            AutoOptimizer.run(
                measured(9, 1, 400),
                listOf(AutoCandidate(TrialVariable.DNS, "cloudflare"), AutoCandidate(TrialVariable.MUX, "on")),
                actions,
            ),
        )
        assertEquals(1, report.rolledBackCount)
        assertEquals(1, report.keptCount)
        assertEquals(listOf("cloudflare"), actions.rolledBack)
    }

    @Test fun waitsWhenMeasurementIsEvaluatingAndStopsAtBaselineGate() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to LabMeasurement(TrialStatus.IN_PROGRESS, 1, 0, 300)),
        )
        val out = AutoOptimizer.run(
            measured(9, 1, 400),
            listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
            actions,
        )
        assertTrue(out is AutoOutcome.Evaluating)
        assertEquals("cloudflare", (out as AutoOutcome.Evaluating).pending.value)
        assertEquals(listOf("cloudflare"), actions.rolledBack)

        val notVerified = FakeActions(RoutingPolicy(killSwitchEnabled = true), emptyMap())
        val skipped = AutoOptimizer.run(
            LabMeasurement(TrialStatus.VERIFIED, 2, 0, 300),
            listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
            notVerified,
        )
        val report = finished(skipped)
        assertFalse(report.evidenceSufficient)
        assertEquals(0, report.records.size)
        assertTrue(notVerified.applied.isEmpty())
    }
}
