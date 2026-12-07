package com.v2ray.ang.core.aether

import com.v2ray.ang.core.aether.AetherEndpointScanner.Event
import com.v2ray.ang.core.aether.AetherEndpointScanner.Network
import com.v2ray.ang.core.aether.AetherEndpointScanner.ReconnectAction
import com.v2ray.ang.core.aether.AetherEndpointScanner.ReconnectInput
import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherObfuscation
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherPsiphon
import com.v2ray.ang.enums.AetherScanMode
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HAMIN Aether Lab: scan arguments, the core's scan output, remembered gateways, IP versions and reconnects. */
class AetherEndpointScannerTest {

    private fun log(message: String) = "[Fri 2026-09-11 1:30 PM (UTC+03:30) INFO  aether] $message"

    private fun candidate(protocol: AetherProtocol, transport: AetherTransport, ip: AetherIpVersion) = ProfileItem.create(EConfigType.AETHER).apply {
        remarks = "c"
        aetherProtocol = protocol.type
        aetherTransport = transport.type
        aetherIpVersion = ip.type
        aetherScanMode = AetherScanMode.VERIFIED.type
        aetherObfuscation = AetherObfuscation.GFW.type
    }

    @Test
    fun masqueAndWireguardScanArgumentsAreExact() {
        val h2 = candidate(AetherProtocol.MASQUE, AetherTransport.HTTP2, AetherIpVersion.V6)
        // HTTP/2 takes no obfuscation (AetherCoreManager.buildArguments: masqueOverHttp2).
        assertEquals(
            listOf("--protocol" to "masque", "--scan" to "verified", "--ip" to "v6", "--h2" to null, "--no-quick-reconnect" to null),
            AetherEndpointScanner.expectedScanArguments(h2),
        )
        val wg = candidate(AetherProtocol.WIREGUARD, AetherTransport.HTTP2, AetherIpVersion.DUAL)
        assertEquals(
            listOf("--protocol" to "wg", "--scan" to "verified", "--noize" to "gfw", "--ip" to "both", "--no-quick-reconnect" to null),
            AetherEndpointScanner.expectedScanArguments(wg),
        )
        val viaPsiphon = candidate(AetherProtocol.MASQUE, AetherTransport.HTTP3, AetherIpVersion.V4).apply { aetherPsiphon = AetherPsiphon.REVERSE.type }
        assertTrue(AetherEndpointScanner.expectedScanArguments(viaPsiphon).none { it.first == "--noize" })
    }

    @Test
    fun runtimeArgumentsAreCheckedAgainstTheCandidate() {
        val c = candidate(AetherProtocol.MASQUE, AetherTransport.HTTP3, AetherIpVersion.V4)
        // As AetherCoreManager.buildArguments(scan = true) writes them for this candidate.
        val good = listOf(
            "--bind", "127.0.0.1:10900", "--protocol", "masque", "--scan", "verified", "--noize", "gfw", "--ip", "v4",
            "--masque-sni", "www.cloudflare.com", "--no-quick-reconnect", "--log-level", "info",
        )
        assertNull(AetherEndpointScanner.checkScanArguments(c, good))
        assertEquals("--ip is not v4", AetherEndpointScanner.checkScanArguments(c, good.map { if (it == "v4") "v6" else it }))
        assertEquals("a scan must not pin --peer", AetherEndpointScanner.checkScanArguments(c, good + listOf("--peer", "1.1.1.1:443")))
        assertEquals("missing --no-quick-reconnect", AetherEndpointScanner.checkScanArguments(c, good - "--no-quick-reconnect"))
        assertEquals("unknown option '--awg'", AetherEndpointScanner.checkScanArguments(c, good + "--awg"))
    }

