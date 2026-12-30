package com.v2ray.ang.hamin.v3.engine

import com.v2ray.ang.hamin.v3.failover.FailoverConfig
import com.v2ray.ang.hamin.v3.failover.FailoverDecision
import com.v2ray.ang.hamin.v3.failover.FailoverPolicy
import com.v2ray.ang.hamin.v3.failover.FailoverState
import com.v2ray.ang.hamin.v3.health.ConnectionHealth
import com.v2ray.ang.hamin.v3.health.HealthAssessment
import com.v2ray.ang.hamin.v3.health.HealthState
import com.v2ray.ang.hamin.v3.health.HealthThresholds
import com.v2ray.ang.hamin.v3.health.StabilityInput
import com.v2ray.ang.hamin.v3.health.StabilityScore
import com.v2ray.ang.hamin.v3.health.StabilityScorer
import com.v2ray.ang.hamin.v3.iplock.ExitObservation
import com.v2ray.ang.hamin.v3.iplock.IpLock
import com.v2ray.ang.hamin.v3.iplock.IpLockResult
import com.v2ray.ang.hamin.v3.iplock.IpLockState
import com.v2ray.ang.hamin.v3.memory.NetworkMemory
import com.v2ray.ang.hamin.v3.memory.NetworkObservation

/**
 * One real sample from the Android VPN engine. [bytesUp] and [bytesDown] are real tunnel bytes seen in the sample
 * window (or at least one byte of real tunnel response), so a latency-only success with zero bytes is recognized
 * as a connection without data transfer.
 */
data class EngineSample(
    val running: Boolean,
    val latencyMillis: Int? = null,
    val jitterMillis: Int? = null,
    val successCount: Int = 0,
    val failCount: Int = 0,
    val bytesUp: Long? = null,
    val bytesDown: Long? = null,
    val dnsResolved: Boolean? = null,
    val exitIp: String? = null,
    val exitCountry: String? = null,
    val profileId: String? = null,
    val profileVersion: Int = 1,
    val networkKey: String = "",
    val hourOfDay: Int = 0,
    val throughputKbps: Int? = null,
    val outageSeconds: Int = 0,
)

data class MonitorTick(
    val assessment: HealthAssessment,
    val stability: StabilityScore?,
    val failover: FailoverDecision,
    val switchToProfileId: String?,
    val ipLock: IpLockResult?,
    val observation: NetworkObservation?,
)

/**
 * Stateful monitor that connects the pure V3 cores to real engine samples: connection health, no-data detection,
 * smart failover, stability score, network memory observations and IP Lock warnings. It never touches the engine
 * itself: the caller applies [MonitorTick.switchToProfileId] and saves [MonitorTick.observation].
 */
