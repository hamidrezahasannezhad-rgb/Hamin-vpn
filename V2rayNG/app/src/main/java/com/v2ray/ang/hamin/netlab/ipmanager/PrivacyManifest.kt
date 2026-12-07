package com.v2ray.ang.hamin.netlab.ipmanager

/** One external endpoint a diagnostic may contact, and exactly what it sends. */
data class ExternalEndpoint(val host: String, val purpose: String, val dataSent: String)

data class DiagnosticPrivacy(val diagnostic: String, val endpoints: List<ExternalEndpoint>, val notes: String)

/**
 * Single source of truth for which external endpoints NetLab diagnostics contact. The docs
 * (docs/hamin/NETLAB.md) mirror this; a unit test keeps presets and manifest in sync.
 * All requests go through the tunnel under test, carry no cookies, no account tokens and no
 * device identifiers; only the default HTTP headers of the client library.
 */
object NetLabPrivacyManifest {
    private const val ANON_GET = "Anonymous TLS + HTTP GET (no cookies/credentials); your egress IP is visible to the host as with any connection."

    val BENCHMARK_DEFAULT = DiagnosticPrivacy(
        "benchmark",
        listOf(
            ExternalEndpoint("speed.cloudflare.com", "RTT probes (/__down?bytes=0), download (/__down?bytes=N), upload (/__up)",
                "Egress IP, requested byte counts, upload payload of zero bytes / random filler."),
        ),
        "Default only; the measurement endpoint is configurable. These Cloudflare paths are undocumented and not an " +
            "official public API. Runs only when user-initiated in the foreground.",
    )

    val EGRESS_ECHO_DEFAULT = DiagnosticPrivacy(
        "egress-ip",
        listOf(
            ExternalEndpoint("api.ipify.org", "IPv4 egress echo", "Plain GET; the service sees the egress IP it echoes back."),
            ExternalEndpoint("api6.ipify.org", "IPv6 egress echo", "Plain GET; the service sees the egress IP it echoes back."),
        ),
        "Configurable. No ASN/geo lookup is made unless the user enables a provider.",
    )

    val DNS_LEAK = DiagnosticPrivacy(
        "dns-leak",
        listOf(
            ExternalEndpoint("o-o.myaddr.l.google.com", "TXT whoami: reveals the recursive resolver used", "One DNS query; no payload."),
            ExternalEndpoint("whoami.akamai.net", "A whoami: second resolver echo", "One DNS query; no payload."),
        ),
        "Uses resolver echoes only; no third-party leak-test website is contacted.",
    )

    val SERVICE_COMPATIBILITY = DiagnosticPrivacy(
        "service-compatibility",
        ServiceTarget.PRESETS.map { ExternalEndpoint(it.host, "Reachability of ${it.displayName}", ANON_GET) },
        "User-defined targets add their own host with the same anonymous request.",
    )

    val REPUTATION = DiagnosticPrivacy("ip-reputation", emptyList(), "No provider is shipped. A user-enabled provider adds its host and sends only the egress IP.")

    val ALL = listOf(BENCHMARK_DEFAULT, EGRESS_ECHO_DEFAULT, DNS_LEAK, SERVICE_COMPATIBILITY, REPUTATION)
}
