package com.v2ray.ang.ui.mobile.hamin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * HAMIN Aurora colors of the current theme (Aurora Dark, Pure AMOLED or Crystal Light), read from
 * [LocalAuroraPalette]. Names are kept from the first design so screens did not need new call sites.
 */
object HaminColors {
    val Teal: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.primary
    val Blue: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.secondary
    val Ice: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.accentSoft
    val BackgroundTop: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.background
    val BackgroundMid: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.backgroundAccent
    val BackgroundBottom: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.background
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.textMuted
    val Glass: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.glass
    val GlassStrong: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.cardElevated
    val GlassBorder: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.cardStroke
    val Success: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.connected
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.error
    val Warning: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.warning
    val NavBackground: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.nav
    val SheetBackground: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.sheet
    val Divider: Color @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.divider

    val backgroundBrush: Brush
        @Composable @ReadOnlyComposable get() = LocalAuroraPalette.current.backgroundBrush
}

/** A translucent rounded card with a hairline border (glassmorphism without a blur pass, cheap on the GPU). */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (highlighted) HaminColors.Teal.copy(alpha = 0.12f) else HaminColors.Glass)
            .border(1.dp, if (highlighted) HaminColors.Teal.copy(alpha = 0.55f) else HaminColors.GlassBorder, shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(contentPadding),
        content = content
    )
}

/** Title row used at the top of every tab. */
@Composable
fun HaminTabHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = HaminColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = HaminColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        actions()
    }
}

/** A small pill used for filters and switches. */
@Composable
fun HaminChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) HaminColors.Teal.copy(alpha = 0.22f) else HaminColors.Glass)
            .border(1.dp, if (selected) HaminColors.Teal else HaminColors.GlassBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) HaminColors.Ice else HaminColors.TextSecondary,
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}

/** A compact action button with an icon and a label. */
@Composable
fun HaminActionButton(
    iconRes: Int,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = HaminColors.Ice,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(HaminColors.Glass)
            .border(1.dp, HaminColors.GlassBorder, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (enabled) HaminColors.TextPrimary else HaminColors.TextSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** One row in a settings-style list (icon, title, optional subtitle). */
@Composable
fun HaminListRow(
    iconRes: Int,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(HaminColors.Teal.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = HaminColors.Teal,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = HaminColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, color = HaminColors.TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

/** Section label above a group of rows. */
@Composable
fun HaminSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = HaminColors.Teal,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 6.dp)
    )
}