class V3EngineMonitor(
    private val failoverConfig: FailoverConfig = FailoverConfig(),
    private val thresholds: HealthThresholds = HealthThresholds(),
    private val maxHistory: Int = 60,
) {
    private var failoverState = FailoverState()
    private var ipLockState = IpLockState()
    private var currentIndex = 0
    private var currentProfileId: String? = null
    private var runningSession = false
    private var sessionStartMillis: Long? = null
    private val latencies = ArrayDeque<Int>()
    private var totalSuccess = 0
    private var totalFail = 0
    private var lastJitter: Int? = null
    private var sampleCount = 0
    private var disconnectCount = 0

    fun reset() {
        failoverState = FailoverState()
        ipLockState = IpLockState()
        currentIndex = 0
        currentProfileId = null
        runningSession = false
        sessionStartMillis = null
        latencies.clear()
        totalSuccess = 0
        totalFail = 0
        lastJitter = null
        sampleCount = 0
        disconnectCount = 0
    }

    fun currentProfileId(): String? = currentProfileId

    fun onSample(sample: EngineSample, candidates: List<String>, nowMillis: Long): MonitorTick {
        val profileId = sample.profileId ?: currentProfileId
        if (profileId != null) {
            val index = candidates.indexOf(profileId)
            if (index >= 0) currentIndex = index
            currentProfileId = profileId
        }

        val latencyOk = sample.running && sample.latencyMillis != null && sample.latencyMillis >= 0
        val probe = ConnectionHealth.buildProbe(
            latencyTestPassed = if (sample.running) latencyOk else false,
            tunnelUp = sample.running,
            dnsResolved = if (sample.running) sample.dnsResolved else null,
            bytesUp = sample.bytesUp,
            bytesDown = sample.bytesDown,
        )
        val samples = sample.successCount.coerceAtLeast(0) + sample.failCount.coerceAtLeast(0)
        val ratio = if (samples > 0) sample.successCount.coerceAtLeast(0).toDouble() / samples else null
        val assessment = ConnectionHealth.assess(
            probe = probe,
            latencyMillis = sample.latencyMillis?.takeIf { it >= 0 },
            jitterMillis = sample.jitterMillis,
            successRatio = ratio,
            thresholds = thresholds,
        )

        if (sample.running) {
            if (!runningSession) {
                runningSession = true
                sessionStartMillis = nowMillis
                latencies.clear()
                totalSuccess = 0
                totalFail = 0
                lastJitter = null
                sampleCount = 0
                // disconnectCount is kept across a reconnect so the stability score can see the drop that just
                // ended the previous session; it is cleared only by reset().
            }
            sampleCount += 1
            totalSuccess += sample.successCount.coerceAtLeast(0)
            totalFail += sample.failCount.coerceAtLeast(0)
            sample.latencyMillis?.takeIf { it >= 0 }?.let {
                latencies.addLast(it)
                while (latencies.size > maxHistory) latencies.removeFirst()
            }
            sample.jitterMillis?.takeIf { it >= 0 }?.let { lastJitter = it }
        } else {
            if (runningSession) {
                disconnectCount += 1
            }
            runningSession = false
            sessionStartMillis = null
        }

        val stability: StabilityScore? = if (sample.running && sampleCount > 0) {
            val successRatio = if (totalSuccess + totalFail > 0) {
                totalSuccess.toDouble() / (totalSuccess + totalFail)
            } else {
                0.0
            }
            val averageLatency = if (latencies.isEmpty()) 0 else latencies.average().toInt()
            val jitter = lastJitter ?: if (latencies.size > 1) latencies.max() - latencies.min() else 0
            val uptimeSeconds = ((nowMillis - (sessionStartMillis ?: nowMillis)) / 1000L).coerceAtLeast(0L)
            StabilityScorer.score(
                StabilityInput(
                    successRatio = successRatio,
                    latencyMillis = averageLatency,
                    jitterMillis = jitter,
                    disconnectCount = disconnectCount,
                    uptimeSeconds = uptimeSeconds,
                    sampleCount = sampleCount,
                    measuredAtMillis = nowMillis,
                ),
            )
        } else {
            null
        }

        // A connection without data transfer is a failover-worthy failure, the same as a disconnect.
        val healthyForFailover = assessment.state == HealthState.HEALTHY ||
            (assessment.state == HealthState.WEAK && assessment.failedStage == null)
        val decision = FailoverPolicy.onOutcome(
            state = failoverState,
            config = failoverConfig,
            healthy = healthyForFailover,
            nowMillis = nowMillis,
            candidateCount = candidates.size,
            currentIndex = currentIndex,
        )
        failoverState = when (decision) {
            is FailoverDecision.Healthy -> decision.state
            is FailoverDecision.NotConfirmed -> decision.state
            is FailoverDecision.Wait -> decision.state
            is FailoverDecision.Exhausted -> decision.state
            is FailoverDecision.Switch -> decision.state
        }
        var switchTo: String? = null
        if (decision is FailoverDecision.Switch) {
            val target = candidates.getOrNull(decision.nextCandidateIndex)
            if (target != null && target != currentProfileId) {
                switchTo = target
                currentIndex = decision.nextCandidateIndex
                currentProfileId = target
            }
        }

        val ipLockResult: IpLockResult? = if (sample.running && !sample.exitIp.isNullOrBlank()) {
            val (nextState, result) = IpLock.evaluate(
                ipLockState,
                ExitObservation(sample.exitIp, sample.exitCountry, nowMillis),
            )
            ipLockState = nextState
            result
        } else {
            null
        }

        val observation: NetworkObservation? = if (
            sample.running && !sample.profileId.isNullOrBlank() && sample.networkKey.isNotBlank() && samples > 0
        ) {
            NetworkObservation(
                networkKey = sample.networkKey,
                dayPart = NetworkMemory.dayPart(sample.hourOfDay),
                profileId = sample.profileId,
                profileVersion = sample.profileVersion,
                successCount = sample.successCount.coerceAtLeast(0),
                failCount = sample.failCount.coerceAtLeast(0),
                latencyMillis = sample.latencyMillis?.takeIf { it >= 0 },
                outageSeconds = sample.outageSeconds.coerceAtLeast(0),
                observedAtMillis = nowMillis,
            )
        } else {
            null
        }

        return MonitorTick(
            assessment = assessment,
            stability = stability,
            failover = decision,
            switchToProfileId = switchTo,
            ipLock = ipLockResult,
            observation = observation,
        )
    }
}
