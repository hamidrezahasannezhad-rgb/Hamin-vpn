package com.v2ray.ang.ui.mobile.compose

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.hamin.AuroraPalette
import com.v2ray.ang.ui.mobile.hamin.AuroraPalettes
import com.v2ray.ang.ui.mobile.hamin.AuroraTokens
import com.v2ray.ang.ui.mobile.hamin.LocalAuroraPalette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * HAMIN Aurora Material schemes, built from the design-system tokens (ui/mobile/hamin/AuroraTokens.kt) so inherited
 * Material screens (settings, routing, backup, editors, dialogs) match the HAMIN screens:
 * Aurora Dark (#08131F background, #102536 cards, #00D5C4 primary, #459BFF secondary), Pure AMOLED (true black) and
 * Crystal Light (accents darkened to keep WCAG AA text contrast). Dynamic (wallpaper) color stays opt-in.
 */
private fun auroraScheme(t: AuroraTokens) = if (t.isDark) {
    darkColorScheme(
        primary = Color(t.primary),
        onPrimary = Color(t.onPrimary),
        primaryContainer = Color(t.primary).copy(alpha = 0.22f).compositeOver(Color(t.card)),
        onPrimaryContainer = Color(t.accentSoft),
        secondary = Color(t.secondary),
        onSecondary = Color(0xFF00213F),
        secondaryContainer = Color(t.secondary).copy(alpha = 0.24f).compositeOver(Color(t.card)),
        onSecondaryContainer = Color(t.textPrimary),
        tertiary = Color(t.accentSoft),
        onTertiary = Color(t.background),
        tertiaryContainer = Color(t.cardElevated),
        onTertiaryContainer = Color(t.textPrimary),
        error = Color(t.error),
        errorContainer = Color(t.error).copy(alpha = 0.24f).compositeOver(Color(t.card)),
        onError = Color(0xFF3B0009),
        onErrorContainer = Color(t.textPrimary),
        background = Color(t.background),
        onBackground = Color(t.textPrimary),
        surface = Color(t.background),
        onSurface = Color(t.textPrimary),
        surfaceVariant = Color(t.cardElevated),
        onSurfaceVariant = Color(t.textSecondary),
        outline = Color(t.textMuted),
        outlineVariant = Color(t.cardStroke).compositeOver(Color(t.card)),
        inverseSurface = Color(t.textPrimary),
        inverseOnSurface = Color(t.background),
        inversePrimary = Color(AuroraPalettes.CrystalLight.primary),
        scrim = Color(0xFF000000),
        surfaceTint = Color(t.primary),
        surfaceContainerLowest = Color(t.background),
        surfaceContainerLow = Color(t.sheet),
        surfaceContainer = Color(t.card),
        surfaceContainerHigh = Color(t.cardElevated),
        surfaceContainerHighest = Color(t.cardElevated).copy(alpha = 0.9f).compositeOver(Color(0xFF2A4256)),
    )
} else {
    lightColorScheme(
        primary = Color(t.primary),
        onPrimary = Color(t.onPrimary),
        primaryContainer = Color(0xFFC9F1EC),
        onPrimaryContainer = Color(0xFF00201D),
        secondary = Color(t.secondary),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD6E5FA),
        onSecondaryContainer = Color(0xFF0A2A47),
        tertiary = Color(t.accentSoft),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFCFE6EE),
        onTertiaryContainer = Color(t.textPrimary),
        error = Color(t.error),
        errorContainer = Color(0xFFFFDADB),
        onError = Color(0xFFFFFFFF),
        onErrorContainer = Color(0xFF410009),
        background = Color(t.background),
        onBackground = Color(t.textPrimary),
        surface = Color(t.background),
        onSurface = Color(t.textPrimary),
        surfaceVariant = Color(0xFFDDE8EE),
        onSurfaceVariant = Color(t.textSecondary),
        outline = Color(0xFF6E8191),
        outlineVariant = Color(0xFFC6D5DE),
        inverseSurface = Color(0xFF142B3A),
        inverseOnSurface = Color(0xFFE8F4F8),
        inversePrimary = Color(AuroraPalettes.AuroraDark.primary),
        scrim = Color(0xFF000000),
        surfaceTint = Color(t.primary),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF7FAFC),
        surfaceContainer = Color(0xFFEEF4F8),
        surfaceContainerHigh = Color(0xFFE7EFF4),
        surfaceContainerHighest = Color(0xFFE0EAF0),
    )
}

private val LightColor = auroraScheme(AuroraPalettes.CrystalLight)
private val DarkColor = auroraScheme(AuroraPalettes.AuroraDark)

/** HAMIN: the dark scheme on pure black, for OLED screens (theme mode "3"). */
private val AmoledColor = auroraScheme(AuroraPalettes.PureAmoled)

// Semantic Colors (HAMIN: brand accents instead of the inherited orange)
val colorPing = Color(0xFF24D6A0) // Aurora connected
val colorPingRed = Color(0xFFFF6577) // Aurora error
val colorConfigType = Color(0xFF459BFF) // Aurora secondary
val colorFabActive = Color(0xFF00D5C4) // Aurora primary
val colorFabInactiveLight = Color(0xFF9CB0BD) // Gray-blue
val colorFabInactiveDark = Color(0xFF4A6070) // Dark gray-blue
val dividerColorLight = Color(0xFFD5E3EA)
val dividerColorDark = Color(0xFF1E3447)

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "2") ?: "2"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "2") ?: "2"
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2", "3" -> true
        else -> isSystemInDarkTheme()
    }
}

/** HAMIN: whether the AMOLED (pure black) dark scheme is chosen (theme mode "3"). */
@Composable
fun resolveAmoledTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return mode == "3"
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    amoled: Boolean = resolveAmoledTheme(),
    content: @Composable () -> Unit
) {
    val dynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            when {
                darkTheme && amoled -> dynamicDarkColorScheme(context).copy(
                    background = Color(0xFF000000),
                    surface = Color(0xFF000000),
                    surfaceContainerLowest = Color(0xFF000000),
                )
                darkTheme -> dynamicDarkColorScheme(context)
                else -> dynamicLightColorScheme(context)
            }
        }

        darkTheme && amoled -> AmoledColor
        darkTheme -> DarkColor
        else -> LightColor
    }
    val auroraPalette = AuroraPalette.of(
        when {
            darkTheme && amoled -> AuroraPalettes.PureAmoled
            darkTheme -> AuroraPalettes.AuroraDark
            else -> AuroraPalettes.CrystalLight
        }
    )
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                // Every screen, the five-tab Aurora shell included, follows the chosen theme.
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
            // HAMIN: the window behind the content (seen in screen transitions, IME and edge-to-edge gaps) takes
            // the scheme's background, so AMOLED stays true black instead of the XML theme's navy.
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colorScheme.background.toArgb()))
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAuroraPalette provides auroraPalette,
        LocalAppNotification provides AppNotificationManager
    ) {
        MaterialTheme(
            colorScheme = colorScheme
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppNotificationBridge()
                content()
            }
        }
    }
}
