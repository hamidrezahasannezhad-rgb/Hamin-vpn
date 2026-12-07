package com.v2ray.ang.core.aether

import com.v2ray.ang.core.aether.AetherRegistrationManager.Decision
import com.v2ray.ang.core.aether.AetherRegistrationManager.Event
import com.v2ray.ang.core.aether.AetherRegistrationManager.Identity
import com.v2ray.ang.core.aether.AetherRegistrationManager.Outcome
import com.v2ray.ang.enums.AetherFingerprint
import com.v2ray.ang.enums.AetherKeyKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

/** HAMIN Aether Lab: registration arguments, keep/replace, identity files and the core's output, as aether d58f9d56 writes them. */
class AetherRegistrationManagerTest {

    private fun log(message: String) = "[Thu 2026-10-01 1:30 PM (UTC+03:30) INFO  aether] $message"
    private val key32 = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })

    private fun identityFile(masque: Boolean, privateKey: String = key32, multiline: Boolean = true): String {
        val pem = if (multiline) {
            "cert_pem = \"\"\"\n-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n\"\"\"\n" +
                "key_pem = \"\"\"\n-----BEGIN PRIVATE KEY-----\nMIGH\n-----END PRIVATE KEY-----\n\"\"\"\n"
        } else {
            "cert_pem = \"-----BEGIN CERTIFICATE-----\\nMIIB\\n-----END CERTIFICATE-----\\n\"\n" +
                "key_pem = \"-----BEGIN PRIVATE KEY-----\\nMIGH\\n-----END PRIVATE KEY-----\\n\"\n"
        }
        return "device_id = \"d-1\"\naccess_token = \"t-1\"\n" + (if (masque) pem else "cert_pem = \"\"\nkey_pem = \"\"\n") +
            "cert_issued_at = 0\nipv4 = \"172.16.0.2\"\nipv6 = \"2606:4700:110::1\"\nwg_private_key = \"$privateKey\"\nwg_peer_public_key = \"$key32\"\n"
    }

    @Test
    fun theArgumentsOfTheKeysPageAreARegistrationTheCoreRuns() {
        // What AetherKeys.arguments gives for MASQUE keys through a fronted API with fragment and ECH (core/AetherKeys.kt:73-89).
        val args = listOf(
            "--register", "masque", "--api-address", "162.159.137.105", "--api-sni", "www.cloudflare.com", "--api-host", "www.cloudflare.com",
            "--fragment", "--fragment-size", "8-16", "--fragment-delay", "2-10",
            "--ech", "auto", "--ech-dns", "udp://1.1.1.1", "--ech-domain", "cloudflare-ech.com",
        ) + AetherFingerprint.FIREFOX.arguments
        val check = AetherRegistrationManager.checkArguments(args)
        assertTrue(check.ok, check.toString())
        assertEquals(AetherKeyKind.MASQUE, check.kind)
        assertTrue(check.warnings.isEmpty(), check.warnings.toString())
    }

    @Test
    fun badRegistrationsAreRefusedAndIrrelevantOptionsWarned() {
        assertFalse(AetherRegistrationManager.checkArguments(listOf("--api-sni", "x.com")).ok)
        assertEquals(
            listOf("--register takes masque, wg, gool, gool-classic, mim or all, not 'amnezia'"),
            AetherRegistrationManager.checkArguments(listOf("--register", "amnezia")).errors,
        )
        assertFalse(AetherRegistrationManager.checkArguments(listOf("--register", "wg", "--awg-jc", "4")).ok)
        assertFalse(AetherRegistrationManager.checkArguments(listOf("--register", "wg", "--tor-reverse", "--psiphon-reverse")).ok)
        assertFalse(AetherRegistrationManager.checkArguments(listOf("--register", "wg", "--api-host", "--upstream")).ok)
        val scanning = AetherRegistrationManager.checkArguments(listOf("--register", "all", "--scan", "turbo"))
        assertTrue(scanning.ok)
        assertEquals(listOf("--scan has no effect on a registration"), scanning.warnings)
        // The last --register counts, as in the core.
        assertEquals(AetherKeyKind.MIM, AetherRegistrationManager.checkArguments(listOf("--register", "wg", "--register", "masque-in-masque")).kind)
    }

    @Test
    fun nestedKindsRegisterBothHopsInTheCoresOrder() {
        assertEquals(listOf(Identity.WIREGUARD, Identity.WIREGUARD_INNER), AetherRegistrationManager.identitiesOf(AetherKeyKind.GOOL))
        assertEquals(listOf(Identity.MASQUE, Identity.MASQUE_INNER), AetherRegistrationManager.identitiesOf(AetherKeyKind.MIM))
        assertEquals(listOf(Identity.MASQUE, Identity.GOOL), AetherRegistrationManager.identitiesOf(AetherKeyKind.WG_OVER_MASQUE))
        assertEquals(5, AetherRegistrationManager.identitiesOf(AetherKeyKind.ALL).size)
    }

    @Test
    fun validKeysAreKeptUnlessReplacingIsAskedFor() {
        val good = AetherRegistrationManager.checkIdentity(Identity.MASQUE, identityFile(masque = true))
        val inner = AetherRegistrationManager.checkIdentity(Identity.MASQUE_INNER, null)
        assertTrue(good.valid, good.problems.toString())
        assertEquals(Decision.KeepExisting(AetherKeyKind.MASQUE), AetherRegistrationManager.decide(AetherKeyKind.MASQUE, listOf(good), replaceExisting = false))
        assertEquals(
            Decision.Register(AetherKeyKind.MIM, keep = listOf(Identity.MASQUE), replace = listOf(Identity.MASQUE_INNER)),
            AetherRegistrationManager.decide(AetherKeyKind.MIM, listOf(good, inner), replaceExisting = false),
        )
        assertEquals(
            Decision.Register(AetherKeyKind.MASQUE, keep = emptyList(), replace = listOf(Identity.MASQUE)),
            AetherRegistrationManager.decide(AetherKeyKind.MASQUE, listOf(good), replaceExisting = true),
        )
    }

    @Test
    fun aRenewalIsNarrowedToTheMissingKeysOrNotRunSilently() {
        val wgOnlyMissing = Decision.Register(AetherKeyKind.ALL, keep = Identity.entries - Identity.WIREGUARD, replace = listOf(Identity.WIREGUARD))
        assertEquals(AetherKeyKind.WIREGUARD, AetherRegistrationManager.narrowedKind(wgOnlyMissing))
        // Only the inner MASQUE key missing: no kind registers it alone, so nothing runs without an explicit replace.
        val innerOnly = Decision.Register(AetherKeyKind.MIM, keep = listOf(Identity.MASQUE), replace = listOf(Identity.MASQUE_INNER))
        assertEquals(null, AetherRegistrationManager.narrowedKind(innerOnly))
        assertEquals(AetherKeyKind.ALL, AetherRegistrationManager.narrowedKind(Decision.Register(AetherKeyKind.ALL, emptyList(), Identity.entries)))
        assertEquals(listOf("--register", "wg", "--api-sni", "a.com"), AetherRegistrationManager.withKind(listOf("--register", "all", "--api-sni", "a.com"), AetherKeyKind.WIREGUARD))
    }

    @Test
    fun identityFilesAreCheckedAsTheCoreLoadsThem() {
        assertTrue(AetherRegistrationManager.checkIdentity(Identity.WIREGUARD, identityFile(masque = false)).valid)
        assertTrue(AetherRegistrationManager.checkIdentity(Identity.MASQUE, identityFile(masque = true, multiline = false)).valid)
        val shortKey = AetherRegistrationManager.checkIdentity(Identity.WIREGUARD, identityFile(false, privateKey = "AAAA"))
        assertEquals(listOf("wg_private_key is not base64 of 32 bytes"), shortKey.problems)
        val notEnrolled = AetherRegistrationManager.checkIdentity(Identity.MASQUE, identityFile(masque = false))
        assertEquals(listOf("cert_pem missing", "key_pem missing"), notEnrolled.problems)
        assertFalse(AetherRegistrationManager.checkIdentity(Identity.GOOL, "garbage").valid)
        // Problems name fields, never values.
        assertTrue(shortKey.problems.none { "AAAA" in it })
    }

    @Test
    fun aCompleteRegistrationIsReadFromTheCoresLines() {
        val lines = listOf(
            log("Aether v2.4.0"),
            log("[+] loaded existing masque identity from /data/user/0/x/files/aether-renewal/aether-masque.toml"),
            log("[+] masque identity ready: device=m-1 ipv4=172.16.0.2 ipv6=2606:4700:110::2"),
            log("[+] no masque identity found; provisioning dedicated masque account"),
            log("[+] provisioned and saved new masque identity to /data/user/0/x/files/aether-renewal/aether-masque-secondary.toml"),
            log("[+] masque inner identity ready: device=m-2 ipv4=172.16.0.3 ipv6=2606:4700:110::3"),
            log("[+] identities ready: masque, masque inner"),
        )
        val outcome = AetherRegistrationManager.outcome(AetherKeyKind.MIM, lines) as Outcome.Registered
        assertEquals(listOf("m-1", "m-2"), outcome.identities.map { it.deviceId })
        assertEquals(Identity.MASQUE_INNER, outcome.identities[1].identity)
        assertEquals(1, outcome.keptExisting)
        assertEquals(1, outcome.provisioned)
        assertEquals(Event.KeptExisting("gool"), AetherRegistrationManager.parseLine(log("[+] loaded the gool wireguard identity from /x/aether-masque-gool.toml")))
        assertEquals(Event.ThroughCarrier("psiphon"), AetherRegistrationManager.parseLine(log("[+] the identities are registered through psiphon")))
    }

    @Test
    fun incompleteOrFailedRegistrationsFailWithARedactedReason() {
        val partial = listOf(log("[+] wireguard identity ready: device=w-1 ipv4=a ipv6=b"))
        assertTrue(AetherRegistrationManager.outcome(AetherKeyKind.GOOL, partial) is Outcome.Failed)
        val wrongSet = listOf(log("[+] wireguard identity ready: device=w-1 ipv4=a ipv6=b"), log("[+] identities ready: wireguard"))
        assertTrue(AetherRegistrationManager.outcome(AetherKeyKind.GOOL, wrongSet) is Outcome.Failed)
        val error = listOf("Error: Api(\"register: 403 {\\\"token\\\":\\\"leak-me\\\"}\")")
        val failed = AetherRegistrationManager.outcome(AetherKeyKind.WIREGUARD, error) as Outcome.Failed
        assertTrue(failed.reason.startsWith("Api: "), failed.reason)
        assertFalse("leak-me" in failed.reason, failed.reason)
    }
}
