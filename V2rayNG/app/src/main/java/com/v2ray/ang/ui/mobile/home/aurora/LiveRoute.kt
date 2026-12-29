package com.v2ray.ang.ui.mobile.home.aurora

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.ui.mobile.hamin.CountryResolver
import com.v2ray.ang.ui.mobile.hamin.rememberFlagBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** HAMIN Live Route card on the home screen: the map of this connection, its origin and exit, and the exit test. */
@Composable
internal fun LiveRouteCard(
    theme: AuroraTheme,
    modifier: Modifier,
    originCode: String?,
    originIp: String?,
    originChecking: Boolean,
    originFailed: Boolean,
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
    val countryByCode = remember { AuroraMapData.countries.associateBy { it.code } }
    val originCountry = originCode?.let { countryByCode[it] }
    val exitCountry = exitCode?.let { countryByCode[it] }
    val exitFlag = rememberFlagBitmap(exitCode)
    val connected = connectionState == AuroraConnectionState.Connected
    val animTime = rememberAuroraClock(active = animate && connected, reducedMotion = reducedMotion)
    val routeAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    val flagAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(originCode, exitCode, connectionState) {
        val target = when (connectionState) {
            AuroraConnectionState.Connected -> 1f
            AuroraConnectionState.Connecting -> 0.45f
            else -> 0.18f
        }
        routeAlpha.animateTo(target, androidx.compose.animation.core.tween(theme.motion.routeFadeMs))
    }
    LaunchedEffect(exitCode) {
        if (!exitCode.isNullOrEmpty()) {
            flagAlpha.snapTo(0f)
            flagAlpha.animateTo(1f, androidx.compose.animation.core.tween(theme.motion.flagSwitchMs))
        }
    }
    Column(modifier = modifier.padding(vertical = 12.dp)) {
        Text(
            text = stringResource(R.string.hamin_live_route_title),
            color = theme.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        AuroraMap(
            theme = theme,
            origin = originCountry,
            dest = exitCountry,
            destFlag = exitFlag,
            animTimeMs = animTime,
            reducedMotion = reducedMotion,
            routeAlpha = routeAlpha.value,
            flagAlpha = flagAlpha.value,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(AuroraMapData.REF_WIDTH / AuroraMapData.REF_HEIGHT)
        )
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.hamin_map_origin) + ": " + when {
                        originChecking -> stringResource(R.string.hamin_checking)
                        originCode != null -> CountryResolver.displayName(originCode)
                        else -> unknown
                    },
                    color = theme.secondaryText,
                    fontSize = 12.sp
                )
                Text(
                    text = stringResource(R.string.hamin_map_exit) + ": " + (exitCode?.let { CountryResolver.displayName(it) } ?: unknown),
                    color = theme.secondaryText,
                    fontSize = 12.sp
                )
            }
            if (onCheckOrigin != null) {
                Text(
                    text = stringResource(R.string.hamin_origin_check_button),
                    color = theme.accent,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onCheckOrigin)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
        if (originFailed) {
            Text(stringResource(R.string.hamin_origin_check_failed), color = theme.error, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (connected) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                ExitDetails(theme, exitTest, exitCode, exitIp, isTesting, unknown)
                ExitMismatch(theme, declaredCode, exitCode)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.hamin_map_disclaimer),
            color = theme.secondaryText.copy(alpha = 0.85f),
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

@Composable
private fun rememberAuroraClock(active: Boolean, reducedMotion: Boolean): Long {
    var timeMs by remember { mutableStateOf(0L) }
    LaunchedEffect(active, reducedMotion) {
        if (!active || reducedMotion) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                timeMs += ((now - last) / 1_000_000L).coerceAtLeast(0L)
                last = now
            }
        }
    }
    return timeMs
}

