package com.v2ray.ang.core.aether

import com.v2ray.ang.core.AetherAutoConfig
import com.v2ray.ang.core.AetherScanResult
import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherIpVersion
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.EConfigType

/**
 * HAMIN Aether Lab: where Aether profiles are kept. Android: MmkvManager (encodeServerConfig with a blank id mints a
 * new one, decodeServerConfig, removeServer), see vm/AetherLabRepository.kt (uncompiled).
 */
interface AetherProfileStore {
    fun get(guid: String): ProfileItem?

    /** Adds [profile] under a NEW id and returns it; never replaces an existing profile. */
    fun add(profile: ProfileItem): String

    /** Replaces the profile [guid] with [profile]; used only for an explicit rename. */
    fun update(guid: String, profile: ProfileItem)

    fun remove(guid: String)

    fun allRemarks(): Set<String>
}

/**
 * HAMIN Aether Lab: profile operations of the lab, on top of [AetherProfileStore]. The rule throughout: a generated
 * or rescanned profile is always a new one; the only operation that changes an existing profile is [rename], and
 * only its remarks; [delete] needs an explicit confirmation.
 */
class AetherProfileRepository(private val store: AetherProfileStore, private val clock: () -> Long = System::currentTimeMillis) {

    /** Whether a profile is pinned (dials a fixed endpoint) or automatic (the core finds one, see lastconn). */
    enum class Mode { PINNED, AUTO }

    sealed interface Result {
        data class Ok(val guid: String) : Result
        data class Invalid(val problem: String) : Result
        object NotFound : Result
        object NeedsConfirmation : Result
        object NameTaken : Result
    }

    companion object {
        /** Why [profile] is not a usable single-hop Aether lab profile, or null. Mirrors the checks the lab relies on. */
        fun problemOf(profile: ProfileItem): String? {
            AetherAutoConfig.baseProblem(profile)?.let { return "base: $it" }
            val protocol = AetherProtocol.fromString(profile.aetherProtocol)
            if (protocol !in AetherCapabilityRegistry.LAB_PROTOCOLS) return "protocol ${protocol.type} is not single-hop"
            if (profile.remarks.isBlank()) return "remarks are blank"
            val hasServer = !profile.server.isNullOrBlank()
            val hasPort = !profile.serverPort.isNullOrBlank()
            if (hasServer != hasPort) return "endpoint needs both address and port, or neither"
            if (hasServer) {
                val endpoint = AetherEndpoint.of(profile.server, profile.serverPort) ?: return "endpoint is not an IP address and port"
                val ip = AetherIpVersion.fromString(profile.aetherIpVersion)
                if (!AetherEndpointScanner.endpointMatches(endpoint, ip)) return "endpoint ${endpoint} does not match IP version ${ip.type}"
            }
            return null
        }

        fun modeOf(profile: ProfileItem): Mode = if (profile.server.isNullOrBlank()) Mode.AUTO else Mode.PINNED
    }

    private fun unique(stem: String): String {
        val taken = store.allRemarks()
        val s = stem.trim()
        if (s !in taken) return s
        var n = 2
        while ("$s $n" in taken) n++
        return "$s $n"
    }

    /**
     * Saves a profile made of [base] and the scan [result] as a NEW profile, pinned or automatic, named [remarks] or a
     * unique variant of it. [base] is never changed.
     */
    fun saveAsNew(base: ProfileItem, result: AetherScanResult, mode: Mode, remarks: String, subscriptionId: String = base.subscriptionId): Result {
        val single = AetherAutoConfig.resultProfile(
            base.copy(),
            result,
            pinEndpoint = mode == Mode.PINNED,
            remarks = unique(remarks),
            subscriptionId = subscriptionId,
            now = clock(),
        ) ?: return Result.Invalid("the scan result does not fit a single-hop profile")
        problemOf(single)?.let { return Result.Invalid(it) }
        return Result.Ok(store.add(single))
    }

    /** Renames [guid]: the only change to an existing profile. Blank or already used names are refused. */
    fun rename(guid: String, newRemarks: String): Result {
        val current = store.get(guid) ?: return Result.NotFound
        val name = newRemarks.trim()
        if (name.isEmpty()) return Result.Invalid("remarks are blank")
        if (name == current.remarks) return Result.Ok(guid)
        if (name in store.allRemarks()) return Result.NameTaken
        store.update(guid, current.copy(remarks = name))
        return Result.Ok(guid)
    }

    /** Copies [guid] into a NEW profile, "<name> copy" made unique; the original is unchanged. */
    fun duplicate(guid: String): Result {
        val current = store.get(guid) ?: return Result.NotFound
        val copy = current.copy(remarks = unique("${current.remarks} copy"), addedTime = clock())
        return Result.Ok(store.add(copy))
    }

    /** Removes [guid], only with [confirmed]; without it nothing happens. */
    fun delete(guid: String, confirmed: Boolean): Result {
        store.get(guid) ?: return Result.NotFound
        if (!confirmed) return Result.NeedsConfirmation
        store.remove(guid)
        return Result.Ok(guid)
    }

    /**
     * Rescans [guid]: scans a candidate of it with [scan] (endpoints cleared, AetherAutoConfig.candidate semantics) and
     * saves the result as a NEW profile in the same [Mode] as the original, named "<name> rescan". The original stays
     * as it is, whatever the scan finds.
     */
    suspend fun rescan(guid: String, scan: suspend (ProfileItem) -> AetherScanResult?): Result {
        val current = store.get(guid) ?: return Result.NotFound
        if (current.configType != EConfigType.AETHER) return Result.Invalid("not an Aether profile")
        val candidate = current.copy(server = null, serverPort = null, aetherWiwOuter = null, aetherWiwInner = null)
        val result = scan(candidate) ?: return Result.Invalid("no endpoint found")
        return saveAsNew(candidate, result, modeOf(current), "${current.remarks} rescan", current.subscriptionId)
    }

    /** What reconnecting [guid] should do, see [AetherEndpointScanner.decideReconnect]. */
    fun reconnect(
        guid: String,
        remembered: AetherEndpointScanner.LastConnection?,
        masqueOverHttp2: Boolean,
        failuresInRow: Int,
        lastRescanAt: Long?,
    ): AetherEndpointScanner.ReconnectAction? {
        val profile = store.get(guid) ?: return null
        val protocol = AetherProtocol.fromString(profile.aetherProtocol)
        return AetherEndpointScanner.decideReconnect(
            AetherEndpointScanner.ReconnectInput(
                pinned = AetherEndpoint.of(profile.server, profile.serverPort),
                protocol = protocol,
                ipVersion = AetherIpVersion.fromString(profile.aetherIpVersion),
                remembered = remembered,
                carrier = AetherEndpointScanner.carrierOf(protocol, masqueOverHttp2),
                failuresInRow = failuresInRow,
                lastRescanAt = lastRescanAt,
                now = clock(),
            ),
        )
    }
}
