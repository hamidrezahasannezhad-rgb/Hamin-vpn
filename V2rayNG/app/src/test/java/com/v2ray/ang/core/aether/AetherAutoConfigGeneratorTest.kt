package com.v2ray.ang.core.aether

import com.v2ray.ang.core.AetherAutoConfig
import com.v2ray.ang.core.AetherAutoConfigFailure
import com.v2ray.ang.core.AetherAutoConfigSource
import com.v2ray.ang.core.AetherScanResult
import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HAMIN Aether Lab: the generator's stages, limits, cancellation, timeouts and failure recovery, against fakes. */
@OptIn(ExperimentalCoroutinesApi::class)
class AetherAutoConfigGeneratorTest {

    private class FakeSource : AetherAutoConfigSource {
        var core = true
        var disturbed = setOf<AetherProtocol>()
        var scanner: suspend (ProfileItem) -> AetherScanResult? = { null }
        var problem: (ProfileItem) -> String? = { null }
        var failSave = false
        val added = mutableListOf<ProfileItem>()
        override suspend fun isCoreAvailable() = core
        override suspend fun scanDisturbsSession(protocol: AetherProtocol) = protocol in disturbed
        override suspend fun scan(profile: ProfileItem, onOutput: (String) -> Unit): AetherScanResult? {
            onOutput("access_token = \"should-not-show\"")
            return scanner(profile)
        }
        override suspend fun problemOf(profile: ProfileItem) = problem(profile)
        override suspend fun takenRemarks() = setOf("Aether auto MASQUE h3 v4")
        override suspend fun addProfile(profile: ProfileItem): String {
            if (failSave) error("disk full")
            added += profile
            return "guid-${added.size}"
        }
    }

    private class FakeVerifier(val answer: (ProfileItem) -> AetherLiveCheck) : AetherLiveVerifier {
        val checked = mutableListOf<ProfileItem>()
        override suspend fun check(profile: ProfileItem): AetherLiveCheck = answer(profile).also { checked += profile }
    }

    private fun base() = ProfileItem.create(EConfigType.AETHER).apply {
        remarks = "My WARP"
        aetherProtocol = AetherProtocol.MASQUE.type
        aetherTransport = AetherTransport.HTTP3.type
        server = "162.159.197.3"
        serverPort = "443"
    }

    private fun plan(b: ProfileItem = base()) = AetherAutoConfig.plan(
        b,
        listOf(AetherProtocol.MASQUE, AetherProtocol.WIREGUARD),
        listOf(AetherTransport.HTTP3, AetherTransport.HTTP2),
        listOf(AetherIpVersion.V4, AetherIpVersion.V6),
    ) // 4 MASQUE + 2 WireGuard

    private val found = AetherScanResult(AetherEndpoint("162.159.198.2", 443))

    @Test
    fun stagesAreDistinctAndStopAtWhatWasShown() = runTest {
        val source = FakeSource().apply { scanner = { found } }
        val verifier = FakeVerifier { p ->
            when (p.aetherIpVersion) {
                "v4" -> AetherLiveCheck(connected = true, internetVerified = true, latencyMs = 140)
                else -> AetherLiveCheck(connected = true, internetVerified = false, detail = "no answer")
            }
        }
        val events = mutableListOf<AetherLabEvent>()
        val out = AetherAutoConfigGenerator(source, verifier).run(
            base(), plan(), AetherLabLimits(maxCandidates = 2, liveCheck = true), pinEndpoint = false, onEvent = { events += it },
        ) as AetherLabOutcome.Finished
        assertEquals(4, out.notTried)
        val v4 = out.reports[0]
        assertEquals(AetherLabStage.entries, v4.reached)
        assertEquals(140L, v4.latencyMs)
        val v6 = out.reports[1]
        assertEquals(listOf(AetherLabStage.ENDPOINT_FOUND, AetherLabStage.CONFIG_GENERATED, AetherLabStage.CONFIG_VALIDATED, AetherLabStage.CONNECTED), v6.reached)
        assertNull(v6.latencyMs)
        // Saved at CONFIG_VALIDATED by default: both, as automatic profiles without an endpoint, under new names.
        assertEquals(listOf("guid-1", "guid-2"), out.saved)
        assertTrue(source.added.all { it.server == null })
        assertEquals("Aether auto MASQUE h3 v4 2", source.added[0].remarks)
        // An automatic profile is live-checked on the endpoint the scan found.
        assertEquals("162.159.198.2", verifier.checked[0].server)
        // Secrets in the core's output never reach an event.
        assertTrue(events.filterIsInstance<AetherLabEvent.Output>().none { "should-not-show" in it.line })
    }

