package com.v2ray.ang.hamin.v3.engine

/**
 * UI-ready, read-only state of the V3 engine and the bounded records it keeps. Everything here is measured or
 * recorded by the daemon process; nothing is a sample value. Only non-secret fields are kept: no server address,
 * credential, link or exit IP (only its country).
 */

/** Why a session ended. */
enum class SessionEndReason { STOPPED, FAILOVER, OPTIMIZER, UNDO, UNKNOWN }

data class SessionRecord(
    val startMillis: Long,
    val endMillis: Long,
    val bytesUp: Long,
    val bytesDown: Long,
    val profileId: String,
    val serverName: String,
    val exitCountry: String?,
    val reason: SessionEndReason,
) {
    val durationMillis: Long get() = (endMillis - startMillis).coerceAtLeast(0L)
}

enum class V3EventKind {
    /** Failover switched to another profile. [V3Event.fromProfileId] is the previous one, so it can be undone. */
    FAILOVER_SWITCH,

    /** Failover found a problem but automatic mode is off, so nothing was changed. */
    FAILOVER_SUGGESTED,

    /** No more failover attempts in this window. */
    FAILOVER_EXHAUSTED,

    /** Uplink grows without any response. */
    NO_RESPONSE,

    /** The exit IP changed during the session. */
    IP_CHANGED,
    OPTIMIZER_KEPT,
    OPTIMIZER_ROLLED_BACK,
    OPTIMIZER_GUARD_REJECTED,

    /** The optimizer could not verify the current route, so it changed nothing. */
    OPTIMIZER_NO_BASELINE,
    UNDO,
}

data class V3Event(
    val atMillis: Long,
    val kind: V3EventKind,
    val fromProfileId: String = "",
    val toProfileId: String = "",
    /** A reason code (enum name or short key), never free text from a network source. */
    val detail: String = "",
)

/** One lab trial: one variable changed, real measurement before and after, then always restored. */
data class LabResultEntry(
    val atMillis: Long,
    val variable: String,
    val candidate: String,
    val baseLatencyMillis: Int?,
    val baseKbps: Int?,
    val baseSuccess: Int,
    val baseSamples: Int,
    val candLatencyMillis: Int?,
    val candKbps: Int?,
    val candSuccess: Int,
    val candSamples: Int,
    val decision: String,
    val reason: String,
)

enum class LabRunState { IDLE, RUNNING, STOPPING, NEEDS_CONNECTION }

data class LabStatus(
    val state: LabRunState = LabRunState.IDLE,
    val variable: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val updatedAtMillis: Long = 0L,
)

/** Latest live reading. [updatedAtMillis] 0 means the monitor has never run. */
data class LiveStatus(
    val running: Boolean = false,
    val health: String = "",
    val failedStage: String = "",
    val flow: String = "",
    val latencyMillis: Int? = null,
    val jitterMillis: Int? = null,
    val throughputKbps: Int? = null,
    val stability: Int? = null,
    val stabilityVerified: Boolean = false,
    val profileId: String = "",
    val serverName: String = "",
    val exitCountry: String? = null,
    val sessionStartMillis: Long = 0L,
    val sessionBytesUp: Long = 0L,
    val sessionBytesDown: Long = 0L,
    val bestProfileId: String = "",
    val optimizerRunning: Boolean = false,
    val updatedAtMillis: Long = 0L,
)

/** Aggregates for the statistics screen, computed from stored sessions only. */
data class HistoryStats(
    val sessions: Int,
    val totalDurationMillis: Long,
    val totalBytesUp: Long,
    val totalBytesDown: Long,
    val failoverEnds: Int,
)

/**
 * Line codec for the stored records. Fields are separated by a unit separator, records by a line break; both are
 * stripped from every text field, so a server name cannot break the format. Bad lines are skipped on read.
 */
object V3StateCodec {
    const val MAX_SESSIONS = 200
    const val MAX_EVENTS = 100
    const val MAX_LAB = 60
    private const val SEP = '\u001F'
    private const val MAX_TEXT = 64

