package com.v2ray.ang.hamin.v3.engine

/** A blank key means insufficient evidence. Never pool unknown operators or Wi-Fi connections. */
internal object RouteEvidence {
    fun cellular(operator: String?): String {
        val code = operator?.takeIf { it.length in 5..6 && it.all { c -> c in '0'..'9' } } ?: return ""
        return if (code.startsWith("000")) "" else "cell:$code"
    }

    // A connection, not a permanent Wi-Fi identity. No SSID, BSSID, phone or subscriber identifier.
    fun local(wifi: Boolean, boot: Int, handle: Long): String {
        if (boot < 0 || handle == 0L) return ""
        val transport = if (wifi) "wifi" else "ethernet"
        return "$transport:$boot:$handle"
    }

    fun usableTrial(initial: String, current: String, successes: Int, received: Long): Boolean =
        initial.isNotBlank() && initial == current && successes > 0 && received > 0L
}
