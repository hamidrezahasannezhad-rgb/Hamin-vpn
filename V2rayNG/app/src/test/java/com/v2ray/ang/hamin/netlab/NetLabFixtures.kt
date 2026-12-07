package com.v2ray.ang.hamin.netlab

import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkSeries
import com.v2ray.ang.hamin.netlab.benchmark.ByteSample
import com.v2ray.ang.hamin.netlab.benchmark.Capability
import com.v2ray.ang.hamin.netlab.benchmark.DeviceInfo
import com.v2ray.ang.hamin.netlab.benchmark.Direction
import com.v2ray.ang.hamin.netlab.benchmark.EnvironmentProvider
import com.v2ray.ang.hamin.netlab.benchmark.LossProbeKind
import com.v2ray.ang.hamin.netlab.benchmark.MeasurementSource
import com.v2ray.ang.hamin.netlab.benchmark.ProbeOutcome
import com.v2ray.ang.hamin.netlab.benchmark.Repeatability
import com.v2ray.ang.hamin.netlab.benchmark.TransferOutcome
import com.v2ray.ang.hamin.netlab.benchmark.TransferRequest
import com.v2ray.ang.hamin.netlab.benchmark.VerificationStatus
import com.v2ray.ang.hamin.netlab.core.ConnectionUnderTest
import com.v2ray.ang.hamin.netlab.core.Metric
import com.v2ray.ang.hamin.netlab.core.NetLabClock
import com.v2ray.ang.hamin.netlab.core.ProfileRef
import com.v2ray.ang.hamin.netlab.core.UnavailableReason

class FakeClock(var mono: Long = 0, var epoch: Long = 1_765_000_000_000) : NetLabClock {
    override fun nowEpochMillis() = epoch
    override fun monotonicMillis() = mono
    fun advance(ms: Long) { mono += ms; epoch += ms }
}

fun profile(id: String, engine: String = "xray", version: String = "v1") = ProfileRef(engine, id, version, id)

class Conn(override val profile: ProfileRef) : ConnectionUnderTest

/**
 * Scripted source. Throughput is given as a per-interval Mbps list; the first [warmupIntervals]
 * entries are the ramp-up that the engine must exclude.
 */
class FakeSource(
    val clock: FakeClock,
    override val capabilities: Set<Capability> = Capability.values().toSet(),
    var connectMs: Double? = 40.0,
    var idleRtts: List<Double?> = List(20) { 20.0 + (it % 3) },
    var downMbps: List<Double> = List(8) { 50.0 } + List(32) { 300.0 },
    var upMbps: List<Double> = List(8) { 10.0 } + List(32) { 60.0 },
    var loadedRtts: List<Double?> = List(40) { 80.0 },
    var transferError: Map<Direction, String> = emptyMap(),
    var throwOnTransfer: Direction? = null,
    var extraBytes: Long = 0,
    override val lossProbeKind: LossProbeKind = LossProbeKind.APPLICATION_PROBE,
) : MeasurementSource {
    override val connection = Conn(profile("p1"))
    override val bytesPerRttProbe = 1_000L
    override val verificationStatus = VerificationStatus.TEST_FAKE
    val requests = mutableListOf<TransferRequest>()
    private var idleIdx = 0

    override fun establish(timeoutMs: Long): ProbeOutcome {
        clock.advance(connectMs?.toLong() ?: timeoutMs)
        return connectMs?.let { ProbeOutcome.Ok(it) } ?: ProbeOutcome.Failed("connect timeout", true)
    }

    override fun rttProbe(timeoutMs: Long): ProbeOutcome {
        val r = idleRtts.getOrNull(idleIdx++ % idleRtts.size)
        clock.advance(r?.toLong() ?: timeoutMs)
        return r?.let { ProbeOutcome.Ok(it) } ?: ProbeOutcome.Failed("timeout", true)
    }

    override fun transfer(request: TransferRequest): TransferOutcome {
        requests += request
        if (throwOnTransfer == request.direction) throw IllegalStateException("tunnel dropped")
        val mbps = if (request.direction == Direction.DOWNLOAD) downMbps else upMbps
        val samples = mutableListOf(ByteSample(0, 0))
        var bytes = 0L
        var t = 0L
        for (rate in mbps) {
            if (t + request.sampleIntervalMs > request.maxMillis) break
            val add = (rate * 1_000_000 / 8 * request.sampleIntervalMs / 1000).toLong()
            if (bytes + add > request.maxBytes) break
            bytes += add; t += request.sampleIntervalMs
            samples += ByteSample(t, bytes)
        }
        clock.advance(t)
        val loaded = if (request.probeLoadedRtt) loadedRtts else emptyList()
        return TransferOutcome(samples, loaded, bytes + extraBytes, transferError[request.direction])
    }
}

object FakeEnv : EnvironmentProvider {
    override fun networkType(): Metric<String> = Metric.Available("CELLULAR_5G")
    override fun deviceInfo(): Metric<DeviceInfo> = Metric.Available(DeviceInfo("samsung", "SM-A736B", "14"))
}

object UnknownEnv : EnvironmentProvider {
    override fun networkType(): Metric<String> = Metric.Unavailable(UnavailableReason.PLATFORM_UNKNOWN, "no permission")
    override fun deviceInfo(): Metric<DeviceInfo> = throw SecurityException("denied")
}

fun m(v: Double?): Metric<Double> = Metric.of(v, UnavailableReason.NOT_SUPPORTED_BY_SOURCE)

fun series(
    id: String,
    down: Double?, up: Double?, idle: Double?, loaded: Double?, jitter: Double?, loss: Double?,
    failure: Double = 0.0, runs: Int = 3, cv: Double? = 0.05,
    rep: Repeatability = Repeatability.REPEATABLE,
) = BenchmarkSeries(profile(id), runs, m(down), m(up), m(idle), m(loaded), m(jitter), m(loss), failure, cv, rep, 0)
