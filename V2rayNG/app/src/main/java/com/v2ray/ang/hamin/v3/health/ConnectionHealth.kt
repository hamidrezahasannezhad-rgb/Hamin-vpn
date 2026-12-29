package com.v2ray.ang.hamin.v3.health

/** Outcome of one stage of the real-connect check. UNKNOWN means the stage was not measured. */
enum class StageStatus { OK, FAILED, UNKNOWN }

/**
 * Raw results of the four stages: server reach, tunnel, DNS, real data send and receive. [idle] is true when the
 * tunnel carried no bytes either way because nothing used it; that is not a data failure.
 */
data class RealConnectProbe(
    val serverReachable: StageStatus = StageStatus.UNKNOWN,
    val tunnelUp: StageStatus = StageStatus.UNKNOWN,
    val dns: StageStatus = StageStatus.UNKNOWN,
    val dataTransfer: StageStatus = StageStatus.UNKNOWN,
    val idle: Boolean = false,
)

/** Direction of real tunnel traffic over the recent window. */
enum class FlowState {
    /** Bytes came back from the tunnel. */
    FLOWING,

    /** Nothing was sent and nothing came back: the user is simply not using the connection. */
    IDLE,

    /** Uplink kept growing while downlink stayed flat for at least the stall window: requests get no answer. */
    SENDING_NO_RESPONSE,

    /** Uplink grows without a response, but not yet for the whole stall window. */
    SENDING_WAITING,

    /** No counter reading yet. */
    UNKNOWN,
}

/**
 * Tells "sending without receiving" apart from a genuinely idle tunnel. Feed it the real uplink and downlink byte
 * deltas of each sample window. Uplink-only time adds up across windows and any downlink byte resets it; a window
 * with no bytes either way neither adds nor resets. Only [FlowState.SENDING_NO_RESPONSE] is unhealthy.
 */
class TrafficFlowTracker(
    private val stallWindowMillis: Long = DEFAULT_STALL_WINDOW_MILLIS,
    private val minUplinkBytes: Long = DEFAULT_MIN_UPLINK_BYTES,
) {
    private var uplinkOnlyMillis = 0L
    private var lastAtMillis: Long? = null
    private var state = FlowState.UNKNOWN

    fun reset() {
        uplinkOnlyMillis = 0L
        lastAtMillis = null
        state = FlowState.UNKNOWN
    }

    fun state(): FlowState = state

    /** [windowMillis] is the length of the window the deltas cover; when null the time since the last call is used. */
    fun onWindow(upDelta: Long?, downDelta: Long?, nowMillis: Long, windowMillis: Long? = null): FlowState {
        val span = (windowMillis ?: lastAtMillis?.let { nowMillis - it } ?: 0L).coerceAtLeast(0L)
        lastAtMillis = nowMillis
        if (upDelta == null && downDelta == null) {
            state = FlowState.UNKNOWN
            return state
        }
        val up = (upDelta ?: 0L).coerceAtLeast(0L)
        val down = (downDelta ?: 0L).coerceAtLeast(0L)
        state = when {
            down > 0L -> {
                uplinkOnlyMillis = 0L
                FlowState.FLOWING
            }
            up >= minUplinkBytes -> {
                uplinkOnlyMillis += span
                if (uplinkOnlyMillis >= stallWindowMillis) FlowState.SENDING_NO_RESPONSE else FlowState.SENDING_WAITING
            }
            else -> if (uplinkOnlyMillis >= stallWindowMillis) FlowState.SENDING_NO_RESPONSE else FlowState.IDLE
        }
        return state
    }

    companion object {
        const val DEFAULT_STALL_WINDOW_MILLIS = 20_000L

        /** Below this a window counts as no sending: a lone keepalive is not a request without answer. */
        const val DEFAULT_MIN_UPLINK_BYTES = 256L
    }
}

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
    ): RealConnectProbe = buildProbe(latencyTestPassed, tunnelUp, dnsResolved, bytesUp, bytesDown, flow = null)

    /**
     * Same as above with the traffic direction over time. [FlowState.IDLE] (both counters flat) is not a failure;
     * [FlowState.SENDING_NO_RESPONSE] is a data failure even when some earlier window carried bytes.
     * [FlowState.SENDING_WAITING] is not decided yet and keeps the window result.
     */
    fun buildProbe(
        latencyTestPassed: Boolean?,
        tunnelUp: Boolean?,
        dnsResolved: Boolean?,
        bytesUp: Long?,
        bytesDown: Long?,
        flow: FlowState?,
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
        dataTransfer = when (flow) {
            FlowState.SENDING_NO_RESPONSE -> StageStatus.FAILED
            FlowState.FLOWING -> StageStatus.OK
            FlowState.IDLE, FlowState.SENDING_WAITING -> {
                val window = dataTransferStatus(bytesUp, bytesDown)
                if (window == StageStatus.FAILED) StageStatus.UNKNOWN else window
            }
            FlowState.UNKNOWN, null -> dataTransferStatus(bytesUp, bytesDown)
        },
        idle = flow == FlowState.IDLE || flow == FlowState.SENDING_WAITING,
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
        val dataOk = probe.dataTransfer == StageStatus.OK || (probe.idle && probe.dataTransfer == StageStatus.UNKNOWN)
        if (probe.dns != StageStatus.OK || !dataOk) {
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
    /** Null when there are too few latency samples to know it; see [StabilityScorer.score]. */
    val jitterMillis: Int?,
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

object JitterEstimator {
    /** Fewer latency samples than this leave jitter unknown. */
    const val MIN_SAMPLES = 3

    /** Mean absolute difference between consecutive latency samples, or null with fewer than [MIN_SAMPLES]. */
    fun estimate(latencies: List<Int>): Int? {
        val valid = latencies.filter { it >= 0 }
        if (valid.size < MIN_SAMPLES) return null
        var sum = 0L
        for (i in 1 until valid.size) sum += kotlin.math.abs(valid[i] - valid[i - 1]).toLong()
        return (sum / (valid.size - 1)).toInt()
    }
}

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
        val uptimeMinutes = (input.uptimeSeconds.coerceAtLeast(0) / 60.0).coerceAtLeast(1.0)
        val dropPenalty = (input.disconnectCount.coerceAtLeast(0) / (uptimeMinutes / 5.0)).coerceAtMost(1.0)
        val dropPart = 10.0 * (1.0 - dropPenalty)
        val uptimePart = 10.0 * (input.uptimeSeconds.coerceAtLeast(0) / 300.0).coerceAtMost(1.0)
        // Unknown jitter is neutral: its 15 points are left out and the other parts are scaled back to 100, so it
        // counts neither as perfect (0 ms) nor as the worst value.
        val jitter = input.jitterMillis
        val raw = if (jitter != null && jitter >= 0) {
            successPart + latencyPart + 15.0 * (1.0 - (jitter / 500.0).coerceAtMost(1.0)) + dropPart + uptimePart
        } else {
            (successPart + latencyPart + dropPart + uptimePart) * 100.0 / 85.0
        }
        val value = raw.toInt().coerceIn(0, 100)
        val confidence = when {
            input.sampleCount >= HIGH_SAMPLES -> Confidence.HIGH
            input.sampleCount >= MEDIUM_SAMPLES -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        return StabilityScore(value, input.sampleCount, input.measuredAtMillis, true, confidence)
    }
}
