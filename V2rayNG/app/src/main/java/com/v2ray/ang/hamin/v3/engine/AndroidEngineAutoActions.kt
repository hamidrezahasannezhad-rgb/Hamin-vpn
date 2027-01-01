package com.v2ray.ang.hamin.v3.engine

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.VpnKillSwitchStateStore
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.hamin.v3.auto.AutoActions
import com.v2ray.ang.hamin.v3.auto.AutoCandidate
import com.v2ray.ang.hamin.v3.health.JitterEstimator
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import com.v2ray.ang.hamin.v3.routing.PerAppMode
import com.v2ray.ang.hamin.v3.routing.RoutingPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * Real engine actions for the HAMIN AI single-variable trial. It changes only performance settings through existing
 * storage APIs (selected profile, per-profile Mux, remote DNS, IP version) and restarts the running core with the
 * app's own restart path. It never changes Kill Switch or per-app routing; [preview] returns the unchanged routing
 * policy, so SecureRoutingGuard accepts only those four variables. [measure] uses the real real-ping worker and
 * real tunnel traffic counters.
 */
class AndroidEngineAutoActions(
    context: Context,
    private val profileTokenToGuid: Map<String, String> = emptyMap(),
) : AutoActions {
    private val appContext = context.applicationContext
    private val initialRoute = AndroidVpnEngine.networkKeyNow(appContext)
    private val restoreActions = HashMap<String, () -> Unit>()

    override fun currentPolicy(): RoutingPolicy {
        val perAppEnabled = MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY, false)
        val bypass = MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS, false)
        val packages = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)?.toSet().orEmpty()
        val mode = when {
            !perAppEnabled || packages.isEmpty() -> PerAppMode.OFF
            bypass -> PerAppMode.BYPASS_SELECTED
            else -> PerAppMode.ALLOW_SELECTED
        }
        return RoutingPolicy(
            // Only Android's verified lockdown (Block connections without VPN) is a kill switch. VPN mode or a
            // connected VPN alone is not one, so automation never claims protection the system does not confirm.
            killSwitchEnabled = VpnKillSwitchStateStore.current().killSwitchEnabled,
            perAppMode = mode,
            allowedPackages = if (mode == PerAppMode.ALLOW_SELECTED) packages else emptySet(),
            blockedPackages = if (mode == PerAppMode.BYPASS_SELECTED) packages else emptySet(),
        )
    }

    override fun preview(candidate: AutoCandidate): RoutingPolicy? {
        val supported = when (candidate.variable) {
            TrialVariable.PROFILE -> resolveGuid(candidate.value) != null
            TrialVariable.MUX -> candidate.value == "on" || candidate.value == "off"
            TrialVariable.DNS -> dnsValue(candidate.value) != null
            TrialVariable.IP_VERSION -> candidate.value in IP_VERSIONS
        }
        return if (supported) currentPolicy() else null
    }

    override fun apply(candidate: AutoCandidate): RoutingPolicy? {
        if (initialRoute.isBlank() || AndroidVpnEngine.networkKeyNow(appContext) != initialRoute) return null
        if (preview(candidate) == null) return null
        return try {
            when (candidate.variable) {
                TrialVariable.PROFILE -> {
                    val target = resolveGuid(candidate.value) ?: return null
                    val previous = MmkvManager.getSelectServer()
                    if (target == previous) return null
                    remember(candidate.value) {
                        if (previous != null) MmkvManager.setSelectServer(previous)
                        restart()
                    }
                    MmkvManager.setSelectServer(target)
                    restart()
                }
                TrialVariable.MUX -> {
                    val guid = MmkvManager.getSelectServer() ?: return null
                    val config = MmkvManager.decodeServerConfig(guid) ?: return null
                    val old = config.muxEnabled
                    remember(candidate.value) {
                        MmkvManager.decodeServerConfig(guid)?.let { current ->
                            runCatching { MmkvManager.encodeServerConfig(guid, current.copy(muxEnabled = old)) }
                        }
                        restart()
                    }
                    MmkvManager.encodeServerConfig(guid, config.copy(muxEnabled = candidate.value == "on"))
                    restart()
                }
                TrialVariable.DNS -> {
                    val value = dnsValue(candidate.value) ?: return null
                    val key = AppConfig.PREF_REMOTE_DNS
                    val old = MmkvManager.decodeSettingsString(key)
                    remember(candidate.value) {
                        MmkvManager.encodeSettings(key, old)
                        restart()
                    }
                    MmkvManager.encodeSettings(key, value)
                    restart()
                }
                TrialVariable.IP_VERSION -> {
                    val ipv6 = candidate.value != "ipv4"
                    val prefer = candidate.value == "ipv6"
                    val oldIpv6 = MmkvManager.decodeSettingsBool(AppConfig.PREF_IPV6_ENABLED, AppConfig.DEFAULT_IPV6_ENABLED)
                    val oldPrefer = MmkvManager.decodeSettingsBool(AppConfig.PREF_PREFER_IPV6, false)
                    remember(candidate.value) {
                        MmkvManager.encodeSettings(AppConfig.PREF_IPV6_ENABLED, oldIpv6)
                        MmkvManager.encodeSettings(AppConfig.PREF_PREFER_IPV6, oldPrefer)
                        restart()
                    }
                    MmkvManager.encodeSettings(AppConfig.PREF_IPV6_ENABLED, ipv6)
                    MmkvManager.encodeSettings(AppConfig.PREF_PREFER_IPV6, prefer)
                    restart()
                }
            }
            currentPolicy()
        } catch (e: Exception) {
            null
        }
    }

    override fun rollback(candidate: AutoCandidate) {
        val restore = synchronized(restoreActions) { restoreActions.remove(candidate.value) } ?: return
        runCatching { restore() }
    }

    override fun measure(candidate: AutoCandidate): LabMeasurement = try {
        runBlocking {
            waitForRunning(15_000L)
            delay(1_500L)
            val start = System.currentTimeMillis()
            val startTotals = AndroidVpnEngine.tunnelTotals()
            var success = 0
            var fail = 0
            val latencies = ArrayList<Int>(MEASURE_SAMPLES)
            repeat(MEASURE_SAMPLES) { index ->
                // Real delay through the running core, which now carries the candidate setting.
                val latency = AndroidVpnEngine.measureRunningLatency()
                if (latency != null && latency >= 0) {
                    success += 1
                    latencies.add(latency)
                } else {
                    fail += 1
                }
                if (index < MEASURE_SAMPLES - 1) delay(400L)
            }
            val endTotals = AndroidVpnEngine.tunnelTotals()
            val bytes = (endTotals.first - startTotals.first).coerceAtLeast(0L) +
                (endTotals.second - startTotals.second).coerceAtLeast(0L)
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val verified = RouteEvidence.usableTrial(
                initialRoute, AndroidVpnEngine.networkKeyNow(appContext), success, endTotals.second - startTotals.second,
            )
            LabMeasurement(
                status = if (verified) TrialStatus.VERIFIED else TrialStatus.NOT_DONE,
                successCount = success,
                failCount = fail,
                latencyMillis = if (success > 0) latencies.average().toInt() else null,
                // Null (unknown) with fewer than three delays; LabEngine treats that as neutral.
                jitterMillis = JitterEstimator.estimate(latencies),
                throughputKbps = if (bytes > 0L) ((bytes * 8L) / elapsed).toInt().coerceAtLeast(0) else null,
                outageSeconds = 0,
                errorCode = if (verified) null else "no_data_or_latency",
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LabMeasurement(status = TrialStatus.NOT_DONE, errorCode = "measure_failed")
    }

    /** True when the current profile has Mux on. */
    fun muxOn(): Boolean = runCatching {
        MmkvManager.getSelectServer()?.let { MmkvManager.decodeServerConfig(it)?.muxEnabled } ?: false
    }.getOrDefault(false)

    private fun remember(key: String, restore: () -> Unit) {
        synchronized(restoreActions) {
            if (!restoreActions.containsKey(key)) restoreActions[key] = restore
        }
    }

    private suspend fun waitForRunning(timeoutMillis: Long) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (!AndroidVpnEngine.isRunning() && System.currentTimeMillis() < deadline) {
            delay(250L)
        }
    }

    private fun restart() {
        runCatching { com.v2ray.ang.core.LauncherManager.restartService(appContext) }
    }

    private fun resolveGuid(token: String): String? {
        val mapped = profileTokenToGuid[token]
        if (mapped != null) return mapped
        return if (token.isNotBlank() && token !in RESERVED_TOKENS) token else null
    }

    private fun dnsValue(token: String): String? = when (token) {
        "cloudflare" -> "https://1.1.1.1/dns-query"
        "google" -> "https://8.8.8.8/dns-query"
        "quad9" -> "https://9.9.9.9/dns-query"
        else -> null
    }

    private companion object {
        const val MEASURE_SAMPLES = 3
        val IP_VERSIONS = setOf("ipv4", "ipv6", "dual")
        val RESERVED_TOKENS = setOf("on", "off", "ipv4", "ipv6", "dual", "cloudflare", "google", "quad9", "system")
    }
}
