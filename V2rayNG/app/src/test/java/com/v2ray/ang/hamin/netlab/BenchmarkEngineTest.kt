package com.v2ray.ang.hamin.netlab

import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkConfig
import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkEngine
import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkOutcome
import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkRunResult
import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkSeries
import com.v2ray.ang.hamin.netlab.benchmark.Capability
import com.v2ray.ang.hamin.netlab.benchmark.Direction
import com.v2ray.ang.hamin.netlab.benchmark.RefusalReason
import com.v2ray.ang.hamin.netlab.benchmark.Repeatability
import com.v2ray.ang.hamin.netlab.benchmark.RunContext
import com.v2ray.ang.hamin.netlab.benchmark.RunStatus
import com.v2ray.ang.hamin.netlab.core.Metric
import com.v2ray.ang.hamin.netlab.core.UnavailableReason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BenchmarkEngineTest {
    private val MB = BenchmarkConfig.MB
    private val roomy = BenchmarkConfig(downloadMaxBytes = 500 * MB, uploadMaxBytes = 200 * MB, maxTotalBytes = 800 * MB)
    private val consented = RunContext(userInitiated = true, appInForeground = true, userConsentedToDataUse = true)

    private fun run(source: FakeSource, config: BenchmarkConfig = roomy, ctx: RunContext = consented, env: com.v2ray.ang.hamin.netlab.benchmark.EnvironmentProvider = FakeEnv): BenchmarkOutcome =
        BenchmarkEngine(config, source.clock).run(source, ctx, env)

    private fun ran(o: BenchmarkOutcome): BenchmarkRunResult = (o as BenchmarkOutcome.Ran).result

    private fun reason(m: Metric<*>) = (m as Metric.Unavailable).reason

    @Test
    fun fullRunReportsEveryMetricFromSamples() {
        val clock = FakeClock()
        val r = ran(run(FakeSource(clock)))
        assertEquals(RunStatus.COMPLETED, r.status)
        assertEquals(300.0, r.downloadMbps!!, 1e-6) // warm-up at 50 Mbps excluded
        assertEquals(60.0, r.uploadMbps!!, 1e-6)
        assertTrue(r.download.valueOrNull()!!.consistent)
        assertEquals(21.0, r.idleLatency.valueOrNull()!!.medianMs, 1e-9)
        assertEquals(80.0, r.loadedLatencyDownload.valueOrNull()!!.medianMs, 1e-9)
        assertEquals(80.0, r.loadedLatencyUpload.valueOrNull()!!.medianMs, 1e-9)
        assertTrue(r.jitterMs.valueOrNull()!! in 1.0..2.0)
        assertEquals(0.0, r.probeLoss.valueOrNull()!!, 1e-9)
        assertEquals(40.0, r.connectionEstablishmentMs.valueOrNull()!!, 1e-9)
        assertEquals(0.0, r.failureRate, 1e-9)
        assertEquals("CELLULAR_5G", r.networkType.valueOrNull())
        assertEquals("SM-A736B", r.device.valueOrNull()!!.model)
        assertEquals(clock.mono, r.testDurationMs)
        assertTrue(r.bytesConsumed > 0)
        assertFalse(r.budgetOverrun)
        assertTrue(r.notes.any { it.contains("not raw packet loss") })
    }

    @Test
    fun missingCapabilitiesAreUnavailableNotZero() {
        val src = FakeSource(FakeClock(), capabilities = setOf(Capability.CONNECT_TIME, Capability.IDLE_RTT, Capability.DOWNLOAD))
        val r = ran(run(src))
        assertEquals(UnavailableReason.NOT_SUPPORTED_BY_SOURCE, reason(r.upload))
        assertEquals(UnavailableReason.NOT_SUPPORTED_BY_SOURCE, reason(r.loadedLatencyDownload))
        assertEquals(UnavailableReason.NOT_SUPPORTED_BY_SOURCE, reason(r.loadedLatencyUpload))
        assertEquals(null, r.uploadMbps)
        assertEquals(RunStatus.PARTIAL, r.status)
        assertTrue(src.requests.none { it.direction == Direction.UPLOAD })
    }

    @Test
    fun tooFewSamplesGiveInsufficientSamples() {
        val src = FakeSource(FakeClock(), idleRtts = listOf(30.0, null, null, null, null), downMbps = List(10) { 100.0 })
        val r = ran(run(src))
        assertEquals(UnavailableReason.INSUFFICIENT_SAMPLES, reason(r.idleLatency))
        assertEquals(UnavailableReason.INSUFFICIENT_SAMPLES, reason(r.jitterMs))
        // 10 intervals of which 8 are warm-up => 2 post-warm-up intervals < 8
        assertEquals(UnavailableReason.INSUFFICIENT_SAMPLES, reason(r.download))
        // loss still measurable: 16 of 20 idle probes lost, 80 loaded probes all fine
        assertEquals(16.0 / 100, r.probeLoss.valueOrNull()!!, 1e-9)
        assertTrue(r.failureRate > 0.5)
    }

    @Test
    fun noisyThroughputIsFlaggedInconsistent() {
        val src = FakeSource(FakeClock(), downMbps = List(8) { 50.0 } + List(32) { if (it % 2 == 0) 100.0 else 500.0 })
        val d = ran(run(src)).download.valueOrNull()!!
        assertFalse(d.consistent)
        assertTrue(d.intervalCv!! > 0.25)
    }

    @Test
    fun backgroundOrNonUserRunsAreRefused() {
        val src = FakeSource(FakeClock())
        val o1 = run(src, ctx = RunContext(userInitiated = false, appInForeground = true, userConsentedToDataUse = true))
        val o2 = run(src, ctx = RunContext(userInitiated = true, appInForeground = false, userConsentedToDataUse = true))
        assertEquals(RefusalReason.BACKGROUND_NOT_ALLOWED, (o1 as BenchmarkOutcome.Refused).reason)
        assertEquals(RefusalReason.BACKGROUND_NOT_ALLOWED, (o2 as BenchmarkOutcome.Refused).reason)
        assertTrue(src.requests.isEmpty())
    }

    @Test
    fun consentRequiredAboveThresholdButNotBelow() {
        val src = FakeSource(FakeClock())
        val noConsent = RunContext(userInitiated = true, appInForeground = true, userConsentedToDataUse = false)
        assertEquals(RefusalReason.CONSENT_REQUIRED, (run(src, BenchmarkConfig(), noConsent) as BenchmarkOutcome.Refused).reason)
        val small = BenchmarkConfig(downloadMaxBytes = 20 * MB, uploadMaxBytes = 5 * MB)
        assertTrue(run(FakeSource(FakeClock()), small, noConsent) is BenchmarkOutcome.Ran)
    }

    @Test
    fun hardCeilingCannotBeLiftedByConsent() {
        val huge = BenchmarkConfig(maxTotalBytes = BenchmarkConfig.HARD_CEILING_BYTES + 1)
        assertEquals(RefusalReason.INVALID_CONFIG, (run(FakeSource(FakeClock()), huge) as BenchmarkOutcome.Refused).reason)
    }

    @Test
    fun byteCapIsPassedToSourceAndCumulativeBudgetHolds() {
        val src = FakeSource(FakeClock())
        val cfg = BenchmarkConfig(downloadMaxBytes = 60 * MB, uploadMaxBytes = 60 * MB, maxTotalBytes = 80 * MB)
        val r = ran(run(src, cfg))
        val down = src.requests.first { it.direction == Direction.DOWNLOAD }
        assertEquals(60 * MB, down.maxBytes)
        val up = src.requests.firstOrNull { it.direction == Direction.UPLOAD }
        if (up != null) assertTrue(up.maxBytes < 60 * MB) // clipped to what is left of the 80 MB total
        assertTrue(r.bytesConsumed <= 80 * MB + 200 * 1_000) // payload within cap; probe overhead accounted
    }

    @Test
    fun sourceExceedingItsCapIsFlaggedAndCountedHonestly() {
        val src = FakeSource(FakeClock(), extraBytes = 5 * MB)
        val r = ran(run(src, roomy.copy(downloadMaxBytes = 100 * MB)))
        assertTrue(r.budgetOverrun)
        assertTrue(r.notes.any { it.contains("exceeded its byte cap") })
    }

    @Test
    fun timeBudgetSkipsLaterPhases() {
        val src = FakeSource(FakeClock())
        val r = ran(run(src, roomy.copy(maxTotalMillis = 12_000)))
        assertTrue(r.download.isAvailable)
        assertEquals(UnavailableReason.BUDGET_EXHAUSTED, reason(r.upload))
        assertTrue(r.testDurationMs <= 12_000)
    }

    @Test
    fun connectFailureYieldsFailedRunWithoutThrowing() {
        val r = ran(run(FakeSource(FakeClock(), connectMs = null)))
        assertEquals(RunStatus.FAILED, r.status)
        assertEquals(UnavailableReason.ALL_ATTEMPTS_FAILED, reason(r.connectionEstablishmentMs))
        listOf(r.download, r.upload, r.idleLatency, r.jitterMs, r.probeLoss).forEach {
            assertEquals(UnavailableReason.NOT_ATTEMPTED, reason(it))
        }
        assertEquals(1.0, r.failureRate, 1e-9)
    }

    @Test
    fun transferExceptionIsRecoveredAndLaterPhasesStillRun() {
        val r = ran(run(FakeSource(FakeClock(), throwOnTransfer = Direction.DOWNLOAD)))
        assertEquals(UnavailableReason.ALL_ATTEMPTS_FAILED, reason(r.download))
        assertEquals(60.0, r.uploadMbps!!, 1e-6)
        assertEquals(RunStatus.PARTIAL, r.status)
        assertTrue(r.failureRate > 0)
        assertTrue(r.notes.any { it.contains("tunnel dropped") })
    }

    @Test
    fun partialSamplesBeforeAnAbortAreKept() {
        val r = ran(run(FakeSource(FakeClock(), transferError = mapOf(Direction.UPLOAD to "reset"))))
        assertEquals(60.0, r.uploadMbps!!, 1e-6)
        assertEquals(RunStatus.PARTIAL, r.status)
    }

    @Test
    fun environmentFailuresAreUnavailable() {
        val r = ran(run(FakeSource(FakeClock()), env = UnknownEnv))
        assertEquals(UnavailableReason.PLATFORM_UNKNOWN, reason(r.networkType))
        assertEquals(UnavailableReason.PLATFORM_UNKNOWN, reason(r.device))
    }

    @Test
    fun repeatedRunsAreClassifiedByRunToRunVariation() {
        fun once(down: Double): BenchmarkRunResult =
            ran(run(FakeSource(FakeClock(), downMbps = List(8) { 50.0 } + List(32) { down })))
        val steady = BenchmarkSeries.of(listOf(once(300.0), once(310.0), once(295.0)))
        assertEquals(Repeatability.REPEATABLE, steady.repeatability)
        assertEquals(300.0, steady.downloadMbps.valueOrNull()!!, 1e-6)
        val shaky = BenchmarkSeries.of(listOf(once(100.0), once(300.0), once(500.0)))
        assertEquals(Repeatability.NOT_REPEATABLE, shaky.repeatability)
        assertEquals(Repeatability.INSUFFICIENT_RUNS, BenchmarkSeries.of(listOf(once(300.0), once(300.0))).repeatability)
    }

    @Test
    fun seriesSkipsUnavailableRunsInsteadOfCountingZero() {
        val ok = ran(run(FakeSource(FakeClock())))
        val noUp = ran(run(FakeSource(FakeClock(), capabilities = Capability.values().toSet() - Capability.UPLOAD)))
        val s = BenchmarkSeries.of(listOf(ok, noUp, noUp))
        assertEquals(60.0, s.uploadMbps.valueOrNull()!!, 1e-6)
        val none = BenchmarkSeries.of(listOf(noUp))
        assertFalse(none.uploadMbps.isAvailable)
    }
}
