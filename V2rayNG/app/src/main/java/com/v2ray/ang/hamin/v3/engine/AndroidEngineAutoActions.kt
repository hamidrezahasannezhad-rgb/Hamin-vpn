package com.v2ray.ang.hamin.v3.engine

import android.content.Context
import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.hamin.v3.auto.AutoActions
import com.v2ray.ang.hamin.v3.auto.AutoCandidate
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.TrialStatus
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import com.v2ray.ang.hamin.v3.routing.ChangeKind
import com.v2ray.ang.hamin.v3.routing.GuardResult
import com.v2ray.ang.hamin.v3.routing.PerAppMode
import com.v2ray.ang.hamin.v3.routing.SecureRoutingGuard
import com.v2ray.ang.hamin.v3.routing.RoutingPolicy
import com.v2ray.ang.util.LogUtil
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

    private var previousRun: CoreServiceManager.RunningProfile? = null
    private var expected = MmkvManager.getSelectServer()
    private val initialPolicy = currentPolicy()

    override fun currentPolicy(): RoutingPolicy = readRoutingPolicy().copy(
        lockdown = CoreServiceManager.lockdownEnabled(),
    )

    internal companion object {
        private const val MEASURE_SAMPLES = 3
        private val IP_VERSIONS = setOf("ipv4", "ipv6", "dual")
        private val RESERVED_TOKENS = setOf("on", "off", "ipv4", "ipv6", "dual", "cloudflare", "google", "quad9", "system")

        fun readRoutingPolicy(): RoutingPolicy {
            val perAppEnabled = MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY, false)
            val bypass = MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS, false)
            val packages = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)?.toSet().orEmpty()
            val mode = when {
                !perAppEnabled || packages.isEmpty() -> PerAppMode.OFF
                bypass -> PerAppMode.BYPASS_SELECTED
                else -> PerAppMode.ALLOW_SELECTED
            }
            return RoutingPolicy(
                // Preserve VPN mode even when Android's system lockdown setting is unavailable to the app.
                killSwitchEnabled = SettingsManager.isVpnMode(),
                rootMode = SettingsManager.isRootMode(),
                routeOnly = MmkvManager.decodeSettingsBool(AppConfig.PREF_ROUTE_ONLY_ENABLED, false),
                routingRules = MmkvManager.decodeSettingsString(AppConfig.PREF_ROUTING_RULESET),
                domainStrategy = MmkvManager.decodeSettingsString(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY),
                bypassLan = MmkvManager.decodeSettingsString(AppConfig.PREF_VPN_BYPASS_LAN),
                perAppMode = mode,
                allowedPackages = if (mode == PerAppMode.ALLOW_SELECTED) packages else emptySet(),
                blockedPackages = if (mode == PerAppMode.BYPASS_SELECTED) packages else emptySet(),
            )
        }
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
        if (expected == null || MmkvManager.getSelectServer() != expected || currentPolicy() != initialPolicy) return null
        if (preview(candidate) == null) return null
        return try {
            when (candidate.variable) {
                TrialVariable.PROFILE -> {
                    val target = resolveGuid(candidate.value) ?: return null
                    val previous = expected ?: return null
                    if (target == previous || !MmkvManager.selectIfCurrent(previous, target)) return null
                    expected = target
                    remember(candidate.value) {
                        if (SecureRoutingGuard.validate(initialPolicy, currentPolicy(), ChangeKind.PROFILE) == GuardResult.Allowed &&
                            MmkvManager.selectIfCurrent(target, previous)
                        ) {
                            expected = previous
                            restart()
                        }
                    }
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
            LogUtil.e(AppConfig.TAG, "V3 optimizer apply failed for $expected", e)
            null
        }
    }

    override fun rollback(candidate: AutoCandidate) {
        val restore = synchronized(restoreActions) { restoreActions.remove(candidate.value) } ?: return
        runCatching { restore() }.onFailure { LogUtil.e(AppConfig.TAG, "V3 rollback failed for $expected", it) }
    }

    override fun measure(candidate: AutoCandidate): LabMeasurement = try {
        runBlocking {
            val waiting = SystemClock.elapsedRealtime()
            val run = waitForRunning(15_000L) ?: return@runBlocking LabMeasurement(
                status = TrialStatus.NOT_DONE, errorCode = "start_timeout",
                outageSeconds = TransferWindow.seconds(SystemClock.elapsedRealtime() - waiting),
            )
            val startup = if (previousRun == null) 0L else SystemClock.elapsedRealtime() - waiting
            previousRun = null
            delay(1_500L)
            val startTotals = AndroidVpnEngine.tunnelTotals()
            val window = TransferWindow(SystemClock.elapsedRealtime(), startTotals, initialRoute, startup)
            repeat(MEASURE_SAMPLES) {
                val latency = AndroidVpnEngine.measureRunningLatency()
                // Measure the return path separately from the delay test. Flat counters are inconclusive.
                val afterProbe = AndroidVpnEngine.tunnelTotals()
                val afterProbeAt = SystemClock.elapsedRealtime()
                delay(1_000L)
                val totals = AndroidVpnEngine.tunnelTotals()
                if (run !== CoreServiceManager.activeProfile() || MmkvManager.getSelectServer() != expected ||
                    currentPolicy() != initialPolicy
                ) return@runBlocking LabMeasurement(errorCode = "path_changed")
                window.record(
                    SystemClock.elapsedRealtime(), totals, AndroidVpnEngine.networkKeyNow(appContext),
                    latency, afterProbe, afterProbeAt,
                )
            }
            window.measurement()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LogUtil.e(AppConfig.TAG, "V3 measure failed for $expected", e)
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

    private suspend fun waitForRunning(timeoutMillis: Long): CoreServiceManager.RunningProfile? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (SystemClock.elapsedRealtime() < deadline) {
            val run = CoreServiceManager.activeProfile()
            if (run != null && run !== previousRun && run.guid == expected) return run
            delay(250L)
        }
        return null
    }

    private fun restart() {
        previousRun = CoreServiceManager.activeProfile()
        LauncherManager.restartService(appContext)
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
}
