package com.v2ray.ang.ui.mobile.hamin

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.ui.mobile.home.aurora.AuroraHomeScreen
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.vm.MainViewModel

/** HAMIN: the five tabs of the main screen. */
enum class HaminTab(val iconRes: Int, val labelRes: Int) {
    Home(R.drawable.ic_aurora_home, R.string.hamin_tab_home),
    Servers(R.drawable.ic_hamin_servers, R.string.hamin_tab_servers),
    Subscriptions(R.drawable.ic_subscriptions_24dp, R.string.hamin_tab_subscriptions),
    Tools(R.drawable.ic_hamin_tools, R.string.hamin_tab_tools),
    Settings(R.drawable.ic_settings_24dp, R.string.hamin_tab_settings),
}

/**
 * HAMIN main shell: a five-tab bottom navigation in the Aurora style. Each tab keeps its state (scroll, search,
 * filters) while another is shown; Back returns to Home first, then leaves the app as before. Secondary screens
 * (settings, routing, logs, editors, backup, about) stay the existing activities.
 */
@Composable
fun HaminRoot(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    host: HaminHost,
) {
    var tabName by rememberSaveable { mutableStateOf(HaminTab.Home.name) }
    val tab = HaminTab.valueOf(tabName)
    var serversSubscription by rememberSaveable { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var toolsSub by rememberSaveable { mutableStateOf("") }
    val uiStateRoot by mainViewModel.uiState.collectAsStateWithLifecycle()
    val stateHolder = rememberSaveableStateHolder()

    BackHandler(enabled = tab != HaminTab.Home) { tabName = HaminTab.Home.name }

    // HAMIN connect best: select/start requests go through the Activity (VPN permission), whichever tab is shown.
    val currentOnAction by rememberUpdatedState(onAction)
    LaunchedEffect(mainViewModel) {
        mainViewModel.connectCommands.collect { currentOnAction(it) }
    }

    // Measure the bar (including gesture / three-button insets) outside the scroll viewport.
    val contentPadding = PaddingValues(bottom = 8.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HaminColors.backgroundBrush)
    ) {
        Crossfade(targetState = tab, modifier = Modifier.weight(1f).fillMaxWidth(), animationSpec = tween(180), label = "hamin-tab") { current ->
            stateHolder.SaveableStateProvider(current.name) {
                when (current) {
                    HaminTab.Home -> AuroraHomeScreen(
                        mainViewModel = mainViewModel,
                        onAction = onAction,
                        onNavigate = onNavigate,
                        onOpenServers = { tabName = HaminTab.Servers.name },
                        onOpenSettingsTab = { tabName = HaminTab.Settings.name },
                        contentPadding = contentPadding,
                    )

                    HaminTab.Servers -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                        ServersScreen(
                            mainViewModel = mainViewModel,
                            onAction = onAction,
                            subscriptionFilter = serversSubscription,
                            onSubscriptionFilterChange = { serversSubscription = it },
                            onOpenImport = { showImport = true },
                            onOpenTestSettings = { onNavigate(MainDestination.Settings) },
                            contentPadding = contentPadding,
                        )
                    }

                    HaminTab.Subscriptions -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                        SubscriptionsScreen(
                            mainViewModel = mainViewModel,
                            onAddSubscription = host::addSubscription,
                            onEditSubscription = host::editSubscription,
                            onShowConfigs = { subId ->
                                serversSubscription = subId
                                tabName = HaminTab.Servers.name
                            },
                            contentPadding = contentPadding,
                        )
                    }

                    HaminTab.Tools -> when (HaminSubScreen.entries.firstOrNull { it.name == toolsSub }) {
                        HaminSubScreen.Ai -> HaminAiScreen(uiStateRoot.isRunning, onBack = { toolsSub = "" }, contentPadding = contentPadding)
                        HaminSubScreen.Lab -> NetworkLabScreen(uiStateRoot.isRunning, onBack = { toolsSub = "" }, contentPadding = contentPadding)
                        HaminSubScreen.Stats -> StatisticsScreen(onBack = { toolsSub = "" }, contentPadding = contentPadding)
                        null -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                        ToolsScreen(
                            onOpenSub = { toolsSub = it.name },
                            mainViewModel = mainViewModel,
                            onAction = onAction,
                            onNavigate = onNavigate,
                            host = host,
                            onOpenServers = { tabName = HaminTab.Servers.name },
                            contentPadding = contentPadding,
                        )
                        }
                    }

                    HaminTab.Settings -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                        SettingsTabScreen(onNavigate = onNavigate, host = host, contentPadding = contentPadding)
                    }
                }
            }
        }

        HaminBottomBar(
            selected = tab,
            onSelect = { tabName = it.name }
        )

        if (showImport) {
            ImportSheet(
                mainViewModel = mainViewModel,
                host = host,
                onAction = onAction,
                onDismiss = { showImport = false }
            )
        }
    }
}

