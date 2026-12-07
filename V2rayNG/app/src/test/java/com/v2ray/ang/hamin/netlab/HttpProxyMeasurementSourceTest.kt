package com.v2ray.ang.hamin.netlab

import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkConfig
import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkEngine
import com.v2ray.ang.hamin.netlab.benchmark.BenchmarkOutcome
import com.v2ray.ang.hamin.netlab.benchmark.Capability
import com.v2ray.ang.hamin.netlab.benchmark.Direction
import com.v2ray.ang.hamin.netlab.benchmark.EndpointStatus
import com.v2ray.ang.hamin.netlab.benchmark.HttpProxyMeasurementSource
import com.v2ray.ang.hamin.netlab.benchmark.LossProbeKind
import com.v2ray.ang.hamin.netlab.benchmark.MeasurementSource
import com.v2ray.ang.hamin.netlab.benchmark.ProbeOutcome
import com.v2ray.ang.hamin.netlab.benchmark.RunContext
import com.v2ray.ang.hamin.netlab.benchmark.RunStatus
import com.v2ray.ang.hamin.netlab.benchmark.TransferOutcome
import com.v2ray.ang.hamin.netlab.benchmark.TransferRequest
import com.v2ray.ang.hamin.netlab.benchmark.VerificationStatus
import com.v2ray.ang.hamin.netlab.benchmark.runCancellable
import com.v2ray.ang.hamin.netlab.core.NetLabCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * In-JVM fake HTTP/1.1 server on 127.0.0.1 (no external network). It counts accepted sockets and
 * sockets the CLIENT closed (server keeps its side open after responding and waits for EOF), so a
 * leaked / pooled client connection shows up as accepted - clientClosed > 0.
 */
class FakeHttpServer : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val port: Int get() = server.localPort
    val accepted = AtomicInteger()
    val clientClosed = AtomicInteger()
    val bytesSent = AtomicLong()
    private val sockets = java.util.Collections.synchronizedList(mutableListOf<Socket>())
    private val running = AtomicBoolean(true)

    @Volatile var hang = false                 // read request, never answer
    @Volatile var status = 200
    @Volatile var downOverrideBytes: Long? = null // ignore ?bytes=N and send this many
    @Volatile var chunkBytes = 16 * 1024
    @Volatile var chunkDelayMs = 0L
    @Volatile var stallAfterFirstChunk = false // send one chunk, then nothing
    @Volatile var uploadStall = false          // never read the POST body

    init {
        Thread({
            while (running.get()) {
                val s = try { server.accept() } catch (_: IOException) { break }
                accepted.incrementAndGet(); sockets += s
                Thread({ handle(s) }, "fake-http-conn").apply { isDaemon = true }.start()
            }
        }, "fake-http-accept").apply { isDaemon = true }.start()
    }

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = i.read(); if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
        }
    }

    private fun handle(s: Socket) {
        try {
            val inp = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()
            val requestLine = readLine(inp) ?: return countClose()
            var contentLength = 0L
            while (true) {
                val h = readLine(inp) ?: return countClose()
                if (h.isEmpty()) break
                if (h.lowercase().startsWith("content-length:")) contentLength = h.substringAfter(':').trim().toLong()
            }
            val target = requestLine.split(' ')[1]
            if (hang) return awaitClientClose(inp)
            if (requestLine.startsWith("POST")) {
                if (uploadStall) return awaitSocketGone(s)
                var left = contentLength; val buf = ByteArray(64 * 1024)
                while (left > 0) { val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) return countClose(); left -= n }
                out.write("HTTP/1.1 $status X\r\nContent-Length: 0\r\n\r\n".toByteArray()); out.flush()
                return awaitClientClose(inp)
            }
            val asked = Regex("bytes=(\\d+)").find(target)?.groupValues?.get(1)?.toLong() ?: 0L
            val n = if (status != 200) 5L else downOverrideBytes ?: asked
            out.write("HTTP/1.1 $status X\r\nContent-Length: $n\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
            out.flush()
            var sent = 0L; val chunk = ByteArray(chunkBytes)
            var first = true
            while (sent < n && running.get()) {
                if (!first && stallAfterFirstChunk) { awaitClientClose(inp); return }
                val k = minOf(chunk.size.toLong(), n - sent).toInt()
                out.write(chunk, 0, k); out.flush(); sent += k; bytesSent.addAndGet(k.toLong()); first = false
                if (chunkDelayMs > 0) Thread.sleep(chunkDelayMs)
            }
            awaitClientClose(inp)
        } catch (_: IOException) {
            countClose() // reset / broken pipe: the client went away
        } catch (_: InterruptedException) {
        }
    }

    private fun countClose() { clientClosed.incrementAndGet() }

    /** Server side stays open; counts the socket once the client closes it (EOF / reset). */
    private fun awaitClientClose(inp: InputStream) {
        try {
            val buf = ByteArray(4096)
            while (running.get()) { if (inp.read(buf) < 0) break }
            countClose()
        } catch (_: SocketTimeoutException) {
        } catch (_: IOException) { countClose() }
    }

    private fun awaitSocketGone(s: Socket) {
        while (running.get() && !s.isClosed) Thread.sleep(20)
    }

    /** Waits until every accepted socket was closed by the client. */
    fun awaitAllClosed(timeoutMs: Long = 3_000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (clientClosed.get() >= accepted.get()) return true
            Thread.sleep(10)
        }
        return clientClosed.get() >= accepted.get()
    }

    override fun close() {
        running.set(false)
        runCatching { server.close() }
        synchronized(sockets) { sockets.forEach { runCatching { it.close() } } }
    }
}

