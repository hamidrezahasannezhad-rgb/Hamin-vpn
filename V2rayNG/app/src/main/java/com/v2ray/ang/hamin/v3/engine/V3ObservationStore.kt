package com.v2ray.ang.hamin.v3.engine

import com.v2ray.ang.hamin.v3.memory.DayPart
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.memory.NetworkObservation

/**
 * Compact text codec for local network-memory observations. The text goes into one settings string, so it holds
 * only the whitelisted non-secret fields of [NetworkObservation]: no server address, profile name or credential.
 * Each observation is one line of pipe-separated fields; bad lines are skipped on read.
 */
object V3ObservationStore {
    const val MAX_ENTRIES = 240
    private const val FIELD_SEPARATOR = "|"
    private const val FIELDS = 9
    private const val FIELDS_WITH_THROUGHPUT = 10

    fun encode(observations: List<NetworkObservation>): String =
        observations.joinToString("\n") { o ->
            listOf(
                clean(o.networkKey),
                o.dayPart.name,
                clean(o.profileId),
                o.profileVersion.toString(),
                o.successCount.coerceAtLeast(0).toString(),
                o.failCount.coerceAtLeast(0).toString(),
                o.latencyMillis?.toString().orEmpty(),
                o.outageSeconds.coerceAtLeast(0).toString(),
                o.observedAtMillis.toString(),
                o.throughputKbps?.takeIf { it >= 0 }?.toString().orEmpty(),
            ).joinToString(FIELD_SEPARATOR)
        }

    fun decode(text: String?): List<NetworkObservation> {
        if (text.isNullOrBlank()) return emptyList()
        val result = ArrayList<NetworkObservation>()
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split(FIELD_SEPARATOR)
            // Older entries have no throughput field.
            if (parts.size != FIELDS && parts.size != FIELDS_WITH_THROUGHPUT) continue
            val dayPart = enumValues<DayPart>().firstOrNull { it.name == parts[1] } ?: continue
            val version = parts[3].toIntOrNull() ?: continue
            val success = parts[4].toIntOrNull()?.takeIf { it >= 0 } ?: continue
            val fail = parts[5].toIntOrNull()?.takeIf { it >= 0 } ?: continue
            val latency = if (parts[6].isEmpty()) null else parts[6].toIntOrNull()?.takeIf { it >= 0 } ?: continue
            val outage = parts[7].toIntOrNull()?.takeIf { it >= 0 } ?: continue
            val observedAt = parts[8].toLongOrNull() ?: continue
            val kbps = parts.getOrNull(9)?.takeIf { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it >= 0 }
            if (parts[0].isBlank() || parts[2].isBlank()) continue
            result.add(NetworkObservation(parts[0], dayPart, parts[2], version, success, fail, latency, outage, observedAt, kbps))
        }
        return result
    }

    // UTC day is only an eviction boundary. Ranking continues to use the measured local day part.
    private data class Bucket(
        val network: String,
        val profile: String,
        val version: Int,
        val dayPart: DayPart,
        val day: Long,
    )

    /** Give every bucket one slot before retaining the evidence needed for a short selection round. */
    fun merge(
        stored: List<NetworkObservation>,
        newObservation: NetworkObservation?,
        nowMillis: Long,
        ttlMillis: Long = NetworkMemory.DEFAULT_TTL_MILLIS,
        maxEntries: Int = MAX_ENTRIES,
    ): List<NetworkObservation> {
        if (maxEntries <= 0 || ttlMillis < 0 || nowMillis < 0) return emptyList()
        val oldestAllowed = (nowMillis - ttlMillis).coerceAtLeast(0L)
        val all = (stored + listOfNotNull(newObservation)).filter { o ->
            o.observedAtMillis in oldestAllowed..nowMillis && o.networkKey.isNotBlank() && o.profileId.isNotBlank() &&
                o.successCount >= 0 && o.failCount >= 0 && o.successCount.toLong() + o.failCount in 1L..Int.MAX_VALUE.toLong()
        }.sortedBy { it.observedAtMillis }
        if (all.size <= maxEntries) return all

        // A 20-second stream would otherwise evict all other networks within 80 minutes. Keep actual
        // observations, without aggregating/replaying counts or refreshing old timestamps. When there
        // are more buckets than slots, the most recently seen buckets win.
        val counts = HashMap<Bucket, Int>()
        val retained = BooleanArray(all.size)
        var remaining = maxEntries
        val depth = IntArray(all.size)
        for (i in all.indices.reversed()) {
            val o = all[i]
            val bucket = Bucket(o.networkKey, o.profileId, o.profileVersion, o.dayPart, o.observedAtMillis / 86_400_000L)
            depth[i] = counts.getOrDefault(bucket, 0)
            counts[bucket] = depth[i] + 1
        }
        for (level in 0 until NetworkMemory.MIN_TRANSFERS) {
            for (i in all.indices.reversed()) {
                if (remaining == 0) break
                if (depth[i] == level) {
                    retained[i] = true
                    remaining--
                }
            }
        }
        for (i in all.indices.reversed()) {
            if (remaining == 0) break
            if (!retained[i]) {
                retained[i] = true
                remaining--
            }
        }
        return all.filterIndexed { i, _ -> retained[i] }
    }

    private fun clean(raw: String): String =
        raw.replace('\n', ' ').replace('\r', ' ').replace(FIELD_SEPARATOR, "_").take(96)
}
