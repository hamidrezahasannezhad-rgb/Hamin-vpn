package com.v2ray.ang.hamin.netlab.benchmark

import com.v2ray.ang.hamin.netlab.core.Metric
import com.v2ray.ang.hamin.netlab.core.NetLabCancellation
import com.v2ray.ang.hamin.netlab.core.NetLabClock
import com.v2ray.ang.hamin.netlab.core.UnavailableReason

/**
 * Runs one benchmark against one [MeasurementSource] (engine-agnostic) and turns raw samples
 * into a [BenchmarkRunResult].
 *
 * Phases: establish -> idle RTT probes -> download (+ loaded RTT) -> upload (+ loaded RTT).
 * Every phase is bounded by the remaining time and byte budget. A failing phase never throws
 * out of [run]; its metrics become UNAVAILABLE with a reason and later phases still run when
 * they can.
 *
 * Stopping: [run] is blocking. It checks the caller's [NetLabCancellation] before every probe and
 * phase, forwards a cancel to [MeasurementSource.cancel] (which closes in-flight sockets), and arms
 * a wall-clock watchdog at maxTotalMillis + deadlineGraceMillis that cancels the source if it
 * ignores its own timeouts. A stopped run returns [RunStatus.CANCELLED]. The source is closed in
 * a finally block. From a coroutine use [runCancellable].
 *
 * This produces measurements from whatever [MeasurementSource] it is given; it makes no claim about
 * real-world performance, and the shipped HTTP source is IMPLEMENTED_UNVERIFIED.
 */
