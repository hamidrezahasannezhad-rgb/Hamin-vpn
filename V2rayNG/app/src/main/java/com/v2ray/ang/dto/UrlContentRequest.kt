package com.v2ray.ang.dto

data class UrlContentRequest(
    val url: String?,
    val timeout: Int = 15000,
    val httpPort: Int = 0,
    val proxyUsername: String? = null,
    val proxyPassword: String? = null,
    val userAgent: String? = null,
    val requestHeaders: String? = null,
    /**
     * HAMIN: with [httpPort] 0, send the request with no proxy at all instead of the system default proxy
     * selector (Wi-Fi or VPN-supplied HTTP proxy). Used where the answer must describe the device's own line.
     */
    val noProxy: Boolean = false
)