package com.v2ray.ang.hamin.v3.memory

enum class DayPart { MORNING, DAY, EVENING, NIGHT }

/** One local measurement of a profile on one network at one time of day. No server address or credential is kept. */
data class NetworkObservation(
    val networkKey: String,
    val dayPart: DayPart,
    val profileId: String,
    val profileVersion: Int,
    val successCount: Int,
    val failCount: Int,
    val latencyMillis: Int?,
    val outageSeconds: Int,
    val observedAtMillis: Long,
    /** Real tunnel throughput seen in the sample window; null when not measured. */
    val throughputKbps: Int? = null,
)

data class MemoryQuery(
    val networkKey: String,
    val dayPart: DayPart,
    val profileVersions: Map<String, Int>,
    val nowMillis: Long,
)

/**
 * [score] is a local ranking value, not a user-facing measurement. [needsRevalidation] is true when the entry must
 * be checked again before it is trusted (stale or after a network change).
 */
data class MemoryCandidate(
    val profileId: String,
    val score: Double,
    val samples: Int,
    val effectiveLatencyMillis: Int?,
    val ageMillis: Long,
    val needsRevalidation: Boolean,
    val throughputKbps: Int? = null,
    /** True when its real throughput is far below the best known route; it is ranked after every other route. */
    val slowRealTraffic: Boolean = false,
    /** Recent successful transfers, independent of the longer retention window used for ranking. */
    val recentSuccesses: Int = samples,
)

object NetworkMemory {
    const val DEFAULT_TTL_MILLIS = 7L * 24 * 3600 * 1000
    const val MAX_OUTAGE_SECONDS = 120
    const val MIN_TRANSFERS = 3
    const val FRESH_MILLIS = 24 * 3600_000L

    /** Throughput is compared only between routes that each carried at least this much real traffic. */
    const val MIN_COMPARABLE_KBPS = 256

    /** A route below this share of the best route's real throughput is demoted whatever its delay. */
    const val SLOW_ROUTE_RATIO = 0.25

    fun dayPart(hourOfDay: Int): DayPart = when (hourOfDay.coerceIn(0, 23)) {
        in 6..11 -> DayPart.MORNING
        in 12..16 -> DayPart.DAY
        in 17..20 -> DayPart.EVENING
        else -> DayPart.NIGHT
    }

    /** True when a saved choice must be measured again because the network changed or the data is old. */
    fun needsRevalidation(recordedNetworkKey: String, currentNetworkKey: String, ageMillis: Long, ttlMillis: Long = DEFAULT_TTL_MILLIS): Boolean =
        recordedNetworkKey != currentNetworkKey || ageMillis > ttlMillis

    fun rank(
        observations: List<NetworkObservation>,
        query: MemoryQuery,
        ttlMillis: Long = DEFAULT_TTL_MILLIS,
    ): List<MemoryCandidate> {
        if (query.networkKey.isBlank()) return emptyList()
        val grouped = LinkedHashMap<String, MutableList<NetworkObservation>>()
        for (o in observations) {
            if (o.networkKey != query.networkKey) continue
            if (o.dayPart != query.dayPart) continue
            if (query.profileVersions[o.profileId] != o.profileVersion) continue
            val age = query.nowMillis - o.observedAtMillis
            if (age < 0 || age > ttlMillis) continue
            if (o.profileId.isBlank() || o.successCount < 0 || o.failCount < 0 ||
                o.successCount.toLong() + o.failCount !in 1L..Int.MAX_VALUE.toLong()
            ) continue
            grouped.getOrPut(o.profileId) { ArrayList() }.add(o)
        }
        val ranked = grouped.map { (profileId, list) ->
            val successes = list.sumOf { it.successCount.toLong() }
            val fails = list.sumOf { it.failCount.toLong() }
            val samples = successes + fails
            val ratio = successes.toDouble() / samples
            val transfers = list.filter { it.successCount > 0 }
            val latency = transfers.mapNotNull { it.latencyMillis?.takeIf { v -> v > 0 } }.takeIf { it.isNotEmpty() }?.average()?.toInt()
            val outage = list.sumOf { it.outageSeconds.coerceAtLeast(0).toLong() }
            val latest = list.maxBy { it.observedAtMillis }
            val age = query.nowMillis - latest.observedAtMillis
            val recent = transfers.filter {
                query.nowMillis - it.observedAtMillis <= FRESH_MILLIS && (it.throughputKbps ?: 0) > 0
            }
            val kbpsValues = transfers.mapNotNull { it.throughputKbps?.takeIf { v -> v > 0 } }.sorted()
            val kbps = if (kbpsValues.isEmpty()) null else kbpsValues[kbpsValues.size / 2]
            // Real throughput adds up to 20 points on a log scale (100 Mbps reference); unknown adds nothing.
            val throughputPart = kbps?.let { 20.0 * (Math.log10(1.0 + it) / 5.0).coerceAtMost(1.0) } ?: 0.0
            val score = 100.0 * ratio -
                outage.coerceAtMost(600) / 6.0 -
                (latency ?: 1000) / 50.0 +
                throughputPart +
                if (age < FRESH_MILLIS) 5.0 else 0.0
            MemoryCandidate(
                profileId = profileId,
                score = score,
                samples = samples.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                effectiveLatencyMillis = latency,
                ageMillis = age,
                needsRevalidation = age > FRESH_MILLIS || outage > MAX_OUTAGE_SECONDS ||
                    latest.failCount > 0 || ratio < 0.8,
                throughputKbps = kbps,
                recentSuccesses = recent.sumOf { it.successCount.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
        }
        // A lower delay never lifts a route above others when its real throughput is far below the best route.
        val bestKbps = ranked.filterNot { it.needsRevalidation }.mapNotNull { it.throughputKbps }.filter { it >= MIN_COMPARABLE_KBPS }.maxOrNull()
        val marked = if (bestKbps == null) ranked else ranked.map { c ->
            val k = c.throughputKbps
            c.copy(slowRealTraffic = k != null && k < bestKbps * SLOW_ROUTE_RATIO)
        }
        return marked.sortedWith(
            compareBy<MemoryCandidate> { it.slowRealTraffic }.thenByDescending { it.score }.thenBy { it.profileId },
        )
    }
}
