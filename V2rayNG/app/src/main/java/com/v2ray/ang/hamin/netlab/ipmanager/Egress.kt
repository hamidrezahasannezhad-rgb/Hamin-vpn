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
    /** Same egress over >= N distinct reconnect sessions (and no differing value in the window). */
    STATIC_VERIFIED,
    /** Fewer than N distinct sessions observed so far. */
    INSUFFICIENT_OBSERVATIONS,
    /** Different egress addresses were seen across sessions. */
    CHANGING,
}

data class EgressVerdict(
    val profile: ProfileRef,
    val family: IpFamily,
    val stability: EgressStability,
    val distinctSessions: Int,
    val addresses: Set<String>,
    val explanation: String,
) {
    /** The UI may show a "Static IP" label only when this is true. */
    val mayLabelStatic: Boolean get() = stability == EgressStability.STATIC_VERIFIED
}

/**
 * Decides whether a profile has a static egress. A fixed server/endpoint address does NOT imply a
 * fixed egress (CDN fronting, WARP/Cloudflare pools, carrier NAT), so the label is earned only from
 * observations: the last [requiredSessions] distinct reconnect sessions must all report the same
 * egress for that IP family.
 */
class StaticEgressVerifier(private val requiredSessions: Int = 3) {
    init { require(requiredSessions >= 2) { "need at least 2 reconnects to call anything static" } }

    fun verdict(profile: ProfileRef, family: IpFamily, observations: List<EgressObservation>): EgressVerdict {
        val relevant = observations
            .filter { it.profile.profileId == profile.profileId && it.profile.engine == profile.engine && it.family == family }
        // Latest observation per session: each session's observations are sorted by time with a
        // deterministic tie-break (OBSERVATION_ORDER) BEFORE taking the last one, so the result never
        // depends on the order of the input list. Then the most recent N sessions (ties broken by
        // session id) form the window.
        val perSession = relevant.groupBy { it.connectionSessionId }
            .map { (_, v) -> v.sortedWith(OBSERVATION_ORDER).last() }
            .sortedWith(compareBy<EgressObservation> { it.observedAtEpochMillis }.thenBy { it.connectionSessionId })
        val window = perSession.takeLast(requiredSessions)
        val inWindowAll = relevant.filter { o -> window.any { it.connectionSessionId == o.connectionSessionId } }
        val addrs = inWindowAll.map { it.ip }.toSet()
        val stability = when {
            addrs.size > 1 -> EgressStability.CHANGING
            window.size < requiredSessions -> EgressStability.INSUFFICIENT_OBSERVATIONS
            else -> EgressStability.STATIC_VERIFIED
        }
        val why = when (stability) {
            EgressStability.STATIC_VERIFIED -> "Same egress ${addrs.single()} on the last $requiredSessions reconnects."
            EgressStability.INSUFFICIENT_OBSERVATIONS -> "Only ${window.size} of $requiredSessions reconnect observations so far; not labelled static."
            EgressStability.CHANGING -> "Egress changed across reconnects: ${addrs.joinToString()}."
        }
        return EgressVerdict(profile, family, stability, window.size, addrs, why)
    }

    companion object {
        /** Time first; equal timestamps are ordered by ip, then source, so "latest" is deterministic. */
        internal val OBSERVATION_ORDER: Comparator<EgressObservation> =
            compareBy<EgressObservation> { it.observedAtEpochMillis }.thenBy { it.ip }.thenBy { it.source }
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
