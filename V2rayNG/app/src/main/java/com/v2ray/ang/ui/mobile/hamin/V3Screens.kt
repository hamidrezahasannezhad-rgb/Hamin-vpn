package com.v2ray.ang.ui.mobile.hamin

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.hamin.v3.engine.LabResultEntry
import com.v2ray.ang.hamin.v3.engine.LabRunState
import com.v2ray.ang.hamin.v3.engine.SessionEndReason
import com.v2ray.ang.hamin.v3.engine.SessionRecord
import com.v2ray.ang.hamin.v3.engine.V3Event
import com.v2ray.ang.hamin.v3.engine.V3EventKind
import com.v2ray.ang.hamin.v3.engine.V3StateCodec
import com.v2ray.ang.hamin.v3.engine.V3UiRepository
import com.v2ray.ang.hamin.v3.lab.TrialVariable
import java.util.Locale
import java.util.TimeZone

/** The three HAMIN smart screens opened from the Tools tab. */
enum class HaminSubScreen { Ai, Lab, Stats }

/** Full-screen page with a back row; Back closes it. */
@Composable
fun HaminSubPage(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .verticalScroll(rememberScrollState())
            .padding(bottom = contentPadding.calculateBottomPadding() + 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) {
            IconButton(onClick = onBack) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back_24dp),
                    contentDescription = stringResource(R.string.hamin_v3_back),
                    tint = HaminColors.TextPrimary
                )
            }
        }
        HaminTabHeader(title = title, subtitle = subtitle)
        content()
    }
}

// ---------- formatting (all from measured values) ----------

@Composable
private fun kbpsText(kbps: Int?): String = when {
    kbps == null -> stringResource(R.string.hamin_unknown)
    kbps >= 1000 -> stringResource(R.string.hamin_v3_mbps, String.format(Locale.US, "%.1f", kbps / 1000.0))
    else -> stringResource(R.string.hamin_v3_kbps, kbps)
}

@Composable
private fun msText(ms: Int?): String = if (ms == null) stringResource(R.string.hamin_unknown) else stringResource(R.string.hamin_v3_ms, ms)

