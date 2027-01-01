package com.v2ray.ang.hamin.v3.engine

import android.content.Context
import android.os.SystemClock
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.AppConfig
import com.v2ray.ang.hamin.v3.auto.AutoCandidate
import com.v2ray.ang.hamin.v3.auto.AutoOptimizer
import com.v2ray.ang.hamin.v3.auto.AutoOutcome
import com.v2ray.ang.hamin.v3.failover.FailoverDecision
import com.v2ray.ang.hamin.v3.health.FlowState
import com.v2ray.ang.hamin.v3.health.HealthState
import com.v2ray.ang.hamin.v3.lab.CandidatePlanner
import com.v2ray.ang.hamin.v3.lab.LabRunner
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import com.v2ray.ang.hamin.v3.memory.MemoryQuery
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.routing.ChangeKind
import com.v2ray.ang.hamin.v3.routing.GuardResult
import com.v2ray.ang.hamin.v3.routing.SecureRoutingGuard
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the V3 engine monitor in the daemon process, only while the core runs: [onCoreStarted] starts the loop and
 * [onCoreStopping] ends it and closes the session record. Its own profile switches restart the core; those keep the
 * session open and the loop alive.
 *
 * Battery: one real sample every [TICK_MILLIS] while connected (one delay test and one DNS lookup); the exit IP is
 * looked up through the tunnel at most every [EXIT_LOOKUP_MILLIS]. Requests from the app are read every
 * [REQUEST_POLL_MILLIS] from local storage, which costs no network. Nothing runs while disconnected.
 *
 * Automatic actions (failover switch, optimizer) run only when the user has turned automatic mode on; each one passes
 * SecureRoutingGuard and is recorded with the previous profile so it can be undone.
 */
object V3EngineRuntime {
    private const val TICK_MILLIS = 20_000L
    private const val REQUEST_POLL_MILLIS = 5_000L
    private const val EXIT_LOOKUP_MILLIS = 5 * 60_000L
    private const val OWN_RESTART_GRACE_MILLIS = 30_000L
    private const val OPTIMIZER_MIN_GAP_MILLIS = 30 * 60_000L
    private const val WEAK_TICKS_BEFORE_OPTIMIZE = 3

    private val lock = Any()
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var appContext: Context? = null
    private val busy = AtomicBoolean(false)
    private val labStop = AtomicBoolean(false)

    // Session state (daemon process only).
    private var sessionStart = 0L
    private var sessionProfileId = ""
    private var sessionUp = 0L
    private var sessionDown = 0L
    private var lastTotals: Pair<Long, Long>? = null
    private var lastRoute: String? = null
    private var lastSampleAt = 0L
    private var lastReadAt = 0L
    private var lastExitLookupAt = 0L
    private var lastExitCountry: String? = null
    private var ownRestartUntil = 0L
    private var ownRestartReason = SessionEndReason.UNKNOWN
    private var lastOptimizerAt = 0L
    private var weakTicks = 0
    private var lastFlow = FlowState.UNKNOWN
    private val monitor = V3EngineMonitor()

