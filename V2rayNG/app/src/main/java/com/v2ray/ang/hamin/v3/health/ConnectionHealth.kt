package com.v2ray.ang.hamin.v3.health

/** Outcome of one stage of the real-connect check. UNKNOWN means the stage was not measured. */
enum class StageStatus { OK, FAILED, UNKNOWN }

/** Raw results of the four stages: server reach, tunnel, DNS, real data send and receive. */
data class RealConnectProbe(
    val serverReachable: StageStatus = StageStatus.UNKNOWN,
    val tunnelUp: StageStatus = StageStatus.UNKNOWN,
    val dns: StageStatus = StageStatus.UNKNOWN,
    val dataTransfer: StageStatus = StageStatus.UNKNOWN,
)

enum class HealthState { HEALTHY, WEAK, CONNECTED_NO_DATA, DISCONNECTED }

data class HealthThresholds(
    val weakLatencyMillis: Int = 800,
    val weakJitterMillis: Int = 200,
    val minSuccessRatio: Double = 0.8,
)

/** [failedStage] is "server", "tunnel", "dns", "data" or null. A single failed destination is never a full disconnect. */
data class HealthAssessment(
    val state: HealthState,
    val failedStage: String?,
    val evidenceSufficient: Boolean,
)

object ConnectionHealth {
    /** A latency test alone never proves data flow: at least one real byte must cross the tunnel. */
    fun dataTransferStatus(bytesUp: Long?, bytesDown: Long?): StageStatus {
        if (bytesUp == null && bytesDown == null) return StageStatus.UNKNOWN
        val up = (bytesUp ?: 0L).coerceAtLeast(0L)
        val down = (bytesDown ?: 0L).coerceAtLeast(0L)
        return if (up + down > 0L) StageStatus.OK else StageStatus.FAILED
    }

    /**
     * Builds the real-connect probe from the app's own checks. A successful latency test proves only that the
     * server answers. When the tunnel carried no real bytes, [RealConnectProbe.dataTransfer] is FAILED, so
     * [assess] reports CONNECTED_NO_DATA ("data") and never HEALTHY.
     */
    fun buildProbe(
        latencyTestPassed: Boolean?,
        tunnelUp: Boolean?,
        dnsResolved: Boolean?,
        bytesUp: Long?,
        bytesDown: Long?,
    ): RealConnectProbe = RealConnectProbe(
        serverReachable = when (latencyTestPassed) {
            true -> StageStatus.OK
            false -> StageStatus.FAILED
            null -> StageStatus.UNKNOWN
        },
        tunnelUp = when (tunnelUp) {
            true -> StageStatus.OK
            false -> StageStatus.FAILED
            null -> StageStatus.UNKNOWN
        },
        dns = when (dnsResolved) {
            true -> StageStatus.OK
            false -> StageStatus.FAILED
            null -> StageStatus.UNKNOWN
        },
        dataTransfer = dataTransferStatus(bytesUp, bytesDown),
    )

    fun assess(
        probe: RealConnectProbe,
        latencyMillis: Int?,
        jitterMillis: Int?,
        successRatio: Double?,
        thresholds: HealthThresholds = HealthThresholds(),
    ): HealthAssessment {
        if (probe.serverReachable == StageStatus.FAILED) {
            return HealthAssessment(HealthState.DISCONNECTED, "server", true)
        }
        if (probe.tunnelUp == StageStatus.FAILED) {
            return HealthAssessment(HealthState.DISCONNECTED, "tunnel", true)
        }
        if (probe.serverReachable == StageStatus.UNKNOWN || probe.tunnelUp == StageStatus.UNKNOWN) {
            // Without server and tunnel evidence the state cannot be called healthy.
            return HealthAssessment(HealthState.DISCONNECTED, null, false)
        }
        if (probe.dns == StageStatus.FAILED) {
            return HealthAssessment(HealthState.CONNECTED_NO_DATA, "dns", true)
        }
        if (probe.dataTransfer == StageStatus.FAILED) {
            return HealthAssessment(HealthState.CONNECTED_NO_DATA, "data", true)
        }
        if (probe.dns != StageStatus.OK || probe.dataTransfer != StageStatus.OK) {
            return HealthAssessment(HealthState.CONNECTED_NO_DATA, null, false)
        }
        if (latencyMillis == null || successRatio == null || successRatio < 0.0 || successRatio > 1.0) {
            return HealthAssessment(HealthState.WEAK, null, false)
        }
        if (successRatio < thresholds.minSuccessRatio) {
            return HealthAssessment(HealthState.WEAK, "data", true)
        }
        val slow = latencyMillis > thresholds.weakLatencyMillis
        val jittery = jitterMillis != null && jitterMillis > thresholds.weakJitterMillis
        return if (slow || jittery) {
            HealthAssessment(HealthState.WEAK, null, true)
        } else {
            HealthAssessment(HealthState.HEALTHY, null, true)
        }
    }
}

enum class Confidence { LOW, MEDIUM, HIGH }

data class StabilityInput(
    val successRatio: Double,
    val latencyMillis: Int,
    val jitterMillis: Int,
    val disconnectCount: Int,
    val uptimeSeconds: Long,
    val sampleCount: Int,
    val measuredAtMillis: Long,
)

/** [verified] is false when there are too few samples; the UI must show an evaluating state, not the number. */
data class StabilityScore(
    val value: Int,
    val sampleCount: Int,
    val measuredAtMillis: Long,
    val verified: Boolean,
    val confidence: Confidence,
)

object StabilityScorer {
    const val MIN_SAMPLES = 5
    const val MEDIUM_SAMPLES = 10
    const val HIGH_SAMPLES = 30

    fun score(input: StabilityInput): StabilityScore {
        val ratio = input.successRatio.coerceIn(0.0, 1.0)
        if (input.sampleCount < MIN_SAMPLES) {
            return StabilityScore(0, input.sampleCount, input.measuredAtMillis, false, Confidence.LOW)
        }
        val successPart = 40.0 * ratio
        val latencyPart = 25.0 * (1.0 - (input.latencyMillis.coerceAtLeast(0) / 1500.0).coerceAtMost(1.0))
        val jitterPart = 15.0 * (1.0 - (input.jitterMillis.coerceAtLeast(0) / 500.0).coerceAtMost(1.0))
        val uptimeMinutes = (input.uptimeSeconds.coerceAtLeast(0) / 60.0).coerceAtLeast(1.0)
        val dropPenalty = (input.disconnectCount.coerceAtLeast(0) / (uptimeMinutes / 5.0)).coerceAtMost(1.0)
        val dropPart = 10.0 * (1.0 - dropPenalty)
        val uptimePart = 10.0 * (input.uptimeSeconds.coerceAtLeast(0) / 300.0).coerceAtMost(1.0)
        val value = (successPart + latencyPart + jitterPart + dropPart + uptimePart).toInt().coerceIn(0, 100)
        val confidence = when {
            input.sampleCount >= HIGH_SAMPLES -> Confidence.HIGH
            input.sampleCount >= MEDIUM_SAMPLES -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        return StabilityScore(value, input.sampleCount, input.measuredAtMillis, true, confidence)
    }
}
