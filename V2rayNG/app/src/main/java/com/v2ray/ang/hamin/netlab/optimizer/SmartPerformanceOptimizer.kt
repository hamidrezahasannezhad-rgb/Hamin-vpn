package com.v2ray.ang.hamin.netlab.optimizer

import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkSeries
import com.v2ray.ang.hamin.netlab.benchmark.Repeatability
import com.v2ray.ang.hamin.netlab.core.Confidence
import com.v2ray.ang.hamin.netlab.core.ProfileRef
import java.util.Locale

enum class RankingMode { MAXIMUM_SPEED, BALANCED }

data class RankedCandidate(
    val profile: ProfileRef,
    val rank: Int,
    /** MAXIMUM_SPEED: Mbps on the common basis. BALANCED: weighted score in [0,1]. */
    val score: Double?,
    val confidence: Confidence,
    /** Per-metric sub-score in [0,1] (BALANCED only); missing key = metric unavailable. */
    val subScores: Map<ScoreMetric, Double> = emptyMap(),
    /** Share of the total weight actually backed by measurements (BALANCED). */
    val weightCoverage: Double = 1.0,
    val unavailableMetrics: List<ScoreMetric> = emptyList(),
    /** True if the candidate failed a stability guard and was ranked after stable ones. */
    val demoted: Boolean = false,
    val notes: List<String> = emptyList(),
)

data class Ranking(
    val mode: RankingMode,
    val candidates: List<RankedCandidate>,
    val explanation: String,
) {
    val winner: RankedCandidate? get() = candidates.firstOrNull { it.score != null }
}

/**
 * Ranks benchmarked configs. Engine-agnostic: works on [BenchmarkSeries] of any engine.
 *
 * MAXIMUM_SPEED: sorts by sustained (down + up) Mbps. If any candidate lacks an upload value,
 * all are compared on download only (a common basis) and the explanation says so. Guards:
 *   - stability: failureRate > [MAX_FAILURE_RATE] or NOT_REPEATABLE runs => demoted below stable;
 *   - tie: candidates within [TIE_TOLERANCE] of the group leader are ordered by lower run CV,
 *     then lower failure rate (a steadier config wins a near-tie).
 *
 * BALANCED: score = Σ w_i·s_i / Σ w_i over AVAILABLE metrics (weights renormalised), see
 * [BalancedWeights] and [SubScores]. Coverage = Σ available w_i. Below [MIN_COVERAGE] the
 * candidate gets no score. Confidence combines coverage and number of runs.
 */
class SmartPerformanceOptimizer(private val weights: BalancedWeights = BalancedWeights()) {

    fun rank(mode: RankingMode, candidates: List<BenchmarkSeries>): Ranking = when (mode) {
        RankingMode.MAXIMUM_SPEED -> rankMaxSpeed(candidates)
        RankingMode.BALANCED -> rankBalanced(candidates)
    }

    // ---------------- Maximum speed ----------------

    private fun rankMaxSpeed(cands: List<BenchmarkSeries>): Ranking {
        val useUpload = cands.isNotEmpty() && cands.all { it.uploadMbps.isAvailable }
        fun speed(s: BenchmarkSeries): Double? {
            val d = s.downloadMbps.valueOrNull() ?: return null
            return if (useUpload) d + s.uploadMbps.valueOrNull()!! else d
        }
        fun unstable(s: BenchmarkSeries) = s.failureRate > MAX_FAILURE_RATE || s.repeatability == Repeatability.NOT_REPEATABLE

        val measured = cands.filter { speed(it) != null }
        val ordered = tieGrouped(measured.filterNot(::unstable), ::speed) + tieGrouped(measured.filter(::unstable), ::speed)
        val ranked = ordered.mapIndexed { i, s ->
            RankedCandidate(
                profile = s.profile, rank = i + 1, score = speed(s),
                confidence = confidenceFor(if (useUpload) 1.0 else 0.7, s),
                demoted = unstable(s),
                notes = buildList {
                    if (unstable(s)) add(String.format(Locale.US, "Demoted: failure rate %.0f%%, repeatability %s.", s.failureRate * 100, s.repeatability))
                },
            )
        } + cands.filter { speed(it) == null }.map {
            RankedCandidate(it.profile, 0, null, Confidence.LOW, notes = listOf("No sustained download measured; not ranked."))
        }
        return Ranking(RankingMode.MAXIMUM_SPEED, ranked, explainMaxSpeed(ranked, useUpload, cands))
    }

