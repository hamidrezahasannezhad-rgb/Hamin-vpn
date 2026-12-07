package com.v2ray.ang.hamin.netlab.benchmark

import com.v2ray.ang.hamin.netlab.core.ConnectionUnderTest
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Engine-agnostic HTTP measurement source that sends traffic through the engine's local SOCKS
 * inbound (every engine in the app exposes one), so it serves Aether, Xray, etc. alike.
 *
 * STATUS: compiles on the JVM, but has NOT been exercised against a live tunnel or on a device.
 * Default endpoint is Cloudflare's public speed-test endpoints (speed.cloudflare.com/__down and
 * /__up), which are not a documented public API; make [baseUrl] configurable in the UI.
 * RTT probes are application-level (HTTP over a TCP connection through the tunnel), so loss is
 * APPLICATION_PROBE loss, and RTT includes proxy + HTTP overhead.
 */
class HttpProxyMeasurementSource(
    override val connection: ConnectionUnderTest,
    private val socksHost: String = "127.0.0.1",
    private val socksPort: Int,
    private val baseUrl: String = "https://speed.cloudflare.com",
) : MeasurementSource {

    override val capabilities = setOf(
        Capability.CONNECT_TIME, Capability.IDLE_RTT, Capability.DOWNLOAD, Capability.UPLOAD,
        Capability.LOADED_RTT_DOWNLOAD, Capability.LOADED_RTT_UPLOAD,
    )
    override val lossProbeKind = LossProbeKind.APPLICATION_PROBE
    override val bytesPerRttProbe: Long = 1_500

    private val proxy get() = Proxy(Proxy.Type.SOCKS, InetSocketAddress(socksHost, socksPort))

    private fun open(path: String, timeoutMs: Long): HttpURLConnection =
        (URL(baseUrl + path).openConnection(proxy) as HttpURLConnection).apply {
            connectTimeout = timeoutMs.toInt(); readTimeout = timeoutMs.toInt()
            useCaches = false; instanceFollowRedirects = false
            setRequestProperty("Cache-Control", "no-store")
        }

    private fun timedGet(path: String, timeoutMs: Long): ProbeOutcome = try {
        val t0 = System.nanoTime()
        val c = open(path, timeoutMs)
        val code = c.responseCode
        c.inputStream.use { it.readBytes() }
        val ms = (System.nanoTime() - t0) / 1e6
        if (code in 200..299) ProbeOutcome.Ok(ms) else ProbeOutcome.Failed("HTTP $code")
    } catch (e: java.net.SocketTimeoutException) {
        ProbeOutcome.Failed("timeout", timedOut = true)
    } catch (e: Exception) {
        ProbeOutcome.Failed(e.message ?: e.javaClass.simpleName)
    }

    override fun establish(timeoutMs: Long) = timedGet("/__down?bytes=0", timeoutMs)
    override fun rttProbe(timeoutMs: Long) = timedGet("/__down?bytes=0", timeoutMs)

    override fun transfer(request: TransferRequest): TransferOutcome {
        val moved = AtomicLong(0)
        val stop = AtomicBoolean(false)
        val samples = Collections.synchronizedList(mutableListOf<ByteSample>())
        val loaded = Collections.synchronizedList(mutableListOf<Double?>())
        val t0 = System.currentTimeMillis()
        val sampler = Thread {
            while (!stop.get()) {
                samples += ByteSample(System.currentTimeMillis() - t0, moved.get())
                try { Thread.sleep(request.sampleIntervalMs) } catch (_: InterruptedException) { break }
            }
        }
        val prober = if (request.probeLoadedRtt) Thread {
            while (!stop.get()) {
                val r = rttProbe(2_000)
                loaded += (r as? ProbeOutcome.Ok)?.millis
                try { Thread.sleep(request.loadedRttIntervalMs) } catch (_: InterruptedException) { break }
            }
        } else null
        var error: String? = null
        sampler.start(); prober?.start()
        try {
            if (request.direction == Direction.DOWNLOAD) {
                val c = open("/__down?bytes=${request.maxBytes}", request.maxMillis)
                c.inputStream.use { pump(it, moved, request, t0) }
            } else {
                val c = open("/__up", request.maxMillis)
                c.doOutput = true; c.requestMethod = "POST"
                c.setFixedLengthStreamingMode(request.maxBytes)
                val buf = ByteArray(64 * 1024)
                c.outputStream.use { out ->
                    while (moved.get() < request.maxBytes && System.currentTimeMillis() - t0 < request.maxMillis) {
                        val n = minOf(buf.size.toLong(), request.maxBytes - moved.get()).toInt()
                        out.write(buf, 0, n); moved.addAndGet(n.toLong())
                    }
                }
                if (moved.get() >= request.maxBytes) c.responseCode
            }
        } catch (e: Exception) {
            // A time-capped upload ends with an incomplete body; that is expected, not an error.
            if (System.currentTimeMillis() - t0 < request.maxMillis) error = e.message ?: e.javaClass.simpleName
        } finally {
            stop.set(true); sampler.interrupt(); prober?.interrupt()
            sampler.join(1_000); prober?.join(2_500)
        }
        samples += ByteSample(System.currentTimeMillis() - t0, moved.get())
        return TransferOutcome(samples.toList(), loaded.toList(), moved.get() + loaded.size * bytesPerRttProbe, error)
    }

    private fun pump(input: InputStream, moved: AtomicLong, r: TransferRequest, t0: Long) {
        val buf = ByteArray(64 * 1024)
        while (moved.get() < r.maxBytes && System.currentTimeMillis() - t0 < r.maxMillis) {
            val n = input.read(buf); if (n < 0) break
            moved.addAndGet(n.toLong())
        }
    }
}
