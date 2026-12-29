package com.v2ray.ang.ui.mobile.home.aurora

import com.v2ray.ang.ui.mobile.hamin.CountryResolver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RouteLocationTest {
    @Test fun oppositeFlagsStayDistinct() {
        assertEquals("id", CountryResolver.fromRemarks("🇮🇩 Jakarta"))
        assertEquals("pl", CountryResolver.fromRemarks("🇵🇱 Warsaw"))
        assertEquals("id", normalizeCountry("اندونزی"))
        assertEquals("pl", normalizeCountry("Poland"))
    }

    @Test fun measuredExitDoesNotFollowTheLabel() {
        assertEquals("id", CountryResolver.fromRemarks("Indonesia"))
        assertEquals("pl", measuredExitCountry(true, "192.0.2.1", " PL "))
    }

    @Test fun noStaleOrGuessedDestination() {
        assertNull(measuredExitCountry(false, "192.0.2.1", "PL"))
        assertNull(measuredExitCountry(true, " ", "ID"))
        assertNull(measuredExitCountry(true, "192.0.2.1", null))
        assertNull(normalizeCountry("Indonesia / Poland"))
    }

    @Test fun mapHasBothCountriesInDifferentPositions() {
        val points = AuroraMapData.countries.associateBy { it.code }
        assertEquals(113.9f, points.getValue("id").longitude, 0.1f)
        assertEquals(19.4f, points.getValue("pl").longitude, 0.1f)
    }
}