    @Test
    fun progressLinesAreReadAsTheCorePrintsThem() {
        val lines = listOf(
            log("[*] scan mode=balanced ip=ipv4 candidates=420 ports=[443, 500, 1701, 4500, 4443, 8443, 8095] concurrency=16 per_probe=6s budget=120s"),
            log("[+] candidate ok 162.159.198.2:443 rtt=120.5ms"),
            log("[+] candidate ok 162.159.197.3:8443 rtt=84ms"),
            log("[+] candidate ok 162.159.197.3:8443 rtt=84ms"),
            log("[+] candidate ok 2606:4700:102::3:443 rtt=1.2s"),
            log("[+] no new gateways recently, finalizing selection"),
            log("[+] best gateway 162.159.197.3:8443 rtt=84ms"),
            log("[+] selected MASQUE gateway 162.159.197.3:8443 (rtt 84ms)"),
        )
        val p = AetherEndpointScanner.progressOf(lines)
        assertEquals(420, p.candidates)
        assertEquals(120_000L, p.budgetMs)
        assertEquals(3, p.answered.size)
        assertEquals(AetherEndpoint("162.159.197.3", 8443), p.selected)
        assertEquals(84.0, p.selectedRttMs)
        assertEquals(listOf(AetherEndpoint("162.159.197.3", 8443), AetherEndpoint("162.159.198.2", 443)), p.fastest(2))
        assertEquals(AetherEndpoint("2606:4700:102::3", 443), p.answered[2].first)
    }

    @Test
    fun wireguardDeadlineIpv6AndFailureLines() {
        val header = AetherEndpointScanner.parseLine(log("[*] wireguard scan mode=turbo ip=dual-stack candidates=64 ports=[2408, 500] concurrency=20 per_probe=3s budget=30s"))
        assertEquals(Event.Started(true, "turbo", "dual-stack", 64, listOf(2408, 500), 30_000L), header)
        assertEquals(
            Event.Selected(AetherEndpoint("2606:4700:d0::a29f:c001", 2408), null, "light", wireguard = true),
            AetherEndpointScanner.parseLine(log("[+] selected WireGuard endpoint [2606:4700:d0::a29f:c001]:2408 using aethernoize profile 'light'")),
        )
        assertEquals(Event.CandidateOk(AetherEndpoint("188.114.96.1", 894), 0.95, true), AetherEndpointScanner.parseLine(log("[+] wg candidate ok 188.114.96.1:894 rtt=950µs")))
        assertEquals(Event.DeadlineReached(foundAny = false), AetherEndpointScanner.parseLine(log("[-] scan deadline reached with no endpoint")))
        assertEquals(Event.Ipv6FallbackToIpv4, AetherEndpointScanner.parseLine(log("[-] host has no IPv6 route; falling back to IPv4-only scan")))
        assertEquals(Event.Failed("NoCleanEndpoint", ""), AetherEndpointScanner.parseLine("Error: NoCleanEndpoint"))
        assertEquals(Event.NoCachedAnswers, AetherEndpointScanner.parseLine(log("[-] no remembered gateway answers; scanning fresh")))
        assertEquals(1.5, AetherEndpointScanner.parseRttMs("1500µs"))
        assertNull(AetherEndpointScanner.parseRttMs("fast"))
    }

    @Test
    fun rememberedGatewaysAreReadPerCarrier() {
        val text = """
            peer = "162.159.197.3:443"
            profile = "firewall"
            carrier = "masque-h3"
            recent = [
                "162.159.197.3:443",
                "[2606:4700:102::3]:443",
                "not-an-address",
                "162.159.198.2:8443",
            ]
        """.trimIndent()
        val last = AetherEndpointScanner.parseLastConnection(text)!!
        assertEquals("masque-h3", last.carrier)
        assertEquals(
            listOf(AetherEndpoint("162.159.197.3", 443), AetherEndpoint("2606:4700:102::3", 443), AetherEndpoint("162.159.198.2", 8443)),
            last.usablePeers(AetherEndpointScanner.CARRIER_MASQUE_H3),
        )
        assertTrue(last.usablePeers(AetherEndpointScanner.CARRIER_MASQUE_H2).isEmpty())
        // A file of an older build, with no carrier: usable for any (lastconn.rs:122-134).
        val legacy = AetherEndpointScanner.parseLastConnection("peer = \"1.1.1.1:443\"\nprofile = \"gfw\"\n")!!
        assertEquals(listOf(AetherEndpoint("1.1.1.1", 443)), legacy.usablePeers(AetherEndpointScanner.CARRIER_MASQUE_H2))
        assertNull(AetherEndpointScanner.parseLastConnection("profile = \"x\""))
        assertEquals("aether-masque-lastconn.toml", AetherEndpointScanner.lastConnectionFile(AetherProtocol.WG_OVER_MASQUE))
        assertNull(AetherEndpointScanner.lastConnectionFile(AetherProtocol.MIM))
        assertEquals("masque-h2", AetherEndpointScanner.carrierOf(AetherProtocol.MASQUE, masqueOverHttp2 = true))
    }

