package com.v2ray.ang.hamin.netlab.ipmanager

import com.v2ray.ang.hamin.netlab.core.Confidence
import com.v2ray.ang.hamin.netlab.core.ProfileRef

enum class IpFamily { V4, V6;
    companion object {
        /** Classifies a literal address; null if it is not an IP literal. Pure string logic, no DNS. */
        fun of(ip: String): IpFamily? = when {
            IPV4.matches(ip) && ip.split('.').all { it.toInt() in 0..255 } -> V4
            ip.contains(':') && IPV6_CHARS.matches(ip) -> V6
            else -> null
        }
        private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
        private val IPV6_CHARS = Regex("""[0-9a-fA-F:.]{2,45}""")
    }
}

/** ASN / region attribution. Only attached when the source is considered reliable for it. */
data class NetworkAttribution(val asn: Long?, val asOrg: String?, val countryCode: String?, val source: String, val confidence: Confidence)

/**
 * One observation of the public egress address as seen by an external echo service while
 * traffic went through [profile]'s tunnel.
 */
data class EgressObservation(
    val profile: ProfileRef,
    val ip: String,
    val family: IpFamily,
    /** Which echo endpoint reported it, e.g. "https://api.ipify.org". */
    val source: String,
    val observedAtEpochMillis: Long,
    /** Changes on every (re)connect of the tunnel; repeated observations in one session prove nothing about reconnects. */
    val connectionSessionId: String,
    val attribution: NetworkAttribution? = null,
) {
    init { require(IpFamily.of(ip) == family) { "ip '$ip' is not $family" } }

    companion object {
        /** Builds an observation, dropping attribution that is not at least MEDIUM confidence. */
        fun reliable(
            profile: ProfileRef, ip: String, source: String, at: Long, session: String, attribution: NetworkAttribution?,
        ): EgressObservation {
            val fam = requireNotNull(IpFamily.of(ip)) { "not an IP literal: $ip" }
            return EgressObservation(profile, ip, fam, source, at, session, attribution?.takeIf { it.confidence != Confidence.LOW })
        }
    }
}

enum class EgressStability {
    /** The representatives (latest observation) of the last N distinct reconnect sessions all report the same egress. */
    STATIC_VERIFIED,
    /** Fewer than N distinct sessions observed so far. */
    INSUFFICIENT_OBSERVATIONS,
    /** The representatives of the last N sessions do not all agree (egress changed between reconnects). */
    CHANGING,
}

data class EgressVerdict(
    val profile: ProfileRef,
    val family: IpFamily,
    val stability: EgressStability,
    val distinctSessions: Int,
    /** Distinct egress addresses among the window's session representatives (decides the verdict). */
    val addresses: Set<String>,
    val explanation: String,
    /** Session ids of the window, oldest -> newest (by representative time, then session id). */
    val windowSessions: List<String> = emptyList(),
    /**
     * Diagnostics only (never decide [stability]): sessions in the window whose own observations
     * reported more than one address, e.g. "s2: 1.2.3.4 -> 5.6.7.8". The session's LATEST
     * observation is what counts for the verdict.
     */
    val intraSessionChanges: List<String> = emptyList(),
) {
    /** The UI may show a "Static IP" label only when this is true. */
    val mayLabelStatic: Boolean get() = stability == EgressStability.STATIC_VERIFIED
}

/**
 * Decides whether a profile has a static egress. A fixed server/endpoint address does NOT imply a
 * fixed egress (CDN fronting, WARP/Cloudflare pools, carrier NAT), so the label is earned only from
 * observations.
 *
 * Aggregation (review fix 3):
 * 1. keep observations of this exact (engine, profileId) and IP family;
 * 2. sort them by [EgressObservation.observedAtEpochMillis] with a deterministic tie-break
 *    ([OBSERVATION_ORDER]: time, ip, source, session id);
 * 3. each connectionSessionId is represented by its LATEST observation (its settled egress);
 * 4. sessions are ordered by their representative ([SESSION_ORDER]: time, then session id) and the
 *    last [requiredSessions] of them form the window;
 * 5. the verdict is computed ONLY from the window's representatives: all equal -> STATIC_VERIFIED,
 *    any difference -> CHANGING, fewer than N sessions -> INSUFFICIENT_OBSERVATIONS.
 * Earlier observations inside a session (e.g. the egress moved while the tunnel was settling) are
 * reported in [EgressVerdict.intraSessionChanges] but do not decide the verdict. The result never
 * depends on the order of the input list.
 */
