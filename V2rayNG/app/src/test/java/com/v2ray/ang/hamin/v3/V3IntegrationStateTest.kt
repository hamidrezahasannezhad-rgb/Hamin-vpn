package com.v2ray.ang.hamin.v3

import com.v2ray.ang.hamin.v3.auto.AutoActions
import com.v2ray.ang.hamin.v3.auto.AutoCandidate
import com.v2ray.ang.hamin.v3.engine.LabResultEntry
import com.v2ray.ang.hamin.v3.engine.LabRunState
import com.v2ray.ang.hamin.v3.engine.LabStatus
import com.v2ray.ang.hamin.v3.engine.LiveStatus
import com.v2ray.ang.hamin.v3.engine.SessionEndReason
import com.v2ray.ang.hamin.v3.engine.SessionRecord
import com.v2ray.ang.hamin.v3.engine.V3Event
import com.v2ray.ang.hamin.v3.engine.V3EventKind
import com.v2ray.ang.hamin.v3.engine.V3Request
import com.v2ray.ang.hamin.v3.engine.V3StateCodec
import com.v2ray.ang.hamin.v3.lab.CandidatePlanner
import com.v2ray.ang.hamin.v3.lab.DecisionAction
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.LabRunner
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import com.v2ray.ang.hamin.v3.routing.PerAppMode
import com.v2ray.ang.hamin.v3.routing.RoutingPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V3IntegrationStateTest {
    private val session = SessionRecord(1_000L, 61_000L, 2048, 8192, "g1", "My server", "DE", SessionEndReason.STOPPED)

    @Test fun sessionsRoundTripAndStayBounded() {
        val tricky = session.copy(serverName = "a\u001Fb\nc")
        val decoded = V3StateCodec.decodeSessions(V3StateCodec.encodeSessions(listOf(session, tricky)))
        assertEquals(2, decoded.size)
        assertEquals(session, decoded[0])
        assertEquals("a b c", decoded[1].serverName)
        var list = emptyList<SessionRecord>()
        repeat(V3StateCodec.MAX_SESSIONS + 15) { list = V3StateCodec.appendBounded(list, session.copy(startMillis = it.toLong(), endMillis = it + 1L), V3StateCodec.MAX_SESSIONS) }
        assertEquals(V3StateCodec.MAX_SESSIONS, list.size)
        assertEquals(15L, list.first().startMillis)
        assertTrue(V3StateCodec.decodeSessions("garbage\n1\u001F0").isEmpty())
        assertTrue(V3StateCodec.decodeSessions(null).isEmpty())
        assertEquals(60_000L, decoded[0].durationMillis)
    }

    @Test fun eventsLabLiveAndLabStatusRoundTrip() {
        val e = V3Event(5L, V3EventKind.FAILOVER_SWITCH, "g1", "g2", "no_data_or_disconnect")
        assertEquals(listOf(e), V3StateCodec.decodeEvents(V3StateCodec.encodeEvents(listOf(e))))
        val lab = LabResultEntry(9L, "DNS", "google", 300, null, 3, 3, 250, 900, 3, 3, "KEEP", "IMPROVED")
        assertEquals(listOf(lab), V3StateCodec.decodeLab(V3StateCodec.encodeLab(listOf(lab))))
        val live = LiveStatus(true, "HEALTHY", "", "IDLE", 120, null, 800, 87, true, "g1", "S", "NL", 10L, 1L, 2L, "g2", false, 99L)
        assertEquals(live, V3StateCodec.decodeLive(V3StateCodec.encodeLive(live)))
        assertEquals(LiveStatus(), V3StateCodec.decodeLive(null))
        assertEquals(0L, V3StateCodec.decodeLive("").updatedAtMillis)
        val st = LabStatus(LabRunState.RUNNING, "MUX", 1, 2, 7L)
        assertEquals(st, V3StateCodec.decodeLabStatus(V3StateCodec.encodeLabStatus(st)))
    }

    @Test fun statsAndDailyChartComeOnlyFromSessions() {
        val empty = V3StateCodec.stats(emptyList())
        assertEquals(0, empty.sessions)
        assertEquals(0L, empty.totalBytesDown)
        val day = 86_400_000L
        val list = listOf(session, session.copy(startMillis = 3 * day, endMillis = 3 * day + 1, reason = SessionEndReason.FAILOVER))
        val stats = V3StateCodec.stats(list)
        assertEquals(2, stats.sessions)
        assertEquals(1, stats.failoverEnds)
        val daily = V3StateCodec.dailyBytes(list, todayIndex = 3, days = 4) { it / day }
        assertEquals(listOf(10240L, 0L, 0L, 10240L), daily)
    }

    @Test fun requestsExpireAndRejectUnknownKinds() {
        val now = 1_000_000L
        val r = V3Request.decode(V3Request.encode(V3Request.LAB_RUN, "DNS", now), now + 1_000)
        assertEquals(V3Request.LAB_RUN, r?.kind)
        assertEquals("DNS", r?.argument)
        assertNull(V3Request.decode(V3Request.encode(V3Request.OPTIMIZE, "", now), now + V3Request.MAX_AGE_MILLIS + 1))
        assertNull(V3Request.decode("format_disk||$now", now))
        assertNull(V3Request.decode("", now))
        assertEquals("a_b", V3Request.decode(V3Request.encode(V3Request.UNDO_SWITCH, "a|b", now), now)?.argument)
    }

    private class LabFake(var policy: RoutingPolicy, val changesPerApp: Set<String> = emptySet()) : AutoActions {
        var applied: String? = null
        val rolledBack = ArrayList<String>()
        override fun currentPolicy() = policy
        override fun preview(candidate: AutoCandidate): RoutingPolicy? =
            if (candidate.value in changesPerApp) policy.copy(perAppMode = PerAppMode.BYPASS_SELECTED) else policy
        override fun apply(candidate: AutoCandidate): RoutingPolicy? {
            applied = candidate.value
            return policy
        }
        override fun rollback(candidate: AutoCandidate) {
            rolledBack.add(candidate.value)
            applied = null
        }
        override fun measure(candidate: AutoCandidate): LabMeasurement =
            if (applied == null) LabMeasurement(TrialStatus.VERIFIED, 3, 0, 400, null, 100, 0)
            else LabMeasurement(TrialStatus.VERIFIED, 3, 0, 50, null, 2_000, 0)
    }

    @Test fun labAlwaysRestoresEvenWhenTheChangeWasBetter() {
        val fake = LabFake(RoutingPolicy(killSwitchEnabled = true))
        val trials = LabRunner.run(
            listOf(AutoCandidate(TrialVariable.DNS, "google"), AutoCandidate(TrialVariable.DNS, "quad9")),
            fake,
            shouldStop = { false },
        )
        assertEquals(2, trials.size)
        assertEquals(DecisionAction.KEEP, trials[0].decision.action)
        assertEquals(listOf("google", "quad9"), fake.rolledBack)
        assertNull(fake.applied)
    }

    @Test fun labRefusesGuardViolationsWithoutApplyingAndHonoursStop() {
        val fake = LabFake(RoutingPolicy(killSwitchEnabled = true), changesPerApp = setOf("bad"))
        var stop = false
        val trials = LabRunner.run(
            listOf(AutoCandidate(TrialVariable.DNS, "bad"), AutoCandidate(TrialVariable.DNS, "google"), AutoCandidate(TrialVariable.DNS, "quad9")),
            fake,
            shouldStop = { stop },
        ) { index, _ -> if (index == 1) stop = true }
        assertEquals(2, trials.size)
        assertTrue(trials[0].guardRejected)
        assertFalse(fake.rolledBack.contains("bad"))
        assertEquals(listOf("google"), fake.rolledBack)
    }

    @Test fun plannerUsesRealProfilesAndSkipsCurrentAndSlow() {
        val lab = CandidatePlanner.forLab(TrialVariable.PROFILE, "a", listOf("a", "b", "c", "d", "e", "f"), muxOn = false)
        assertEquals(listOf("b", "c", "d", "e"), lab.map { it.value })
        assertEquals(listOf("on"), CandidatePlanner.forLab(TrialVariable.MUX, "a", emptyList(), muxOn = false).map { it.value })
        val opt = CandidatePlanner.forOptimizer("a", listOf("a", "b", "c", "d"), slowProfiles = setOf("b"), muxOn = true)
        assertEquals(listOf("c", "d", "off"), opt.map { it.value })
        assertTrue(CandidatePlanner.forLab(TrialVariable.PROFILE, "a", listOf("a"), false).isEmpty())
    }
}
