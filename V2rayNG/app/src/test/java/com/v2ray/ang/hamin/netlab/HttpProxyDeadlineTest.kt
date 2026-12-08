package com.v2ray.ang.hamin.netlab

import com.v2ray.ang.hamin.netlab.benchmark.Direction
import com.v2ray.ang.hamin.netlab.benchmark.HttpProxyMeasurementSource
import com.v2ray.ang.hamin.netlab.benchmark.ProbeOutcome
import com.v2ray.ang.hamin.netlab.benchmark.TransferRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * In-JVM server (127.0.0.1, no external network) that stalls a connection at a chosen stage.
 * It counts accepted sockets and sockets it saw the CLIENT close (EOF / reset / failed write).
 */
class StallServer(private val mode: Mode, private val trickleForMs: Long = 4_000) : AutoCloseable {
    enum class Mode {
        /** Read whatever arrives (e.g. a TLS ClientHello), never answer. */
        SILENT,
        /** TLS "slow loris": after the ClientHello, send a handshake record header announcing 12 KiB, then 1 byte / 100 ms. Never a complete ServerHello. */
        TLS_TRICKLE,
        /** HTTP: read the request, send a status line, then one header byte / 100 ms; headers never end. */
        HEADERS_TRICKLE,
    }

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val port: Int get() = server.localPort
    val accepted = AtomicInteger()
    val clientClosed = AtomicInteger()
    private val running = AtomicBoolean(true)
    private val sockets = Collections.synchronizedList(mutableListOf<Socket>())

    init {
        Thread({
            while (running.get()) {
                val s = try { server.accept() } catch (_: IOException) { break }
                accepted.incrementAndGet(); sockets += s
                Thread({ handle(s) }, "stall-conn").apply { isDaemon = true }.start()
            }
        }, "stall-accept").apply { isDaemon = true }.start()
    }

    private fun handle(s: Socket) {
        try {
            val inp = s.getInputStream(); val out = s.getOutputStream()
            when (mode) {
                Mode.SILENT -> { val b = ByteArray(4096); while (running.get()) { if (inp.read(b) < 0) break } }
                Mode.TLS_TRICKLE -> {
                    val b = ByteArray(4096); if (inp.read(b) < 0) return countClose()
                    out.write(byteArrayOf(0x16, 0x03, 0x03, 0x30, 0x00)); out.flush()
                    trickle(out)
                }
                Mode.HEADERS_TRICKLE -> {
                    var last4 = 0
                    while (true) { val c = inp.read(); if (c < 0) return countClose(); last4 = (last4 shl 8) or c; if (last4 == 0x0d0a0d0a) break }
                    out.write("HTTP/1.1 200 OK\r\nX-Slow: ".toByteArray()); out.flush()
                    trickle(out)
                }
            }
            countClose()
        } catch (_: IOException) { countClose() } catch (_: InterruptedException) { }
    }

    /** One byte every 100 ms for at most [trickleForMs] (so a broken client fails the test instead of hanging it). */
    private fun trickle(out: java.io.OutputStream) {
        val end = System.currentTimeMillis() + trickleForMs
        while (running.get() && System.currentTimeMillis() < end) { Thread.sleep(100); out.write('a'.code); out.flush() }
        throw InterruptedException("trickle budget over")
    }

    private fun countClose() { clientClosed.incrementAndGet() }

    fun awaitAllClosed(timeoutMs: Long = 3_000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (accepted.get() > 0 && clientClosed.get() >= accepted.get()) return true; Thread.sleep(10) }
        return accepted.get() > 0 && clientClosed.get() >= accepted.get()
    }

    override fun close() {
        running.set(false); runCatching { server.close() }
        synchronized(sockets) { sockets.forEach { runCatching { it.close() } } }
    }
}

/**
 * In-JVM SOCKS5 server that stalls the SOCKS stage: reads the greeting and never replies
 * ([relayToPort] = null), or replies to the CONNECT only after [replyDelayMs] and then relays every
 * request to 127.0.0.1:[relayToPort] whatever target was asked for.
 */