    @Test
    fun savingCanRequireVerifiedInternet() = runTest {
        val source = FakeSource().apply { scanner = { found } }
        val verifier = FakeVerifier { p ->
            if (p.aetherTransport == "h2") AetherLiveCheck(true, true, 90) else AetherLiveCheck(connected = false, internetVerified = false, detail = "no tunnel")
        }
        val limits = AetherLabLimits(maxCandidates = 4, saveAt = AetherLabStage.INTERNET_VERIFIED)
        val out = AetherAutoConfigGenerator(source, verifier).run(base(), plan(), limits, pinEndpoint = true) as AetherLabOutcome.Finished
        assertEquals(2, out.saved.size)
        assertTrue(source.added.all { it.aetherTransport == "h2" && it.server == "162.159.198.2" })
        val h3 = out.reports[0]
        assertEquals(AetherLabStage.CONNECTED, h3.failedAt)
        assertEquals("no tunnel", h3.detail)
        assertNull(h3.savedGuid)
        // Without a verifier a run that needs one is refused before anything runs.
        val refused = AetherAutoConfigGenerator(FakeSource()).run(base(), plan(), limits, pinEndpoint = true)
        assertEquals(AetherLabOutcome.Refused(AetherLabOutcome.Reason.NO_VERIFIER), refused)
    }

    @Test
    fun stopsAfterTheFirstSuccessAndAfterNSuccesses() = runTest {
        var n = 0
        val source = FakeSource().apply { scanner = { if (++n == 1) null else found } }
        val first = AetherAutoConfigGenerator(source).run(base(), plan(), AetherLabLimits(stopAfterSuccesses = 1), pinEndpoint = true) as AetherLabOutcome.Finished
        assertEquals(AetherLabOutcome.StopReason.ENOUGH_SUCCESSES, first.stoppedBy)
        assertEquals(1, first.saved.size)
        assertEquals(2, first.reports.size)
        assertEquals(AetherAutoConfigFailure.NOT_FOUND, first.reports[0].failure)
        assertEquals(AetherLabStage.ENDPOINT_FOUND, first.reports[0].failedAt)
        assertEquals(4, first.notTried)
    }

    @Test
    fun failuresAreRecoveredFromAndReportedPerCombination() = runTest {
        var n = 0
        val source = FakeSource().apply {
            scanner = {
                when (++n) {
                    1 -> error("core crashed: wg_private_key = \"QUJD\"")
                    2 -> AetherScanResult(AetherEndpoint("1.1.1.1", 443), innerHop = AetherEndpoint("1.0.0.1", 443))
                    3 -> found
                    else -> found
                }
            }
            problem = { p -> if (p.aetherIpVersion == "v6" && p.aetherTransport == "h2") "INVALID_ADDRESS" else null }
        }
        val out = AetherAutoConfigGenerator(source).run(base(), plan(), AetherLabLimits(maxCandidates = 4), pinEndpoint = true) as AetherLabOutcome.Finished
        val r = out.reports
        assertEquals(AetherAutoConfigFailure.ERROR, r[0].failure)
        assertFalse("QUJD" in r[0].detail!!, r[0].detail)
        assertEquals(AetherAutoConfigFailure.INVALID_RESULT, r[1].failure)
        assertEquals(AetherLabStage.CONFIG_GENERATED, r[1].failedAt)
        assertEquals("guid-1", r[2].savedGuid)
        assertEquals(AetherAutoConfigFailure.INVALID_PROFILE, r[3].failure)
        assertEquals(AetherLabStage.CONFIG_VALIDATED, r[3].failedAt)
        assertNull(out.stoppedBy)
    }

