package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.health.*
import com.v2ray.ang.hamin.v3.select.*
import com.v2ray.ang.hamin.v3.engine.*
import com.v2ray.ang.hamin.v3.memory.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** Same seven probes are runnable against the family-qa base without the new API. */
class BeforeAfterTest {
    private val now = 1_800_000_000_987L
    private val one = TestSample(75, now, true)

    @Test fun millisecondsSurviveReload() {
        assertEquals(now, TestHistory.decode(TestHistory.encode(listOf(one))).single().atMillis)
    }

    @Test fun survivesSameSecondRoundStart() {
        val history = TestHistory.decode(TestHistory.encode(listOf(one)))
        assertNotNull(BestServerSelector.score(SelectionCandidate("a", history = history), now, now - 10L))
    }

    @Test fun sameValueInIndependentTests() {
        assertEquals(2, TestHistory.append(listOf(one), TestSample(75, now + 100L, true), now + 100L).size)
    }

    @Test fun uplinkDoesNotProveTransfer() {
        assertEquals(StageStatus.FAILED, ConnectionHealth.dataTransferStatus(2048, 0))
    }

    @Test fun previousProfileStallDoesNotCarryOver() {
        val monitor = V3EngineMonitor()
        val stall = EngineSample(
            true, 23, null, 1, 0, 2048, 0, true, profileId = "a", networkKey = "cell:43211", windowMillis = 20_000,
        )
        monitor.onSample(stall, listOf("a", "b"), now)
        assertNull(monitor.onSample(stall.copy(profileId = "b"), listOf("a", "b"), now + 20_000L).switchToProfileId)
    }

    @Test fun outageWindowRecorded() {
        val stall = EngineSample(
            true, 23, null, 1, 0, 2048, 0, true, profileId = "a", networkKey = "cell:43211", windowMillis = 20_000,
        )
        assertEquals(20, V3EngineMonitor().onSample(stall, listOf("a", "b"), now).observation?.outageSeconds)
    }

    @Test fun coldAndWarm() {
        val cold = (1..55).map { SelectionCandidate("p$it") }
        val warm = cold.map { it.copy(history = listOf(one), memory = MemoryCandidate(it.guid, 98.0, 10, 75, 10L, false, 3200)) }
        assertEquals(40, BestServerSelector.planTests(cold, now).size)
        assertEquals(5, BestServerSelector.planTests(warm, now).size)
    }
}
