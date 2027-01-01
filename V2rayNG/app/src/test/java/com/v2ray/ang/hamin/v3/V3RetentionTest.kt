package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.engine.V3ObservationStore
import com.v2ray.ang.hamin.v3.memory.DayPart
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.memory.NetworkObservation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3RetentionTest {
    private val day = 86_400_000L
    private val first = NetworkObservation("cell", DayPart.DAY, "A", 1, 2, 1, 150, 25, day, 1000)

    @Test fun busyNetworkCannotEraseSparseHistoryOrMultiplyMeasurements() {
        val distinct = listOf(
            first,
            first.copy(networkKey = "other"),
            first.copy(dayPart = DayPart.EVENING),
            first.copy(profileId = "B"),
            first.copy(profileVersion = 2),
        )
        var history = distinct
        repeat(4) { d ->
            repeat(360) { tick ->
                val now = (d + 2) * day + tick * 20_000L
                history = V3ObservationStore.merge(history, first.copy(observedAtMillis = now), now)
            }
            history = V3ObservationStore.decode(V3ObservationStore.encode(history))
            assertEquals(V3ObservationStore.MAX_ENTRIES, history.size)
            assertEquals(distinct, history.take(distinct.size))
            assertEquals((1L..d + 2L).toSet(), history.map { it.observedAtMillis / day }.toSet())
            assertTrue(history.all { it.successCount == 2 && it.failCount == 1 && it.outageSeconds == 25 })
            assertEquals(history, V3ObservationStore.merge(history, null, history.last().observedAtMillis))
        }
    }

    @Test fun aBusyRouteDoesNotEvictTheThreeLatestSamplesOfEachAlternative() {
        val sparse = (1..5).flatMap { id ->
            (1..4).map { first.copy(profileId = "p$id", observedAtMillis = day + it) }
        }
        val busy = (1..300).map { first.copy(profileId = "busy", observedAtMillis = day + 100 + it) }
        val result = V3ObservationStore.merge(sparse + busy, null, day + 500)
        for (id in 1..5) {
            assertEquals(listOf(day + 2, day + 3, day + 4), result.filter { it.profileId == "p$id" }.map { it.observedAtMillis })
        }
        assertEquals(V3ObservationStore.MAX_ENTRIES, result.size)
    }

    @Test fun recentBucketsWinUnderPressureAndTiesFavorLatestArrival() {
        val records = listOf(first, first.copy(profileId = "B"), first.copy(profileId = "C"))
        assertEquals(records.takeLast(2), V3ObservationStore.merge(records, null, day, maxEntries = 2))
        assertTrue(V3ObservationStore.merge(records, first, day, maxEntries = 0).isEmpty())
    }

    @Test fun expiryAppliesToStoredAndIncomingSamplesAndOldFormatsRemainReadable() {
        val now = day + NetworkMemory.DEFAULT_TTL_MILLIS
        val old = V3ObservationStore.decode("cell|DAY|A|1|2|1|150|25|$day").single()
        assertEquals(first.copy(throughputKbps = null), old)
        assertEquals(listOf(old), V3ObservationStore.merge(listOf(old), first.copy(observedAtMillis = now + 1), now))
        assertTrue(V3ObservationStore.merge(listOf(old), first, now + 1).isEmpty())
        assertTrue(V3ObservationStore.merge(emptyList(), first.copy(networkKey = ""), day).isEmpty())
    }
}
