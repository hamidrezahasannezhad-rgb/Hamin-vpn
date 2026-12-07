package com.v2ray.ang.core.aether

import com.v2ray.ang.enums.AetherKeyKind
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherTransport

/**
 * HAMIN Aether Lab: what the pinned Aether core (CluvexStudio/aether d58f9d568083129ce2c767c85054021eb3ee6a38, v2.4.0)
 * and this app's integration of it can actually do, read from their sources. Every entry names where it lives; nothing
 * here is an assumption. The UI is meant to offer an option only when [isSupported] says so, and every argument the
 * lab hands the core is checked against [KNOWN_FLAGS], the exact option list of aether/src/cli.rs (parse_args,
 * lines 570-740). See docs/hamin/AETHER_CAPABILITIES.md for the matrix this mirrors.
 */
object AetherCapabilityRegistry {

    /** Whether a capability is in the pinned core, only on the app side, or nowhere. */
    enum class Support {
        /** The pinned core implements it and takes it from its command line. */
        CORE,

        /** Not in the core; this app implements it around the core (Xray exit-node, profile storage, UI). */
        APP_ONLY,

        /** In neither: no option, no code. The lab must never offer it. */
        UNSUPPORTED,
    }

    /** How far the app already exposes a capability. */
    enum class Exposure { UI, UI_PARTIAL, CUSTOM_COMMAND_ONLY, NONE }

