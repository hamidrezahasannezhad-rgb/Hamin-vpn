package com.v2ray.ang.hamin.v3.lab

enum class TrialVariable { PROFILE, DNS, MUX, IP_VERSION }

/** Test status: confirmed (verified), running, not done. */
enum class TrialStatus { VERIFIED, IN_PROGRESS, NOT_DONE }

data class LabMeasurement(
    val status: TrialStatus = TrialStatus.NOT_DONE,
    val successCount: Int = 0,
    val failCount: Int = 0,
    val latencyMillis: Int? = null,
    val jitterMillis: Int? = null,
    val throughputKbps: Int? = null,
    val outageSeconds: Int = 0,
    val errorCode: String? = null,
) {
    val samples: Int get() = successCount + failCount
    val successRatio: Double get() = if (samples == 0) 0.0 else successCount.toDouble() / samples
    val dataVerified: Boolean get() = status == TrialStatus.VERIFIED && successCount > 0
}

enum class DecisionAction { KEEP, ROLLBACK, EVALUATING }

enum class DecisionReason {
    IMPROVED,
    NO_MEASURABLE_GAIN,
    BASELINE_UNVERIFIED,
    CANDIDATE_FAILED,
    MORE_SAMPLES_NEEDED,

    /** The score went up (for example a lower delay) but real throughput or real delay got far worse. */
    SLOWER_REAL_TRAFFIC,
}

data class TrialDecision(
    val action: DecisionAction,
    val reason: DecisionReason,
    val scoreBefore: Double?,
    val scoreAfter: Double?,
)

/**
 * Single-variable trial rules. A change is kept only when a verified measurement clearly improves the score
 * (at least [MIN_IMPROVEMENT_RATIO]). A failed or uncertain change is rolled back. No model output is applied
 * without this step.
 */
object LabEngine {
    const val MIN_SAMPLES = 3
    const val MIN_IMPROVEMENT_RATIO = 0.05

    /** Reference throughput for the log scale: 100 Mbps. */
    const val THROUGHPUT_REF_KBPS = 100_000.0

    /** Real throughput below this is treated as too little traffic to compare two routes by speed. */
    const val MIN_COMPARABLE_KBPS = 256

    /** A candidate whose measured throughput is below this share of the current one is never kept. */
    const val MIN_THROUGHPUT_RATIO = 0.5

    /** A candidate whose real delay exceeds current * ratio + slack is never kept. */
    const val MAX_REAL_DELAY_RATIO = 2.0
    const val REAL_DELAY_SLACK_MILLIS = 200

    /** Weights of the score parts; they add up to 100. */
    const val W_SUCCESS = 40.0
    const val W_LATENCY = 15.0
    const val W_JITTER = 10.0
    const val W_OUTAGE = 10.0
    const val W_THROUGHPUT = 25.0

    /**
     * Local ranking score from measured values; null when the measurement is not verified yet.
     * [LabMeasurement.latencyMillis] is the real-connect delay through the tunnel, not an ICMP/TCP ping.
     * Throughput uses a log scale so doubling speed matters less at high speed; unknown throughput counts as zero and
     * never adds score, so a route with only a good delay cannot beat a route with proven real traffic.
     *
     * Unknown jitter (too few samples) is neutral: the jitter part is left out and the other parts are scaled back
     * to 100, so it is neither a perfect value (0 ms) nor the worst one.
     */
    fun score(m: LabMeasurement): Double? {
        if (!m.dataVerified || m.samples < MIN_SAMPLES) return null
        val latency = m.latencyMillis ?: return null
        val successPart = W_SUCCESS * m.successRatio
        val latencyPart = W_LATENCY * (1.0 - (latency.coerceAtLeast(0) / 1500.0).coerceAtMost(1.0))
        val outagePart = W_OUTAGE * (1.0 - (m.outageSeconds.coerceAtLeast(0) / 120.0).coerceAtMost(1.0))
        val throughputKbps = (m.throughputKbps ?: 0).coerceAtLeast(0).toDouble()
        val throughputPart = W_THROUGHPUT * (Math.log10(1.0 + throughputKbps) / Math.log10(1.0 + THROUGHPUT_REF_KBPS)).coerceAtMost(1.0)
        val jitter = m.jitterMillis
        return if (jitter != null && jitter >= 0) {
            val jitterPart = W_JITTER * (1.0 - (jitter / 500.0).coerceAtMost(1.0))
            successPart + latencyPart + jitterPart + outagePart + throughputPart
        } else {
            (successPart + latencyPart + outagePart + throughputPart) * 100.0 / (100.0 - W_JITTER)
        }
    }

