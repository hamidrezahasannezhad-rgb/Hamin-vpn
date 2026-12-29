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
)

object NetworkMemory {
    const val DEFAULT_TTL_MILLIS = 7L * 24 * 3600 * 1000
    const val MAX_OUTAGE_SECONDS = 120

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
        val grouped = LinkedHashMap<String, MutableList<NetworkObservation>>()
        for (o in observations) {
            if (o.networkKey != query.networkKey) continue
            if (o.dayPart != query.dayPart) continue
            if (query.profileVersions[o.profileId] != o.profileVersion) continue
            val age = query.nowMillis - o.observedAtMillis
            if (age < 0 || age > ttlMillis) continue
            if (o.successCount + o.failCount <= 0) continue
            grouped.getOrPut(o.profileId) { ArrayList() }.add(o)
        }
        return grouped.map { (profileId, list) ->
            val successes = list.sumOf { it.successCount }
            val fails = list.sumOf { it.failCount }
            val samples = successes + fails
            val ratio = successes.toDouble() / samples
            val latency = list.mapNotNull { it.latencyMillis }.takeIf { it.isNotEmpty() }?.average()?.toInt()
            val outage = list.sumOf { it.outageSeconds.coerceAtLeast(0) }
            val age = query.nowMillis - list.maxOf { it.observedAtMillis }
            val score = 100.0 * ratio -
                outage.coerceAtMost(600) / 6.0 -
                (latency ?: 1000) / 50.0 +
                if (age < 24 * 3600 * 1000L) 5.0 else 0.0
            MemoryCandidate(
                profileId = profileId,
                score = score,
                samples = samples,
                effectiveLatencyMillis = latency,
                ageMillis = age,
                needsRevalidation = age > 24 * 3600 * 1000L || outage > MAX_OUTAGE_SECONDS,
            )
        }.sortedWith(compareByDescending<MemoryCandidate> { it.score }.thenBy { it.profileId })
    }
}
