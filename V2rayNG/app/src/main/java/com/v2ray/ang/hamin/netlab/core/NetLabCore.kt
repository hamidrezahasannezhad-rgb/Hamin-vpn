package com.v2ray.ang.hamin.netlab.core

/**
 * Engine-agnostic building blocks shared by the HAMIN NetLab modules (benchmark, optimizer,
 * ipmanager). Nothing in this package knows about Aether, Xray or any other engine: an engine
 * plugs in by describing its profile as a [ProfileRef] and by providing measurement adapters.
 */

/** Identifies one connection profile of one engine, at one config revision. */
data class ProfileRef(
    /** Engine id, e.g. "aether", "xray", "hysteria2". Free-form so new engines need no change here. */
    val engine: String,
    /** Stable id of the profile inside the app (e.g. the server GUID). */
    val profileId: String,
    /** Version/hash of the effective config; results from different versions are not mixed silently. */
    val configVersion: String,
    val displayName: String = profileId,
    /** Version of the engine binary/library, when known. */
    val engineVersion: String? = null,
)

/** Anything that can be measured: an established (or establishable) tunnel for one profile. */
interface ConnectionUnderTest {
    val profile: ProfileRef
}

/** Why a metric has no value. A metric is never defaulted to 0 or fabricated. */
enum class UnavailableReason {
    /** The measurement source cannot measure this at all (capability missing). */
    NOT_SUPPORTED_BY_SOURCE,
    /** Measured, but too few valid samples to be trustworthy. */
    INSUFFICIENT_SAMPLES,
    /** Every attempt failed (timeouts, errors). */
    ALL_ATTEMPTS_FAILED,
    /** The time or data budget ran out before this phase. */
    BUDGET_EXHAUSTED,
    /** An earlier phase failed (e.g. no connection), so this one was not attempted. */
    NOT_ATTEMPTED,
    /** The platform could not tell us (e.g. network type permission missing). */
    PLATFORM_UNKNOWN,
}

/** A value that is either measured or explicitly unavailable with a reason. */
sealed class Metric<out T> {
    data class Available<T>(val value: T) : Metric<T>()
    data class Unavailable(val reason: UnavailableReason, val detail: String? = null) : Metric<Nothing>()

    fun valueOrNull(): T? = (this as? Available<T>)?.value
    val isAvailable: Boolean get() = this is Available

    companion object {
        fun <T> of(value: T?, reasonIfNull: UnavailableReason, detail: String? = null): Metric<T> =
            if (value != null) Available(value) else Unavailable(reasonIfNull, detail)
    }
}

enum class Confidence { LOW, MEDIUM, HIGH }

/** Injectable clock so all time-dependent logic is deterministic under test. */
interface NetLabClock {
    /** Wall-clock epoch millis, for timestamps. */
    fun nowEpochMillis(): Long
    /** Monotonic millis, for durations and budgets. */
    fun monotonicMillis(): Long

    object System : NetLabClock {
        override fun nowEpochMillis(): Long = java.lang.System.currentTimeMillis()
        override fun monotonicMillis(): Long = java.lang.System.nanoTime() / 1_000_000
    }
}

/**
 * Cooperative cancellation shared by a caller and a long-running blocking NetLab operation.
 * [cancel] is idempotent and thread-safe; listeners registered with [onCancel] run once, on the
 * cancelling thread (or immediately if already cancelled). Listeners are used to close sockets so
 * that blocking reads/writes abort instead of waiting for a timeout.
 */
class NetLabCancellation {
    private val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    val isCancelled: Boolean get() = cancelled.get()

    fun cancel() {
        if (cancelled.compareAndSet(false, true)) listeners.forEach { runCatching { it() } }
    }

    /** Registers [action]; returns a handle that unregisters it. */
    fun onCancel(action: () -> Unit): AutoCloseable {
        val ran = java.util.concurrent.atomic.AtomicBoolean(false)
        val once: () -> Unit = { if (ran.compareAndSet(false, true)) action() }
        listeners += once
        if (isCancelled) runCatching { once() }
        return AutoCloseable { listeners.remove(once) }
    }
}
