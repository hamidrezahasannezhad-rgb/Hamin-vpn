package com.v2ray.ang.hamin.netlab.ipmanager

import com.v2ray.ang.hamin.netlab.core.ProfileRef

/** What the tunnel is supposed to do with DNS and egress. Built from the engine's config. */
data class TunnelExpectation(
    val profile: ProfileRef,
    /** Resolver addresses that are fine to see (the tunnel's DNS, or the remote side's resolvers). */
    val expectedResolverIps: Set<String> = emptySet(),
    /** Resolver ASNs that are fine to see (e.g. 13335 Cloudflare, 15169 Google) when IPs rotate. */
    val expectedResolverAsns: Set<Long> = emptySet(),
    /** Whether the tunnel routes IPv6. If not, any IPv6 egress that is not the tunnel's is a leak. */
    val tunnelCarriesIpv6: Boolean,
)

/** What is known about the underlying (non-tunnel) network. Any field may be unknown. */
data class UnderlyingNetwork(
    val ispResolverIps: Set<String> = emptySet(),
    val ispAsn: Long? = null,
    /** Public addresses seen WITHOUT the tunnel (e.g. measured before connecting). */
    val directPublicIps: Set<String> = emptySet(),
)

/**
 * A resolver address as seen by an authoritative "whoami" DNS echo name looked up THROUGH the
 * tunnel (e.g. TXT o-o.myaddr.l.google.com, or A whoami.akamai.net). The echo reveals the
 * recursive resolver that actually reached the authoritative server.
 */
data class ResolverObservation(val resolverIp: String, val resolverAsn: Long?, val source: String)

/**
 * Overall result. Precedence when several findings exist:
 * LEAK_DETECTED > SUSPICIOUS > UNKNOWN > INCOMPLETE > NO_LEAK_DETECTED.
 */
enum class LeakVerdict {
    /** Every required input was present and nothing pointed at a leak. Absence of evidence, not proof. */
    NO_LEAK_DETECTED,
    SUSPICIOUS,
    LEAK_DETECTED,
    /** No resolver echo answered: the DNS path itself is unknown. */
    UNKNOWN,
    /**
     * The DNS echo answered and looked clean, but no valid [EgressObservation] for this exact
     * engine + profile was available, so the egress half of the check was never done. Must not be
     * shown as "no leak"; the UI should offer to re-run the egress check.
     */
    INCOMPLETE,
}

enum class FindingKind {
    DNS_VIA_ISP_RESOLVER, DNS_UNEXPECTED_RESOLVER, DNS_EXPECTED_RESOLVER, EGRESS_IS_DIRECT_IP, IPV6_OUTSIDE_TUNNEL, NO_RESOLVER_DATA,
    /** No egress observation matched the expectation's engine + profileId. */
    NO_EGRESS_DATA,
    /** Observations from another engine or profile were present and ignored (informational). */
    EGRESS_OTHER_PROFILE_IGNORED,
}

data class LeakFinding(val kind: FindingKind, val severity: LeakVerdict, val detail: String)

data class DnsLeakReport(val profile: ProfileRef, val verdict: LeakVerdict, val findings: List<LeakFinding>)

/**
 * Compares resolver/egress observations made through the tunnel with what the tunnel should
 * produce. Absence of evidence is reported as NO_LEAK_DETECTED (never "no leak") and only when
 * BOTH halves have data: at least one resolver echo and at least one valid egress observation
 * whose engine AND profileId equal the expectation's profile. Observations for any other
 * engine/profile are ignored (never used as evidence either way). No resolver data -> UNKNOWN;
 * resolver data but no matching egress -> INCOMPLETE (unless a leak/suspicion was already found).
 */
object DnsLeakChecker {

