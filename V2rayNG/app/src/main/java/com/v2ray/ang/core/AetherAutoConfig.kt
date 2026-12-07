package com.v2ray.ang.core

import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherPsiphon
import com.v2ray.ang.enums.AetherTor
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType

/**
 * HAMIN: one combination the Aether auto-configuration tries: a single-hop WARP [protocol], the MASQUE [transport]
 * when the protocol runs over MASQUE (null for WireGuard, which has none), and the [ipVersion] the scan and the
 * session use.
 *
 * Not ported from PattNG: PattNG 2.4.5-P79 (1c24df0e) and 2.4.5-P80 (3b6e3e8c) carry no Aether change. This builds
 * on what PattNG 2.4.4-P78 (79e2b783) already has: the endpoint scan of [AetherScanner] and the profile fields of
 * [ProfileItem]. The core it drives is the pinned aether d58f9d56.
 */
data class AetherAutoConfigAttempt(
    val protocol: AetherProtocol,
    val transport: AetherTransport?,
    val ipVersion: AetherIpVersion,
) {
    /** A short name of the combination, used in the remarks of the profile it gives, such as "MASQUE h2 v4". */
    val label: String
        get() = listOfNotNull(protocolLabel(protocol), transport?.type, ipVersion.type).joinToString(" ")

    private fun protocolLabel(protocol: AetherProtocol): String = when (protocol) {
        AetherProtocol.MASQUE -> "MASQUE"
        AetherProtocol.WIREGUARD -> "WireGuard"
        AetherProtocol.GOOL -> "WARP-in-WARP"
        AetherProtocol.MIM -> "MASQUE-in-MASQUE"
        AetherProtocol.WG_OVER_MASQUE -> "WG-over-MASQUE"
    }
}

/**
 * HAMIN: the pure part of the Aether auto-configuration: which combinations to try, the profile each one scans with,
 * and the profile a successful scan gives. Nothing here touches Android, the core or storage; see
 * [AetherAutoConfigRunner] for the run and [com.v2ray.ang.vm.AetherAutoConfigRepository] for the Android side.
 *
 * Two-hop protocols (WARP-in-WARP, MASQUE-in-MASQUE, WireGuard over MASQUE) are left out on purpose: the multi-hop
 * part of the auto-configuration is deferred, see docs/hamin/AETHER_AUTOCONFIG.md.
 */
object AetherAutoConfig {

    /** The protocols the auto-configuration tries: the single-hop ones. */
    val SUPPORTED_PROTOCOLS: List<AetherProtocol> = listOf(AetherProtocol.MASQUE, AetherProtocol.WIREGUARD)

    /** At most this many combinations in one run: each is a scan of up to [AetherAutoConfigRunner.DEFAULT_ATTEMPT_TIMEOUT_MS]. */
    const val MAX_ATTEMPTS = 12

    /** The prefix of the remarks of the profiles a run saves, so that the user can tell them apart. */
    const val DEFAULT_REMARKS_PREFIX = "Aether auto"

    /** Why a base profile cannot be auto-configured. */
    enum class BaseProblem {
        /** Not an Aether profile. */
        NOT_AETHER,

        /** Its command is written by hand, which runs as written and which a combination cannot change. */
        CUSTOM_COMMAND,

        /** Tor or Psiphon alone, with no WARP tunnel to scan for. */
        NO_WARP,
    }

    /** Why a plan cannot be made. */
    enum class PlanProblem {
        NO_PROTOCOL,
        UNSUPPORTED_PROTOCOL,
        NO_IP_VERSION,
        TOO_MANY_ATTEMPTS,
    }

    sealed interface Plan {
        data class Ready(val attempts: List<AetherAutoConfigAttempt>) : Plan
        data class Refused(val problem: PlanProblem) : Plan
    }

    /** Why [base] cannot be the base of a run, or null when it can. */
    fun baseProblem(base: ProfileItem): BaseProblem? {
        if (base.configType != EConfigType.AETHER) return BaseProblem.NOT_AETHER
        if (!base.aetherCommand.isNullOrBlank()) return BaseProblem.CUSTOM_COMMAND
        val tor = AetherTor.fromString(base.aetherTor)
        val psiphon = AetherPsiphon.fromString(base.aetherPsiphon)
        if (tor == AetherTor.ONLY || psiphon == AetherPsiphon.ONLY) return BaseProblem.NO_WARP
        return null
    }

