package com.v2ray.ang.hamin.netlab.benchmark

import com.v2ray.ang.hamin.netlab.core.NetLabCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coroutine adapter for [BenchmarkEngine.run]. Cancelling the calling coroutine cancels the run:
 * the [NetLabCancellation] fires, the source closes its sockets so blocking I/O aborts, and the
 * worker thread is interrupted. Rethrows the CancellationException as usual.
 */
suspend fun BenchmarkEngine.runCancellable(
    source: MeasurementSource,
    context: RunContext,
    environment: EnvironmentProvider,
): BenchmarkOutcome = coroutineScope {
    val token = NetLabCancellation()
    val finished = AtomicBoolean(false)
    val watcher = launch {
        try { awaitCancellation() } finally { if (!finished.get()) token.cancel() }
    }
    try {
        runInterruptible(Dispatchers.IO) { run(source, context, environment, token) }
    } finally {
        finished.set(true)
        watcher.cancel()
    }
}
