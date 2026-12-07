package com.v2ray.ang.core.aether

import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherObfuscation
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherPsiphon
import com.v2ray.ang.enums.AetherScanMode
import com.v2ray.ang.enums.AetherTor
import com.v2ray.ang.enums.AetherTransport

/**
 * HAMIN Aether Lab: the pure side of an endpoint scan with the pinned core.
 *
 * The scan itself is run by the existing [com.v2ray.ang.core.AetherScanner.scan], on the arguments of
 * [com.v2ray.ang.core.AetherCoreManager.buildArguments] (scan = true); its final "selected ..." line stays the authority
 * for the endpoint a profile gets ([com.v2ray.ang.core.AetherScanner.parse]). This adds what neither does:
 * - [expectedScanArguments]/[checkScanArguments]: the scan options a candidate must give, to check the runtime list;
 * - [parseLine]/[ScanProgress]: the progress the core reports (candidates, answers with their round-trip time,
 *   deadline, IPv6 fallback, cached gateways) for a progress view and for limits;
 * - [LastConnection]: the core's remembered gateways (lastconn.rs), the previous endpoint and its recent history;
 * - [chooseIpVersion]/[endpointMatches]: IPv4/IPv6 selection as the core falls back (prober.rs:606-613);
 * - [decideReconnect]: quick reconnect, previous-endpoint reuse or a rescan.
 *
 * Log formats, aether/src at d58f9d56: prober.rs:626 and wg_prober.rs:167 (scan header), prober.rs:677 and
 * wg_prober.rs:223 (candidate ok), prober.rs:715 / wg_prober.rs:268 (best), lib.rs:1273,1347,1431,2426 (selected),
 * prober.rs:661-706 / wg_prober.rs:207-255 (deadline, finalizing), prober.rs:608-611 (IPv6), lib.rs:1593-1627,
 * 2578-2658 (cache, rescans). The core prints a socket address without brackets ("2606:4700::1:443").
 */
object AetherEndpointScanner {

    // ---------------------------------------------------------------- arguments

    /**
     * The scan options [candidate] must give with AetherCoreManager.buildArguments(scan = true), in order of the
     * check: the protocol, the scan mode, the obfuscation unless automatic (or none for MASQUE over HTTP/2), the IP
     * version, HTTP/2 when asked, no fixed peer for a single hop, and --no-quick-reconnect so a scan never reuses the
     * cache. Pairs of option and value (null for a bare option).
     */
    fun expectedScanArguments(candidate: ProfileItem): List<Pair<String, String?>> {
        val protocol = AetherProtocol.fromString(candidate.aetherProtocol)
        val transport = AetherTransport.fromString(candidate.aetherTransport)
        val tor = AetherTor.fromString(candidate.aetherTor).let { if (it == AetherTor.REVERSE) it else AetherTor.OFF }
        val psiphon = AetherPsiphon.fromString(candidate.aetherPsiphon).let { if (it == AetherPsiphon.REVERSE) it else AetherPsiphon.OFF }
        val overH2 = protocol.overMasque && (transport == AetherTransport.HTTP2 || tor == AetherTor.REVERSE || psiphon == AetherPsiphon.REVERSE)
        return buildList {
            add("--protocol" to protocol.core)
            if (protocol == AetherProtocol.GOOL) add("--gool-classic" to null)
            add("--scan" to AetherScanMode.fromString(candidate.aetherScanMode).type)
            AetherObfuscation.fromString(candidate.aetherObfuscation)
                .takeUnless { it == AetherObfuscation.AUTO || overH2 }
                ?.let { add("--noize" to it.type) }
            add("--ip" to AetherIpVersion.fromString(candidate.aetherIpVersion).type)
            if (protocol.overMasque && transport == AetherTransport.HTTP2) add("--h2" to null)
            add("--no-quick-reconnect" to null)
        }
    }

    /**
     * Why [arguments], the runtime list for a scan of [candidate], are not the scan the lab asked for, or null: every
     * option must be known to the pinned core, every expected option present with its value, and a single-hop scan
     * must not pin a peer or reuse the cache.
     */
    fun checkScanArguments(candidate: ProfileItem, arguments: List<String>): String? {
        AetherCapabilityRegistry.problemOf(arguments)?.let { return it }
        for ((flag, value) in expectedScanArguments(candidate)) {
            val at = arguments.indexOf(flag)
            if (at < 0) return "missing $flag"
            if (value != null && arguments.getOrNull(at + 1) != value) return "$flag is not $value"
        }
        if (!AetherProtocol.fromString(candidate.aetherProtocol).twoHops && "--peer" in arguments) return "a scan must not pin --peer"
        if ("--quick-reconnect" in arguments) return "a scan must not reuse remembered gateways"
        val mode = arguments.getOrNull(arguments.indexOf("--scan") + 1)
        if (mode !in AetherCapabilityRegistry.SCAN_MODES) return "scan mode '$mode' is not one the core knows"
        return null
    }

