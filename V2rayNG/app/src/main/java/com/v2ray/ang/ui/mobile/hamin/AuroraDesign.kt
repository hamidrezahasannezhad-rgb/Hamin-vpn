package com.v2ray.ang.ui.mobile.hamin

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * HAMIN Aurora design system, Compose side: the active palette (from [AuroraTokens]), provided by `AppTheme` through
 * [LocalAuroraPalette]; the dashboard style setting; and motion helpers that respect the system animation setting.
 *
 * HAMIN Development Team
 */
@Immutable
data class AuroraPalette(
    val tokens: AuroraTokens,
    val background: Color,
    val backgroundAccent: Color,
    val card: Color,
    val cardStroke: Color,
    val cardElevated: Color,
    val sheet: Color,
    val nav: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val primary: Color,
    val onPrimary: Color,
    val secondary: Color,
    val accentSoft: Color,
    val connected: Color,
    val warning: Color,
    val error: Color,
    val mapDot: Color,
    val divider: Color,
) {
    val isDark: Boolean get() = tokens.isDark

    /** Screen background: a soft vertical gradient (flat on AMOLED). */
    val backgroundBrush: Brush
        get() = Brush.verticalGradient(listOf(background, backgroundAccent, background))

    /** Translucent card fill used by glass surfaces. */
    val glass: Color get() = card.copy(alpha = tokens.cardAlpha)

    companion object {
        fun from(t: AuroraTokens) = AuroraPalette(
            tokens = t,
            background = Color(t.background),
            backgroundAccent = Color(t.backgroundAccent),
            card = Color(t.card),
            cardStroke = Color(t.cardStroke),
            cardElevated = Color(t.cardElevated),
            sheet = Color(t.sheet),
            nav = Color(t.nav),
            textPrimary = Color(t.textPrimary),
            textSecondary = Color(t.textSecondary),
            textMuted = Color(t.textMuted),
            primary = Color(t.primary),
            onPrimary = Color(t.onPrimary),
            secondary = Color(t.secondary),
            accentSoft = Color(t.accentSoft),
            connected = Color(t.connected),
            warning = Color(t.warning),
            error = Color(t.error),
            mapDot = Color(t.mapDot),
            divider = Color(t.divider),
        )

        val AuroraDark = from(AuroraPalettes.AuroraDark)
        val PureAmoled = from(AuroraPalettes.PureAmoled)
        val CrystalLight = from(AuroraPalettes.CrystalLight)

        fun of(tokens: AuroraTokens): AuroraPalette = when (tokens) {
            AuroraPalettes.AuroraDark -> AuroraDark
            AuroraPalettes.PureAmoled -> PureAmoled
            AuroraPalettes.CrystalLight -> CrystalLight
            else -> from(tokens)
        }
    }
}

/** The palette of the current theme. Defaults to Aurora Dark outside `AppTheme` (previews, tests). */
val LocalAuroraPalette = staticCompositionLocalOf { AuroraPalette.AuroraDark }

/** Shortcut: `Aurora.palette` inside any composable. */
object Aurora {
    val palette: AuroraPalette
        @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current
}

/** Persistent home-screen layout choice (MMKV settings), independent of the color theme. */
object DashboardStyleManager {
    private val _style = MutableStateFlow(read())
    val style: StateFlow<DashboardStyle> = _style.asStateFlow()

    private fun read(): DashboardStyle = runCatching {
        DashboardStyle.fromPref(MmkvManager.decodeSettingsString(DashboardStyle.PREF_KEY, DashboardStyle.LiveRoute.prefValue))
    }.getOrDefault(DashboardStyle.LiveRoute)

    fun set(style: DashboardStyle) {
        MmkvManager.encodeSettings(DashboardStyle.PREF_KEY, style.prefValue)
        _style.value = style
    }

    fun refresh() {
        _style.value = read()
    }
}

/** True when the user turned animations off in the system (animator duration scale 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/** True while the screen's lifecycle is RESUMED, so animations can stop when it is not visible. */
@Composable
fun rememberIsResumed(): Boolean {
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

/** Standard durations of the design system. */
object AuroraAnim {
    const val SHORT = 160
    const val MEDIUM = 280
    const val LONG = 520

    /** A tween, or an instant change when animations are off. */
    fun <T> spec(reducedMotion: Boolean, durationMs: Int = MEDIUM): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMs)
}
