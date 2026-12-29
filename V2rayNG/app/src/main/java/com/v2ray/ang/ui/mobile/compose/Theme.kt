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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * HAMIN Aurora palette. Brand: Turquoise #32D6C5, Sky Blue #68B9FF, Ice Blue #B6E8FF, Deep Navy #142B3A.
 * In the light scheme the turquoise/sky accents are darkened (#007A7A / #1F7FD1) so text on them keeps a readable
 * contrast on white; the dark scheme uses the brand colors as they are on the Aurora navy background; AMOLED is the
 * dark scheme on pure black. Dynamic (wallpaper) color is off by default so inherited screens match the Aurora home.
 */
private val LightColor = lightColorScheme(
    primary = Color(0xFF007A7A), // Deep turquoise
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB6E8FF), // Ice Blue
    onPrimaryContainer = Color(0xFF142B3A), // Deep Navy
    secondary = Color(0xFF1F7FD1), // Deep sky blue
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD3EAFF),
    onSecondaryContainer = Color(0xFF0A2A47),
    tertiary = Color(0xFF142B3A), // Deep Navy
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCFE3EE),
    onTertiaryContainer = Color(0xFF0C1C28),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FAFC),
    onBackground = Color(0xFF142B3A),
    surface = Color(0xFFF5FAFC),
    onSurface = Color(0xFF142B3A),
    surfaceVariant = Color(0xFFDDEBF0),
    onSurfaceVariant = Color(0xFF3D5566),
    outline = Color(0xFF6E8798),
    outlineVariant = Color(0xFFC2D4DD),
    inverseSurface = Color(0xFF142B3A),
    inverseOnSurface = Color(0xFFE8F4F8),
    inversePrimary = Color(0xFF32D6C5),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF007A7A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F7FA),
    surfaceContainer = Color(0xFFEAF3F7),
    surfaceContainerHigh = Color(0xFFE3EEF3),
    surfaceContainerHighest = Color(0xFFDCE9EF),
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF32D6C5), // Turquoise
    onPrimary = Color(0xFF00302F),
    primaryContainer = Color(0xFF00504F),
    onPrimaryContainer = Color(0xFFB6E8FF), // Ice Blue
    secondary = Color(0xFF68B9FF), // Sky Blue
    onSecondary = Color(0xFF00315A),
    secondaryContainer = Color(0xFF0D4A7A),
    onSecondaryContainer = Color(0xFFD3EAFF),
    tertiary = Color(0xFFB6E8FF), // Ice Blue
    onTertiary = Color(0xFF142B3A), // Deep Navy
    tertiaryContainer = Color(0xFF1E4053),
    onTertiaryContainer = Color(0xFFD8F5FA),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onError = Color(0xFF690005),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF091326), // Aurora navy (home background top)
    onBackground = Color(0xFFE3EEF4),
    surface = Color(0xFF0B1A2C),
    onSurface = Color(0xFFE3EEF4),
    surfaceVariant = Color(0xFF1E3446),
    onSurfaceVariant = Color(0xFFB9CDE0),
    outline = Color(0xFF6F8CA2),
    outlineVariant = Color(0xFF2A4256),
    inverseSurface = Color(0xFFE3EEF4),
    inverseOnSurface = Color(0xFF142B3A),
    inversePrimary = Color(0xFF007A7A),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF32D6C5),
    surfaceContainerLowest = Color(0xFF050E1D),
    surfaceContainerLow = Color(0xFF0E1F33),
    surfaceContainer = Color(0xFF12253A),
    surfaceContainerHigh = Color(0xFF183044),
    surfaceContainerHighest = Color(0xFF1E3A50),
)

/** HAMIN: the dark scheme on pure black, for OLED screens (theme mode "3"). */
private val AmoledColor = DarkColor.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceVariant = Color(0xFF14212D),
    outlineVariant = Color(0xFF22323F),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF070C12),
    surfaceContainer = Color(0xFF0B131C),
    surfaceContainerHigh = Color(0xFF111C27),
    surfaceContainerHighest = Color(0xFF172433),
)

// Semantic Colors (HAMIN: brand accents instead of the inherited orange)
val colorPing = Color(0xFF12B886) // Green
val colorPingRed = Color(0xFFFF4D6D) // Red
val colorConfigType = Color(0xFF68B9FF) // Sky Blue
val colorFabActive = Color(0xFF32D6C5) // Turquoise
val colorFabInactiveLight = Color(0xFF9CB0BD) // Gray-blue
val colorFabInactiveDark = Color(0xFF4A6070) // Dark gray-blue
val dividerColorLight = Color(0xFFD5E3EA)
val dividerColorDark = Color(0xFF223748)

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
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                // The five-tab Aurora shell has its own dark surface even in explicit light mode.
                val darkSurface = darkTheme || activity is com.v2ray.ang.ui.mobile.main.MainActivity
                isAppearanceLightStatusBars = !darkSurface
                isAppearanceLightNavigationBars = !darkSurface
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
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
