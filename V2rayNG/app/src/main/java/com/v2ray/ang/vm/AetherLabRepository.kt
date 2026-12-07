package com.v2ray.ang.vm

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import com.v2ray.ang.core.AetherDelayTester
import com.v2ray.ang.core.AetherIdentityManager
import com.v2ray.ang.core.AetherKeys
import com.v2ray.ang.core.aether.AetherEndpointScanner
import com.v2ray.ang.core.aether.AetherLiveCheck
import com.v2ray.ang.core.aether.AetherLiveVerifier
import com.v2ray.ang.core.aether.AetherProfileStore
import com.v2ray.ang.core.aether.AetherRedactor
import com.v2ray.ang.core.aether.AetherRegistrationManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherKeyKind
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address

/**
 * HAMIN Aether Lab: the Android side of the lab's pure modules (core/aether).
 *
 * NOT COMPILED OR RUN: written against the baseline's APIs (MmkvManager, AetherDelayTester.measure,
 * AetherIdentityManager.renew/workDir, AetherKeys.runArguments, AetherKeysRepository) without a Gradle build or a
 * device; see docs/hamin/AETHER_AUTOCONFIG.md. Storage stays what the app already uses: profiles in MMKV (unencrypted,
 * as every other profile), WARP keys as files in the app's private files dir (core/AetherIdentityManager.kt). No new
 * storage, no Keystore, no dependency.
 */
class AetherLabRepository(private val context: Context) : AetherProfileStore, AetherLiveVerifier {

    // ------------------------------------------------------------ profiles (MMKV, as AetherAutoConfigRepository)

    override fun get(guid: String): ProfileItem? = MmkvManager.decodeServerConfig(guid)

    override fun add(profile: ProfileItem): String {
        profile.description = AngConfigManager.generateDescription(profile)
        // A blank id makes MmkvManager mint a new one, so nothing that exists is replaced.
        return MmkvManager.encodeServerConfig("", profile)
    }

    override fun update(guid: String, profile: ProfileItem) {
        require(guid.isNotBlank()) { "update needs an existing id" }
        MmkvManager.encodeServerConfig(guid, profile)
    }

    override fun remove(guid: String) = MmkvManager.removeServer(guid)

    override fun allRemarks(): Set<String> =
        MmkvManager.decodeAllServerList().mapNotNull { MmkvManager.decodeServerConfig(it)?.remarks }.toSet()

    // ------------------------------------------------------------ live check (AetherDelayTester)

    /**
     * One AetherDelayTester.measure of [profile] through a test tunnel, against the app's delay-test URL. Its answer
     * cannot tell "no tunnel" from "tunnel without internet" (both are -1), so CONNECTED is only claimed together with
     * an answered request; UNTESTED (beside a live Aether session, which holds the core's port) is reported as skipped.
     */
    override suspend fun check(profile: ProfileItem): AetherLiveCheck {
        val delay = AetherDelayTester.measure(context, LAB_CHECK_GUID, profile, SettingsManager.getDelayTestUrl())
        return when {
            delay == AetherDelayTester.UNTESTED -> AetherLiveCheck(false, false, detail = "not checked beside the live Aether session", skipped = true)
            delay > 0 -> AetherLiveCheck(connected = true, internetVerified = true, latencyMs = delay)
            else -> AetherLiveCheck(connected = false, internetVerified = false, detail = "no answer through the tunnel")
        }
    }

    // ------------------------------------------------------------ registration

    sealed interface RegisterResult {
        object Kept : RegisterResult
        data class Done(val outcome: AetherRegistrationManager.Outcome) : RegisterResult
        data class Refused(val reason: String) : RegisterResult
    }

    /**
     * Registers WARP keys of [kind] with the WARP keys page's own settings, keeping every valid key unless
     * [replaceExisting]. A run that would replace a valid key it was not asked to is refused, never run.
     */
    suspend fun register(kind: AetherKeyKind, replaceExisting: Boolean, onOutput: (String) -> Unit): RegisterResult {
        val settings = AetherKeysRepository(context).loadSettings()
        val current = withContext(Dispatchers.IO) {
            val dir = AetherIdentityManager.workDir(context)
            AetherIdentityManager.settle(context)
            AetherRegistrationManager.Identity.entries.map { id ->
                AetherRegistrationManager.checkIdentity(id, File(dir, id.file).takeIf { it.isFile }?.readText())
            }
        }
        val decision = AetherRegistrationManager.decide(kind, current, replaceExisting)
        if (decision is AetherRegistrationManager.Decision.KeepExisting) return RegisterResult.Kept
        decision as AetherRegistrationManager.Decision.Register
        val runKind = AetherRegistrationManager.narrowedKind(decision)
            ?: return RegisterResult.Refused("valid keys would be replaced: ${decision.keep.map { it.file }}; ask to replace them")
        val arguments = AetherRegistrationManager.withKind(AetherKeys.runArguments(settings), runKind)
        val check = AetherRegistrationManager.checkArguments(arguments)
        if (!check.ok) return RegisterResult.Refused(check.errors.joinToString("; "))
        val lines = mutableListOf<String>()
        AetherIdentityManager.renew(context, runKind, arguments, settings.exit) { line ->
            val safe = AetherRedactor.redact(line)!!
            synchronized(lines) { lines += safe }
            onOutput(safe)
        }
        return RegisterResult.Done(AetherRegistrationManager.outcome(runKind, synchronized(lines) { lines.toList() }))
    }

    // ------------------------------------------------------------ endpoints

    /** The core's remembered gateways for [protocol] (lastconn.rs), or null. */
    suspend fun lastConnection(protocol: AetherProtocol): AetherEndpointScanner.LastConnection? = withContext(Dispatchers.IO) {
        val name = AetherEndpointScanner.lastConnectionFile(protocol) ?: return@withContext null
        File(AetherIdentityManager.workDir(context), name).takeIf { it.isFile }?.readText()?.let(AetherEndpointScanner::parseLastConnection)
    }

    /** Whether the active network has IPv4 and IPv6 addresses and routes, for AetherEndpointScanner.chooseIpVersion. */
    fun network(): AetherEndpointScanner.Network {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val props: LinkProperties = cm?.let { c -> c.activeNetwork?.let { c.getLinkProperties(it) } } ?: return AetherEndpointScanner.Network(false, false)
        val v4 = props.linkAddresses.any { it.address is Inet4Address } && props.routes.any { it.isDefaultRoute && it.destination.address is Inet4Address }
        val v6 = props.linkAddresses.any { it.address is Inet6Address && !it.address.isLinkLocalAddress } &&
            props.routes.any { it.isDefaultRoute && it.destination.address is Inet6Address }
        return AetherEndpointScanner.Network(v4, v6)
    }

    private companion object {
        /** Not a stored profile: a live check of a candidate is never "the active server". */
        const val LAB_CHECK_GUID = "aether-lab-check"
    }
}
