package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.engine.EngineSample
import com.v2ray.ang.hamin.v3.engine.V3EngineMonitor
import com.v2ray.ang.hamin.v3.health.ConnectionHealth
import com.v2ray.ang.hamin.v3.health.FlowState
import com.v2ray.ang.hamin.v3.health.HealthState
import com.v2ray.ang.hamin.v3.health.JitterEstimator
import com.v2ray.ang.hamin.v3.health.StabilityInput
import com.v2ray.ang.hamin.v3.health.StabilityScorer
import com.v2ray.ang.hamin.v3.health.TrafficFlowTracker
import com.v2ray.ang.hamin.v3.lab.DecisionAction
import com.v2ray.ang.hamin.v3.lab.DecisionReason
import com.v2ray.ang.hamin.v3.lab.LabEngine
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import com.v2ray.ang.hamin.v3.memory.DayPart
import com.v2ray.ang.hamin.v3.memory.MemoryQuery
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.memory.NetworkObservation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3ScoringFixesTest {
    private fun m(latency: Int, kbps: Int?, jitter: Int? = 20) =
        LabMeasurement(TrialStatus.VERIFIED, 10, 0, latency, jitter, kbps, 0)

    // a) a better delay must not win over far better real throughput

    @Test fun lowerDelayButFarSlowerThroughputIsRolledBack() {
        val current = m(latency = 600, kbps = 8_000)
        val fastPingSlowRoute = m(latency = 60, kbps = 1_500)
        val decision = LabEngine.decide(current, fastPingSlowRoute)
        assertEquals(DecisionAction.ROLLBACK, decision.action)
        assertEquals(DecisionReason.SLOWER_REAL_TRAFFIC, decision.reason)
    }

    @Test fun lowerDelayWithComparableThroughputIsKept() {
        val current = m(latency = 900, kbps = 4_000)
        val better = m(latency = 150, kbps = 3_500)
        assertEquals(DecisionAction.KEEP, LabEngine.decide(current, better).action)
    }

    @Test fun farWorseRealDelayIsRejectedEvenWithMoreThroughput() {
        val current = m(latency = 100, kbps = 100)
        val candidate = m(latency = 900, kbps = 100_000)
        assertTrue(LabEngine.isSlowerRealTraffic(current, candidate))
        assertEquals(DecisionReason.SLOWER_REAL_TRAFFIC, LabEngine.decide(current, candidate).reason)
    }

    @Test fun throughputOutweighsSmallDelayGainInScore() {
        val slow = m(latency = 80, kbps = 300)
        val fast = m(latency = 250, kbps = 20_000)
        assertTrue(LabEngine.score(fast)!! > LabEngine.score(slow)!!)
    }

    @Test fun memoryRankingDemotesSlowRouteWithBetterDelay() {
        val now = 10_000_000L
        val obs = listOf(
            NetworkObservation("wifi", DayPart.DAY, "fastPing", 1, 10, 0, 40, 0, now - 1000, throughputKbps = 300),
            NetworkObservation("wifi", DayPart.DAY, "realFast", 1, 10, 0, 400, 0, now - 1000, throughputKbps = 12_000),
        )
        val ranked = NetworkMemory.rank(obs, MemoryQuery("wifi", DayPart.DAY, mapOf("fastPing" to 1, "realFast" to 1), now))
        assertEquals(listOf("realFast", "fastPing"), ranked.map { it.profileId })
        assertTrue(ranked.last().slowRealTraffic)
        // Without throughput data the delay still decides.
        val noKbps = obs.map { it.copy(throughputKbps = null) }
        val byDelay = NetworkMemory.rank(noKbps, MemoryQuery("wifi", DayPart.DAY, mapOf("fastPing" to 1, "realFast" to 1), now))
        assertEquals("fastPing", byDelay.first().profileId)
    }

    // b) sending without receiving versus genuine idle

    @Test fun uplinkWithoutDownlinkForStallWindowIsNoResponse() {
        val t = TrafficFlowTracker(stallWindowMillis = 20_000L)
        assertEquals(FlowState.SENDING_WAITING, t.onWindow(5_000, 0, 10_000L, 10_000L))
        assertEquals(FlowState.SENDING_NO_RESPONSE, t.onWindow(5_000, 0, 20_000L, 10_000L))
        assertEquals(FlowState.FLOWING, t.onWindow(5_000, 300, 30_000L, 10_000L))
    }

    @Test fun bothCountersFlatIsIdleNotUnhealthy() {
        val t = TrafficFlowTracker()
        assertEquals(FlowState.IDLE, t.onWindow(0, 0, 20_000L, 20_000L))
        assertEquals(FlowState.IDLE, t.onWindow(0, 0, 40_000L, 20_000L))
        val probe = ConnectionHealth.buildProbe(true, true, true, 0, 0, FlowState.IDLE)
        val health = ConnectionHealth.assess(probe, 150, 20, 1.0)
        assertEquals(HealthState.HEALTHY, health.state)
        // Without the flow state, zero bytes still means no proven data (old single-window rule).
        assertEquals(HealthState.CONNECTED_NO_DATA, ConnectionHealth.assess(ConnectionHealth.buildProbe(true, true, true, 0, 0), 150, 20, 1.0).state)
    }

    @Test fun smallKeepaliveUplinkIsNotCountedAsSending() {
        val t = TrafficFlowTracker(stallWindowMillis = 20_000L, minUplinkBytes = 256)
        assertEquals(FlowState.IDLE, t.onWindow(60, 0, 30_000L, 30_000L))
    }

    @Test fun monitorReportsUnhealthyOnlyForSendingWithoutReceiving() {
        val idleMonitor = V3EngineMonitor()
        val idle = EngineSample(true, 120, null, 1, 0, 0, 0, true, profileId = "p1", networkKey = "wifi", windowMillis = 20_000)
        val a = idleMonitor.onSample(idle, listOf("p1"), 20_000L)
        assertEquals(FlowState.IDLE, a.flow)
        assertEquals(HealthState.HEALTHY, a.assessment.state)

        val stallMonitor = V3EngineMonitor()
        val stall = idle.copy(bytesUp = 8_000, bytesDown = 0)
        val b = stallMonitor.onSample(stall, listOf("p1"), 20_000L)
        assertEquals(FlowState.SENDING_NO_RESPONSE, b.flow)
        assertEquals(HealthState.CONNECTED_NO_DATA, b.assessment.state)
        assertEquals("data", b.assessment.failedStage)
    }

    // c) unknown jitter is neutral

    @Test fun jitterUnknownWithTooFewSamples() {
        assertNull(JitterEstimator.estimate(emptyList()))
        assertNull(JitterEstimator.estimate(listOf(100, 300)))
        assertEquals(50, JitterEstimator.estimate(listOf(100, 150, 100)))
    }

    @Test fun unknownJitterIsNeitherPerfectNorWorstInStability() {
        val base = StabilityInput(0.9, 300, null, 0, 600, 12, 1L)
        val unknown = StabilityScorer.score(base).value
        val perfect = StabilityScorer.score(base.copy(jitterMillis = 0)).value
        val worst = StabilityScorer.score(base.copy(jitterMillis = 500)).value
        assertTrue(unknown < perfect, "unknown $unknown must be below perfect $perfect")
        assertTrue(unknown > worst, "unknown $unknown must be above worst $worst")
    }

    @Test fun unknownJitterIsNeitherPerfectNorWorstInLabScore() {
        val unknown = LabEngine.score(m(300, 5_000, jitter = null))!!
        val perfect = LabEngine.score(m(300, 5_000, jitter = 0))!!
        val worst = LabEngine.score(m(300, 5_000, jitter = 500))!!
        assertTrue(unknown < perfect)
        assertTrue(unknown > worst)
    }

    @Test fun monitorLeavesJitterUnknownUntilEnoughSamples() {
        val monitor = V3EngineMonitor()
        val s = EngineSample(true, 120, null, 1, 0, 100, 2_000, true, profileId = "p1", networkKey = "wifi", windowMillis = 20_000)
        assertNull(monitor.onSample(s, listOf("p1"), 1_000L).jitterMillis)
        assertNull(monitor.onSample(s.copy(latencyMillis = 180), listOf("p1"), 2_000L).jitterMillis)
        assertEquals(60, monitor.onSample(s.copy(latencyMillis = 120), listOf("p1"), 3_000L).jitterMillis)
        assertFalse(monitor.onSample(s, listOf("p1"), 4_000L).jitterMillis == null)
    }
}