class StaticEgressVerifier(private val requiredSessions: Int = 3) {
    init { require(requiredSessions >= 2) { "need at least 2 reconnects to call anything static" } }

    fun verdict(profile: ProfileRef, family: IpFamily, observations: List<EgressObservation>): EgressVerdict {
        val relevant = observations
            .filter { it.profile.profileId == profile.profileId && it.profile.engine == profile.engine && it.family == family }
            .sortedWith(OBSERVATION_ORDER)
        // groupBy keeps the (sorted) encounter order inside each group, so last() is the latest.
        val bySession = relevant.groupBy { it.connectionSessionId }
        val representatives = bySession.values.map { it.last() }.sortedWith(SESSION_ORDER)
        val window = representatives.takeLast(requiredSessions)
        val addrs = window.map { it.ip }.toSet()
        val stability = when {
            addrs.size > 1 -> EgressStability.CHANGING
            window.size < requiredSessions -> EgressStability.INSUFFICIENT_OBSERVATIONS
            else -> EgressStability.STATIC_VERIFIED
        }
        val intra = window.mapNotNull { rep ->
            val ips = bySession.getValue(rep.connectionSessionId).map { it.ip }
            val changes = ips.zipWithNext().count { (x, y) -> x != y }
            if (changes == 0) null else "${rep.connectionSessionId}: " + ips.fold(mutableListOf<String>()) { acc, ip ->
                if (acc.lastOrNull() != ip) acc += ip; acc
            }.joinToString(" -> ")
        }
        val why = when (stability) {
            EgressStability.STATIC_VERIFIED -> "Same egress ${addrs.single()} on the last $requiredSessions reconnects."
            EgressStability.INSUFFICIENT_OBSERVATIONS -> "Only ${window.size} of $requiredSessions reconnect observations so far; not labelled static."
            EgressStability.CHANGING -> "Egress changed across reconnects: ${window.joinToString { it.ip }}."
        } + if (intra.isEmpty()) "" else " Changed within a session (diagnostic only): ${intra.joinToString("; ")}."
        return EgressVerdict(profile, family, stability, window.size, addrs, why,
            window.map { it.connectionSessionId }, intra)
    }

    companion object {
        /** Time first; equal timestamps are ordered by ip, source, then session id, so sorting is total and deterministic. */
        internal val OBSERVATION_ORDER: Comparator<EgressObservation> =
            compareBy<EgressObservation> { it.observedAtEpochMillis }.thenBy { it.ip }.thenBy { it.source }
                .thenBy { it.connectionSessionId }
        /** Orders session representatives: representative time, then session id. */
        internal val SESSION_ORDER: Comparator<EgressObservation> =
            compareBy<EgressObservation> { it.observedAtEpochMillis }.thenBy { it.connectionSessionId }
    }
}

/** Notification-ready event emitted when the egress for a profile/family changes. */
data class IpChangeEvent(
    val profile: ProfileRef,
    val family: IpFamily,
    val previousIp: String,
    val newIp: String,
    val previousSource: String,
    val newSource: String,
    val detectedAtEpochMillis: Long,
    val acrossReconnect: Boolean,
) {
    fun message(): String =
        "Public ${if (family == IpFamily.V4) "IPv4" else "IPv6"} address via ${profile.displayName} changed from $previousIp to $newIp" +
            if (acrossReconnect) " after a reconnect." else " during the same connection."
}

/** Tracks the last known egress per (engine, profile, family) and emits [IpChangeEvent]s. */
class IpChangeDetector {
    private val last = mutableMapOf<Triple<String, String, IpFamily>, EgressObservation>()

    /** Returns a change event, or null for the first observation / an unchanged address. */
    @Synchronized
    fun observe(o: EgressObservation): IpChangeEvent? {
        val key = Triple(o.profile.engine, o.profile.profileId, o.family)
        val prev = last[key]
        if (prev != null && o.observedAtEpochMillis < prev.observedAtEpochMillis) return null // out-of-order, ignore
        last[key] = o
        if (prev == null || prev.ip == o.ip) return null
        return IpChangeEvent(o.profile, o.family, prev.ip, o.ip, prev.source, o.source, o.observedAtEpochMillis,
            prev.connectionSessionId != o.connectionSessionId)
    }
}
