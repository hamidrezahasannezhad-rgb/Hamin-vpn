package com.v2ray.ang.hamin.v3.engine

import com.v2ray.ang.hamin.v3.health.JitterEstimator
import com.v2ray.ang.hamin.v3.lab.LabMeasurement
import com.v2ray.ang.hamin.v3.lab.TrialStatus

/** Trial-local monotonic snapshots. A reset invalidates the whole interval, including later deltas. */
internal class TransferWindow(
    start: Long,
    initial: Pair<Long, Long>,
    private val route: String,
    startupOutage: Long = 0,
) {
    private var lastAt = start
    private var last = initial
    private var invalid = route.isBlank() || initial.first < 0 || initial.second < 0
    private val delays = mutableListOf<Int>()
    private var failures = 0
    private var outage = startupOutage
    private var responded = false
    private var downloaded = 0L
    private var observedMillis = 0L

    fun record(
        at: Long, totals: Pair<Long, Long>, currentRoute: String, latency: Int?,
        afterProbe: Pair<Long, Long> = last,
        afterProbeAt: Long = lastAt,
    ) {
        if (afterProbeAt < lastAt || at <= afterProbeAt || currentRoute != route ||
            afterProbe.first < last.first || afterProbe.second < last.second ||
            totals.first < afterProbe.first || totals.second < afterProbe.second
        ) {
            invalid = true
            return
        }
        observedMillis += at - afterProbeAt
        downloaded += totals.second - afterProbe.second
        responded = latency != null && latency > 0 && totals.second > afterProbe.second
        if (responded) delays += checkNotNull(latency) else {
            failures++
            if (latency == null || latency <= 0) outage += at - lastAt
            else if (totals.first > afterProbe.first) outage += at - afterProbeAt
        }
        last = totals
        lastAt = at
    }

    fun measurement(): LabMeasurement {
        val verified = !invalid && responded && downloaded > 0
        return LabMeasurement(
            status = if (verified) TrialStatus.VERIFIED else TrialStatus.NOT_DONE,
            successCount = delays.size,
            failCount = failures,
            latencyMillis = delays.takeIf { it.isNotEmpty() }?.average()?.toInt(),
            jitterMillis = JitterEstimator.estimate(delays),
            throughputKbps = if (invalid) null else downloadKbps(downloaded, observedMillis),
            outageSeconds = seconds(outage),
            errorCode = if (verified) null else "no_data_or_latency",
        )
    }

    companion object {
        // Decimal kb/s = bits per millisecond. Do not let a large upload inflate the score.
        fun downloadKbps(bytes: Long, millis: Long): Int? =
            if (bytes <= 0 || millis <= 0) null else (bytes.toDouble() * 8 / millis).toInt()

        fun seconds(millis: Long): Int = kotlin.math.ceil(millis.coerceAtLeast(0) / 1000.0).toInt()
    }
}
