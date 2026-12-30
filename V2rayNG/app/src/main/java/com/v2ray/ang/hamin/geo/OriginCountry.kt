package com.v2ray.ang.hamin.geo

import java.util.Locale

/**
 * HAMIN: the country shown as the connection's ORIGIN on the Home map, i.e. where the user really is.
 *
 * Root cause of the 2.5.0 bug "user in Iran sees origin = United Kingdom" (docs/hamin/MAP_ORIGIN_ROOT_CAUSE.md):
 * the origin was the `country` field of a third-party IP-info answer, taken as fact. That answer is the country
 * of whatever address reached the service, so it was wrong whenever the request did not leave from the user's
 * own line: another VPN app carrying it (only a warning was shown, the answer was still used), an HTTP proxy
 * from the system or Wi-Fi settings (the "direct" request used the default proxy selector), or a provider whose
 * IP-geolocation places the user's ISP range elsewhere. Nothing in the app ever cross-checked the value.
 *
 * Order now:
 *  1. The mobile network the phone is registered on (TelephonyManager.getNetworkCountryIso, from the cell MCC):
 *     on the device, no request, no permission, and unaffected by any VPN or proxy.
 *  2. Only when there is no mobile network country: the optional, consented direct IP check, refused while any
 *     VPN is active, sent without any proxy, and its country taken from the OFFLINE geoip.dat lookup of the
 *     returned address; the service's own country is used only when the offline data has no entry, and a
 *     disagreement between the two gives no country at all.
 * When nothing is certain the map says "Unknown": a wrong country is never shown.
 */
object OriginCountry {

    enum class Source { MOBILE_NETWORK, IP_OFFLINE_GEOIP, IP_SERVICE }

    enum class Outcome {
        /** A country was established. */
        OK,
        /** A VPN carries the device's traffic: the check was not sent, its answer would be the VPN's exit. */
        REFUSED_VPN_ACTIVE,
        /** The service answered nothing usable. */
        FAILED,
        /** The offline data and the service disagree; no country is shown. */
        CONFLICT,
    }

    data class Result(
        val code: String?,
        val source: Source?,
        val ip: String?,
        val outcome: Outcome,
    )

    /** Lower-case ISO 3166-1 alpha-2 from a 2-letter value ("IR", "ir", "UK"); null for anything else. */
    fun normalizeIso2(value: String?): String? {
        val v = value?.trim().orEmpty()
        if (v.length != 2 || !v.all { it in 'a'..'z' || it in 'A'..'Z' }) return null
        val code = v.lowercase(Locale.ROOT)
        return when (code) {
            "uk" -> "gb"
            // Not countries: unknown/private markers some services and the telephony stack can return.
            "xx", "zz", "eu", "ap", "t1", "a1", "a2", "o1" -> null
            else -> code
        }
    }

    /** Country of the cell network the phone is registered on (empty when Wi-Fi only, airplane mode, no SIM). */
    fun fromMobileNetwork(networkCountryIso: String?): String? = normalizeIso2(networkCountryIso)

    /**
     * The country of a consented direct IP check.
     *
     * @param vpnActive whether any VPN carries the device's traffic now (HAMIN's own or another app's).
     * @param serviceIp the public IP the service saw.
     * @param serviceCountry the service's country for it, already reduced to an ISO code or null.
     * @param offlineLookup the offline geoip.dat lookup ([HaminGeoIp.countryOf]); never a network request.
     */
    fun fromIpCheck(
        vpnActive: Boolean,
        serviceIp: String?,
        serviceCountry: String?,
        offlineLookup: (String) -> String?,
    ): Result {
        if (vpnActive) return Result(null, null, null, Outcome.REFUSED_VPN_ACTIVE)
        val ip = serviceIp?.trim()?.takeIf { it.isNotEmpty() }
        val service = normalizeIso2(serviceCountry)
        val offline = ip?.let { runCatching { normalizeIso2(offlineLookup(it)) }.getOrNull() }
        return when {
            ip == null && service == null -> Result(null, null, null, Outcome.FAILED)
            offline != null && service != null && offline != service -> Result(null, null, ip, Outcome.CONFLICT)
            offline != null -> Result(offline, Source.IP_OFFLINE_GEOIP, ip, Outcome.OK)
            service != null -> Result(service, Source.IP_SERVICE, ip, Outcome.OK)
            else -> Result(null, null, ip, Outcome.FAILED)
        }
    }

    /** What the map shows: the mobile network country when there is one, else the IP check's country. */
    fun effective(mobileNetwork: String?, ipCheck: Result?): Pair<String?, Source?> {
        fromMobileNetwork(mobileNetwork)?.let { return it to Source.MOBILE_NETWORK }
        val code = ipCheck?.takeIf { it.outcome == Outcome.OK }?.code ?: return null to null
        return code to ipCheck.source
    }
}