    @Test
    fun ipVersionIsChosenAsTheCoreFallsBack() {
        val v4only = Network(ipv4 = true, ipv6 = false)
        val v6only = Network(ipv4 = false, ipv6 = true)
        val both = Network(ipv4 = true, ipv6 = true)
        assertEquals(AetherIpVersion.V4, AetherEndpointScanner.chooseIpVersion(AetherIpVersion.DUAL, v4only))
        assertNull(AetherEndpointScanner.chooseIpVersion(AetherIpVersion.V6, v4only))
        assertEquals(AetherIpVersion.V6, AetherEndpointScanner.chooseIpVersion(AetherIpVersion.DUAL, v6only))
        assertNull(AetherEndpointScanner.chooseIpVersion(AetherIpVersion.V4, v6only))
        assertEquals(AetherIpVersion.DUAL, AetherEndpointScanner.chooseIpVersion(AetherIpVersion.DUAL, both))
        assertEquals(listOf(AetherIpVersion.V4, AetherIpVersion.V6, AetherIpVersion.DUAL), AetherEndpointScanner.ipVersionsFor(both))
        assertTrue(AetherEndpointScanner.ipVersionsFor(Network(false, false)).isEmpty())
        assertTrue(AetherEndpointScanner.endpointMatches(AetherEndpoint("2606:4700::1", 443), AetherIpVersion.V6))
        assertTrue(!AetherEndpointScanner.endpointMatches(AetherEndpoint("2606:4700::1", 443), AetherIpVersion.V4))
    }

    @Test
    fun reconnectReusesTheRightGatewaysAndRescansAfterFailures() {
        val last = AetherEndpointScanner.LastConnection("1.1.1.1:443", "", "masque-h3", listOf("1.1.1.1:443", "[2606:4700::1]:443", "1.0.0.1:443"))
        fun input(pinned: AetherEndpoint? = null, failures: Int = 0, rescanAt: Long? = null, ip: AetherIpVersion = AetherIpVersion.V4) =
            ReconnectInput(pinned, AetherProtocol.MASQUE, ip, last, "masque-h3", failures, rescanAt, now = 1_000_000L)
        assertEquals(
            ReconnectAction.QuickReconnect(listOf(AetherEndpoint("1.1.1.1", 443), AetherEndpoint("1.0.0.1", 443))),
            AetherEndpointScanner.decideReconnect(input()),
        )
        assertEquals(
            ReconnectAction.QuickReconnect(listOf(AetherEndpoint("2606:4700::1", 443))),
            AetherEndpointScanner.decideReconnect(input(ip = AetherIpVersion.V6)),
        )
        val pin = AetherEndpoint("162.159.197.3", 443)
        assertEquals(ReconnectAction.DialPinned(pin), AetherEndpointScanner.decideReconnect(input(pinned = pin, failures = 1)))
        assertTrue(AetherEndpointScanner.decideReconnect(input(pinned = pin, failures = 2)) is ReconnectAction.Rescan)
        assertTrue(AetherEndpointScanner.decideReconnect(input(failures = 3, rescanAt = 1_000_000L - 30_000L)) is ReconnectAction.Wait)
        assertEquals(ReconnectAction.ScanOnConnect, AetherEndpointScanner.decideReconnect(input().copy(remembered = null)))
        assertEquals(ReconnectAction.ScanOnConnect, AetherEndpointScanner.decideReconnect(input().copy(carrier = "masque-h2")))
    }
}
