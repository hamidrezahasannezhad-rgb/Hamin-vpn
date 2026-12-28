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
import com.v2ray.ang.ui.mobile.home.aurora.MidnightAuroraTheme

/**
 * HAMIN Aurora design tokens and small glass components shared by the tab screens.
 * Brand colors: #00C9C8 (teal), #38A8FF (blue), #A4E8F0 (ice), #142B3A (deep slate).
 */
object HaminColors {
    val Teal = Color(0xFF00C9C8)
    val Blue = Color(0xFF38A8FF)
    val Ice = Color(0xFFA4E8F0)
    val Slate = Color(0xFF142B3A)
    val BackgroundTop = MidnightAuroraTheme.backgroundTop
    val BackgroundMid = MidnightAuroraTheme.backgroundMid
    val BackgroundBottom = MidnightAuroraTheme.backgroundBottom
    val TextPrimary = Color.White
    val TextSecondary = MidnightAuroraTheme.secondaryText
    val Glass = Color(0x14FFFFFF)
    val GlassStrong = Color(0x24FFFFFF)
    val GlassBorder = Color(0x26FFFFFF)
    val Success = Color(0xFF3DDC97)
    val Danger = Color(0xFFFF8A80)
    val Warning = Color(0xFFFFCF98)
    val NavBackground = Color(0xE60E2238)
    val SheetBackground = Color(0xFF0B2036)

    val backgroundBrush: Brush
        get() = Brush.verticalGradient(listOf(BackgroundTop, BackgroundMid, BackgroundBottom))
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