class BenchmarkEngine(
    private val config: BenchmarkConfig = BenchmarkConfig(),
    private val clock: NetLabClock = NetLabClock.System,
) {

    fun validate(source: MeasurementSource, context: RunContext): BenchmarkOutcome.Refused? {
        if (!context.userInitiated || !context.appInForeground) {
            return BenchmarkOutcome.Refused(
                RefusalReason.BACKGROUND_NOT_ALLOWED,
                "Benchmarks consume data and only run when the user starts them with the app in the foreground."
            )
        }
        if (config.maxTotalBytes > BenchmarkConfig.HARD_CEILING_BYTES || config.maxTotalMillis > BenchmarkConfig.HARD_CEILING_MILLIS ||
            config.maxTotalBytes <= 0 || config.maxTotalMillis <= 0
        ) {
            return BenchmarkOutcome.Refused(RefusalReason.INVALID_CONFIG, "Budget outside hard ceilings.")
        }
        val planned = config.plannedBytes(source.bytesPerRttProbe)
        if (planned > config.consentThresholdBytes && !context.userConsentedToDataUse) {
            return BenchmarkOutcome.Refused(
                RefusalReason.CONSENT_REQUIRED,
                "Planned data use up to $planned bytes exceeds ${config.consentThresholdBytes}; explicit consent required."
            )
        }
        return null
    }

    fun run(
        source: MeasurementSource,
        context: RunContext,
        environment: EnvironmentProvider,
        cancellation: NetLabCancellation = NetLabCancellation(),
    ): BenchmarkOutcome {
        validate(source, context)?.let { return it }
        val deadlineHit = java.util.concurrent.atomic.AtomicBoolean(false)
        val cancelHandle = cancellation.onCancel { runCatching { source.cancel() } }
        val watchdog = java.util.Timer("netlab-benchmark-deadline", true)
        watchdog.schedule(object : java.util.TimerTask() {
            override fun run() { deadlineHit.set(true); runCatching { source.cancel() } }
        }, (config.maxTotalMillis + config.deadlineGraceMillis).coerceAtLeast(1))
        try {
            return runPhases(source, environment) { cancellation.isCancelled || deadlineHit.get() }
                .let { r ->
                    if (r.status != RunStatus.CANCELLED) r else r.copy(notes = r.notes + (
                        if (deadlineHit.get()) "Stopped: overall deadline (${config.maxTotalMillis} ms + ${config.deadlineGraceMillis} ms grace) exceeded."
                        else "Stopped: cancelled by the caller."))
                }
                .let { BenchmarkOutcome.Ran(it) }
        } finally {
            watchdog.cancel()
            runCatching { cancelHandle.close() }
            runCatching { source.close() }
        }
    }

    private fun runPhases(source: MeasurementSource, environment: EnvironmentProvider, stopped: () -> Boolean): BenchmarkRunResult {

        val startMono = clock.monotonicMillis()
        val timestamp = clock.nowEpochMillis()
        val caps = source.capabilities
        val notes = mutableListOf<String>()
        var bytes = 0L
        var overrun = false
        var attempted = 0
        var failed = 0

        fun elapsed() = clock.monotonicMillis() - startMono
        fun timeLeft() = config.maxTotalMillis - elapsed()
        fun bytesLeft() = config.maxTotalBytes - bytes

        // 1. Establish
        val connect: Metric<Double>
        var connected: Boolean
        attempted++
        val est = if (stopped()) ProbeOutcome.Failed("cancelled")
        else safeProbe { source.establish(minOf(config.connectTimeoutMs, timeLeft()).coerceAtLeast(1)) }
        when (est) {
            is ProbeOutcome.Ok -> {
                connected = true
                connect = if (Capability.CONNECT_TIME in caps) Metric.Available(est.millis)
                else Metric.Unavailable(UnavailableReason.NOT_SUPPORTED_BY_SOURCE)
            }
            is ProbeOutcome.Failed -> {
                failed++; connected = false
                connect = Metric.Unavailable(UnavailableReason.ALL_ATTEMPTS_FAILED, est.error)
                notes += "Connection could not be established: ${est.error}"
            }
        }

        // 2. Idle RTT
        val idleRtts = mutableListOf<Double>()
        var lossTotal = 0
        var lossLost = 0
        var idleAttempted = 0
        if (connected && Capability.IDLE_RTT in caps) {
            for (i in 0 until config.idleRttProbes) {
                if (stopped()) { notes += "Idle RTT probing stopped: run cancelled."; break }
                if (timeLeft() <= 0 || bytesLeft() < source.bytesPerRttProbe) {
                    notes += "Idle RTT probing stopped early: budget exhausted."; break
                }
                attempted++; idleAttempted++; lossTotal++
                bytes += source.bytesPerRttProbe
                when (val r = safeProbe { source.rttProbe(minOf(config.probeTimeoutMs, timeLeft()).coerceAtLeast(1)) }) {
                    is ProbeOutcome.Ok -> idleRtts += r.millis
                    is ProbeOutcome.Failed -> { failed++; lossLost++ }
                }
            }
        }
        val idleReasonIfMissing = when {
            !connected -> UnavailableReason.NOT_ATTEMPTED
            Capability.IDLE_RTT !in caps -> UnavailableReason.NOT_SUPPORTED_BY_SOURCE
            idleAttempted == 0 -> UnavailableReason.BUDGET_EXHAUSTED
            idleRtts.isEmpty() -> UnavailableReason.ALL_ATTEMPTS_FAILED
            else -> UnavailableReason.INSUFFICIENT_SAMPLES
        }
        val idleLatency = latency(idleRtts, idleReasonIfMissing)
        val jitter: Metric<Double> = if (idleRtts.size >= config.minRttSamples)
            Metric.of(Stats.jitterMeanAbsDiff(idleRtts), UnavailableReason.INSUFFICIENT_SAMPLES)
        else Metric.Unavailable(idleReasonIfMissing)

        // 3/4. Transfers
        fun transferPhase(direction: Direction, cap: Capability, loadedCap: Capability, maxBytes: Long):
            Pair<Metric<ThroughputStats>, Metric<LatencyStats>> {
            if (!connected) return Metric.Unavailable(UnavailableReason.NOT_ATTEMPTED) to Metric.Unavailable(UnavailableReason.NOT_ATTEMPTED)
            if (stopped()) return Metric.Unavailable(UnavailableReason.NOT_ATTEMPTED, "cancelled") to
                Metric.Unavailable(UnavailableReason.NOT_ATTEMPTED, "cancelled")
            if (cap !in caps) return Metric.Unavailable(UnavailableReason.NOT_SUPPORTED_BY_SOURCE) to
                Metric.Unavailable(UnavailableReason.NOT_SUPPORTED_BY_SOURCE)
            val allowedBytes = minOf(maxBytes, bytesLeft())
            val allowedMs = minOf(config.transferMaxMillis, timeLeft())
            // A transfer shorter than warm-up + minimum intervals can never yield a sustained value.
            val minUsefulMs = config.warmupMillis + config.minThroughputIntervals * config.sampleIntervalMs
            if (allowedBytes <= 0 || allowedMs < minUsefulMs) {
                notes += "${direction.name.lowercase()} skipped: budget exhausted."
                return Metric.Unavailable(UnavailableReason.BUDGET_EXHAUSTED) to Metric.Unavailable(UnavailableReason.BUDGET_EXHAUSTED)
            }
            val probeLoaded = loadedCap in caps
            attempted++
            val outcome = try {
                source.transfer(
                    TransferRequest(direction, allowedBytes, allowedMs, config.sampleIntervalMs, probeLoaded, config.loadedRttIntervalMs)
                )
            } catch (e: Exception) {
                TransferOutcome(emptyList(), emptyList(), 0, e.message ?: e.javaClass.simpleName)
            }
            bytes += outcome.bytesConsumed
            if (outcome.bytesConsumed > allowedBytes + outcome.loadedRtts.size * source.bytesPerRttProbe) {
                overrun = true
                notes += "${direction.name.lowercase()}: source exceeded its byte cap (${outcome.bytesConsumed} > $allowedBytes)."
            }
            if (outcome.error != null) {
                failed++
                notes += "${direction.name.lowercase()} aborted: ${outcome.error}"
            }
            val thr = throughput(outcome.samples, if (outcome.error != null && outcome.samples.isEmpty())
                UnavailableReason.ALL_ATTEMPTS_FAILED else UnavailableReason.INSUFFICIENT_SAMPLES)
            val loaded: Metric<LatencyStats> = if (!probeLoaded) Metric.Unavailable(UnavailableReason.NOT_SUPPORTED_BY_SOURCE) else {
                lossTotal += outcome.loadedRtts.size
                lossLost += outcome.loadedRtts.count { it == null }
                val ok = outcome.loadedRtts.filterNotNull()
                latency(ok, if (outcome.loadedRtts.isNotEmpty() && ok.isEmpty()) UnavailableReason.ALL_ATTEMPTS_FAILED
                else UnavailableReason.INSUFFICIENT_SAMPLES)
            }
            return thr to loaded
        }

        val (down, loadedDown) = transferPhase(Direction.DOWNLOAD, Capability.DOWNLOAD, Capability.LOADED_RTT_DOWNLOAD, config.downloadMaxBytes)
        val (up, loadedUp) = transferPhase(Direction.UPLOAD, Capability.UPLOAD, Capability.LOADED_RTT_UPLOAD, config.uploadMaxBytes)
        notes += "Measurement source status: ${source.verificationStatus}."

        val loss: Metric<Double> = when {
            lossTotal >= config.minLossProbes -> Metric.Available(lossLost.toDouble() / lossTotal)
            !connected -> Metric.Unavailable(UnavailableReason.NOT_ATTEMPTED)
            else -> Metric.Unavailable(UnavailableReason.INSUFFICIENT_SAMPLES, "$lossTotal probes < ${config.minLossProbes}")
        }
        if (source.lossProbeKind == LossProbeKind.APPLICATION_PROBE) {
            notes += "Loss is application-probe loss (timeouts of HTTP/TCP probes), not raw packet loss."
        }

        val status = when {
            stopped() -> RunStatus.CANCELLED
            !connected -> RunStatus.FAILED
            listOf(down, up, idleLatency).all { it.isAvailable } && failed == 0 -> RunStatus.COMPLETED
            listOf(down, up, idleLatency).none { it.isAvailable } -> RunStatus.FAILED
            else -> RunStatus.PARTIAL
        }

        return BenchmarkRunResult(
                profile = source.connection.profile,
                timestampEpochMillis = timestamp,
                status = status,
                download = down,
                upload = up,
                idleLatency = idleLatency,
                loadedLatencyDownload = loadedDown,
                loadedLatencyUpload = loadedUp,
                jitterMs = jitter,
                probeLoss = loss,
                lossProbeKind = source.lossProbeKind,
                connectionEstablishmentMs = connect,
                failureRate = if (attempted == 0) 0.0 else failed.toDouble() / attempted,
                networkType = runCatching { environment.networkType() }.getOrElse { Metric.Unavailable(UnavailableReason.PLATFORM_UNKNOWN) },
                device = runCatching { environment.deviceInfo() }.getOrElse { Metric.Unavailable(UnavailableReason.PLATFORM_UNKNOWN) },
                testDurationMs = elapsed(),
                bytesConsumed = bytes,
                budgetOverrun = overrun,
                notes = notes,
            )
    }

    private inline fun safeProbe(block: () -> ProbeOutcome): ProbeOutcome =
        try { block() } catch (e: Exception) { ProbeOutcome.Failed(e.message ?: e.javaClass.simpleName) }

    private fun latency(samples: List<Double>, reasonIfMissing: UnavailableReason): Metric<LatencyStats> {
        if (samples.size < config.minRttSamples) {
            return Metric.Unavailable(reasonIfMissing, "${samples.size} valid samples < ${config.minRttSamples}")
        }
        return Metric.Available(
            LatencyStats(Stats.median(samples)!!, Stats.percentile(samples, 90.0)!!, samples.min(), samples.size)
        )
    }

    /**
     * Sustained throughput: interval rates between consecutive cumulative-byte samples whose
     * interval starts at or after [BenchmarkConfig.warmupMillis]; sustained = median of those
     * rates. The warm-up (slow start) is excluded so a burst does not inflate the figure.
     */
    internal fun throughput(samples: List<ByteSample>, reasonIfMissing: UnavailableReason): Metric<ThroughputStats> {
        val rates = intervalRatesMbps(samples, config.warmupMillis)
        if (rates.size < config.minThroughputIntervals) {
            return Metric.Unavailable(reasonIfMissing, "${rates.size} post-warmup intervals < ${config.minThroughputIntervals}")
        }
        val cv = Stats.coefficientOfVariation(rates)
        return Metric.Available(
            ThroughputStats(
                sustainedMbps = Stats.median(rates)!!,
                p10Mbps = Stats.percentile(rates, 10.0)!!,
                p90Mbps = Stats.percentile(rates, 90.0)!!,
                intervalCv = cv,
                intervals = rates.size,
                consistent = cv != null && cv <= config.throughputCvConsistentMax,
            )
        )
    }

    companion object {
        fun intervalRatesMbps(samples: List<ByteSample>, warmupMillis: Long): List<Double> {
            val s = samples.sortedBy { it.elapsedMs }
            val rates = mutableListOf<Double>()
            for (i in 1 until s.size) {
                val a = s[i - 1]; val b = s[i]
                if (a.elapsedMs < warmupMillis) continue
                val dt = b.elapsedMs - a.elapsedMs
                val db = b.cumulativeBytes - a.cumulativeBytes
                if (dt <= 0 || db < 0) continue
                rates += Stats.bitsPerSecondToMbps(db * 8.0 * 1000.0 / dt)
            }
            return rates
        }
    }
}