@Composable
private fun HaminBottomBar(selected: HaminTab, onSelect: (HaminTab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(HaminColors.NavBackground)
            .border(1.dp, HaminColors.GlassBorder, RoundedCornerShape(30.dp))
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HaminTab.entries.forEach { t ->
            val isSelected = t == selected
            val label = stringResource(t.labelRes)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(if (isSelected) HaminColors.Teal.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(t) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    painter = painterResource(t.iconRes),
                    contentDescription = label,
                    tint = if (isSelected) HaminColors.Teal else HaminColors.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    color = if (isSelected) HaminColors.Teal else HaminColors.TextSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/** HAMIN Tools tab: only tools that exist in the app and work; nothing here is a placeholder. */
@Composable
fun ToolsScreen(
    onOpenSub: (HaminSubScreen) -> Unit,
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    host: HaminHost,
    onOpenServers: () -> Unit,
    contentPadding: PaddingValues,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val catalog by mainViewModel.catalogState.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = contentPadding.calculateBottomPadding())
    ) {
        HaminTabHeader(title = stringResource(R.string.hamin_tab_tools))

        HaminSectionLabel(stringResource(R.string.hamin_tools_smart))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            HaminListRow(R.drawable.ic_hamin_logo, stringResource(R.string.hamin_ai_title), subtitle = stringResource(R.string.hamin_tools_ai_desc)) {
                onOpenSub(HaminSubScreen.Ai)
            }
            HaminListRow(R.drawable.ic_stopwatch_24dp, stringResource(R.string.hamin_lab_title), subtitle = stringResource(R.string.hamin_tools_lab_desc)) {
                onOpenSub(HaminSubScreen.Lab)
            }
            HaminListRow(R.drawable.ic_hamin_sort, stringResource(R.string.hamin_stats_title), subtitle = stringResource(R.string.hamin_tools_stats_desc)) {
                onOpenSub(HaminSubScreen.Stats)
            }
        }

        HaminSectionLabel(stringResource(R.string.hamin_tools_tests))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            HaminListRow(
                iconRes = R.drawable.ic_hamin_public,
                title = stringResource(R.string.hamin_tools_connection_test),
                subtitle = if (uiState.isRunning) {
                    val t = uiState.lastConnectionTest
                    when {
                        t == null -> stringResource(R.string.hamin_tools_connection_test_desc)
                        t.delayMillis < 0 -> stringResource(R.string.hamin_exit_test_failed, t.errorMessage.ifBlank { "—" })
                        else -> stringResource(R.string.hamin_ping_ms, t.delayMillis) + " · " +
                            (t.ipAddress ?: stringResource(R.string.hamin_unknown)) + " · " +
                            (t.country ?: stringResource(R.string.hamin_unknown))
                    }
                } else stringResource(R.string.hamin_tools_needs_connection)
            ) {
                if (uiState.isRunning) onAction(MainAction.TestCurrentServer)
            }
            HaminListRow(
                iconRes = R.drawable.ic_stopwatch_24dp,
                title = stringResource(R.string.hamin_tools_test_all_real),
                subtitle = stringResource(R.string.hamin_tools_test_all_real_desc, catalog.entries.size)
            ) {
                mainViewModel.activateCatalog()
                mainViewModel.testServers(catalog.entries.map { it.guid }, onlyTcp = false)
                onOpenServers()
            }
            HaminListRow(
                iconRes = R.drawable.ic_stopwatch_24dp,
                title = stringResource(R.string.hamin_tools_test_all_tcp),
                subtitle = stringResource(R.string.hamin_tools_test_all_tcp_desc)
            ) {
                mainViewModel.activateCatalog()
                mainViewModel.testServers(catalog.entries.map { it.guid }, onlyTcp = true)
                onOpenServers()
            }
            if (uiState.isRunning) {
                HaminListRow(iconRes = R.drawable.ic_refresh_24dp, title = stringResource(R.string.title_service_restart)) {
                    onAction(MainAction.RestartService)
                }
            }
        }

        HaminSectionLabel(stringResource(R.string.hamin_tools_network))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            HaminListRow(R.drawable.ic_routing_24dp, stringResource(R.string.routing_settings_title)) { onNavigate(MainDestination.Routing) }
            HaminListRow(R.drawable.ic_per_apps_24dp, stringResource(R.string.per_app_proxy_settings)) { onNavigate(MainDestination.PerAppProxy) }
            HaminListRow(R.drawable.ic_file_24dp, stringResource(R.string.title_user_asset_setting)) { onNavigate(MainDestination.UserAssets) }
        }

        HaminSectionLabel(stringResource(R.string.hamin_tools_data))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            HaminListRow(R.drawable.ic_restore_24dp, stringResource(R.string.title_configuration_backup_restore)) { host.openBackupRestore() }
            HaminListRow(R.drawable.ic_logcat_24dp, stringResource(R.string.title_logcat)) { onNavigate(MainDestination.Logcat) }
        }
    }
}