private fun durationText(millis: Long): String {
    val total = (millis / 1000L).coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

private fun relative(atMillis: Long): String =
    DateUtils.getRelativeTimeSpanString(atMillis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

@Composable
private fun EmptyNote(text: String = stringResource(R.string.hamin_v3_no_data)) {
    Text(text, color = HaminColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = HaminColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = HaminColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

private fun nameOr(profileId: String): String =
    profileId.takeIf { it.isNotBlank() }?.let { V3UiRepository.serverName(it).ifBlank { null } } ?: "—"

@Composable
private fun reasonText(code: String): String = when (code) {
    "IMPROVED" -> stringResource(R.string.hamin_ai_reason_improved)
    "NO_MEASURABLE_GAIN" -> stringResource(R.string.hamin_ai_reason_no_gain)
    "BASELINE_UNVERIFIED" -> stringResource(R.string.hamin_ai_reason_baseline)
    "CANDIDATE_FAILED" -> stringResource(R.string.hamin_ai_reason_failed)
    "MORE_SAMPLES_NEEDED" -> stringResource(R.string.hamin_ai_reason_more_samples)
    "SLOWER_REAL_TRAFFIC" -> stringResource(R.string.hamin_ai_reason_slower)
    else -> code
}

@Composable
private fun variableText(name: String): String = when (name) {
    TrialVariable.PROFILE.name -> stringResource(R.string.hamin_lab_var_profile)
    TrialVariable.DNS.name -> stringResource(R.string.hamin_lab_var_dns)
    TrialVariable.MUX.name -> stringResource(R.string.hamin_lab_var_mux)
    TrialVariable.IP_VERSION.name -> stringResource(R.string.hamin_lab_var_ip)
    else -> name
}

/** "DNS: google" style label; profile candidates show the server name, never its address. */
@Composable
private fun candidateText(variable: String, value: String): String =
    variableText(variable) + ": " + if (variable == TrialVariable.PROFILE.name) nameOr(value) else value

// ---------- HAMIN AI ----------

@Composable
fun HaminAiScreen(connected: Boolean, onBack: () -> Unit, contentPadding: PaddingValues) {
    val state by V3UiRepository.state.collectAsStateWithLifecycle()
    val live = state.live
    val p = Aurora.palette
    HaminSubPage(stringResource(R.string.hamin_ai_title), stringResource(R.string.hamin_ai_subtitle), onBack, contentPadding) {
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.hamin_ai_auto_title), color = HaminColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Switch(
                    checked = state.autoEnabled,
                    onCheckedChange = { V3UiRepository.setAutoEnabled(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = HaminColors.Teal, checkedThumbColor = p.onPrimary)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.hamin_ai_auto_desc), color = HaminColors.TextSecondary, fontSize = 12.sp)
        }

        HaminSectionLabel(stringResource(R.string.hamin_ai_live))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val fresh = connected && live.running && live.updatedAtMillis > 0L
            if (!connected) {
                EmptyNote(stringResource(R.string.hamin_v3_needs_connection))
            } else if (!fresh) {
                EmptyNote()
            } else {
                val (label, color) = when (live.health) {
                    "HEALTHY" -> stringResource(R.string.hamin_ai_health_healthy) to p.connected
                    "WEAK" -> stringResource(R.string.hamin_ai_health_weak) to p.warning
                    "CONNECTED_NO_DATA" -> stringResource(R.string.hamin_ai_health_no_data) to p.error
                    else -> stringResource(R.string.hamin_ai_health_disconnected) to p.error
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(label, color)
                    val flow = when (live.flow) {
                        "FLOWING" -> stringResource(R.string.hamin_ai_flow_flowing)
                        "IDLE" -> stringResource(R.string.hamin_ai_flow_idle)
                        "SENDING_WAITING" -> stringResource(R.string.hamin_ai_flow_waiting)
                        "SENDING_NO_RESPONSE" -> stringResource(R.string.hamin_ai_flow_no_response)
                        else -> null
                    }
                    if (flow != null) StatusPill(flow, if (live.flow == "SENDING_NO_RESPONSE") p.error else p.secondary, showDot = false)
                }
                Spacer(Modifier.height(8.dp))
                MetricRow(stringResource(R.string.hamin_ai_route), live.serverName.ifBlank { nameOr(live.profileId) })
                MetricRow(stringResource(R.string.hamin_ai_latency), msText(live.latencyMillis))
                MetricRow(stringResource(R.string.hamin_ai_jitter), live.jitterMillis?.let { msText(it) } ?: stringResource(R.string.hamin_v3_evaluating))
                MetricRow(stringResource(R.string.hamin_ai_throughput), kbpsText(live.throughputKbps))
                MetricRow(
                    stringResource(R.string.hamin_ai_stability),
                    if (live.stabilityVerified && live.stability != null) "${live.stability}/100" else stringResource(R.string.hamin_v3_evaluating)
                )
                MetricRow(stringResource(R.string.hamin_ai_best_route), nameOr(live.bestProfileId))
                Text(
                    stringResource(R.string.hamin_v3_last_reading, relative(live.updatedAtMillis)) + " · " +
                        stringResource(R.string.hamin_ai_memory_count, state.memoryEntries),
                    color = HaminColors.TextMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)
                )
            }
            if (connected) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuroraButton(
                        text = stringResource(R.string.hamin_ai_check_now),
                        kind = AuroraButtonKind.Tonal,
                        modifier = Modifier.weight(1f),
                        onClick = { V3UiRepository.checkNow() }
                    )
                    AuroraButton(
                        text = stringResource(if (live.optimizerRunning) R.string.hamin_ai_optimizing else R.string.hamin_ai_optimize_now),
                        enabled = !live.optimizerRunning && state.labStatus.state != LabRunState.RUNNING,
                        modifier = Modifier.weight(1f),
                        onClick = { V3UiRepository.optimizeNow() }
                    )
                }
            }
        }

        HaminSectionLabel(stringResource(R.string.hamin_ai_decisions))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val events = state.events.takeLast(20).asReversed()
            if (events.isEmpty()) EmptyNote()
            val lastUndoable = state.events.lastOrNull { it.kind == V3EventKind.FAILOVER_SWITCH || it.kind == V3EventKind.OPTIMIZER_KEPT }
            events.forEachIndexed { i, e ->
                if (i > 0) AuroraDivider()
                EventRow(e, canUndo = connected && e === lastUndoable && e.fromProfileId.isNotBlank() &&
                    (e.kind == V3EventKind.FAILOVER_SWITCH || e.toProfileId.isNotBlank()))
            }
        }
    }
}

