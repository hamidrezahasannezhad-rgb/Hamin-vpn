package com.v2ray.ang.core.aether

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HAMIN Aether Lab: no private key or token leaves through a log or an error. */
class AetherRedactorTest {

    private val key = "aGVsbG8taGVsbG8taGVsbG8taGVsbG8taGVsbG8hIQ=="

    @Test
    fun identityFileSecretsAreMaskedAndPublicFieldsKept() {
        val toml = """
            device_id = "dev-123"
            access_token = "tok-secret-1"
            wg_private_key = "$key"
            wg_peer_public_key = "bmBwdWJsaWM="
            key_pem = ""${'"'}
            -----BEGIN PRIVATE KEY-----
            MIGHAgEAMBMGByqGSM49
            -----END PRIVATE KEY-----
            ""${'"'}
            ipv4 = "172.16.0.2"
        """.trimIndent()
        val out = AetherRedactor.redact(toml)!!
        assertFalse("tok-secret-1" in out)
        assertFalse(key in out)
        assertFalse("MIGHAgEAMBMGByqGSM49" in out)
        assertTrue("dev-123" in out)
        assertTrue("172.16.0.2" in out)
        assertTrue("bmBwdWJsaWM=" in out)
    }

    @Test
    fun apiAnswersHeadersAndCredentialOptionsAreMasked() {
        val json = """api: register: 400 {"id":"d1","token":"abc.def","config":{"private_key":"$key"}}"""
        val out = AetherRedactor.redact(json)!!
        assertFalse("abc.def" in out)
        assertFalse(key in out)
        assertTrue("\"id\":\"d1\"" in out)
        assertEquals("Authorization: Bearer <redacted>", AetherRedactor.redact("Authorization: Bearer eyJhbGciOi.x.y"))
        assertEquals("aether --team acme --access-secret <redacted>", AetherRedactor.redact("aether --team acme --access-secret s3cr3t"))
        assertEquals(listOf("--access-token", "<redacted>", "--team", "acme"), AetherRedactor.redactArguments(listOf("--access-token", "jwt.jwt.jwt", "--team", "acme")))
    }

    @Test
    fun redactionIsStableAndLeavesPlainTextAlone() {
        val line = "[+] selected MASQUE gateway 162.159.197.3:443 (rtt 84ms)"
        assertEquals(line, AetherRedactor.redact(line))
        val once = AetherRedactor.redact("access_token = \"x\"")!!
        assertEquals(once, AetherRedactor.redact(once))
        assertFalse(AetherRedactor.looksSecret(once))
        assertTrue(AetherRedactor.looksSecret("wg_private_key = \"$key\""))
    }
}
