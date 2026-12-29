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

    /**
     * Local ranking score from measured values; null when the measurement is not verified yet.
     * Parts: success 50, latency 15, jitter 10, outage 10, measured throughput 15. Throughput uses a log scale so
     * doubling speed matters less at high speed; unknown throughput counts as zero and never adds score.
     */
    fun score(m: LabMeasurement): Double? {
        if (!m.dataVerified || m.samples < MIN_SAMPLES) return null
        val latency = m.latencyMillis ?: return null
        val jitter = m.jitterMillis ?: latency
        val successPart = 50.0 * m.successRatio
        val latencyPart = 15.0 * (1.0 - (latency.coerceAtLeast(0) / 1500.0).coerceAtMost(1.0))
        val jitterPart = 10.0 * (1.0 - (jitter.coerceAtLeast(0) / 500.0).coerceAtMost(1.0))
        val outagePart = 10.0 * (1.0 - (m.outageSeconds.coerceAtLeast(0) / 120.0).coerceAtMost(1.0))
        val throughputKbps = (m.throughputKbps ?: 0).coerceAtLeast(0).toDouble()
        val throughputPart = 15.0 * (Math.log10(1.0 + throughputKbps) / Math.log10(1.0 + THROUGHPUT_REF_KBPS))
        return successPart + latencyPart + jitterPart + outagePart + throughputPart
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