@Composable
private fun EventRow(e: V3Event, canUndo: Boolean) {
    val parts = e.detail.split(':')
    val change = if (parts.size >= 2) candidateText(parts[0], parts[1]) else e.detail
    val reason = parts.getOrNull(2)?.let { reasonText(it) }.orEmpty()
    val text = when (e.kind) {
        V3EventKind.FAILOVER_SWITCH -> stringResource(R.string.hamin_ai_ev_failover_switch, nameOr(e.fromProfileId), nameOr(e.toProfileId))
        V3EventKind.FAILOVER_SUGGESTED -> stringResource(R.string.hamin_ai_ev_failover_suggested, nameOr(e.fromProfileId), nameOr(e.toProfileId))
        V3EventKind.FAILOVER_EXHAUSTED -> stringResource(R.string.hamin_ai_ev_failover_exhausted)
        V3EventKind.NO_RESPONSE -> stringResource(R.string.hamin_ai_ev_no_response, nameOr(e.fromProfileId))
        V3EventKind.IP_CHANGED -> stringResource(R.string.hamin_ai_ev_ip_changed)
        V3EventKind.OPTIMIZER_KEPT -> stringResource(R.string.hamin_ai_ev_kept, change)
        V3EventKind.OPTIMIZER_ROLLED_BACK -> stringResource(R.string.hamin_ai_ev_rolled_back, change, reason)
        V3EventKind.OPTIMIZER_GUARD_REJECTED -> stringResource(R.string.hamin_ai_ev_guard, change)
        V3EventKind.OPTIMIZER_NO_BASELINE -> stringResource(R.string.hamin_ai_ev_no_baseline)
        V3EventKind.UNDO -> stringResource(R.string.hamin_ai_ev_undo, nameOr(e.toProfileId))
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, color = HaminColors.TextPrimary, fontSize = 13.sp)
            Text(relative(e.atMillis), color = HaminColors.TextMuted, fontSize = 11.sp)
        }
        if (canUndo) {
            Spacer(Modifier.width(8.dp))
            AuroraButton(
                text = stringResource(R.string.hamin_ai_undo),
                kind = AuroraButtonKind.Outline,
                onClick = { V3UiRepository.undoSwitch(e.fromProfileId) }
            )
        }
    }
}

// ---------- Network Lab ----------