/**
 * Minimal in-JVM SOCKS5 relay (no auth, CONNECT only). Records the address type and host the
 * client asked for, so a test can check that the target name is resolved by the proxy (remote DNS).
 */
class FakeSocks5Relay : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val port: Int get() = server.localPort
    val requests = java.util.Collections.synchronizedList(mutableListOf<Pair<Int, String>>()) // (ATYP, host)
    private val all = java.util.Collections.synchronizedList(mutableListOf<Socket>())

    init {
        Thread({
            while (true) {
                val c = try { server.accept() } catch (_: IOException) { break }
                all += c
                Thread({ runCatching { handle(c) } }, "fake-socks").apply { isDaemon = true }.start()
            }
        }, "fake-socks-accept").apply { isDaemon = true }.start()
    }

    private fun handle(c: Socket) {
        val i = java.io.DataInputStream(c.getInputStream()); val o = c.getOutputStream()
        check(i.readUnsignedByte() == 5); val n = i.readUnsignedByte(); i.readFully(ByteArray(n))
        o.write(byteArrayOf(5, 0)); o.flush()
        check(i.readUnsignedByte() == 5); check(i.readUnsignedByte() == 1); i.readUnsignedByte()
        val atyp = i.readUnsignedByte()
        val host = when (atyp) {
            1 -> ByteArray(4).also { i.readFully(it) }.joinToString(".") { (it.toInt() and 0xff).toString() }
            3 -> String(ByteArray(i.readUnsignedByte()).also { i.readFully(it) })
            else -> error("atyp $atyp")
        }
        val port = i.readUnsignedShort()
        requests += atyp to host
        val target = Socket(if (host == "netlab.test") "127.0.0.1" else host, port)
        all += target
        o.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0)); o.flush()
        fun pipe(a: Socket, b: Socket) = Thread({
            runCatching { a.getInputStream().copyTo(b.getOutputStream()) }
            runCatching { b.shutdownOutput() }
        }).apply { isDaemon = true }.start()
        pipe(c, target); pipe(target, c)
    }

    override fun close() {
        runCatching { server.close() }
        synchronized(all) { all.forEach { runCatching { it.close() } } }
    }
}

class HttpProxyMeasurementSourceTest {
    private val servers = mutableListOf<FakeHttpServer>()
    private val sources = mutableListOf<HttpProxyMeasurementSource>()

    @AfterEach
    fun tearDown() { sources.forEach { it.close() }; servers.forEach { it.close() } }

    private fun server() = FakeHttpServer().also { servers += it }
    private fun source(srv: FakeHttpServer) = HttpProxyMeasurementSource(
        Conn(profile("p1", engine = "aether")), socksPort = 1, baseUrl = "http://127.0.0.1:${srv.port}",
        proxyOverride = Proxy.NO_PROXY,
    ).also { sources += it }