    enum class Capability(
        val support: Support,
        /** Where it is implemented, file:line, in aether/src (core) or V2rayNG/app/src/main/java/com/v2ray/ang (app). */
        val location: String,
        /** The exact core options, as cli.rs spells them; empty when there are none. */
        val coreArgs: List<String>,
        val exposure: Exposure,
        /** What else it needs to run (a binary, a build feature, a carrier). */
        val requires: String = "",
    ) {
        MASQUE_H3(Support.CORE, "cli.rs:56,121; quic.rs", listOf("--masque", "--h3"), Exposure.UI),
        MASQUE_H2(Support.CORE, "cli.rs:120; masque_h2.rs", listOf("--masque", "--h2"), Exposure.UI),
        WIREGUARD(Support.CORE, "cli.rs:57; wireguard.rs", listOf("--wg"), Exposure.UI),
        WARP_IN_WARP(Support.CORE, "cli.rs:68,76-88; lib.rs:283", listOf("--gool-classic", "--wiw-outer", "--wiw-inner", "--wiw-scan"), Exposure.UI),
        MASQUE_IN_MASQUE(Support.CORE, "cli.rs:69-73,90-98; lib.rs:2009", listOf("--mim", "--mim-outer", "--mim-inner", "--mim-scan"), Exposure.UI),
        WIREGUARD_OVER_MASQUE(Support.CORE, "cli.rs:59-67; lib.rs:271", listOf("--gool", "--gool-peer"), Exposure.UI),

        /** The protocol AmneziaWG (its own server, Jc/Jmin/Jmax/S1/S2/H1-H4 negotiated with that server). */
        AMNEZIA_WG(Support.UNSUPPORTED, "not in aether/src; only AmneziaWG-style junk presets in aethernoize.rs via --noize", emptyList(), Exposure.NONE),

        /** WARP keys and the Cloudflare client API. */
        WARP_REGISTRATION(Support.CORE, "cli.rs:344-356; lib.rs:1095-1230", listOf("--register"), Exposure.UI),
        API_ADDRESS(Support.CORE, "cli.rs:357-363", listOf("--api-address"), Exposure.UI),
        API_SNI(Support.CORE, "cli.rs:364-366", listOf("--api-sni"), Exposure.UI),
        API_HOST(Support.CORE, "cli.rs:367-374", listOf("--api-host"), Exposure.UI),
        FRAGMENT_CLIENT_HELLO(Support.CORE, "cli.rs:131-137; fragment.rs", listOf("--fragment", "--fragment-size", "--fragment-delay"), Exposure.UI),
        ECH(Support.CORE, "cli.rs:154-168", listOf("--ech", "--ech-dns", "--ech-domain"), Exposure.UI),
        TLS_FINGERPRINT(
            Support.CORE, "cli.rs:169-217; enums/AetherOption.kt AetherFingerprint",
            listOf(
                "--tls-ciphers", "--tls13-ciphers", "--tls-groups", "--tls-key-shares", "--tls-sigalgs", "--tls-cert-compression",
                "--tls-alps", "--tls-trust-anchors", "--tls-server-padding", "--disable-grease", "--enable-grease-sigalgs",
                "--enable-ech-grease", "--disable-ocsp-stapling", "--disable-sct", "--disable-session-ticket",
                "--disable-extension-permutation",
            ),
            Exposure.UI_PARTIAL,
        ),
        MASQUE_SNI(Support.CORE, "cli.rs:144-150", listOf("--masque-sni"), Exposure.UI),

        /** Xray side: the freedom outbound (or a named profile) the core dials out through. */
        EXIT_NODE(Support.APP_ONLY, "core/AetherCore.kt:322 AetherExit; core/AetherKeys.kt:34", emptyList(), Exposure.UI),
        FINAL_MASK(Support.APP_ONLY, "core/AetherCore.kt:402 AetherExit.takesFinalMask (Xray finalMask JSON)", emptyList(), Exposure.UI),
        EXIT_NODE_DIAL_MODE(Support.APP_ONLY, "core/AetherCore.kt:324 (Xray dialMode)", emptyList(), Exposure.UI),

        ENDPOINT_SCAN(Support.CORE, "cli.rs:100-111; prober.rs:472-555; wg_prober.rs:50-105", listOf("--scan"), Exposure.UI),
        IP_VERSION(Support.CORE, "cli.rs:48-51; prober.rs:446", listOf("-4", "-6", "--dual", "--ip"), Exposure.UI),
        OBFUSCATION(Support.CORE, "cli.rs:113-117; aethernoize.rs:150; noize.rs:76", listOf("--noize"), Exposure.UI),
        WG_PROFILE_RETRY(Support.CORE, "cli.rs:221", listOf("--no-profile-retry"), Exposure.CUSTOM_COMMAND_ONLY),
        QUICK_RECONNECT(Support.CORE, "cli.rs:46-47; lastconn.rs; lib.rs:1502,1546,2504", listOf("--quick-reconnect", "--no-quick-reconnect"), Exposure.UI_PARTIAL),
        EXIT_COUNTRY_CHECK(Support.CORE, "cli.rs:37-42; exitloc.rs", listOf("--exit-loc", "--exit-loc-secs"), Exposure.UI),

        PSIPHON(Support.CORE, "cli.rs:258-295; psiphon.rs", listOf("--psiphon", "--psiphon-reverse", "--psiphon-only"), Exposure.UI, "psiphon-tunnel-core binary (libpsiphon-tunnel-core.so)"),
        PSIPHON_MODE(Support.CORE, "cli.rs:265-267", listOf("--psiphon-mode"), Exposure.UI, "Psiphon"),
        PSIPHON_EXIT_COUNTRY(Support.CORE, "cli.rs:285-286; psiphon.rs:652,716", listOf("--psiphon-region"), Exposure.UI, "Psiphon"),
        PSIPHON_SERVER_LIST(
            Support.CORE, "cli.rs:291-295; core/PsiphonServerList.kt; vm/AetherEditorRepository.kt:107,133",
            listOf("--psiphon-server-entries", "--psiphon-config"), Exposure.UI_PARTIAL, "Psiphon",
        ),
        TOR(Support.CORE, "cli.rs:223-256,297-309; tor.rs; bridges.rs", listOf("--tor", "--tor-reverse", "--tor-only"), Exposure.UI, "core built with --features tor (compile-aether.sh:124); lyrebird for bridges"),
        ZERO_TRUST(Support.CORE, "cli.rs:311-320; zerotrust.rs", listOf("--team", "--access-id", "--access-secret", "--access-email", "--access-token", "--gateway"), Exposure.CUSTOM_COMMAND_ONLY),
        ROUTING(Support.CORE, "cli.rs:322-336; routing.rs", listOf("--route-block", "--route-direct", "--routes"), Exposure.CUSTOM_COMMAND_ONLY),

        /** A user-set limit on how many candidates the core probes, or on its scan time: the core has neither option. */
        CORE_SCAN_CANDIDATE_LIMIT(Support.UNSUPPORTED, "prober.rs:500-555 fixed per mode (target_successes, overall_deadline)", emptyList(), Exposure.NONE),
        CORE_SCAN_TIMEOUT_OPTION(Support.UNSUPPORTED, "prober.rs:500-555 fixed per mode; app-side 8 min in core/AetherScanner.kt:17", emptyList(), Exposure.NONE),
    }