    fun clean(raw: String?): String =
        (raw ?: "").replace(SEP, ' ').replace('\n', ' ').replace('\r', ' ').trim().take(MAX_TEXT)

    private fun join(vararg fields: Any?): String = fields.joinToString(SEP.toString()) { f ->
        when (f) {
            null -> ""
            is String -> clean(f)
            else -> f.toString()
        }
    }

    private fun lines(text: String?): List<List<String>> =
        if (text.isNullOrBlank()) emptyList() else text.lineSequence().filter { it.isNotBlank() }.map { it.split(SEP) }.toList()

    private fun intOrNull(s: String): Int? = if (s.isEmpty()) null else s.toIntOrNull()

    /** Appends [item] and keeps the newest [max] entries, oldest first. */
    fun <T> appendBounded(list: List<T>, item: T, max: Int): List<T> {
        val all = list + item
        return if (all.size > max) all.subList(all.size - max, all.size).toList() else all
    }

    fun encodeSessions(list: List<SessionRecord>): String = list.joinToString("\n") {
        join(it.startMillis, it.endMillis, it.bytesUp, it.bytesDown, it.profileId, it.serverName, it.exitCountry, it.reason.name)
    }

    fun decodeSessions(text: String?): List<SessionRecord> = lines(text).mapNotNull { p ->
        if (p.size != 8) return@mapNotNull null
        val start = p[0].toLongOrNull() ?: return@mapNotNull null
        val end = p[1].toLongOrNull() ?: return@mapNotNull null
        val up = p[2].toLongOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
        val down = p[3].toLongOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
        if (end < start) return@mapNotNull null
        val reason = enumValues<SessionEndReason>().firstOrNull { it.name == p[7] } ?: SessionEndReason.UNKNOWN
        SessionRecord(start, end, up, down, p[4], p[5], p[6].ifEmpty { null }, reason)
    }

    fun encodeEvents(list: List<V3Event>): String = list.joinToString("\n") {
        join(it.atMillis, it.kind.name, it.fromProfileId, it.toProfileId, it.detail)
    }

    fun decodeEvents(text: String?): List<V3Event> = lines(text).mapNotNull { p ->
        if (p.size != 5) return@mapNotNull null
        val at = p[0].toLongOrNull() ?: return@mapNotNull null
        val kind = enumValues<V3EventKind>().firstOrNull { it.name == p[1] } ?: return@mapNotNull null
        V3Event(at, kind, p[2], p[3], p[4])
    }

    fun encodeLab(list: List<LabResultEntry>): String = list.joinToString("\n") {
        join(
            it.atMillis, it.variable, it.candidate, it.baseLatencyMillis, it.baseKbps, it.baseSuccess, it.baseSamples,
            it.candLatencyMillis, it.candKbps, it.candSuccess, it.candSamples, it.decision, it.reason,
        )
    }

    fun decodeLab(text: String?): List<LabResultEntry> = lines(text).mapNotNull { p ->
        if (p.size != 13) return@mapNotNull null
        val at = p[0].toLongOrNull() ?: return@mapNotNull null
        LabResultEntry(
            at, p[1], p[2], intOrNull(p[3]), intOrNull(p[4]), p[5].toIntOrNull() ?: 0, p[6].toIntOrNull() ?: 0,
            intOrNull(p[7]), intOrNull(p[8]), p[9].toIntOrNull() ?: 0, p[10].toIntOrNull() ?: 0, p[11], p[12],
        )
    }

    fun encodeLive(s: LiveStatus): String = join(
        s.running, s.health, s.failedStage, s.flow, s.latencyMillis, s.jitterMillis, s.throughputKbps, s.stability,
        s.stabilityVerified, s.profileId, s.serverName, s.exitCountry, s.sessionStartMillis, s.sessionBytesUp,
        s.sessionBytesDown, s.bestProfileId, s.optimizerRunning, s.updatedAtMillis,
    )