    private fun req(dir: Direction, maxBytes: Long, maxMillis: Long, loaded: Boolean = false) =
        TransferRequest(dir, maxBytes, maxMillis, sampleIntervalMs = 50, probeLoadedRtt = loaded, loadedRttIntervalMs = 100)

    private inline fun <T> timed(block: () -> T): Pair<T, Long> {
        val t0 = System.nanoTime(); val r = block(); return r to (System.nanoTime() - t0) / 1_000_000
    }

    // ---- 4(a) status ----

    @Test
    fun fix4a_statusIsImplementedUnverifiedAndCloudflareEndpointsAreMarkedUndocumented() {
        val s = HttpProxyMeasurementSource(Conn(profile("p1")), socksPort = 10808).also { sources += it }
        assertEquals(VerificationStatus.IMPLEMENTED_UNVERIFIED, s.verificationStatus)
        assertEquals(EndpointStatus.UNDOCUMENTED_NOT_OFFICIAL_PUBLIC_API, s.endpointStatus)
        assertEquals(EndpointStatus.CUSTOM, source(server()).endpointStatus)
    }

    @Test
    fun fix4b_trafficGoesThroughSocksWithRemoteDnsByDefault() {
        val srv = server()
        FakeSocks5Relay().use { socks ->
            // "netlab.test" does not resolve locally; only the relay maps it, so success proves remote DNS.
            val s = HttpProxyMeasurementSource(Conn(profile("p1")), socksHost = "127.0.0.1", socksPort = socks.port,
                baseUrl = "http://netlab.test:${srv.port}").also { sources += it }
            assertTrue(s.rttProbe(2_000) is ProbeOutcome.Ok)
            assertEquals(3 to "netlab.test", socks.requests.single())
            val out = s.transfer(req(Direction.DOWNLOAD, 200_000, 3_000))
            assertNull(out.error); assertEquals(200_000, out.samples.last().cumulativeBytes)
            assertEquals(0, s.openConnectionCount)
        }
    }

    // ---- timeouts ----

