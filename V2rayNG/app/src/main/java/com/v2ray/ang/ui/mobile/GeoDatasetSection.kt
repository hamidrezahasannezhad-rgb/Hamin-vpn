package com.v2ray.ang.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.geo.GeoFileState
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.vm.GeoUiState
import java.text.DateFormat
import java.util.Date

/**
 * HAMIN: the runtime geo dataset on the Asset files screen: provider, version, release date, file status, routing check,
 * the source suggestion (applied only after the user confirms), verified update, rollback and the automatic update switch.
 */
@Composable
internal fun GeoDatasetSection(
    state: GeoUiState,
    selectedSource: String,
    enabled: Boolean,
    onUpdate: () -> Unit,
    onRollback: () -> Unit,
    onAutoUpdate: (Boolean) -> Unit,
    onUseRecommended: (String) -> Unit,
) {
    var confirmRollback by rememberSaveable { mutableStateOf(false) }
    var confirmSource by rememberSaveable { mutableStateOf<String?>(null) }
    val meta = state.status?.meta
    val notRecorded = stringResource(R.string.hamin_geo_bundled)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.hamin_geo_title), style = MaterialTheme.typography.titleMedium)
        Line(stringResource(R.string.hamin_geo_provider), meta?.repo ?: notRecorded)
        Line(stringResource(R.string.hamin_geo_version), meta?.tag ?: notRecorded)
        Line(stringResource(R.string.hamin_geo_released), meta?.publishedAt?.takeIf { it.isNotEmpty() } ?: notRecorded)
        meta?.let { Line(stringResource(R.string.hamin_geo_activated), DateFormat.getDateTimeInstance().format(Date(it.activatedAt))) }
        state.status?.files?.forEach { f ->
            val label = when (f.state) {
                GeoFileState.VERIFIED -> stringResource(R.string.hamin_geo_file_verified)
                GeoFileState.MODIFIED -> stringResource(R.string.hamin_geo_file_modified)
                GeoFileState.MISSING -> stringResource(R.string.hamin_geo_file_missing)
                GeoFileState.BUNDLED -> stringResource(R.string.hamin_geo_file_bundled)
            }
            Line(f.name, label)
        }
        if (meta != null && meta.repo != selectedSource) {
            Text(stringResource(R.string.hamin_geo_source_differs, selectedSource), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
        Line(
            stringResource(R.string.hamin_geo_routing),
            if (state.missing.isEmpty()) stringResource(R.string.hamin_geo_routing_ok)
            else stringResource(R.string.hamin_geo_routing_missing, state.missing.joinToString())
        )
        state.recommendation?.let { rec ->
            Line(stringResource(R.string.hamin_geo_recommended), rec.repo ?: "-")
            Text(rec.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.lastResult?.let {
            val time = DateFormat.getDateTimeInstance().format(Date(it.at))
            Text(
                stringResource(if (it.ok) R.string.hamin_geo_last_ok else R.string.hamin_geo_last_failed, time, it.message),
                style = MaterialTheme.typography.bodySmall,
                color = if (it.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onUpdate, enabled = enabled) { Text(stringResource(R.string.hamin_geo_update)) }
            OutlinedButton(onClick = { confirmRollback = true }, enabled = enabled && state.status?.hasBackup == true) {
                Text(stringResource(R.string.hamin_geo_rollback))
            }
        }
        val rec = state.recommendation?.repo
        if (rec != null && rec != selectedSource) {
            OutlinedButton(onClick = { confirmSource = rec }, enabled = enabled, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.hamin_geo_use_recommended))
            }
        }
    }
    SettingsSwitchItem(
        title = stringResource(R.string.hamin_geo_auto_update),
        summary = stringResource(R.string.hamin_geo_auto_update_summary),
        checked = state.autoUpdate,
        onCheckedChange = onAutoUpdate,
        enabled = enabled,
    )

    if (confirmRollback) {
        val target = state.status?.backupMeta?.let { "${it.repo} ${it.tag}" } ?: notRecorded
        ConfirmDialog(
            message = stringResource(R.string.hamin_geo_rollback_confirm, target),
            onConfirm = { confirmRollback = false; onRollback() },
            onDismiss = { confirmRollback = false },
        )
    }
    confirmSource?.let { repo ->
        ConfirmDialog(
            message = stringResource(R.string.hamin_geo_switch_confirm, repo),
            onConfirm = { confirmSource = null; onUseRecommended(repo) },
            onDismiss = { confirmSource = null },
        )
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text("$label: ", style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
