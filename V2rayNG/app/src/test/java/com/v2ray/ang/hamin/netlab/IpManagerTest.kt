package com.v2ray.ang.hamin.netlab

import com.v2ray.ang.hamin.netlab.core.Confidence
import com.v2ray.ang.hamin.netlab.ipmanager.AccountEligibility
import com.v2ray.ang.hamin.netlab.ipmanager.CheckState
import com.v2ray.ang.hamin.netlab.ipmanager.DnsLeakChecker
import com.v2ray.ang.hamin.netlab.ipmanager.EgressObservation
import com.v2ray.ang.hamin.netlab.ipmanager.EgressStability
import com.v2ray.ang.hamin.netlab.ipmanager.FailureKind
import com.v2ray.ang.hamin.netlab.ipmanager.FallbackController
import com.v2ray.ang.hamin.netlab.ipmanager.FallbackEvent
import com.v2ray.ang.hamin.netlab.ipmanager.FallbackPolicy
import com.v2ray.ang.hamin.netlab.ipmanager.FindingKind
import com.v2ray.ang.hamin.netlab.ipmanager.HttpOutcome
import com.v2ray.ang.hamin.netlab.ipmanager.IpChangeDetector
import com.v2ray.ang.hamin.netlab.ipmanager.IpFamily
import com.v2ray.ang.hamin.netlab.ipmanager.LeakVerdict
import com.v2ray.ang.hamin.netlab.ipmanager.NetLabPrivacyManifest
import com.v2ray.ang.hamin.netlab.ipmanager.NetworkAttribution
import com.v2ray.ang.hamin.netlab.ipmanager.NoReputationProvider
import com.v2ray.ang.hamin.netlab.ipmanager.ReputationAggregator
import com.v2ray.ang.hamin.netlab.ipmanager.ReputationResult
import com.v2ray.ang.hamin.netlab.ipmanager.ReputationVerdict
import com.v2ray.ang.hamin.netlab.ipmanager.ResolverObservation
import com.v2ray.ang.hamin.netlab.ipmanager.ServiceCompatibilityChecker
import com.v2ray.ang.hamin.netlab.ipmanager.ServiceProbe
import com.v2ray.ang.hamin.netlab.ipmanager.ServiceResponse
import com.v2ray.ang.hamin.netlab.ipmanager.ServiceTarget
import com.v2ray.ang.hamin.netlab.ipmanager.StaticEgressVerifier
import com.v2ray.ang.hamin.netlab.ipmanager.StepOutcome
import com.v2ray.ang.hamin.netlab.ipmanager.TunnelExpectation
import com.v2ray.ang.hamin.netlab.ipmanager.UnderlyingNetwork
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IpManagerTest {
    private val p = profile("warp-1", engine = "aether")
    private fun obs(ip: String, session: String, t: Long, prof: com.v2ray.ang.hamin.netlab.core.ProfileRef = p) =
        EgressObservation.reliable(prof, ip, "https://api.ipify.org", t, session, null)

    // ---------- Static egress ----------

    @Test
    fun staticLabelOnlyAfterNDistinctReconnects() {
        val v = StaticEgressVerifier(requiredSessions = 3)
        // Many observations inside ONE session prove nothing about reconnects.
        val oneSession = (1..10).map { obs("104.28.1.1", "s1", it.toLong()) }
        assertEquals(EgressStability.INSUFFICIENT_OBSERVATIONS, v.verdict(p, IpFamily.V4, oneSession).stability)
        val two = oneSession + obs("104.28.1.1", "s2", 20)
        assertFalse(v.verdict(p, IpFamily.V4, two).mayLabelStatic)
        val three = two + obs("104.28.1.1", "s3", 30)
        val verdict = v.verdict(p, IpFamily.V4, three)
        assertEquals(EgressStability.STATIC_VERIFIED, verdict.stability)
        assertTrue(verdict.mayLabelStatic)
    }

    @Test
    fun fixedEndpointButRotatingEgressIsNotStatic() {
        // Same configured endpoint (profile) every time, but the WARP pool hands out different egress IPs.
        val o = listOf(obs("104.28.1.1", "s1", 1), obs("104.28.9.7", "s2", 2), obs("104.28.1.1", "s3", 3))
        val v = StaticEgressVerifier(3).verdict(p, IpFamily.V4, o)
        assertEquals(EgressStability.CHANGING, v.stability)
        assertFalse(v.mayLabelStatic)
        assertThrows(IllegalArgumentException::class.java) { StaticEgressVerifier(1) }
    }

    @Test
    fun familiesAndProfilesAreVerifiedSeparately() {
        val o = listOf(obs("1.1.1.1", "s1", 1), obs("1.1.1.1", "s2", 2), obs("1.1.1.1", "s3", 3),
            obs("2606:4700::1", "s1", 1), obs("2606:4700::2", "s2", 2), obs("9.9.9.9", "s4", 4, profile("other")))
        val v = StaticEgressVerifier(3)
        assertEquals(EgressStability.STATIC_VERIFIED, v.verdict(p, IpFamily.V4, o).stability)
        assertEquals(EgressStability.CHANGING, v.verdict(p, IpFamily.V6, o).stability)
    }

    @Test
    fun lowConfidenceAttributionIsDropped() {
        val weak = NetworkAttribution(13335, "Cloudflare", "DE", "geo-db", Confidence.LOW)
        val strong = weak.copy(confidence = Confidence.HIGH)
        assertNull(EgressObservation.reliable(p, "104.28.1.1", "x", 1, "s", weak).attribution)
        assertNotNull(EgressObservation.reliable(p, "104.28.1.1", "x", 1, "s", strong).attribution)
        assertThrows(IllegalArgumentException::class.java) { EgressObservation.reliable(p, "not-an-ip", "x", 1, "s", null) }
        assertEquals(IpFamily.V6, IpFamily.of("2a01:4f8::1"))
        assertNull(IpFamily.of("300.1.1.1"))
    }

    // ---------- IP change ----------

    @Test
    fun ipChangeEmitsEventOnlyOnRealChange() {
        val d = IpChangeDetector()
        assertNull(d.observe(obs("104.28.1.1", "s1", 1)))
        assertNull(d.observe(obs("104.28.1.1", "s1", 2)))
        val e = d.observe(obs("104.28.9.7", "s2", 3))!!
        assertEquals("104.28.1.1", e.previousIp)
        assertEquals("104.28.9.7", e.newIp)
        assertTrue(e.acrossReconnect)
        assertTrue(e.message().contains("after a reconnect"))
        assertNull(d.observe(obs("104.28.1.1", "s0", 0))) // stale, out of order
        assertNull(d.observe(obs("2606:4700::1", "s2", 4))) // first V6 is not a change
        val same = d.observe(obs("104.28.5.5", "s2", 5))!!
        assertFalse(same.acrossReconnect)
    }

    // ---------- Fallback ----------

    @Test
    fun askModeNeverReplacesUserSelection() {
        val a = profile("A"); val b = profile("B")
        val c = FallbackController(a, FallbackPolicy.ASK_USER, failureThreshold = 2)
        assertNull(c.reportUserSelectionHealth(false, listOf(b)))
        val ev = c.reportUserSelectionHealth(false, listOf(a, b))
        assertTrue(ev is FallbackEvent.SuggestFallback)
        assertEquals(a, c.state.active)
        assertEquals(a, c.state.userSelected)
        assertNull(c.reportUserSelectionHealth(false, listOf(b))) // no repeated nagging
        val accepted = c.userAcceptsSuggestion()
        assertTrue(accepted is FallbackEvent.SwitchedTemporarily)
        assertEquals(b, c.state.active)
        assertEquals(a, c.state.userSelected)
    }

    @Test
    fun autoModeSwitchesWithNoticeAndRevertsOnRecovery() {
        val a = profile("A"); val b = profile("B")
        val c = FallbackController(a, FallbackPolicy.AUTO_TEMPORARY_WITH_NOTICE, failureThreshold = 1)
        val ev = c.reportUserSelectionHealth(false, listOf(b))
        assertTrue(ev is FallbackEvent.SwitchedTemporarily)
        assertTrue(c.state.onFallback)
        assertEquals(a, c.state.userSelected)
        val back = c.reportUserSelectionHealth(true, listOf(b))
        assertEquals(FallbackEvent.RevertedToUserSelection(a), back)
        assertEquals(a, c.state.active)
        assertTrue(FallbackController(a, failureThreshold = 1).reportUserSelectionHealth(false, listOf(a)) is FallbackEvent.NoCandidate)
    }

    // ---------- DNS leak ----------

    private val expect = TunnelExpectation(p, expectedResolverIps = setOf("1.1.1.1"), expectedResolverAsns = setOf(13335), tunnelCarriesIpv6 = false)
    private val isp = UnderlyingNetwork(ispResolverIps = setOf("10.0.0.53", "217.218.127.127"), ispAsn = 197207, directPublicIps = setOf("5.120.1.2"))

    @Test
    fun dnsThroughExpectedResolverIsNoLeakDetected() {
        val r = DnsLeakChecker.check(expect, isp, listOf(ResolverObservation("172.70.1.1", 13335, "whoami.akamai.net")), listOf(obs("104.28.1.1", "s1", 1)))
        assertEquals(LeakVerdict.NO_LEAK_DETECTED, r.verdict)
    }

    @Test
    fun dnsViaIspResolverIsALeak() {
        val r = DnsLeakChecker.check(expect, isp, listOf(ResolverObservation("217.218.127.127", 197207, "o-o.myaddr.l.google.com")), emptyList())
        assertEquals(LeakVerdict.LEAK_DETECTED, r.verdict)
        assertEquals(1, r.findings.count { it.kind == FindingKind.DNS_VIA_ISP_RESOLVER })
        assertTrue(r.findings.any { it.kind == FindingKind.NO_EGRESS_DATA })
    }

    @Test
    fun unknownResolverIsSuspiciousAndNoDataIsUnknown() {
        assertEquals(LeakVerdict.SUSPICIOUS, DnsLeakChecker.check(expect, isp, listOf(ResolverObservation("8.8.4.4", 15169, "x")), emptyList()).verdict)
        assertEquals(LeakVerdict.UNKNOWN, DnsLeakChecker.check(expect, isp, emptyList(), emptyList()).verdict)
    }

    @Test
    fun egressLeaksAreDetected() {
        val direct = DnsLeakChecker.check(expect, isp, listOf(ResolverObservation("1.1.1.1", null, "x")), listOf(obs("5.120.1.2", "s1", 1)))
        assertEquals(LeakVerdict.LEAK_DETECTED, direct.verdict)
        assertTrue(direct.findings.any { it.kind == FindingKind.EGRESS_IS_DIRECT_IP })
        val v6 = DnsLeakChecker.check(expect, isp, listOf(ResolverObservation("1.1.1.1", null, "x")),
            listOf(obs("104.28.1.1", "s1", 1), obs("2a01:5ec0::1", "s1", 1)))
        assertTrue(v6.findings.any { it.kind == FindingKind.IPV6_OUTSIDE_TUNNEL })
        val v6ok = DnsLeakChecker.check(expect.copy(tunnelCarriesIpv6 = true), isp, listOf(ResolverObservation("1.1.1.1", null, "x")),
            listOf(obs("2606:4700::1", "s1", 1)))
        assertEquals(LeakVerdict.NO_LEAK_DETECTED, v6ok.verdict)
    }

    // ---------- DNS leak: regression tests for review fix 1 ----------

    private val cleanDns = listOf(ResolverObservation("172.70.1.1", 13335, "whoami.akamai.net"))

    @Test
    fun fix1a_cleanDnsWithoutAnyEgressIsIncompleteNotNoLeak() {
        val r = DnsLeakChecker.check(expect, isp, cleanDns, emptyList())
        assertEquals(LeakVerdict.INCOMPLETE, r.verdict)
        assertTrue(r.findings.any { it.kind == FindingKind.NO_EGRESS_DATA && it.severity == LeakVerdict.INCOMPLETE })
    }

    @Test
    fun fix1a_noResolverDataStaysUnknownEvenWithValidEgress() {
        assertEquals(LeakVerdict.UNKNOWN, DnsLeakChecker.check(expect, isp, emptyList(), listOf(obs("104.28.1.1", "s1", 1))).verdict)
    }

    @Test
    fun fix1c_positiveLeakFromMatchingEngineAndProfile() {
        val r = DnsLeakChecker.check(expect, isp, cleanDns, listOf(obs("5.120.1.2", "s1", 1)))
        assertEquals(LeakVerdict.LEAK_DETECTED, r.verdict)
        assertTrue(r.findings.any { it.kind == FindingKind.EGRESS_IS_DIRECT_IP })
    }

    @Test
    fun fix1c_negativeNoLeakWithMatchingValidData() {
        val r = DnsLeakChecker.check(expect, isp, cleanDns, listOf(obs("104.28.1.1", "s1", 1)))
        assertEquals(LeakVerdict.NO_LEAK_DETECTED, r.verdict)
        assertFalse(r.findings.any { it.kind == FindingKind.NO_EGRESS_DATA })
    }

    @Test
    fun fix1b_egressFromOtherEngineWithSameProfileIdIsIgnored() {
        // Same profileId, different engine, and it carries the direct IP: if it were used, this would be a LEAK.
        val otherEngine = profile("warp-1", engine = "xray")
        val r = DnsLeakChecker.check(expect, isp, cleanDns, listOf(obs("5.120.1.2", "s1", 1, otherEngine)))
        assertEquals(LeakVerdict.INCOMPLETE, r.verdict)
        assertFalse(r.findings.any { it.kind == FindingKind.EGRESS_IS_DIRECT_IP })
        assertTrue(r.findings.any { it.kind == FindingKind.EGRESS_OTHER_PROFILE_IGNORED })
    }

    @Test
    fun fix1b_egressFromOtherProfileOfSameEngineIsIgnored() {
        val otherProfile = profile("warp-2", engine = "aether")
        val leakyForeign = DnsLeakChecker.check(expect, isp, cleanDns, listOf(obs("2a01:5ec0::1", "s1", 1, otherProfile)))
        assertEquals(LeakVerdict.INCOMPLETE, leakyForeign.verdict)
        assertFalse(leakyForeign.findings.any { it.kind == FindingKind.IPV6_OUTSIDE_TUNNEL })
        // A clean foreign observation must not satisfy the missing-data rule either.
        val cleanForeign = DnsLeakChecker.check(expect, isp, cleanDns, listOf(obs("104.28.1.1", "s1", 1, otherProfile)))
        assertEquals(LeakVerdict.INCOMPLETE, cleanForeign.verdict)
        // Mixed: the matching one is used, the foreign one ignored.
        val mixed = DnsLeakChecker.check(expect, isp, cleanDns,
            listOf(obs("5.120.1.2", "s1", 1, otherProfile), obs("104.28.1.1", "s1", 2)))
        assertEquals(LeakVerdict.NO_LEAK_DETECTED, mixed.verdict)
    }

    // ---------- Static egress: regression tests for review fix 2 ----------

    private fun <T> permutations(list: List<T>): List<List<T>> =
        if (list.size <= 1) listOf(list) else list.indices.flatMap { i ->
            permutations(list.take(i) + list.drop(i + 1)).map { listOf(list[i]) + it }
        }

    @Test
    fun fix2_unorderedInputGivesSameVerdictForEveryPermutation() {
        val o = listOf(obs("104.28.1.1", "s1", 10), obs("104.28.1.1", "s2", 20), obs("104.28.9.9", "s0", 5),
            obs("104.28.1.1", "s3", 30), obs("104.28.1.1", "s1", 12))
        val v = StaticEgressVerifier(3)
        val verdicts = permutations(o).map { v.verdict(p, IpFamily.V4, it) }.toSet()
        assertEquals(1, verdicts.size)
        assertEquals(EgressStability.STATIC_VERIFIED, verdicts.single().stability)
    }

    @Test
    fun fix2_latestObservationByTimeInASessionWinsRegardlessOfListOrder() {
        // s1 was observed early (t=1) AND late (t=100); listed with the late one FIRST.
        // By time, s1 is the most recent session, so the window is {s3, s4, s1} (all A) -> STATIC.
        // Taking the last element of the list instead would date s1 at t=1 and pull s2 (B) into the window.
        val a = "104.28.1.1"; val b = "104.28.9.7"
        val o = listOf(obs(a, "s1", 100), obs(b, "s2", 50), obs(a, "s3", 60), obs(a, "s4", 70), obs(a, "s1", 1))
        val verdict = StaticEgressVerifier(3).verdict(p, IpFamily.V4, o)
        assertEquals(EgressStability.STATIC_VERIFIED, verdict.stability)
        assertEquals(setOf(a), verdict.addresses)
    }

    @Test
    fun fix2_equalTimestampsAreTieBrokenDeterministically() {
        // sa and sb end at the same instant; only one of them fits in the 3-session window.
        val o = listOf(obs("104.28.9.9", "sa", 10), obs("104.28.1.1", "sb", 10), obs("104.28.1.1", "sc", 20), obs("104.28.1.1", "sd", 30))
        val v = StaticEgressVerifier(3)
        val verdicts = permutations(o).map { v.verdict(p, IpFamily.V4, it) }.toSet()
        assertEquals(1, verdicts.size, "verdict must not depend on input order")
        assertEquals(EgressStability.STATIC_VERIFIED, verdicts.single().stability) // tie-break by session id: sa < sb, sa drops out
    }

    // ---------- Service compatibility ----------

    private class ScriptedProbe(
        val dns: Map<IpFamily, StepOutcome> = emptyMap(),
        val tls: Map<IpFamily, StepOutcome> = emptyMap(),
        val http: Map<IpFamily, HttpOutcome> = emptyMap(),
    ) : ServiceProbe {
        override fun resolve(host: String, family: IpFamily) = dns[family] ?: StepOutcome.Ok()
        override fun tlsHandshake(host: String, port: Int, family: IpFamily) = tls[family] ?: StepOutcome.Ok()
        override fun httpGet(target: ServiceTarget, family: IpFamily) = http[family] ?: HttpOutcome(StepOutcome.Ok(), 200)
    }

    @Test
    fun presetsUseRealGoogleHostnames() {
        assertEquals(listOf("gemini.google.com", "aistudio.google.com", "generativelanguage.googleapis.com"), ServiceTarget.PRESETS.map { it.host })
        val custom = ServiceTarget.userDefined("x", "My API", " API.Example.com ")
        assertEquals("api.example.com", custom.host)
        assertTrue(custom.userDefined)
        assertThrows(IllegalArgumentException::class.java) { ServiceTarget.userDefined("bad", "Bad", "http://evil/") }
    }

    @Test
    fun http200NeverClaimsEligibility() {
        val r = ServiceCompatibilityChecker(ScriptedProbe()).check(ServiceTarget.GEMINI)
        assertEquals(CheckState.PASS, r.ipv4.http)
        assertEquals(ServiceResponse.RESPONDED_AS_EXPECTED, r.ipv4.response)
        assertEquals(AccountEligibility.UNKNOWN, r.accountEligibility)
        assertTrue(r.summary.contains("NOT determined"))
    }

    @Test
    fun stepsAreReportedSeparatelyPerFamily() {
        val probe = ScriptedProbe(
            dns = mapOf(IpFamily.V6 to StepOutcome.Failed("no AAAA", FailureKind.NXDOMAIN)),
            tls = mapOf(IpFamily.V4 to StepOutcome.Failed("connection reset", FailureKind.RESET)),
        )
        val r = ServiceCompatibilityChecker(probe).check(ServiceTarget.AI_STUDIO)
        assertEquals(CheckState.PASS, r.ipv4.dns)
        assertEquals(CheckState.BLOCKED_SUSPECTED, r.ipv4.tls)
        assertEquals(CheckState.NOT_TESTED, r.ipv4.http)
        assertEquals(ServiceResponse.NO_RESPONSE, r.ipv4.response)
        assertEquals(CheckState.FAIL, r.ipv6.dns)
        assertEquals(CheckState.NOT_TESTED, r.ipv6.tls)
        assertEquals(CheckState.NOT_TESTED, ServiceCompatibilityChecker(probe).check(ServiceTarget.AI_STUDIO, setOf(IpFamily.V4)).ipv6.dns)
    }

    @Test
    fun responseClassificationIsConservative() {
        fun resp(t: ServiceTarget, h: HttpOutcome) =
            ServiceCompatibilityChecker(ScriptedProbe(http = mapOf(IpFamily.V4 to h))).check(t, setOf(IpFamily.V4)).ipv4.response
        assertEquals(ServiceResponse.RESPONDED_AS_EXPECTED, resp(ServiceTarget.GEMINI_API, HttpOutcome(StepOutcome.Ok(), 404)))
        assertEquals(ServiceResponse.ACCESS_DENIED_SIGNAL, resp(ServiceTarget.GEMINI, HttpOutcome(StepOutcome.Ok(), 403)))
        assertEquals(ServiceResponse.RESTRICTION_SIGNAL, resp(ServiceTarget.GEMINI, HttpOutcome(StepOutcome.Ok(), 451)))
        assertEquals(ServiceResponse.RESTRICTION_SIGNAL, resp(ServiceTarget.GEMINI, HttpOutcome(StepOutcome.Ok(), 302, finalHost = "www.example-unavailable.com")))
        assertEquals(ServiceResponse.RESPONDED_AS_EXPECTED, resp(ServiceTarget.GEMINI, HttpOutcome(StepOutcome.Ok(), 302, finalHost = "accounts.google.com")))
        assertEquals(ServiceResponse.RATE_LIMITED, resp(ServiceTarget.GEMINI, HttpOutcome(StepOutcome.Ok(), 429)))
        assertEquals(ServiceResponse.SERVER_ERROR, resp(ServiceTarget.GEMINI, HttpOutcome(StepOutcome.Ok(), 503)))
        assertEquals(ServiceResponse.NO_RESPONSE, resp(ServiceTarget.GEMINI, HttpOutcome(StepOutcome.Failed("timeout", FailureKind.TIMEOUT))))
    }

    @Test
    fun probeExceptionsAreRecoveredAsFailures() {
        val throwing = object : ServiceProbe {
            override fun resolve(host: String, family: IpFamily): StepOutcome = throw RuntimeException("socket closed")
            override fun tlsHandshake(host: String, port: Int, family: IpFamily) = StepOutcome.Ok()
            override fun httpGet(target: ServiceTarget, family: IpFamily) = HttpOutcome(StepOutcome.Ok(), 200)
        }
        val r = ServiceCompatibilityChecker(throwing).check(ServiceTarget.GEMINI)
        assertEquals(CheckState.FAIL, r.ipv4.dns)
        assertEquals(ServiceResponse.UNKNOWN, r.ipv4.response)
    }

    // ---------- Reputation & privacy ----------

    @Test
    fun shippedReputationProviderContactsNothingAndSaysUnknown() {
        val r = NoReputationProvider { 42L }.lookup("104.28.1.1")
        assertEquals(ReputationVerdict.UNKNOWN, r.verdict)
        assertTrue(NoReputationProvider().contactedHosts.isEmpty())
        assertTrue(r.limitations.isNotEmpty())
        fun res(v: ReputationVerdict, c: Confidence) = ReputationResult("1.2.3.4", "src", 0, v, null, c, emptyList())
        assertEquals(ReputationVerdict.UNKNOWN, ReputationAggregator.combine(listOf(res(ReputationVerdict.NO_ISSUES_REPORTED, Confidence.HIGH), res(ReputationVerdict.PROXY_OR_VPN_FLAGGED, Confidence.HIGH))).verdict)
        val agree = ReputationAggregator.combine(listOf(res(ReputationVerdict.PROXY_OR_VPN_FLAGGED, Confidence.HIGH), res(ReputationVerdict.PROXY_OR_VPN_FLAGGED, Confidence.MEDIUM)))
        assertEquals(ReputationVerdict.PROXY_OR_VPN_FLAGGED, agree.verdict)
        assertEquals(Confidence.MEDIUM, agree.confidence)
    }

    @Test
    fun privacyManifestCoversEveryPresetTarget() {
        val hosts = NetLabPrivacyManifest.SERVICE_COMPATIBILITY.endpoints.map { it.host }.toSet()
        assertEquals(ServiceTarget.PRESETS.map { it.host }.toSet(), hosts)
        assertTrue(NetLabPrivacyManifest.ALL.all { d -> d.endpoints.all { it.dataSent.isNotBlank() } })
        assertTrue(NetLabPrivacyManifest.REPUTATION.endpoints.isEmpty())
    }
}