    @Test
    fun fix4b_probeTimeoutFiresOnSilentServerAndConnectionIsClosed() {
        val srv = server().apply { hang = true }
        val s = source(srv)
        val (r, ms) = timed { s.rttProbe(300) }
        assertTrue(r is ProbeOutcome.Failed && r.timedOut, "expected timeout, got $r")
        assertTrue(ms < 1_500, "timeout took $ms ms")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed(), "server saw ${srv.accepted} accepted, ${srv.clientClosed} closed")
    }

    @Test
    fun fix4b_deadlineWatchdogStopsTricklingDownloadAtItsCap() {
        // Each chunk arrives within the read timeout, so only a wall-clock deadline can stop this.
        val srv = server().apply { downOverrideBytes = 10_000_000; chunkBytes = 1024; chunkDelayMs = 500 }
        val s = source(srv)
        val (out, ms) = timed { s.transfer(req(Direction.DOWNLOAD, 10_000_000, 600)) }
        assertTrue(ms < 950, "transfer ran $ms ms past a 600 ms cap")
        assertNull(out.error, "time-capped end is not an error")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed())
    }

    // ---- cancellation ----

    @Test
    fun fix4b_cancelAbortsABlockedDownloadReadPromptly() {
        // One chunk, then the server goes silent: the client is stuck inside read() (read timeout 10 s).
        val srv = server().apply { downOverrideBytes = 10_000_000; stallAfterFirstChunk = true }
        val s = source(srv)
        val cancelAt = AtomicLong()
        Thread { Thread.sleep(300); cancelAt.set(System.nanoTime()); s.cancel() }.start()
        val out = s.transfer(req(Direction.DOWNLOAD, 10_000_000, 10_000))
        val afterCancelMs = (System.nanoTime() - cancelAt.get()) / 1_000_000
        assertEquals("cancelled", out.error)
        assertTrue(afterCancelMs < 500, "transfer returned $afterCancelMs ms after cancel")
        assertTrue(out.samples.last().cumulativeBytes > 0)
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed())
        // A cancelled source refuses further work.
        assertEquals(ProbeOutcome.Failed("cancelled"), s.rttProbe(500))
    }

    @Test
    fun fix4b_cancelAbortsABlockedUploadWritePromptly() {
        // The server never reads the body, so the client's write() blocks once socket buffers fill.
        val srv = server().apply { uploadStall = true }
        val s = source(srv)
        val cancelAt = AtomicLong()
        Thread { Thread.sleep(400); cancelAt.set(System.nanoTime()); s.cancel() }.start()
        val out = s.transfer(req(Direction.UPLOAD, 500_000_000, 10_000))
        val afterCancelMs = (System.nanoTime() - cancelAt.get()) / 1_000_000
        assertEquals("cancelled", out.error)
        assertTrue(afterCancelMs < 500, "upload returned $afterCancelMs ms after cancel")
        assertEquals(0, s.openConnectionCount)
    }

    @Test
    fun fix4b_cancelDuringDownloadWithLoadedProbesStopsEverything() {
        val srv = server().apply { downOverrideBytes = 100_000_000; chunkDelayMs = 20 }
        val s = source(srv)
        Thread { Thread.sleep(300); s.cancel() }.start()
        val (out, ms) = timed { s.transfer(req(Direction.DOWNLOAD, 100_000_000, 10_000, loaded = true)) }
        assertEquals("cancelled", out.error)
        assertTrue(ms < 1_200, "took $ms ms")
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed(), "accepted=${srv.accepted} closed=${srv.clientClosed}")
    }

    // ---- resource closing ----

    @Test
    fun fix4b_connectionsAreClosedOnSuccessHttpErrorTimeoutAndCompletedTransfers() {
        val srv = server()
        val s = source(srv)
        assertTrue(s.rttProbe(2_000) is ProbeOutcome.Ok)
        assertTrue(s.establish(2_000) is ProbeOutcome.Ok)
        srv.status = 500
        assertEquals(ProbeOutcome.Failed("HTTP 500"), s.rttProbe(2_000))
        srv.status = 200
        val down = s.transfer(req(Direction.DOWNLOAD, 300_000, 5_000))
        assertNull(down.error); assertEquals(300_000, down.samples.last().cumulativeBytes)
        val up = s.transfer(req(Direction.UPLOAD, 300_000, 5_000))
        assertNull(up.error); assertEquals(300_000, up.samples.last().cumulativeBytes)
        srv.hang = true
        assertTrue((s.rttProbe(200) as ProbeOutcome.Failed).timedOut)
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed(), "accepted=${srv.accepted} closed=${srv.clientClosed}")
        assertEquals(6, srv.accepted.get())
    }

    // ---- byte budget ----

    @Test
    fun fix4b_byteBudgetCapStopsDownloadEvenIfServerSendsMore() {
        val srv = server().apply { downOverrideBytes = 5_000_000 } // ignores ?bytes=
        val s = source(srv)
        val out = s.transfer(req(Direction.DOWNLOAD, 100_000, 5_000))
        assertNull(out.error)
        assertEquals(100_000, out.samples.last().cumulativeBytes)
        assertEquals(100_000, out.bytesConsumed)
        assertEquals(0, s.openConnectionCount)
        assertTrue(srv.awaitAllClosed())
    }

    @Test
    fun fix4b_byteBudgetCapStopsUploadExactly() {
        val srv = server()
        val s = source(srv)
        val out = s.transfer(req(Direction.UPLOAD, 200_001, 5_000))
        assertNull(out.error)
        assertEquals(200_001, out.samples.last().cumulativeBytes)
    }
}

/** Source whose blocking calls ignore their timeouts and only return when cancel() is called. */
private class StubbornSource(val blockIn: String) : MeasurementSource {
    override val connection = Conn(profile("p1"))
    override val capabilities = Capability.values().toSet()
    override val lossProbeKind = LossProbeKind.APPLICATION_PROBE
    override val bytesPerRttProbe = 1_000L
    override val verificationStatus = VerificationStatus.TEST_FAKE
    val released = CountDownLatch(1)
    val cancels = AtomicInteger()
    val closed = AtomicBoolean(false)
    val timeouts = mutableListOf<Long>()
    private fun block(what: String): Boolean {
        if (what != blockIn) return false
        released.await(30, TimeUnit.SECONDS); return true
    }
    override fun establish(timeoutMs: Long): ProbeOutcome =
        if (block("establish")) ProbeOutcome.Failed("cancelled") else ProbeOutcome.Ok(10.0)
    override fun rttProbe(timeoutMs: Long): ProbeOutcome {
        timeouts += timeoutMs
        return if (block("rtt")) ProbeOutcome.Failed("cancelled") else ProbeOutcome.Ok(10.0)
    }
    override fun transfer(request: TransferRequest) = TransferOutcome(emptyList(), emptyList(), 0, "n/a")
    override fun cancel() { cancels.incrementAndGet(); released.countDown() }
    override fun close() { closed.set(true) }
}