    fun isSupported(capability: Capability): Boolean = capability.support != Support.UNSUPPORTED

    /**
     * Every option the pinned core takes (cli.rs:570-733), mapped to whether it takes a value. An option not in here
     * makes the core stop with "unknown option" (cli.rs:735).
     */
    val KNOWN_FLAGS: Map<String, Boolean> = buildMap {
        fun value(vararg names: String) = names.forEach { put(it, true) }
        fun flag(vararg names: String) = names.forEach { put(it, false) }
        flag("-v", "--version", "-h", "--help", "help")
        value("--bind", "--http-proxy", "--upstream")
        flag("--tor", "--tor-reverse", "--tor-only")
        value("--tor-bridge")
        flag("--tor-bridges", "--no-tor-bridges")
        value("--tor-bridge-file", "--tor-relays", "--tor-relay-ports", "--tor-pt", "--tor-pt-dir", "--tor-bind", "--tor-http", "--tor-dir")
        flag("--psiphon", "--psiphon-reverse", "--psiphon-only")
        value(
            "--psiphon-config", "--psiphon-bind", "--psiphon-http", "--psiphon-region", "--psiphon-mode", "--psiphon-cdn-ips",
            "--psiphon-cdn-sni", "--psiphon-cdn-sets", "--psiphon-dir", "--psiphon-bin", "--psiphon-server-entries",
        )
        value("--mark", "--exit-loc", "--exit-loc-secs")
        flag("--stats")
        value("--stats-secs")
        flag("--quick-reconnect", "--no-quick-reconnect", "-4", "-6", "--dual")
        value("--ip", "--peer", "--wg-peer")
        value("--wiw-outer", "--gool-outer", "--outer-peer", "--wiw-inner", "--gool-inner", "--inner-peer", "--wiw-peers", "--gool-peers")
        flag("--wiw-scan", "--gool-scan")
        flag("--masque", "--wg", "--wireguard", "--warp", "--gool", "--wiw")
        value("--gool-peer")
        flag("--gool-classic", "--mim", "--masque-in-masque")
        value("--mim-outer", "--mim-inner", "--mim-peers")
        flag("--mim-scan")
        value("--protocol", "--scan")
        flag("--turbo", "--balanced", "--thorough", "--verified", "--stealth", "--ironclad")
        value("--noize")
        flag("--h2", "--http2", "--h3", "--quic", "--no-quic-v2")
        value("--h2-peer", "--masque-sni", "--ech", "--ech-dns", "--ech-domain")
        flag("--no-data-check")
        value("--validate-secs", "--startup-secs", "--reconnect-secs", "--dns")
        flag("--fragment")
        value("--fragment-size", "--fragment-delay", "--keepalive")
        flag("--no-profile-retry")
        value("--config", "--wg-config", "--masque-config", "--register", "--api-address", "--api-sni", "--api-host")
        value("--team", "--organization", "--access-id", "--access-secret", "--access-token", "--access-email")
        flag("--gateway")
        value("--route-block", "--route-direct", "--routes")
        value("--tls-groups", "--tls-key-shares", "--tls-ciphers", "--tls13-ciphers")
        flag("--disable-grease", "--enable-grease-sigalgs")
        value("--tls-sigalgs", "--tls-cert-compression", "--tls-alps", "--tls-trust-anchors", "--tls-server-padding")
        flag("--enable-ech-grease", "--disable-ocsp-stapling", "--disable-sct", "--disable-session-ticket", "--disable-extension-permutation", "--tls-verify")
        value("--perf", "--log-level")
        flag("--verbose")
    }

