package com.v2ray.ang.hamin.v3.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.RealPingEvent
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.hamin.v3.memory.MemoryQuery
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.memory.NetworkObservation
import com.v2ray.ang.service.RealPingWorkerService
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.util.Calendar
import kotlin.coroutines.resume

/**
 * Real Android VPN engine bridge for the V3 monitor. It reads existing app sources only: the running core and its
 * outbound traffic counters, the real-ping delay test, the tunneled exit-IP request, the selected profile and the
 * current network. It writes only V3 keys under [KEY_PREFIX] and the selected profile on a confirmed failover.
 */
object AndroidVpnEngine {
    private const val KEY_PREFIX = "hamin_v3_"
    const val KEY_MEMORY = KEY_PREFIX + "network_memory"
    const val KEY_HEALTH = KEY_PREFIX + "health_state"
    const val KEY_HEALTH_STAGE = KEY_PREFIX + "health_stage"
    const val KEY_HEALTH_EVIDENCE = KEY_PREFIX + "health_evidence"
    const val KEY_STABILITY = KEY_PREFIX + "stability_score"
    const val KEY_IPLOCK = KEY_PREFIX + "iplock_message"
    const val KEY_FAILOVER = KEY_PREFIX + "failover_decision"
    private const val TRAFFIC_SAMPLES = 4
    private const val TRAFFIC_INTERVAL_MS = 300L

    private data class TrafficWindow(val up: Long, val down: Long, val millis: Long) {
        fun kbps(): Int? {
            val bytes = up + down
            if (bytes <= 0L || millis <= 0L) return null
            return ((bytes * 8L) / millis).toInt().coerceAtLeast(0)
        }
    }

    fun isRunning(): Boolean = runCatching {
        CoreServiceManager.isServiceRunning() || CoreServiceManager.isRunning()
    }.getOrDefault(false)

    /** Real tunnel bytes since the previous read. Counters reset on each read, the same source the speed UI uses. */
    fun queryTunnelBytes(): Pair<Long, Long> {
        if (!runCatching { CoreServiceManager.isRunning() }.getOrDefault(false)) return 0L to 0L
        var up = 0L
        var down = 0L
        runCatching {
            CoreServiceManager.queryAllOutboundTrafficStats().forEach { stat ->
                if (stat.tag != AppConfig.TAG_DIRECT &&
                    stat.tag != AppConfig.TAG_BLOCKED &&
                    stat.tag != AppConfig.TAG_EXIT_NODE
                ) {
                    when (stat.direction) {
                        AppConfig.UPLINK -> up += stat.value
                        AppConfig.DOWNLINK -> down += stat.value
                    }
                }
            }
        }
        return up to down
    }

