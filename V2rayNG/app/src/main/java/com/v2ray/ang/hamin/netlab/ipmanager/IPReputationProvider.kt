package com.v2ray.ang.hamin.netlab.ipmanager

import com.v2ray.ang.hamin.netlab.core.Confidence

enum class ReputationVerdict { NO_ISSUES_REPORTED, PROXY_OR_VPN_FLAGGED, HOSTING_OR_DATACENTER, ABUSE_REPORTED, UNKNOWN }

data class ReputationResult(
    val ip: String,
    /** Provider id and, when relevant, the dataset/version it answered from. */
    val source: String,
    val fetchedAtEpochMillis: Long,
    val verdict: ReputationVerdict,
    /** Provider's own score, unmodified, with its scale described in [limitations]. */
    val providerScore: Double?,
    val confidence: Confidence,
    val limitations: List<String>,
)

/**
 * Pluggable reputation lookup. Implementations must: use a provider whose terms allow this use,
 * take API keys from the user's own secure storage at runtime (never hardcoded), send only the IP
 * being checked, and return UNKNOWN instead of guessing on error.
 */
interface IPReputationProvider {
    val id: String
    /** Hostnames contacted, for the privacy manifest. */
    val contactedHosts: List<String>
    fun lookup(ip: String): ReputationResult
}

/** The only provider shipped: contacts nothing and says so. */
class NoReputationProvider(private val nowMillis: () -> Long = System::currentTimeMillis) : IPReputationProvider {
    override val id = "none"
    override val contactedHosts: List<String> = emptyList()
    override fun lookup(ip: String) = ReputationResult(
        ip, id, nowMillis(), ReputationVerdict.UNKNOWN, null, Confidence.LOW,
        listOf("No reputation provider configured; no external lookup was made."),
    )
}

/**
 * Combines several provider results without inventing consensus: if providers disagree the
 * verdict is UNKNOWN with confidence LOW, and every source is kept for display.
 */
object ReputationAggregator {
    data class Aggregate(val verdict: ReputationVerdict, val confidence: Confidence, val sources: List<ReputationResult>)

    fun combine(results: List<ReputationResult>): Aggregate {
        val known = results.filter { it.verdict != ReputationVerdict.UNKNOWN }
        if (known.isEmpty()) return Aggregate(ReputationVerdict.UNKNOWN, Confidence.LOW, results)
        val verdicts = known.map { it.verdict }.toSet()
        if (verdicts.size > 1) return Aggregate(ReputationVerdict.UNKNOWN, Confidence.LOW, results)
        val conf = known.minOf { it.confidence }
        return Aggregate(verdicts.single(), conf, results)
    }
}
