package com.v2ray.ang.hamin.netlab.benchmark

import com.v2ray.ang.hamin.netlab.core.Metric
import com.v2ray.ang.hamin.netlab.core.ProfileRef

/**
 * Budgets and knobs for one benchmark run. Defaults: ~10 s per direction, 150 MB total cap,
 * explicit consent needed above 50 MB planned. Nothing here runs in the background: the engine
 * refuses any run whose [RunContext] is not user-initiated and foreground.
 */
data class BenchmarkConfig(
    val idleRttProbes: Int = 20,
    val probeTimeoutMs: Long = 2_000,
    val connectTimeoutMs: Long = 10_000,
    val transferMaxMillis: Long = 10_000,
    val downloadMaxBytes: Long = 100L * MB,
    val uploadMaxBytes: Long = 40L * MB,
    /** Samples before this point of a transfer are TCP slow-start / ramp-up and are excluded. */
    val warmupMillis: Long = 2_000,
    val sampleIntervalMs: Long = 250,
    val loadedRttIntervalMs: Long = 200,
    /** Minimum post-warmup throughput intervals for a throughput value to be reported. */
    val minThroughputIntervals: Int = 8,
    /** Minimum successful RTT samples for latency / jitter to be reported. */
    val minRttSamples: Int = 5,
    /** Minimum probes for a loss ratio to be reported. */
    val minLossProbes: Int = 10,
    /** Interval-level CV above which a run's throughput is flagged inconsistent. */
    val throughputCvConsistentMax: Double = 0.25,
    val maxTotalBytes: Long = 150L * MB,
    val maxTotalMillis: Long = 45_000,
    val consentThresholdBytes: Long = 50L * MB,
    /**
     * Wall-clock grace after [maxTotalMillis] before the engine's watchdog force-cancels a source
     * that ignores its own timeouts. Overall worst case = maxTotalMillis + this.
     */
    val deadlineGraceMillis: Long = 2_000,
) {
    /** Worst-case data use the user is asked to consent to (payload caps + probe overhead estimate). */
    fun plannedBytes(bytesPerProbe: Long): Long {
        val probes = idleRttProbes + 2 * (transferMaxMillis / loadedRttIntervalMs.coerceAtLeast(1))
        return minOf(maxTotalBytes, downloadMaxBytes + uploadMaxBytes + probes * bytesPerProbe)
    }

    companion object {
        const val MB = 1_000_000L
        /** Absolute ceiling that even explicit consent cannot lift (1 GB per run). */
        const val HARD_CEILING_BYTES = 1_000L * MB
        /** Absolute ceiling on run duration (2 minutes). */
        const val HARD_CEILING_MILLIS = 120_000L
    }
}

/** Who/what started the run. Background or scheduled runs are refused. */
data class RunContext(
    val userInitiated: Boolean,
    val appInForeground: Boolean,
    /** User explicitly accepted the planned data use (required above the consent threshold). */
    val userConsentedToDataUse: Boolean = false,
)

data class ThroughputStats(
    /** Median of post-warmup interval rates, Mbps (10^6 bit/s). */
    val sustainedMbps: Double,
    val p10Mbps: Double,
    val p90Mbps: Double,
    /** CV of post-warmup interval rates. */
    val intervalCv: Double?,
    val intervals: Int,
    val consistent: Boolean,
)

data class LatencyStats(
    val medianMs: Double,
    val p90Ms: Double,
    val minMs: Double,
    val samples: Int,
)

enum class RunStatus {
    COMPLETED, PARTIAL, FAILED,
    /**
     * Stopped by the caller's [com.v2ray.ang.hamin.netlab.core.NetLabCancellation] or by the
     * engine's overall wall-clock deadline watchdog. Metrics gathered before the stop are kept but
     * the run is incomplete; do not feed it into a [BenchmarkSeries] as a normal run.
     */
    CANCELLED,
}

data class BenchmarkRunResult(
    val profile: ProfileRef,
    val timestampEpochMillis: Long,
    val status: RunStatus,
    val download: Metric<ThroughputStats>,
    val upload: Metric<ThroughputStats>,
    val idleLatency: Metric<LatencyStats>,
    val loadedLatencyDownload: Metric<LatencyStats>,
    val loadedLatencyUpload: Metric<LatencyStats>,
    /** Mean |ΔRTT| of consecutive successful idle probes, ms (see Stats.jitterMeanAbsDiff). */
    val jitterMs: Metric<Double>,
    /** Fraction 0..1 of lost RTT probes (idle + loaded). See [lossProbeKind]. */
    val probeLoss: Metric<Double>,
    val lossProbeKind: LossProbeKind,
    val connectionEstablishmentMs: Metric<Double>,
    /** Failed operations / attempted operations (establish, idle probes, transfers). */
    val failureRate: Double,
    val networkType: Metric<String>,
    val device: Metric<DeviceInfo>,
    val testDurationMs: Long,
    val bytesConsumed: Long,
    /** True if a source moved more bytes than it was allowed (recorded honestly, flagged). */
    val budgetOverrun: Boolean,
    val notes: List<String> = emptyList(),
) {
    val downloadMbps: Double? get() = download.valueOrNull()?.sustainedMbps
    val uploadMbps: Double? get() = upload.valueOrNull()?.sustainedMbps
}

sealed class BenchmarkOutcome {
    data class Ran(val result: BenchmarkRunResult) : BenchmarkOutcome()
    data class Refused(val reason: RefusalReason, val detail: String) : BenchmarkOutcome()
}

enum class RefusalReason { BACKGROUND_NOT_ALLOWED, CONSENT_REQUIRED, INVALID_CONFIG }
