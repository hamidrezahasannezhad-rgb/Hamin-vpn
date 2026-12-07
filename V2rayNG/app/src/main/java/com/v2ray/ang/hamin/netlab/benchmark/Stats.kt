package com.v2ray.ang.hamin.netlab.benchmark

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure statistics used by the benchmark. All functions return null on empty / too-small input
 * instead of inventing a value.
 */
object Stats {

    fun mean(xs: List<Double>): Double? = if (xs.isEmpty()) null else xs.sum() / xs.size

    fun median(xs: List<Double>): Double? = percentile(xs, 50.0)

    /**
     * Percentile with linear interpolation between closest ranks (Hyndman & Fan type 7, the
     * default of R / NumPy). p in [0, 100].
     */
    fun percentile(xs: List<Double>, p: Double): Double? {
        require(p in 0.0..100.0) { "percentile must be in 0..100" }
        if (xs.isEmpty()) return null
        val s = xs.sorted()
        if (s.size == 1) return s[0]
        val h = (s.size - 1) * p / 100.0
        val lo = h.toInt()
        val hi = minOf(lo + 1, s.size - 1)
        return s[lo] + (h - lo) * (s[hi] - s[lo])
    }

    /** Sample standard deviation (n-1). Needs at least 2 values. */
    fun stdDev(xs: List<Double>): Double? {
        if (xs.size < 2) return null
        val m = xs.sum() / xs.size
        return sqrt(xs.sumOf { (it - m) * (it - m) } / (xs.size - 1))
    }

    /** Coefficient of variation = stdDev / mean. Null if < 2 values or mean is 0. */
    fun coefficientOfVariation(xs: List<Double>): Double? {
        val sd = stdDev(xs) ?: return null
        val m = mean(xs) ?: return null
        if (m == 0.0) return null
        return sd / m
    }

    /**
     * Jitter as used by NetLab: the mean absolute difference between consecutive successful
     * RTT samples, J = (1/(n-1)) * sum |R_i - R_{i-1}|. This is the unsmoothed form of the
     * RFC 3550 interarrival-jitter estimator (RFC 3550 §6.4.1 applies a 1/16 exponential
     * smoothing to the same |D| values; see [rfc3550Jitter]). Needs at least 2 samples.
     */
    fun jitterMeanAbsDiff(rttsInOrder: List<Double>): Double? {
        if (rttsInOrder.size < 2) return null
        var sum = 0.0
        for (i in 1 until rttsInOrder.size) sum += abs(rttsInOrder[i] - rttsInOrder[i - 1])
        return sum / (rttsInOrder.size - 1)
    }

    /** RFC 3550 §6.4.1 smoothed jitter: J += (|D| - J) / 16, over consecutive RTT samples. */
    fun rfc3550Jitter(rttsInOrder: List<Double>): Double? {
        if (rttsInOrder.size < 2) return null
        var j = 0.0
        for (i in 1 until rttsInOrder.size) j += (abs(rttsInOrder[i] - rttsInOrder[i - 1]) - j) / 16.0
        return j
    }

    fun bitsPerSecondToMbps(bps: Double): Double = bps / 1_000_000.0
}
