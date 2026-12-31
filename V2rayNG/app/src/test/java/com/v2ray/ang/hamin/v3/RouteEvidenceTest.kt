package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.engine.EngineSample
import com.v2ray.ang.hamin.v3.engine.RouteEvidence
import com.v2ray.ang.hamin.v3.engine.V3EngineMonitor
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RouteEvidenceTest {
    private val routes = listOf("one", "two")
    private val good = EngineSample(
        running = true, profileId = "one", networkKey = "cell:43211", successCount = 1,
        latencyMillis = 12, bytesUp = 1024, bytesDown = 4096, dnsResolved = true, windowMillis = 20000,
    )

    @Test fun separatesCarriersWithoutACommonUnknownBucket() {
        assertNotEquals(RouteEvidence.cellular("43211"), RouteEvidence.cellular("43235"))
        for (bad in listOf(null, "", "00000", "1234", "wifi", "1234567", "432|1")) {
            assertEquals("", RouteEvidence.cellular(bad))
        }
    }

    @Test fun wifiScopedToBootAndNetwork() {
        val first = RouteEvidence.local(true, 42, 101)
        assertNotEquals(first, RouteEvidence.local(true, 43, 101))
        assertNotEquals(first, RouteEvidence.local(true, 42, 102))
        assertNotEquals(first, RouteEvidence.local(false, 42, 101))
        assertEquals("", RouteEvidence.local(true, -1, 101))
    }

    @Test fun trialNeedsResponseAndStablePath() {
        assertFalse(RouteEvidence.usableTrial("a", "a", 3, 0))
        assertFalse(RouteEvidence.usableTrial("a", "b", 3, 1000))
        assertFalse(RouteEvidence.usableTrial("", "", 3, 1000))
        assertFalse(RouteEvidence.usableTrial("a", "a", 0, 1000))
        assertTrue(RouteEvidence.usableTrial("a", "a", 3, 1000))
    }

    @Test fun handoverDropsFailureStreakAndKeepsIpAlert() {
        val monitor = V3EngineMonitor()
        val stalled = good.copy(bytesDown = 0, exitIp = "192.0.2.1")
        monitor.onSample(stalled, routes, 20000)
        val next = monitor.onSample(stalled.copy(networkKey = "wifi:42:101", exitIp = "192.0.2.2"), routes, 40000)
        assertNull(next.switchToProfileId)
        assertTrue(next.ipLock!!.alert)
    }

    @Test fun unknownAndIdleDoNotImproveRank() {
        assertNull(V3EngineMonitor().onSample(good.copy(networkKey = ""), routes, 1).observation)
        assertNull(V3EngineMonitor().onSample(good.copy(bytesUp = 0, bytesDown = 0), routes, 1).observation)
    }

    @Test fun dnsFailureCannotBoostRankEvenWhenPingWorks() {
        val result = V3EngineMonitor().onSample(good.copy(dnsResolved = false, throughputKbps = 1000), routes, 1)
        assertEquals(1, result.observation?.failCount)
        assertEquals(0, result.observation?.successCount)
        assertNull(result.observation?.throughputKbps)
    }
}
