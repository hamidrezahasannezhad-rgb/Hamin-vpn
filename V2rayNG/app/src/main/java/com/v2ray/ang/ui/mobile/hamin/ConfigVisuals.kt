package com.v2ray.ang.ui.mobile.hamin

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.vm.ConfigEntry
import com.v2ray.ang.vm.ConfigHealth

/** The bundled flag image of [code] (assets/flags/<code>.png), or null when none is bundled. */
@Composable
fun rememberFlagBitmap(code: String?): ImageBitmap? {
    val context = LocalContext.current
    return remember(code) {
        if (code.isNullOrEmpty()) null else runCatching {
            context.assets.open("flags/$code.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull()
    }
}

/** A flag for [code]: the bundled image, else the emoji; nothing at all when the country is unknown. */
@Composable
fun FlagBadge(code: String?, modifier: Modifier = Modifier, width: Dp = 30.dp, height: Dp = 20.dp) {
    if (code.isNullOrEmpty()) return
    val bitmap = rememberFlagBitmap(code)
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = CountryResolver.displayName(code),
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(width, height)
                .clip(RoundedCornerShape(3.dp))
        )
    } else {
        Box(modifier = modifier.size(width, height), contentAlignment = Alignment.Center) {
            Text(text = CountryResolver.flagEmoji(code), fontSize = 16.sp)
        }
    }
}

/**
 * HAMIN: the country line of a config, the same on every card: its localized name, marked when it comes from the
 * offline GeoIP lookup of the server IP rather than from the config's name; null when unknown.
 */
@Composable
fun countryLabel(entry: ConfigEntry): String? {
    val code = entry.countryCode ?: return null
    val name = CountryResolver.displayName(code)
    return if (entry.countrySource == com.v2ray.ang.vm.CountrySource.GeoIp) {
        androidx.compose.ui.res.stringResource(com.v2ray.ang.R.string.hamin_country_by_ip, name)
    } else {
        name
    }
}

@Composable
fun healthColor(health: ConfigHealth): Color = when (health) {
    ConfigHealth.Available -> HaminColors.Success
    ConfigHealth.Failed -> HaminColors.Danger
    ConfigHealth.Testing -> HaminColors.Blue
    ConfigHealth.Untested -> HaminColors.TextSecondary
}

@Composable
fun healthLabel(health: ConfigHealth): String = when (health) {
    ConfigHealth.Available -> stringResource(R.string.hamin_health_available)
    ConfigHealth.Failed -> stringResource(R.string.hamin_health_failed)
    ConfigHealth.Testing -> stringResource(R.string.hamin_health_testing)
    ConfigHealth.Untested -> stringResource(R.string.hamin_health_untested)
}

/** "123 ms", or the health word when there is no number to show. Never invents a value. */
@Composable
fun pingText(entry: ConfigEntry, health: ConfigHealth): String =
    if (health == ConfigHealth.Available) stringResource(R.string.hamin_ping_ms, entry.delayMillis) else healthLabel(health)

/** "5 min ago"-style time of the last test, or null when unknown. */
fun relativeTestTime(testedAt: Long, now: Long = System.currentTimeMillis()): String? {
    if (testedAt <= 0L) return null
    return DateUtils.getRelativeTimeSpanString(testedAt, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
}

/** A tiny rounded tag (protocol, transport, security, markers). */
@Composable
fun MiniTag(text: String, color: Color = HaminColors.Ice, modifier: Modifier = Modifier) {
    if (text.isBlank()) return
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text = text, color = color, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
