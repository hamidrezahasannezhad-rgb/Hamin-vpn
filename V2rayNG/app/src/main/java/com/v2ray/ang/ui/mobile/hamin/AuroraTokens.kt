package com.v2ray.ang.ui.mobile.hamin

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * HAMIN Aurora design system: the color tokens of every theme, as plain ARGB values so they can be checked for
 * contrast without Android. Compose colors, the Material scheme and all HAMIN components are built from these.
 *
 * HAMIN Development Team
 */
data class AuroraTokens(
    val id: AuroraThemeStyle,
    val isDark: Boolean,
    val background: Long,
    /** Second stop of the screen gradient; equal to [background] where the theme wants a flat screen (AMOLED). */
    val backgroundAccent: Long,
    val card: Long,
    /** Alpha (0..1) a card is drawn with over the background: translucent glass, no blur pass. */
    val cardAlpha: Float,
    val cardStroke: Long,
    val cardElevated: Long,
    val sheet: Long,
    val nav: Long,
    val textPrimary: Long,
    val textSecondary: Long,
    val textMuted: Long,
    val primary: Long,
    val onPrimary: Long,
    val secondary: Long,
    /** Soft accent for tags and selected chip text. */
    val accentSoft: Long,
    val connected: Long,
    val warning: Long,
    val error: Long,
    val mapDot: Long,
    val divider: Long,
)

/** The color themes a user can choose. [prefValue] is the value stored under the existing theme preference. */
enum class AuroraThemeStyle(val prefValue: String) {
    FollowSystem("0"),
    CrystalLight("1"),
    AuroraDark("2"),
    PureAmoled("3");

    companion object {
        fun fromPref(value: String?): AuroraThemeStyle = entries.firstOrNull { it.prefValue == value } ?: AuroraDark
    }
}

/** How the home screen is laid out. Independent of the color theme. */
enum class DashboardStyle(val prefValue: String) {
    /** Connect button, destination card, the live route map and traffic. */
    LiveRoute("route"),
    /** Connect button, destination card and traffic only. */
    Minimal("minimal");

    companion object {
        const val PREF_KEY = "pref_hamin_dashboard_style"
        fun fromPref(value: String?): DashboardStyle = entries.firstOrNull { it.prefValue == value } ?: LiveRoute
    }
}

object AuroraPalettes {
    val AuroraDark = AuroraTokens(
        id = AuroraThemeStyle.AuroraDark,
        isDark = true,
        background = 0xFF08131F,
        backgroundAccent = 0xFF0D2032,
        card = 0xFF102536,
        cardAlpha = 0.86f,
        cardStroke = 0x29FFFFFF,
        cardElevated = 0xFF15304A,
        sheet = 0xFF0D1F2F,
        nav = 0xF20D1F2F,
        textPrimary = 0xFFEAF4FA,
        textSecondary = 0xFFA6BCCE,
        textMuted = 0xFF8299AC,
        primary = 0xFF00D5C4,
        onPrimary = 0xFF00201D,
        secondary = 0xFF459BFF,
        accentSoft = 0xFFB6E8FF,
        connected = 0xFF24D6A0,
        warning = 0xFFFFC46B,
        error = 0xFFFF6577,
        mapDot = 0x4A7CC7E0,
        divider = 0x1FFFFFFF,
    )

    /** Aurora Dark on true black: no gradient, cards only slightly lifted so OLED pixels stay off. */
    val PureAmoled = AuroraDark.copy(
        id = AuroraThemeStyle.PureAmoled,
        background = 0xFF000000,
        backgroundAccent = 0xFF000000,
        card = 0xFF0A1620,
        cardAlpha = 1f,
        cardStroke = 0x24FFFFFF,
        cardElevated = 0xFF0F1F2C,
        sheet = 0xFF070F16,
        nav = 0xF2050B10,
        textSecondary = 0xFFA3B6C6,
        textMuted = 0xFF7E93A4,
        mapDot = 0x3D7CC7E0,
        divider = 0x1AFFFFFF,
    )

    /** Light theme: accents darkened until text on white and on the background passes WCAG AA (4.5:1). */
    val CrystalLight = AuroraTokens(
        id = AuroraThemeStyle.CrystalLight,
        isDark = false,
        background = 0xFFF3F7FA,
        backgroundAccent = 0xFFE4EFF5,
        card = 0xFFFFFFFF,
        cardAlpha = 0.92f,
        cardStroke = 0x260B2233,
        cardElevated = 0xFFFFFFFF,
        sheet = 0xFFFFFFFF,
        nav = 0xF5FFFFFF,
        textPrimary = 0xFF0B1B2A,
        textSecondary = 0xFF44586A,
        textMuted = 0xFF56697A,
        primary = 0xFF00766C,
        onPrimary = 0xFFFFFFFF,
        secondary = 0xFF1C62C0,
        accentSoft = 0xFF0D4F63,
        connected = 0xFF077A53,
        warning = 0xFF875600,
        error = 0xFFC0263A,
        mapDot = 0x592E6A86,
        divider = 0x1F0B2233,
    )

    fun forStyle(style: AuroraThemeStyle, systemDark: Boolean): AuroraTokens = when (style) {
        AuroraThemeStyle.AuroraDark -> AuroraDark
        AuroraThemeStyle.PureAmoled -> PureAmoled
        AuroraThemeStyle.CrystalLight -> CrystalLight
        AuroraThemeStyle.FollowSystem -> if (systemDark) AuroraDark else CrystalLight
    }

    val all: List<AuroraTokens> get() = listOf(AuroraDark, PureAmoled, CrystalLight)
}

/** WCAG 2.x contrast helpers on ARGB values (alpha of [fg] is blended over the opaque [bg]). */
object AuroraContrast {
    fun blend(fg: Long, bg: Long): Long {
        val a = ((fg ushr 24) and 0xFF) / 255.0
        fun ch(shift: Int): Long {
            val f = (fg ushr shift) and 0xFF
            val b = (bg ushr shift) and 0xFF
            return (f * a + b * (1 - a)).toLong().coerceIn(0, 255)
        }
        return (0xFFL shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** A card as it is drawn: [AuroraTokens.card] at [AuroraTokens.cardAlpha] over the background. */
    fun cardOver(t: AuroraTokens): Long {
        val alpha = (t.cardAlpha * 255).toLong().coerceIn(0, 255)
        return blend((alpha shl 24) or (t.card and 0xFFFFFF), t.background)
    }

    fun luminance(argb: Long): Double {
        fun lin(c: Long): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin((argb ushr 16) and 0xFF) + 0.7152 * lin((argb ushr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }

    fun ratio(fg: Long, bg: Long): Double {
        val opaqueBg = blend(bg, 0xFF000000)
        val l1 = luminance(blend(fg, opaqueBg))
        val l2 = luminance(opaqueBg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
