package com.v2ray.ang.ui.mobile.hamin

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.ui.mobile.compose.QRCodeDialog
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.ConfigEntry
import com.v2ray.ang.vm.ConfigHealth
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** HAMIN: health filters of the Servers tab. */
enum class ServerFilter { All, Available, Failed, Untested, Favorites }

/** HAMIN: sort orders of the Servers tab; Default keeps the stored order (subscription order, then list order). */
enum class ServerSort { Default, Ping, Name, Country, Protocol, LastTested }

/** HAMIN: filters a Servers list. Pure, so it is unit-testable and cheap enough for thousands of rows. */
internal fun filterAndSortEntries(
    entries: List<ConfigEntry>,
    testing: Set<String>,
    subscriptionId: String,
    filter: ServerFilter,
    protocol: String,
    query: String,
    sort: ServerSort,
): List<ConfigEntry> {
    val q = query.trim().lowercase(Locale.ROOT)
    val filtered = entries.filter { e ->
        (subscriptionId.isEmpty() || e.subscriptionId == subscriptionId) &&
            (protocol.isEmpty() || e.protocol == protocol) &&
            when (filter) {
                ServerFilter.All -> true
                ServerFilter.Available -> e.health(testing) == ConfigHealth.Available
                ServerFilter.Failed -> e.health(testing) == ConfigHealth.Failed
                ServerFilter.Untested -> e.health(testing) == ConfigHealth.Untested
                ServerFilter.Favorites -> e.favorite
            } &&
            (q.isEmpty() || e.remarks.lowercase(Locale.ROOT).contains(q) ||
                e.subscriptionName.lowercase(Locale.ROOT).contains(q) ||
                e.protocol.lowercase(Locale.ROOT).contains(q) ||
                (e.profile.server?.lowercase(Locale.ROOT)?.contains(q) == true) ||
                (e.countryCode != null && CountryResolver.displayName(e.countryCode).lowercase(Locale.ROOT).contains(q)))
    }
    return when (sort) {
        ServerSort.Default -> filtered
        ServerSort.Ping -> filtered.sortedWith(compareBy<ConfigEntry>({
            when {
                it.delayMillis > 0L -> 0
                it.delayMillis == 0L -> 1
                else -> 2
            }
        }, { if (it.delayMillis > 0L) it.delayMillis else Long.MAX_VALUE }))
        ServerSort.Name -> filtered.sortedBy { it.remarks.lowercase(Locale.ROOT) }
        ServerSort.Country -> filtered.sortedWith(compareBy<ConfigEntry>({ it.countryCode == null }, {
            it.countryCode?.let { c -> CountryResolver.displayName(c) } ?: ""
        }, { it.remarks.lowercase(Locale.ROOT) }))
        ServerSort.Protocol -> filtered.sortedWith(compareBy<ConfigEntry>({ it.protocol }, { it.remarks.lowercase(Locale.ROOT) }))
        ServerSort.LastTested -> filtered.sortedByDescending { it.testedAt }
    }
}

