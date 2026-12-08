package com.v2ray.ang.hamin.netlab.benchmark

import com.v2ray.ang.hamin.netlab.core.ConnectionUnderTest
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Collections
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Whether the HTTP endpoints a source talks to are a documented public API. */
enum class EndpointStatus {
    /** speed.cloudflare.com/__down and /__up: used by Cloudflare's own speed-test page, NOT a documented or official public API; may change or be rate-limited at any time. */
    UNDOCUMENTED_NOT_OFFICIAL_PUBLIC_API,
    /** A base URL the user (or a test) supplied; nothing is known about it. */
    CUSTOM,
}

/**
 * Engine-agnostic HTTP measurement source that sends traffic through the engine's local SOCKS
 * inbound (every engine in the app exposes one), so it serves Aether, Xray, etc. alike.
 *
 * STATUS: [VerificationStatus.IMPLEMENTED_UNVERIFIED]. Exercised only by JVM tests against an
 * in-process fake HTTP server (and an in-process SOCKS5 relay); it has NOT run through a real
 * tunnel or on a device, a successful HTTPS exchange through it has not been exercised (only
 * stalled TLS handshakes are), and no figure it produces
 * has been validated. It makes no performance claim. The default endpoints (speed.cloudflare.com
 * /__down and /__up) are undocumented and not an official public API
 * ([EndpointStatus.UNDOCUMENTED_NOT_OFFICIAL_PUBLIC_API]); [baseUrl] must be configurable.
 * RTT probes are application-level (HTTP over a TCP connection through the tunnel), so loss is
 * APPLICATION_PROBE loss, and RTT includes proxy + TCP/TLS + HTTP overhead.
 *
 * Why a minimal HTTP/1.1 client on a raw [Socket] instead of HttpURLConnection: the source must
 * own the socket so that closing it from another thread aborts a blocking read. On the JDK,
 * HttpURLConnection.disconnect() from another thread does not abort a read blocked in the
 * response body (it waits on the same stream), which the cancel test caught.
 *
 * Resource / time guarantees (covered by HttpProxyMeasurementSourceTest):
 * - every call has ONE wall-clock deadline whose watchdog is armed before the first blocking
 *   operation, so it bounds SOCKS/TCP connect, TLS handshake, request, headers and body together
 *   (connect/read timeouts are set to the time left); a trickling server cannot stretch a call;
 * - [cancel] (any thread) closes every open call's raw socket (published before connect) and its
 *   SSLSocket, which aborts blocking connect/handshake/reads/writes; read/write loops also check
 *   the cancel flag on every chunk;
 * - every request carries `Connection: close`; the socket is closed in a finally block on
 *   success, HTTP error, timeout, exception and cancel;
 * - a download never reads past [TransferRequest.maxBytes] even if the server sends more.
 *
 * Limits: HTTP/1.1 only; a chunked response body is counted as raw bytes on the wire (chunk
 * framing included) until EOF or the cap; no redirects; no proxy authentication.
 *
 * @param proxyOverride test seam: null = SOCKS proxy at [socksHost]:[socksPort] with remote DNS
 *   (unresolved target address); [Proxy.NO_PROXY] = direct connection.
 */
