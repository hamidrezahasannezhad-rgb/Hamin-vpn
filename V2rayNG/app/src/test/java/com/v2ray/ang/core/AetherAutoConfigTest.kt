package com.v2ray.ang.core

import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherPsiphon
import com.v2ray.ang.enums.AetherTor
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HAMIN: the pure part of the Aether auto-configuration. */
class AetherAutoConfigTest {

    private fun base() = ProfileItem.create(EConfigType.AETHER).apply {
        remarks = "My WARP"
        aetherProtocol = AetherProtocol.MASQUE.type
        aetherTransport = AetherTransport.HTTP3.type
        aetherIpVersion = AetherIpVersion.V4.type
        server = "162.159.197.3"
        serverPort = "443"
        aetherMasqueSni = "consumer-masque.cloudflareclient.com"
    }

    private fun attempts(plan: AetherAutoConfig.Plan) = (plan as AetherAutoConfig.Plan.Ready).attempts

    @Test
    fun plansEveryProtocolTransportAndIpVersionOnce() {
        val plan = AetherAutoConfig.plan(
            base(),
            listOf(AetherProtocol.MASQUE, AetherProtocol.WIREGUARD, AetherProtocol.MASQUE),
            listOf(AetherTransport.HTTP3, AetherTransport.HTTP2),
            listOf(AetherIpVersion.V4, AetherIpVersion.V6),
        )
        assertEquals(
            listOf(
                AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP3, AetherIpVersion.V4),
                AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP3, AetherIpVersion.V6),
                AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP2, AetherIpVersion.V4),
                AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP2, AetherIpVersion.V6),
                AetherAutoConfigAttempt(AetherProtocol.WIREGUARD, null, AetherIpVersion.V4),
                AetherAutoConfigAttempt(AetherProtocol.WIREGUARD, null, AetherIpVersion.V6),
            ),
            attempts(plan),
        )
    }

    @Test
    fun aCarrierAroundTheTunnelLeavesOnlyHttp2ForMasque() {
        val carried = base().apply { aetherTor = AetherTor.REVERSE.type }
        val plan = AetherAutoConfig.plan(carried, listOf(AetherProtocol.MASQUE), AetherTransport.entries, listOf(AetherIpVersion.V4))
        assertEquals(listOf(AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP2, AetherIpVersion.V4)), attempts(plan))
    }

    @Test
    fun noTransportGivenKeepsTheBaseOne() {
        val plan = AetherAutoConfig.plan(base().apply { aetherTransport = "h2" }, listOf(AetherProtocol.MASQUE), emptyList(), listOf(AetherIpVersion.DUAL))
        assertEquals(listOf(AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP2, AetherIpVersion.DUAL)), attempts(plan))
    }

    @Test
    fun refusesTwoHopProtocolsEmptyChoicesAndOversizedPlans() {
        val b = base()
        assertEquals(
            AetherAutoConfig.Plan.Refused(AetherAutoConfig.PlanProblem.UNSUPPORTED_PROTOCOL),
            AetherAutoConfig.plan(b, listOf(AetherProtocol.MIM), emptyList(), listOf(AetherIpVersion.V4)),
        )
        assertEquals(
            AetherAutoConfig.Plan.Refused(AetherAutoConfig.PlanProblem.NO_PROTOCOL),
            AetherAutoConfig.plan(b, emptyList(), emptyList(), listOf(AetherIpVersion.V4)),
        )
        assertEquals(
            AetherAutoConfig.Plan.Refused(AetherAutoConfig.PlanProblem.NO_IP_VERSION),
            AetherAutoConfig.plan(b, listOf(AetherProtocol.WIREGUARD), emptyList(), emptyList()),
        )
        assertEquals(
            AetherAutoConfig.Plan.Refused(AetherAutoConfig.PlanProblem.TOO_MANY_ATTEMPTS),
            AetherAutoConfig.plan(b, AetherAutoConfig.SUPPORTED_PROTOCOLS, AetherTransport.entries, AetherIpVersion.entries, maxAttempts = 8),
        )
    }

    @Test
    fun theFullDefaultPlanFitsTheCap() {
        val plan = AetherAutoConfig.plan(base(), AetherAutoConfig.SUPPORTED_PROTOCOLS, AetherTransport.entries, AetherIpVersion.entries)
        assertEquals(9, attempts(plan).size)
        assertTrue(attempts(plan).size <= AetherAutoConfig.MAX_ATTEMPTS)
    }

    @Test
    fun tellsWhichBasesCannotRun() {
        assertNull(AetherAutoConfig.baseProblem(base()))
        assertEquals(AetherAutoConfig.BaseProblem.NOT_AETHER, AetherAutoConfig.baseProblem(ProfileItem.create(EConfigType.VLESS)))
        assertEquals(AetherAutoConfig.BaseProblem.CUSTOM_COMMAND, AetherAutoConfig.baseProblem(base().apply { aetherCommand = "--scan turbo" }))
        assertEquals(AetherAutoConfig.BaseProblem.NO_WARP, AetherAutoConfig.baseProblem(base().apply { aetherTor = AetherTor.ONLY.type }))
        assertEquals(AetherAutoConfig.BaseProblem.NO_WARP, AetherAutoConfig.baseProblem(base().apply { aetherPsiphon = AetherPsiphon.ONLY.type }))
    }

    @Test
    fun theCandidateClearsEndpointsAndLeavesTheBaseAlone() {
        val b = base().apply { aetherWiwOuter = "1.2.3.4:500"; aetherWiwInner = "5.6.7.8:2408" }
        val c = AetherAutoConfig.candidate(b, AetherAutoConfigAttempt(AetherProtocol.WIREGUARD, null, AetherIpVersion.V6))
        assertEquals("wg", c.aetherProtocol)
        assertEquals("v6", c.aetherIpVersion)
        assertEquals("h3", c.aetherTransport)
        assertNull(c.server)
        assertNull(c.serverPort)
        assertNull(c.aetherWiwOuter)
        assertNull(c.aetherWiwInner)
        assertEquals("consumer-masque.cloudflareclient.com", c.aetherMasqueSni)
        // The base is untouched.
        assertEquals("162.159.197.3", b.server)
        assertEquals("masque", b.aetherProtocol)
        assertEquals("1.2.3.4:500", b.aetherWiwOuter)
    }

    @Test
    fun aPinnedResultCarriesTheEndpointAndAnAutoOneDoesNot() {
        val c = AetherAutoConfig.candidate(base(), AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP2, AetherIpVersion.V6))
        val found = AetherScanResult(AetherEndpoint("2606:4700:102::3", 443))
        val pinned = AetherAutoConfig.resultProfile(c, found, pinEndpoint = true, remarks = "r", subscriptionId = "sub", now = 42L)!!
        assertEquals("2606:4700:102::3", pinned.server)
        assertEquals("443", pinned.serverPort)
        assertEquals("r", pinned.remarks)
        assertEquals("sub", pinned.subscriptionId)
        assertEquals(42L, pinned.addedTime)
        assertEquals("h2", pinned.aetherTransport)
        val auto = AetherAutoConfig.resultProfile(c, found, pinEndpoint = false, remarks = "r", subscriptionId = "", now = 0L)!!
        assertNull(auto.server)
        assertNull(auto.serverPort)
    }

    @Test
    fun aResultWithAnInnerHopDoesNotFitASingleHopProfile() {
        val c = AetherAutoConfig.candidate(base(), AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP3, AetherIpVersion.V4))
        val twoHops = AetherScanResult(AetherEndpoint("162.159.198.1", 443), AetherEndpoint("162.159.198.2", 443))
        assertNull(AetherAutoConfig.resultProfile(c, twoHops, pinEndpoint = true, remarks = "r", subscriptionId = "", now = 0L))
    }

    @Test
    fun remarksNeverRepeatAnExistingName() {
        val attempt = AetherAutoConfigAttempt(AetherProtocol.MASQUE, AetherTransport.HTTP3, AetherIpVersion.V4)
        assertEquals("Aether auto MASQUE h3 v4", AetherAutoConfig.uniqueRemarks(attempt, emptySet()))
        assertEquals(
            "Aether auto MASQUE h3 v4 3",
            AetherAutoConfig.uniqueRemarks(attempt, setOf("Aether auto MASQUE h3 v4", "Aether auto MASQUE h3 v4 2")),
        )
        assertEquals(
            "HAMIN WireGuard both",
            AetherAutoConfig.uniqueRemarks(AetherAutoConfigAttempt(AetherProtocol.WIREGUARD, null, AetherIpVersion.DUAL), emptySet(), "HAMIN"),
        )
    }
}