    fun onCoreStarted(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext
            val now = System.currentTimeMillis()
            val continuing = now < ownRestartUntil && sessionStart > 0L
            if (!continuing) {
                // A session left open by a stop inside an own-restart grace period ends at its last sample.
                if (sessionStart > 0L) closeSession(if (lastSampleAt > 0L) lastSampleAt else now, SessionEndReason.STOPPED)
                sessionStart = now
                sessionUp = 0L
                sessionDown = 0L
                lastRoute = null
                lastExitCountry = null
                lastExitLookupAt = 0L
                weakTicks = 0
                monitor.reset()
            }
            // The running totals only grow, so the base is simply re-read at start.
            lastTotals = AndroidVpnEngine.tunnelTotals()
            lastReadAt = SystemClock.elapsedRealtime()
            lastSampleAt = now
            ownRestartUntil = 0L
            if (job?.isActive == true) return
            val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = newScope
            job = newScope.launch { runLoop() }
        }
    }

    fun onCoreStopping() {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            foldTraffic()
            if (now < ownRestartUntil) return
            closeSession(now, SessionEndReason.STOPPED)
            labStop.set(true)
            job?.cancel()
            job = null
            scope?.cancel()
            scope = null
            V3Storage.saveLive(V3Storage.live().copy(running = false, optimizerRunning = false, updatedAtMillis = now))
            val lab = V3Storage.labStatus()
            if (lab.state == LabRunState.RUNNING || lab.state == LabRunState.STOPPING) {
                V3Storage.saveLabStatus(lab.copy(state = LabRunState.IDLE, updatedAtMillis = now))
            }
        }
    }

    /** Adds the traffic since the last read to the session totals. Caller holds [lock]. */
    private fun foldTraffic() {
        val totals = AndroidVpnEngine.tunnelTotals()
        val last = lastTotals
        if (last != null && (totals.first > 0L || totals.second > 0L)) {
            sessionUp += (totals.first - last.first).coerceAtLeast(0L)
            sessionDown += (totals.second - last.second).coerceAtLeast(0L)
        }
        if (totals.first > 0L || totals.second > 0L) lastTotals = totals
    }

    private fun closeSession(now: Long, reason: SessionEndReason) {
        if (sessionStart <= 0L) return
        val pid = sessionProfileId.ifEmpty { runCatching { com.v2ray.ang.handler.MmkvManager.getSelectServer() }.getOrNull().orEmpty() }
        V3Storage.addSession(
            SessionRecord(
                startMillis = sessionStart,
                endMillis = now,
                bytesUp = sessionUp,
                bytesDown = sessionDown,
                profileId = pid,
                serverName = AndroidVpnEngine.serverName(pid),
                exitCountry = lastExitCountry,
                reason = reason,
            ),
        )
        sessionStart = 0L
        sessionUp = 0L
        sessionDown = 0L
    }

    /** Marks the next core restart as our own, so the session continues; [reason] is kept on its events. */
    private fun markOwnRestart(reason: SessionEndReason) {
        synchronized(lock) {
            ownRestartUntil = System.currentTimeMillis() + OWN_RESTART_GRACE_MILLIS
            ownRestartReason = reason
        }
    }

    private suspend fun runLoop() {
        var nextTick = 0L
        while (currentCoroutineContext().isActive) {
            val context = appContext ?: return
            try {
                val now = System.currentTimeMillis()
                if (finishIfStopped(now)) return
                V3Storage.takeRequest(now)?.let { handleRequest(context, it) }
                if (now >= nextTick || nextTick - now > TICK_MILLIS) {
                    nextTick = now + TICK_MILLIS
                    if (!busy.get() && AndroidVpnEngine.isRunning()) tick(context, forceExit = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "V3Engine: monitor tick failed", e)
            }
            delay(REQUEST_POLL_MILLIS)
        }
    }

    /** Ends the session and the loop when the core stopped during an own-restart grace period and never came back. */
    private fun finishIfStopped(now: Long): Boolean {
        synchronized(lock) {
            if (ownRestartUntil == 0L || now < ownRestartUntil || busy.get() || AndroidVpnEngine.isRunning()) return false
            ownRestartUntil = 0L
            closeSession(if (lastSampleAt > 0L) lastSampleAt else now, ownRestartReason)
            V3Storage.saveLive(V3Storage.live().copy(running = false, optimizerRunning = false, updatedAtMillis = now))
            job = null
            scope?.cancel()
            scope = null
            return true
        }
    }

    private fun recentEvent(kind: V3EventKind, now: Long, withinMillis: Long): Boolean =
        V3Storage.events().lastOrNull { it.kind == kind }?.let { now - it.atMillis < withinMillis } == true

    private suspend fun tick(context: Context, forceExit: Boolean) {
        val now = System.currentTimeMillis()
        val lookupExit = forceExit || now - lastExitLookupAt >= EXIT_LOOKUP_MILLIS
        val run = CoreServiceManager.activeProfile() ?: return
        val (base, readAt) = synchronized(lock) { lastTotals to lastReadAt }
        val (sample, totals) = AndroidVpnEngine.sample(context, base, readAt, lookupExit)
        currentCoroutineContext().ensureActive()
        if (run !== CoreServiceManager.activeProfile() || run.guid != MmkvManager.getSelectServer()) return
        val routeAfter = AndroidVpnEngine.networkKeyNow(context)
        val changed = lastRoute != null && lastRoute != sample.networkKey
        lastRoute = routeAfter
        if (lookupExit) lastExitLookupAt = now
        synchronized(lock) {
            if (base != null) {
                sessionUp += (totals.first - base.first).coerceAtLeast(0L)
                sessionDown += (totals.second - base.second).coerceAtLeast(0L)
            }
            lastTotals = totals
            lastReadAt = SystemClock.elapsedRealtime()
            lastSampleAt = now
            sample.profileId?.let { sessionProfileId = it }
            if (changed || routeAfter != sample.networkKey) lastExitCountry = null
            else sample.exitCountry?.takeIf { it.isNotBlank() }?.let { lastExitCountry = it }
        }
        // Never associate a probe spanning a handover with either network.
        if (routeAfter != sample.networkKey || changed) {
            weakTicks = 0
            lastExitLookupAt = 0L
            return
        }
        val candidates = AndroidVpnEngine.orderedCandidates(sample.profileId, sample.networkKey, sample.hourOfDay, now)
        val tick = monitor.onSample(sample, candidates, now)
        AndroidVpnEngine.persistTick(tick, now)

        if (tick.flow == FlowState.SENDING_NO_RESPONSE && lastFlow != FlowState.SENDING_NO_RESPONSE) {
            V3Storage.addEvent(V3Event(now, V3EventKind.NO_RESPONSE, sample.profileId.orEmpty()))
        }
        lastFlow = tick.flow
        if (tick.ipLock?.alert == true) {
            V3Storage.addEvent(V3Event(now, V3EventKind.IP_CHANGED, sample.profileId.orEmpty(), detail = tick.ipLock.messageKey))
        }

        val auto = V3Storage.autoEnabled() && routeAfter.isNotBlank() &&
            routeAfter == AndroidVpnEngine.networkKeyNow(context)
        when (tick.failover) {
            is FailoverDecision.Switch -> {
                val target = tick.switchToProfileId
                if (target != null) {
                    val from = sample.profileId.orEmpty()
                    if (auto) {
                        if (guardedSwitch(context, target, SessionEndReason.FAILOVER, from, routeAfter)) {
                            V3Storage.addEvent(V3Event(now, V3EventKind.FAILOVER_SWITCH, from, target, "no_data_or_disconnect"))
                        }
                    } else {
                        if (!recentEvent(V3EventKind.FAILOVER_SUGGESTED, now, 5 * 60_000L)) {
                            V3Storage.addEvent(V3Event(now, V3EventKind.FAILOVER_SUGGESTED, from, target, tick.assessment.failedStage.orEmpty()))
                        }
                        // Nothing switched: keep the monitor on the real profile.
                        monitor.reset()
                    }
                }
            }
            is FailoverDecision.Exhausted -> if (auto) {
                if (!recentEvent(V3EventKind.FAILOVER_EXHAUSTED, now, 10 * 60_000L)) {
                    V3Storage.addEvent(V3Event(now, V3EventKind.FAILOVER_EXHAUSTED, sample.profileId.orEmpty()))
                }
            }
            else -> Unit
        }

        weakTicks = if (tick.assessment.state == HealthState.WEAK) weakTicks + 1 else 0
        val best = bestProfile(sample.networkKey, sample.hourOfDay, now)
        synchronized(lock) {
            V3Storage.saveLive(
                LiveStatus(
                    running = true,
                    health = tick.assessment.state.name,
                    failedStage = tick.assessment.failedStage.orEmpty(),
                    flow = tick.flow.name,
                    latencyMillis = sample.latencyMillis,
                    jitterMillis = tick.jitterMillis,
                    throughputKbps = sample.throughputKbps,
                    stability = tick.stability?.takeIf { it.verified }?.value,
                    stabilityVerified = tick.stability?.verified == true,
                    profileId = sample.profileId.orEmpty(),
                    serverName = AndroidVpnEngine.serverName(sample.profileId),
                    exitCountry = lastExitCountry,
                    sessionStartMillis = sessionStart,
                    sessionBytesUp = sessionUp,
                    sessionBytesDown = sessionDown,
                    bestProfileId = best.orEmpty(),
                    optimizerRunning = busy.get(),
                    updatedAtMillis = now,
                ),
            )
        }

        if (auto && weakTicks >= WEAK_TICKS_BEFORE_OPTIMIZE && now - lastOptimizerAt >= OPTIMIZER_MIN_GAP_MILLIS) {
            weakTicks = 0
            launchOptimizer(context)
        }
    }

    private fun bestProfile(networkKey: String, hour: Int, now: Long): String? = runCatching {
        val versions = HashMap<String, Int>()
        com.v2ray.ang.handler.MmkvManager.decodeAllServerList().forEach { guid ->
            com.v2ray.ang.handler.MmkvManager.decodeServerConfig(guid)?.let { versions[guid] = it.configVersion }
        }
        NetworkMemory.rank(
            AndroidVpnEngine.loadObservations(),
            MemoryQuery(networkKey, NetworkMemory.dayPart(hour), versions, now),
        ).firstOrNull { !it.slowRealTraffic }?.profileId
    }.getOrNull()

    private fun rankedProfiles(context: Context, current: String?): Pair<List<String>, Set<String>> {
        val now = System.currentTimeMillis()
        val key = AndroidVpnEngine.networkKeyNow(context)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val ordered = AndroidVpnEngine.orderedCandidates(current, key, hour, now)
        val versions = HashMap<String, Int>()
        runCatching {
            com.v2ray.ang.handler.MmkvManager.decodeAllServerList().forEach { guid ->
                com.v2ray.ang.handler.MmkvManager.decodeServerConfig(guid)?.let { versions[guid] = it.configVersion }
            }
        }
        val slow = runCatching {
            NetworkMemory.rank(AndroidVpnEngine.loadObservations(), MemoryQuery(key, NetworkMemory.dayPart(hour), versions, now))
                .filter { it.slowRealTraffic }.map { it.profileId }.toSet()
        }.getOrDefault(emptySet())
        return ordered to slow
    }

    /** Switches profile only when the routing guard allows it; the switch keeps the session open. */
    private fun guardedSwitch(
        context: Context, target: String, reason: SessionEndReason, from: String, route: String? = null,
    ): Boolean {
        if (CoreServiceManager.activeProfile()?.guid != from || from == target) return false
        if (route != null && (!V3Storage.autoEnabled() || route != AndroidVpnEngine.networkKeyNow(context))) return false
        val actions = AndroidEngineAutoActions(context)
        val before = actions.currentPolicy()
        val preview = actions.preview(AutoCandidate(TrialVariable.PROFILE, target)) ?: return false
        if (SecureRoutingGuard.validate(before, preview, ChangeKind.PROFILE) is GuardResult.Rejected) return false
        markOwnRestart(reason)
        return AndroidVpnEngine.switchProfile(context, from, target).also { switched ->
            if (!switched) synchronized(lock) { ownRestartUntil = 0L }
        }
    }

    private fun launchOptimizer(context: Context) {
        val s = scope ?: return
        if (!busy.compareAndSet(false, true)) return
        lastOptimizerAt = System.currentTimeMillis()
        s.launch {
            try {
                runOptimizer(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "V3Engine: optimizer failed", e)
            } finally {
                busy.set(false)
            }
        }
    }

    /** One run of the existing AutoOptimizer with real candidates; every change it keeps or rolls back is recorded. */
    private fun runOptimizer(context: Context) {
        val current = runCatching { com.v2ray.ang.handler.MmkvManager.getSelectServer() }.getOrNull()
        val actions = AndroidEngineAutoActions(context)
        val (ranked, slow) = rankedProfiles(context, current)
        val candidates = CandidatePlanner.forOptimizer(current, ranked, slow, actions.muxOn())
        V3Storage.saveLive(V3Storage.live().copy(optimizerRunning = true))
        markOwnRestart(SessionEndReason.OPTIMIZER)
        val baseline = actions.measure(AutoCandidate(TrialVariable.PROFILE, current.orEmpty()))
        val outcome = AutoOptimizer.run(baseline, candidates, OwnRestartActions(actions))
        val now = System.currentTimeMillis()
        val records = when (outcome) {
            is AutoOutcome.Finished -> {
                if (!outcome.report.evidenceSufficient) {
                    V3Storage.addEvent(V3Event(now, V3EventKind.OPTIMIZER_NO_BASELINE, current.orEmpty()))
                }
                outcome.report.records
            }
            is AutoOutcome.Evaluating -> outcome.records
        }
        for (r in records) {
            val kind = when {
                r.guardRejected -> V3EventKind.OPTIMIZER_GUARD_REJECTED
                r.kept -> V3EventKind.OPTIMIZER_KEPT
                else -> V3EventKind.OPTIMIZER_ROLLED_BACK
            }
            val to = if (r.candidate.variable == TrialVariable.PROFILE) r.candidate.value else ""
            V3Storage.addEvent(
                V3Event(now, kind, current.orEmpty(), to, r.candidate.variable.name + ":" + r.candidate.value + ":" + r.decision.reason.name),
            )
        }
        V3Storage.saveLive(V3Storage.live().copy(optimizerRunning = false))
    }

    /** Marks every restart the optimizer or the lab causes as our own, so the session record stays whole. */
    private class OwnRestartActions(private val inner: AndroidEngineAutoActions) : com.v2ray.ang.hamin.v3.auto.AutoActions by inner {
        override fun apply(candidate: AutoCandidate) = run {
            markOwnRestart(SessionEndReason.OPTIMIZER)
            inner.apply(candidate)
        }

        override fun rollback(candidate: AutoCandidate) {
            markOwnRestart(SessionEndReason.OPTIMIZER)
            inner.rollback(candidate)
        }
    }

    private suspend fun handleRequest(context: Context, request: V3Request.Parsed) {
        val running = AndroidVpnEngine.isRunning()
        when (request.kind) {
            V3Request.CHECK_NOW -> if (running && !busy.get()) tick(context, forceExit = true)
            V3Request.OPTIMIZE -> if (running) {
                lastOptimizerAt = 0L
                launchOptimizer(context)
            }
            V3Request.UNDO_SWITCH -> if (running && request.argument.isNotBlank() && !busy.get()) {
                val from = runCatching { com.v2ray.ang.handler.MmkvManager.getSelectServer() }.getOrNull().orEmpty()
                if (guardedSwitch(context, request.argument, SessionEndReason.UNDO, from)) {
                    monitor.reset()
                    V3Storage.addEvent(V3Event(System.currentTimeMillis(), V3EventKind.UNDO, from, request.argument))
                }
            }
            V3Request.LAB_STOP -> {
                labStop.set(true)
                val lab = V3Storage.labStatus()
                if (lab.state == LabRunState.RUNNING) V3Storage.saveLabStatus(lab.copy(state = LabRunState.STOPPING))
            }
            V3Request.LAB_RUN -> {
                val variable = enumValues<TrialVariable>().firstOrNull { it.name == request.argument } ?: return
                if (!running) {
                    V3Storage.saveLabStatus(LabStatus(LabRunState.NEEDS_CONNECTION, variable.name, 0, 0, System.currentTimeMillis()))
                    return
                }
                launchLab(context, variable)
            }
        }
    }

    private fun launchLab(context: Context, variable: TrialVariable) {
        val s = scope ?: return
        if (!busy.compareAndSet(false, true)) return
        labStop.set(false)
        s.launch {
            try {
                val current = runCatching { com.v2ray.ang.handler.MmkvManager.getSelectServer() }.getOrNull()
                val actions = AndroidEngineAutoActions(context)
                val (ranked, _) = rankedProfiles(context, current)
                val candidates = CandidatePlanner.forLab(variable, current, ranked, actions.muxOn())
                V3Storage.saveLabStatus(LabStatus(LabRunState.RUNNING, variable.name, 0, candidates.size, System.currentTimeMillis()))
                LabRunner.run(candidates, OwnRestartActions(actions), shouldStop = { labStop.get() || !AndroidVpnEngine.isRunning() }) { index, t ->
                    V3Storage.addLabResult(
                        LabResultEntry(
                            atMillis = System.currentTimeMillis(),
                            variable = t.candidate.variable.name,
                            candidate = t.candidate.value,
                            baseLatencyMillis = t.baseline.latencyMillis,
                            baseKbps = t.baseline.throughputKbps,
                            baseSuccess = t.baseline.successCount,
                            baseSamples = t.baseline.samples,
                            candLatencyMillis = t.measured.latencyMillis,
                            candKbps = t.measured.throughputKbps,
                            candSuccess = t.measured.successCount,
                            candSamples = t.measured.samples,
                            decision = if (t.guardRejected) "GUARD_REJECTED" else t.decision.action.name,
                            reason = t.decision.reason.name,
                        ),
                    )
                    val st = V3Storage.labStatus()
                    V3Storage.saveLabStatus(st.copy(done = index + 1, updatedAtMillis = System.currentTimeMillis()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "V3Engine: lab run failed", e)
            } finally {
                val st = V3Storage.labStatus()
                V3Storage.saveLabStatus(st.copy(state = LabRunState.IDLE, updatedAtMillis = System.currentTimeMillis()))
                busy.set(false)
            }
        }
    }
}
