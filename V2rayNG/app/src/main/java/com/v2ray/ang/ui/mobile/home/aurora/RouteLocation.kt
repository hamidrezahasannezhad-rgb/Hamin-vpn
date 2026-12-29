package com.v2ray.ang.ui.mobile.home.aurora

import com.v2ray.ang.ui.mobile.hamin.CountryResolver
import java.util.Locale

/** HAMIN: an ISO code as the map knows it, from an IP-info "country" value (a code, or a full English name). */
internal fun normalizeCountry(value: String?): String? {
    val v = value?.trim().orEmpty()
    if (v.isEmpty()) return null
    if (v.length == 2 && v.all { it in 'a'..'z' || it in 'A'..'Z' }) return v.lowercase(Locale.ROOT).let { if (it == "uk") "gb" else it }
    return CountryResolver.nameCodes(v).singleOrNull()
}

// Country declared in a profile is deliberately not an input to this lookup.
internal fun measuredExitCountry(connected: Boolean, ip: String?, country: String?): String? =
    if (connected && !ip.isNullOrBlank()) normalizeCountry(country) else null
