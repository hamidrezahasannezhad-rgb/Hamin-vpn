package com.v2ray.ang.hamin.v3.engine

import com.v2ray.ang.handler.MmkvManager

/**
 * V3 records in the existing multi-process settings storage, shared by the daemon (writer) and the app (reader).
 * Every list is bounded by [V3StateCodec]. Keys live under the V3 prefix only.
 */
object V3Storage {
    private const val PREFIX = "hamin_v3_"
    const val KEY_LIVE = PREFIX + "live"
    const val KEY_SESSIONS = PREFIX + "sessions"
    const val KEY_EVENTS = PREFIX + "events"
    const val KEY_LAB = PREFIX + "lab_results"
    const val KEY_LAB_STATUS = PREFIX + "lab_status"
    const val KEY_AUTO_ENABLED = PREFIX + "auto_enabled"
    const val KEY_REQUEST = PREFIX + "request"

    private val lock = Any()

    private fun read(key: String): String? = runCatching { MmkvManager.decodeSettingsString(key) }.getOrNull()
    private fun write(key: String, value: String) {
        runCatching { MmkvManager.encodeSettings(key, value) }
    }

    fun live(): LiveStatus = V3StateCodec.decodeLive(read(KEY_LIVE))
    fun saveLive(s: LiveStatus) = write(KEY_LIVE, V3StateCodec.encodeLive(s))

    fun sessions(): List<SessionRecord> = V3StateCodec.decodeSessions(read(KEY_SESSIONS))
    fun addSession(r: SessionRecord) = synchronized(lock) {
        write(KEY_SESSIONS, V3StateCodec.encodeSessions(V3StateCodec.appendBounded(sessions(), r, V3StateCodec.MAX_SESSIONS)))
    }

    fun events(): List<V3Event> = V3StateCodec.decodeEvents(read(KEY_EVENTS))
    fun addEvent(e: V3Event) = synchronized(lock) {
        write(KEY_EVENTS, V3StateCodec.encodeEvents(V3StateCodec.appendBounded(events(), e, V3StateCodec.MAX_EVENTS)))
    }

    fun labResults(): List<LabResultEntry> = V3StateCodec.decodeLab(read(KEY_LAB))
    fun addLabResult(r: LabResultEntry) = synchronized(lock) {
        write(KEY_LAB, V3StateCodec.encodeLab(V3StateCodec.appendBounded(labResults(), r, V3StateCodec.MAX_LAB)))
    }

    fun labStatus(): LabStatus = V3StateCodec.decodeLabStatus(read(KEY_LAB_STATUS))
    fun saveLabStatus(s: LabStatus) = write(KEY_LAB_STATUS, V3StateCodec.encodeLabStatus(s))

    /** Automatic optimization and failover. Off until the user turns it on. */
    fun autoEnabled(): Boolean = runCatching { MmkvManager.decodeSettingsBool(KEY_AUTO_ENABLED, false) }.getOrDefault(false)
    fun setAutoEnabled(enabled: Boolean) {
        runCatching { MmkvManager.encodeSettings(KEY_AUTO_ENABLED, enabled) }
    }

    fun postRequest(kind: String, argument: String = "") =
        write(KEY_REQUEST, V3Request.encode(kind, argument, System.currentTimeMillis()))

    /** Reads and clears the pending request; null when there is none or it is stale. */
    fun takeRequest(nowMillis: Long): V3Request.Parsed? = synchronized(lock) {
        val raw = read(KEY_REQUEST)
        if (raw.isNullOrEmpty()) return null
        write(KEY_REQUEST, "")
        V3Request.decode(raw, nowMillis)
    }

    fun clearHistory() = synchronized(lock) {
        write(KEY_SESSIONS, "")
        write(KEY_EVENTS, "")
    }

    fun clearLab() = synchronized(lock) { write(KEY_LAB, "") }
}
