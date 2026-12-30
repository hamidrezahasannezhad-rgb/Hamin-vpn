package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.engine.EngineSample
import com.v2ray.ang.hamin.v3.engine.V3EngineMonitor
import com.v2ray.ang.hamin.v3.engine.V3ObservationStore
import com.v2ray.ang.hamin.v3.failover.FailoverConfig
import com.v2ray.ang.hamin.v3.failover.FailoverDecision
import com.v2ray.ang.hamin.v3.health.HealthState
import com.v2ray.ang.hamin.v3.memory.DayPart
import com.v2ray.ang.hamin.v3.memory.MemoryQuery
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.memory.NetworkObservation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3EngineMonitorTest {
    private val candidates = listOf("p1", "p2", "p3")
    private val config = FailoverConfig(maxAttemptsPerWindow = 2, windowMillis = 600_000, cooldownMillis = 0, confirmFailures = 2)

    private fun sample(
        running: Boolean = true,
        latency: Int? = 120,
        bytesUp: Long? = 100,
        bytesDown: Long? = 2048,
        dns: Boolean? = true,
        exitIp: String? = "198.51.100.7",
        exitCountry: String? = "IR",
        profileId: String? = "p1",
    ) = EngineSample(
        running = running,
        latencyMillis = latency,
        jitterMillis = 20,
        successCount = if (latency != null) 1 else 0,
        failCount = if (latency != null) 0 else 1,
        bytesUp = bytesUp,
        bytesDown = bytesDown,
        dnsResolved = dns,
        exitIp = exitIp,
        exitCountry = exitCountry,
        profileId = profileId,
        networkKey = "wifi",
        hourOfDay = 9,
    )

    @Test fun latencySuccessWithZeroTunnelBytesIsConnectedNoData() {
        val monitor = V3EngineMonitor(config)
        val tick = monitor.onSample(sample(bytesUp = 0, bytesDown = 0), candidates, 1_000L)
        assertEquals(HealthState.CONNECTED_NO_DATA, tick.assessment.state)
        assertEquals("data", tick.assessment.failedStage)
        assertTrue(tick.failover is FailoverDecision.NotConfirmed)
        assertNull(tick.switchToProfileId)
        assertEquals(1, tick.observation?.successCount)
        assertEquals(DayPart.MORNING, tick.observation?.dayPart)
    }

    @Test fun noDataOrDisconnectTriggersFailoverOnlyAfterConfirmation() {
        val monitor = V3EngineMonitor(config)
        val bad = sample(bytesUp = 0, bytesDown = 0)
        val first = monitor.onSample(bad, candidates, 1_000L)
        assertTrue(first.failover is FailoverDecision.NotConfirmed)
        val second = monitor.onSample(bad, candidates, 2_000L)
        assertTrue(second.failover is FailoverDecision.Switch)
        assertEquals("p2", second.switchToProfileId)

        // Next sample reports the new profile; a third failure moves on to p3.
        val onP2 = monitor.onSample(sample(running = false, latency = null, profileId = "p2"), candidates, 3_000L)
        assertEquals(HealthState.DISCONNECTED, onP2.assessment.state)
        assertTrue(onP2.failover is FailoverDecision.NotConfirmed)
        val onP2Again = monitor.onSample(sample(running = false, latency = null, profileId = "p2"), candidates, 4_000L)
        assertTrue(onP2Again.failover is FailoverDecision.Switch)
        assertEquals("p3", onP2Again.switchToProfileId)
    }

    @Test fun healthySampleResetsFailuresAndBuildsStability() {
        val monitor = V3EngineMonitor(FailoverConfig(confirmFailures = 2))
        val first = monitor.onSample(sample(running = false, latency = null), candidates, 1_000L)
        assertEquals(HealthState.DISCONNECTED, first.assessment.state)
        var tick = monitor.onSample(sample(), candidates, 2_000L)
        assertTrue(tick.failover is FailoverDecision.Healthy)
        assertEquals(HealthState.HEALTHY, tick.assessment.state)
        assertNotNull(tick.stability)
        assertFalse(tick.stability!!.verified)
        for (i in 1..5) {
            tick = monitor.onSample(sample(), candidates, 2_000L + i * 1_000L)
        }
        assertTrue(tick.stability!!.verified)
        assertTrue(tick.stability!!.value in 80..100)
    }

    @Test fun notRunningSampleIsDisconnectedWithNoObservation() {
        val monitor = V3EngineMonitor()
        val tick = monitor.onSample(EngineSample(running = false, profileId = "p1", networkKey = "wifi"), candidates, 1_000L)
        assertEquals(HealthState.DISCONNECTED, tick.assessment.state)
        assertEquals("server", tick.assessment.failedStage)
        assertNull(tick.stability)
        assertNull(tick.observation)
        assertNull(tick.ipLock)
    }

    @Test fun disconnectBeforeReconnectLowersStabilityScore() {
        val monitor = V3EngineMonitor(FailoverConfig(confirmFailures = 5))
        val fresh = V3EngineMonitor(FailoverConfig(confirmFailures = 5))
        // One running sample, one drop, then a reconnect with five healthy samples.
        monitor.onSample(sample(), candidates, 1_000L)
        monitor.onSample(sample(running = false, latency = null, profileId = "p1"), candidates, 2_000L)
        var withDrop = monitor.onSample(sample(), candidates, 3_000L)
        var withoutDrop = fresh.onSample(sample(), candidates, 3_000L)
        for (i in 1..5) {
            withDrop = monitor.onSample(sample(), candidates, 3_000L + i * 1_000L)
            withoutDrop = fresh.onSample(sample(), candidates, 3_000L + i * 1_000L)
        }
        assertTrue(withDrop.stability!!.verified)
        assertTrue(withoutDrop.stability!!.verified)
        // The reconnect keeps the drop in the session, so its score is lower than an uninterrupted session.
        assertTrue(withDrop.stability!!.value < withoutDrop.stability!!.value)
        assertTrue(withoutDrop.stability!!.value - withDrop.stability!!.value >= 5)
    }

    @Test fun ipLockReportsChangeAndKeepsBaseline() {
        val monitor = V3EngineMonitor()
        val first = monitor.onSample(sample(), candidates, 1_000L)
        assertEquals("baseline", first.ipLock?.messageKey)
        assertFalse(first.ipLock!!.alert)
        val same = monitor.onSample(sample(), candidates, 2_000L)
        assertEquals("unchanged", same.ipLock?.messageKey)
        val changed = monitor.onSample(sample(exitIp = "203.0.113.9"), candidates, 3_000L)
        assertTrue(changed.ipLock!!.alert)
        assertEquals("ip_changed", changed.ipLock!!.messageKey)
        val badSample = monitor.onSample(sample(exitIp = ""), candidates, 4_000L)
        assertNull(badSample.ipLock)
    }

    @Test fun observationStoreRoundTripMergeAndRanking() {
        val now = 50_000_000L
        val other = NetworkObservation("wifi", DayPart.MORNING, "p2", 4, 9, 1, 180, 0, now - 100_000L)
        val added = NetworkObservation("wifi", DayPart.MORNING, "p1", 4, 10, 0, 90, 0, now)
        var obs = V3ObservationStore.merge(listOf(other), added, now)
        val text = V3ObservationStore.encode(obs)
        val decoded = V3ObservationStore.decode(text)
        assertEquals(2, decoded.size)
        assertEquals(added, decoded.last())
        assertEquals(other, decoded.first())
        val ranked = NetworkMemory.rank(decoded, MemoryQuery("wifi", DayPart.MORNING, mapOf("p1" to 4, "p2" to 4), now))
        assertEquals(listOf("p1", "p2"), ranked.map { it.profileId })
        assertTrue(V3ObservationStore.decode("bad|line").isEmpty())
        assertTrue(V3ObservationStore.decode("x|NOPE|p1|1|1|0|10|0|1").isEmpty())
        assertTrue(V3ObservationStore.decode(null).isEmpty())
        assertTrue(V3ObservationStore.decode("").isEmpty())
        val stale = other.copy(observedAtMillis = now - NetworkMemory.DEFAULT_TTL_MILLIS - 1)
        assertEquals(1, V3ObservationStore.merge(listOf(stale), added, now).size)
        val many = (1..10).map { other.copy(observedAtMillis = now - it * 1000L) }
        assertEquals(3, V3ObservationStore.merge(many, added, now, maxEntries = 3).size)
        assertEquals(added, V3ObservationStore.merge(many, added, now, maxEntries = 3).last())
        // Pipe and line breaks cannot break the record format.
        val tricky = added.copy(networkKey = "a|b\nc")
        val cleaned = V3ObservationStore.decode(V3ObservationStore.encode(listOf(tricky))).single().networkKey
        assertEquals("a_b c", cleaned)
        assertFalse(cleaned.contains('|'))
    }
}
