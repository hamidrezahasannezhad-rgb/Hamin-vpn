package com.v2ray.ang.ui.mobile.home.aurora

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One theme definition for the HAMIN home screen. Colors, dimensions, imagery and motion live here,
 * so later themes can be added without touching layout code. Theme 1: Midnight Aurora.
 */
data class AuroraTheme(
    val id: String,
    val backgroundTop: Color,
    val backgroundMid: Color,
    val backgroundBottom: Color,
    val accent: Color,
    val accentSoft: Color,
    val warm: Color,
    val secondaryText: Color,
    val cardBackground: Color,
    val cardBorder: Color,
    val haloDim: Color,
    val horizontalMargin: Dp,
    val cardRadius: Dp,
    val buttonWidthFraction: Float,
    val hWidthFraction: Float,
    val mapDotAlpha: Float,
    val motion: AuroraMotion,
)

data class AuroraMotion(
    val haloRotateMs: Long,
    val lightTravelMs: Long,
    val routeFadeMs: Int,
    val flagPeriodMs: Long,
    val flagSwitchMs: Int,
    val flagAmplitude: Float,
    val flagAmplitudePeak: Float,
)

val MidnightAuroraTheme = AuroraTheme(
    id = "midnight_aurora",
    backgroundTop = Color(0xFF081429),
    backgroundMid = Color(0xFF071E32),
    backgroundBottom = Color(0xFF061122),
    accent = Color(0xFF00C9C8),
    accentSoft = Color(0xFFA4E8F0),
    warm = Color(0xFFFFCF98),
    secondaryText = Color(0xFFA6BFD3),
    cardBackground = Color(0x0FFFFFFF),
    cardBorder = Color(0x1FFFFFFF),
    haloDim = Color(0xFF234A63),
    horizontalMargin = 20.dp,
    cardRadius = 22.dp,
    buttonWidthFraction = 0.44f,
    hWidthFraction = 0.77f,
    mapDotAlpha = 0.42f,
    motion = AuroraMotion(
        haloRotateMs = 2600L,
        lightTravelMs = 3600L,
        routeFadeMs = 250,
        flagPeriodMs = 2100L,
        flagSwitchMs = 460,
        flagAmplitude = 3.25f,
        flagAmplitudePeak = 6f,
    ),
)

/** Themes registered for the home screen. Only Theme 1 ships in this mission. */
val AuroraThemes: List<AuroraTheme> = listOf(MidnightAuroraTheme)