@Composable
private fun rememberMapBitmap(theme: AuroraTheme): ImageBitmap {
    return remember(theme) {
        val w = AuroraMapData.REF_WIDTH.toInt()
        val h = AuroraMapData.REF_HEIGHT.toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((theme.mapDot.alpha * 255).toInt(), (theme.mapDot.red * 255).toInt(), (theme.mapDot.green * 255).toInt(), (theme.mapDot.blue * 255).toInt())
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

/** Reference-frame position of a country on the dotted map (same projection the map image uses). */
private fun refPoint(country: AuroraCountry): Offset =
    Offset(190f + 1.18f * country.longitude, 135f - 1.18f * country.latitude)

@Composable
private fun AuroraMap(
    theme: AuroraTheme,
    origin: AuroraCountry?,
    dest: AuroraCountry?,
    destFlag: ImageBitmap?,
    animTimeMs: Long,
    reducedMotion: Boolean,
    routeAlpha: Float,
    flagAlpha: Float,
    modifier: Modifier = Modifier
) {
    val mapBitmap = rememberMapBitmap(theme)
    Canvas(modifier = modifier) {
        val scale = size.width / AuroraMapData.REF_WIDTH
        drawImage(
            image = mapBitmap,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
        )
        fun point(country: AuroraCountry): Offset = refPoint(country) * scale

        var lightT = 0f
        if (origin != null && dest != null && origin.code != dest.code) {
            val p0 = point(origin)
            val p1 = point(dest)
            val midX = (p0.x + p1.x) / 2f
            val midY = (min(p0.y, p1.y) - abs(p1.x - p0.x) * 0.36f).coerceAtLeast(8f * scale)
            val alpha = routeAlpha
            val path = Path().apply {
                moveTo(p0.x, p0.y)
                quadraticTo(midX, midY, p1.x, p1.y)
            }
            drawPath(path, color = theme.accent.copy(alpha = 0.22f * alpha), style = Stroke(width = 7f * scale, cap = StrokeCap.Round))
            drawPath(path, color = theme.accent.copy(alpha = 0.85f * alpha), style = Stroke(width = 1.8f * scale, cap = StrokeCap.Round))
            drawCircle(color = theme.accent.copy(alpha = 0.9f * alpha), radius = 4.5f * scale, center = p0)
            drawCircle(color = theme.warm.copy(alpha = 0.9f * alpha), radius = 4.0f * scale, center = p1)

            lightT = if (reducedMotion) 0.5f else (animTimeMs % 3600L) / 3600L.toFloat()
            val inv = 1f - lightT
            val lx = inv * inv * p0.x + 2f * inv * lightT * midX + lightT * lightT * p1.x
            val ly = inv * inv * p0.y + 2f * inv * lightT * midY + lightT * lightT * p1.y
            drawCircle(color = theme.accentSoft.copy(alpha = 0.25f * alpha), radius = 9f * scale, center = Offset(lx, ly))
            drawCircle(color = Color.White.copy(alpha = alpha), radius = 3.2f * scale, center = Offset(lx, ly))
        } else if (origin != null) {
            drawCircle(color = theme.accent.copy(alpha = 0.9f), radius = 4.5f * scale, center = point(origin))
        }
        if (dest != null && (origin == null || origin.code == dest.code)) {
            drawCircle(color = theme.warm, radius = 4.5f * scale, center = point(dest))
        }
        if (dest != null && destFlag != null) {
            val p = point(dest)
            val flagW = 55.2f * scale
            val flagH = 32.2f * scale
            val poleH = flagH + 8f * scale
            val openLeft = p.x > size.width - flagW - 16f * scale
            val poleX = p.x
            val baseY = p.y
            val topY = (baseY - poleH).coerceAtLeast(5f * scale)
            val xStart = if (openLeft) poleX - flagW else poleX
            val nearDest = if (origin != null) ((lightT - 0.86f) / 0.14f).coerceIn(0f, 1f) else 0f
            val amplitude = (3.25f + (6f - 3.25f) * nearDest) * scale
            val fade = flagAlpha

            val haloRadius = flagW * 0.85f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.warm.copy(alpha = 0.22f * fade), Color.Transparent),
                    center = Offset(poleX, topY + flagH / 2f),
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = Offset(poleX, topY + flagH / 2f)
            )
            drawLine(
                color = theme.secondaryText.copy(alpha = 0.8f * fade),
                start = Offset(poleX, baseY),
                end = Offset(poleX, topY),
                strokeWidth = 1.6f * scale
            )
            drawCircle(color = theme.warm.copy(alpha = fade), radius = 2.2f * scale, center = Offset(poleX, topY))

            val cols = 20
            val phase = if (reducedMotion) 0f else (animTimeMs % 2100L) / 2100L.toFloat() * (2f * PI.toFloat())
            val colW = flagW / cols
            val srcW = max(1, destFlag.width / cols)
            for (i in 0 until cols) {
                val u = i / (cols - 1f)
                val wave = sin(phase - u * 3.4f)
                val dy = amplitude * u * wave
                drawImage(
                    image = destFlag,
                    srcOffset = IntOffset(i * srcW, 0),
                    srcSize = IntSize(srcW, destFlag.height),
                    dstOffset = IntOffset((xStart + i * colW).roundToInt(), (topY + dy).roundToInt()),
                    dstSize = IntSize((colW + 1.5f).roundToInt(), flagH.roundToInt()),
                    alpha = fade
                )
                val shade = (0.16f + 0.22f * sin(phase - u * 3.4f + 1.2f)).coerceIn(0f, 0.4f) * fade
                drawRect(
                    color = Color.Black.copy(alpha = shade),
                    topLeft = Offset(xStart + i * colW, topY + dy),
                    size = Size(colW + 1f, flagH)
                )
                val light = (0.10f * sin(phase - u * 3.4f + 3.6f)).coerceAtLeast(0f) * fade
                if (light > 0f) {
                    drawRect(
                        color = Color.White.copy(alpha = light),
                        topLeft = Offset(xStart + i * colW, topY + dy),
                        size = Size(colW + 1f, flagH)
                    )
                }
            }
            if (nearDest > 0.05f) {
                drawCircle(
                    color = theme.warm.copy(alpha = 0.75f * nearDest),
                    radius = (12f + 6f * nearDest) * scale,
                    center = p,
                    style = Stroke(width = 1.6f * scale)
                )
            }
        }
    }
}