@Composable
fun NetworkLabScreen(connected: Boolean, onBack: () -> Unit, contentPadding: PaddingValues) {
    val state by V3UiRepository.state.collectAsStateWithLifecycle()
    var variableName by rememberSaveable { mutableStateOf(TrialVariable.PROFILE.name) }
    val lab = state.labStatus
    val running = lab.state == LabRunState.RUNNING || lab.state == LabRunState.STOPPING
    HaminSubPage(stringResource(R.string.hamin_lab_title), stringResource(R.string.hamin_lab_subtitle), onBack, contentPadding) {
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.hamin_lab_variable), color = HaminColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            AuroraChoiceRow(
                options = TrialVariable.entries.map { AuroraChoice(it.name, variableText(it.name)) },
                selected = variableName,
                onSelect = { if (!running) variableName = it },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            when {
                !connected -> EmptyNote(stringResource(R.string.hamin_v3_needs_connection))
                lab.state == LabRunState.RUNNING -> Text(stringResource(R.string.hamin_lab_running, lab.done, lab.total), color = HaminColors.Teal, fontSize = 13.sp)
                lab.state == LabRunState.STOPPING -> Text(stringResource(R.string.hamin_lab_stopping), color = HaminColors.Warning, fontSize = 13.sp)
                lab.state == LabRunState.NEEDS_CONNECTION -> EmptyNote(stringResource(R.string.hamin_v3_needs_connection))
            }
            if (connected) {
                Spacer(Modifier.height(8.dp))
                if (running) {
                    AuroraButton(
                        text = stringResource(R.string.hamin_lab_stop),
                        kind = AuroraButtonKind.Outline,
                        iconRes = R.drawable.ic_stop_24dp,
                        enabled = lab.state == LabRunState.RUNNING,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { V3UiRepository.stopLab() }
                    )
                } else {
                    AuroraButton(
                        text = stringResource(R.string.hamin_lab_run),
                        iconRes = R.drawable.ic_play_24dp,
                        enabled = !state.live.optimizerRunning,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { TrialVariable.entries.firstOrNull { it.name == variableName }?.let { V3UiRepository.runLab(it) } }
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            HaminSectionLabel(stringResource(R.string.hamin_lab_results), modifier = Modifier.weight(1f))
            if (state.labResults.isNotEmpty() && !running) {
                AuroraButton(text = stringResource(R.string.hamin_v3_clear), kind = AuroraButtonKind.Outline, onClick = { V3UiRepository.clearLab() })
            }
        }
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val results = state.labResults.asReversed()
            if (results.isEmpty()) EmptyNote()
            results.forEachIndexed { i, r ->
                if (i > 0) AuroraDivider()
                LabResultRow(r)
            }
        }
    }
}

@Composable
private fun LabResultRow(r: LabResultEntry) {
    val p = Aurora.palette
    val (label, color) = when (r.decision) {
        "KEEP" -> stringResource(R.string.hamin_lab_better) to p.connected
        "GUARD_REJECTED" -> stringResource(R.string.hamin_lab_blocked) to p.warning
        else -> stringResource(R.string.hamin_lab_not_better) to p.textSecondary
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(candidateText(r.variable, r.candidate), color = HaminColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            StatusPill(label, color, showDot = false)
        }
        if (r.decision != "GUARD_REJECTED") {
            Text(
                stringResource(R.string.hamin_lab_before_after, msText(r.baseLatencyMillis) + " · " + kbpsText(r.baseKbps), msText(r.candLatencyMillis) + " · " + kbpsText(r.candKbps)),
                color = HaminColors.TextSecondary, fontSize = 12.sp
            )
            Text(
                stringResource(R.string.hamin_lab_success, r.candSuccess, r.candSamples) + " · " + reasonText(r.reason) + " · " + relative(r.atMillis),
                color = HaminColors.TextMuted, fontSize = 11.sp
            )
        }
    }
}

// ---------- Statistics ----------

/** Bars drawn with Canvas; an all-zero series draws nothing (the caller shows the empty note instead). */
@Composable
fun HaminBarChart(values: List<Float>, description: String, modifier: Modifier = Modifier) {
    val p = Aurora.palette
    val bar = p.primary
    val base = p.divider
    Canvas(modifier = modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = description }) {
        val max = values.maxOrNull()?.takeIf { it > 0f } ?: return@Canvas
        val n = values.size.coerceAtLeast(1)
        val slot = size.width / n
        val w = (slot * 0.62f).coerceAtLeast(2f)
        drawLine(base, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1f)
        values.forEachIndexed { i, v ->
            if (v <= 0f) return@forEachIndexed
            val h = (v / max) * (size.height - 6f)
            // Canvas is not mirrored by layout direction; oldest-left is kept in both directions, like a timeline.
            val x = i * slot + (slot - w) / 2f
            drawRoundRect(bar, Offset(x, size.height - h - 1f), Size(w, h), CornerRadius(w / 3f, w / 3f))
        }
    }
}