/** HAMIN Settings tab: entry points to the existing settings screens, in the Aurora style. */
@Composable
fun SettingsTabScreen(
    onNavigate: (MainDestination) -> Unit,
    host: HaminHost,
    contentPadding: PaddingValues,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = contentPadding.calculateBottomPadding())
    ) {
        HaminTabHeader(title = stringResource(R.string.hamin_tab_settings))

        AppearanceSettings()

        HaminSectionLabel(stringResource(R.string.hamin_settings_connection))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            HaminListRow(
                R.drawable.ic_settings_24dp,
                stringResource(R.string.hamin_settings_general),
                subtitle = stringResource(R.string.hamin_settings_general_desc)
            ) { onNavigate(MainDestination.Settings) }
            HaminListRow(R.drawable.ic_routing_24dp, stringResource(R.string.routing_settings_title)) { onNavigate(MainDestination.Routing) }
            HaminListRow(R.drawable.ic_per_apps_24dp, stringResource(R.string.per_app_proxy_settings)) { onNavigate(MainDestination.PerAppProxy) }
            HaminListRow(R.drawable.ic_file_24dp, stringResource(R.string.title_user_asset_setting)) { onNavigate(MainDestination.UserAssets) }
        }

        HaminSectionLabel(stringResource(R.string.hamin_settings_data))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            HaminListRow(
                R.drawable.ic_restore_24dp,
                stringResource(R.string.title_configuration_backup_restore),
                subtitle = stringResource(R.string.hamin_settings_backup_desc)
            ) { host.openBackupRestore() }
            HaminListRow(R.drawable.ic_logcat_24dp, stringResource(R.string.title_logcat)) { onNavigate(MainDestination.Logcat) }
        }

        HaminSectionLabel(stringResource(R.string.hamin_settings_about))
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            HaminListRow(R.drawable.ic_about_24dp, stringResource(R.string.hamin_about_title)) { host.openAbout() }
            HaminListRow(R.drawable.ic_privacy_24dp, stringResource(R.string.hamin_privacy_title)) { host.openPrivacyPolicy() }
        }
    }
}

/** Color theme and dashboard style: two independent, persistent choices. */
@Composable
private fun AppearanceSettings() {
    val themeMode by ThemeManager.themeMode.collectAsStateWithLifecycle()
    val dashboard by DashboardStyleManager.style.collectAsStateWithLifecycle()
    val themeOptions = listOf(
        AuroraChoice(AuroraThemeStyle.AuroraDark, stringResource(R.string.hamin_theme_aurora_dark)),
        AuroraChoice(AuroraThemeStyle.PureAmoled, stringResource(R.string.hamin_theme_amoled)),
        AuroraChoice(AuroraThemeStyle.CrystalLight, stringResource(R.string.hamin_theme_crystal_light)),
        AuroraChoice(AuroraThemeStyle.FollowSystem, stringResource(R.string.hamin_theme_system)),
    )
    val dashboardOptions = listOf(
        AuroraChoice(DashboardStyle.LiveRoute, stringResource(R.string.hamin_dashboard_route)),
        AuroraChoice(DashboardStyle.Minimal, stringResource(R.string.hamin_dashboard_minimal)),
    )
    HaminSectionLabel(stringResource(R.string.hamin_settings_appearance))
    GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(14.dp)) {
        Text(stringResource(R.string.hamin_theme_title), color = HaminColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        AuroraChoiceRow(
            options = themeOptions,
            selected = AuroraThemeStyle.fromPref(themeMode),
            onSelect = { ThemeManager.setThemeMode(it.prefValue) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.hamin_dashboard_title), color = HaminColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(stringResource(R.string.hamin_dashboard_desc), color = HaminColors.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        AuroraChoiceRow(
            options = dashboardOptions,
            selected = dashboard,
            onSelect = { DashboardStyleManager.set(it) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
