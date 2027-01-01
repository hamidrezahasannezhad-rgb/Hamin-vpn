package com.v2ray.ang.util

import java.net.IDN
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.Locale

/**
 * HAMIN SECURITY-01: which subscription URLs the app accepts and fetches, decided on the parsed URI and its host,
 * never on a substring of the text. Pure JVM code (no Android classes), so it is unit tested directly.
 *
 * Policy (see docs/hamin/SECURITY_01_REPORT_FA.md):
 *  - `https` with a real host is accepted. HTTPS is the default and the only scheme for any public host.
 *  - `http` is accepted only for a host that is, as written, one of:
 *      - loopback: an IPv4 literal in 127.0.0.0/8, the IPv6 literal `::1` (also IPv4-mapped loopback), or `localhost`;
 *      - a private LAN IPv4 literal (RFC 1918): 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, for a panel on the
 *        user's own network.
 *    No DNS lookup is made to decide: a name is judged as written, so `127.0.0.1.example.com`, `example.com?x=127.0.0.1`
 *    or `http://127.0.0.1@example.com` are public hosts and need HTTPS.
 *  - `http` to any other host is accepted only when the user turned on "allow insecure URL" for that one subscription
 *    ([allowInsecureHttp]); the option already existed and is kept.
 *  - Every other scheme, a URL without a host, or one that does not parse, is rejected.
 *  - Redirects ([checkRedirect]): each hop passes the same rules, HTTPS never goes down to HTTP, a public host never
 *    hands the request to a loopback or private LAN host, and at most [MAX_REDIRECTS] hops are followed.
 */
object SubscriptionUrlPolicy {

    /** The most redirects one subscription download follows. */
    const val MAX_REDIRECTS = 3

    enum class HostKind { LOOPBACK, PRIVATE_LAN, PUBLIC }

    /** A URL split into what the policy needs: lower-case scheme, normalized ASCII host, and its kind. */
    data class ParsedUrl(val scheme: String, val host: String, val port: Int, val kind: HostKind) {
        val secure: Boolean get() = scheme == "https"
    }

    sealed interface Verdict {
        data class Accepted(val url: ParsedUrl) : Verdict
        data class Rejected(val reason: String) : Verdict
    }

    private val RFC1918 = listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")

