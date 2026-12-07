package com.v2ray.ang.hamin.netlab

import com.v2ray.ang.hamin.netlab.benchmark.Repeatability
import com.v2ray.ang.hamin.netlab.core.Confidence
import com.v2ray.ang.hamin.netlab.optimizer.BalancedWeights
import com.v2ray.ang.hamin.netlab.optimizer.HistoryComparator
import com.v2ray.ang.hamin.netlab.optimizer.RankingMode
import com.v2ray.ang.hamin.netlab.optimizer.ScoreMetric
import com.v2ray.ang.hamin.netlab.optimizer.SmartPerformanceOptimizer
import com.v2ray.ang.hamin.netlab.optimizer.SubScores
import com.v2ray.ang.hamin.netlab.optimizer.Trend
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OptimizerTest {
    private val opt = SmartPerformanceOptimizer()

    /**
     * Fixture input only: figures the user reported from one speed test run outside NetLab (MCI 5G, Samsung
     * A73, PattNG Aether). NetLab did not measure them and makes no performance claim from them:
     * 666.33 Mbps down, idle 20 ms, loaded 472 ms, jitter 2 ms. Upload/loss were not part of the
     * reference; the upload value below is an assumed fixture value, not a measurement.
     */
    private val aetherA73 = series("aether-a73-reference", down = 666.33, up = 60.0, idle = 20.0, loaded = 472.0, jitter = 2.0, loss = 0.0)
    private val calmer = series("calmer", down = 150.0, up = 40.0, idle = 25.0, loaded = 60.0, jitter = 3.0, loss = 0.0)

    @Test
    fun weightsAreDocumentedAndSumToOne() {
        assertEquals(1.0, BalancedWeights.DEFAULT.values.sum(), 1e-12)
        assertTrue(BalancedWeights.DEFAULT.getValue(ScoreMetric.LOADED_LATENCY) > BalancedWeights.DEFAULT.getValue(ScoreMetric.DOWNLOAD))
        assertThrows(IllegalArgumentException::class.java) { BalancedWeights(mapOf(ScoreMetric.DOWNLOAD to 0.5)) }
    }

    @Test
    fun maxSpeedRanksBySustainedDownPlusUp() {
        val r = opt.rank(RankingMode.MAXIMUM_SPEED, listOf(calmer, aetherA73))
        assertEquals("aether-a73-reference", r.winner!!.profile.profileId)
        assertEquals(726.33, r.winner!!.score!!, 1e-9)
        assertTrue(r.explanation.contains("download + upload"))
    }

    @Test
    fun maxSpeedUsesCommonBasisWhenUploadMissing() {
        val noUp = series("noUp", 400.0, null, 20.0, 100.0, 2.0, 0.0)
        val withUp = series("withUp", 380.0, 90.0, 20.0, 100.0, 2.0, 0.0)
        val r = opt.rank(RankingMode.MAXIMUM_SPEED, listOf(withUp, noUp))
        assertEquals("noUp", r.winner!!.profile.profileId) // compared on download only
        assertTrue(r.explanation.contains("download only"))
    }

    @Test
    fun maxSpeedTieGuardPrefersSteadierConfig() {
        val fastShaky = series("fastShaky", 305.0, 50.0, 20.0, 100.0, 2.0, 0.0, cv = 0.12)
        val steady = series("steady", 300.0, 50.0, 20.0, 100.0, 2.0, 0.0, cv = 0.02)
        val r = opt.rank(RankingMode.MAXIMUM_SPEED, listOf(fastShaky, steady))
        assertEquals("steady", r.winner!!.profile.profileId)
        assertTrue(r.explanation.contains("steadier"))
    }

    @Test
    fun maxSpeedDemotesUnstableConfigs() {
        val flaky = series("flaky", 900.0, 100.0, 20.0, 100.0, 2.0, 0.0, failure = 0.4)
        val notRepeatable = series("notRep", 800.0, 100.0, 20.0, 100.0, 2.0, 0.0, rep = Repeatability.NOT_REPEATABLE, cv = 0.4)
        val r = opt.rank(RankingMode.MAXIMUM_SPEED, listOf(flaky, notRepeatable, calmer))
        assertEquals(listOf("calmer", "flaky", "notRep"), r.candidates.map { it.profile.profileId })
        assertTrue(r.candidates[1].demoted)
    }

    @Test
    fun balancedPenalisesBufferbloatOfTheA73Reference() {
        val r = opt.rank(RankingMode.BALANCED, listOf(aetherA73, calmer))
        assertEquals("calmer", r.winner!!.profile.profileId)
        val a73 = r.candidates.first { it.profile.profileId == "aether-a73-reference" }
        // 472 ms loaded latency => (500-472)/(500-50) ≈ 0.062 sub-score
        assertEquals((500.0 - 472.0) / 450.0, a73.subScores.getValue(ScoreMetric.LOADED_LATENCY), 1e-9)
        assertEquals(1.0, a73.subScores.getValue(ScoreMetric.DOWNLOAD), 1e-9)
        assertTrue(r.winner!!.score!! - a73.score!! > 0.1)
        assertTrue(r.explanation.contains("loaded latency"), r.explanation)
        assertTrue(r.explanation.contains("Runner-up is ahead on download"), r.explanation)
    }

    @Test
    fun balancedDoesNotSimplyFollowDownload() {
        val r = opt.rank(RankingMode.BALANCED, listOf(aetherA73, calmer))
        val maxDown = listOf(aetherA73, calmer).maxByOrNull { it.downloadMbps.valueOrNull()!! }!!
        assertTrue(r.winner!!.profile != maxDown.profile)
    }

    @Test
    fun balancedRenormalisesUnavailableMetricsAndLowersConfidence() {
        val full = series("full", 200.0, 50.0, 30.0, 100.0, 3.0, 0.0)
        val partial = series("partial", 200.0, null, 30.0, null, 3.0, null, runs = 1, cv = null, rep = Repeatability.INSUFFICIENT_RUNS)
        val r = opt.rank(RankingMode.BALANCED, listOf(full, partial))
        val p = r.candidates.first { it.profile.profileId == "partial" }
        assertEquals(listOf(ScoreMetric.UPLOAD, ScoreMetric.LOADED_LATENCY, ScoreMetric.LOSS, ScoreMetric.CONSISTENCY), p.unavailableMetrics)
        assertEquals(0.20 + 0.15 + 0.10 + 0.05, p.weightCoverage, 1e-9)
        val expected = (0.20 * SubScores.download(200.0) + 0.15 * SubScores.idleLatency(30.0) + 0.10 * SubScores.jitter(3.0) + 0.05 * 1.0) / 0.50
        assertEquals(expected, p.score!!, 1e-9)
        assertEquals(Confidence.LOW, p.confidence)
        assertEquals(Confidence.HIGH, r.candidates.first { it.profile.profileId == "full" }.confidence)
        assertTrue(p.notes.first().contains("renormalised"))
    }

    @Test
    fun balancedRefusesToScoreWithTooLittleData() {
        val thin = series("thin", 300.0, null, null, null, null, null, runs = 1, cv = null)
        val r = opt.rank(RankingMode.BALANCED, listOf(thin))
        assertNull(r.winner)
        assertNull(r.candidates.single().score)
        assertTrue(r.explanation.contains("No candidate"))
    }

    @Test
    fun historyComparisonUsesNoiseBandAndPerProfile() {
        val before = series("p", 300.0, 50.0, 20.0, 400.0, 2.0, 0.01)
        val after = series("p", 310.0, 30.0, 20.0, 120.0, 2.0, null)
        val h = HistoryComparator.compare(before, after)
        assertEquals(Trend.WITHIN_NOISE, h.trendOf(ScoreMetric.DOWNLOAD))
        assertEquals(Trend.REGRESSED, h.trendOf(ScoreMetric.UPLOAD))
        assertEquals(Trend.IMPROVED, h.trendOf(ScoreMetric.LOADED_LATENCY))
        assertEquals(Trend.NOT_COMPARABLE, h.trendOf(ScoreMetric.LOSS))
        assertThrows(IllegalArgumentException::class.java) { HistoryComparator.compare(before, calmer) }
    }
}
