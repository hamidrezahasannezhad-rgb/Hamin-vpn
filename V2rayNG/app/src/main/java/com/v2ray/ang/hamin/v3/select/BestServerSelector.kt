package com.v2ray.ang.hamin.v3.select

import com.v2ray.ang.hamin.v3.health.HealthThresholds
import com.v2ray.ang.hamin.v3.health.JitterEstimator
import com.v2ray.ang.hamin.v3.memory.MemoryCandidate
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import kotlin.math.pow

/**
 * HAMIN "connect best": one profile as the selector sees it. [history] is its bounded test history (see
 * [TestHistory]), oldest first, including the result of the test round just run. [memory] is what network memory
 * (real traffic on this network and day part, see NetworkMemory.rank) knows about it, or null.
 */
data class SelectionCandidate(
    val guid: String,
    val favorite: Boolean = false,
    val history: List<TestSample> = emptyList(),
    val memory: MemoryCandidate? = null,
)

/** The score of one eligible profile and the measured parts it came from (for logs, the UI and tests). */
data class ScoredCandidate(
    val guid: String,
    val score: Double,
    /** Effective real delay: the fresh result blended with the median of recent successful real results. */
    val latencyMillis: Int,
    /** Null when there are fewer than [JitterEstimator.MIN_SAMPLES] successful real results. */
    val jitterMillis: Int?,
    /** Age-weighted, smoothed share of successful real results (0..1). */
    val successRatio: Double,
    val realSamples: Int,
    val recentFailures: Int,
    val favorite: Boolean,
)

/**
 * HAMIN: picks the best profile after a fresh real-delay round. Not ping-only: a profile is eligible only when its
 * newest *real* delay result (a request through the profile, not a TCP connect) is a success from this round, and it
 * is then ranked by
 *  - real delay (fresh result blended with the median of recent successes),
 *  - consistency: age-weighted success rate over recent real results (smoothed, so one lucky result is not certainty),
 *  - recent failures (real and, at half weight, TCP) in the last day,
 *  - jitter across successful results when there are enough samples ([JitterEstimator], unknown is neutral),
 *  - the age of every sample (older results weigh less, half-life [HALF_LIFE_MILLIS]),
 *  - the weak-connection thresholds of [HealthThresholds] (the same ones the connection health check uses),
 *  - network memory of real traffic on this network and day part, when it has the profile (and its slow-route flag).
 * Pure and deterministic; the caller supplies the clock.
 */
object BestServerSelector {
    const val HALF_LIFE_MILLIS = 24L * 3600 * 1000
    const val RECENT_FAILURE_WINDOW_MILLIS = 24L * 3600 * 1000
    const val LATENCY_CAP_MILLIS = 3000.0

    const val W_LATENCY = 45.0
    const val W_SUCCESS = 35.0
    const val W_JITTER = 15.0
    const val JITTER_CAP_MILLIS = 500.0
    const val FAILURE_PENALTY = 6.0
    const val TCP_FAILURE_PENALTY = 3.0
    const val MAX_FAILURE_PENALTY = 18.0
    const val WEAK_LATENCY_PENALTY = 8.0
    const val WEAK_JITTER_PENALTY = 5.0
    const val LOW_SUCCESS_PENALTY = 5.0
    const val MEMORY_BONUS = 10.0
    const val SLOW_ROUTE_PENALTY = 15.0

    /** Default number of profiles tested in one "connect best" round and of connection attempts. */
    const val DEFAULT_MAX_TESTS = 40
    const val DEFAULT_MAX_ATTEMPTS = 3
    private const val SHORTLIST_SIZE = 5

    /**
     * Score of [c], or null when it is not eligible: no real result newer than [freshSinceMillis], or that result
     * failed.
     */
    fun score(
        c: SelectionCandidate,
        nowMillis: Long,
        freshSinceMillis: Long,
        thresholds: HealthThresholds = HealthThresholds(),
        roundId: String? = null,
    ): ScoredCandidate? {
        if (c.guid.isBlank()) return null
        val recent = c.history.filter { nowMillis - it.atMillis in 0..TestHistory.MAX_AGE_MILLIS }.sortedBy { it.atMillis }
        val real = recent.filter { it.real }
        val latest = real.lastOrNull {
            roundId == null || (roundId.isNotBlank() && it.roundId == roundId && it.testId.isNotBlank())
        } ?: return null
        if (!latest.ok || latest.atMillis < freshSinceMillis) return null

        var okWeight = 0.0
        var allWeight = 0.0
        for (s in real) {
            val w = weight(nowMillis - s.atMillis)
            allWeight += w
            if (s.ok) okWeight += w
        }
        // Laplace smoothing: one success is promising, several in a row are evidence.
        val successRatio = (okWeight + 1.0) / (allWeight + 2.0)

        val okDelays = real.filter { it.ok }.map { it.delayMillis.toInt() }
        val median = okDelays.takeLast(5).sorted().let { it[it.size / 2] }
        val latency = (0.6 * latest.delayMillis + 0.4 * median).toInt()
        val jitter = JitterEstimator.estimate(okDelays)

        val realFailures = real.count { !it.ok && nowMillis - it.atMillis <= RECENT_FAILURE_WINDOW_MILLIS }
        val tcpFailures = recent.count { !it.real && !it.ok && nowMillis - it.atMillis <= RECENT_FAILURE_WINDOW_MILLIS }
        val failurePenalty = (realFailures * FAILURE_PENALTY + tcpFailures * TCP_FAILURE_PENALTY).coerceAtMost(MAX_FAILURE_PENALTY)

        val latencyPart = W_LATENCY * (1.0 - (latency / LATENCY_CAP_MILLIS).coerceIn(0.0, 1.0))
        val successPart = W_SUCCESS * successRatio
        // Unknown jitter is neutral (the middle of its range), neither perfect nor worst.
        val jitterPart = if (jitter == null) W_JITTER / 2 else W_JITTER * (1.0 - (jitter / JITTER_CAP_MILLIS).coerceAtMost(1.0))

        var penalties = failurePenalty
        if (latency > thresholds.weakLatencyMillis) penalties += WEAK_LATENCY_PENALTY
        if (jitter != null && jitter > thresholds.weakJitterMillis) penalties += WEAK_JITTER_PENALTY
        if (real.size >= 3 && okWeight / allWeight < thresholds.minSuccessRatio) penalties += LOW_SUCCESS_PENALTY

        val memoryPart = c.memory?.takeIf { it.profileId == c.guid && it.score.isFinite() }?.let { m ->
            val bonus = MEMORY_BONUS * (m.score / 100.0).coerceIn(0.0, 1.0) * (if (m.needsRevalidation) 0.5 else 1.0)
            bonus - if (m.slowRealTraffic) SLOW_ROUTE_PENALTY else 0.0
        } ?: 0.0

        return ScoredCandidate(
            guid = c.guid,
            score = latencyPart + successPart + jitterPart - penalties + memoryPart,
            latencyMillis = latency,
            jitterMillis = jitter,
            successRatio = successRatio,
            realSamples = real.size,
            recentFailures = realFailures + tcpFailures,
            favorite = c.favorite,
        )
    }

