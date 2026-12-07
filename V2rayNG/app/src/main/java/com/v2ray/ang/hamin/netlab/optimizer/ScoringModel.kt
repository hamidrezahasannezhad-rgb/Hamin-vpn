package com.v2ray.ang.hamin.netlab.optimizer

import kotlin.math.log10

/** Metrics the Balanced score is built from. */
enum class ScoreMetric(val label: String, val higherIsBetter: Boolean) {
    DOWNLOAD("download", true),
    UPLOAD("upload", true),
    IDLE_LATENCY("idle latency", false),
    LOADED_LATENCY("loaded latency (bufferbloat)", false),
    JITTER("jitter", false),
    LOSS("probe loss", false),
    RELIABILITY("reliability (1 - failure rate)", true),
    CONSISTENCY("run-to-run consistency", true),
}

/**
 * Balanced weights. They sum to 1.0. Latency-under-load gets the largest single weight because
 * it is what users feel (video calls, browsing while something downloads); download is next but
 * deliberately not dominant, so the highest-download config does not win by default.
 */
data class BalancedWeights(val weights: Map<ScoreMetric, Double> = DEFAULT) {
    init {
        require(weights.values.all { it >= 0.0 }) { "weights must be non-negative" }
        require(kotlin.math.abs(weights.values.sum() - 1.0) < 1e-9) { "weights must sum to 1.0" }
    }

    companion object {
        val DEFAULT: Map<ScoreMetric, Double> = mapOf(
            ScoreMetric.DOWNLOAD to 0.20,
            ScoreMetric.UPLOAD to 0.10,
            ScoreMetric.IDLE_LATENCY to 0.15,
            ScoreMetric.LOADED_LATENCY to 0.25,
            ScoreMetric.JITTER to 0.10,
            ScoreMetric.LOSS to 0.10,
            ScoreMetric.RELIABILITY to 0.05,
            ScoreMetric.CONSISTENCY to 0.05,
        )
    }
}

/**
 * Maps raw metric values to sub-scores in [0, 1] on ABSOLUTE scales (not relative to the
 * candidate set), so scores are comparable across runs and days (historical comparison).
 *
 *  - Throughput (log scale, saturating): s = clamp(log10(1 + x) / log10(1 + ref)), ref = 500 Mbps
 *    down, 100 Mbps up. Doubling speed matters less the faster you already are.
 *  - Lower-is-better metrics (linear between "good" and "bad"): s = clamp((bad - x) / (bad - good)).
 *      idle latency good 20 ms / bad 300 ms; loaded latency good 50 / bad 500 ms;
 *      jitter good 1 / bad 50 ms; loss good 0 / bad 0.05 (5 %).
 *  - Reliability: 1 - failureRate.
 *  - Consistency: clamp(1 - cv / 0.5) where cv = run-to-run CV of throughput (needs >= 2 runs).
 */
object SubScores {
    const val DOWN_REF_MBPS = 500.0
    const val UP_REF_MBPS = 100.0

    fun clamp01(x: Double) = x.coerceIn(0.0, 1.0)
    fun throughput(mbps: Double, ref: Double) = clamp01(log10(1.0 + mbps) / log10(1.0 + ref))
    fun lowerBetter(x: Double, good: Double, bad: Double) = clamp01((bad - x) / (bad - good))

    fun download(m: Double) = throughput(m, DOWN_REF_MBPS)
    fun upload(m: Double) = throughput(m, UP_REF_MBPS)
    fun idleLatency(ms: Double) = lowerBetter(ms, 20.0, 300.0)
    fun loadedLatency(ms: Double) = lowerBetter(ms, 50.0, 500.0)
    fun jitter(ms: Double) = lowerBetter(ms, 1.0, 50.0)
    fun loss(fraction: Double) = lowerBetter(fraction, 0.0, 0.05)
    fun reliability(failureRate: Double) = clamp01(1.0 - failureRate)
    fun consistency(cv: Double) = clamp01(1.0 - cv / 0.5)
}
