package com.v2ray.ang.ui.mobile.home.aurora

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.hamin.geo.HaminGeoIp
import com.v2ray.ang.hamin.geo.OriginCountry
import com.v2ray.ang.ui.mobile.hamin.Aurora
import com.v2ray.ang.ui.mobile.hamin.AuroraAlertDialog
import com.v2ray.ang.ui.mobile.hamin.AuroraAnim
import com.v2ray.ang.ui.mobile.hamin.AuroraBottomSheet
import com.v2ray.ang.ui.mobile.hamin.CountryResolver
import com.v2ray.ang.ui.mobile.hamin.mobileNetworkCountry
import com.v2ray.ang.ui.mobile.hamin.DashboardStyle
import com.v2ray.ang.ui.mobile.hamin.DashboardStyleManager
import com.v2ray.ang.ui.mobile.hamin.FlagBadge
import com.v2ray.ang.ui.mobile.hamin.HaminActionButton
import com.v2ray.ang.ui.mobile.hamin.HaminChip
import com.v2ray.ang.ui.mobile.hamin.HaminColors
import com.v2ray.ang.ui.mobile.hamin.MiniTag
import com.v2ray.ang.ui.mobile.hamin.SearchField
import com.v2ray.ang.ui.mobile.hamin.StatusPill
import com.v2ray.ang.ui.mobile.hamin.healthColor
import com.v2ray.ang.ui.mobile.hamin.isAnyVpnActive
import com.v2ray.ang.ui.mobile.hamin.pingText
import com.v2ray.ang.ui.mobile.hamin.rememberFlagBitmap
import com.v2ray.ang.ui.mobile.hamin.rememberIsResumed
import com.v2ray.ang.ui.mobile.hamin.rememberReducedMotion
import com.v2ray.ang.ui.mobile.hamin.LocalAuroraPalette
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.vm.ConfigEntry
import com.v2ray.ang.vm.ConfigHealth
import com.v2ray.ang.vm.MainViewModel
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class AuroraConnectionState { Disconnected, Connecting, Connected, Error }