class StallSocks(private val replyDelayMs: Long = 0, private val relayToPort: Int? = null) : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val port: Int get() = server.localPort
    val accepted = AtomicInteger()
    val clientClosed = AtomicInteger()
    private val all = Collections.synchronizedList(mutableListOf<Socket>())

    init {
        Thread({
            while (true) {
                val c = try { server.accept() } catch (_: IOException) { break }
                accepted.incrementAndGet(); all += c
                Thread({ handle(c) }, "stall-socks").apply { isDaemon = true }.start()
            }
        }, "stall-socks-accept").apply { isDaemon = true }.start()
    }

    private fun handle(c: Socket) {
        try {
            val i = DataInputStream(c.getInputStream()); val o = c.getOutputStream()
            check(i.readUnsignedByte() == 5); i.readFully(ByteArray(i.readUnsignedByte()))
            if (relayToPort == null) { while (i.read() >= 0) { }; clientClosed.incrementAndGet(); return }
            o.write(byteArrayOf(5, 0)); o.flush()
            i.readUnsignedByte(); i.readUnsignedByte(); i.readUnsignedByte()
            when (i.readUnsignedByte()) { 1 -> i.readFully(ByteArray(4)); 3 -> i.readFully(ByteArray(i.readUnsignedByte())); else -> error("atyp") }
            i.readUnsignedShort()
            Thread.sleep(replyDelayMs)
            val target = Socket(InetAddress.getLoopbackAddress(), relayToPort); all += target
            o.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0)); o.flush()
            fun pipe(a: Socket, b: Socket) = Thread({
                runCatching { a.getInputStream().copyTo(b.getOutputStream()) }
                runCatching { b.close() }; runCatching { a.close() }
            }).apply { isDaemon = true }.start()
            pipe(c, target); pipe(target, c)
        } catch (_: Exception) { clientClosed.incrementAndGet() }
    }

    fun awaitAllClosed(timeoutMs: Long = 3_000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (accepted.get() > 0 && clientClosed.get() >= accepted.get()) return true; Thread.sleep(10) }
        return false
    }

    override fun close() { runCatching { server.close() }; synchronized(all) { all.forEach { runCatching { it.close() } } } }
}

/**
 * Review fix 3b: the per-call deadline and cancel cover the WHOLE call, including SOCKS/TCP connect
 * and the TLS handshake, not only the I/O after connect(). In-JVM fakes only; timings are printed
 * ("TIMING ...") so the test log records them.
 */
class HttpProxyDeadlineTest {
    private val closeables = mutableListOf<AutoCloseable>()

    @AfterEach
    fun tearDown() { closeables.reversed().forEach { runCatching { it.close() } } }

    private fun <T : AutoCloseable> T.track() = also { closeables += it }
    private fun HttpProxyMeasurementSource.track() = also { s -> closeables += AutoCloseable { s.close() } }

    private fun direct(url: String) = HttpProxyMeasurementSource(
        Conn(profile("p1", engine = "aether")), socksPort = 1, baseUrl = url, proxyOverride = Proxy.NO_PROXY,
    ).track()

    private fun viaSocks(socksPort: Int, url: String) = HttpProxyMeasurementSource(
        Conn(profile("p1", engine = "aether")), socksHost = "127.0.0.1", socksPort = socksPort, baseUrl = url,
    ).track()

    private inline fun <T> timed(block: () -> T): Pair<T, Long> {
        val t0 = System.nanoTime(); val r = block(); return r to (System.nanoTime() - t0) / 1_000_000
    }

    /** Cancels [s] after [afterMs] on another thread; returns the nanoTime of the cancel. */
    private fun cancelLater(s: HttpProxyMeasurementSource, afterMs: Long): AtomicLong {
        val at = AtomicLong()
        Thread { Thread.sleep(afterMs); at.set(System.nanoTime()); s.cancel() }.apply { isDaemon = true }.start()
        return at
    }

    private fun assertTimedOut(r: ProbeOutcome, ms: Long, deadline: Long, label: String) {
        println("TIMING $label: deadline=$deadline ms, returned after $ms ms, outcome=$r")
        assertTrue(r is ProbeOutcome.Failed && r.timedOut, "$label: expected timeout, got $r")
        assertTrue(ms >= deadline - 50, "$label: returned before the deadline ($ms ms)")
        assertTrue(ms <= deadline + 300, "$label: returned $ms ms for a $deadline ms deadline")
    }

    // ---- TLS handshake ----

