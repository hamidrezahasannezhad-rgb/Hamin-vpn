package com.v2ray.ang.core.aether

import com.v2ray.ang.core.aether.AetherCapabilityRegistry.Capability
import com.v2ray.ang.enums.AetherFingerprint
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherKeyKind
import com.v2ray.ang.enums.AetherObfuscation
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherScanMode
import com.v2ray.ang.enums.AetherTransport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HAMIN Aether Lab: the registry against the app's own option enums and the pinned core's option list. */
class AetherCapabilityRegistryTest {

    @Test
    fun everyFingerprintOptionTheAppSendsIsKnownToTheCore() {
        for (fp in AetherFingerprint.entries) {
            assertNull(AetherCapabilityRegistry.problemOf(fp.arguments), fp.type)
            fp.arguments.filter { it.startsWith("--") }.forEach { assertTrue(it in AetherCapabilityRegistry.REGISTRATION_FLAGS, it) }
        }
    }

    @Test
    fun theAppsEnumsOnlyNameValuesTheCoreTakes() {
        AetherKeyKind.entries.forEach { assertTrue(it.register in AetherCapabilityRegistry.REGISTER_WORDS, it.register) }
        AetherScanMode.entries.forEach { assertTrue(it.type in AetherCapabilityRegistry.SCAN_MODES, it.type) }
        AetherObfuscation.entries.filter { it != AetherObfuscation.AUTO }.forEach { assertTrue(it.type in AetherCapabilityRegistry.NOIZE_PROFILES, it.type) }
        AetherIpVersion.entries.forEach { assertTrue(it.type in AetherCapabilityRegistry.IP_VALUES, it.type) }
        AetherProtocol.entries.forEach { assertTrue(it.core in setOf("masque", "wg", "gool", "mim"), it.core) }
    }

    @Test
    fun unsupportedCapabilitiesAreNeverOffered() {
        assertFalse(AetherCapabilityRegistry.isSupported(Capability.AMNEZIA_WG))
        assertFalse(AetherCapabilityRegistry.isSupported(Capability.CORE_SCAN_CANDIDATE_LIMIT))
        assertFalse(AetherCapabilityRegistry.isSupported(Capability.CORE_SCAN_TIMEOUT_OPTION))
        assertTrue(AetherCapabilityRegistry.isSupported(Capability.MASQUE_H3))
        assertEquals(AetherCapabilityRegistry.Support.APP_ONLY, Capability.FINAL_MASK.support)
        assertTrue(Capability.entries.filter { it.support == AetherCapabilityRegistry.Support.UNSUPPORTED }.all { it.coreArgs.isEmpty() })
        Capability.entries.flatMap { it.coreArgs }.forEach { assertTrue(it in AetherCapabilityRegistry.KNOWN_FLAGS, it) }
    }

    @Test
    fun unknownOptionsAndMissingValuesAreCaught() {
        assertEquals("unknown option '--amnezia'", AetherCapabilityRegistry.problemOf(listOf("--masque", "--amnezia")))
        assertEquals("--scan requires a value", AetherCapabilityRegistry.problemOf(listOf("--scan")))
        assertNull(AetherCapabilityRegistry.problemOf(listOf("--protocol", "masque", "--scan", "balanced", "--ip", "v6", "--h2", "--no-quick-reconnect")))
    }

    @Test
    fun masqueAndWireguardTransportCombinations() {
        assertTrue(AetherCapabilityRegistry.transportAllowed(AetherProtocol.MASQUE, AetherTransport.HTTP3, false))
        assertTrue(AetherCapabilityRegistry.transportAllowed(AetherProtocol.MASQUE, AetherTransport.HTTP2, false))
        assertFalse(AetherCapabilityRegistry.transportAllowed(AetherProtocol.MASQUE, AetherTransport.HTTP3, true))
        assertTrue(AetherCapabilityRegistry.transportAllowed(AetherProtocol.MASQUE, AetherTransport.HTTP2, true))
        assertTrue(AetherCapabilityRegistry.transportAllowed(AetherProtocol.WIREGUARD, null, false))
        assertFalse(AetherCapabilityRegistry.transportAllowed(AetherProtocol.WIREGUARD, AetherTransport.HTTP2, false))
        // Tor/Psiphon around the tunnel refuse --wg and --gool-classic (cli.rs:236,262).
        assertFalse(AetherCapabilityRegistry.transportAllowed(AetherProtocol.WIREGUARD, null, true))
        assertFalse(AetherCapabilityRegistry.transportAllowed(AetherProtocol.GOOL, null, true))
        assertTrue(AetherCapabilityRegistry.transportAllowed(AetherProtocol.WG_OVER_MASQUE, AetherTransport.HTTP2, true))
    }
}
