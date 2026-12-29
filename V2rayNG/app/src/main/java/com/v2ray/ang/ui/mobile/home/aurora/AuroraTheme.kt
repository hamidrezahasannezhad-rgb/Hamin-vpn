package com.v2ray.ang.ui.mobile.home.aurora

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.v2ray.ang.ui.mobile.hamin.AuroraPalette

/**
 * Home screen theme: colors from the active design-system palette plus the home's dimensions and motion.
 * Built by [auroraHomeTheme] for Aurora Dark, Pure AMOLED and Crystal Light alike.
 */
data class AuroraTheme(
    val id: String,
    val backgroundTop: Color,
    val backgroundMid: Color,
    val backgroundBottom: Color,
    val accent: Color,
    val accentSoft: Color,
    val warm: Color,
    val textPrimary: Color,
    val secondaryText: Color,
    val cardBackground: Color,
    val cardBorder: Color,
    val connected: Color,
    val error: Color,
    val idle: Color,
    val mapDot: Color,
    val horizontalMargin: Dp,
    val cardRadius: Dp,
    val buttonWidthFraction: Float,
    val hWidthFraction: Float,
    val motion: AuroraMotion,
)

/** Durations of the home screen's motion. All of them are skipped when system animations are off. */
data class AuroraMotion(
    /** One turn of the arc that spins only while connecting. */
    val haloRotateMs: Int,
    /** The light that travels the route while connected and visible. */
    val lightTravelMs: Long,
    val routeFadeMs: Int,
    /** One-shot draw-in of the route when both ends are known. */
    val routeDrawMs: Int,
    val flagSwitchMs: Int,
    /** One cycle of the destination flag wave (runs only while connected and visible). */
    val flagWaveMs: Long,
    /** Frame interval of the route light: ~30 fps is smooth enough and halves GPU work on 120 Hz screens. */
    val routeFrameMs: Long,
)

fun auroraHomeTheme(palette: AuroraPalette): AuroraTheme = AuroraTheme(
    id = palette.tokens.id.name,
    backgroundTop = palette.background,
    backgroundMid = palette.backgroundAccent,
    backgroundBottom = palette.background,
    accent = palette.primary,
    accentSoft = palette.accentSoft,
    warm = palette.secondary,
    textPrimary = palette.textPrimary,
    secondaryText = palette.textSecondary,
    cardBackground = palette.glass,
    cardBorder = palette.cardStroke,
    connected = palette.connected,
    error = palette.error,
    idle = palette.textMuted,
    mapDot = palette.mapDot,
    horizontalMargin = 20.dp,
    cardRadius = 22.dp,
    buttonWidthFraction = 0.42f,
    hWidthFraction = 0.62f,
    motion = AuroraMotion(
        haloRotateMs = 1400,
        lightTravelMs = 3200L,
        routeFadeMs = 280,
        routeDrawMs = 900,
        flagSwitchMs = 320,
        flagWaveMs = 1800L,
        routeFrameMs = 33L,
    ),
)

/** Theme 1 as first shipped (Aurora Dark). Kept for callers that need a theme outside a composition. */
val MidnightAuroraTheme: AuroraTheme = auroraHomeTheme(AuroraPalette.AuroraDark)