    /** Options whose value is a credential; never shown or logged as given, see [AetherRedactor]. */
    val SECRET_VALUE_FLAGS: Set<String> = setOf("--access-secret", "--access-token", "--access-id")

    /**
     * The options that bear on a registration run (lib.rs:116 returns into register_identities before any scan): which
     * keys, where the WARP API calls go and how their TLS looks, the carrier they may go through (lib.rs:1154-1176), and
     * the plumbing the app adds (log level, listen address, upstream, config paths).
     */
    val REGISTRATION_FLAGS: Set<String> = setOf(
        "--register", "--api-address", "--api-sni", "--api-host", "--fragment", "--fragment-size", "--fragment-delay",
        "--ech", "--ech-dns", "--ech-domain", "--tor-reverse", "--psiphon-reverse", "--upstream", "--bind", "--log-level",
        "--verbose", "--config", "--wg-config", "--masque-config", "--mark", "--psiphon-mode", "--psiphon-region",
        "--psiphon-server-entries", "--psiphon-config", "--psiphon-bin", "--psiphon-dir", "--psiphon-cdn-ips", "--psiphon-cdn-sni",
        "--psiphon-cdn-sets", "--psiphon-bind", "--tor-bind", "--tor-bridges", "--no-tor-bridges", "--tor-bridge", "--tor-relays",
        "--tor-dir", "--tor-pt", "--tor-pt-dir",
    ) + Capability.TLS_FINGERPRINT.coreArgs

    /** The words --register takes (lib.rs:1100-1135), each with the identity files it writes. */
    val REGISTER_WORDS: Set<String> = setOf(
        "all", "masque", "wg", "wireguard", "warp", "gool", "wg-over-masque", "gool-classic", "wiw", "warp-in-warp", "mim", "masque-in-masque",
    )

    /** The scan modes the core knows by name (prober.rs:481-488); any other word silently means balanced. */
    val SCAN_MODES: Set<String> = setOf("turbo", "balanced", "thorough", "verified", "ironclad")

    /** The obfuscation profiles (cli.rs:114). Not passing --noize is the core's automatic choice. */
    val NOIZE_PROFILES: Set<String> = setOf("off", "light", "firewall", "balanced", "gfw", "aggressive")

    /** The values --ip takes as the app writes them (prober.rs:446). */
    val IP_VALUES: Set<String> = setOf("v4", "v6", "both")

    /** The MASQUE ports a scan probes (prober.rs:364). */
    val MASQUE_PORTS: List<Int> = listOf(443, 500, 1701, 4500, 4443, 8443, 8095)

    /** The protocols the lab may generate profiles for: single-hop only, the multi-hop builder is out of scope. */
    val LAB_PROTOCOLS: List<AetherProtocol> = listOf(AetherProtocol.MASQUE, AetherProtocol.WIREGUARD)

    /** The key kinds the registration page offers (enums/AetherOption.kt AetherKeyKind); all map onto [REGISTER_WORDS]. */
    val KEY_KINDS: List<AetherKeyKind> = AetherKeyKind.entries

    /** Whether [transport] can be used for [protocol] with a Tor/Psiphon carrier around the tunnel (cli.rs:232-237,260-263). */
    fun transportAllowed(protocol: AetherProtocol, transport: AetherTransport?, carriedByTorOrPsiphon: Boolean): Boolean = when {
        !protocol.overMasque -> transport == null && !(carriedByTorOrPsiphon && (protocol == AetherProtocol.WIREGUARD || protocol == AetherProtocol.GOOL))
        carriedByTorOrPsiphon -> transport == AetherTransport.HTTP2
        else -> transport != null
    }

    /** Why [arguments] would not run on the pinned core, or null: an unknown option, or an option without its value. */
    fun problemOf(arguments: List<String>): String? {
        var i = 0
        while (i < arguments.size) {
            val word = arguments[i]
            val takesValue = KNOWN_FLAGS[word] ?: return "unknown option '$word'"
            if (takesValue) {
                if (i + 1 >= arguments.size) return "$word requires a value"
                i++
            }
            i++
        }
        return null
    }
}