    @Test
    fun aSaveErrorIsReportedAndTheRunGoesOn() = runTest {
        val source = FakeSource().apply { scanner = { found }; failSave = true }
        val out = AetherAutoConfigGenerator(source).run(base(), plan(), AetherLabLimits(maxCandidates = 2), pinEndpoint = true) as AetherLabOutcome.Finished
        assertEquals(2, out.reports.size)
        assertTrue(out.saved.isEmpty())
        assertTrue(out.reports.all { it.detail!!.startsWith("save failed") })
    }

    @Test
    fun perAttemptAndWholeRunTimeouts() = runTest {
        val source = FakeSource().apply { scanner = { delay(10_000); found } }
        val clock = { testScheduler.currentTime }
        val out = AetherAutoConfigGenerator(source, clock = clock).run(
            base(), plan(), AetherLabLimits(maxDurationMs = 12_000, attemptTimeoutMs = 5_000), pinEndpoint = true,
        ) as AetherLabOutcome.Finished
        // 5 s + 5 s timed out, then 2 s left for the third, which also times out; then the run is spent.
        assertEquals(3, out.reports.size)
        assertTrue(out.reports.all { it.failure == AetherAutoConfigFailure.TIMED_OUT })
        assertEquals(AetherLabOutcome.StopReason.RUN_TIMEOUT, out.stoppedBy)
        assertEquals(3, out.notTried)
        assertTrue(source.added.isEmpty())
    }

    @Test
    fun cancellingCancelsTheScanInFlightAndSavesNothingMore() = runTest {
        val scanning = CompletableDeferred<Unit>()
        var scanCancelled = false
        val source = FakeSource().apply {
            scanner = {
                scanning.complete(Unit)
                try { awaitCancellation() } finally { scanCancelled = true }
            }
        }
        val job = launch { AetherAutoConfigGenerator(source).run(base(), plan(), AetherLabLimits(), pinEndpoint = true) }
        scanning.await()
        job.cancel()
        advanceUntilIdle()
        assertTrue(scanCancelled)
        assertTrue(job.isCancelled)
        assertTrue(source.added.isEmpty())
    }

    @Test
    fun refusesBadLimitsMissingCoreAndADisturbedSession() = runTest {
        val g = AetherAutoConfigGenerator(FakeSource())
        assertTrue(g.run(base(), plan(), AetherLabLimits(maxCandidates = 0), true) is AetherLabOutcome.Refused)
        assertTrue(g.run(base(), plan(), AetherLabLimits(saveAt = AetherLabStage.CONFIG_GENERATED), true) is AetherLabOutcome.Refused)
        assertEquals(
            AetherLabOutcome.Refused(AetherLabOutcome.Reason.CORE_MISSING),
            AetherAutoConfigGenerator(FakeSource().apply { core = false }).run(base(), plan(), AetherLabLimits(), true),
        )
        assertEquals(
            AetherLabOutcome.Refused(AetherLabOutcome.Reason.SESSION_WOULD_BE_DISTURBED),
            AetherAutoConfigGenerator(FakeSource().apply { disturbed = setOf(AetherProtocol.WIREGUARD) }).run(base(), plan(), AetherLabLimits(), true),
        )
        // The candidate limit can keep the disturbed protocol out of the run altogether.
        val masqueOnly = AetherAutoConfigGenerator(FakeSource().apply { disturbed = setOf(AetherProtocol.WIREGUARD) })
            .run(base(), plan(), AetherLabLimits(maxCandidates = 4), true)
        assertTrue(masqueOnly is AetherLabOutcome.Finished)
    }

    @Test
    fun theBaseProfileIsNeverTouched() = runTest {
        val b = base()
        val before = b.copy()
        AetherAutoConfigGenerator(FakeSource().apply { scanner = { found } }).run(b, plan(b), AetherLabLimits(), pinEndpoint = true)
        assertEquals(before, b)
    }
}
