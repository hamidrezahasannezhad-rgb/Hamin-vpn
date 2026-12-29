package com.v2ray.ang.ui.mobile.hamin

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AuroraTokensTest {

    private val textRoles: (AuroraTokens) -> List<Pair<String, Long>> = { t ->
        listOf(
            "textPrimary" to t.textPrimary,
            "textSecondary" to t.textSecondary,
            "textMuted" to t.textMuted,
            "primary" to t.primary,
            "secondary" to t.secondary,
            "accentSoft" to t.accentSoft,
            "connected" to t.connected,
            "warning" to t.warning,
            "error" to t.error,
        )
    }

    @Test
    fun everyTextColorPassesWcagAaOnEverySurface() {
        AuroraPalettes.all.forEach { t ->
            val surfaces = listOf(
                "background" to t.background,
                "backgroundAccent" to t.backgroundAccent,
                "card" to AuroraContrast.cardOver(t),
                "sheet" to t.sheet,
            )
            textRoles(t).forEach { (role, fg) ->
                surfaces.forEach { (surface, bg) ->
                    val ratio = AuroraContrast.ratio(fg, bg)
                    assertTrue(ratio >= 4.5, "${t.id} $role on $surface = $ratio")
                }
            }
        }
    }

    @Test
    fun onPrimaryIsReadableOnPrimaryButtons() {
        AuroraPalettes.all.forEach { t ->
            val ratio = AuroraContrast.ratio(t.onPrimary, t.primary)
            assertTrue(ratio >= 4.5, "${t.id} onPrimary = $ratio")
        }
    }

    @Test
    fun auroraDarkUsesTheBrandPalette() {
        val t = AuroraPalettes.AuroraDark
        assertEquals(0xFF08131F, t.background)
        assertEquals(0xFF102536, t.card)
        assertEquals(0xFF00D5C4, t.primary)
        assertEquals(0xFF459BFF, t.secondary)
        assertEquals(0xFF24D6A0, t.connected)
        assertEquals(0xFFFF6577, t.error)
    }

    @Test
    fun amoledIsTrueBlackAndFlat() {
        val t = AuroraPalettes.PureAmoled
        assertEquals(0xFF000000, t.background)
        assertEquals(0xFF000000, t.backgroundAccent)
        assertTrue(t.isDark)
    }

    @Test
    fun themePreferenceKeepsTheStoredValues() {
        assertEquals(AuroraThemeStyle.FollowSystem, AuroraThemeStyle.fromPref("0"))
        assertEquals(AuroraThemeStyle.CrystalLight, AuroraThemeStyle.fromPref("1"))
        assertEquals(AuroraThemeStyle.AuroraDark, AuroraThemeStyle.fromPref("2"))
        assertEquals(AuroraThemeStyle.PureAmoled, AuroraThemeStyle.fromPref("3"))
        assertEquals(AuroraThemeStyle.AuroraDark, AuroraThemeStyle.fromPref(null))
        assertEquals(AuroraPalettes.CrystalLight, AuroraPalettes.forStyle(AuroraThemeStyle.FollowSystem, systemDark = false))
        assertEquals(AuroraPalettes.AuroraDark, AuroraPalettes.forStyle(AuroraThemeStyle.FollowSystem, systemDark = true))
    }

    @Test
    fun dashboardStyleIsIndependentAndDefaultsToLiveRoute() {
        assertEquals(DashboardStyle.LiveRoute, DashboardStyle.fromPref(null))
        assertEquals(DashboardStyle.Minimal, DashboardStyle.fromPref("minimal"))
        assertTrue(DashboardStyle.PREF_KEY != "pref_ui_mode_night")
    }
}