@Composable
fun StatisticsScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val state by V3UiRepository.state.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    val sessions = state.sessions
    val stats = V3StateCodec.stats(sessions)
    HaminSubPage(stringResource(R.string.hamin_stats_title), stringResource(R.string.hamin_stats_subtitle), onBack, contentPadding) {
        val live = state.live
        if (live.running && live.sessionStartMillis > 0L) {
            HaminSectionLabel(stringResource(R.string.hamin_stats_current))
            GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                MetricRow(stringResource(R.string.hamin_ai_route), live.serverName.ifBlank { "—" })
                MetricRow(stringResource(R.string.hamin_stats_time), durationText(System.currentTimeMillis() - live.sessionStartMillis))
                MetricRow(stringResource(R.string.hamin_stats_down), live.sessionBytesDown.toTrafficString())
                MetricRow(stringResource(R.string.hamin_stats_up), live.sessionBytesUp.toTrafficString())
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            MetricRow(stringResource(R.string.hamin_stats_sessions), stats.sessions.toString())
            MetricRow(stringResource(R.string.hamin_stats_time), durationText(stats.totalDurationMillis))
            MetricRow(stringResource(R.string.hamin_stats_down), stats.totalBytesDown.toTrafficString())
            MetricRow(stringResource(R.string.hamin_stats_up), stats.totalBytesUp.toTrafficString())
        }

        HaminSectionLabel(stringResource(R.string.hamin_stats_daily))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val tz = TimeZone.getDefault()
            val dayOf: (Long) -> Long = { (it + tz.getOffset(it)) / 86_400_000L }
            val daily = V3StateCodec.dailyBytes(sessions, dayOf(System.currentTimeMillis()), 14, dayOf)
            if (daily.all { it == 0L }) EmptyNote() else HaminBarChart(daily.map { it.toFloat() }, stringResource(R.string.hamin_stats_daily))
        }

        HaminSectionLabel(stringResource(R.string.hamin_stats_lengths))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val lengths = sessions.takeLast(20).map { it.durationMillis / 1000f }
            if (lengths.isEmpty() || lengths.all { it <= 0f }) EmptyNote() else HaminBarChart(lengths, stringResource(R.string.hamin_stats_lengths))
        }

        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            HaminSectionLabel(stringResource(R.string.hamin_stats_history), modifier = Modifier.weight(1f))
            if (sessions.isNotEmpty() || state.events.isNotEmpty()) {
                AuroraButton(text = stringResource(R.string.hamin_stats_clear), kind = AuroraButtonKind.Outline, onClick = { confirmClear = true })
            }
        }
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            if (sessions.isEmpty()) EmptyNote()
            sessions.asReversed().take(50).forEachIndexed { i, s ->
                if (i > 0) AuroraDivider()
                SessionRow(s)
            }
        }
    }
    if (confirmClear) {
        AuroraAlertDialog(
            title = stringResource(R.string.hamin_stats_clear),
            message = stringResource(R.string.hamin_stats_clear_confirm),
            confirmText = stringResource(R.string.hamin_v3_delete),
            dismissText = stringResource(R.string.hamin_v3_cancel),
            destructive = true,
            onConfirm = {
                V3UiRepository.clearHistory()
                confirmClear = false
            },
            onDismissRequest = { confirmClear = false }
        )
    }
}

@Composable
private fun SessionRow(s: SessionRecord) {
    val reason = when (s.reason) {
        SessionEndReason.STOPPED -> stringResource(R.string.hamin_stats_end_stopped)
        SessionEndReason.FAILOVER -> stringResource(R.string.hamin_stats_end_failover)
        SessionEndReason.OPTIMIZER -> stringResource(R.string.hamin_stats_end_optimizer)
        SessionEndReason.UNDO -> stringResource(R.string.hamin_stats_end_undo)
        SessionEndReason.UNKNOWN -> stringResource(R.string.hamin_stats_end_unknown)
    }
    val when_ = DateUtils.formatDateTime(
        LocalContext.current, s.startMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
    )
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.serverName.ifBlank { "—" }, color = HaminColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(durationText(s.durationMillis), color = HaminColors.Teal, fontSize = 13.sp)
        }
        Text(
            when_ + " · " + (s.exitCountry ?: stringResource(R.string.hamin_unknown)) + " · " + reason,
            color = HaminColors.TextSecondary, fontSize = 12.sp
        )
        Text(
            stringResource(R.string.hamin_stats_up_down, s.bytesUp.toTrafficString(), s.bytesDown.toTrafficString()),
            color = HaminColors.TextMuted, fontSize = 11.sp
        )
    }
}
