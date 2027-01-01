package com.v2ray.ang.hamin.v3

import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.hamin.v3.engine.EngineSample
import com.v2ray.ang.hamin.v3.engine.TransferWindow
import com.v2ray.ang.hamin.v3.engine.V3EngineMonitor
import com.v2ray.ang.hamin.v3.memory.*
import com.v2ray.ang.hamin.v3.routing.*
import com.v2ray.ang.hamin.v3.select.*
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

class SmartEngineTest {
    private val now = 1_800_000_000_923L
    private val sample = TestSample(31, now, true, "round", "test")

    @Test fun storageAndIpcShareIdentityWithoutCollapsingAdjacentTests() {
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(RealPingResult("p", sample)) }
        val ipc = ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() as RealPingResult }
        val history = TestHistory.decode(TestHistory.encode(listOf(sample)))
        assertEquals(history, TestHistory.append(history, ipc.sample, now))
        val independent = listOf(sample.copy(roundId = "next"), sample.copy(testId = "other"))
        val all = independent.fold(history) { h, s -> TestHistory.append(h, s, now) }
        assertEquals(history + independent, TestHistory.decode(TestHistory.encode(all)))
    }

    @Test fun legacySecondsAreHistoricalOnlyAndInvalidEntriesAreIgnored() {
        val legacy = TestHistory.decode("r:42:1800000000;t:-1:1799999999;r:9:9223372036854775807;r2:2:3::")
        assertEquals(2, legacy.size)
        assertEquals(now - 923, legacy.last().atMillis)
        assertEquals(legacy, TestHistory.decode(TestHistory.encode(legacy)))
        val mixed = legacy + sample.copy(roundId = "unrelated") + sample.copy(real = false)
        val c = SelectionCandidate("p", history = mixed)
        assertNull(BestServerSelector.score(c, now, 0, roundId = "round"))
        assertNull(BestServerSelector.score(c.copy(history = mixed + sample.copy(delayMillis = -1)), now, 0, roundId = "round"))
        assertNotNull(BestServerSelector.score(c.copy(history = mixed + sample), now, now, roundId = "round"))
    }

    private fun warm() = (1..12).map {
        val id = "p$it"
        SelectionCandidate(id, memory = MemoryCandidate(id, 50.0 + it, 4, 100, 100, false, 2000))
    }

    @Test fun shortlistOnlyUsesFiveTrustedDistinctPathsAndPreservesFavorites() {
        val all = warm()
        assertEquals(listOf("p12","p11","p10","p9","p8"), BestServerSelector.planTests(all + all, now))
        val sparse = all.take(4) + all.drop(4).map { it.copy(memory = null) }
        val m = all[4].memory!!
        for (invalid in listOf(m.copy(needsRevalidation = true), m.copy(slowRealTraffic = true),
            m.copy(ageMillis = -1), m.copy(ageMillis = 86_400_001), m.copy(recentSuccesses = 2),
            m.copy(profileId = "other"), m.copy(score = Double.NaN))) {
            val candidates = sparse.map { if (it.guid == "p5") it.copy(memory = invalid) else it }
            assertEquals(all.map { it.guid }, BestServerSelector.planTests(candidates, now))
        }
        val fav = all.first().copy(favorite = true)
        assertEquals("p1", BestServerSelector.planTests(listOf(fav) + all.drop(1), now, preferFavorites = true).first())
        assertEquals(12, BestServerSelector.planTests(listOf(fav.copy(memory = null)) + all.drop(1), now, preferFavorites = true).size)
    }

    @Test fun onlyVerifiedRecentTransfersOnMatchingCarrierAndPeriodCount() {
        val good = NetworkObservation("cell:43211", DayPart.DAY, "p", 2, 1, 0, 50, 0, now, 2000)
        val q = MemoryQuery(good.networkKey, good.dayPart, mapOf("p" to 2), now)
        val obs = listOf(good, good.copy(networkKey = "cell:43235"), good.copy(dayPart = DayPart.NIGHT),
            good.copy(profileVersion = 3), good.copy(observedAtMillis = now - 86_400_001),
            good.copy(successCount = 0, failCount = 1, throughputKbps = 99999))
        val ranked = NetworkMemory.rank(obs, q).single()
        assertEquals(1, ranked.recentSuccesses)
        assertEquals(2000, ranked.throughputKbps)
        assertTrue(ranked.needsRevalidation)
        assertTrue(NetworkMemory.rank(listOf(good.copy(networkKey = "")), q.copy(networkKey = "")).isEmpty())
    }

    @Test fun idleProbesCannotVerifyStabilityOrImproveMemory() {
        val monitor = V3EngineMonitor()
        val idle = EngineSample(true, 20, null, 1, 0, 0, 0, true, profileId = "p", networkKey = "wifi")
        repeat(10) {
            val tick = monitor.onSample(idle, listOf("p"), now + it)
            assertNull(tick.observation)
            assertNull(tick.stability)
            assertNull(tick.switchToProfileId)
        }
    }

    @Test fun speedUsesReceivedBytesAndMonotonicDurationAndOutagesAccumulate() {
        val w = TransferWindow(100, 0L to 100L, "wifi")
        w.record(1100, 4_000_000L to 125100L, "wifi", 40)
        w.record(3100, 8_000_000L to 125100L, "wifi", 40)
        w.record(4100, 9_000_000L to 250100L, "wifi", 60)
        val m = w.measurement()
        assertEquals(TrialStatus.VERIFIED, m.status)
        assertEquals(500, m.throughputKbps)
        assertEquals(2, m.outageSeconds)
        assertEquals(2, m.successCount)
        assertEquals(1, m.failCount)
        assertEquals(50, m.latencyMillis)
        assertNull(m.jitterMillis)
        assertEquals(Int.MAX_VALUE, TransferWindow.downloadKbps(Long.MAX_VALUE, 1))
        assertNull(TransferWindow.downloadKbps(1000, 0))
    }

    @Test fun probeBytesAreExcludedAndAnIdleIntervalIsNotAnOutage() {
        val w = TransferWindow(0, 0L to 0L, "wifi")
        w.record(1000, 400L to 800L, "wifi", 12, afterProbe = 400L to 800L)
        assertNull(w.measurement().throughputKbps)
        assertEquals(0, w.measurement().outageSeconds)
        assertFalse(w.measurement().dataVerified)
        w.record(2500, 900L to 251600L, "wifi", 14, afterProbe = 800L to 1600L, afterProbeAt = 1500)
        assertEquals(1000, w.measurement().throughputKbps)
    }

    @Test fun resetHandoverOrStalledLastSampleCannotVerify() {
        for (reason in listOf("reset", "handover", "stall", "time")) {
            val w = TransferWindow(100, 100L to 100L, "a")
            w.record(if (reason == "time") 99 else 1100, 120L to (if (reason == "reset") 0L else 200L),
                if (reason == "handover") "b" else "a", 30)
            w.record(2100, 130L to (if (reason == "stall") 200L else 300L), "a", 30)
            assertFalse(w.measurement().dataVerified, reason)
        }
    }

    private inner class Actions : BestConnectActions {
        val plans = mutableListOf<List<String>>()
        var restores = 0
        var probes = 0
        var failFirstRound = false
        var delays = emptyMap<String, Long>()
        var probe: (String) -> ConnectionTestResult = { ConnectionTestResult(50, profileId = it, receivedBytes = 100) }
        override suspend fun testRealDelay(guids: List<String>): String {
            plans += guids
            return "r${plans.size}"
        }
        override suspend fun candidatesAfterTest() = plans.last().map {
            val delay = if (failFirstRound && plans.size == 1) -1L else delays[it] ?: 30L
            SelectionCandidate(it, history = listOf(sample.copy(delayMillis = delay, roundId = "r${plans.size}")))
        }
        override suspend fun connect(guid: String) = true
        override suspend fun verify(guid: String): ConnectionTestResult {
            probes++
            return probe(guid)
        }
        override suspend fun restorePrevious() { restores++ }
    }

    @Test fun fiveWayComparisonRejectsFastestPingWhenItHasNoReturnTraffic() = runTest {
        val actions = Actions().apply {
            delays = mapOf("p12" to 90L, "p11" to 20L, "p10" to 140L, "p9" to -1L, "p8" to 60L)
            probe = { id ->
                ConnectionTestResult(delays.getValue(id), profileId = id, receivedBytes = if (id == "p11") 0 else 8192)
            }
        }
        val scope = warm()
        val original = scope.toList()
        val result = BestConnector.run(scope, actions, { now }) as BestConnectResult.Connected
        assertEquals(listOf("p12", "p11", "p10", "p9", "p8"), actions.plans.single())
        assertEquals(listOf("p11", "p8"), result.tried)
        assertEquals("p8", result.chosen.guid)
        assertEquals(4, actions.probes)
        assertEquals(original, scope)
    }

    @Test fun failedShortlistExpandsWithinBudgetAndVerifiesTwice() = runTest {
        val actions = Actions().apply { failFirstRound = true }
        val result = BestConnector.run(warm(), actions, { now }, maxTests = 9)
        assertTrue(result is BestConnectResult.Connected)
        assertEquals(listOf(5, 4), actions.plans.map { it.size })
        assertEquals(9, actions.plans.flatten().distinct().size)
        assertEquals(2, actions.probes)
        assertEquals(0, actions.restores)
    }

    @Test fun pingOnlyWrongProfileLostResponseAndPersistentWeaknessRestoreOnce() = runTest {
        for (reason in listOf("ping", "wrong", "lost", "weak")) {
            val actions = Actions()
            actions.probe = { id ->
                ConnectionTestResult(if (reason == "weak") 1500 else 50,
                    profileId = if (reason == "wrong") "other" else id,
                    receivedBytes = if (reason == "ping" || (reason == "lost" && actions.probes > 1)) 0 else 1024)
            }
            val result = BestConnector.run(warm().take(1), actions, { now })
            assertTrue(result is BestConnectResult.Failed, reason)
            assertEquals(1, actions.restores)
        }
    }

    @Test fun cancellationDoesNotIssueANewSwitch() = runTest {
        val actions = Actions().apply { probe = { throw CancellationException() } }
        try {
            BestConnector.run(warm(), actions, { now })
            fail<Unit>("Expected cancellation")
        } catch (_: CancellationException) {
            assertEquals(0, actions.restores)
            assertEquals(1, actions.probes)
        }
    }

    @Test fun rollbackRefusesChangesToRoutingOrKillSwitch() {
        val before = RoutingPolicy(true, routingRules = "a", lockdown = true)
        for (changed in listOf(before.copy(killSwitchEnabled = false), before.copy(routingRules = "b"),
            before.copy(lockdown = false), before.copy(routeOnly = true), before.copy(domainStrategy = "new"), before.copy(rootMode = true),
            before.copy(bypassLan = "2"), before.copy(blockedPackages = setOf("app")))) {
            assertTrue(SecureRoutingGuard.validate(before, changed, ChangeKind.PROFILE) is GuardResult.Rejected)
        }
    }
}
