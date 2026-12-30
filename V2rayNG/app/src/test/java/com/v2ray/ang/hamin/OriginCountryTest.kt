package com.v2ray.ang.hamin

import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.hamin.geo.GeoIpCountry
import com.v2ray.ang.hamin.geo.OriginCountry
import com.v2ray.ang.hamin.geo.OriginCountry.Outcome
import com.v2ray.ang.hamin.geo.OriginCountry.Source
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * HAMIN 2.5.1: the map's origin. Reproduces the 2.5.0 report "user in Iran, origin shown as United Kingdom"
 * (docs/hamin/MAP_ORIGIN_ROOT_CAUSE.md): in 2.5.0 the origin was the IP service's country taken as is.
 */
class OriginCountryTest {

    private val offlineIran: (String) -> String? = { if (it == "2.176.0.1") "ir" else null }

    /** 2.5.0 behaviour, kept here as the reference: origin = the service's country, whatever it is. */
    private fun origin250(serviceCountry: String?): String? = serviceCountry?.trim()?.lowercase()?.let { if (it == "uk") "gb" else it }

    @Test fun reproduces250Bug_serviceSaysUkForIranianAddress() {
        // A request that reached the service through another VPN/proxy, or a provider that mis-locates the range.
        assertEquals("gb", origin250("GB"))
        // 2.5.1: the offline data says Iran for the address, the service says GB -> no country rather than a wrong one.
        val r = OriginCountry.fromIpCheck(false, "2.176.0.1", "gb", offlineIran)
        assertEquals(Outcome.CONFLICT, r.outcome)
        assertNull(r.code)
        assertEquals("2.176.0.1", r.ip)
    }

    @Test fun vpnActive_requestRefused_noCountry() {
        val r = OriginCountry.fromIpCheck(true, "203.0.113.7", "gb") { "gb" }
        assertEquals(Outcome.REFUSED_VPN_ACTIVE, r.outcome)
        assertNull(r.code)
        assertNull(r.ip)
    }

    @Test fun offlineAndServiceAgree_offlineSource() {
        val r = OriginCountry.fromIpCheck(false, "2.176.0.1", "ir", offlineIran)
        assertEquals(Outcome.OK, r.outcome)
        assertEquals("ir", r.code)
        assertEquals(Source.IP_OFFLINE_GEOIP, r.source)
    }

    @Test fun offlineOnly_serviceSentNoCountry() {
        val r = OriginCountry.fromIpCheck(false, "2.176.0.1", null, offlineIran)
        assertEquals("ir", r.code)
        assertEquals(Source.IP_OFFLINE_GEOIP, r.source)
    }

    @Test fun serviceOnly_whenOfflineHasNoEntry() {
        val r = OriginCountry.fromIpCheck(false, "198.51.100.1", "DE") { null }
        assertEquals("de", r.code)
        assertEquals(Source.IP_SERVICE, r.source)
    }

    @Test fun offlineLookupThrows_treatedAsNoEntry() {
        val r = OriginCountry.fromIpCheck(false, "198.51.100.1", "de") { error("broken data") }
        assertEquals("de", r.code)
    }

    @Test fun nothingUsable_failed() {
        assertEquals(Outcome.FAILED, OriginCountry.fromIpCheck(false, null, null) { null }.outcome)
        assertEquals(Outcome.FAILED, OriginCountry.fromIpCheck(false, "  ", "", offlineIran).outcome)
        assertEquals(Outcome.FAILED, OriginCountry.fromIpCheck(false, "198.51.100.1", null) { null }.outcome)
    }

    @Test fun normalizeIso2() {
        assertEquals("gb", OriginCountry.normalizeIso2("UK"))
        assertEquals("ir", OriginCountry.normalizeIso2(" IR "))
        assertNull(OriginCountry.normalizeIso2(""))
        assertNull(OriginCountry.normalizeIso2("IRN"))
        assertNull(OriginCountry.normalizeIso2("Iran"))
        assertNull(OriginCountry.normalizeIso2("XX"))
        assertNull(OriginCountry.normalizeIso2("EU"))
        assertNull(OriginCountry.normalizeIso2("1r"))
    }

    @Test fun mobileNetworkWinsOverIpCheck() {
        val ipSaysGb = OriginCountry.Result("gb", Source.IP_SERVICE, "203.0.113.7", Outcome.OK)
        assertEquals("ir" to Source.MOBILE_NETWORK, OriginCountry.effective("ir", ipSaysGb))
        // No SIM / Wi-Fi only: the IP check's country.
        assertEquals("gb" to Source.IP_SERVICE, OriginCountry.effective("", ipSaysGb))
        assertEquals("gb" to Source.IP_SERVICE, OriginCountry.effective(null, ipSaysGb))
        // Nothing known: no country (map shows "Unknown"), never a default.
        assertEquals(null to null, OriginCountry.effective(null, null))
        assertEquals(null to null, OriginCountry.effective("", OriginCountry.Result(null, null, "1.2.3.4", Outcome.CONFLICT)))
    }

    /** The direct IP check asks for no proxy at all; every other request keeps the default proxy selector. */
    @Test fun urlContentRequest_noProxyOnlyWhenAsked() {
        assertFalse(UrlContentRequest(url = "https://example.com").noProxy)
        assertTrue(UrlContentRequest(url = "https://example.com", noProxy = true).noProxy)
    }

    /** The vendored geoip.dat (FDeghy/Iran-v2ray-rules) places Iranian operator ranges in Iran. */
    @Test fun vendoredSnapshot_iranianRangesAreIran() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "ci/geo/geoip.dat") }
            .firstOrNull { it.isFile } ?: return
        val g = GeoIpCountry { file.inputStream() }
        // AS12880 (TCI/ITC), the range the 2.5.0 report concerns as the user's own line would resolve here.
        val r = OriginCountry.fromIpCheck(false, "2.176.0.1", "gb") { g.countryOf(it) }
        assertEquals(Outcome.CONFLICT, r.outcome)
        val ok = OriginCountry.fromIpCheck(false, "2.176.0.1", null) { g.countryOf(it) }
        assertEquals("ir", ok.code)
    }
}
