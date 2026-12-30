package com.v2ray.ang.vm

import com.v2ray.ang.hamin.v3.select.BestConnectFailure

/** HAMIN: what the "connect best" card shows. Built only from real test and connection results. */
data class BestConnectUiState(
    val phase: Phase,
    /** Profiles in the real-delay round. */
    val testCount: Int = 0,
    val attempt: Int = 0,
    val maxAttempts: Int = 0,
    /** Name of the profile being connected, or the one connected. */
    val serverName: String = "",
    /** Effective real delay of the chosen profile, ms; 0 when not known yet. */
    val latencyMillis: Int = 0,
    val failure: BestConnectFailure? = null,
) {
    enum class Phase { Testing, Connecting, Verifying, Connected, Failed, Cancelled }

    val running: Boolean get() = phase == Phase.Testing || phase == Phase.Connecting || phase == Phase.Verifying
}