/** HAMIN: guids of [entries] whose connection settings repeat an earlier entry (the first one of each is kept). */
internal fun duplicateGuids(entries: List<ConfigEntry>): List<String> {
    val seen = HashSet<Any>()
    val result = ArrayList<String>()
    entries.forEach { e ->
        if (!e.profile.configType.isComplexType()) {
            if (!seen.add(e.profile.duplicateIdentity())) result += e.guid
        }
    }
    return result
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ServersScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    subscriptionFilter: String,
    onSubscriptionFilterChange: (String) -> Unit,
    onOpenImport: () -> Unit,
    onOpenTestSettings: () -> Unit,
    contentPadding: PaddingValues,
) {
    LaunchedEffect(Unit) { mainViewModel.activateCatalog() }
    val catalog by mainViewModel.catalogState.collectAsStateWithLifecycle()
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val bestConnect by mainViewModel.bestConnectState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(ServerFilter.All.name) }
    var sortName by rememberSaveable { mutableStateOf(ServerSort.Default.name) }
    var protocol by rememberSaveable { mutableStateOf("") }
    val filter = ServerFilter.valueOf(filterName)
    val sort = ServerSort.valueOf(sortName)
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showTestMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showProtocolMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<List<String>?>(null) }
    var duplicateCandidates by remember { mutableStateOf<List<String>?>(null) }

    val validSub = subscriptionFilter.isEmpty() || catalog.subscriptions.any { it.id == subscriptionFilter }
    val subId = if (validSub) subscriptionFilter else ""
    val shown = remember(catalog.entries, catalog.testing, subId, filter, protocol, query, sort) {
        filterAndSortEntries(catalog.entries, catalog.testing, subId, filter, protocol, query, sort)
    }
    val protocols = remember(catalog.entries) { catalog.entries.map { it.protocol }.distinct().sorted() }
    val listState = rememberLazyListState()

    QRCodeDialog(bitmap = uiState.shareQRCodeBitmap, onDismiss = { onAction(MainAction.DismissQRCodeDialog) })

    confirmDelete?.let { targets ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = HaminColors.SheetBackground,
            title = { Text(stringResource(R.string.hamin_delete_title), color = HaminColors.TextPrimary) },
            text = {
                Text(
                    stringResource(R.string.hamin_delete_message, targets.size),
                    color = HaminColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    mainViewModel.removeServers(targets)
                    selection = emptySet()
                    confirmDelete = null
                }) { Text(stringResource(R.string.action_delete), color = HaminColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel), color = HaminColors.TextSecondary) }
            }
        )
    }

    duplicateCandidates?.let { dups ->
        AlertDialog(
            onDismissRequest = { duplicateCandidates = null },
            containerColor = HaminColors.SheetBackground,
            title = { Text(stringResource(R.string.hamin_duplicates_title), color = HaminColors.TextPrimary) },
            text = {
                Text(
                    if (dups.isEmpty()) stringResource(R.string.hamin_duplicates_none)
                    else stringResource(R.string.hamin_duplicates_found, dups.size),
                    color = HaminColors.TextSecondary
                )
            },
            confirmButton = {
                if (dups.isNotEmpty()) {
                    TextButton(onClick = {
                        mainViewModel.removeServers(dups)
                        duplicateCandidates = null
                    }) { Text(stringResource(R.string.hamin_duplicates_delete), color = HaminColors.Danger) }
                } else {
                    TextButton(onClick = { duplicateCandidates = null }) { Text(stringResource(R.string.action_ok), color = HaminColors.Teal) }
                }
            },
            dismissButton = {
                if (dups.isNotEmpty()) {
                    TextButton(onClick = { duplicateCandidates = null }) { Text(stringResource(R.string.action_cancel), color = HaminColors.TextSecondary) }
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selection.isEmpty()) {
            HaminTabHeader(
                title = stringResource(R.string.hamin_tab_servers),
                subtitle = if (catalog.loaded) stringResource(R.string.hamin_servers_count, shown.size, catalog.entries.size) else null
            ) {
                IconButton(
                    onClick = { mainViewModel.connectBest(shown.map { it.guid }, preferFavorites = filter == ServerFilter.Favorites) },
                    enabled = shown.isNotEmpty() && bestConnect?.running != true,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_flash_on_24dp),
                        stringResource(R.string.hamin_best_connect),
                        tint = if (shown.isNotEmpty() && bestConnect?.running != true) HaminColors.Teal else HaminColors.TextSecondary
                    )
                }
                IconButton(onClick = onOpenImport) {
                    Icon(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.hamin_import_title), tint = HaminColors.TextPrimary)
                }
                Box {
                    IconButton(onClick = { showTestMenu = true }) {
                        Icon(painterResource(R.drawable.ic_stopwatch_24dp), stringResource(R.string.hamin_test_menu), tint = HaminColors.TextPrimary)
                    }
                    DropdownMenu(expanded = showTestMenu, onDismissRequest = { showTestMenu = false }) {
                        val guids = shown.map { it.guid }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_best_connect_shown, guids.size)) },
                            enabled = guids.isNotEmpty() && bestConnect?.running != true,
                            onClick = {
                                showTestMenu = false
                                mainViewModel.connectBest(guids, preferFavorites = filter == ServerFilter.Favorites)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_test_real_shown, guids.size)) },
                            enabled = guids.isNotEmpty(),
                            onClick = { showTestMenu = false; mainViewModel.testServers(guids, onlyTcp = false) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_test_tcp_shown, guids.size)) },
                            enabled = guids.isNotEmpty(),
                            onClick = { showTestMenu = false; mainViewModel.testServers(guids, onlyTcp = true) }
                        )
                        if (catalog.testing.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.hamin_test_cancel)) },
                                onClick = { showTestMenu = false; mainViewModel.cancelAllPing() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_test_settings)) },
                            onClick = { showTestMenu = false; onOpenTestSettings() }
                        )
                    }
                }
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(painterResource(R.drawable.ic_more_vert_24dp), stringResource(R.string.hamin_more), tint = HaminColors.TextPrimary)
                    }
                    DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_select_mode)) },
                            enabled = shown.isNotEmpty(),
                            onClick = { showMoreMenu = false; selection = setOfNotNull(shown.firstOrNull()?.guid) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_duplicates_find)) },
                            onClick = {
                                showMoreMenu = false
                                duplicateCandidates = duplicateGuids(catalog.entries.filter { subId.isEmpty() || it.subscriptionId == subId })
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_export_shown)) },
                            enabled = shown.isNotEmpty(),
                            onClick = { showMoreMenu = false; mainViewModel.exportServers(shown.map { it.guid }) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hamin_reload_list)) },
                            onClick = { showMoreMenu = false; mainViewModel.reloadCatalog() }
                        )
                    }
                }
            }
        } else {
            SelectionBar(
                count = selection.size,
                onClose = { selection = emptySet() },
                onSelectAll = { selection = shown.map { it.guid }.toSet() },
                onTest = { mainViewModel.testServers(shown.filter { it.guid in selection }.map { it.guid }, onlyTcp = false) },
                onTcp = { mainViewModel.testServers(shown.filter { it.guid in selection }.map { it.guid }, onlyTcp = true) },
                onFavorite = {
                    val allFav = catalog.entries.filter { it.guid in selection }.all { it.favorite }
                    selection.forEach { mainViewModel.setFavorite(it, !allFav) }
                },
                onCopy = { mainViewModel.exportServers(catalog.entries.filter { it.guid in selection }.map { it.guid }) },
                onDelete = { confirmDelete = selection.toList() },
            )
        }

        bestConnect?.let { best ->
            BestConnectCard(
                state = best,
                onCancel = { mainViewModel.cancelBestConnect() },
                onDismiss = { mainViewModel.dismissBestConnect() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        catalog.progress?.let { progress ->
            TestProgressCard(
                progress = progress,
                running = catalog.testing.isNotEmpty(),
                onCancel = { mainViewModel.cancelAllPing() },
                onDismiss = { mainViewModel.dismissTestSummary() },
            )
        }

        // Subscription switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HaminChip(stringResource(R.string.hamin_all_subscriptions), selected = subId.isEmpty()) { onSubscriptionFilterChange("") }
            catalog.subscriptions.forEach { sub ->
                val count = catalog.entries.count { it.subscriptionId == sub.id }
                if (count > 0 || sub.id == subId) {
                    HaminChip("${sub.name.ifBlank { "—" }} · ${localizedCount(count)}", selected = sub.id == subId) { onSubscriptionFilterChange(sub.id) }
                }
            }
        }

        // Search
        SearchField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        // Filters + sort
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            com.v2ray.ang.ui.mobile.home.aurora.ServerCountryMenu(mainViewModel, onAction)
            ServerFilter.entries.forEach { f ->
                HaminChip(filterLabel(f), selected = filter == f) { filterName = f.name }
            }
            Box {
                HaminChip(
                    text = if (protocol.isEmpty()) stringResource(R.string.hamin_filter_protocol) else protocol,
                    selected = protocol.isNotEmpty()
                ) { showProtocolMenu = true }
                DropdownMenu(expanded = showProtocolMenu, onDismissRequest = { showProtocolMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.hamin_filter_all)) }, onClick = { protocol = ""; showProtocolMenu = false })
                    protocols.forEach { p ->
                        DropdownMenuItem(text = { Text(p) }, onClick = { protocol = p; showProtocolMenu = false })
                    }
                }
            }
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(HaminColors.Glass)
                        .border(1.dp, HaminColors.GlassBorder, RoundedCornerShape(50))
                        .clickable { showSortMenu = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(painterResource(R.drawable.ic_hamin_sort), null, tint = HaminColors.Ice, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(sortLabel(sort), color = HaminColors.Ice, fontSize = 12.sp)
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    ServerSort.entries.forEach { s ->
                        DropdownMenuItem(text = { Text(sortLabel(s)) }, onClick = { sortName = s.name; showSortMenu = false })
                    }
                }
            }
        }

        if (catalog.loaded && shown.isEmpty()) {
            EmptyServers(
                hasAny = catalog.entries.isNotEmpty(),
                onImport = onOpenImport,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(shown, key = { it.guid }) { entry ->
                val isSelectedServer = entry.guid == uiState.selectedGuid
                ServerCard(
                    entry = entry,
                    health = entry.health(catalog.testing),
                    isSelectedServer = isSelectedServer,
                    isConnected = isSelectedServer && uiState.isRunning,
                    inSelection = selection.isNotEmpty(),
                    checked = entry.guid in selection,
                    onClick = {
                        if (selection.isNotEmpty()) {
                            selection = if (entry.guid in selection) selection - entry.guid else selection + entry.guid
                        } else if (!isSelectedServer) {
                            onAction(MainAction.SelectServer(entry.guid))
                        }
                    },
                    onLongClick = { selection = selection + entry.guid },
                    onToggleFavorite = { mainViewModel.setFavorite(entry.guid, !entry.favorite) },
                    onConnect = {
                        if (!isSelectedServer) onAction(MainAction.SelectServer(entry.guid))
                        if (!uiState.isRunning) onAction(MainAction.ToggleService)
                    },
                    onTestReal = { mainViewModel.testServers(listOf(entry.guid), onlyTcp = false) },
                    onTestTcp = { mainViewModel.testServers(listOf(entry.guid), onlyTcp = true) },
                    onEdit = { onAction(MainAction.EditServer(entry.guid, entry.profile)) },
                    onCopy = { onAction(MainAction.ShareClipboard(entry.guid)) },
                    onCopyFull = { onAction(MainAction.ShareFullContent(entry.guid)) },
                    onShare = {
                        // The link is read off the main thread, then handed to the system share sheet.
                        mainViewModelShareLink(entry.guid)?.let { link ->
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                            runCatching { context.startActivity(Intent.createChooser(send, null)) }
                        }
                    },
                    onQr = { onAction(MainAction.ShareQRCode(entry.guid)) },
                    onDelete = { confirmDelete = listOf(entry.guid) },
                )
            }
        }
    }
}