/**
 * HAMIN home. Shows the server that is actually selected (by GUID, across all subscriptions), real test results only,
 * the exit IP/country looked up through the tunnel after connecting, and the user's own IP only after an explicit,
 * consented check while no VPN is active. Unknown values stay "Unknown"; the map is a visual aid, not a location.
 * Layout follows the dashboard style setting; colors follow the color theme (independent settings).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuroraHomeScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onOpenServers: () -> Unit = {},
    onOpenSettingsTab: () -> Unit = { onNavigate(MainDestination.Settings) },
    contentPadding: PaddingValues = PaddingValues(bottom = 108.dp),
) {
    val palette = Aurora.palette
    val theme = remember(palette) { auroraHomeTheme(palette) }
    val dashboardStyle by DashboardStyleManager.style.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { mainViewModel.activateCatalog() }
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val catalog by mainViewModel.catalogState.collectAsStateWithLifecycle()
    val bestConnect by mainViewModel.bestConnectState.collectAsStateWithLifecycle()
    val selectedEntry = catalog.entry(uiState.selectedGuid)

    val isRunning = uiState.isRunning
    val status = uiState.status
    var togglePending by remember { mutableStateOf(false) }
    // A start request that did not bring the service up within the wait shows an error until the next tap.
    var connectFailed by remember { mutableStateOf(false) }
    // Test states (Testing / TestProgress / ConnectionTest) while running are still a connected service: they do not
    // mean "connecting" (fixes the old mapping that showed Connecting… during tests).
    val connectionState = when {
        isRunning && status is MainStatus.Connecting -> AuroraConnectionState.Connecting
        isRunning -> AuroraConnectionState.Connected
        togglePending -> AuroraConnectionState.Connecting
        connectFailed -> AuroraConnectionState.Error
        else -> AuroraConnectionState.Disconnected
    }
    LaunchedEffect(isRunning) {
        togglePending = false
        if (isRunning) connectFailed = false
    }
    LaunchedEffect(togglePending) {
        if (togglePending) {
            delay(15_000L)
            if (togglePending && !mainViewModel.uiState.value.isRunning) connectFailed = true
            togglePending = false
        }
    }

    val resumed = rememberIsResumed()
    val reducedMotion = rememberReducedMotion()

    // Exit: only from the current-server test through the tunnel (delay, then IP lookup).
    val exitTest = uiState.lastConnectionTest?.takeIf { connectionState == AuroraConnectionState.Connected }
    val exitIp = exitTest?.takeIf { it.delayMillis >= 0 }?.ipAddress?.takeIf { it.isNotBlank() }
    val exitCode = measuredExitCountry(connectionState == AuroraConnectionState.Connected, exitIp, exitTest?.country)
    // Run that test once per connection, so the exit is real rather than assumed from the server's name.
    LaunchedEffect(connectionState, uiState.selectedGuid, uiState.isTesting, uiState.lastConnectionTest == null) {
        if (connectionState == AuroraConnectionState.Connected && uiState.lastConnectionTest == null) {
            delay(1500L)
            if (mainViewModel.uiState.value.isRunning && mainViewModel.uiState.value.lastConnectionTest == null &&
                !mainViewModel.uiState.value.isTesting
            ) {
                onAction(MainAction.TestCurrentServer)
            }
        }
    }

    // Origin (see OriginCountry): the mobile network's country, read on the device, else the explicit, consented
    // direct IP check (refused while any VPN is on), whose country comes from the offline geoip.dat lookup.
    var ipOriginCode by rememberSaveable { mutableStateOf("") }
    var ipOriginSource by rememberSaveable { mutableStateOf("") }
    var originIp by rememberSaveable { mutableStateOf("") }
    var originChecking by remember { mutableStateOf(false) }
    var originFailed by remember { mutableStateOf(false) }
    var originNote by remember { mutableStateOf(0) }
    var showOriginConsent by remember { mutableStateOf(false) }
    val networkOrigin = remember(resumed) { mobileNetworkCountry(context) }
    val ipOrigin = ipOriginCode.takeIf { it.isNotEmpty() }?.let {
        OriginCountry.Result(it, OriginCountry.Source.entries.firstOrNull { s -> s.name == ipOriginSource }, originIp, OriginCountry.Outcome.OK)
    }
    val (originCode, originSource) = OriginCountry.effective(networkOrigin, ipOrigin)

    var showServerPicker by remember { mutableStateOf(false) }

    // Real session timer, counted from the moment the service is confirmed connected.
    var sessionStart by remember { mutableStateOf(0L) }
    var elapsedSeconds by remember { mutableStateOf(0L) }
    LaunchedEffect(connectionState) {
        if (connectionState == AuroraConnectionState.Connected) {
            if (sessionStart == 0L) sessionStart = System.currentTimeMillis()
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - sessionStart.coerceAtLeast(1L)) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            sessionStart = 0L
            elapsedSeconds = 0L
        }
    }

    // Real traffic: same outbound stats the app's speed notification reads.
    var downloadMbps by remember { mutableStateOf<Float?>(null) }
    var uploadMbps by remember { mutableStateOf<Float?>(null) }
    val downloadHistory = remember { mutableStateListOf<Float>() }
    val uploadHistory = remember { mutableStateListOf<Float>() }
    LaunchedEffect(connectionState) {
        downloadHistory.clear()
        uploadHistory.clear()
        if (connectionState != AuroraConnectionState.Connected) {
            downloadMbps = null
            uploadMbps = null
            return@LaunchedEffect
        }
        var lastTime = System.currentTimeMillis()
        while (true) {
            delay(1000L)
            val now = System.currentTimeMillis()
            val seconds = ((now - lastTime) / 1000.0).coerceAtLeast(0.1)
            lastTime = now
            val measured = withContext(Dispatchers.IO) {
                runCatching {
                    var up = 0L
                    var down = 0L
                    CoreServiceManager.queryAllOutboundTrafficStats().forEach { stat ->
                        when {
                            stat.tag == AppConfig.TAG_EXIT_NODE -> Unit
                            stat.tag == AppConfig.TAG_DIRECT -> Unit
                            stat.tag != AppConfig.TAG_BLOCKED -> when (stat.direction) {
                                AppConfig.UPLINK -> up += stat.value
                                AppConfig.DOWNLINK -> down += stat.value
                            }
                        }
                    }
                    up / seconds to down / seconds
                }.getOrNull()
            }
            if (measured != null) {
                val upMbps = (measured.first * 8.0 / 1_000_000.0).toFloat()
                val downMbps = (measured.second * 8.0 / 1_000_000.0).toFloat()
                uploadMbps = upMbps
                downloadMbps = downMbps
                uploadHistory.add(upMbps)
                downloadHistory.add(downMbps)
                while (uploadHistory.size > 36) uploadHistory.removeAt(0)
                while (downloadHistory.size > 36) downloadHistory.removeAt(0)
            }
        }
    }

    val connectingText = (status as? MainStatus.Connecting)?.message?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.hamin_state_connecting)
    val statusText = when (connectionState) {
        AuroraConnectionState.Connected -> stringResource(R.string.hamin_state_connected)
        AuroraConnectionState.Connecting -> stringResource(R.string.hamin_state_connecting)
        AuroraConnectionState.Disconnected -> stringResource(R.string.hamin_state_disconnected)
        AuroraConnectionState.Error -> stringResource(R.string.hamin_state_error)
    }
    val statusColor = when (connectionState) {
        AuroraConnectionState.Connected -> theme.connected
        AuroraConnectionState.Connecting -> theme.accent
        AuroraConnectionState.Disconnected -> theme.secondaryText
        AuroraConnectionState.Error -> theme.error
    }
    val buttonDiameter = (configuration.screenWidthDp.dp * theme.buttonWidthFraction).coerceIn(140.dp, 220.dp)
    val unknown = stringResource(R.string.hamin_unknown)

    if (showOriginConsent) {
        val otherVpn = remember { isAnyVpnActive(context) }
        AuroraAlertDialog(
            title = stringResource(R.string.hamin_origin_check_title),
            message = if (otherVpn) stringResource(R.string.hamin_origin_other_vpn)
            else stringResource(R.string.hamin_origin_check_message),
            confirmText = stringResource(R.string.hamin_origin_check_confirm),
            dismissText = stringResource(R.string.action_cancel),
            onDismissRequest = { showOriginConsent = false },
            onConfirm = {
                showOriginConsent = false
                originFailed = false
                originNote = 0
                // Checked again at the moment of sending: no request while any VPN (ours or another) is on.
                val vpnNow = mainViewModel.uiState.value.isRunning || isAnyVpnActive(context)
                if (vpnNow) {
                    originNote = R.string.hamin_origin_other_vpn
                } else {
                    originChecking = true
                    scope.launch {
                        val info = withContext(Dispatchers.IO) { runCatching { SpeedtestManager.getDirectIPInfo() }.getOrNull() }
                        val result = withContext(Dispatchers.IO) {
                            OriginCountry.fromIpCheck(
                                vpnActive = mainViewModel.uiState.value.isRunning || isAnyVpnActive(context),
                                serviceIp = info?.ipAddress,
                                serviceCountry = normalizeCountry(info?.country),
                                offlineLookup = { HaminGeoIp.countryOf(it) },
                            )
                        }
                        originChecking = false
                        originIp = result.ip.orEmpty()
                        ipOriginCode = result.code.orEmpty()
                        ipOriginSource = result.source?.name.orEmpty()
                        when (result.outcome) {
                            OriginCountry.Outcome.OK -> Unit
                            OriginCountry.Outcome.FAILED -> originFailed = true
                            OriginCountry.Outcome.CONFLICT -> originNote = R.string.hamin_origin_conflict
                            OriginCountry.Outcome.REFUSED_VPN_ACTIVE -> originNote = R.string.hamin_origin_other_vpn
                        }
                    }
                }
            }
        )
    }

    if (showServerPicker) {
        AuroraBottomSheet(onDismissRequest = { showServerPicker = false }) {
            ServerPickerSheet(
                entries = catalog.entries,
                testing = catalog.testing,
                selectedGuid = uiState.selectedGuid,
                onSelect = { guid ->
                    if (guid != uiState.selectedGuid) onAction(MainAction.SelectServer(guid))
                    showServerPicker = false
                },
                onOpenServers = {
                    showServerPicker = false
                    onOpenServers()
                }
            )
        }
    }

    val cardShape = RoundedCornerShape(theme.cardRadius)
    val cardModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = theme.horizontalMargin)
        .clip(cardShape)
        .background(theme.cardBackground)
        .border(1.dp, theme.cardBorder, cardShape)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(theme.backgroundTop, theme.backgroundMid, theme.backgroundBottom)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .verticalScroll(rememberScrollState())
                .padding(bottom = contentPadding.calculateBottomPadding())
        ) {
            // Header: glass H mark, HAMIN VPN wordmark, settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = theme.horizontalMargin, end = 8.dp, top = 14.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.h_glass),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(Modifier.width(10.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "HAMIN", color = theme.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        Text(text = "VPN", color = theme.accent, fontSize = 22.sp, fontWeight = FontWeight.Light, letterSpacing = 2.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenSettingsTab) {
                    Icon(
                        painter = painterResource(R.drawable.ic_settings_24dp),
                        contentDescription = stringResource(R.string.hamin_tab_settings),
                        tint = theme.secondaryText,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            StatusPill(
                text = statusText,
                color = statusColor,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(14.dp))

            val connectLabel = stringResource(if (isRunning) R.string.hamin_disconnect else R.string.hamin_connect)
            AuroraConnectButton(
                state = connectionState,
                diameter = buttonDiameter,
                theme = theme,
                animate = resumed && !reducedMotion,
                reducedMotion = reducedMotion,
                contentDescription = connectLabel,
                modifier = Modifier.align(Alignment.CenterHorizontally),
                onClick = {
                    if (connectionState != AuroraConnectionState.Connecting && !togglePending) {
                        connectFailed = false
                        togglePending = !isRunning
                        onAction(MainAction.ToggleService)
                    }
                }
            )

            Spacer(Modifier.height(12.dp))
            // Below the button: the real session time when connected, otherwise one short line for the state.
            AnimatedContent(
                targetState = connectionState,
                transitionSpec = {
                    fadeIn(AuroraAnim.spec(reducedMotion, AuroraAnim.SHORT)) togetherWith fadeOut(AuroraAnim.spec(reducedMotion, AuroraAnim.SHORT))
                },
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
                label = "home-substatus"
            ) { state ->
                Box(Modifier.fillMaxWidth().heightIn(min = 28.dp), contentAlignment = Alignment.Center) {
                    when (state) {
                        AuroraConnectionState.Connected -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = formatElapsed(elapsedSeconds),
                                color = theme.textPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 1.5.sp
                            )
                        }
                        AuroraConnectionState.Connecting -> SubStatusText(connectingText, theme.secondaryText)
                        AuroraConnectionState.Error -> SubStatusText(stringResource(R.string.hamin_state_error_hint), theme.error)
                        AuroraConnectionState.Disconnected -> SubStatusText(stringResource(R.string.hamin_tap_to_connect), theme.secondaryText)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Destination: only the server the service starts (by GUID), across all subscriptions.
            Column(
                modifier = cardModifier
                    .clickable { showServerPicker = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    text = stringResource(R.string.hamin_destination),
                    color = theme.secondaryText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selectedEntry?.countryCode != null) {
                        FlagBadge(selectedEntry.countryCode, width = 36.dp, height = 24.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                selectedEntry != null -> selectedEntry.remarks.ifBlank { selectedEntry.endpoint }
                                !catalog.loaded -> "…"
                                catalog.entries.isEmpty() -> stringResource(R.string.hamin_no_servers_yet)
                                else -> stringResource(R.string.hamin_choose_server)
                            },
                            color = theme.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val destinationLine = selectedEntry?.let {
                            listOfNotNull(com.v2ray.ang.ui.mobile.hamin.countryLabel(it), it.subscriptionName.takeIf { n -> n.isNotBlank() })
                                .joinToString(" · ")
                        }.orEmpty()
                        if (destinationLine.isNotBlank()) {
                            Text(
                                text = destinationLine,
                                color = theme.secondaryText,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (selectedEntry != null) {
                        val health = selectedEntry.health(catalog.testing)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(text = pingText(selectedEntry, health), color = healthColor(health), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (selectedEntry != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MiniTag(selectedEntry.protocol)
                            if (selectedEntry.transport.isNotBlank()) MiniTag(selectedEntry.transport, HaminColors.Blue)
                            if (selectedEntry.security.isNotBlank()) MiniTag(selectedEntry.security, HaminColors.Warning)
                        }
                        Text(
                            text = stringResource(if (isRunning) R.string.hamin_test_connection else R.string.hamin_test_real_one),
                            color = theme.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (isRunning) onAction(MainAction.TestCurrentServer)
                                    else mainViewModel.testServers(listOf(selectedEntry.guid), onlyTcp = false)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // HAMIN: connect best across every config (real delay round, score, connect, verify).
            if (catalog.entries.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                val bestRunning = bestConnect?.running == true
                HaminActionButton(
                    iconRes = R.drawable.ic_flash_on_24dp,
                    label = stringResource(R.string.hamin_best_connect),
                    enabled = !bestRunning,
                    tint = theme.accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = theme.horizontalMargin),
                    onClick = { mainViewModel.connectBest(catalog.entries.map { it.guid }) },
                )
            }
            bestConnect?.let { best ->
                Spacer(Modifier.height(8.dp))
                com.v2ray.ang.ui.mobile.hamin.BestConnectCard(
                    state = best,
                    onCancel = { mainViewModel.cancelBestConnect() },
                    onDismiss = { mainViewModel.dismissBestConnect() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = theme.horizontalMargin),
                )
            }

            if (dashboardStyle == DashboardStyle.LiveRoute) {
                Spacer(Modifier.height(12.dp))
                LiveRouteCard(
                    theme = theme,
                    modifier = cardModifier,
                    originCode = originCode,
                    originIp = originIp.ifEmpty { null },
                    originChecking = originChecking,
                    originFailed = originFailed,
                    originNote = when {
                        originNote != 0 -> stringResource(originNote)
                        originSource == OriginCountry.Source.MOBILE_NETWORK -> stringResource(R.string.hamin_origin_from_network)
                        else -> null
                    },
                    exitCode = exitCode,
                    exitIp = exitIp,
                    exitTest = exitTest,
                    isTesting = uiState.isTesting,
                    connectionState = connectionState,
                    declaredCode = selectedEntry?.nameCountryCode,
                    animate = resumed && !reducedMotion,
                    reducedMotion = reducedMotion,
                    onCheckOrigin = if (!isRunning && !originChecking) ({ showOriginConsent = true }) else null,
                )
            } else if (isRunning) {
                // Minimal style: exit details only, from the tunnel test; nothing is shown before it answers.
                Spacer(Modifier.height(12.dp))
                Column(modifier = cardModifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    ExitDetails(
                        theme = theme,
                        exitTest = exitTest,
                        exitCode = exitCode,
                        exitIp = exitIp,
                        isTesting = uiState.isTesting,
                        unknown = unknown,
                    )
                    ExitMismatch(theme, selectedEntry?.nameCountryCode, exitCode)
                }
            }

            // Traffic: real measured speeds, shown only while connected; history from real samples only.
            AnimatedVisibility(
                visible = connectionState == AuroraConnectionState.Connected,
                enter = fadeIn(AuroraAnim.spec(reducedMotion)),
                exit = fadeOut(AuroraAnim.spec(reducedMotion, AuroraAnim.SHORT)),
            ) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    TrafficCard(
                        theme = theme,
                        modifier = cardModifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        uploadMbps = uploadMbps,
                        downloadMbps = downloadMbps,
                        uploadHistory = uploadHistory,
                        downloadHistory = downloadHistory,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SubStatusText(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 32.dp)
    )
}

/**
 * The connect button: a glass disc with the H mark and a state ring. Colors cross-fade between states; the only
 * looping motion is the arc while connecting, which runs only while the screen is visible and animations are on.
 */
