package com.v2ray.ang.hamin.netlab

import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkEngine
import com.v2ray.ang.hamin.netlab.benchmark.ByteSample
import com.v2ray.ang.hamin.netlab.benchmark.Stats
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class StatsTest {
    @Test
    fun medianAndPercentilesInterpolate() {
        val xs = listOf(10.0, 20.0, 30.0, 40.0)
        assertEquals(25.0, Stats.median(xs)!!, 1e-9)
        assertEquals(13.0, Stats.percentile(xs, 10.0)!!, 1e-9)
        assertEquals(37.0, Stats.percentile(xs, 90.0)!!, 1e-9)
        assertEquals(7.0, Stats.median(listOf(7.0))!!, 1e-9)
        assertNull(Stats.median(emptyList()))
    }

    @Test
    fun jitterIsMeanAbsoluteDifferenceOfConsecutiveRtts() {
        // |22-20| + |19-22| + |25-19| = 2 + 3 + 6 = 11 over 3 diffs
        assertEquals(11.0 / 3, Stats.jitterMeanAbsDiff(listOf(20.0, 22.0, 19.0, 25.0))!!, 1e-9)
        assertNull(Stats.jitterMeanAbsDiff(listOf(20.0)))
        // RFC 3550 smoothing: J1 = 2/16, J2 = J1 + (3 - J1)/16 ...
        val j1 = 2.0 / 16; val j2 = j1 + (3 - j1) / 16; val j3 = j2 + (6 - j2) / 16
        assertEquals(j3, Stats.rfc3550Jitter(listOf(20.0, 22.0, 19.0, 25.0))!!, 1e-9)
    }

    @Test
    fun coefficientOfVariationUsesSampleStdDev() {
        val xs = listOf(90.0, 100.0, 110.0)
        assertEquals(10.0, Stats.stdDev(xs)!!, 1e-9)
        assertEquals(0.1, Stats.coefficientOfVariation(xs)!!, 1e-9)
        assertNull(Stats.coefficientOfVariation(listOf(5.0)))
    }

    @Test
    fun intervalRatesExcludeWarmupAndConvertToMbps() {
        // 1 MB per 100 ms = 80 Mbps after warm-up; a 10 MB burst inside warm-up must be ignored.
        val samples = listOf(ByteSample(0, 0), ByteSample(100, 10_000_000), ByteSample(200, 11_000_000), ByteSample(300, 12_000_000))
        val rates = BenchmarkEngine.intervalRatesMbps(samples, warmupMillis = 100)
        assertEquals(listOf(80.0, 80.0), rates)
    }
}