    /** The URL parsed, or null when it is not an http(s) URL with a host. */
    fun parse(raw: String?): ParsedUrl? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty() || text.any { it.isWhitespace() && it != ' ' } || text.any { it.code < 0x20 }) return null
        val schemeEnd = text.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = text.substring(0, schemeEnd).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null

        // The host may be an internationalized name, which java.net.URI does not take: convert it to ASCII first.
        val rest = text.substring(schemeEnd + 3)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        if (authority.contains('\\')) return null
        val at = authority.lastIndexOf('@')
        val hostPort = authority.substring(at + 1)
        val hostText = if (hostPort.startsWith('[')) {
            hostPort.substringBefore(']') + "]"
        } else {
            hostPort.substringBefore(':')
        }
        if (hostText.isEmpty() || hostText == "[]") return null
        val asciiHost = if (hostText.all { it.code < 128 }) hostText else try {
            IDN.toASCII(hostText, IDN.ALLOW_UNASSIGNED)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val normalized = text.substring(0, schemeEnd + 3) + authority.substring(0, at + 1) + asciiHost +
            hostPort.substring(hostText.length) + rest.substring(authorityEnd)

        val uri = try {
            URI(normalized.replace(" ", "%20").replace("|", "%7C"))
        } catch (_: Exception) {
            return null
        }
        var host = uri.host ?: return null
        if (host.startsWith('[') && host.endsWith(']')) host = host.substring(1, host.length - 1)
        host = host.lowercase(Locale.ROOT).removeSuffix(".")
        if (host.isEmpty()) return null
        return ParsedUrl(scheme, host, uri.port, kindOf(host))
    }

    /** Whether the policy accepts [raw] as a subscription URL; [allowInsecureHttp] is the subscription's own opt-in. */
    fun isAcceptable(raw: String?, allowInsecureHttp: Boolean = false): Boolean =
        evaluate(raw, allowInsecureHttp) is Verdict.Accepted

    fun evaluate(raw: String?, allowInsecureHttp: Boolean = false): Verdict {
        val url = parse(raw) ?: return Verdict.Rejected("not an http(s) URL with a host")
        if (url.secure) return Verdict.Accepted(url)
        return when {
            url.kind != HostKind.PUBLIC -> Verdict.Accepted(url)
            allowInsecureHttp -> Verdict.Accepted(url)
            else -> Verdict.Rejected("http is only allowed for loopback or private LAN hosts")
        }
    }

    /**
     * Whether a download at [from] may follow its redirect to [to], as hop number [hop] (1 for the first redirect).
     * The same rules as the first URL, plus: no HTTPS to HTTP, and no public host handing over to a local one.
     */
    fun checkRedirect(from: String, to: String, hop: Int, allowInsecureHttp: Boolean = false): Verdict {
        if (hop > MAX_REDIRECTS) return Verdict.Rejected("too many redirects")
        val origin = parse(from) ?: return Verdict.Rejected("redirect from an invalid URL")
        val verdict = evaluate(to, allowInsecureHttp)
        if (verdict !is Verdict.Accepted) return verdict
        val target = verdict.url
        if (origin.secure && !target.secure) return Verdict.Rejected("HTTPS to HTTP redirect is not allowed")
        if (origin.kind == HostKind.PUBLIC && target.kind != HostKind.PUBLIC) {
            return Verdict.Rejected("redirect from a public host to a local host is not allowed")
        }
        return verdict
    }

    /** The host of [raw] for display, as the user should see it before confirming (ASCII, lower case); null if none. */
    fun displayHost(raw: String?): String? = parse(raw)?.host

    /** The kind of [host], judged as written, with no DNS lookup. */
    fun kindOf(host: String): HostKind {
        val h = host.lowercase(Locale.ROOT).removeSuffix(".").removePrefix("[").removeSuffix("]")
        if (h == "localhost") return HostKind.LOOPBACK
        parseIpv4(h)?.let { ip ->
            if (ip[0] == 127) return HostKind.LOOPBACK
            if (RFC1918.any { inCidr(ip, it) }) return HostKind.PRIVATE_LAN
            return HostKind.PUBLIC
        }
        if (h.contains(':') && h.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' }) {
            // An IPv6 literal: InetAddress makes no DNS lookup for a literal that contains ':'.
            val address = try {
                InetAddress.getByName(h.substringBefore('%'))
            } catch (_: Exception) {
                null
            }
            if (address != null && address.isLoopbackAddress) return HostKind.LOOPBACK
            if (address != null && address !is Inet6Address) {
                // IPv4-mapped IPv6 (::ffff:a.b.c.d) comes back as IPv4.
                val ip = parseIpv4(address.hostAddress ?: "")
                if (ip != null && RFC1918.any { inCidr(ip, it) }) return HostKind.PRIVATE_LAN
            }
        }
        return HostKind.PUBLIC
    }

    /** Four decimal octets with no leading zeros (so no octal or hex forms), or null. */
    internal fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for ((i, part) in parts.withIndex()) {
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val value = part.toInt()
            if (value > 255) return null
            out[i] = value
        }
        return out
    }

    private fun inCidr(ip: IntArray, cidr: String): Boolean {
        val base = parseIpv4(cidr.substringBefore('/')) ?: return false
        val bits = cidr.substringAfter('/').toInt()
        val a = ip.fold(0L) { acc, b -> (acc shl 8) or b.toLong() }
        val n = base.fold(0L) { acc, b -> (acc shl 8) or b.toLong() }
        val mask = if (bits == 0) 0L else (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        return (a and mask) == (n and mask)
    }
}