@Composable
internal fun AuroraConnectButton(
    state: AuroraConnectionState,
    diameter: Dp,
    theme: AuroraTheme,
    animate: Boolean,
    reducedMotion: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val ringTarget = when (state) {
        AuroraConnectionState.Connected -> theme.connected
        AuroraConnectionState.Connecting -> theme.accent
        AuroraConnectionState.Error -> theme.error
        AuroraConnectionState.Disconnected -> theme.idle
    }
    val ring by animateColorAsState(ringTarget, AuroraAnim.spec(reducedMotion, AuroraAnim.LONG), label = "connect-ring")
    val glow by animateFloatAsState(
        when (state) {
            AuroraConnectionState.Connected -> 1f
            AuroraConnectionState.Connecting -> 0.55f
            AuroraConnectionState.Error -> 0.45f
            AuroraConnectionState.Disconnected -> 0.15f
        },
        AuroraAnim.spec(reducedMotion, AuroraAnim.LONG),
        label = "connect-glow"
    )
    // The glass H is a light teal bitmap; on Crystal Light it is multiplied by the darkened primary so the mark
    // keeps its glass shading but reaches a readable contrast on the white disc.
    val palette = LocalAuroraPalette.current
    val lightTheme = !palette.isDark
    val markFilter = remember(lightTheme, palette.primary) {
        if (lightTheme) ColorFilter.tint(palette.primary, BlendMode.Modulate) else null
    }
    val markAlpha by animateFloatAsState(
        when (state) {
            AuroraConnectionState.Connected -> 1f
            AuroraConnectionState.Connecting -> 0.8f
            else -> if (lightTheme) 0.82f else 0.5f
        },
        AuroraAnim.spec(reducedMotion),
        label = "connect-mark"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !reducedMotion) 0.95f else 1f, AuroraAnim.spec(reducedMotion, 120), label = "connect-press")
    val outer = diameter + 36.dp
    val discTop = theme.cardBackground
    Box(modifier = modifier.size(outer), contentAlignment = Alignment.Center) {
        // Static glow and ring: drawn again only when the state colors change.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = diameter.toPx() / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ring.copy(alpha = 0.30f * glow), ring.copy(alpha = 0.08f * glow), Color.Transparent),
                    center = center,
                    radius = size.minDimension / 2f
                ),
                radius = size.minDimension / 2f,
                center = center
            )
            drawCircle(
                color = ring.copy(alpha = 0.25f + 0.6f * glow),
                radius = radius + 8.dp.toPx(),
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
        }
        if (state == AuroraConnectionState.Connecting && animate) {
            ConnectingArc(color = theme.accent, tail = theme.warm, size = diameter + 16.dp, periodMs = theme.motion.haloRotateMs)
        }
        Box(
            modifier = Modifier
                .size(diameter)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(ring.copy(alpha = 0.22f), discTop, theme.backgroundMid.copy(alpha = 0.9f))
                    )
                )
                .border(1.dp, theme.cardBorder, CircleShape)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                .semantics { this.contentDescription = contentDescription },
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.h_glass),
                contentDescription = null,
                colorFilter = markFilter,
                modifier = Modifier
                    .size(diameter * theme.hWidthFraction)
                    .alpha(markAlpha)
            )
        }
    }
}