    private fun tieGrouped(list: List<BenchmarkSeries>, speed: (BenchmarkSeries) -> Double?): List<BenchmarkSeries> {
        val remaining = list.sortedByDescending { speed(it)!! }.toMutableList()
        val out = mutableListOf<BenchmarkSeries>()
        while (remaining.isNotEmpty()) {
            val lead = speed(remaining.first())!!
            val group = remaining.filter { speed(it)!! >= lead * (1 - TIE_TOLERANCE) }
            remaining.removeAll(group)
            out += group.sortedWith(
                compareBy<BenchmarkSeries>({ it.throughputRunCv ?: Double.MAX_VALUE }, { it.failureRate }).thenByDescending { speed(it)!! }
            )
        }
        return out
    }

    private fun explainMaxSpeed(r: List<RankedCandidate>, useUpload: Boolean, c: List<BenchmarkSeries>): String {
        val w = r.firstOrNull { it.score != null } ?: return "No candidate had a measured sustained download; nothing to recommend."
        val s = c.first { it.profile == w.profile }
        val basis = if (useUpload) "sustained download + upload" else "sustained download only (upload was unavailable for at least one candidate)"
        val sb = StringBuilder()
        sb.append(String.format(Locale.US, "Maximum Speed picks %s: %.1f Mbps on %s", w.profile.displayName, w.score, basis))
        s.uploadMbps.valueOrNull()?.let { sb.append(String.format(Locale.US, " (down %.1f, up %.1f)", s.downloadMbps.valueOrNull(), it)) }
        sb.append(". ")
        r.getOrNull(1)?.takeIf { it.score != null }?.let {
            sb.append(String.format(Locale.US, "Next: %s at %.1f Mbps. ", it.profile.displayName, it.score))
            if (it.score!! >= w.score!! * (1 - TIE_TOLERANCE) && it.score > w.score) sb.append("That was within ${(TIE_TOLERANCE * 100).toInt()}% and less stable, so the steadier config was preferred. ")
        }
        if (w.demoted) sb.append("Warning: every candidate failed a stability guard. ")
        sb.append("This mode ignores latency; see Balanced for responsiveness.")
        sb.append(" Confidence: ${w.confidence}.")
        return sb.toString()
    }

    // ---------------- Balanced ----------------

    fun subScores(s: BenchmarkSeries): Map<ScoreMetric, Double> = buildMap {
        s.downloadMbps.valueOrNull()?.let { put(ScoreMetric.DOWNLOAD, SubScores.download(it)) }
        s.uploadMbps.valueOrNull()?.let { put(ScoreMetric.UPLOAD, SubScores.upload(it)) }
        s.idleLatencyMs.valueOrNull()?.let { put(ScoreMetric.IDLE_LATENCY, SubScores.idleLatency(it)) }
        s.loadedLatencyMs.valueOrNull()?.let { put(ScoreMetric.LOADED_LATENCY, SubScores.loadedLatency(it)) }
        s.jitterMs.valueOrNull()?.let { put(ScoreMetric.JITTER, SubScores.jitter(it)) }
        s.loss.valueOrNull()?.let { put(ScoreMetric.LOSS, SubScores.loss(it)) }
        put(ScoreMetric.RELIABILITY, SubScores.reliability(s.failureRate))
        s.throughputRunCv?.let { put(ScoreMetric.CONSISTENCY, SubScores.consistency(it)) }
    }

    private fun rankBalanced(cands: List<BenchmarkSeries>): Ranking {
        val scored = cands.map { s ->
            val sub = subScores(s)
            val coverage = sub.keys.sumOf { weights.weights.getValue(it) }
            val score = if (coverage + 1e-9 < MIN_COVERAGE || ScoreMetric.DOWNLOAD !in sub) null
            else sub.entries.sumOf { (k, v) -> weights.weights.getValue(k) * v } / coverage
            Triple(s, sub, score to coverage)
        }
        val ordered = scored.sortedWith(compareByDescending<Triple<BenchmarkSeries, Map<ScoreMetric, Double>, Pair<Double?, Double>>> { it.third.first ?: -1.0 })
        val ranked = ordered.mapIndexed { i, (s, sub, sc) ->
            val unavailable = ScoreMetric.values().filter { it !in sub }
            RankedCandidate(
                profile = s.profile,
                rank = if (sc.first == null) 0 else i + 1,
                score = sc.first,
                confidence = if (sc.first == null) Confidence.LOW else confidenceFor(sc.second, s),
                subScores = sub,
                weightCoverage = sc.second,
                unavailableMetrics = unavailable,
                notes = buildList {
                    if (unavailable.isNotEmpty()) add("Unavailable (weights renormalised): " + unavailable.joinToString { it.label } + ".")
                    if (sc.first == null) add("Too few metrics measured (coverage ${pct(sc.second)}); not ranked.")
                },
            )
        }
        return Ranking(RankingMode.BALANCED, ranked, explainBalanced(ranked, cands))
    }

