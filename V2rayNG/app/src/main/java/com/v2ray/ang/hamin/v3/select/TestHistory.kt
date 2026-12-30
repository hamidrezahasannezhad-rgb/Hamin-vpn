package com.v2ray.ang.hamin.v3.select

/**
 * One stored test result of a profile. [delayMillis] > 0 is a success in ms, <= 0 a failure or timeout (the core
 * reports -1 for both). [real] is true for a real delay test through the profile (an HTTP request over the proxy),
 * false for a TCP connect test, which only proves the port answers.
 */
data class TestSample(val delayMillis: Long, val atMillis: Long, val real: Boolean) {
    val ok: Boolean get() = delayMillis > 0L
}

/**
 * HAMIN: a short, bounded history of recent test results per profile, kept beside the last result in the profile's
 * test-result record (ServerAffiliationInfo.recentResults). Compact text: `r|t:delay:epochSeconds` entries joined by
 * `;`, oldest first. Unknown or broken entries are skipped, so an old or a hand-edited record never breaks a read.
 * No address, credential or network name is stored.
 */
object TestHistory {
    const val MAX_SAMPLES = 8

    /** Samples older than this are dropped on write and ignored by the scorer (same window as network memory). */
    const val MAX_AGE_MILLIS = 7L * 24 * 3600 * 1000

    fun decode(text: String?): List<TestSample> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<TestSample>()
        for (part in text.split(';')) {
            val f = part.split(':')
            if (f.size != 3) continue
            val real = when (f[0]) {
                "r" -> true
                "t" -> false
                else -> continue
            }
            val delay = f[1].toLongOrNull() ?: continue
            val sec = f[2].toLongOrNull() ?: continue
            if (sec <= 0L) continue
            out += TestSample(if (delay > 0L) delay else -1L, sec * 1000L, real)
        }
        return out.sortedBy { it.atMillis }
    }

    fun encode(samples: List<TestSample>): String = samples.joinToString(";") {
        (if (it.real) "r" else "t") + ":" + (if (it.delayMillis > 0L) it.delayMillis else -1L) + ":" + (it.atMillis / 1000L)
    }

    /** Two results of the same kind and value this close together are one result seen twice (storage and UI). */
    const val SAME_RESULT_WINDOW_MILLIS = 10_000L

    /**
     * [history] plus [sample], bounded to [MAX_SAMPLES] and [MAX_AGE_MILLIS] (relative to [nowMillis]). A sample that
     * repeats one already there (same kind and result within [SAME_RESULT_WINDOW_MILLIS]) is not added twice.
     */
    fun append(history: List<TestSample>, sample: TestSample, nowMillis: Long): List<TestSample> {
        val normalized = if (sample.delayMillis > 0L) sample else sample.copy(delayMillis = -1L)
        val duplicate = history.any {
            it.real == normalized.real && it.delayMillis == normalized.delayMillis &&
                kotlin.math.abs(it.atMillis - normalized.atMillis) <= SAME_RESULT_WINDOW_MILLIS
        }
        return (if (duplicate) history else history + normalized)
            .filter { nowMillis - it.atMillis <= MAX_AGE_MILLIS }
            .sortedBy { it.atMillis }
            .takeLast(MAX_SAMPLES)
    }

    fun append(text: String?, sample: TestSample, nowMillis: Long): String = encode(append(decode(text), sample, nowMillis))
}
