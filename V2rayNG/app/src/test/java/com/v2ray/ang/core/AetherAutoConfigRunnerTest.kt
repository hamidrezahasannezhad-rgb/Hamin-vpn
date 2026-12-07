package com.v2ray.ang.core

import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HAMIN: the run of the Aether auto-configuration, against a fake source. */
@OptIn(ExperimentalCoroutinesApi::class)
class AetherAutoConfigRunnerTest {

    private class FakeSource : AetherAutoConfigSource {
        var core = true
        var disturbed = setOf<AetherProtocol>()
        var scanner: suspend (ProfileItem) -> AetherScanResult? = { null }
        var problem: (ProfileItem) -> String? = { null }
        var remarks = mutableSetOf<String>()
        val added = mutableListOf<ProfileItem>()
        val scanned = mutableListOf<ProfileItem>()
        var failSave = false

        override suspend fun isCoreAvailable() = core
        override suspend fun scanDisturbsSession(protocol: AetherProtocol) = protocol in disturbed
        override suspend fun scan(profile: ProfileItem, onOutput: (String) -> Unit): AetherScanResult? {
            scanned += profile
            onOutput("scanning ${profile.aetherProtocol}")
            return scanner(profile)
        }

        override suspend fun problemOf(profile: ProfileItem) = problem(profile)
        override suspend fun takenRemarks(): Set<String> = remarks.toSet()
        override suspend fun addProfile(profile: ProfileItem): String {
            if (failSave) error("disk full")
            added += profile
            return "guid-${added.size}"
        }
    }

    private val base = ProfileItem.create(EConfigType.AETHER).apply {
        remarks = "Mine"
        aetherProtocol = AetherProtocol.MASQUE.type
        server = "162.159.197.3"
        serverPort = "443"
    }

    private val plan = AetherAutoConfig.plan(
        base,
        listOf(AetherProtocol.MASQUE, AetherProtocol.WIREGUARD),
        listOf(AetherTransport.HTTP3),
        listOf(AetherIpVersion.V4),
    )

    private val masqueFound = AetherScanResult(AetherEndpoint("162.159.198.1", 443))
    private val wgFound = AetherScanResult(AetherEndpoint("162.159.192.1", 2408))

    @Test
    fun savesEveryCombinationThatFindsAnEndpointAsANewProfile() = runTest {
        val source = FakeSource().apply {
            scanner = { if (it.aetherProtocol == "masque") masqueFound else wgFound }
            remarks = mutableSetOf("Aether auto MASQUE h3 v4")
        }
        val events = mutableListOf<AetherAutoConfigEvent>()
        val outcome = AetherAutoConfigRunner(source, clock = { 7L }).run(base, plan, pinEndpoint = true, stopAtFirst = false, onEvent = { events += it })

        assertEquals(AetherAutoConfigOutcome.Done(listOf("guid-1", "guid-2"), failed = 0, tried = 2), outcome)
        assertEquals(listOf("Aether auto MASQUE h3 v4 2", "Aether auto WireGuard v4"), source.added.map { it.remarks })
        assertEquals(listOf("162.159.198.1", "162.159.192.1"), source.added.map { it.server })
        assertEquals(listOf("443", "2408"), source.added.map { it.serverPort })
        // Scans start with no endpoint, and the base keeps its own.
        assertTrue(source.scanned.all { it.server == null && it.serverPort == null })
        assertEquals("162.159.197.3", base.server)
        assertEquals(AetherAutoConfigEvent.Started(2), events.first())
        assertTrue(events.any { it is AetherAutoConfigEvent.Output && it.line == "scanning wg" })
        assertEquals(2, events.count { it is AetherAutoConfigEvent.Saved })
    }

    @Test
    fun anAutoProfileKeepsNoEndpoint() = runTest {
        val source = FakeSource().apply { scanner = { masqueFound } }
        AetherAutoConfigRunner(source).run(base, plan, pinEndpoint = false, stopAtFirst = true, onEvent = {})
        assertEquals(1, source.added.size)
        assertEquals(null, source.added.single().server)
        assertEquals(null, source.added.single().serverPort)
    }

    @Test
    fun stopsAtTheFirstSuccessWhenAsked() = runTest {
        val source = FakeSource().apply { scanner = { masqueFound } }
        val outcome = AetherAutoConfigRunner(source).run(base, plan, pinEndpoint = true, stopAtFirst = true, onEvent = {})
        assertEquals(AetherAutoConfigOutcome.Done(listOf("guid-1"), failed = 0, tried = 1), outcome)
        assertEquals(1, source.scanned.size)
    }

