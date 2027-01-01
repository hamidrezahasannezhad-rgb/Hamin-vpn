package com.v2ray.ang.util

import com.v2ray.ang.util.SubscriptionUrlPolicy.HostKind
import com.v2ray.ang.util.SubscriptionUrlPolicy.Verdict
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * HAMIN SECURITY-01: the subscription URL policy. Synthetic addresses only (example.com/.invalid and documentation
 * ranges); nothing here opens a connection or makes a DNS lookup.
 */
class SubscriptionUrlPolicyTest {

    @Test
    fun httpsToAPublicHostIsAccepted() {
        listOf(
            "https://sub.example.com/api/v1/client/subscribe?token=TEST-TOKEN",
            "HTTPS://Sub.Example.COM:8443/path#My%20Sub",
            "https://user:pass@sub.example.com/s",
            "https://198.51.100.7/s",
            "https://[2001:db8::1]:443/s",
            "https://sub.example.com/a b|c",
            "https://例子.example/sub",
        ).forEach { assertTrue(SubscriptionUrlPolicy.isAcceptable(it), it) }
    }

    @Test
    fun httpToAPublicHostIsRejectedByDefault() {
        listOf(
            "http://sub.example.com/s",
            "http://198.51.100.7/s",
            "http://[2001:db8::1]/s",
        ).forEach { assertFalse(SubscriptionUrlPolicy.isAcceptable(it), it) }
    }

    @Test
    fun theOldLoopbackSubstringTricksAreRejected() {
        // Each of these contains "127.0.0.1" and was accepted by the old substring check.
        listOf(
            "http://example.com/?x=127.0.0.1",
            "http://example.com/127.0.0.1/sub",
            "http://127.0.0.1.example.com/sub",
            "http://127.0.0.1@example.com/sub",
            "http://example.com#127.0.0.1",
            "http://evil127.0.0.1x.example/sub",
        ).forEach { assertFalse(SubscriptionUrlPolicy.isAcceptable(it), it) }
    }

    @Test
    fun httpToARealLoopbackHostIsAccepted() {
        listOf(
            "http://127.0.0.1:10808/sub",
            "http://127.1.2.3/sub",
            "http://localhost:8080/sub",
            "http://LOCALHOST./sub",
            "http://[::1]:2096/sub",
            "http://[::ffff:127.0.0.1]/sub",
        ).forEach {
            assertTrue(SubscriptionUrlPolicy.isAcceptable(it), it)
            assertEquals(HostKind.LOOPBACK, SubscriptionUrlPolicy.parse(it)?.kind, it)
        }
    }

    @Test
    fun httpToAPrivateLanLiteralIsAccepted() {
        listOf("http://10.0.0.5/s", "http://172.16.0.1:2053/s", "http://172.31.255.254/s", "http://192.168.1.10/s")
            .forEach {
                assertTrue(SubscriptionUrlPolicy.isAcceptable(it), it)
                assertEquals(HostKind.PRIVATE_LAN, SubscriptionUrlPolicy.parse(it)?.kind, it)
            }
    }

    @Test
    fun addressesOutsideTheLocalPolicyNeedHttps() {
        listOf(
            "http://172.32.0.1/s",        // just outside 172.16.0.0/12
            "http://169.254.1.1/s",       // link-local is not in the policy
            "http://0.0.0.0/s",
            "http://224.0.0.1/s",
            "http://0177.0.0.1/s",        // octal form: not taken as an address
            "http://2130706433/s",        // integer form
            "http://127.0.0.01/s",        // leading zero
            "http://sub.localhost/s",
        ).forEach { assertFalse(SubscriptionUrlPolicy.isAcceptable(it), it) }
    }

    @Test
    fun theSubscriptionsOwnInsecureOptInStillAllowsHttp() {
        assertTrue(SubscriptionUrlPolicy.isAcceptable("http://sub.example.com/s", allowInsecureHttp = true))
    }

    @Test
    fun otherSchemesAndBrokenUrlsAreRejected() {
        listOf(
            null, "", "   ", "sub.example.com/s", "ftp://example.com/s", "file:///sdcard/sub.txt",
            "javascript:alert(1)", "https://", "https:///path", "https://:443/s", "vless://id@example.com:443",
            "https://example.com\\@127.0.0.1/", "https://exa\nmple.com/", "https://[]/s",
        ).forEach { assertFalse(SubscriptionUrlPolicy.isAcceptable(it), it.toString()) }
    }

    @Test
    fun theDisplayedHostIsTheRealHost() {
        assertEquals("sub.example.com", SubscriptionUrlPolicy.displayHost("https://user:pw@Sub.Example.com:8443/x?y=z"))
        assertEquals("example.com", SubscriptionUrlPolicy.displayHost("https://127.0.0.1@example.com/s"))
        assertEquals("::1", SubscriptionUrlPolicy.displayHost("http://[::1]:80/"))
        assertEquals("xn--fsqu00a.example", SubscriptionUrlPolicy.displayHost("https://例子.example/sub"))
        assertNull(SubscriptionUrlPolicy.displayHost("not a url"))
    }

    @Test
    fun redirectsFollowTheSameRules() {
        val from = "https://sub.example.com/s"
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, "https://cdn.example.net/s2", 1) is Verdict.Accepted)
        // HTTPS never goes down to HTTP, even to a host http would be allowed for.
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, "http://cdn.example.net/s2", 1) is Verdict.Rejected)
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, "http://127.0.0.1/s2", 1) is Verdict.Rejected)
        // A public host may not hand the request to a local one, over HTTPS either.
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, "https://127.0.0.1/admin", 1) is Verdict.Rejected)
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, "https://192.168.1.1/admin", 1) is Verdict.Rejected)
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, "https://localhost/admin", 1) is Verdict.Rejected)
        // Other schemes are refused.
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, "file:///etc/hosts", 1) is Verdict.Rejected)
        // A local panel may redirect within the local policy.
        assertTrue(SubscriptionUrlPolicy.checkRedirect("http://127.0.0.1:2096/s", "http://127.0.0.1:2096/s2", 1) is Verdict.Accepted)
        // An http origin the user allowed may redirect to https.
        assertTrue(SubscriptionUrlPolicy.checkRedirect("http://sub.example.com/s", "https://sub.example.com/s", 1, true) is Verdict.Accepted)
    }

    @Test
    fun redirectCountIsLimited() {
        val from = "https://sub.example.com/s"
        val to = "https://sub.example.com/next"
        for (hop in 1..SubscriptionUrlPolicy.MAX_REDIRECTS) {
            assertTrue(SubscriptionUrlPolicy.checkRedirect(from, to, hop) is Verdict.Accepted, "hop $hop")
        }
        assertTrue(SubscriptionUrlPolicy.checkRedirect(from, to, SubscriptionUrlPolicy.MAX_REDIRECTS + 1) is Verdict.Rejected)
    }

    @Test
    fun ipv4ParsingIsStrict() {
        assertEquals(listOf(192, 0, 2, 1), SubscriptionUrlPolicy.parseIpv4("192.0.2.1")?.toList())
        listOf("256.0.0.1", "1.2.3", "1.2.3.4.5", "01.2.3.4", "0x7f.0.0.1", "a.b.c.d", "").forEach {
            assertNull(SubscriptionUrlPolicy.parseIpv4(it), it)
        }
    }
}
