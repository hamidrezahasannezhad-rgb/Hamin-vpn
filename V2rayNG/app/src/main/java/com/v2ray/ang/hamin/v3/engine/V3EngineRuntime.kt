package com.v2ray.ang.hamin.v3.engine

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Runs the V3 engine monitor inside the daemon process. It starts with the process and does work only while the VPN
 * service runs. A confirmed failover switches the selected profile and restarts the core; failure limits and
 * cooldown come from FailoverPolicy inside V3EngineMonitor.
 */
object V3EngineRuntime {
    private const val TICK_DELAY_MS = 15_000L
    // While the VPN service is down the loop only checks the running state; a slower poll keeps the process
    // from waking every 15 s after a tile or widget started the daemon process.
    private const val IDLE_DELAY_MS = 60_000L
    private val lock = Any()
    private var scope: CoroutineScope? = null
    private var job: Job? = null

    fun ensureStarted(context: Context) {
        synchronized(lock) {
            if (job?.isActive == true) return
            val appContext = context.applicationContext
            val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = newScope
            job = newScope.launch { runLoop(appContext) }
        }
    }

    fun stop() {
        synchronized(lock) {
            job?.cancel()
            job = null
            scope?.cancel()
            scope = null
        }
    }

    private suspend fun runLoop(context: Context) {
        val monitor = V3EngineMonitor()
        while (currentCoroutineContext().isActive) {
            try {
                if (AndroidVpnEngine.isRunning()) {
                    val sample = AndroidVpnEngine.sample(context)
                    val now = System.currentTimeMillis()
                    val candidates = AndroidVpnEngine.orderedCandidates(
                        sample.profileId,
                        sample.networkKey,
                        sample.hourOfDay,
                        now,
                    )
                    val tick = monitor.onSample(sample, candidates, now)
                    AndroidVpnEngine.persistTick(tick, now)
                    tick.switchToProfileId?.let { target ->
                        if (AndroidVpnEngine.switchProfile(context, target)) {
                            LogUtil.i(AppConfig.TAG, "V3Engine: failover switched profile")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "V3Engine: monitor tick failed", e)
            }
            delay(if (AndroidVpnEngine.isRunning()) TICK_DELAY_MS else IDLE_DELAY_MS)
        }
    }
}
