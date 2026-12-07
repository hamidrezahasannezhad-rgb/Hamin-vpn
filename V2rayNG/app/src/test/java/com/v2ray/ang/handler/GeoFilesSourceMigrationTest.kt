package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Unit tests for SettingsManager.movedGeoFilesSource: which saved geo files source moves where at startup. */
class GeoFilesSourceMigrationTest {
    @Test
    fun aSavedChocolate4uSourceStaysNowThatItIsListedAgain() {
        // HAMIN: Chocolate4U/Iran-v2ray-rules is selectable again, so a saved pick of it is kept.
        assertTrue("Chocolate4U/Iran-v2ray-rules" in AppConfig.GEO_FILES_SOURCES)
        assertNull(SettingsManager.movedGeoFilesSource("Chocolate4U/Iran-v2ray-rules"))
        assertTrue("FDeghy/Iran-v2ray-rules" in AppConfig.GEO_FILES_SOURCES)
    }

    @Test
    fun noOtherSourceMoves() {
        for (stored in listOf(null, "") + AppConfig.GEO_FILES_SOURCES) {
            assertNull(SettingsManager.movedGeoFilesSource(stored), "$stored")
        }
    }
}