    /**
     * Eligible candidates, best first. With [preferFavorites] every eligible favorite comes before every other
     * profile. Ties go to the lower delay, then the guid, so the order is stable.
     */
    fun rank(
        candidates: List<SelectionCandidate>,
        nowMillis: Long,
        freshSinceMillis: Long,
        preferFavorites: Boolean = false,
        thresholds: HealthThresholds = HealthThresholds(),
        roundId: String? = null,
    ): List<ScoredCandidate> = candidates
        .mapNotNull { score(it, nowMillis, freshSinceMillis, thresholds, roundId) }
        .distinctBy { it.guid }
        .sortedWith(
            compareBy<ScoredCandidate> { if (preferFavorites) !it.favorite else false }
                .thenByDescending { it.score }
                .thenBy { it.latencyMillis }
                .thenBy { it.guid },
        )

    /**
     * Which profiles to test in one round when the scope is larger than [max]: profiles with a past real success
     * first (best past score first), then untested ones in list order, then those whose last real test failed.
     * Favorites go first with [preferFavorites]. Returns guids in test order, at most [max].
     */
    fun planTests(
        candidates: List<SelectionCandidate>,
        nowMillis: Long,
        max: Int = DEFAULT_MAX_TESTS,
        preferFavorites: Boolean = false,
    ): List<String> {
        if (max <= 0) return emptyList()
        val unique = candidates.filter { it.guid.isNotBlank() }.distinctBy { it.guid }
        // Try a short round only with five independently supported paths in this network/day part.
        // Never skip an unmeasured favorite when the caller explicitly prioritizes favorites.
        if (unique.size > SHORTLIST_SIZE && max >= SHORTLIST_SIZE) {
            val trusted = unique.filter { c ->
                val m = c.memory ?: return@filter false
                m.profileId == c.guid && m.score.isFinite() && m.score > 0 && !m.needsRevalidation &&
                    !m.slowRealTraffic && m.ageMillis in 0..NetworkMemory.FRESH_MILLIS &&
                    m.samples >= NetworkMemory.MIN_TRANSFERS && m.recentSuccesses >= NetworkMemory.MIN_TRANSFERS &&
                    (m.effectiveLatencyMillis ?: 0) > 0 && (m.throughputKbps ?: 0) > 0 &&
                    c.history.lastOrNull { it.real && nowMillis - it.atMillis in 0..NetworkMemory.FRESH_MILLIS }?.ok != false
            }
            if (trusted.size >= SHORTLIST_SIZE && (!preferFavorites || trusted.count { it.favorite } == unique.count { it.favorite })) {
                return trusted.sortedWith(
                    compareBy<SelectionCandidate> { preferFavorites && !it.favorite }
                        .thenByDescending { it.memory!!.score }
                        .thenBy { it.memory!!.effectiveLatencyMillis }
                        .thenBy { it.guid },
                ).take(SHORTLIST_SIZE).map { it.guid }
            }
        }
        return fullPlan(unique, nowMillis, max, preferFavorites)
    }

    /** Original bounded exploration order. Also supplies untested backups if all five fail. */
    internal fun fullPlan(
        unique: List<SelectionCandidate>,
        nowMillis: Long,
        max: Int,
        preferFavorites: Boolean,
    ): List<String> {
        if (unique.size <= max) return unique.map { it.guid }
        val indexed = unique.withIndex().map { (i, c) ->
            val past = score(c, nowMillis, freshSinceMillis = 0L)
            val lastReal = c.history.lastOrNull { it.real && nowMillis - it.atMillis in 0..TestHistory.MAX_AGE_MILLIS }
            val tier = when {
                past != null -> 0
                lastReal == null -> 1
                else -> 2
            }
            Triple(c, tier, past?.score ?: 0.0) to i
        }
        return indexed.sortedWith(
            compareBy<Pair<Triple<SelectionCandidate, Int, Double>, Int>> { if (preferFavorites) !it.first.first.favorite else false }
                .thenBy { it.first.second }
                .thenByDescending { it.first.third }
                .thenBy { it.second },
        ).take(max).map { it.first.first.guid }
    }

    private fun weight(ageMillis: Long): Double = 0.5.pow(ageMillis.coerceAtLeast(0L).toDouble() / HALF_LIFE_MILLIS)
}
