package com.v2ray.ang.hamin.v3.ai

import com.v2ray.ang.hamin.v3.lab.TrialVariable

/**
 * Whitelisted telemetry for optional online analysis. Every field is a category, never a raw value.
 * Configs, UUIDs, server addresses, IPs, subscription links, passwords, keys, tokens and raw logs never enter here.
 */
data class SanitizedTelemetry(
    val networkType: String,
    val dayPart: String,
    val protocol: String,
    val healthState: String,
    val failureCategory: String,
    val latencyBucket: String,
    val dropsLastHour: Int,
    val stabilityScore: Int?,
)

sealed interface SuggestionResult {
    data class AcceptedForTrial(val variable: TrialVariable, val value: String) : SuggestionResult
    data class Rejected(val reason: String) : SuggestionResult
    data class FallbackToLocal(val reason: String) : SuggestionResult
}

object OnlineAnalysisPolicy {
    val NETWORKS = setOf("mci", "mobin", "wifi_other", "cellular_other", "none")
    val PROTOCOLS = setOf("vless", "vmess", "trojan", "ss", "socks", "http", "wireguard", "other")
    val HEALTH = setOf("healthy", "weak", "connected_no_data", "disconnected", "unknown")
    val FAILURES = setOf("none", "server_unreachable", "tunnel_failed", "dns_failed", "no_data", "high_latency", "unstable")
    val LATENCY_BUCKETS = setOf("lt_100", "lt_300", "lt_800", "over_800", "unknown")
    val DNS_VALUES = setOf("system", "cloudflare", "google", "quad9")
    val MUX_VALUES = setOf("off", "on")
    val IP_VERSION_VALUES = setOf("ipv4", "ipv6", "dual")

    /** Copies whitelisted categories from raw input. Unknown categories become "other"/"none". */
    fun sanitize(raw: Map<String, String?>): SanitizedTelemetry {
        fun pick(key: String, allowed: Set<String>, fallback: String): String {
            val value = raw[key]?.trim()?.lowercase()
            return if (value != null && value in allowed) value else fallback
        }
        val drops = raw["drops_last_hour"]?.toIntOrNull()?.coerceIn(0, 60) ?: 0
        val score = raw["stability_score"]?.toIntOrNull()?.coerceIn(0, 100)
        return SanitizedTelemetry(
            networkType = pick("network_type", NETWORKS, "none"),
            dayPart = pick("day_part", setOf("morning", "day", "evening", "night"), "day"),
            protocol = pick("protocol", PROTOCOLS, "other"),
            healthState = pick("health_state", HEALTH, "unknown"),
            failureCategory = pick("failure_category", FAILURES, "none"),
            latencyBucket = pick("latency_bucket", LATENCY_BUCKETS, "unknown"),
            dropsLastHour = drops,
            stabilityScore = score,
        )
    }

    /** Returns null when the user has not consented or the telemetry is not valid for sending. */
    fun buildPayload(consentGranted: Boolean, telemetry: SanitizedTelemetry): Map<String, String>? {
        if (!consentGranted) return null
        if (telemetry.networkType !in NETWORKS || telemetry.protocol !in PROTOCOLS || telemetry.healthState !in HEALTH ||
            telemetry.failureCategory !in FAILURES || telemetry.latencyBucket !in LATENCY_BUCKETS
        ) return null
        return linkedMapOf(
            "network_type" to telemetry.networkType,
            "day_part" to telemetry.dayPart,
            "protocol" to telemetry.protocol,
            "health_state" to telemetry.healthState,
            "failure_category" to telemetry.failureCategory,
            "latency_bucket" to telemetry.latencyBucket,
            "drops_last_hour" to telemetry.dropsLastHour.coerceIn(0, 60).toString(),
            "stability_score" to (telemetry.stabilityScore?.takeIf { it in 0..100 }?.toString() ?: "unknown"),
        )
    }

    /**
     * Validates a model answer. The model has no direct control: a suggestion is only a candidate for a local
     * single-variable trial. [allowedProfileTokens] are local opaque tokens chosen by the app (for example "p1").
     */
    fun validateSuggestion(
        rawVariable: String?,
        rawValue: String?,
        allowedProfileTokens: Set<String>,
    ): SuggestionResult {
        val variableName = rawVariable?.trim()?.uppercase() ?: return SuggestionResult.Rejected("missing_variable")
        val variable = TrialVariable.entries.firstOrNull { it.name == variableName }
            ?: return SuggestionResult.Rejected("unknown_variable")
        val value = rawValue?.trim()?.lowercase() ?: return SuggestionResult.Rejected("missing_value")
        if (value.length > 32 || value.any { it.isWhitespace() } || "://" in value) {
            return SuggestionResult.Rejected("unsafe_value")
        }
        val valid = when (variable) {
            TrialVariable.DNS -> value in DNS_VALUES
            TrialVariable.MUX -> value in MUX_VALUES
            TrialVariable.IP_VERSION -> value in IP_VERSION_VALUES
            TrialVariable.PROFILE -> value in allowedProfileTokens
        }
        if (!valid) return SuggestionResult.Rejected("value_not_allowed")
        return SuggestionResult.AcceptedForTrial(variable, value)
    }

    /** On timeout, error or quota end the local optimizer stays in control. */
    fun onTransportFailure(reason: String = "unavailable"): SuggestionResult.FallbackToLocal =
        SuggestionResult.FallbackToLocal(reason)
}