    // ---------------------------------------------------------------- progress

    sealed interface Event {
        data class Started(val wireguard: Boolean, val mode: String, val ip: String, val candidates: Int, val ports: List<Int>, val budgetMs: Long?) : Event
        data class CandidateOk(val endpoint: AetherEndpoint, val rttMs: Double?, val wireguard: Boolean) : Event
        data class Best(val endpoint: AetherEndpoint, val rttMs: Double?) : Event
        data class Selected(val endpoint: AetherEndpoint, val rttMs: Double?, val noizeProfile: String?, val wireguard: Boolean) : Event
        data class Finalizing(val reason: String) : Event
        data class DeadlineReached(val foundAny: Boolean) : Event
        object Ipv6FallbackToIpv4 : Event
        object Ipv6Unavailable : Event
        data class VerifyingCached(val endpoint: AetherEndpoint) : Event
        data class CachedWorks(val endpoint: AetherEndpoint) : Event
        data class CachedFailed(val endpoint: AetherEndpoint) : Event
        object NoCachedAnswers : Event
        data class Rescanning(val detail: String) : Event
        data class Failed(val kind: String, val detail: String) : Event
    }

    private const val ADDR = """(\[[0-9A-Fa-f:.]+]:\d+|[0-9A-Fa-f:.]+:\d+)"""
    private val started = Regex("""\[\*] (wireguard )?scan mode=(\S+) ip=(\S+) candidates=(\d+) ports=\[([0-9, ]*)].*?budget=(\S+)""")
    private val candidateOk = Regex("""\[\+] (wg )?candidate ok $ADDR rtt=(\S+)""")
    private val best = Regex("""\[\+] (?:best gateway|wg endpoint) $ADDR rtt=(\S+)""")
    private val selectedMasque = Regex("""\[\+] selected MASQUE gateway $ADDR(?: \(rtt (\S+)\))?""")
    private val selectedWg = Regex("""\[\+] selected WireGuard endpoint $ADDR(?: \(rtt (\S+)\)| using aethernoize profile '([^']*)')?""")
    private val finalizing = Regex("""\[\+] (no new (?:gateways|endpoints) recently, finalizing selection|reached target of \d+ \w+, selecting best|found \d+ endpoints on separate addresses)""")
    private val deadline = Regex("""\[-] scan deadline reached( with no (?:gateway|endpoint))?""")
    private val verifyingCached = Regex("""verifying cached gateway $ADDR before reuse""")
    private val cachedWorks = Regex("""cached gateway $ADDR still works""")
    private val cachedFailed = Regex("""cached gateway $ADDR no longer answers""")
    private val rescanning = Regex("""\[-] (no usable (?:MASQUE gateway|WireGuard endpoint|WARP endpoint) found: .*); rescanning shortly""")
    private val failure = Regex("""^\s*Error: (\w+)(?:\((.*)\))?\s*$""")

    /** A socket address as the core prints it, bracketed or not, as an [AetherEndpoint]. */
    internal fun endpointOf(text: String): AetherEndpoint? {
        AetherEndpoint.parse(text)?.let { return it }
        val separator = text.lastIndexOf(':')
        if (separator <= 0) return null
        return AetherEndpoint.of(text.substring(0, separator), text.substring(separator + 1))
    }

    /** A Rust Duration as Debug prints it ("84ms", "84.5ms", "1.2s", "950µs", "12ns"), in milliseconds; null otherwise. */
    fun parseRttMs(text: String?): Double? {
        val t = text?.trim()?.trimEnd(')', ',') ?: return null
        val m = Regex("""^([0-9]+(?:\.[0-9]+)?)(ns|µs|us|ms|s)$""").matchEntire(t) ?: return null
        val n = m.groupValues[1].toDouble()
        return when (m.groupValues[2]) {
            "ns" -> n / 1_000_000
            "µs", "us" -> n / 1_000
            "ms" -> n
            else -> n * 1_000
        }
    }

