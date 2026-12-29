package com.v2ray.ang.ui.mobile.hamin

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * HAMIN Aurora reusable components: buttons, status pills, choice rows, sheet and dialog styles.
 * All colors come from the active palette, so every screen follows the chosen theme.
 * HAMIN Development Team
 */

enum class AuroraButtonKind { Primary, Tonal, Outline }

/** Design-system button. Primary is filled with the accent; Tonal is a glass fill; Outline is a stroke only. */
@Composable
fun AuroraButton(
    text: String,
    modifier: Modifier = Modifier,
    kind: AuroraButtonKind = AuroraButtonKind.Primary,
    iconRes: Int? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = Aurora.palette
    val shape = RoundedCornerShape(16.dp)
    val (fill, content, stroke) = when (kind) {
        AuroraButtonKind.Primary -> Triple(p.primary, p.onPrimary, Color.Transparent)
        AuroraButtonKind.Tonal -> Triple(p.primary.copy(alpha = 0.14f), p.textPrimary, p.primary.copy(alpha = 0.35f))
        AuroraButtonKind.Outline -> Triple(Color.Transparent, p.primary, p.cardStroke)
    }
    val alpha = if (enabled) 1f else 0.45f
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(fill.copy(alpha = fill.alpha * alpha))
            .border(1.dp, stroke, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { role = Role.Button }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (iconRes != null) {
            Icon(painterResource(iconRes), contentDescription = null, tint = content.copy(alpha = alpha), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            color = content.copy(alpha = alpha),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** A rounded status pill with a dot: connection state, test result, markers. */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier, showDot: Boolean = true) {
    val reduced = rememberReducedMotion()
    val animated by animateColorAsState(color, AuroraAnim.spec(reduced), label = "pill")
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(animated.copy(alpha = 0.14f))
            .border(1.dp, animated.copy(alpha = 0.40f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showDot) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(animated))
            Spacer(Modifier.width(7.dp))
        }
        Text(text = text, color = animated, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One option of an [AuroraChoiceRow]. */
data class AuroraChoice<T>(val value: T, val label: String)

/** A segmented single-choice row (theme, dashboard style). Wraps nothing: options share the width. */
@Composable
fun <T> AuroraChoiceRow(
    options: List<AuroraChoice<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = Aurora.palette
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(p.glass)
            .border(1.dp, p.cardStroke, shape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { option ->
            val isSelected = option.value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (isSelected) p.primary.copy(alpha = 0.18f) else Color.Transparent)
                    .border(1.dp, if (isSelected) p.primary.copy(alpha = 0.6f) else Color.Transparent, RoundedCornerShape(11.dp))
                    .clickable { onSelect(option.value) }
                    .semantics {
                        role = Role.RadioButton
                        this.selected = isSelected
                    }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option.label,
                    color = if (isSelected) p.textPrimary else p.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Design-system bottom sheet: palette sheet color, top drag handle, rounded top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuroraBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = Aurora.palette
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = p.sheet,
        contentColor = p.textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        scrimColor = Color.Black.copy(alpha = if (p.isDark) 0.55f else 0.32f),
        content = content,
    )
}

/** Design-system alert dialog with palette colors. [confirmText] is always a real action. */
@Composable
fun AuroraAlertDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    dismissText: String? = null,
    destructive: Boolean = false,
) {
    val p = Aurora.palette
    AlertDialog(
        onDismissRequest = onDismissRequest,
        containerColor = p.sheet,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, color = p.textPrimary, fontWeight = FontWeight.Bold) },
        text = { Text(message, color = p.textSecondary) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText, color = if (destructive) p.error else p.primary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = dismissText?.let {
            { TextButton(onClick = onDismissRequest) { Text(it, color = p.textSecondary) } }
        }
    )
}

/** A hairline divider inside cards. */
@Composable
fun AuroraDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Aurora.palette.divider)
    )
}