    /** Real delay test through the existing real-ping worker, bounded by a timeout. Returns null on failure. */
    suspend fun measureLatency(context: Context, guid: String): Int? {
        val appContext = context.applicationContext
        return withTimeoutOrNull(8_000L) {
            suspendCancellableCoroutine<Int?> { cont ->
                var worker: RealPingWorkerService? = null
                try {
                    worker = RealPingWorkerService(appContext, listOf(guid)) { event ->
                        if (cont.isActive) {
                            when (event) {
                                is RealPingEvent.Result -> if (event.guid == guid) {
                                    val delayMs = event.delayMillis
                                    cont.resume(if (delayMs > 0L) delayMs.toInt() else null)
                                    // The answer is in: release the worker's thread pool and native wait now instead of
                                    // leaving it to finish on its own.
                                    runCatching { worker?.cancel() }
                                }
                                is RealPingEvent.Finish -> {
                                    if (cont.isActive) cont.resume(null)
                                    runCatching { worker?.cancel() }
                                }
                                else -> Unit
                            }
                        }
                    }
                    cont.invokeOnCancellation { runCatching { worker?.cancel() } }
                    worker.start()
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    suspend fun sample(context: Context): EngineSample = coroutineScope {
        val guid = runCatching { MmkvManager.getSelectServer() }.getOrNull()
        val config = guid?.let { runCatching { MmkvManager.decodeServerConfig(it) }.getOrNull() }
        val version = config?.configVersion ?: 1
        val networkKey = networkKey(context)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (!isRunning()) {
            return@coroutineScope EngineSample(
                running = false,
                profileId = guid,
                profileVersion = version,
                networkKey = networkKey,
                hourOfDay = hour,
            )
        }

        val latencyDeferred = guid?.let { g -> async { measureLatency(context, g) } }
        val dnsDeferred = async { checkDns() }
        val exitDeferred = async {
            withContext(Dispatchers.IO) {
                runCatching { SpeedtestManager.getRemoteIPInfo() }.getOrNull()
            }
        }
        val trafficDeferred = async { sampleTrafficWindow() }

        val latency = latencyDeferred?.await()
        val dns = dnsDeferred.await()
        val exitInfo = exitDeferred.await()
        val window = trafficDeferred.await()
        var up = window.up
        var down = window.down
        // A real tunneled exit-IP response is also proof of data flow, even when another reader (speed
        // notification) took the shared counter for the same window.
        if (exitInfo != null && !exitInfo.ipAddress.isNullOrBlank() && up + down == 0L) {
            down = 1L
        }
        val success = if (latency != null) 1 else 0
        EngineSample(
            running = true,
            latencyMillis = latency,
            jitterMillis = null,
            successCount = success,
            failCount = 1 - success,
            bytesUp = up,
            bytesDown = down,
            dnsResolved = dns,
            exitIp = exitInfo?.ipAddress,
            exitCountry = exitInfo?.country,
            profileId = guid,
            profileVersion = version,
            networkKey = networkKey,
            hourOfDay = hour,
            throughputKbps = window.kbps(),
        )
    }

    fun loadObservations(): List<NetworkObservation> = V3ObservationStore.decode(
        runCatching { MmkvManager.decodeSettingsString(KEY_MEMORY) }.getOrNull(),
    )

    /** Saves the observation and the latest health, stability, IP Lock and failover result for the app to show. */
    fun persistTick(tick: MonitorTick, nowMillis: Long) {
        runCatching {
            tick.observation?.let { obs ->
                val merged = V3ObservationStore.merge(loadObservations(), obs, nowMillis)
                MmkvManager.encodeSettings(KEY_MEMORY, V3ObservationStore.encode(merged))
            }
            MmkvManager.encodeSettings(KEY_HEALTH, tick.assessment.state.name)
            MmkvManager.encodeSettings(KEY_HEALTH_STAGE, tick.assessment.failedStage.orEmpty())
            MmkvManager.encodeSettings(KEY_HEALTH_EVIDENCE, tick.assessment.evidenceSufficient)
            tick.stability?.let { MmkvManager.encodeSettings(KEY_STABILITY, it.value) }
            tick.ipLock?.let { MmkvManager.encodeSettings(KEY_IPLOCK, it.messageKey) }
            MmkvManager.encodeSettings(KEY_FAILOVER, failoverLabel(tick))
        }.onFailure { LogUtil.e(AppConfig.TAG, "V3Engine: failed to save monitor state", it) }
    }

    private fun failoverLabel(tick: MonitorTick): String = when (val d = tick.failover) {
        is com.v2ray.ang.hamin.v3.failover.FailoverDecision.Healthy -> "healthy"
        is com.v2ray.ang.hamin.v3.failover.FailoverDecision.NotConfirmed -> "not_confirmed"
        is com.v2ray.ang.hamin.v3.failover.FailoverDecision.Wait -> "wait"
        is com.v2ray.ang.hamin.v3.failover.FailoverDecision.Exhausted -> "exhausted"
        is com.v2ray.ang.hamin.v3.failover.FailoverDecision.Switch ->
            if (tick.switchToProfileId != null) "switch" else "switch_pending_${d.nextCandidateIndex}"
    }

    /**
     * Candidate order for failover: the current profile first, then profiles that network memory ranks best for this
     * network and day part, then the rest of the stored profiles.
     */
    fun orderedCandidates(
        currentProfileId: String?,
        networkKey: String,
        hourOfDay: Int,
        nowMillis: Long,
    ): List<String> {
        val all = runCatching { MmkvManager.decodeAllServerList().toList() }.getOrDefault(emptyList())
        val valid = ArrayList<String>()
        val versions = LinkedHashMap<String, Int>()
        for (guid in all) {
            val config = runCatching { MmkvManager.decodeServerConfig(guid) }.getOrNull() ?: continue
            valid.add(guid)
            versions[guid] = config.configVersion
        }
        if (valid.isEmpty()) return listOfNotNull(currentProfileId)
        val ranked = runCatching {
            NetworkMemory.rank(
                loadObservations(),
                MemoryQuery(networkKey, NetworkMemory.dayPart(hourOfDay), versions, nowMillis),
            ).map { it.profileId }
        }.getOrDefault(emptyList())
        val ordered = ArrayList<String>(valid.size + 1)
        currentProfileId?.let { ordered.add(it) }
        for (id in ranked) if (id in valid && id !in ordered) ordered.add(id)
        for (id in valid) if (id !in ordered) ordered.add(id)
        return ordered
    }

    /** Switches the selected profile and restarts the running core, as the app's own restart path does. */
    fun switchProfile(context: Context, targetGuid: String): Boolean {
        if (targetGuid.isBlank()) return false
        return try {
            MmkvManager.setSelectServer(targetGuid)
            LauncherManager.restartService(context.applicationContext)
            true
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "V3Engine: profile switch failed", e)
            false
        }
    }

    private suspend fun checkDns(): Boolean? = withTimeoutOrNull(3_000L) {
        withContext(Dispatchers.IO) {
            runCatching { InetAddress.getByName("cloudflare.com") }.isSuccess
        }
    }

    private suspend fun sampleTrafficWindow(): TrafficWindow {
        val start = System.currentTimeMillis()
        var up = 0L
        var down = 0L
        repeat(TRAFFIC_SAMPLES) {
            val bytes = queryTunnelBytes()
            up += bytes.first
            down += bytes.second
            delay(TRAFFIC_INTERVAL_MS)
        }
        return TrafficWindow(up, down, (System.currentTimeMillis() - start).coerceAtLeast(1L))
    }

    private fun networkKey(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "none"
        val caps = runCatching {
            cm.allNetworks.firstOrNull { network ->
                val c = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }?.let { cm.getNetworkCapabilities(it) }
        }.getOrNull() ?: return "none"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular_other"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "wifi_other"
            else -> "other"
        }
    }
}