    /** One line of scan output as an event, or null. */
    fun parseLine(line: String): Event? {
        started.find(line)?.let { m ->
            val ports = m.groupValues[5].split(',').mapNotNull { it.trim().toIntOrNull() }
            return Event.Started(m.groupValues[1].isNotEmpty(), m.groupValues[2], m.groupValues[3], m.groupValues[4].toInt(), ports, parseRttMs(m.groupValues[6])?.toLong())
        }
        selectedMasque.find(line)?.let { m ->
            return endpointOf(m.groupValues[1])?.let { Event.Selected(it, parseRttMs(m.groupValues[2]), null, wireguard = false) }
        }
        selectedWg.find(line)?.let { m ->
            return endpointOf(m.groupValues[1])?.let { Event.Selected(it, parseRttMs(m.groupValues[2]), m.groupValues[3].ifEmpty { null }, wireguard = true) }
        }
        candidateOk.find(line)?.let { m ->
            return endpointOf(m.groupValues[2])?.let { Event.CandidateOk(it, parseRttMs(m.groupValues[3]), m.groupValues[1].isNotEmpty()) }
        }
        best.find(line)?.let { m -> return endpointOf(m.groupValues[1])?.let { Event.Best(it, parseRttMs(m.groupValues[2])) } }
        finalizing.find(line)?.let { return Event.Finalizing(it.groupValues[1]) }
        deadline.find(line)?.let { return Event.DeadlineReached(foundAny = it.groupValues[1].isEmpty()) }
        if ("host has no IPv6 route; falling back to IPv4-only scan" in line) return Event.Ipv6FallbackToIpv4
        if ("host has no IPv6 route; IPv6 scan needs native IPv6 connectivity" in line) return Event.Ipv6Unavailable
        verifyingCached.find(line)?.let { m -> return endpointOf(m.groupValues[1])?.let(Event::VerifyingCached) }
        cachedWorks.find(line)?.let { m -> return endpointOf(m.groupValues[1])?.let(Event::CachedWorks) }
        cachedFailed.find(line)?.let { m -> return endpointOf(m.groupValues[1])?.let(Event::CachedFailed) }
        if ("no remembered gateway answers; scanning fresh" in line) return Event.NoCachedAnswers
        rescanning.find(line)?.let { return Event.Rescanning(AetherRedactor.redact(it.groupValues[1])!!) }
        failure.find(line)?.let { m -> return Event.Failed(m.groupValues[1], AetherRedactor.redact(AetherRedactor.unescapeDebug(m.groupValues[2]))!!) }
        return null
    }

    /** What a scan has reported so far; fold events into it with [plus]. */
    data class ScanProgress(
        val candidates: Int? = null,
        val budgetMs: Long? = null,
        val answered: List<Pair<AetherEndpoint, Double?>> = emptyList(),
        val selected: AetherEndpoint? = null,
        val selectedRttMs: Double? = null,
        val ipv6FellBack: Boolean = false,
        val ipv6Unavailable: Boolean = false,
        val deadlineReached: Boolean = false,
        val failure: String? = null,
    ) {
        operator fun plus(event: Event): ScanProgress = when (event) {
            is Event.Started -> copy(candidates = event.candidates, budgetMs = event.budgetMs)
            is Event.CandidateOk -> if (answered.any { it.first == event.endpoint }) this else copy(answered = answered + (event.endpoint to event.rttMs))
            is Event.Selected -> copy(selected = event.endpoint, selectedRttMs = event.rttMs)
            is Event.DeadlineReached -> copy(deadlineReached = true)
            Event.Ipv6FallbackToIpv4 -> copy(ipv6FellBack = true)
            Event.Ipv6Unavailable -> copy(ipv6Unavailable = true)
            is Event.Failed -> copy(failure = "${event.kind}: ${event.detail}".trimEnd(':', ' '))
            else -> this
        }

        /** The answering endpoints, fastest first, at most [limit]; those without a time last. */
        fun fastest(limit: Int = Int.MAX_VALUE): List<AetherEndpoint> =
            answered.sortedWith(compareBy(nullsLast()) { it.second }).take(limit).map { it.first }
    }

    fun progressOf(lines: List<String>): ScanProgress = lines.mapNotNull(::parseLine).fold(ScanProgress()) { p, e -> p + e }

    // ---------------------------------------------------------------- remembered gateways (lastconn.rs)

