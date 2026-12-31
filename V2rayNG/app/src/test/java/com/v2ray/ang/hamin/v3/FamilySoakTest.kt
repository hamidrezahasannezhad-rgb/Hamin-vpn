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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Virtual clock and synthetic readings. No device traffic, real tunnels or wall-clock delays. */
class FamilySoakTest {
    private val start = 1_800_000_000_000L
    private val profiles = listOf("alpha", "beta", "gamma")

    @Test fun fourDaysOfHourlyOutagesRespectConfirmationCooldownAndAttemptBudget() {
        val config = FailoverConfig(
            maxAttemptsPerWindow = 2,
            windowMillis = 600_000L,
            cooldownMillis = 120_000L,
            confirmFailures = 2,
        )
        val monitor = V3EngineMonitor(config)
        var current = profiles.first()
        val interval = 20_000L
        repeat(4 * 24) { hour ->
            val network = if (hour % 2 == 0) "cell-a" else "wifi-b"
            // Five minutes on cellular and twelve on Wi-Fi, spanning a second attempt window.
            val outageTicks = if (hour % 2 == 0) 15 else 36
            val switches = mutableListOf<Int>()
            repeat(180) { tick ->
                val stalled = tick < outageTicks
                val sample = EngineSample(
                    running = true,
                    latencyMillis = 45 + tick % 8,
                    successCount = 1,
                    bytesUp = 4096L,
                    bytesDown = if (stalled) 0L else 8192L,
                    dnsResolved = true,
                    profileId = current,
                    networkKey = network,
                    hourOfDay = hour % 24,
                    windowMillis = interval,
                )
                val result = monitor.onSample(sample, profiles, start + (hour * 180 + tick) * interval)
                if (stalled) {
                    assertEquals(HealthState.CONNECTED_NO_DATA, result.assessment.state)
                    result.switchToProfileId?.let { next ->
                        assertTrue(next in profiles && next != current)
                        switches.add(tick)
                        current = next
                    }
                } else {
                    assertTrue(result.failover is FailoverDecision.Healthy)
                    assertNull(result.switchToProfileId)
                }
            }
            // First switch after two failures, another after 120 s, then none until 600 s from first.
            assertEquals(if (outageTicks == 15) listOf(1, 7) else listOf(1, 7, 31), switches, "hour=$hour")
        }
    }

    @Test fun fourDaysOfOppositeRoutePreferencesSurviveHourlyReloadsAndBoundedStorage() {
        var history = emptyList<NetworkObservation>()
        val networks = listOf("cell-a", "wifi-b")
        val versions = mapOf("alpha" to 1, "beta" to 1)
        repeat(4 * 24) { hour ->
            val now = start + hour * 3_600_000L
            val part = NetworkMemory.dayPart(hour % 24)
            for (network in networks) {
                for (id in versions.keys) {
                    val fast = (id == "alpha") == (network == "cell-a")
                    val observation = NetworkObservation(
                        network, part, id, 1, 1, 0, if (fast) 110 else 15, 0, now,
                        throughputKbps = if (fast) 3200 + hour else 80 + hour,
                    )
                    history = V3ObservationStore.merge(history, observation, now)
                }
            }
            val restored = V3ObservationStore.decode(V3ObservationStore.encode(history))
            assertEquals(history, restored)
            assertTrue(restored.size <= V3ObservationStore.MAX_ENTRIES)
            history = restored
            for (network in networks) {
                val ranks = NetworkMemory.rank(history, MemoryQuery(network, part, versions, now))
                assertEquals(if (network == "cell-a") listOf("alpha", "beta") else listOf("beta", "alpha"),
                    ranks.map { it.profileId })
                assertTrue(ranks.last().slowRealTraffic)
            }
        }
    }

    @Test fun historyExcludesWrongVersionNetworkPeriodFutureExpiredAndRemovedProfiles() {
        val valid = NetworkObservation("cell-a", DayPart.DAY, "alpha", 2, 1, 0, 200, 0, start)
        val tempting = valid.copy(successCount = 100, latencyMillis = 1, throughputKbps = 9000)
        val records = listOf(
            valid,
            tempting.copy(profileVersion = 1),
            tempting.copy(networkKey = "wifi-b"),
            tempting.copy(dayPart = DayPart.NIGHT),
            tempting.copy(observedAtMillis = start + 1),
            tempting.copy(observedAtMillis = start - NetworkMemory.DEFAULT_TTL_MILLIS - 1),
            tempting.copy(profileId = "removed"),
        )
        val query = MemoryQuery("cell-a", DayPart.DAY, mapOf("alpha" to 2), start)
        val reloaded = V3ObservationStore.decode(V3ObservationStore.encode(records))
        assertEquals(NetworkMemory.rank(listOf(valid), query), NetworkMemory.rank(reloaded, query))
        assertTrue(NetworkMemory.rank(reloaded, query.copy(profileVersions = mapOf("alpha" to 3))).isEmpty())
    }
}
