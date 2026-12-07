package com.v2ray.ang.hamin.netlab.benchmark

import com.v2ray.ang.hamin.netlab.core.Metric
import com.v2ray.ang.hamin.netlab.core.ProfileRef
import com.v2ray.ang.hamin.netlab.core.UnavailableReason

enum class Repeatability { REPEATABLE, NOT_REPEATABLE, INSUFFICIENT_RUNS }

/**
 * Aggregate of several runs of one profile at one config version. Each aggregate is the median
 * of the per-run values that were actually measured; runs where a metric was unavailable are
 * skipped for that metric (never counted as zero).
 */
data class BenchmarkSeries(
    val profile: ProfileRef,
    val runs: Int,
    val downloadMbps: Metric<Double>,
    val uploadMbps: Metric<Double>,
    val idleLatencyMs: Metric<Double>,
    val loadedLatencyMs: Metric<Double>,
    val jitterMs: Metric<Double>,
    val loss: Metric<Double>,
    val failureRate: Double,
    /** CV across runs of sustained download (and upload when available): max of the two. */
    val throughputRunCv: Double?,
    val repeatability: Repeatability,
    val latestTimestamp: Long,
) {
    companion object {
        const val MIN_RUNS_FOR_REPEATABILITY = 3
        const val REPEATABLE_CV_MAX = 0.15

        fun of(results: List<BenchmarkRunResult>): BenchmarkSeries {
            require(results.isNotEmpty()) { "no runs" }
            val p = results.first().profile
            require(results.all { it.profile == p }) { "runs from different profiles/config versions must not be mixed" }
            fun agg(sel: (BenchmarkRunResult) -> Double?): Metric<Double> {
                val v = results.mapNotNull(sel)
                return if (v.isEmpty()) Metric.Unavailable(UnavailableReason.ALL_ATTEMPTS_FAILED, "unavailable in all ${results.size} runs")
                else Metric.Available(Stats.median(v)!!)
            }
            val downs = results.mapNotNull { it.downloadMbps }
            val ups = results.mapNotNull { it.uploadMbps }
            val cv = listOfNotNull(Stats.coefficientOfVariation(downs), Stats.coefficientOfVariation(ups)).maxOrNull()
            val rep = when {
                downs.size < MIN_RUNS_FOR_REPEATABILITY || cv == null -> Repeatability.INSUFFICIENT_RUNS
                cv <= REPEATABLE_CV_MAX -> Repeatability.REPEATABLE
                else -> Repeatability.NOT_REPEATABLE
            }
            // Loaded latency: worst (max) of download/upload loaded medians per run, i.e. the bufferbloat the user feels.
            val loaded = { r: BenchmarkRunResult ->
                listOfNotNull(r.loadedLatencyDownload.valueOrNull()?.medianMs, r.loadedLatencyUpload.valueOrNull()?.medianMs).maxOrNull()
            }
            return BenchmarkSeries(
                profile = p,
                runs = results.size,
                downloadMbps = agg { it.downloadMbps },
                uploadMbps = agg { it.uploadMbps },
                idleLatencyMs = agg { it.idleLatency.valueOrNull()?.medianMs },
                loadedLatencyMs = agg(loaded),
                jitterMs = agg { it.jitterMs.valueOrNull() },
                loss = agg { it.probeLoss.valueOrNull() },
                failureRate = results.map { it.failureRate }.average(),
                throughputRunCv = cv,
                repeatability = rep,
                latestTimestamp = results.maxOf { it.timestampEpochMillis },
            )
        }
    }
}
