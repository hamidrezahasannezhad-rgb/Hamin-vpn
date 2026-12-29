package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.auto.AutoActions
import com.v2ray.ang.hamin.v3.auto.AutoCandidate
import com.v2ray.ang.hamin.v3.auto.AutoOptimizer
import com.v2ray.ang.hamin.v3.auto.AutoOutcome
import com.v2ray.ang.hamin.v3.lab.DecisionAction
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import com.v2ray.ang.hamin.v3.routing.RoutingPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3AutoOptimizerTest {
    private fun measured(success: Int, fail: Int, latency: Int) =
        LabMeasurement(TrialStatus.VERIFIED, success, fail, latency, 30, 5000, 0)

    private class FakeActions(
        var policy: RoutingPolicy,
        val results: Map<String, LabMeasurement>,
        val afterApply: (AutoCandidate, RoutingPolicy) -> RoutingPolicy = { _, p -> p },
    ) : AutoActions {
        val applied = ArrayList<String>()
        val rolledBack = ArrayList<String>()
        override fun currentPolicy(): RoutingPolicy = policy
        override fun apply(candidate: AutoCandidate): RoutingPolicy? {
            applied.add(candidate.value)
            policy = afterApply(candidate, policy)
            return policy
        }
        override fun rollback(candidate: AutoCandidate) {
            rolledBack.add(candidate.value)
        }
        override fun measure(candidate: AutoCandidate): LabMeasurement = results.getValue(candidate.value)
    }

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
        val report = (out as AutoOutcome.Finished).report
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

    @Test fun guardBlocksUnsafeChangeWithoutMeasuring() {
        val actions = FakeActions(
            RoutingPolicy(killSwitchEnabled = true),
            mapOf("cloudflare" to measured(10, 0, 200)),
        ) { _, p -> p.copy(killSwitchEnabled = false) }
        val out = AutoOptimizer.run(
            measured(9, 1, 400),
            listOf(AutoCandidate(TrialVariable.DNS, "cloudflare")),
            actions,
        )
        val report = (out as AutoOutcome.Finished).report
        assertEquals(0, report.keptCount)
        assertEquals(1, report.guardRejectedCount)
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
        val report = (skipped as AutoOutcome.Finished).report
        assertFalse(report.evidenceSufficient)
        assertEquals(0, report.records.size)
        assertTrue(notVerified.applied.isEmpty())
    }
}
