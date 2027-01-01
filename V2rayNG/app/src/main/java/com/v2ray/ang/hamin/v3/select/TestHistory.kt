package com.v2ray.ang.hamin.v3.select

import java.io.Serializable
import java.util.UUID

/** Created once by the worker. Storage and IPC must carry the same timestamp and identifiers. */
data class TestSample(
    val delayMillis: Long,
    val atMillis: Long,
    val real: Boolean,
    val roundId: String = UUID.randomUUID().toString(),
    val testId: String = UUID.randomUUID().toString(),
) : Serializable {
    val ok: Boolean get() = delayMillis in 1..Int.MAX_VALUE.toLong()
}

/** Per-profile history. Legacy r/t entries use seconds and have no identity, r2/t2 entries use milliseconds. */
object TestHistory {
    const val MAX_SAMPLES = 8
    const val MAX_AGE_MILLIS = 7L * 24 * 3600 * 1000
    private val id = Regex("[A-Za-z0-9_-]{1,64}")

    fun decode(text: String?): List<TestSample> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<TestSample>()
        for (part in text.split(';')) {
            val f = part.split(':')
            val legacy = when (f[0]) {
                "r", "t" -> true
                "r2", "t2" -> false
                else -> continue
            }
            if (f.size != (if (legacy) 3 else 5)) continue
            val delay = f[1].toLongOrNull()?.takeIf { it <= Int.MAX_VALUE } ?: continue
            val time = f[2].toLongOrNull()?.takeIf { it > 0L } ?: continue
            if (legacy && time > Long.MAX_VALUE / 1000L) continue
            val round = f.getOrNull(3).orEmpty()
            val test = f.getOrNull(4).orEmpty()
            if (!legacy && (!id.matches(round) || !id.matches(test))) continue
            val sample = TestSample(
                if (delay > 0L) delay else -1L, if (legacy) time * 1000L else time, f[0].startsWith('r'), round, test,
            )
            if (!duplicate(out, sample)) out += sample
        }
        return out.sortedBy { it.atMillis }.takeLast(MAX_SAMPLES)
    }

    fun encode(samples: List<TestSample>): String = samples.takeLast(MAX_SAMPLES).joinToString(";") {
        val kind = if (it.real) "r" else "t"
        val delay = if (it.ok) it.delayMillis else -1L
        if (it.roundId.isEmpty() && it.testId.isEmpty()) {
            // Keep legacy entries anonymous. They may contribute to scores but cannot qualify a new round.
            "$kind:$delay:${it.atMillis / 1000L}"
        } else {
            "${kind}2:$delay:${it.atMillis}:${it.roundId}:${it.testId}"
        }
    }

    private fun duplicate(history: List<TestSample>, sample: TestSample): Boolean =
        sample.roundId.isNotBlank() && sample.testId.isNotBlank() &&
            history.any { it.roundId == sample.roundId && it.testId == sample.testId }

    fun append(history: List<TestSample>, sample: TestSample, nowMillis: Long): List<TestSample> {
        val recent = history.filter { it.atMillis > 0 && nowMillis - it.atMillis in 0..MAX_AGE_MILLIS }
        val normalized = if (sample.ok) sample else sample.copy(delayMillis = -1L)
        val add = sample.atMillis > 0 && nowMillis - sample.atMillis in 0..MAX_AGE_MILLIS && !duplicate(recent, sample)
        return (if (add) recent + normalized else recent).sortedBy { it.atMillis }.takeLast(MAX_SAMPLES)
    }

    fun append(text: String?, sample: TestSample, nowMillis: Long): String = encode(append(decode(text), sample, nowMillis))
}
