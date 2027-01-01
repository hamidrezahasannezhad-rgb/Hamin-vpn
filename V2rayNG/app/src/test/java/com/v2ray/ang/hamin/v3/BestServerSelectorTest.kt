package com.v2ray.ang.hamin.v3

import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.hamin.v3.memory.MemoryCandidate
import com.v2ray.ang.hamin.v3.select.BestConnectActions
import com.v2ray.ang.hamin.v3.select.BestConnectFailure
import com.v2ray.ang.hamin.v3.select.BestConnectResult
import com.v2ray.ang.hamin.v3.select.BestConnector
import com.v2ray.ang.hamin.v3.select.BestServerSelector
import com.v2ray.ang.hamin.v3.select.SelectionCandidate
import com.v2ray.ang.hamin.v3.select.TestHistory
import com.v2ray.ang.hamin.v3.select.TestSample
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BestServerSelectorTest {
    private val now = 1_800_000_000_000L
    private val roundStart = now - 60_000L
    private val hour = 3600_000L

    private fun real(delay: Long, ago: Long) = TestSample(delay, now - ago, real = true)
    private fun tcp(delay: Long, ago: Long) = TestSample(delay, now - ago, real = false)

    // ---- TestHistory ----

    @Test fun historyRoundTripsAndSkipsBrokenEntries() {
        val samples = listOf(real(120, 3 * hour), tcp(-1, 2 * hour), real(90, 1000))
        val text = TestHistory.encode(samples)
        val decoded = TestHistory.decode(text)
        assertEquals(3, decoded.size)
        assertEquals(listOf(true, false, true), decoded.map { it.real })
        assertEquals(listOf(120L, -1L, 90L), decoded.map { it.delayMillis })
        assertEquals(samples, decoded)
        assertEquals(1, TestHistory.decode("x:1:2;r:abc:5;r:50:100;garbage;;t:1").size)
        assertTrue(TestHistory.decode(null).isEmpty())
        assertTrue(TestHistory.decode("").isEmpty())
    }

    @Test fun historyIsBoundedByCountAndAgeAndDeduplicated() {
        var h = emptyList<TestSample>()
        for (i in 0 until 12) h = TestHistory.append(h, real(100L + i, (12 - i) * hour), now)
        assertEquals(TestHistory.MAX_SAMPLES, h.size)
        assertEquals(111L, h.last().delayMillis)
        val old = TestHistory.append(listOf(real(100, 8 * 24 * hour)), real(80, 0), now)
        assertEquals(listOf(80L), old.map { it.delayMillis })
        val sample = real(80, 2000)
        val dup = TestHistory.append(listOf(sample), sample.copy(), now)
        assertEquals(1, dup.size)
        val differentKind = TestHistory.append(listOf(real(80, 2000)), tcp(80, 0), now)
        assertEquals(2, differentKind.size)
    }

    // ---- scoring ----

    @Test fun onlyFreshSuccessfulRealResultsAreEligible() {
        // TCP-only success is not enough: the selector is not ping-only.
        assertNull(BestServerSelector.score(SelectionCandidate("a", history = listOf(tcp(20, 1000))), now, roundStart))
        // Real success, but from before this round.
        assertNull(BestServerSelector.score(SelectionCandidate("b", history = listOf(real(100, 2 * hour))), now, roundStart))
        // Fresh real failure.
        assertNull(BestServerSelector.score(SelectionCandidate("c", history = listOf(real(100, 2 * hour), real(-1, 1000))), now, roundStart))
        assertNotNull(BestServerSelector.score(SelectionCandidate("d", history = listOf(real(300, 1000))), now, roundStart))
    }

    @Test fun consistentServerBeatsSlightlyFasterFlakyOne() {
        val consistent = SelectionCandidate("steady", history = listOf(real(260, 5 * hour), real(250, 3 * hour), real(255, 2 * hour), real(250, 1000)))
        val flaky = SelectionCandidate("flaky", history = listOf(real(-1, 5 * hour), real(-1, 3 * hour), real(-1, 2 * hour), real(200, 1000)))
        val ranked = BestServerSelector.rank(listOf(flaky, consistent), now, roundStart)
        assertEquals(listOf("steady", "flaky"), ranked.map { it.guid })
        assertTrue(ranked[1].recentFailures == 3)
    }

    @Test fun lowerRealDelayWinsWhenEvidenceIsEqual() {
        val fast = SelectionCandidate("fast", history = listOf(real(150, 1000)))
        val slow = SelectionCandidate("slow", history = listOf(real(900, 1000)))
        assertEquals(listOf("fast", "slow"), BestServerSelector.rank(listOf(slow, fast), now, roundStart).map { it.guid })
    }

    @Test fun jitterPenalizesUnstableDelay() {
        val stable = SelectionCandidate("stable", history = listOf(real(300, 3 * hour), real(310, 2 * hour), real(300, hour), real(305, 1000)))
        val jumpy = SelectionCandidate("jumpy", history = listOf(real(100, 3 * hour), real(700, 2 * hour), real(80, hour), real(290, 1000)))
        val s = BestServerSelector.score(stable, now, roundStart)!!
        val j = BestServerSelector.score(jumpy, now, roundStart)!!
        assertNotNull(s.jitterMillis)
        assertTrue(j.jitterMillis!! > 200)
        assertTrue(s.score > j.score, "stable ${s.score} vs jumpy ${j.score}")
        // Too few samples: jitter unknown (neutral).
        assertNull(BestServerSelector.score(SelectionCandidate("one", history = listOf(real(300, 1000))), now, roundStart)!!.jitterMillis)
    }

    @Test fun oldFailuresWeighLessThanRecentOnes() {
        val oldFail = SelectionCandidate("old", history = listOf(real(-1, 6 * 24 * hour), real(300, 1000)))
        val newFail = SelectionCandidate("new", history = listOf(real(-1, 2 * hour), real(300, 1000)))
        val o = BestServerSelector.score(oldFail, now, roundStart)!!
        val n = BestServerSelector.score(newFail, now, roundStart)!!
        assertTrue(o.score > n.score)
        assertEquals(0, o.recentFailures)
        assertEquals(1, n.recentFailures)
    }

    @Test fun recentTcpFailuresCountAtHalfWeight() {
        val clean = SelectionCandidate("clean", history = listOf(real(300, 1000)))
        val tcpFailed = SelectionCandidate("tcpfail", history = listOf(tcp(-1, hour), real(300, 1000)))
        val realFailed = SelectionCandidate("realfail", history = listOf(real(-1, hour), real(300, 1000)))
        val c = BestServerSelector.score(clean, now, roundStart)!!.score
        val t = BestServerSelector.score(tcpFailed, now, roundStart)!!.score
        val r = BestServerSelector.score(realFailed, now, roundStart)!!.score
        assertTrue(c > t && t > r, "clean $c tcp $t real $r")
    }

    @Test fun networkMemoryAddsEvidenceAndDemotesSlowRoutes() {
        val history = listOf(real(300, 1000))
        val plain = SelectionCandidate("plain", history = history)
        val remembered = SelectionCandidate("mem", history = history, memory = memory("mem", 90.0))
        val slow = SelectionCandidate("slow", history = listOf(real(200, 1000)), memory = memory("slow", 90.0, slow = true))
        val ranked = BestServerSelector.rank(listOf(plain, slow, remembered), now, roundStart).map { it.guid }
        assertEquals(listOf("mem", "plain", "slow"), ranked)
    }

    @Test fun weakThresholdsFromConnectionHealthApply() {
        val under = BestServerSelector.score(SelectionCandidate("u", history = listOf(real(790, 1000))), now, roundStart)!!.score
        val over = BestServerSelector.score(SelectionCandidate("o", history = listOf(real(810, 1000))), now, roundStart)!!.score
        // 20 ms more delay costs little; crossing the weak-latency threshold costs the penalty.
        assertTrue(under - over > BestServerSelector.WEAK_LATENCY_PENALTY - 1.0)
    }

    @Test fun favoritesFirstOnlyWhenPreferred() {
        val fav = SelectionCandidate("fav", favorite = true, history = listOf(real(600, 1000)))
        val other = SelectionCandidate("other", history = listOf(real(100, 1000)))
        assertEquals("other", BestServerSelector.rank(listOf(fav, other), now, roundStart).first().guid)
        assertEquals("fav", BestServerSelector.rank(listOf(fav, other), now, roundStart, preferFavorites = true).first().guid)
    }

    @Test fun rankingIsDeterministicOnTies() {
        val a = SelectionCandidate("a", history = listOf(real(300, 1000)))
        val b = SelectionCandidate("b", history = listOf(real(300, 1000)))
        assertEquals(listOf("a", "b"), BestServerSelector.rank(listOf(b, a), now, roundStart).map { it.guid })
    }

    @Test fun planTestsBoundsTheRoundAndPrefersPastSuccesses() {
        val candidates = (1..10).map { i ->
            when {
                i <= 3 -> SelectionCandidate("failed$i", history = listOf(real(-1, hour)))
                i <= 6 -> SelectionCandidate("untested$i")
                else -> SelectionCandidate("good$i", history = listOf(real(100L * i, hour)))
            }
        }
        val plan = BestServerSelector.planTests(candidates, now, max = 5)
        assertEquals(5, plan.size)
        assertEquals(listOf("good7", "good8", "good9", "good10"), plan.take(4))
        assertEquals("untested4", plan[4])
        // Small scope: everything is tested, in order, without duplicates.
        assertEquals(listOf("x", "y"), BestServerSelector.planTests(listOf(SelectionCandidate("x"), SelectionCandidate("y"), SelectionCandidate("x")), now, max = 5))
        assertTrue(BestServerSelector.planTests(candidates, now, max = 0).isEmpty())
    }

    // ---- flow ----

    private class FakeActions(
        val results: Map<String, Long>,
        val connectOk: Set<String>,
        val verifyOk: Set<String>,
        val testOk: Boolean = true,
        val clock: () -> Long,
    ) : BestConnectActions {
        var tested: List<String> = emptyList()
        val connected = ArrayList<String>()
        override suspend fun testRealDelay(guids: List<String>): String? {
            tested = guids
            return "round".takeIf { testOk }
        }

        override suspend fun candidatesAfterTest(): List<SelectionCandidate> =
            results.map { (g, d) -> SelectionCandidate(g, history = listOf(TestSample(d, clock(), real = true, roundId = "round"))) }

        override suspend fun connect(guid: String): Boolean {
            connected += guid
            return guid in connectOk
        }

        override suspend fun verify(guid: String): ConnectionTestResult? =
            ConnectionTestResult(50, profileId = guid, receivedBytes = 1024).takeIf { guid in verifyOk }

        override suspend fun restorePrevious() = Unit
    }

    @Test fun connectsBestAndFallsBackToNextOnFailedCheck() = runTest {
        var t = now
        val clock = { t.also { t += 1 } }
        val scope = listOf("a", "b", "c", "d").map { SelectionCandidate(it) }
        val actions = FakeActions(
            results = mapOf("a" to 100L, "b" to 200L, "c" to 300L, "d" to -1L),
            connectOk = setOf("a", "b", "c"),
            verifyOk = setOf("b", "c"),
            clock = clock,
        )
        val result = BestConnector.run(scope, actions, clock)
        assertTrue(result is BestConnectResult.Connected)
        result as BestConnectResult.Connected
        assertEquals("b", result.chosen.guid)
        assertEquals(2, result.attempt)
        assertEquals(listOf("a", "b"), actions.connected)
        assertEquals(listOf("a", "b", "c", "d"), actions.tested)
    }

    @Test fun stopsAfterMaxAttemptsWithClearReason() = runTest {
        var t = now
        val clock = { t.also { t += 1 } }
        val scope = (1..5).map { SelectionCandidate("s$it") }
        val actions = FakeActions(
            results = (1..5).associate { "s$it" to 100L * it },
            connectOk = emptySet(),
            verifyOk = emptySet(),
            clock = clock,
        )
        val result = BestConnector.run(scope, actions, clock, maxAttempts = 3)
        assertEquals(BestConnectResult.Failed(BestConnectFailure.ALL_ATTEMPTS_FAILED, listOf("s1", "s2", "s3")), result)
        assertEquals(3, actions.connected.size)
    }

    @Test fun reportsEmptyScopeUnreachableAndTestFailure() = runTest {
        var t = now
        val clock = { t.also { t += 1 } }
        assertEquals(
            BestConnectFailure.EMPTY_SCOPE,
            (BestConnector.run(emptyList(), FakeActions(emptyMap(), emptySet(), emptySet(), clock = clock), clock) as BestConnectResult.Failed).reason,
        )
        val none = BestConnector.run(
            listOf(SelectionCandidate("a")),
            FakeActions(mapOf("a" to -1L), setOf("a"), setOf("a"), clock = clock),
            clock,
        )
        assertEquals(BestConnectFailure.NONE_REACHABLE, (none as BestConnectResult.Failed).reason)
        val testFailed = BestConnector.run(
            listOf(SelectionCandidate("a")),
            FakeActions(mapOf("a" to 100L), setOf("a"), setOf("a"), testOk = false, clock = clock),
            clock,
        )
        assertEquals(BestConnectFailure.TEST_FAILED, (testFailed as BestConnectResult.Failed).reason)
    }

    @Test fun roundIsBoundedByMaxTests() = runTest {
        var t = now
        val clock = { t.also { t += 1 } }
        val scope = (1..100).map { SelectionCandidate("s$it") }
        val actions = FakeActions(mapOf("s1" to 100L), setOf("s1"), setOf("s1"), clock = clock)
        val result = BestConnector.run(scope, actions, clock, maxTests = 10)
        assertEquals(10, actions.tested.size)
        assertTrue(result is BestConnectResult.Connected)
    }

    private fun memory(id: String, score: Double, slow: Boolean = false) = MemoryCandidate(
        profileId = id,
        score = score,
        samples = 10,
        effectiveLatencyMillis = 200,
        ageMillis = hour,
        needsRevalidation = false,
        slowRealTraffic = slow,
    )
}