/** HAMIN: [n] in the digits of the UI language (Persian digits in Persian), as the formatted strings show them. */
@Composable
internal fun localizedCount(n: Int): String {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    return remember(n, locale) { java.text.NumberFormat.getIntegerInstance(locale).format(n.toLong()) }
}

/** HAMIN: the share link of [guid] (MMKV read, fast); null for configs without one. */
private fun mainViewModelShareLink(guid: String): String? = runCatching { AngConfigManager.shareLink(guid) }.getOrNull()

@Composable
private fun filterLabel(filter: ServerFilter): String = when (filter) {
    ServerFilter.All -> stringResource(R.string.hamin_filter_all)
    ServerFilter.Available -> stringResource(R.string.hamin_health_available)
    ServerFilter.Failed -> stringResource(R.string.hamin_health_failed)
    ServerFilter.Untested -> stringResource(R.string.hamin_health_untested)
    ServerFilter.Favorites -> stringResource(R.string.hamin_filter_favorites)
}

@Composable
private fun sortLabel(sort: ServerSort): String = when (sort) {
    ServerSort.Default -> stringResource(R.string.hamin_sort_default)
    ServerSort.Ping -> stringResource(R.string.hamin_sort_ping)
    ServerSort.Name -> stringResource(R.string.hamin_sort_name)
    ServerSort.Country -> stringResource(R.string.hamin_sort_country)
    ServerSort.Protocol -> stringResource(R.string.hamin_sort_protocol)
    ServerSort.LastTested -> stringResource(R.string.hamin_sort_last_tested)
}

