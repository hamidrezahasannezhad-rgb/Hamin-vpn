package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.failover.FailoverConfig
import com.v2ray.ang.hamin.v3.failover.FailoverDecision
import com.v2ray.ang.hamin.v3.failover.FailoverPolicy
import com.v2ray.ang.hamin.v3.failover.FailoverState
import com.v2ray.ang.hamin.v3.health.Confidence
import com.v2ray.ang.hamin.v3.health.ConnectionHealth
import com.v2ray.ang.hamin.v3.health.HealthState
import com.v2ray.ang.hamin.v3.health.RealConnectProbe
import com.v2ray.ang.hamin.v3.health.StabilityInput
import com.v2ray.ang.hamin.v3.health.StabilityScorer
import com.v2ray.ang.hamin.v3.health.StageStatus
import com.v2ray.ang.hamin.v3.memory.DayPart
import com.v2ray.ang.hamin.v3.memory.MemoryQuery
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.memory.NetworkObservation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3CoreTest {
    private val ok = RealConnectProbe(StageStatus.OK, StageStatus.OK, StageStatus.OK, StageStatus.OK)

    @Test fun healthyNeedsAllFourStagesAndGoodNumbers() {
        val a = ConnectionHealth.assess(ok, 120, 30, 0.95)
        assertEquals(HealthState.HEALTHY, a.state)
        assertTrue(a.evidenceSufficient)
        assertNull(a.failedStage)
    }

    @Test fun singleFailedDestinationIsNotAFullDisconnect() {
        val dns = ConnectionHealth.assess(ok.copy(dns = StageStatus.FAILED), 120, 30, 0.95)
        assertEquals(HealthState.CONNECTED_NO_DATA, dns.state)
        assertEquals("dns", dns.failedStage)
        val data = ConnectionHealth.assess(ok.copy(dataTransfer = StageStatus.FAILED), 120, 30, 0.95)
        assertEquals(HealthState.CONNECTED_NO_DATA, data.state)
        assertEquals("data", data.failedStage)
    }

    @Test fun downTunnelOrServerIsDisconnected() {
        assertEquals(HealthState.DISCONNECTED, ConnectionHealth.assess(ok.copy(tunnelUp = StageStatus.FAILED), 100, 10, 1.0).state)
        assertEquals(HealthState.DISCONNECTED, ConnectionHealth.assess(ok.copy(serverReachable = StageStatus.FAILED), 100, 10, 1.0).state)
    }

    @Test fun latencySuccessWithoutDataTransferIsConnectedNoData() {
        val noBytes = ConnectionHealth.buildProbe(
            latencyTestPassed = true, tunnelUp = true, dnsResolved = true, bytesUp = 0, bytesDown = 0,
        )
        assertEquals(StageStatus.FAILED, noBytes.dataTransfer)
        val a = ConnectionHealth.assess(noBytes, 120, 30, 0.95)
        assertEquals(HealthState.CONNECTED_NO_DATA, a.state)
        assertEquals("data", a.failedStage)
        assertTrue(a.evidenceSufficient)

        val oneWayNull = ConnectionHealth.buildProbe(true, true, true, bytesUp = 0, bytesDown = null)
        assertEquals(HealthState.CONNECTED_NO_DATA, ConnectionHealth.assess(oneWayNull, 120, 30, 0.95).state)
        assertEquals(StageStatus.UNKNOWN, ConnectionHealth.dataTransferStatus(null, null))

        val withBytes = ConnectionHealth.buildProbe(true, true, true, bytesUp = 512, bytesDown = 4096)
        assertEquals(StageStatus.OK, withBytes.dataTransfer)
        assertEquals(HealthState.HEALTHY, ConnectionHealth.assess(withBytes, 120, 30, 0.95).state)

        val latencyFailed = ConnectionHealth.buildProbe(false, true, true, 0, 0)
        assertEquals(HealthState.DISCONNECTED, ConnectionHealth.assess(latencyFailed, 120, 30, 0.95).state)
    }

    @Test fun unknownDataIsNeverCalledHealthy() {
        val a = ConnectionHealth.assess(ok.copy(dataTransfer = StageStatus.UNKNOWN), 100, 10, 1.0)
        assertEquals(HealthState.CONNECTED_NO_DATA, a.state)
        assertFalse(a.evidenceSufficient)
    }

    @Test fun weakOnLatencyJitterOrLoss() {
        assertEquals(HealthState.WEAK, ConnectionHealth.assess(ok, 900, 20, 0.95).state)
        assertEquals(HealthState.WEAK, ConnectionHealth.assess(ok, 120, 250, 0.95).state)
        assertEquals(HealthState.WEAK, ConnectionHealth.assess(ok, 120, 20, 0.6).state)
    }

    @Test fun stabilityNeedsSamplesAndScoresZeroToHundred() {
        val base = StabilityInput(0.95, 120, 30, 0, 600, 4, 1000L)
        val low = StabilityScorer.score(base)
        assertFalse(low.verified)
        assertEquals(Confidence.LOW, low.confidence)
        val good = StabilityScorer.score(base.copy(sampleCount = 12))
        assertTrue(good.verified)
        assertEquals(Confidence.MEDIUM, good.confidence)
        assertTrue(good.value in 80..100)
        val bad = StabilityScorer.score(base.copy(sampleCount = 40, successRatio = 0.2, latencyMillis = 1400, jitterMillis = 450, disconnectCount = 4, uptimeSeconds = 60))
        assertTrue(bad.value < good.value - 30)
        assertTrue(bad.value in 0..100)
    }

    @Test fun failoverWaitsForConfirmationCooldownAndCap() {
        val cfg = FailoverConfig(maxAttemptsPerWindow = 2, windowMillis = 600_000, cooldownMillis = 120_000, confirmFailures = 2)
        val first = FailoverPolicy.onOutcome(FailoverState(), cfg, healthy = false, nowMillis = 1_000, candidateCount = 3, currentIndex = 0)
        assertTrue(first is FailoverDecision.NotConfirmed)
        val s1 = (first as FailoverDecision.NotConfirmed).state
        val second = FailoverPolicy.onOutcome(s1, cfg, healthy = false, nowMillis = 2_000, candidateCount = 3, currentIndex = 0)
        assertTrue(second is FailoverDecision.Switch)
        assertEquals(1, (second as FailoverDecision.Switch).nextCandidateIndex)
        val s2 = second.state
        val early = FailoverPolicy.onOutcome(s2.copy(consecutiveFailures = 1), cfg, healthy = false, nowMillis = 3_000, candidateCount = 3, currentIndex = 1)
        assertTrue(early is FailoverDecision.Wait)
        assertEquals(122_000L, (early as FailoverDecision.Wait).resumeAtMillis)
        val third = FailoverPolicy.onOutcome(s2.copy(consecutiveFailures = 1), cfg, healthy = false, nowMillis = 200_000, candidateCount = 3, currentIndex = 1)
        assertTrue(third is FailoverDecision.Switch)
        val s3 = (third as FailoverDecision.Switch).state
        assertEquals(2, s3.attemptsUsed)
        val capped = FailoverPolicy.onOutcome(s3.copy(consecutiveFailures = 1), cfg, healthy = false, nowMillis = 400_000, candidateCount = 3, currentIndex = 2)
        assertTrue(capped is FailoverDecision.Exhausted)
    }

    @Test fun healthyResetsFailureCountAndWindowExpires() {
        val cfg = FailoverConfig()
        val recovered = FailoverPolicy.onOutcome(FailoverState(consecutiveFailures = 1, attemptsUsed = 2, windowStartMillis = 0, lastAttemptAtMillis = 500), cfg, healthy = true, nowMillis = 600, candidateCount = 3, currentIndex = 1)
        assertTrue(recovered is FailoverDecision.Healthy)
        assertEquals(0, (recovered as FailoverDecision.Healthy).state.consecutiveFailures)
        val exhausted = FailoverPolicy.onOutcome(FailoverState(consecutiveFailures = 1, attemptsUsed = 2, windowStartMillis = 0, lastAttemptAtMillis = 0), cfg, healthy = false, nowMillis = 700_000, candidateCount = 2, currentIndex = 0)
        assertTrue(exhausted is FailoverDecision.Switch)
    }

    @Test fun memoryRanksByNetworkDayPartProfileVersionAndFreshness() {
        val hour = 9
        assertEquals(DayPart.MORNING, NetworkMemory.dayPart(hour))
        val now = 10_000_000L
        val obs = listOf(
            NetworkObservation("mci", DayPart.MORNING, "p1", 3, 9, 1, 200, 0, now - 3_600_000),
            NetworkObservation("mci", DayPart.MORNING, "p2", 3, 2, 8, 900, 300, now - 3_600_000),
            NetworkObservation("mci", DayPart.EVENING, "p3", 3, 10, 0, 80, 0, now - 60_000),
            NetworkObservation("mobin", DayPart.MORNING, "p4", 3, 10, 0, 60, 0, now - 60_000),
            NetworkObservation("mci", DayPart.MORNING, "p5", 2, 10, 0, 50, 0, now - 60_000),
            NetworkObservation("mci", DayPart.MORNING, "p6", 3, 10, 0, 50, 0, now - 30L * 24 * 3600 * 1000),
        )
        val ranked = NetworkMemory.rank(obs, MemoryQuery("mci", DayPart.MORNING, mapOf("p1" to 3, "p2" to 3, "p3" to 3, "p4" to 3, "p5" to 3, "p6" to 3), now))
        assertEquals(listOf("p1", "p2"), ranked.map { it.profileId })
        assertEquals(DayPart.NIGHT, NetworkMemory.dayPart(5))
        assertEquals(DayPart.MORNING, NetworkMemory.dayPart(6))
        assertEquals(DayPart.NIGHT, NetworkMemory.dayPart(23))
        assertTrue(NetworkMemory.needsRevalidation("mci", "mobin", 1000))
        assertTrue(NetworkMemory.needsRevalidation("mci", "mci", NetworkMemory.DEFAULT_TTL_MILLIS + 1))
        assertFalse(NetworkMemory.needsRevalidation("mci", "mci", 1000))
    }
}
