package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * HAMIN SECURITY-01: the central log sanitizer. All secrets below are synthetic test values.
 */
class LogSanitizerTest {

    private val uuid = "a1b2c3d4-e5f6-4711-8899-aabbccddeeff"
    private val token = "TESTTOKEN0123456789abcdef"

    private fun assertHidden(out: String, vararg secrets: String) {
        secrets.forEach { assertFalse(out.contains(it), "\"$it\" leaked in: $out") }
    }

    @Test
    fun subscriptionUrlsKeepOnlySchemeAndHost() {
        val line = "Updating https://panel.example.com:2096/sub/$token?flag=1#Name"
        val out = LogSanitizer.sanitize(line)
        assertEquals("Updating https://panel.example.com:2096/***", out)
        assertHidden(out, token, "flag=1", "Name")
    }

    @Test
    fun urlUserInfoIsMasked() {
        val out = LogSanitizer.sanitize("GET http://admin:S3cretPw@192.168.1.1/x")
        assertEquals("GET http://***@192.168.1.1/***", out)
        assertHidden(out, "admin", "S3cretPw")
    }

    @Test
    fun configLinksKeepOnlyTheirScheme() {
        val links = listOf(
            "vmess://eyJhZGQiOiJleGFtcGxlLmNvbSIsImlkIjoiYTFiMmMzZDQifQ==",
            "vless://$uuid@203.0.113.5:443?security=reality&pbk=PUBKEYTEST&sid=ab12#Node",
            "trojan://TrojanPassTest@example.com:443?sni=example.com#T",
            "ss://YWVzLTI1Ni1nY206dGVzdHBhc3M@198.51.100.2:8388#SS",
            "hysteria2://Hy2PassTest@example.com:443/?obfs=salamander&obfs-password=ObfsTest#H",
            "hy2://Hy2PassTest@example.com:443#H",
            "tuic://$uuid:TuicPassTest@example.com:443#T",
            "wireguard://PrivKeyTestBase64=@example.com:51820#W",
            "socks://dXNlcjpwYXNz@example.com:1080#S",
            "v2rayng://install-sub?url=https%3A%2F%2Fsub.example.com%2F$token",
        )
        links.forEach { link ->
            val out = LogSanitizer.sanitize("Import failed: $link end")
            val scheme = link.substringBefore("://")
            assertEquals("Import failed: $scheme://*** end", out, link)
        }
    }

    @Test
    fun uuidsAreMaskedButInternalIdsStay() {
        val internal = "0f1e2d3c4b5a69788796a5b4c3d2e1f0"
        val out = LogSanitizer.sanitize("user $uuid profile guid=$internal")
        assertHidden(out, uuid)
        assertTrue(out.contains(internal))
    }

    @Test
    fun keyValueSecretsAreMasked() {
        val out = LogSanitizer.sanitize(
            "password=P4ssTest token: $token secret=Sec1 PrivateKey = WgPrivTestKey= psk=PskTest uuid=$uuid auth=AuthTest" // gitleaks:allow (synthetic)
        )
        assertHidden(out, "P4ssTest", token, "Sec1", "WgPrivTestKey", "PskTest", uuid, "AuthTest")
        assertTrue(out.contains("password=***"))
        assertTrue(out.contains("PrivateKey = ***"))
    }

    @Test
    fun jsonSecretsAreMasked() {
        val json = """{"vnext":[{"address":"example.com","port":443,"users":[{"id":"$uuid","encryption":"none"}]}],""" +
            """"password":"JsonPassTest","secretKey":"JsonSecretTest","privateKey":"JsonPrivTest"}"""
        val out = LogSanitizer.sanitize(json)
        assertHidden(out, uuid, "JsonPassTest", "JsonSecretTest", "JsonPrivTest")
        // Diagnostic fields stay.
        assertTrue(out.contains("\"address\":\"example.com\""))
        assertTrue(out.contains("\"port\":443"))
    }

    @Test
    fun authorizationHeadersAreMasked() {
        val out = LogSanitizer.sanitize("Authorization: Basic dXNlcjpwYXNzd29yZA== Proxy-Authorization: Bearer BearerTest")
        assertHidden(out, "dXNlcjpwYXNzd29yZA==", "BearerTest")
        assertTrue(out.contains("Authorization: Basic ***"))
    }

    @Test
    fun pemPrivateKeysAreRemoved() {
        val pem = "key:\n-----BEGIN PRIVATE KEY-----\nMIIBVQIBADANBgkqhkiG9w0BAQEFAASCAT8wTESTKEY\n-----END PRIVATE KEY-----\nafter" // gitleaks:allow (synthetic)
        val out = LogSanitizer.sanitize(pem)
        assertHidden(out, "MIIBVQIBADANBgkqhkiG9w0BAQEFAASCAT8wTESTKEY")
        assertTrue(out.endsWith("after"))
    }

    @Test
    fun diagnosticTextStays() {
        val line = "01-01 10:00:00.000 E/com.hamin.vpn(1234): Failed to connect to sub.example.com/203.0.113.9:443 " +
            "(timeout 15000 ms) java.net.SocketTimeoutException code=504 bypass: on"
        assertEquals(line, LogSanitizer.sanitize(line))
    }

    @Test
    fun sanitizingTwiceChangesNothing() {
        val text = "https://sub.example.com/$token vless://$uuid@example.com:443 password=P4ss " +
            "Authorization: Basic abc $uuid http://u:p@10.0.0.1/"
        val once = LogSanitizer.sanitize(text)
        assertEquals(once, LogSanitizer.sanitize(once))
    }

    @Test
    fun redactUrlHandlesEdgeCases() {
        assertEquals("***", LogSanitizer.redactUrl(null))
        assertEquals("***", LogSanitizer.redactUrl("not a url"))
        assertEquals("https://example.com", LogSanitizer.redactUrl("https://example.com"))
        assertEquals("https://example.com/", LogSanitizer.redactUrl("https://example.com/"))
        assertEquals("https://example.com/***", LogSanitizer.redactUrl("https://example.com?token=$token"))
    }

    @Test
    fun copyAndExportLinesAreSanitizedOneByOne() {
        val lines = listOf("I/tag: fetch https://sub.example.com/$token", "I/tag: ok")
        val out = LogSanitizer.sanitizeLines(lines)
        assertEquals(listOf("I/tag: fetch https://sub.example.com/***", "I/tag: ok"), out)
    }

    @Test
    fun emptyInputGivesEmptyText() {
        assertEquals("", LogSanitizer.sanitize(null))
        assertEquals("", LogSanitizer.sanitize(""))
    }
}
