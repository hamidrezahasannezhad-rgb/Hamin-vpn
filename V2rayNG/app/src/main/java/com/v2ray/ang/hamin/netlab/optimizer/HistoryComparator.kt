package com.v2ray.ang.hamin.netlab.optimizer

import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkSeries
import com.v2ray.ang.hamin.netlab.core.Metric
import kotlin.math.abs

enum class Trend { IMPROVED, REGRESSED, WITHIN_NOISE, NOT_COMPARABLE }

data class MetricDelta(val metric: ScoreMetric, val previous: Double?, val current: Double?, val relativeChange: Double?, val trend: Trend)

data class HistoryComparison(
    val profileId: String,
    val configChanged: Boolean,
    val deltas: List<MetricDelta>,
) {
    fun trendOf(m: ScoreMetric) = deltas.first { it.metric == m }.trend
}

/**
 * Compares two series of the same profile over time. A change counts only if it exceeds the
 * noise band: max([MIN_NOISE], 2 × run-to-run CV of either series). Unavailable on either side
 * => NOT_COMPARABLE (never treated as a drop to zero).
 */
object HistoryComparator {
    const val MIN_NOISE = 0.10

    fun compare(previous: BenchmarkSeries, current: BenchmarkSeries): HistoryComparison {
        require(previous.profile.profileId == current.profile.profileId && previous.profile.engine == current.profile.engine) {
            "history comparison is per profile"
        }
        val noise = maxOf(MIN_NOISE, 2 * (previous.throughputRunCv ?: 0.0), 2 * (current.throughputRunCv ?: 0.0))
        fun d(m: ScoreMetric, a: Metric<Double>, b: Metric<Double>): MetricDelta {
            val p = a.valueOrNull(); val c = b.valueOrNull()
            if (p == null || c == null) return MetricDelta(m, p, c, null, Trend.NOT_COMPARABLE)
            val base = if (p == 0.0) (if (c == 0.0) 1.0 else abs(c)) else abs(p)
            val rel = (c - p) / base
            val trend = when {
                abs(rel) <= noise -> Trend.WITHIN_NOISE
                (rel > 0) == m.higherIsBetter -> Trend.IMPROVED
                else -> Trend.REGRESSED
            }
            return MetricDelta(m, p, c, rel, trend)
        }
        return HistoryComparison(
            profileId = current.profile.profileId,
            configChanged = previous.profile.configVersion != current.profile.configVersion,
            deltas = listOf(
                d(ScoreMetric.DOWNLOAD, previous.downloadMbps, current.downloadMbps),
                d(ScoreMetric.UPLOAD, previous.uploadMbps, current.uploadMbps),
                d(ScoreMetric.IDLE_LATENCY, previous.idleLatencyMs, current.idleLatencyMs),
                d(ScoreMetric.LOADED_LATENCY, previous.loadedLatencyMs, current.loadedLatencyMs),
                d(ScoreMetric.JITTER, previous.jitterMs, current.jitterMs),
                d(ScoreMetric.LOSS, previous.loss, current.loss),
            ),
        )
    }
}