    /** lastconn.rs:8-10. */
    const val CARRIER_MASQUE_H3 = "masque-h3"
    const val CARRIER_MASQUE_H2 = "masque-h2"
    const val CARRIER_WIREGUARD = "wireguard"

    /** lastconn.rs:6: the newest gateway first, then up to this many in all. */
    const val RECENT_CAP = 8

    /**
     * The core's remembered gateways, `<identity file>-lastconn.toml` beside the key it was made with (lib.rs:1447):
     * aether-masque-lastconn.toml for MASQUE and WireGuard over MASQUE (one shared file), aether-wg-lastconn.toml for
     * WireGuard. WARP-in-WARP and MASQUE-in-MASQUE keep none. It is per key and carrier, not per profile.
     */
    data class LastConnection(val peer: String, val profile: String, val carrier: String, val recent: List<String>) {

        /** The gateways worth trying for [carrier], newest first, each once, unparsable ones left out (lastconn.rs:60-79). */
        fun usablePeers(carrier: String): List<AetherEndpoint> {
            if (this.carrier.isNotEmpty() && this.carrier != carrier) return emptyList()
            return (listOf(peer) + recent).mapNotNull { AetherEndpoint.parse(it) ?: endpointOf(it) }.distinct()
        }
    }

    /** The lastconn file of [protocol], or null for one that keeps none. */
    fun lastConnectionFile(protocol: AetherProtocol): String? = when (protocol) {
        AetherProtocol.MASQUE, AetherProtocol.WG_OVER_MASQUE -> "aether-masque-lastconn.toml"
        AetherProtocol.WIREGUARD -> "aether-wg-lastconn.toml"
        AetherProtocol.GOOL, AetherProtocol.MIM -> null
    }

    /** The carrier a session of [protocol] remembers its gateways under (lib.rs:1439-1445). */
    fun carrierOf(protocol: AetherProtocol, masqueOverHttp2: Boolean): String? = when (protocol) {
        AetherProtocol.MASQUE, AetherProtocol.WG_OVER_MASQUE -> if (masqueOverHttp2) CARRIER_MASQUE_H2 else CARRIER_MASQUE_H3
        AetherProtocol.WIREGUARD -> CARRIER_WIREGUARD
        AetherProtocol.GOOL, AetherProtocol.MIM -> null
    }

    /** A lastconn file as the core writes it (toml::to_string_pretty), or null when it has no peer. */
    fun parseLastConnection(text: String): LastConnection? {
        val peer = stringField(text, "peer") ?: return null
        val recentBody = Regex("""(?m)^\s*recent\s*=\s*\[""").find(text)?.let { arrayBody(text, it.range.last + 1) }.orEmpty()
        val recent = Regex(""""((?:[^"\\]|\\.)*)"|'([^']*)'""").findAll(recentBody).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
        return LastConnection(peer, stringField(text, "profile").orEmpty(), stringField(text, "carrier").orEmpty(), recent)
    }