class HttpProxyMeasurementSource(
    override val connection: ConnectionUnderTest,
    private val socksHost: String = "127.0.0.1",
    private val socksPort: Int,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val proxyOverride: Proxy? = null,
) : MeasurementSource {

    override val capabilities = setOf(
        Capability.CONNECT_TIME, Capability.IDLE_RTT, Capability.DOWNLOAD, Capability.UPLOAD,
        Capability.LOADED_RTT_DOWNLOAD, Capability.LOADED_RTT_UPLOAD,
    )
    override val lossProbeKind = LossProbeKind.APPLICATION_PROBE
    override val bytesPerRttProbe: Long = 1_500
    override val verificationStatus = VerificationStatus.IMPLEMENTED_UNVERIFIED
    val endpointStatus: EndpointStatus =
        if (baseUrl == DEFAULT_BASE_URL) EndpointStatus.UNDOCUMENTED_NOT_OFFICIAL_PUBLIC_API else EndpointStatus.CUSTOM

    private val base = URL(baseUrl).also {
        require(it.protocol == "http" || it.protocol == "https") { "only http/https: $baseUrl" }
    }
    private val cancelled = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val active: MutableSet<Call> = Collections.synchronizedSet(LinkedHashSet())
    private val watchdogLazy = lazy {
        ScheduledThreadPoolExecutor(1) { r -> Thread(r, "netlab-http-watchdog").apply { isDaemon = true } }
            .apply { removeOnCancelPolicy = true }
    }
    private val watchdog: ScheduledExecutorService by watchdogLazy

    /** Number of calls (connections) currently open (for tests and leak diagnostics). */
    val openConnectionCount: Int get() = active.size

    private class Cancelled : IOException("cancelled")
    private class HttpResponse(val code: Int, val contentLength: Long?, val body: InputStream)

    /**
     * One request/response exchange. Registered in [active] and armed with its deadline watchdog
     * BEFORE any blocking operation; [raw] is published the moment the socket object exists (before
     * connect), [ssl] the moment the TLS wrapper exists (before the handshake). [abort] (watchdog or
     * [cancel], any thread) closes the raw TCP socket first, which unblocks SOCKS/TCP connect, TLS
     * handshake, request write, header/body read and upload write, then closes the SSLSocket.
     */
    private class Call {
        @Volatile var raw: Socket? = null
        @Volatile var ssl: SSLSocket? = null
        val aborted = AtomicBoolean(false)
        val deadlineFired = AtomicBoolean(false)
        fun abort() {
            aborted.set(true)
            raw?.let { runCatching { it.close() } }
            ssl?.let { runCatching { it.close() } }
        }
    }

    // ------------------------------------------------------------------ plumbing

    private fun remainingMs(deadlineNanos: Long): Int =
        ((deadlineNanos - System.nanoTime()) / 1_000_000).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()

    /** Throws if the call was aborted (deadline or cancel) - checked after publishing each socket. */
    private fun checkAlive(call: Call) {
        if (call.deadlineFired.get()) throw SocketTimeoutException("deadline")
        if (call.aborted.get() || cancelled.get() || closed.get()) throw Cancelled()
    }

    /**
     * Opens the connection for [call] (through SOCKS unless overridden; TLS for https). Every
     * blocking step here (SOCKS/TCP connect, TLS handshake) is already covered by the call's
     * watchdog and by [cancel], because the sockets are published on [call] before they block.
     */
    private fun open(call: Call, deadlineNanos: Long): Socket {
        val host = base.host
        val port = if (base.port > 0) base.port else base.defaultPort
        val viaSocks = proxyOverride == null
        val raw = Socket(proxyOverride ?: Proxy(Proxy.Type.SOCKS, InetSocketAddress(socksHost, socksPort)))
        call.raw = raw
        checkAlive(call)
        // Unresolved => the SOCKS server resolves the name (remote DNS, through the tunnel).
        raw.connect(
            if (viaSocks) InetSocketAddress.createUnresolved(host, port) else InetSocketAddress(host, port),
            remainingMs(deadlineNanos),
        )
        raw.soTimeout = remainingMs(deadlineNanos)
        raw.tcpNoDelay = true
        checkAlive(call)
        if (base.protocol != "https") return raw
        // TLS settings are unchanged: platform default trust (SSLSocketFactory.getDefault()), SNI from
        // the host name, endpoint identification "HTTPS", plus an explicit hostname verification.
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
        call.ssl = ssl
        checkAlive(call)
        ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        ssl.startHandshake()
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
            throw IOException("TLS hostname verification failed for $host")
        }
        checkAlive(call)
        return ssl
    }

    /**
     * Runs [block] on a fresh connection with a wall-clock deadline of [deadlineMs] that covers the
     * WHOLE call: the watchdog is scheduled and the call registered for [cancel] before the first
     * blocking operation (SOCKS/TCP connect), so it also bounds the TLS handshake, the request write,
     * response headers, body, upload and download. Always closes the sockets. A deadline abort is
     * reported as [SocketTimeoutException].
     */
    private inline fun <T> exchange(deadlineMs: Long, block: (Socket) -> T): T {
        if (cancelled.get() || closed.get()) throw Cancelled()
        val t = deadlineMs.coerceIn(1, Int.MAX_VALUE.toLong())
        val deadlineNanos = System.nanoTime() + t * 1_000_000
        val call = Call()
        active += call
        val task = try {
            watchdog.schedule({ call.deadlineFired.set(true); call.abort() }, t, TimeUnit.MILLISECONDS)
        } catch (e: Throwable) {
            active -= call; throw e
        }
        try {
            if (cancelled.get()) throw Cancelled()
            return block(open(call, deadlineNanos))
        } catch (e: IOException) {
            if (e !is Cancelled && call.deadlineFired.get() && !cancelled.get()) {
                throw SocketTimeoutException("deadline of $t ms reached").apply { initCause(e) }
            }
            throw e
        } finally {
            task.cancel(false)
            call.abort() // raw first: never wait on a TLS close_notify
            active -= call
        }
    }

    private fun writeRequest(out: OutputStream, method: String, path: String, contentLength: Long?) {
        val hostHeader = if (base.port > 0) "${base.host}:${base.port}" else base.host
        val sb = StringBuilder()
            .append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            .append("Host: ").append(hostHeader).append("\r\n")
            .append("User-Agent: HAMIN-NetLab\r\n")
            .append("Accept: */*\r\n")
            .append("Cache-Control: no-store\r\n")
            .append("Connection: close\r\n")
        if (contentLength != null) {
            sb.append("Content-Type: application/octet-stream\r\nContent-Length: ").append(contentLength).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun readLine(i: InputStream, max: Int = 8 * 1024): String {
        val sb = StringBuilder()
        while (sb.length < max) {
            val c = i.read()
            if (c < 0) throw IOException("connection closed in headers")
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
        }
        throw IOException("header line too long")
    }

    private fun readResponse(i: InputStream): HttpResponse {
        val status = readLine(i)
        val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("bad status line")
        var length: Long? = null
        var headers = 0
        while (true) {
            val h = readLine(i)
            if (h.isEmpty()) break
            if (++headers > 100) throw IOException("too many headers")
            if (h.startsWith("content-length:", ignoreCase = true)) length = h.substringAfter(':').trim().toLongOrNull()
        }
        return HttpResponse(code, length, i)
    }

    /** Reads and discards at most [limit] bytes of a body. */
    private fun drain(r: HttpResponse, limit: Long) {
        val cap = minOf(limit, r.contentLength ?: limit)
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (total < cap) {
            if (cancelled.get()) throw Cancelled()
            val n = r.body.read(buf, 0, minOf(buf.size.toLong(), cap - total).toInt()); if (n < 0) break
            total += n
        }
    }

    // ------------------------------------------------------------------ probes

    private fun timedGet(path: String, timeoutMs: Long): ProbeOutcome {
        val t0 = System.nanoTime()
        fun ms() = (System.nanoTime() - t0) / 1e6
        return try {
            exchange(timeoutMs) { s ->
                val input = BufferedInputStream(s.getInputStream())
                writeRequest(s.getOutputStream(), "GET", path, null)
                val r = readResponse(input)
                drain(r, 64L * 1024)
                when {
                    cancelled.get() -> ProbeOutcome.Failed("cancelled")
                    ms() > timeoutMs -> ProbeOutcome.Failed("timeout", timedOut = true)
                    r.code in 200..299 -> ProbeOutcome.Ok(ms())
                    else -> ProbeOutcome.Failed("HTTP ${r.code}")
                }
            }
        } catch (e: Exception) {
            when {
                cancelled.get() || e is Cancelled -> ProbeOutcome.Failed("cancelled")
                e is SocketTimeoutException || ms() >= timeoutMs -> ProbeOutcome.Failed("timeout", timedOut = true)
                else -> ProbeOutcome.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    override fun establish(timeoutMs: Long) = timedGet("/__down?bytes=0", timeoutMs)
    override fun rttProbe(timeoutMs: Long) = timedGet("/__down?bytes=0", timeoutMs)

    // ------------------------------------------------------------------ transfers

    override fun transfer(request: TransferRequest): TransferOutcome {
        val moved = AtomicLong(0)
        val stop = AtomicBoolean(false)
        val samples = Collections.synchronizedList(mutableListOf<ByteSample>())
        val loaded = Collections.synchronizedList(mutableListOf<Double?>())
        val t0 = System.currentTimeMillis()
        fun elapsed() = System.currentTimeMillis() - t0
        val sampler = Thread({
            while (!stop.get()) {
                samples += ByteSample(elapsed(), moved.get())
                try { Thread.sleep(request.sampleIntervalMs) } catch (_: InterruptedException) { break }
            }
        }, "netlab-sampler").apply { isDaemon = true }
        val prober = if (request.probeLoadedRtt) Thread({
            while (!stop.get() && !cancelled.get()) {
                val r = rttProbe(minOf(LOADED_PROBE_TIMEOUT_MS, (request.maxMillis - elapsed()).coerceAtLeast(1)))
                if (stop.get() || cancelled.get()) break
                loaded += (r as? ProbeOutcome.Ok)?.millis
                try { Thread.sleep(request.loadedRttIntervalMs) } catch (_: InterruptedException) { break }
            }
        }, "netlab-loaded-rtt").apply { isDaemon = true }
        else null
        var error: String? = null
        sampler.start(); prober?.start()
        try {
            exchange(request.maxMillis) { s ->
                val input = BufferedInputStream(s.getInputStream(), CHUNK)
                if (request.direction == Direction.DOWNLOAD) {
                    writeRequest(s.getOutputStream(), "GET", "/__down?bytes=${request.maxBytes}", null)
                    val r = readResponse(input)
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    pump(r, moved, request, t0)
                } else {
                    val out = s.getOutputStream()
                    writeRequest(out, "POST", "/__up", request.maxBytes)
                    val buf = ByteArray(CHUNK)
                    while (moved.get() < request.maxBytes && elapsed() < request.maxMillis) {
                        if (cancelled.get()) throw Cancelled()
                        val n = minOf(buf.size.toLong(), request.maxBytes - moved.get()).toInt()
                        out.write(buf, 0, n); moved.addAndGet(n.toLong())
                    }
                    out.flush()
                    if (moved.get() >= request.maxBytes) {
                        val r = readResponse(input)
                        drain(r, 64L * 1024)
                        if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    }
                }
            }
            if (cancelled.get()) error = "cancelled"
        } catch (e: Exception) {
            error = when {
                cancelled.get() || e is Cancelled -> "cancelled"
                e.message?.startsWith("HTTP ") == true -> e.message
                // A time-capped transfer ends with an incomplete body (watchdog/deadline); expected, not an error.
                elapsed() >= request.maxMillis -> null
                else -> e.message ?: e.javaClass.simpleName
            }
        } finally {
            stop.set(true)
            // Abort a loaded-RTT probe still in flight so the join below is prompt.
            synchronized(active) { active.toList() }.forEach { it.abort() }
            sampler.interrupt(); prober?.interrupt()
            sampler.join(1_000); prober?.join(LOADED_PROBE_TIMEOUT_MS + 500)
        }
        samples += ByteSample(elapsed(), moved.get())
        return TransferOutcome(samples.toList(), loaded.toList(), moved.get() + loaded.size * bytesPerRttProbe, error)
    }

    private fun pump(r: HttpResponse, moved: AtomicLong, req: TransferRequest, t0: Long) {
        val buf = ByteArray(CHUNK)
        val limit = minOf(req.maxBytes, r.contentLength ?: req.maxBytes)
        while (moved.get() < limit && System.currentTimeMillis() - t0 < req.maxMillis) {
            if (cancelled.get()) throw Cancelled()
            // Never ask for more than the remaining byte budget, even if the server sends more.
            val want = minOf(buf.size.toLong(), limit - moved.get()).toInt()
            val n = r.body.read(buf, 0, want); if (n < 0) break
            moved.addAndGet(n.toLong())
        }
    }

    override fun cancel() {
        cancelled.set(true)
        synchronized(active) { active.toList() }.forEach { it.abort() }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        cancel()
        if (watchdogLazy.isInitialized()) watchdog.shutdownNow()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://speed.cloudflare.com"
        const val LOADED_PROBE_TIMEOUT_MS = 2_000L
        private const val CHUNK = 64 * 1024
    }
}
