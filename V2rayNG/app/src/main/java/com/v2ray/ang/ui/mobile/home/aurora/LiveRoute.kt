package com.v2ray.ang.ui.mobile.home.aurora

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.ui.mobile.hamin.AuroraAnim
import com.v2ray.ang.ui.mobile.hamin.AuroraButton
import com.v2ray.ang.ui.mobile.hamin.AuroraButtonKind
import com.v2ray.ang.ui.mobile.hamin.CountryResolver
import com.v2ray.ang.ui.mobile.hamin.FlagBadge
import com.v2ray.ang.ui.mobile.hamin.StatusPill
import com.v2ray.ang.ui.mobile.hamin.rememberFlagBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * HAMIN Live Route: only this connection. Origin = the user's own country: the mobile network's, else the explicit,
 * consented direct IP check (see OriginCountry); exit = the country measured through the tunnel after connecting. Nothing else is drawn (no other
 * countries, no blinking markers), and a country without a known value shows "Unknown". The map is a visual aid.
 */
@Composable
internal fun LiveRouteCard(
    theme: AuroraTheme,
    modifier: Modifier,
    originCode: String?,
    originIp: String?,
    originChecking: Boolean,
    originFailed: Boolean,
    originNote: String?,
    exitCode: String?,
    exitIp: String?,
    exitTest: ConnectionTestResult?,
    isTesting: Boolean,
    connectionState: AuroraConnectionState,
    declaredCode: String?,
    animate: Boolean,
    reducedMotion: Boolean,
    onCheckOrigin: (() -> Unit)?,
) {
    val unknown = stringResource(R.string.hamin_unknown)
    val checking = stringResource(R.string.hamin_checking)
    val countryByCode = remember { AuroraMapData.countries.associateBy { it.code } }
    val connected = connectionState == AuroraConnectionState.Connected
    Column(modifier = modifier.padding(vertical = 14.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.hamin_live_route_title),
                color = theme.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (connected && exitTest != null && exitTest.delayMillis >= 0) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    StatusPill(text = stringResource(R.string.hamin_ping_ms, exitTest.delayMillis), color = theme.connected)
                }
            }
        }
        LiveRouteMap(
            theme = theme,
            origin = originCode?.let { countryByCode[it] },
            dest = exitCode?.let { countryByCode[it] },
            destFlag = rememberFlagBitmap(exitCode),
            connected = connected,
            animate = animate,
            reducedMotion = reducedMotion,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .aspectRatio(AuroraMapData.REF_WIDTH / AuroraMapData.REF_HEIGHT)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RouteEndpoint(
                label = stringResource(R.string.hamin_map_origin),
                code = originCode,
                ip = originIp,
                fallback = if (originChecking) checking else unknown,
                theme = theme,
                alignEnd = false,
                modifier = Modifier.weight(1f)
            )
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Text(
                text = if (rtl) "←" else "→",
                color = if (connected) theme.accent else theme.idle,
                fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            RouteEndpoint(
                label = stringResource(R.string.hamin_map_exit),
                code = exitCode,
                ip = exitIp,
                fallback = if (connected && exitTest == null && isTesting) checking else unknown,
                theme = theme,
                alignEnd = true,
                modifier = Modifier.weight(1f)
            )
        }
        if (connected && exitTest != null && exitTest.delayMillis < 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.hamin_exit_test_failed, exitTest.errorMessage.ifBlank { "—" }),
                color = theme.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        } else if (connected && exitTest == null && !isTesting) {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.hamin_exit_not_tested), color = theme.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Column(Modifier.padding(horizontal = 16.dp)) { ExitMismatch(theme, declaredCode, exitCode) }
        if (originFailed) {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.hamin_origin_check_failed), color = theme.error, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (originNote != null) {
            Spacer(Modifier.height(6.dp))
            Text(originNote, color = theme.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (onCheckOrigin != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (originCode == null) {
                    Text(
                        text = stringResource(R.string.hamin_live_route_hint),
                        color = theme.secondaryText,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                AuroraButton(
                    text = stringResource(R.string.hamin_origin_check_button),
                    kind = AuroraButtonKind.Outline,
                    onClick = onCheckOrigin
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.hamin_map_disclaimer),
            color = theme.secondaryText,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

/** One end of the route: flag (when the country is known) and localized name, or the fallback word. */
@Composable
private fun RouteEndpoint(
    label: String,
    code: String?,
    ip: String?,
    fallback: String,
    theme: AuroraTheme,
    alignEnd: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(text = label, color = theme.secondaryText, fontSize = 11.sp)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!code.isNullOrEmpty()) {
                FlagBadge(code, width = 24.dp, height = 16.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = code?.let { CountryResolver.displayName(it) } ?: fallback,
                color = if (code != null) theme.textPrimary else theme.secondaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!ip.isNullOrBlank()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(text = ip, color = theme.secondaryText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The dotted map, drawn once into a bitmap per theme color. */
@Composable
private fun rememberMapBitmap(dot: Color): ImageBitmap {
    return remember(dot) {
        val w = AuroraMapData.REF_WIDTH.toInt()
        val h = AuroraMapData.REF_HEIGHT.toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dot.toArgb()
            style = Paint.Style.FILL
        }
        val step = AuroraMapData.DOT_STEP
        AuroraMapData.dotRows.forEachIndexed { rowIndex, row ->
            row.forEachIndexed { colIndex, ch ->
                if (ch == '#') {
                    canvas.drawCircle(colIndex * step + step / 2f, rowIndex * step + step / 2f, 1.15f, paint)
                }
            }
        }
        bmp.asImageBitmap()
    }
}

private const val FLAG_WAVE_STRIPS = 12

/** Reference-frame position of a country on the dotted map (same projection the map image uses). */
private fun refPoint(country: AuroraCountry): Offset =
    Offset(190f + 1.18f * country.longitude, 135f - 1.18f * country.latitude)

/**
 * The route map. Motion: a one-shot draw-in of the curve when both ends become known, then (only while connected,
 * visible and with system animations on) a light travelling the curve at ~30 fps. The active destination flag waves on the same
 * frame clock (cached bitmap, sine-shifted strips); it is static when idle, hidden, or with animations off.
 * State is read inside the draw block, so animation frames redraw the canvas without recomposing the screen.
 */
@Composable
private fun LiveRouteMap(
    theme: AuroraTheme,
    origin: AuroraCountry?,
    dest: AuroraCountry?,
    destFlag: ImageBitmap?,
    connected: Boolean,
    animate: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val mapBitmap = rememberMapBitmap(theme.mapDot)
    val hasRoute = origin != null && dest != null && origin.code != dest.code
    val drawIn = remember { Animatable(0f) }
    LaunchedEffect(origin?.code, dest?.code) {
        if (hasRoute) {
            if (reducedMotion || !animate) {
                drawIn.snapTo(1f)
            } else {
                drawIn.snapTo(0f)
                drawIn.animateTo(1f, tween(theme.motion.routeDrawMs, easing = FastOutSlowInEasing))
            }
        } else {
            drawIn.snapTo(0f)
        }
    }
    val routeAlpha by animateFloatAsState(
        if (connected) 1f else 0.45f,
        AuroraAnim.spec(reducedMotion, theme.motion.routeFadeMs),
        label = "route-alpha"
    )
    val flagFade = remember { Animatable(1f) }
    LaunchedEffect(dest?.code) {
        if (dest != null && !reducedMotion) {
            flagFade.snapTo(0f)
            flagFade.animateTo(1f, tween(theme.motion.flagSwitchMs))
        } else {
            flagFade.snapTo(1f)
        }
    }
    val light = remember { mutableFloatStateOf(-1f) }
    val wave = remember { mutableFloatStateOf(-1f) }
    val lightActive = animate && connected && hasRoute
    // The flag waves only for the active (measured) destination while connected, visible and with animations on.
    val waveActive = animate && connected && dest != null && destFlag != null
    LaunchedEffect(lightActive, waveActive) {
        light.floatValue = -1f
        wave.floatValue = -1f
        if (!lightActive && !waveActive) return@LaunchedEffect
        val period = theme.motion.lightTravelMs
        val wavePeriod = theme.motion.flagWaveMs
        val start = withFrameMillis { it }
        while (true) {
            val elapsed = withFrameMillis { it } - start
            if (lightActive) light.floatValue = (elapsed % period) / period.toFloat()
            if (waveActive) wave.floatValue = (elapsed % wavePeriod) / wavePeriod.toFloat()
            delay(theme.motion.routeFrameMs)
        }
    }

    Canvas(modifier = modifier) {
        val scale = size.width / AuroraMapData.REF_WIDTH
        drawImage(image = mapBitmap, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
        fun point(country: AuroraCountry): Offset = refPoint(country) * scale

        if (hasRoute) {
            val p0 = point(origin)
            val p1 = point(dest)
            val midX = (p0.x + p1.x) / 2f
            val midY = (min(p0.y, p1.y) - abs(p1.x - p0.x) * 0.36f).coerceAtLeast(8f * scale)
            val path = Path().apply {
                moveTo(p0.x, p0.y)
                quadraticTo(midX, midY, p1.x, p1.y)
            }
            val progress = drawIn.value
            val shown = if (progress >= 0.999f) path else Path().also { seg ->
                val measure = PathMeasure()
                measure.setPath(path, false)
                measure.getSegment(0f, measure.length * progress, seg, true)
            }
            drawPath(shown, color = theme.accent.copy(alpha = 0.18f * routeAlpha), style = Stroke(width = 6f * scale, cap = StrokeCap.Round))
            drawPath(shown, color = theme.accent.copy(alpha = 0.9f * routeAlpha), style = Stroke(width = 1.8f * scale, cap = StrokeCap.Round))
            drawCircle(color = theme.accent.copy(alpha = routeAlpha), radius = 3.6f * scale, center = p0)

            val t = light.floatValue
            if (t >= 0f && progress >= 0.999f) {
                val inv = 1f - t
                val lx = inv * inv * p0.x + 2f * inv * t * midX + t * t * p1.x
                val ly = inv * inv * p0.y + 2f * inv * t * midY + t * t * p1.y
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(theme.accentSoft.copy(alpha = 0.55f), Color.Transparent),
                        center = Offset(lx, ly),
                        radius = 9f * scale
                    ),
                    radius = 9f * scale,
                    center = Offset(lx, ly)
                )
                drawCircle(color = theme.accent, radius = 2.6f * scale, center = Offset(lx, ly))
            }
        } else if (origin != null) {
            drawCircle(color = theme.accent, radius = 3.6f * scale, center = point(origin))
        }

        if (dest != null) {
            val p = point(dest)
            val fade = flagFade.value
            drawCircle(color = theme.warm.copy(alpha = fade), radius = 3.8f * scale, center = p)
            drawCircle(color = theme.warm.copy(alpha = 0.5f * fade), radius = 8f * scale, center = p, style = Stroke(width = 1.2f * scale))
            if (destFlag != null) {
                val fw = 30f * scale
                val fh = 20f * scale
                val top = (p.y - fh - 12f * scale).coerceAtLeast(2f * scale)
                val openStart = p.x + fw + 4f * scale > size.width
                val left = if (openStart) p.x - fw else p.x
                drawLine(
                    color = theme.secondaryText.copy(alpha = 0.8f * fade),
                    start = p,
                    end = Offset(p.x, top),
                    strokeWidth = 1.3f * scale
                )
                val phase = wave.floatValue
                if (phase >= 0f) {
                    // Waving flag: the cached bitmap is drawn as vertical strips shifted by a sine wave whose
                    // amplitude grows away from the pole. Only value-class offsets/sizes per strip: no allocation.
                    val strips = FLAG_WAVE_STRIPS
                    val srcW = destFlag.width
                    val srcH = destFlag.height
                    val amp = 1.6f * scale
                    val twoPi = (2.0 * PI).toFloat()
                    for (i in 0 until strips) {
                        val sx0 = srcW * i / strips
                        val sx1 = srcW * (i + 1) / strips
                        val dx0 = (left + fw * i / strips).roundToInt()
                        val dx1 = (left + fw * (i + 1) / strips).roundToInt()
                        // Distance from the pole (0 at the pole, 1 at the free end), mirrored when the flag opens start-wards.
                        val reach = if (openStart) 1f - (i + 0.5f) / strips else (i + 0.5f) / strips
                        val s = sin(twoPi * (phase - reach * 0.9f))
                        val dy = s * amp * reach
                        drawImage(
                            image = destFlag,
                            srcOffset = IntOffset(sx0, 0),
                            srcSize = IntSize(sx1 - sx0, srcH),
                            dstOffset = IntOffset(dx0, (top + dy).roundToInt()),
                            dstSize = IntSize(dx1 - dx0 + 1, fh.roundToInt()),
                            alpha = fade
                        )
                        // Soft fold shading follows the slope of the wave.
                        val shade = cos(twoPi * (phase - reach * 0.9f)) * reach
                        drawRect(
                            color = if (shade > 0f) Color.White else Color.Black,
                            topLeft = Offset(dx0.toFloat(), top + dy),
                            size = Size((dx1 - dx0 + 1).toFloat(), fh),
                            alpha = 0.10f * abs(shade) * fade
                        )
                    }
                } else {
                    val frame = Path().apply {
                        addRoundRect(RoundRect(left, top, left + fw, top + fh, CornerRadius(3f * scale)))
                    }
                    clipPath(frame) {
                        drawImage(
                            image = destFlag,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(destFlag.width, destFlag.height),
                            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                            dstSize = IntSize(fw.roundToInt(), fh.roundToInt()),
                            alpha = fade
                        )
                    }
                    drawPath(frame, color = theme.textPrimary.copy(alpha = 0.28f * fade), style = Stroke(width = 1f * scale))
                }
            }
        }
    }
}