@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(HaminColors.Glass)
            .border(1.dp, HaminColors.GlassBorder, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(R.drawable.ic_search_24dp), null, tint = HaminColors.TextSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(stringResource(R.string.hamin_search_hint), color = HaminColors.TextSecondary.copy(alpha = 0.7f), fontSize = 14.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = HaminColors.TextPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(HaminColors.Teal),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                painterResource(R.drawable.ic_hamin_close),
                stringResource(R.string.hamin_clear),
                tint = HaminColors.TextSecondary,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onValueChange("") }
            )
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onTest: () -> Unit,
    onTcp: () -> Unit,
    onFavorite: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_hamin_close), stringResource(R.string.hamin_clear), tint = HaminColors.TextPrimary)
        }
        Text(
            stringResource(R.string.hamin_selected_count, count),
            color = HaminColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onSelectAll) {
            Icon(painterResource(R.drawable.ic_select_all_24dp), stringResource(R.string.hamin_select_all), tint = HaminColors.TextPrimary)
        }
        IconButton(onClick = onTest) {
            Icon(painterResource(R.drawable.ic_stopwatch_24dp), stringResource(R.string.hamin_test_real_selected), tint = HaminColors.TextPrimary)
        }
        IconButton(onClick = onDelete) {
            Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete), tint = HaminColors.Danger)
        }
        Box {
            IconButton(onClick = { more = true }) {
                Icon(painterResource(R.drawable.ic_more_vert_24dp), stringResource(R.string.hamin_more), tint = HaminColors.TextPrimary)
            }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.hamin_test_tcp_selected)) }, onClick = { more = false; onTcp() })
                DropdownMenuItem(text = { Text(stringResource(R.string.hamin_toggle_favorite)) }, onClick = { more = false; onFavorite() })
                DropdownMenuItem(text = { Text(stringResource(R.string.hamin_copy_links)) }, onClick = { more = false; onCopy() })
            }
        }
    }
}