class BenchmarkEngineStopTest {
    private val ctx = RunContext(userInitiated = true, appInForeground = true, userConsentedToDataUse = true)

    @Test
    fun fix4b_engineDeadlineWatchdogCancelsASourceThatIgnoresTimeouts() {
        val src = StubbornSource("establish")
        val engine = BenchmarkEngine(BenchmarkConfig(maxTotalMillis = 200, deadlineGraceMillis = 100))
        val t0 = System.nanoTime()
        val r = (engine.run(src, ctx, FakeEnv) as BenchmarkOutcome.Ran).result
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(RunStatus.CANCELLED, r.status)
        assertTrue(ms < 1_500, "run took $ms ms")
        assertTrue(r.notes.any { it.contains("overall deadline") }, r.notes.toString())
        assertTrue(src.cancels.get() >= 1)
        assertTrue(src.closed.get(), "source must be closed in finally")
    }

    @Test
    fun fix4b_callerCancellationStopsTheRunAndClosesTheSource() {
        val src = StubbornSource("rtt")
        val token = NetLabCancellation()
        Thread { Thread.sleep(200); token.cancel() }.start()
        val t0 = System.nanoTime()
        val r = (BenchmarkEngine().run(src, ctx, FakeEnv, token) as BenchmarkOutcome.Ran).result
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(RunStatus.CANCELLED, r.status)
        assertTrue(ms < 1_500, "run took $ms ms")
        assertTrue(r.notes.any { it.contains("cancelled by the caller") }, r.notes.toString())
        assertEquals(1, src.timeouts.size, "no further probes after cancel")
        assertTrue(src.closed.get())
    }

    @Test
    fun fix4b_coroutineCancellationCancelsTheBlockingRun() = runBlocking {
        val src = StubbornSource("rtt")
        val job = async(Dispatchers.Default) { BenchmarkEngine().runCancellable(src, ctx, FakeEnv) }
        delay(200)
        val t0 = System.nanoTime()
        job.cancel()
        val thrown = runCatching { job.await() }.exceptionOrNull()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(thrown is CancellationException, "got $thrown")
        assertTrue(ms < 1_000, "cancel took $ms ms")
        assertTrue(src.cancels.get() >= 1)
        assertTrue(src.closed.get())
    }

    @Test
    fun fix4b_idleProbeTimeoutNeverExceedsRemainingRunTime() {
        val clock = FakeClock()
        val src = object : MeasurementSource by StubbornSource("none") {
            val seen = mutableListOf<Long>()
            override fun establish(timeoutMs: Long): ProbeOutcome { clock.advance(800); return ProbeOutcome.Ok(800.0) }
            override fun rttProbe(timeoutMs: Long): ProbeOutcome { seen += timeoutMs; clock.advance(100); return ProbeOutcome.Ok(100.0) }
        }
        BenchmarkEngine(BenchmarkConfig(maxTotalMillis = 1_000, probeTimeoutMs = 2_000), clock).run(src, ctx, FakeEnv)
        assertTrue(src.seen.isNotEmpty())
        assertTrue(src.seen.first() <= 200, "first idle probe got timeout ${src.seen.first()} with 200 ms left")
        assertTrue(src.seen.all { it <= 200 })
    }

    @Test
    fun fix4a_resultNotesCarryTheSourceVerificationStatus() {
        val r = (BenchmarkEngine().run(StubbornSource("none"), ctx, FakeEnv) as BenchmarkOutcome.Ran).result
        assertTrue(r.notes.any { it.contains("TEST_FAKE") }, r.notes.toString())
    }
}