    @Test
    fun reportsNotFoundTimeoutInvalidProfileAndErrorsPerCombination() = runTest {
        val wide = AetherAutoConfig.plan(base, listOf(AetherProtocol.MASQUE), AetherTransport.entries, AetherIpVersion.entries)
        var call = 0
        val source = FakeSource().apply {
            scanner = {
                when (call++) {
                    0 -> null
                    1 -> awaitCancellation()
                    2 -> error("boom")
                    3 -> AetherScanResult(AetherEndpoint("162.159.198.1", 443), AetherEndpoint("162.159.198.2", 443))
                    else -> masqueFound
                }
            }
            problem = { if (it.aetherIpVersion == "both" && it.aetherTransport == "h3") "INVALID_DNS" else null }
        }
        val failures = mutableListOf<AetherAutoConfigFailure>()
        val outcome = AetherAutoConfigRunner(source, attemptTimeoutMs = 1_000).run(base, wide, pinEndpoint = true, stopAtFirst = false) { event ->
            if (event is AetherAutoConfigEvent.Failed) failures += event.failure
        }
        // 6 combinations: h3 v4/v6/both, h2 v4/v6/both.
        assertEquals(
            listOf(
                AetherAutoConfigFailure.NOT_FOUND,
                AetherAutoConfigFailure.TIMED_OUT,
                AetherAutoConfigFailure.ERROR,
                AetherAutoConfigFailure.INVALID_RESULT,
            ),
            failures,
        )
        assertEquals(AetherAutoConfigOutcome.Done(listOf("guid-1", "guid-2"), failed = 4, tried = 6), outcome)
    }

    @Test
    fun aProfileThatFailsTheEditorChecksIsNotSaved() = runTest {
        val source = FakeSource().apply {
            scanner = { masqueFound }
            problem = { "INVALID_MASQUE_SNI" }
        }
        val failed = mutableListOf<AetherAutoConfigEvent.Failed>()
        val outcome = AetherAutoConfigRunner(source).run(base, plan, pinEndpoint = true, stopAtFirst = false) { if (it is AetherAutoConfigEvent.Failed) failed += it }
        assertEquals(AetherAutoConfigOutcome.Done(emptyList(), failed = 2, tried = 2), outcome)
        assertTrue(source.added.isEmpty())
        assertTrue(failed.all { it.failure == AetherAutoConfigFailure.INVALID_PROFILE && it.detail == "INVALID_MASQUE_SNI" })
    }

    @Test
    fun aFailedSaveIsReportedAndTheRunGoesOn() = runTest {
        val source = FakeSource().apply { scanner = { masqueFound }; failSave = true }
        val outcome = AetherAutoConfigRunner(source).run(base, plan, pinEndpoint = true, stopAtFirst = false, onEvent = {})
        assertEquals(AetherAutoConfigOutcome.Done(emptyList(), failed = 2, tried = 2), outcome)
    }

    @Test
    fun refusesWithoutCoreOrWhenASessionWouldBeDisturbed() = runTest {
        val noCore = FakeSource().apply { core = false }
        assertEquals(
            AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.CORE_MISSING),
            AetherAutoConfigRunner(noCore).run(base, plan, pinEndpoint = true, stopAtFirst = false, onEvent = {}),
        )
        val live = FakeSource().apply { disturbed = setOf(AetherProtocol.WIREGUARD) }
        assertEquals(
            AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.SESSION_WOULD_BE_DISTURBED),
            AetherAutoConfigRunner(live).run(base, plan, pinEndpoint = true, stopAtFirst = false, onEvent = {}),
        )
        assertTrue(live.scanned.isEmpty())
    }

    @Test
    fun refusesAnInvalidBaseOrPlan() = runTest {
        val source = FakeSource()
        assertEquals(
            AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.INVALID_BASE),
            AetherAutoConfigRunner(source).run(ProfileItem.create(EConfigType.VLESS), plan, true, false, onEvent = {}),
        )
        assertEquals(
            AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.INVALID_PLAN),
            AetherAutoConfigRunner(source).run(base, AetherAutoConfig.Plan.Refused(AetherAutoConfig.PlanProblem.NO_PROTOCOL), true, false, onEvent = {}),
        )
    }

    @Test
    fun aSessionStartedMidRunStopsIt() = runTest {
        val source = FakeSource()
        source.scanner = { source.disturbed = setOf(AetherProtocol.WIREGUARD); null }
        val outcome = AetherAutoConfigRunner(source).run(base, plan, pinEndpoint = true, stopAtFirst = false, onEvent = {})
        assertEquals(AetherAutoConfigOutcome.Refused(AetherAutoConfigOutcome.Reason.SESSION_WOULD_BE_DISTURBED), outcome)
        assertEquals(1, source.scanned.size)
    }

    @Test
    fun cancellingTheRunCancelsTheScanInFlightAndSavesNothing() = runTest {
        val scanStarted = CompletableDeferred<Unit>()
        val scanCancelled = CompletableDeferred<Unit>()
        val source = FakeSource().apply {
            scanner = {
                scanStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    scanCancelled.complete(Unit)
                }
            }
        }
        val job = launch { AetherAutoConfigRunner(source).run(base, plan, pinEndpoint = true, stopAtFirst = false, onEvent = {}) }
        scanStarted.await()
        job.cancel()
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertTrue(scanCancelled.isCompleted)
        assertTrue(source.added.isEmpty())
        assertEquals(1, source.scanned.size)
    }
}
