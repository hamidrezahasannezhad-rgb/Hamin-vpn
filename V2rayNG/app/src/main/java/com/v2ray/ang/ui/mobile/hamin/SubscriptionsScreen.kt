package com.v2ray.ang.ui.mobile.hamin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.ConfigHealth
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.vm.SubscriptionsViewModel

/**
 * HAMIN Subscriptions tab: the stored subscriptions with real counts per subscription, update one/all (the existing
 * updater, which keeps the previous configs when a download fails), enable/disable, edit (name, URL and options in the
 * existing editor), delete with confirmation, and the traffic/expiry the provider sends in its Subscription-Userinfo
 * header, shown only when it was sent.
 */
@Composable
fun SubscriptionsScreen(
    mainViewModel: MainViewModel,
    onAddSubscription: () -> Unit,
    onEditSubscription: (String) -> Unit,
    onShowConfigs: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    val subsViewModel: SubscriptionsViewModel = viewModel(factory = SubscriptionsViewModel.deferredLoadFactory)
    val subs by subsViewModel.subsFlow.collectAsStateWithLifecycle()
    val isLoading by subsViewModel.isLoading.collectAsStateWithLifecycle()
    val refusal = subsViewModel.refused.collectAsStateWithLifecycle().value
    LaunchedEffect(Unit) { mainViewModel.activateCatalog() }
    val catalog by mainViewModel.catalogState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf<SubscriptionCache?>(null) }
    var knownIds by remember { mutableStateOf<Set<String>?>(null) }

    // Changes stored here are announced to the main screen (and the catalog) as they happen.
    LaunchedEffect(Unit) { subsViewModel.onScreenHidden() }
    LaunchedEffect(refusal) { if (refusal != null) subsViewModel.onRefusalShown(refusal) }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) subsViewModel.reload()
        }
        owner.lifecycle.addObserver(observer)
        subsViewModel.reload()
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    // A subscription added in the editor is downloaded right away, so its configs can be seen and tested at once.
    LaunchedEffect(subs) {
        val ids = subs.map { it.guid }.toSet()
        val before = knownIds
        if (before != null) {
            val added = subs.filter { it.guid !in before && it.subscription.url.isNotBlank() && it.subscription.enabled }
            added.forEach { subsViewModel.updateSubscriptionsOnly(it.guid) }
        }
        knownIds = ids
    }

    confirmDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = HaminColors.SheetBackground,
            title = { Text(stringResource(R.string.hamin_sub_delete_title), color = HaminColors.TextPrimary) },
            text = {
                Text(stringResource(R.string.hamin_sub_delete_message, target.subscription.remarks), color = HaminColors.TextSecondary)
            },
            confirmButton = {
                TextButton(onClick = {
                    subsViewModel.remove(target.guid)
                    confirmDelete = null
                }) { Text(stringResource(R.string.action_delete), color = HaminColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel), color = HaminColors.TextSecondary) }
            }
        )
    }

    val visibleSubs = subs.filter { it.guid != AppConfig.DEFAULT_SUBSCRIPTION_ID || catalog.entries.any { e -> e.subscriptionId == it.guid } }

    Column(modifier = Modifier.fillMaxSize()) {
        HaminTabHeader(
            title = stringResource(R.string.hamin_tab_subscriptions),
            subtitle = stringResource(R.string.hamin_subs_count, visibleSubs.size)
        ) {
            IconButton(onClick = { subsViewModel.updateSubscriptionsOnly(null) }, enabled = !isLoading) {
                Icon(painterResource(R.drawable.ic_refresh_24dp), stringResource(R.string.hamin_sub_update_all), tint = HaminColors.TextPrimary)
            }
            IconButton(onClick = onAddSubscription) {
                Icon(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.hamin_sub_add), tint = HaminColors.TextPrimary)
            }
        }
        if (isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = HaminColors.Teal,
                trackColor = HaminColors.GlassStrong
            )
        }
        if (visibleSubs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(R.string.hamin_subs_empty), color = HaminColors.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                HaminActionButton(iconRes = R.drawable.ic_add_24dp, label = stringResource(R.string.hamin_sub_add), onClick = onAddSubscription)
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(visibleSubs, key = { it.guid }) { sub ->
                val entries = catalog.entries.filter { it.subscriptionId == sub.guid }
                val available = entries.count { it.health(catalog.testing) == ConfigHealth.Available }
                val failed = entries.count { it.health(catalog.testing) == ConfigHealth.Failed }
                val untested = entries.count { it.health(catalog.testing) == ConfigHealth.Untested }
                SubscriptionCard(
                    sub = sub,
                    total = entries.size,
                    available = available,
                    failed = failed,
                    untested = untested,
                    busy = isLoading,
                    onUpdate = { subsViewModel.updateSubscriptionsOnly(sub.guid) },
                    onToggle = { enabled -> subsViewModel.setEnabled(sub.guid, enabled) },
                    onEdit = { onEditSubscription(sub.guid) },
                    onDelete = { confirmDelete = sub },
                    onShowConfigs = { onShowConfigs(sub.guid) },
                    onTest = { mainViewModel.testServers(entries.map { it.guid }, onlyTcp = false) },
                )
            }
        }
    }
}