    /**
     * The combinations to try, in the order given: every protocol of [protocols] with every [ipVersions], and for a
     * protocol over MASQUE every [transports] as well. With Tor or Psiphon around the tunnel of [base] the core runs
     * MASQUE over HTTP/2 whatever the transport says (see [AetherCoreManager.masqueOverHttp2]), so the transports
     * collapse to HTTP/2 alone. Duplicates go; more than [maxAttempts] is refused rather than cut silently.
     */
    fun plan(
        base: ProfileItem,
        protocols: List<AetherProtocol>,
        transports: List<AetherTransport>,
        ipVersions: List<AetherIpVersion>,
        maxAttempts: Int = MAX_ATTEMPTS,
    ): Plan {
        if (protocols.isEmpty()) return Plan.Refused(PlanProblem.NO_PROTOCOL)
        if (protocols.any { it !in SUPPORTED_PROTOCOLS }) return Plan.Refused(PlanProblem.UNSUPPORTED_PROTOCOL)
        if (ipVersions.isEmpty()) return Plan.Refused(PlanProblem.NO_IP_VERSION)
        val carried = AetherTor.fromString(base.aetherTor) == AetherTor.REVERSE ||
            AetherPsiphon.fromString(base.aetherPsiphon) == AetherPsiphon.REVERSE
        val masqueTransports = when {
            carried -> listOf(AetherTransport.HTTP2)
            transports.isEmpty() -> listOf(AetherTransport.fromString(base.aetherTransport))
            else -> transports.distinct()
        }
        val attempts = buildList {
            for (protocol in protocols.distinct()) {
                val protocolTransports: List<AetherTransport?> = if (protocol.overMasque) masqueTransports else listOf(null)
                for (transport in protocolTransports) {
                    for (ipVersion in ipVersions.distinct()) add(AetherAutoConfigAttempt(protocol, transport, ipVersion))
                }
            }
        }
        if (attempts.size > maxAttempts) return Plan.Refused(PlanProblem.TOO_MANY_ATTEMPTS)
        return Plan.Ready(attempts)
    }

    /**
     * The profile [attempt] scans with: a copy of [base] with the attempt's protocol, transport and IP version, and
     * with every endpoint cleared, so that the scan looks afresh. [base] itself is left as it is.
     */
    fun candidate(base: ProfileItem, attempt: AetherAutoConfigAttempt): ProfileItem =
        base.copy(
            server = null,
            serverPort = null,
            aetherProtocol = attempt.protocol.type,
            aetherTransport = attempt.transport?.type ?: base.aetherTransport,
            aetherIpVersion = attempt.ipVersion.type,
            aetherWiwOuter = null,
            aetherWiwInner = null,
            aetherCommand = null,
        )

    /**
     * The profile a successful scan of [candidate] gives, or null when [result] does not fit it: a single-hop protocol
     * names one endpoint and no inner hop, and the endpoint has to be a canonical IP and port, as [AetherEndpoint]
     * reads one.
     *
     * With [pinEndpoint] the found endpoint is written into the profile, which then always dials it, as one saved by
     * the editor after a scan does. Without it the profile keeps no endpoint: the core then tries the gateways it
     * remembers from its last successful connections (aether lastconn, with --quick-reconnect), checks each before
     * use, and scans afresh when none answers, see docs/hamin/AETHER_AUTOCONFIG.md.
     *
     * The profile is new: [remarks] names it, [subscriptionId] is the group it goes in, [now] its time added.
     */
    fun resultProfile(
        candidate: ProfileItem,
        result: AetherScanResult,
        pinEndpoint: Boolean,
        remarks: String,
        subscriptionId: String,
        now: Long,
    ): ProfileItem? {
        val protocol = AetherProtocol.fromString(candidate.aetherProtocol)
        if (protocol.twoHops || result.innerHop != null) return null
        val endpoint = AetherEndpoint.of(result.endpoint.host, result.endpoint.port.toString()) ?: return null
        return candidate.copy(
            subscriptionId = subscriptionId,
            addedTime = now,
            remarks = remarks,
            description = null,
            server = if (pinEndpoint) endpoint.host else null,
            serverPort = if (pinEndpoint) endpoint.port.toString() else null,
        )
    }

    /**
     * Remarks for the profile of [attempt] that no name in [taken] has already: "[prefix] [label]", then with " 2",
     * " 3", ... after it. Existing profiles are never renamed or replaced.
     */
    fun uniqueRemarks(attempt: AetherAutoConfigAttempt, taken: Set<String>, prefix: String = DEFAULT_REMARKS_PREFIX): String {
        val stem = "${prefix.trim()} ${attempt.label}".trim()
        if (stem !in taken) return stem
        var n = 2
        while ("$stem $n" in taken) n++
        return "$stem $n"
    }
}