    /**
     * Guard against a route that only looks better: true when [candidate] moved far less real traffic than
     * [baseline], or its real delay is far worse. Throughput is compared only when both are measured and the baseline
     * carried enough traffic to compare.
     */
    fun isSlowerRealTraffic(baseline: LabMeasurement, candidate: LabMeasurement): Boolean {
        val baseKbps = baseline.throughputKbps
        val candKbps = candidate.throughputKbps
        if (baseKbps != null && baseKbps >= MIN_COMPARABLE_KBPS) {
            if (candKbps == null || candKbps < baseKbps * MIN_THROUGHPUT_RATIO) return true
        }
        val baseDelay = baseline.latencyMillis
        val candDelay = candidate.latencyMillis
        if (baseDelay != null && candDelay != null && baseDelay >= 0 &&
            candDelay > baseDelay * MAX_REAL_DELAY_RATIO + REAL_DELAY_SLACK_MILLIS
        ) {
            return true
        }
        return false
    }

    fun decide(baseline: LabMeasurement, candidate: LabMeasurement): TrialDecision {
        if (baseline.status == TrialStatus.IN_PROGRESS) {
            return TrialDecision(DecisionAction.EVALUATING, DecisionReason.MORE_SAMPLES_NEEDED, null, null)
        }
        val before = score(baseline)
        if (before == null) {
            return TrialDecision(DecisionAction.ROLLBACK, DecisionReason.BASELINE_UNVERIFIED, null, null)
        }
        if (candidate.status == TrialStatus.IN_PROGRESS) {
            return TrialDecision(DecisionAction.EVALUATING, DecisionReason.MORE_SAMPLES_NEEDED, before, null)
        }
        val after = score(candidate)
        if (after == null) {
            return TrialDecision(DecisionAction.ROLLBACK, DecisionReason.CANDIDATE_FAILED, before, null)
        }
        // Checked before the score: a route that moves far less real traffic is never kept for a better delay.
        if (isSlowerRealTraffic(baseline, candidate)) {
            return TrialDecision(DecisionAction.ROLLBACK, DecisionReason.SLOWER_REAL_TRAFFIC, before, after)
        }
        return if (after >= before * (1.0 + MIN_IMPROVEMENT_RATIO)) {
            TrialDecision(DecisionAction.KEEP, DecisionReason.IMPROVED, before, after)
        } else {
            TrialDecision(DecisionAction.ROLLBACK, DecisionReason.NO_MEASURABLE_GAIN, before, after)
        }
    }
}

/** One lab record. Contains only whitelisted, non-secret fields. */
data class LabRecord(
    val measuredAtMillis: Long,
    val networkKey: String,
    val apn: String?,
    val countryCode: String?,
    val protocol: String,
    val dns: String?,
    val ipVersion: String?,
    val muxEnabled: Boolean,
    val killSwitchEnabled: Boolean,
    val variable: TrialVariable,
    val candidateToken: String,
    val baseline: LabMeasurement,
    val candidate: LabMeasurement,
    val decision: TrialDecision,
)

object LabExporter {
    private val HEADER = listOf(
        "measured_at", "network", "apn", "country", "protocol", "dns", "ip_version", "mux", "kill_switch",
        "variable", "candidate", "base_success", "base_fail", "base_latency_ms", "base_jitter_ms", "base_kbps",
        "base_outage_s", "base_error", "cand_success", "cand_fail", "cand_latency_ms", "cand_jitter_ms",
        "cand_kbps", "cand_outage_s", "cand_error", "decision", "reason",
    )

    fun toCsv(records: List<LabRecord>): String = buildString {
        appendLine(HEADER.joinToString(","))
        for (r in records) {
            val b = r.baseline
            val c = r.candidate
            val cells = listOf(
                r.measuredAtMillis.toString(), r.networkKey, r.apn, r.countryCode, r.protocol, r.dns, r.ipVersion,
                r.muxEnabled.toString(), r.killSwitchEnabled.toString(), r.variable.name, r.candidateToken,
                b.successCount.toString(), b.failCount.toString(), b.latencyMillis?.toString(), b.jitterMillis?.toString(),
                b.throughputKbps?.toString(), b.outageSeconds.toString(), b.errorCode,
                c.successCount.toString(), c.failCount.toString(), c.latencyMillis?.toString(), c.jitterMillis?.toString(),
                c.throughputKbps?.toString(), c.outageSeconds.toString(), c.errorCode,
                r.decision.action.name, r.decision.reason.name,
            )
            appendLine(cells.joinToString(",") { clean(it) })
        }
    }

    /** Removes line breaks and redacts anything that looks like a link, credential or address. */
    fun clean(raw: String?): String {
        if (raw == null) return ""
        val lower = raw.lowercase()
        val secretLike = "://" in lower || lower.startsWith("ipv") || "password" in lower || "token" in lower ||
            lower.contains("uuid") || Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b").containsMatchIn(raw)
        val value = if (secretLike) "[redacted]" else raw
        return "\"" + value.replace("\"", "'").replace("\r", " ").replace("\n", " ").take(120) + "\""
    }
}
