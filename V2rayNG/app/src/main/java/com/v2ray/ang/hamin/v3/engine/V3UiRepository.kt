package com.v2ray.ang.hamin.v3.engine

import com.v2ray.ang.hamin.v3.lab.TrialVariable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** Everything the HAMIN AI, Network Lab and Statistics screens read; all of it comes from stored real records. */
data class V3UiState(
    val live: LiveStatus = LiveStatus(),
    val autoEnabled: Boolean = false,
    val events: List<V3Event> = emptyList(),
    val sessions: List<SessionRecord> = emptyList(),
    val labResults: List<LabResultEntry> = emptyList(),
    val labStatus: LabStatus = LabStatus(),
    val memoryEntries: Int = 0,
    val loaded: Boolean = false,
)

/**
 * Read-only state for the app process. The daemon writes; this reads local storage every [POLL_MILLIS] only while a
 * screen collects [state] (it stops [STOP_TIMEOUT_MILLIS] after the last collector leaves), so nothing polls in the
 * background. Actions only post requests that the daemon runs through the existing engine APIs.
 */
object V3UiRepository {
    private const val POLL_MILLIS = 2_000L
    private const val STOP_TIMEOUT_MILLIS = 5_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun read(): V3UiState = V3UiState(
        live = V3Storage.live(),
        autoEnabled = V3Storage.autoEnabled(),
        events = V3Storage.events(),
        sessions = V3Storage.sessions(),
        labResults = V3Storage.labResults(),
        labStatus = V3Storage.labStatus(),
        memoryEntries = AndroidVpnEngine.loadObservations().size,
        loaded = true,
    )

    val state: StateFlow<V3UiState> = flow {
        while (true) {
            emit(read())
            delay(POLL_MILLIS)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), V3UiState())

    fun setAutoEnabled(enabled: Boolean) = V3Storage.setAutoEnabled(enabled)
    fun optimizeNow() = V3Storage.postRequest(V3Request.OPTIMIZE)
    fun checkNow() = V3Storage.postRequest(V3Request.CHECK_NOW)
    fun undoSwitch(previousProfileId: String) = V3Storage.postRequest(V3Request.UNDO_SWITCH, previousProfileId)
    fun runLab(variable: TrialVariable) = V3Storage.postRequest(V3Request.LAB_RUN, variable.name)
    fun stopLab() = V3Storage.postRequest(V3Request.LAB_STOP)
    fun clearHistory() = V3Storage.clearHistory()
    fun clearLab() = V3Storage.clearLab()
    fun serverName(profileId: String): String = AndroidVpnEngine.serverName(profileId)
}