    fun decodeLive(text: String?): LiveStatus {
        val p = lines(text).firstOrNull() ?: return LiveStatus()
        if (p.size != 18) return LiveStatus()
        return LiveStatus(
            running = p[0] == "true",
            health = p[1],
            failedStage = p[2],
            flow = p[3],
            latencyMillis = intOrNull(p[4]),
            jitterMillis = intOrNull(p[5]),
            throughputKbps = intOrNull(p[6]),
            stability = intOrNull(p[7]),
            stabilityVerified = p[8] == "true",
            profileId = p[9],
            serverName = p[10],
            exitCountry = p[11].ifEmpty { null },
            sessionStartMillis = p[12].toLongOrNull() ?: 0L,
            sessionBytesUp = p[13].toLongOrNull() ?: 0L,
            sessionBytesDown = p[14].toLongOrNull() ?: 0L,
            bestProfileId = p[15],
            optimizerRunning = p[16] == "true",
            updatedAtMillis = p[17].toLongOrNull() ?: 0L,
        )
    }

    fun encodeLabStatus(s: LabStatus): String = join(s.state.name, s.variable, s.done, s.total, s.updatedAtMillis)

    fun decodeLabStatus(text: String?): LabStatus {
        val p = lines(text).firstOrNull() ?: return LabStatus()
        if (p.size != 5) return LabStatus()
        val state = enumValues<LabRunState>().firstOrNull { it.name == p[0] } ?: return LabStatus()
        return LabStatus(state, p[1], p[2].toIntOrNull() ?: 0, p[3].toIntOrNull() ?: 0, p[4].toLongOrNull() ?: 0L)
    }

    fun stats(sessions: List<SessionRecord>): HistoryStats = HistoryStats(
        sessions = sessions.size,
        totalDurationMillis = sessions.sumOf { it.durationMillis },
        totalBytesUp = sessions.sumOf { it.bytesUp },
        totalBytesDown = sessions.sumOf { it.bytesDown },
        failoverEnds = sessions.count { it.reason == SessionEndReason.FAILOVER },
    )

    /**
     * Daily traffic for the chart: total bytes (up + down) per local day for the last [days] days, oldest first.
     * [dayOf] maps a time to its day number (for example days since epoch in the local zone).
     */
    fun dailyBytes(sessions: List<SessionRecord>, todayIndex: Long, days: Int, dayOf: (Long) -> Long): List<Long> {
        val out = LongArray(days)
        for (s in sessions) {
            val idx = days - 1 - (todayIndex - dayOf(s.startMillis)).toInt()
            if (idx in 0 until days) out[idx] += s.bytesUp + s.bytesDown
        }
        return out.toList()
    }
}

/** Requests from the app process to the daemon, passed through settings storage as "kind|argument|time". */
object V3Request {
    const val OPTIMIZE = "optimize"
    const val LAB_RUN = "lab_run"
    const val LAB_STOP = "lab_stop"
    const val UNDO_SWITCH = "undo_switch"
    const val CHECK_NOW = "check_now"

    /** Requests older than this are ignored, so a stale tap never acts on a later connection. */
    const val MAX_AGE_MILLIS = 2 * 60_000L

    fun encode(kind: String, argument: String, atMillis: Long): String =
        listOf(kind, V3StateCodec.clean(argument).replace('|', '_'), atMillis.toString()).joinToString("|")

    data class Parsed(val kind: String, val argument: String, val atMillis: Long)

    fun decode(text: String?, nowMillis: Long): Parsed? {
        if (text.isNullOrBlank()) return null
        val p = text.split('|')
        if (p.size != 3) return null
        val at = p[2].toLongOrNull() ?: return null
        if (nowMillis - at > MAX_AGE_MILLIS || at - nowMillis > 5_000L) return null
        if (p[0] !in setOf(OPTIMIZE, LAB_RUN, LAB_STOP, UNDO_SWITCH, CHECK_NOW)) return null
        return Parsed(p[0], p[1], at)
    }
}