/** The spinning arc while connecting. Rotation happens on the layer, so the arc is not redrawn each frame. */
@Composable
private fun ConnectingArc(color: Color, tail: Color, size: Dp, periodMs: Int) {
    val transition = rememberInfiniteTransition(label = "connecting")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing)),
        label = "connecting-angle"
    )
    Canvas(
        modifier = Modifier
            .size(size)
            .graphicsLayer { rotationZ = angle }
    ) {
        val stroke = 3.dp.toPx()
        drawArc(
            brush = Brush.sweepGradient(listOf(Color.Transparent, tail.copy(alpha = 0.7f), color, Color.Transparent)),
            startAngle = 0f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(this.size.width - stroke, this.size.height - stroke),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}

@Composable
internal fun ExitDetails(
    theme: AuroraTheme,
    exitTest: com.v2ray.ang.dto.ConnectionTestResult?,
    exitCode: String?,
    exitIp: String?,
    isTesting: Boolean,
    unknown: String,
) {
    when {
        exitTest == null -> Text(
            text = if (isTesting) stringResource(R.string.hamin_checking) else stringResource(R.string.hamin_exit_not_tested),
            color = theme.secondaryText,
            fontSize = 13.sp
        )
        exitTest.delayMillis < 0 -> Text(
            text = stringResource(R.string.hamin_exit_test_failed, exitTest.errorMessage.ifBlank { "—" }),
            color = theme.error,
            fontSize = 13.sp
        )
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (exitCode != null) {
                FlagBadge(exitCode, width = 34.dp, height = 22.dp)
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.hamin_exit_country) + ": " +
                        (exitCode?.let { CountryResolver.displayName(it) } ?: unknown),
                    color = theme.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(text = "IP: " + (exitIp ?: unknown), color = theme.secondaryText, fontSize = 12.sp)
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = stringResource(R.string.hamin_ping_ms, exitTest.delayMillis),
                    color = theme.connected,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/** Warning when the measured exit country differs from the country the profile declares in its name. */
@Composable
internal fun ExitMismatch(theme: AuroraTheme, declared: String?, exitCode: String?) {
    if (declared != null && exitCode != null && declared != exitCode) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(
                R.string.hamin_exit_mismatch,
                CountryResolver.displayName(declared),
                CountryResolver.displayName(exitCode)
            ),
            color = HaminColors.Warning,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun TrafficCard(
    theme: AuroraTheme,
    modifier: Modifier,
    uploadMbps: Float?,
    downloadMbps: Float?,
    uploadHistory: List<Float>,
    downloadHistory: List<Float>,
) {
    Column(modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "↑ " + stringResource(R.string.hamin_upload), color = theme.warm, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(text = formatSpeed(uploadMbps), color = theme.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(text = "↓ " + stringResource(R.string.hamin_download), color = theme.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(text = formatSpeed(downloadMbps), color = theme.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (downloadHistory.size >= 2 || uploadHistory.size >= 2) {
            Spacer(Modifier.height(10.dp))
            Canvas(modifier = Modifier.fillMaxWidth().height(38.dp)) {
                val maxValue = max(
                    max(downloadHistory.maxOrNull() ?: 0f, uploadHistory.maxOrNull() ?: 0f),
                    0.1f
                )
                fun buildPath(values: List<Float>): Path {
                    val path = Path()
                    if (values.isEmpty()) return path
                    val stepX = size.width / max(values.size - 1, 1)
                    values.forEachIndexed { index, value ->
                        val x = index * stepX
                        val y = size.height - (value / maxValue) * size.height
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    return path
                }
                drawPath(buildPath(downloadHistory), color = theme.accent.copy(alpha = 0.85f), style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
                drawPath(buildPath(uploadHistory), color = theme.warm.copy(alpha = 0.85f), style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
private fun ServerPickerSheet(
    entries: List<ConfigEntry>,
    testing: Set<String>,
    selectedGuid: String?,
    onSelect: (String) -> Unit,
    onOpenServers: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(entries, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        val base = if (q.isEmpty()) entries else entries.filter {
            it.remarks.lowercase(Locale.ROOT).contains(q) || it.subscriptionName.lowercase(Locale.ROOT).contains(q)
        }
        base.sortedByDescending { it.favorite }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.hamin_choose_server), color = HaminColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenServers) { Text(stringResource(R.string.hamin_open_servers), color = HaminColors.Teal) }
        }
        SearchField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            items(shown, key = { it.guid }) { entry ->
                SheetServerRow(entry, entry.health(testing), entry.guid == selectedGuid, onClick = { onSelect(entry.guid) })
            }
        }
    }
}

@Composable
private fun SheetServerRow(
    entry: ConfigEntry,
    health: ConfigHealth,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) HaminColors.Teal.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (entry.countryCode != null) {
            FlagBadge(entry.countryCode, width = 34.dp, height = 22.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.remarks.ifBlank { entry.endpoint }, color = HaminColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(com.v2ray.ang.ui.mobile.hamin.countryLabel(entry), entry.protocol, entry.subscriptionName)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                color = HaminColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(pingText(entry, health), color = healthColor(health), fontSize = 12.sp)
        }
        trailing()
    }
}

/** Keep country-level testing and best-server selection off the home map. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerCountryMenu(mainViewModel: MainViewModel, onAction: (MainAction) -> Unit) {
    val catalog by mainViewModel.catalogState.collectAsStateWithLifecycle()
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    var expanded by remember { mutableStateOf(false) }
    var countrySheet by rememberSaveable { mutableStateOf("") }
    val codes = remember(catalog.entries) { catalog.entries.mapNotNull { it.countryCode }.distinct().sorted() }
    if (codes.isNotEmpty()) {
        Box {
            HaminChip(stringResource(R.string.hamin_sort_country), selected = expanded) { expanded = true }
            androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                codes.forEach { code ->
                    androidx.compose.material3.DropdownMenuItem(
                        leadingIcon = { FlagBadge(code, width = 36.dp, height = 24.dp) },
                        text = { Text(CountryResolver.displayName(code)) },
                        onClick = { expanded = false; countrySheet = code }
                    )
                }
            }
        }
    }
    if (countrySheet.isNotEmpty()) {
        val code = countrySheet
        AuroraBottomSheet(onDismissRequest = { countrySheet = "" }) {
            CountrySheet(
                code = code,
                entries = catalog.entries.filter { it.countryCode == code },
                testing = catalog.testing,
                selectedGuid = uiState.selectedGuid,
                isRunning = isRunning,
                onSelect = { guid -> if (guid != uiState.selectedGuid) onAction(MainAction.SelectServer(guid)) },
                onConnect = { guid ->
                    if (guid != uiState.selectedGuid) onAction(MainAction.SelectServer(guid))
                    if (!isRunning) onAction(MainAction.ToggleService)
                    countrySheet = ""
                },
                onTestAll = { guids -> mainViewModel.testServers(guids, onlyTcp = false) },
            )
        }
    }
}

@Composable
private fun CountrySheet(
    code: String,
    entries: List<ConfigEntry>,
    testing: Set<String>,
    selectedGuid: String?,
    isRunning: Boolean,
    onSelect: (String) -> Unit,
    onConnect: (String) -> Unit,
    onTestAll: (List<String>) -> Unit,
) {
    // "Best" only from real results: the lowest measured delay among Available configs; none when untested.
    val best = entries.filter { it.health(testing) == ConfigHealth.Available }.minByOrNull { it.delayMillis }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlagBadge(code, width = 32.dp, height = 21.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(CountryResolver.displayName(code), color = HaminColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.hamin_country_count, entries.size), color = HaminColors.TextSecondary, fontSize = 12.sp)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HaminActionButton(
                iconRes = R.drawable.ic_stopwatch_24dp,
                label = stringResource(R.string.hamin_test_country),
                enabled = entries.isNotEmpty(),
                modifier = Modifier.weight(1f),
                onClick = { onTestAll(entries.map { it.guid }) }
            )
            HaminActionButton(
                iconRes = R.drawable.ic_play_24dp,
                label = stringResource(R.string.hamin_best_in_country),
                enabled = best != null,
                modifier = Modifier.weight(1f),
                onClick = { best?.let { onConnect(it.guid) } }
            )
        }
        Text(
            text = stringResource(R.string.hamin_country_declared_note),
            color = HaminColors.TextSecondary.copy(alpha = 0.7f),
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
            items(entries, key = { it.guid }) { entry ->
                SheetServerRow(
                    entry = entry,
                    health = entry.health(testing),
                    selected = entry.guid == selectedGuid,
                    onClick = { onSelect(entry.guid) },
                    trailing = {
                        if (!(isRunning && entry.guid == selectedGuid)) {
                            IconButton(onClick = { onConnect(entry.guid) }, modifier = Modifier.size(36.dp)) {
                                Icon(painterResource(R.drawable.ic_play_24dp), stringResource(R.string.hamin_action_connect), tint = HaminColors.Teal, modifier = Modifier.size(20.dp))
                            }
                        } else {
                            MiniTag(stringResource(R.string.hamin_marker_connected), HaminColors.Success, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                )
            }
        }
    }
}

private fun formatElapsed(seconds: Long): String {
    val h = seconds / 3600L
    val m = (seconds % 3600L) / 60L
    val s = seconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

private fun formatSpeed(mbps: Float?): String {
    if (mbps == null) return "— Mbps"
    return String.format(Locale.US, "%.1f Mbps", mbps)
}