    /** The text of a TOML array from [start] (just after its '[') to its closing ']', which may not be inside a string. */
    private fun arrayBody(text: String, start: Int): String {
        var quote: Char? = null
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            when {
                escaped -> escaped = false
                quote == '"' && c == '\\' -> escaped = true
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == ']' -> return text.substring(start, i)
            }
        }
        return text.substring(start)
    }

    private fun stringField(text: String, key: String): String? =
        Regex("""(?m)^\s*$key\s*=\s*(?:"((?:[^"\\]|\\.)*)"|'([^']*)')""").find(text)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    // ---------------------------------------------------------------- IPv4 / IPv6

    /** What the device's network offers now. */
    data class Network(val ipv4: Boolean, val ipv6: Boolean)

    /**
     * The IP version a scan of [preferred] really runs over on [network], as the core falls back (prober.rs:606-613):
     * dual-stack without IPv6 becomes IPv4; IPv6 alone without IPv6 cannot scan (null). Without IPv4, dual-stack
     * becomes IPv6. Null when the network offers nothing the preference can use.
     */
    fun chooseIpVersion(preferred: AetherIpVersion, network: Network): AetherIpVersion? = when (preferred) {
        AetherIpVersion.V4 -> AetherIpVersion.V4.takeIf { network.ipv4 }
        AetherIpVersion.V6 -> AetherIpVersion.V6.takeIf { network.ipv6 }
        AetherIpVersion.DUAL -> when {
            network.ipv4 && network.ipv6 -> AetherIpVersion.DUAL
            network.ipv4 -> AetherIpVersion.V4
            network.ipv6 -> AetherIpVersion.V6
            else -> null
        }
    }

    /** The IP versions worth trying on [network] for an auto-configuration, each once, the plain ones first. */
    fun ipVersionsFor(network: Network): List<AetherIpVersion> = buildList {
        if (network.ipv4) add(AetherIpVersion.V4)
        if (network.ipv6) add(AetherIpVersion.V6)
        if (network.ipv4 && network.ipv6) add(AetherIpVersion.DUAL)
    }

    fun isIpv6(endpoint: AetherEndpoint): Boolean = ':' in endpoint.host

    /** Whether [endpoint] is of a family [ipVersion] scans and connects over. */
    fun endpointMatches(endpoint: AetherEndpoint, ipVersion: AetherIpVersion): Boolean = when (ipVersion) {
        AetherIpVersion.V4 -> !isIpv6(endpoint)
        AetherIpVersion.V6 -> isIpv6(endpoint)
        AetherIpVersion.DUAL -> true
    }

    // ---------------------------------------------------------------- reconnect / rescan

    data class ReconnectInput(
        /** The endpoint the profile pins, or null for an automatic one. */
        val pinned: AetherEndpoint?,
        val protocol: AetherProtocol,
        val ipVersion: AetherIpVersion,
        /** The remembered gateways (null when there is no lastconn file or it could not be read). */
        val remembered: LastConnection?,
        val carrier: String?,
        /** Connection failures in a row of this profile since its last success. */
        val failuresInRow: Int,
        /** When the last rescan of this profile started, or null for never. */
        val lastRescanAt: Long?,
        val now: Long,
    )

    sealed interface ReconnectAction {
        /** Dial the pinned endpoint (the session's --peer); the core never scans then (lib.rs:1610-1617). */
        data class DialPinned(val endpoint: AetherEndpoint) : ReconnectAction

        /** Start the session with --quick-reconnect: the core verifies each of [candidates] before use and scans if none answers. */
        data class QuickReconnect(val candidates: List<AetherEndpoint>) : ReconnectAction

        /** Start the session without an endpoint: the core scans (and still tries its cache with --quick-reconnect). */
        object ScanOnConnect : ReconnectAction

        /** Run a lab rescan, which saves its result as a NEW profile; the original is never changed. */
        data class Rescan(val reason: String) : ReconnectAction

        /** Too soon after the last rescan: wait [ms] first. */
        data class Wait(val ms: Long, val reason: String) : ReconnectAction
    }

    /** After this many failures in a row a pinned profile is offered a rescan. */
    const val PINNED_FAILURES_BEFORE_RESCAN = 2

    /** After this many failures in a row an automatic profile (whose core scans by itself) is offered a lab rescan. */
    const val AUTO_FAILURES_BEFORE_RESCAN = 3

    /** No two lab rescans of one profile closer than this. */
    const val MIN_RESCAN_INTERVAL_MS = 2 * 60_000L

    /**
     * What to do to (re)connect: a pinned endpoint is dialled until it has failed [PINNED_FAILURES_BEFORE_RESCAN] times
     * in a row; an automatic profile reuses the remembered gateways of its carrier, newest first and only those of its IP
     * version, or lets the core scan; repeated failures lead to a lab rescan, no more often than [MIN_RESCAN_INTERVAL_MS].
     */
    fun decideReconnect(input: ReconnectInput): ReconnectAction {
        val limit = if (input.pinned != null) PINNED_FAILURES_BEFORE_RESCAN else AUTO_FAILURES_BEFORE_RESCAN
        if (input.failuresInRow >= limit) {
            val since = input.lastRescanAt?.let { input.now - it }
            if (since != null && since in 0 until MIN_RESCAN_INTERVAL_MS) {
                return ReconnectAction.Wait(MIN_RESCAN_INTERVAL_MS - since, "rescanned ${since / 1000}s ago")
            }
            return ReconnectAction.Rescan("${input.failuresInRow} failures in a row")
        }
        input.pinned?.let { return ReconnectAction.DialPinned(it) }
        val carrier = input.carrier ?: return ReconnectAction.ScanOnConnect
        val cached = input.remembered?.usablePeers(carrier).orEmpty().filter { endpointMatches(it, input.ipVersion) }
        return if (cached.isEmpty()) ReconnectAction.ScanOnConnect else ReconnectAction.QuickReconnect(cached)
    }
}
