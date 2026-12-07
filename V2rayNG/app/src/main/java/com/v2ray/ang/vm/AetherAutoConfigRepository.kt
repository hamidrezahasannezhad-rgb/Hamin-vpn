package com.v2ray.ang.vm

import android.content.Context
import com.v2ray.ang.core.AetherAutoConfigSource
import com.v2ray.ang.core.AetherScanResult
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.fmt.AetherFmt
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * HAMIN: the Android side of the Aether auto-configuration ([com.v2ray.ang.core.AetherAutoConfigRunner]). Every check
 * is the one the Aether editor makes, through [AetherEditorRepository]: whether the core ships, whether a scan would
 * disturb the live session, the scan itself, and [AetherFmt.normalize] with the ports the editor passes. A profile is
 * only ever added, under a new id, as the editor adds one; no existing profile is read for anything but its remarks.
 *
 * NOT COMPILED OR RUN: written against the baseline's APIs without a Gradle build; see docs/hamin/AETHER_AUTOCONFIG.md.
 */
class AetherAutoConfigRepository(private val context: Context) : AetherAutoConfigSource {

    private val editor = AetherEditorRepository(context)

    override suspend fun isCoreAvailable(): Boolean = editor.isCoreAvailable()

    override suspend fun scanDisturbsSession(protocol: AetherProtocol): Boolean =
        editor.activeSession()?.disturbedByScanOf(protocol) == true

    override suspend fun scan(profile: ProfileItem, onOutput: (String) -> Unit): AetherScanResult? = editor.scan(profile, onOutput)

    override suspend fun problemOf(profile: ProfileItem): String? {
        val takenPorts = editor.takenPorts()
        val listenPort = editor.listenPort()
        return withContext(Dispatchers.IO) { AetherFmt.normalize(profile, takenPorts, listenPort)?.name }
    }

    override suspend fun takenRemarks(): Set<String> = withContext(Dispatchers.IO) {
        MmkvManager.decodeAllServerList().mapNotNull { MmkvManager.decodeServerConfig(it)?.remarks }.toSet()
    }

    override suspend fun addProfile(profile: ProfileItem): String = withContext(Dispatchers.IO) {
        profile.description = AngConfigManager.generateDescription(profile)
        // A blank id makes MmkvManager mint a new one, so nothing that exists is replaced.
        MmkvManager.encodeServerConfig("", profile)
    }
}