@Composable
private fun SubscriptionCard(
    sub: SubscriptionCache,
    total: Int,
    available: Int,
    failed: Int,
    untested: Int,
    busy: Boolean,
    onUpdate: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onShowConfigs: () -> Unit,
    onTest: () -> Unit,
) {
    val item = sub.subscription
    val isDefault = sub.guid == AppConfig.DEFAULT_SUBSCRIPTION_ID
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.remarks.ifBlank { "—" },
                    color = HaminColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.url.isNotBlank()) {
                    Text(
                        text = item.url,
                        color = HaminColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!isDefault) {
                Switch(
                    checked = item.enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(checkedTrackColor = HaminColors.Teal, checkedThumbColor = Color.White)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniTag(stringResource(R.string.hamin_sub_total, total), HaminColors.Ice)
            MiniTag(stringResource(R.string.hamin_sub_available, available), HaminColors.Success)
            MiniTag(stringResource(R.string.hamin_sub_failed, failed), HaminColors.Danger)
            MiniTag(stringResource(R.string.hamin_sub_untested, untested), HaminColors.TextSecondary)
        }
        Spacer(Modifier.height(6.dp))
        val usage = item.usageInfo
        if (usage != null) {
            val totalText = if (usage.total > 0L) usage.total.toTrafficString() else stringResource(R.string.sub_info_unlimited)
            Text(
                text = stringResource(R.string.hamin_sub_traffic, usage.used.toTrafficString(), totalText) +
                    if (usage.total > 0L) "  ·  " + stringResource(R.string.hamin_sub_remaining, (usage.total - usage.used).coerceAtLeast(0L).toTrafficString()) else "",
                color = HaminColors.TextSecondary,
                fontSize = 12.sp
            )
            if (usage.expire > 0L) {
                Text(
                    text = stringResource(R.string.hamin_sub_expires, Utils.formatTimestamp(usage.expire * 1000L, "yyyy-MM-dd")),
                    color = HaminColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
        if (item.url.isNotBlank()) {
            Text(
                text = if (item.lastUpdated > 0L) stringResource(R.string.hamin_sub_last_update, Utils.formatTimestamp(item.lastUpdated))
                else stringResource(R.string.hamin_sub_never_updated),
                color = HaminColors.TextSecondary,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            HaminActionButton(
                iconRes = R.drawable.ic_hamin_servers,
                label = stringResource(R.string.hamin_sub_show_configs),
                enabled = total > 0,
                modifier = Modifier.weight(1f),
                onClick = onShowConfigs
            )
            HaminActionButton(
                iconRes = R.drawable.ic_stopwatch_24dp,
                label = stringResource(R.string.hamin_sub_test),
                enabled = total > 0,
                modifier = Modifier.weight(1f),
                onClick = onTest
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            if (item.url.isNotBlank()) {
                IconButton(onClick = onUpdate, enabled = !busy && item.enabled) {
                    Icon(painterResource(R.drawable.ic_refresh_24dp), stringResource(R.string.hamin_sub_update), tint = HaminColors.Ice)
                }
            }
            if (!isDefault) {
                IconButton(onClick = onEdit) {
                    Icon(painterResource(R.drawable.ic_edit_24dp), stringResource(R.string.hamin_action_edit), tint = HaminColors.Ice)
                }
                IconButton(onClick = onDelete) {
                    Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete), tint = HaminColors.Danger)
                }
            }
        }
    }
}
