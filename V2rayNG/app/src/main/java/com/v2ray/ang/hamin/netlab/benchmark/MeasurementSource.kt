package com.v2ray.ang.hamin.netlab.benchmark

import com.v2ray.ang.hamin.netlab.core.ConnectionUnderTest
import com.v2ray.ang.hamin.netlab.core.Metric

/** What a [MeasurementSource] is able to measure. Missing capability => metric UNAVAILABLE. */
enum class Capability { CONNECT_TIME, IDLE_RTT, DOWNLOAD, UPLOAD, LOADED_RTT_DOWNLOAD, LOADED_RTT_UPLOAD }

/** How "loss" is observed. Only ICMP/UDP echo approximates real packet loss. */
enum class LossProbeKind {
    /** UDP/ICMP-style echo: lost probe ~ lost packet. */
    DATAGRAM_ECHO,
    /** Application-level request (HTTP/TCP) timing out. Reported as probe loss, not packet loss. */
    APPLICATION_PROBE,
}

enum class Direction { DOWNLOAD, UPLOAD }

sealed class ProbeOutcome {
    data class Ok(val millis: Double) : ProbeOutcome()
    data class Failed(val error: String, val timedOut: Boolean = false) : ProbeOutcome()
}

/** Cumulative bytes moved at [elapsedMs] after the transfer started. */
data class ByteSample(val elapsedMs: Long, val cumulativeBytes: Long)

data class TransferRequest(
    val direction: Direction,
    /** Hard cap: the source must stop at or before this many payload bytes. */
    val maxBytes: Long,
    /** Hard cap: the source must stop at or before this many milliseconds. */
    val maxMillis: Long,
    val sampleIntervalMs: Long,
    /** Probe RTT concurrently while the transfer saturates the link (bufferbloat). */
    val probeLoadedRtt: Boolean,
    val loadedRttIntervalMs: Long,
)

data class TransferOutcome(
    val samples: List<ByteSample>,
    /** Loaded RTT probe results in order; null entry = probe lost/timed out. */
    val loadedRtts: List<Double?> = emptyList(),
    /** Total bytes actually moved on the wire for this transfer (payload + measured overhead). */
    val bytesConsumed: Long,
    /** Non-null if the transfer aborted; samples collected before the error are still used. */
    val error: String? = null,
)

/**
 * Engine-agnostic measurement backend. The engine (Aether, Xray, ...) is reached only through
 * [connection]; an implementation typically sends traffic through the app's local SOCKS/HTTP
 * inbound of that engine. Implementations must honour the caps in [TransferRequest].
 * Implementations are blocking; callers run them on a background dispatcher while the UI is
 * in the foreground.
 */
interface MeasurementSource {
    val connection: ConnectionUnderTest
    val capabilities: Set<Capability>
    val lossProbeKind: LossProbeKind
    /** Approximate wire bytes per RTT probe, for data accounting. */
    val bytesPerRttProbe: Long

    fun establish(timeoutMs: Long): ProbeOutcome
    fun rttProbe(timeoutMs: Long): ProbeOutcome
    fun transfer(request: TransferRequest): TransferOutcome
    fun close() {}
}

data class DeviceInfo(val manufacturer: String, val model: String, val osVersion: String)

/** Supplies environment metadata. Unknown values are UNAVAILABLE, never guessed. */
interface EnvironmentProvider {
    fun networkType(): Metric<String>
    fun deviceInfo(): Metric<DeviceInfo>
}
