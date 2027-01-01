package com.v2ray.ang.dto

import java.io.Serializable

/** Locale-neutral result sent from the daemon for presentation by the UI process. */
data class ConnectionTestResult(
    val delayMillis: Long,
    val errorMessage: String = "",
    val country: String? = null,
    val ipAddress: String? = null,
    /** Daemon identity and bytes received *after* the delay probe, during the tunneled data check. */
    val profileId: String? = null,
    val receivedBytes: Long? = null,
) : Serializable