    @Test
    fun fix3b_silentTlsHandshakeHitsTheDeadlineAndClosesTheSocket() {
        val srv = StallServer(StallServer.Mode.SILENT).track()
        val s = direct("https://127.0.0.1:${srv.port}")
        val (r, ms) = timed { s.establish(600) }
        assertTimedOut(r, ms, 600, "silent TLS handshake")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed(), "server saw accepted=${srv.accepted} closed=${srv.clientClosed}")
    }

    @Test
    fun fix3b_tricklingTlsHandshakeHitsTheDeadline() {
        // Bytes keep arriving inside the read timeout, so only the wall-clock watchdog can stop the handshake.
        val srv = StallServer(StallServer.Mode.TLS_TRICKLE).track()
        val s = direct("https://127.0.0.1:${srv.port}")
        val (r, ms) = timed { s.rttProbe(600) }
        assertTimedOut(r, ms, 600, "trickling TLS handshake")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed(), "server saw accepted=${srv.accepted} closed=${srv.clientClosed}")
    }

    @Test
    fun fix3b_cancelDuringAStalledTlsHandshakeAbortsPromptly() {
        val srv = StallServer(StallServer.Mode.TLS_TRICKLE).track()
        val s = direct("https://127.0.0.1:${srv.port}")
        val at = cancelLater(s, 300)
        val r = s.establish(10_000)
        val afterCancel = (System.nanoTime() - at.get()) / 1_000_000
        println("TIMING cancel during TLS handshake: returned $afterCancel ms after cancel, outcome=$r")
        assertEquals(ProbeOutcome.Failed("cancelled"), r)
        assertTrue(afterCancel < 500, "returned $afterCancel ms after cancel")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed())
    }

    // ---- SOCKS / TCP connect stage ----

    @Test
    fun fix3b_stalledSocksConnectHitsTheDeadline() {
        val socks = StallSocks().track() // never answers the SOCKS greeting
        val s = viaSocks(socks.port, "http://netlab.test:80")
        val (r, ms) = timed { s.rttProbe(600) }
        assertTimedOut(r, ms, 600, "stalled SOCKS connect")
        assertEquals(0, s.openConnectionCount)
        assertTrue(socks.awaitAllClosed(), "socks saw accepted=${socks.accepted} closed=${socks.clientClosed}")
    }

    @Test
    fun fix3b_cancelDuringAStalledSocksConnectAbortsPromptly() {
        val socks = StallSocks().track()
        val s = viaSocks(socks.port, "http://netlab.test:80")
        val at = cancelLater(s, 300)
        val r = s.rttProbe(10_000)
        val afterCancel = (System.nanoTime() - at.get()) / 1_000_000
        println("TIMING cancel during SOCKS connect: returned $afterCancel ms after cancel, outcome=$r")
        assertEquals(ProbeOutcome.Failed("cancelled"), r)
        assertTrue(afterCancel < 500, "returned $afterCancel ms after cancel")
        assertEquals(0, s.openConnectionCount)
        assertTrue(socks.awaitAllClosed())
    }

    @Test
    fun fix3b_oneDeadlineCoversSocksConnectPlusTlsHandshakeTogether() {
        // SOCKS answers after 500 ms (inside the connect timeout), then the TLS server goes silent.
        // A deadline that restarted after connect() would let the call run ~500 + 800 ms.
        val tls = StallServer(StallServer.Mode.SILENT).track()
        val socks = StallSocks(replyDelayMs = 500, relayToPort = tls.port).track()
        val s = viaSocks(socks.port, "https://netlab.test:443")
        val (r, ms) = timed { s.establish(800) }
        assertTimedOut(r, ms, 800, "SOCKS delay 500 ms + silent TLS")
        assertEquals(0, s.openConnectionCount)
        assertTrue(tls.awaitAllClosed(), "tls server saw accepted=${tls.accepted} closed=${tls.clientClosed}")
    }

    // ---- response headers ----

    @Test
    fun fix3b_stalledResponseHeadersHitTheDeadline() {
        val srv = StallServer(StallServer.Mode.HEADERS_TRICKLE).track()
        val s = direct("http://127.0.0.1:${srv.port}")
        val (r, ms) = timed { s.rttProbe(600) }
        assertTimedOut(r, ms, 600, "trickling response headers")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed())
    }

    @Test
    fun fix3b_cancelDuringStalledResponseHeadersAbortsPromptly() {
        val srv = StallServer(StallServer.Mode.HEADERS_TRICKLE).track()
        val s = direct("http://127.0.0.1:${srv.port}")
        val at = cancelLater(s, 300)
        val r = s.rttProbe(10_000)
        val afterCancel = (System.nanoTime() - at.get()) / 1_000_000
        println("TIMING cancel during response headers: returned $afterCancel ms after cancel, outcome=$r")
        assertEquals(ProbeOutcome.Failed("cancelled"), r)
        assertTrue(afterCancel < 500, "returned $afterCancel ms after cancel")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed())
    }

    // ---- transfers: the deadline also bounds a transfer stuck before its body ----

    @Test
    fun fix3b_transferStuckInTlsHandshakeEndsAtItsTimeCap() {
        val srv = StallServer(StallServer.Mode.TLS_TRICKLE).track()
        val s = direct("https://127.0.0.1:${srv.port}")
        val (out, ms) = timed {
            s.transfer(TransferRequest(Direction.DOWNLOAD, 1_000_000, 700, sampleIntervalMs = 50, probeLoadedRtt = false, loadedRttIntervalMs = 100))
        }
        println("TIMING transfer stuck in TLS handshake: cap=700 ms, returned after $ms ms, error=${out.error}, bytes=${out.samples.last().cumulativeBytes}")
        assertTrue(ms <= 700 + 300, "transfer ran $ms ms for a 700 ms cap")
        assertEquals(0L, out.samples.last().cumulativeBytes)
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed())
    }
}