@Composable
fun TestProgressCard(
    progress: com.v2ray.ang.vm.TestProgressState,
    running: Boolean,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (progress.onlyTcp) R.string.hamin_test_kind_tcp else R.string.hamin_test_kind_real
                    ) + " · " + stringResource(R.string.hamin_test_progress, progress.done, progress.total),
                    color = HaminColors.TextPrimary,
                    fontSize = 13.sp
                )
                Text(
                    text = stringResource(R.string.hamin_test_counts, progress.ok, progress.failed),
                    color = HaminColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            if (running) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = HaminColors.Danger) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.hamin_dismiss), color = HaminColors.Teal) }
            }
        }
        if (running) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (progress.total > 0) progress.done.toFloat() / progress.total else 0f },
                modifier = Modifier.fillMaxWidth(),
                color = HaminColors.Teal,
                trackColor = HaminColors.GlassStrong,
            )
        }
    }
}

@Composable
private fun EmptyServers(hasAny: Boolean, onImport: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(if (hasAny) R.string.hamin_servers_empty_filtered else R.string.hamin_servers_empty),
            color = HaminColors.TextSecondary,
            fontSize = 14.sp
        )
        if (!hasAny) {
            Spacer(Modifier.height(12.dp))
            HaminActionButton(iconRes = R.drawable.ic_add_24dp, label = stringResource(R.string.hamin_import_title), onClick = onImport)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerCard(
    entry: ConfigEntry,
    health: ConfigHealth,
    isSelectedServer: Boolean,
    isConnected: Boolean,
    inSelection: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onConnect: () -> Unit,
    onTestReal: () -> Unit,
    onTestTcp: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onCopyFull: () -> Unit,
    onShare: () -> Unit,
    onQr: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val borderColor = when {
        checked -> HaminColors.Blue
        isSelectedServer -> HaminColors.Teal.copy(alpha = 0.7f)
        else -> HaminColors.GlassBorder
    }
    val hasLink = !entry.profile.configType.isComplexType()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isSelectedServer || checked) HaminColors.Teal.copy(alpha = 0.10f) else HaminColors.Glass)
            .border(1.dp, borderColor, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 12.dp, end = 10.dp, top = 12.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            if (entry.countryCode != null) {
                FlagBadge(entry.countryCode, modifier = Modifier.padding(top = 2.dp), width = 36.dp, height = 24.dp)
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.remarks.ifBlank { entry.endpoint.ifBlank { entry.protocol } },
                    color = HaminColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 21.sp
                )
                val secondLine = listOfNotNull(
                    countryLabel(entry),
                    entry.subscriptionName.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (secondLine.isNotEmpty()) {
                    Text(text = secondLine, color = HaminColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(text = pingText(entry, health), color = healthColor(health), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                relativeTestTime(entry.testedAt)?.let {
                    Text(text = it, color = HaminColors.TextSecondary, fontSize = 10.sp, maxLines = 1)
                }
            }
            if (inSelection) {
                Box(
                    modifier = Modifier
                        .padding(start = 6.dp, end = 8.dp, top = 2.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (checked) HaminColors.Blue else Color.Transparent)
                        .border(1.5.dp, if (checked) HaminColors.Blue else HaminColors.TextSecondary, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (checked) Icon(painterResource(R.drawable.ic_action_done), null, tint = Aurora.palette.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isConnected) MiniTag(stringResource(R.string.hamin_marker_connected), HaminColors.Success)
                else if (isSelectedServer) MiniTag(stringResource(R.string.hamin_marker_selected), HaminColors.Teal)
                MiniTag(entry.protocol)
                if (entry.transport.isNotBlank()) MiniTag(entry.transport, HaminColors.Blue)
                if (entry.security.isNotBlank()) MiniTag(entry.security, HaminColors.Warning)
            }
            if (!inSelection) {
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painterResource(if (entry.favorite) R.drawable.ic_hamin_star else R.drawable.ic_hamin_star_outline),
                        stringResource(R.string.hamin_toggle_favorite),
                        tint = if (entry.favorite) HaminColors.Warning else HaminColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(painterResource(R.drawable.ic_more_vert_24dp), stringResource(R.string.hamin_more), tint = HaminColors.TextSecondary, modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (!isConnected) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.hamin_action_connect)) }, onClick = { menu = false; onConnect() })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.hamin_test_real_one)) }, onClick = { menu = false; onTestReal() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.hamin_test_tcp_one)) }, onClick = { menu = false; onTestTcp() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.hamin_action_edit)) }, onClick = { menu = false; onEdit() })
                        if (hasLink) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.hamin_action_copy_link)) }, onClick = { menu = false; onCopy() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.hamin_action_share)) }, onClick = { menu = false; onShare() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.hamin_action_qr)) }, onClick = { menu = false; onQr() })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.hamin_action_copy_full)) }, onClick = { menu = false; onCopyFull() })
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete), color = HaminColors.Danger) },
                            enabled = !isSelectedServer,
                            onClick = { menu = false; onDelete() }
                        )
                    }
                }
            }
        }
    }
}