    fun check(
        expectation: TunnelExpectation,
        underlying: UnderlyingNetwork,
        resolvers: List<ResolverObservation>,
        egress: List<EgressObservation>,
    ): DnsLeakReport {
        val f = mutableListOf<LeakFinding>()

        if (resolvers.isEmpty()) {
            f += LeakFinding(FindingKind.NO_RESOLVER_DATA, LeakVerdict.UNKNOWN, "No resolver echo answered; DNS path unknown.")
        }
        for (r in resolvers) {
            val viaIsp = r.resolverIp in underlying.ispResolverIps ||
                (r.resolverAsn != null && underlying.ispAsn != null && r.resolverAsn == underlying.ispAsn &&
                    r.resolverAsn !in expectation.expectedResolverAsns)
            val expected = r.resolverIp in expectation.expectedResolverIps ||
                (r.resolverAsn != null && r.resolverAsn in expectation.expectedResolverAsns)
            f += when {
                viaIsp -> LeakFinding(FindingKind.DNS_VIA_ISP_RESOLVER, LeakVerdict.LEAK_DETECTED,
                    "Resolver ${r.resolverIp} belongs to the underlying network (${r.source}); DNS bypasses the tunnel.")
                expected -> LeakFinding(FindingKind.DNS_EXPECTED_RESOLVER, LeakVerdict.NO_LEAK_DETECTED,
                    "Resolver ${r.resolverIp} matches the tunnel's expected DNS.")
                else -> LeakFinding(FindingKind.DNS_UNEXPECTED_RESOLVER, LeakVerdict.SUSPICIOUS,
                    "Resolver ${r.resolverIp}${r.resolverAsn?.let { " (AS$it)" } ?: ""} is neither the tunnel's nor known ISP resolver.")
            }
        }

        val (matching, foreign) = egress.partition { matches(expectation.profile, it) }
        if (foreign.isNotEmpty()) {
            f += LeakFinding(FindingKind.EGRESS_OTHER_PROFILE_IGNORED, LeakVerdict.NO_LEAK_DETECTED,
                "${foreign.size} egress observation(s) from another engine/profile ignored.")
        }
        if (matching.isEmpty()) {
            f += LeakFinding(FindingKind.NO_EGRESS_DATA, LeakVerdict.INCOMPLETE,
                "No egress observation for ${expectation.profile.engine}/${expectation.profile.profileId}; egress not checked.")
        }
        val tunnelV4 = matching.filter { it.family == IpFamily.V4 }.map { it.ip }.toSet()
        for (e in matching) {
            if (e.ip in underlying.directPublicIps) {
                f += LeakFinding(FindingKind.EGRESS_IS_DIRECT_IP, LeakVerdict.LEAK_DETECTED,
                    "Egress ${e.ip} seen by ${e.source} equals the direct (non-tunnel) public address.")
            } else if (e.family == IpFamily.V6 && !expectation.tunnelCarriesIpv6) {
                f += LeakFinding(FindingKind.IPV6_OUTSIDE_TUNNEL, LeakVerdict.LEAK_DETECTED,
                    "IPv6 egress ${e.ip} observed although the tunnel does not route IPv6" +
                        (if (tunnelV4.isNotEmpty()) " (tunnel IPv4 egress: ${tunnelV4.joinToString()})." else "."))
            }
        }

        val verdict = when {
            f.any { it.severity == LeakVerdict.LEAK_DETECTED } -> LeakVerdict.LEAK_DETECTED
            f.any { it.severity == LeakVerdict.SUSPICIOUS } -> LeakVerdict.SUSPICIOUS
            f.any { it.severity == LeakVerdict.UNKNOWN } -> LeakVerdict.UNKNOWN
            f.any { it.severity == LeakVerdict.INCOMPLETE } -> LeakVerdict.INCOMPLETE
            else -> LeakVerdict.NO_LEAK_DETECTED
        }
        return DnsLeakReport(expectation.profile, verdict, f)
    }

    /** An observation counts only for the same engine AND the same profileId. */
    internal fun matches(expected: ProfileRef, o: EgressObservation): Boolean =
        o.profile.engine == expected.engine && o.profile.profileId == expected.profileId
}
