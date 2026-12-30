package com.v2ray.ang.ui.mobile.hamin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.hamin.v3.select.BestConnectFailure
import com.v2ray.ang.vm.BestConnectUiState
import com.v2ray.ang.vm.BestConnectUiState.Phase

/** HAMIN: progress and outcome of "connect best", on the Servers tab and on Home. */
@Composable
fun BestConnectCard(
    state: BestConnectUiState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(modifier = modifier, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bestConnectTitle(state),
                    color = when (state.phase) {
                        Phase.Connected -> HaminColors.Success
                        Phase.Failed -> HaminColors.Danger
                        else -> HaminColors.TextPrimary
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                bestConnectDetail(state)?.let {
                    Text(text = it, color = HaminColors.TextSecondary, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            if (state.running) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = HaminColors.Danger) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.hamin_dismiss), color = HaminColors.Teal) }
            }
        }
        if (state.running) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = HaminColors.Teal, trackColor = HaminColors.GlassStrong)
        }
    }
}

@Composable
private fun bestConnectTitle(state: BestConnectUiState): String = when (state.phase) {
    Phase.Testing -> stringResource(R.string.hamin_best_testing, state.testCount)
    Phase.Connecting -> stringResource(R.string.hamin_best_connecting, state.attempt, state.maxAttempts)
    Phase.Verifying -> stringResource(R.string.hamin_best_verifying)
    Phase.Connected -> stringResource(R.string.hamin_best_connected)
    Phase.Failed -> stringResource(R.string.hamin_best_failed)
    Phase.Cancelled -> stringResource(R.string.hamin_best_cancelled)
}

@Composable
private fun bestConnectDetail(state: BestConnectUiState): String? = when (state.phase) {
    Phase.Testing -> stringResource(R.string.hamin_best_testing_hint)
    Phase.Connecting, Phase.Verifying -> state.serverName.takeIf { it.isNotBlank() }
    Phase.Connected -> listOfNotNull(
        state.serverName.takeIf { it.isNotBlank() },
        state.latencyMillis.takeIf { it > 0 }?.let { stringResource(R.string.hamin_ping_ms, it.toLong()) },
    ).joinToString(" · ").ifBlank { null }
    Phase.Failed -> when (state.failure) {
        BestConnectFailure.EMPTY_SCOPE -> stringResource(R.string.hamin_best_err_empty)
        BestConnectFailure.TEST_FAILED -> stringResource(R.string.hamin_best_err_test)
        BestConnectFailure.NONE_REACHABLE -> stringResource(R.string.hamin_best_err_none)
        BestConnectFailure.ALL_ATTEMPTS_FAILED -> stringResource(R.string.hamin_best_err_attempts, state.attempt.coerceAtLeast(1))
        null -> stringResource(R.string.hamin_best_err_test)
    }
    Phase.Cancelled -> null
}