    private fun explainBalanced(r: List<RankedCandidate>, c: List<BenchmarkSeries>): String {
        val w = r.firstOrNull { it.score != null } ?: return "No candidate had enough measured metrics for a Balanced score."
        val ws = c.first { it.profile == w.profile }
        val sb = StringBuilder(String.format(Locale.US, "Balanced picks %s (score %.2f / 1, confidence %s). ", w.profile.displayName, w.score, w.confidence))
        sb.append("Measured: ").append(describe(ws)).append(". ")
        val runner = r.getOrNull(1)?.takeIf { it.score != null }
        if (runner != null) {
            val rs = c.first { it.profile == runner.profile }
            // Contribution difference per metric, using each candidate's own renormalised weights.
            val diffs = ScoreMetric.values().mapNotNull { m ->
                val a = w.subScores[m]; val b = runner.subScores[m]
                if (a == null || b == null) null else m to weights.weights.getValue(m) * (a - b)
            }.sortedByDescending { kotlin.math.abs(it.second) }
            sb.append(String.format(Locale.US, "Runner-up %s scored %.2f (%s). ", runner.profile.displayName, runner.score, describe(rs)))
            val gains = diffs.filter { it.second > 0.005 }.take(2)
            val losses = diffs.filter { it.second < -0.005 }.take(2)
            if (gains.isNotEmpty()) sb.append("Winner is ahead on ").append(gains.joinToString { "${it.first.label} (+${fmt2(it.second)})" }).append(". ")
            if (losses.isNotEmpty()) sb.append("Runner-up is ahead on ").append(losses.joinToString { "${it.first.label} (${fmt2(it.second)})" }).append(", but not enough to win. ")
        }
        if (w.unavailableMetrics.isNotEmpty()) sb.append("Not measured for the winner: ").append(w.unavailableMetrics.joinToString { it.label }).append(" — weights were renormalised over the rest (coverage ${pct(w.weightCoverage)}).")
        return sb.toString().trim()
    }

    private fun describe(s: BenchmarkSeries): String = listOfNotNull(
        s.downloadMbps.valueOrNull()?.let { "down ${fmt1(it)} Mbps" },
        s.uploadMbps.valueOrNull()?.let { "up ${fmt1(it)} Mbps" },
        s.idleLatencyMs.valueOrNull()?.let { "idle ${fmt1(it)} ms" },
        s.loadedLatencyMs.valueOrNull()?.let { "loaded ${fmt1(it)} ms" },
        s.jitterMs.valueOrNull()?.let { "jitter ${fmt1(it)} ms" },
        s.loss.valueOrNull()?.let { "loss ${pct(it)}" },
    ).joinToString(", ")

    private fun confidenceFor(coverage: Double, s: BenchmarkSeries): Confidence {
        val runFactor = minOf(1.0, s.runs / BenchmarkSeries.MIN_RUNS_FOR_REPEATABILITY.toDouble())
        var c = coverage * runFactor
        if (s.repeatability == Repeatability.NOT_REPEATABLE) c = minOf(c, 0.6)
        return when {
            c >= 0.8 -> Confidence.HIGH
            c >= 0.5 -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
    }

    companion object {
        const val TIE_TOLERANCE = 0.05
        const val MAX_FAILURE_RATE = 0.25
        const val MIN_COVERAGE = 0.5
        private fun fmt1(x: Double) = String.format(Locale.US, "%.1f", x)
        private fun fmt2(x: Double) = String.format(Locale.US, "%.2f", x)
        private fun pct(x: Double) = String.format(Locale.US, "%.0f%%", x * 100)
    }
}
