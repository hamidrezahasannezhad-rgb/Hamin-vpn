package com.v2ray.ang.ui.mobile.home.aurora

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.ui.mobile.hamin.CountryResolver
import com.v2ray.ang.ui.mobile.hamin.FlagBadge
import com.v2ray.ang.ui.mobile.hamin.HaminActionButton
import com.v2ray.ang.ui.mobile.hamin.HaminChip
import com.v2ray.ang.ui.mobile.hamin.HaminColors
import com.v2ray.ang.ui.mobile.hamin.MiniTag
import com.v2ray.ang.ui.mobile.hamin.SearchField
import com.v2ray.ang.ui.mobile.hamin.healthColor
import com.v2ray.ang.ui.mobile.hamin.isAnyVpnActive
import com.v2ray.ang.ui.mobile.hamin.pingText
import com.v2ray.ang.ui.mobile.hamin.rememberFlagBitmap
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.vm.ConfigEntry
import com.v2ray.ang.vm.ConfigHealth
import com.v2ray.ang.vm.MainViewModel
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AuroraConnectionState { Disconnected, Connecting, Connected }

/** HAMIN: an ISO code as the map knows it, from an IP-info "country" value (a code, or a full English name). */
internal fun normalizeCountry(value: String?): String? {
    val v = value?.trim().orEmpty()
    if (v.isEmpty()) return null
    if (v.length == 2 && v.all { it.isLetter() }) return v.lowercase(Locale.ROOT).let { if (it == "uk") "gb" else it }
    return CountryResolver.nameCodes(v).singleOrNull()
}

@Composable
private fun rememberIsResumed(): Boolean {
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

@Composable
private fun rememberAuroraClock(active: Boolean, reducedMotion: Boolean): Long {
    var timeMs by remember { mutableStateOf(0L) }
    LaunchedEffect(active, reducedMotion) {
        if (!active || reducedMotion) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                timeMs += ((now - last) / 1_000_000L).coerceAtLeast(0L)
                last = now
            }
        }
    }
    return timeMs
}

@Composable
private fun rememberMapBitmap(theme: AuroraTheme): ImageBitmap {
    return remember(theme) {
        val w = AuroraMapData.REF_WIDTH.toInt()
        val h = AuroraMapData.REF_HEIGHT.toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((theme.mapDotAlpha * 255).toInt(), 0x7C, 0xC7, 0xE0)
            style = Paint.Style.FILL
        }
        val step = AuroraMapData.DOT_STEP
        AuroraMapData.dotRows.forEachIndexed { rowIndex, row ->
            row.forEachIndexed { colIndex, ch ->
                if (ch == '#') {
                    canvas.drawCircle(colIndex * step + step / 2f, rowIndex * step + step / 2f, 1.15f, paint)
                }
            }
        }
        bmp.asImageBitmap()
    }
}

/** Countries that have configs, with counts and the best health among them, for the map and its chips. */
private data class CountryGroup(val code: String, val total: Int, val available: Int, val failed: Int)

/** Reference-frame position of a country on the dotted map (same projection the map image uses). */
private fun refPoint(country: AuroraCountry): Offset =
    Offset(190f + 1.18f * country.longitude, 135f - 1.18f * country.latitude)

/**
 * HAMIN home. Shows the server that is actually selected (by GUID, across all subscriptions), real test results only,
 * the exit IP/country looked up through the tunnel after connecting, and the user's own IP only after an explicit,
 * consented check while no VPN is active. Unknown values stay "Unknown"; the map is a visual aid, not a location.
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
    val theme = MidnightAuroraTheme
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { mainViewModel.activateCatalog() }
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val catalog by mainViewModel.catalogState.collectAsStateWithLifecycle()
    val selectedEntry = catalog.entry(uiState.selectedGuid)

    val isRunning = uiState.isRunning
    val status = uiState.status
    var togglePending by remember { mutableStateOf(false) }
    // Test states (Testing / TestProgress / ConnectionTest) while running are still a connected service: they do not
    // mean "connecting" (fixes the old mapping that showed Connecting… during tests).
    val connectionState = when {
        isRunning && status is MainStatus.Connecting -> AuroraConnectionState.Connecting
        isRunning -> AuroraConnectionState.Connected
        togglePending -> AuroraConnectionState.Connecting
        else -> AuroraConnectionState.Disconnected
    }
    LaunchedEffect(isRunning) { togglePending = false }
    LaunchedEffect(togglePending) {
        if (togglePending) {
            delay(15_000L)
            togglePending = false
        }
    }

    val resumed = rememberIsResumed()
    val reducedMotion = rememberReducedMotion()
    val clockActive = resumed && connectionState != AuroraConnectionState.Disconnected
    val animTime = rememberAuroraClock(active = clockActive, reducedMotion = reducedMotion)

    // Exit: only from the current-server test through the tunnel (delay, then IP lookup).
    val exitTest = uiState.lastConnectionTest
    val exitCode = if (isRunning) normalizeCountry(exitTest?.country) else null
    val exitIp = if (isRunning) exitTest?.ipAddress else null
    // Run that test once per connection, so the exit is real rather than assumed from the server's name.
    LaunchedEffect(connectionState == AuroraConnectionState.Connected, uiState.selectedGuid) {
        if (connectionState == AuroraConnectionState.Connected && uiState.lastConnectionTest == null) {
            delay(1500L)
            if (mainViewModel.uiState.value.isRunning && mainViewModel.uiState.value.lastConnectionTest == null &&
                !mainViewModel.uiState.value.isTesting
            ) {
                onAction(MainAction.TestCurrentServer)
            }
        }
    }

    // Origin: only from an explicit, consented direct check while no VPN of ours runs.
    var originCode by rememberSaveable { mutableStateOf("") }
    var originIp by rememberSaveable { mutableStateOf("") }
    var originChecking by remember { mutableStateOf(false) }
    var originFailed by remember { mutableStateOf(false) }
    var showOriginConsent by remember { mutableStateOf(false) }

    var showServerPicker by remember { mutableStateOf(false) }
    var countrySheet by rememberSaveable { mutableStateOf("") }

    val countryGroups = remember(catalog.entries, catalog.testing) {
        catalog.entries.filter { it.countryCode != null }
            .groupBy { it.countryCode!! }
            .map { (code, list) ->
                CountryGroup(
                    code = code,
                    total = list.size,
                    available = list.count { it.health(catalog.testing) == ConfigHealth.Available },
                    failed = list.count { it.health(catalog.testing) == ConfigHealth.Failed },
                )
            }
            .sortedByDescending { it.total }
    }
    val countryByCode = remember { AuroraMapData.countries.associateBy { it.code } }
    val originCountry = countryByCode[originCode.ifEmpty { null }]
    val exitCountry = exitCode?.let { countryByCode[it] }
    val exitFlag = rememberFlagBitmap(exitCode)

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

    val routeAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    val flagAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(originCode, exitCode, connectionState) {
        val target = when (connectionState) {
            AuroraConnectionState.Connected -> 1f
            AuroraConnectionState.Disconnected -> 0.18f
            else -> 0.45f
        }
        routeAlpha.animateTo(target, androidx.compose.animation.core.tween(theme.motion.routeFadeMs))
    }
    LaunchedEffect(exitCode) {
        if (!exitCode.isNullOrEmpty()) {
            flagAlpha.snapTo(0f)
            flagAlpha.animateTo(1f, androidx.compose.animation.core.tween(theme.motion.flagSwitchMs))
        }
    }

    val connectingText = (status as? MainStatus.Connecting)?.message?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.hamin_state_connecting)
    val statusText = when (connectionState) {
        AuroraConnectionState.Connected -> stringResource(R.string.hamin_state_connected)
        AuroraConnectionState.Connecting -> connectingText
        AuroraConnectionState.Disconnected -> stringResource(R.string.hamin_state_disconnected)
    }
    val statusColor = when (connectionState) {
        AuroraConnectionState.Connected -> theme.accent
        AuroraConnectionState.Connecting -> theme.accentSoft
        AuroraConnectionState.Disconnected -> theme.secondaryText
    }
    val buttonDiameter = (configuration.screenWidthDp.dp * theme.buttonWidthFraction).coerceIn(140.dp, 240.dp)
    val unknown = stringResource(R.string.hamin_unknown)

    if (showOriginConsent) {
        val otherVpn = remember { isAnyVpnActive(context) }
        AlertDialog(
            onDismissRequest = { showOriginConsent = false },
            containerColor = HaminColors.SheetBackground,
            title = { Text(stringResource(R.string.hamin_origin_check_title), color = Color.White) },
            text = {
                Text(
                    stringResource(R.string.hamin_origin_check_message) +
                        if (otherVpn) "\n\n" + stringResource(R.string.hamin_origin_other_vpn) else "",
                    color = HaminColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showOriginConsent = false
                    if (mainViewModel.uiState.value.isRunning) return@TextButton
                    originChecking = true
                    originFailed = false
                    scope.launch {
                        val info = withContext(Dispatchers.IO) { runCatching { SpeedtestManager.getDirectIPInfo() }.getOrNull() }
                        originChecking = false
                        val code = normalizeCountry(info?.country)
                        if (info == null || (code == null && info.ipAddress == null)) {
                            originFailed = true
                        } else {
                            originCode = code.orEmpty()
                            originIp = info.ipAddress.orEmpty()
                        }
                    }
                }) { Text(stringResource(R.string.hamin_origin_check_confirm), color = HaminColors.Teal) }
            },
            dismissButton = {
                TextButton(onClick = { showOriginConsent = false }) { Text(stringResource(R.string.action_cancel), color = HaminColors.TextSecondary) }
            }
        )
    }

    if (showServerPicker) {
        ModalBottomSheet(
            onDismissRequest = { showServerPicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = HaminColors.SheetBackground,
        ) {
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

    if (countrySheet.isNotEmpty()) {
        val code = countrySheet
        ModalBottomSheet(
            onDismissRequest = { countrySheet = "" },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = HaminColors.SheetBackground,
        ) {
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
                    .padding(start = theme.horizontalMargin, end = theme.horizontalMargin, top = 18.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.h_glass),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(Modifier.width(10.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "HAMIN", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(text = "VPN", color = theme.accent, fontSize = 24.sp, fontWeight = FontWeight.Light, letterSpacing = 2.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenSettingsTab) {
                    Icon(
                        painter = painterResource(R.drawable.ic_settings_24dp),
                        contentDescription = stringResource(R.string.hamin_tab_settings),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // Map: countries that have configs, origin (only after a check) and exit (only after the tunnel test).
            AuroraMap(
                theme = theme,
                origin = originCountry,
                dest = exitCountry,
                destFlag = exitFlag,
                markers = countryGroups.mapNotNull { g -> countryByCode[g.code]?.let { it to g } },
                animTimeMs = animTime,
                reducedMotion = reducedMotion,
                routeAlpha = routeAlpha.value,
                flagAlpha = flagAlpha.value,
                onTapCountry = { code -> countrySheet = code },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(AuroraMapData.REF_WIDTH / AuroraMapData.REF_HEIGHT)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = theme.horizontalMargin),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.hamin_map_origin) + ": " + when {
                            originChecking -> stringResource(R.string.hamin_checking)
                            originCode.isNotEmpty() -> CountryResolver.displayName(originCode)
                            else -> unknown
                        },
                        color = theme.secondaryText,
                        fontSize = 12.sp
                    )
                    Text(
                        text = stringResource(R.string.hamin_map_exit) + ": " +
                            (exitCode?.let { CountryResolver.displayName(it) } ?: unknown),
                        color = theme.secondaryText,
                        fontSize = 12.sp
                    )
                }
                if (!isRunning) {
                    Text(
                        text = stringResource(R.string.hamin_origin_check_button),
                        color = theme.accent,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !originChecking) { showOriginConsent = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            if (originFailed) {
                Text(
                    text = stringResource(R.string.hamin_origin_check_failed),
                    color = HaminColors.Danger,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = theme.horizontalMargin)
                )
            }
            Text(
                text = stringResource(R.string.hamin_map_disclaimer),
                color = theme.secondaryText.copy(alpha = 0.6f),
                fontSize = 10.sp,
                modifier = Modifier.padding(horizontal = theme.horizontalMargin, vertical = 2.dp)
            )
            if (countryGroups.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = theme.horizontalMargin, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    countryGroups.forEach { g ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(HaminColors.Glass)
                                .border(1.dp, HaminColors.GlassBorder, RoundedCornerShape(50))
                                .clickable { countrySheet = g.code }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FlagBadge(g.code, width = 20.dp, height = 14.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("${g.total}", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Connect button with glass H and halo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val haloDegrees = if (reducedMotion) 0f else (animTime % theme.motion.haloRotateMs) / theme.motion.haloRotateMs.toFloat() * 360f
                val connectLabel = stringResource(if (isRunning) R.string.hamin_disconnect else R.string.hamin_connect)
                Box(
                    modifier = Modifier
                        .size(buttonDiameter)
                        .clip(CircleShape)
                        .clickable {
                            if (connectionState != AuroraConnectionState.Connecting && !togglePending) {
                                togglePending = !isRunning
                                onAction(MainAction.ToggleService)
                            }
                        }
                        .semantics { contentDescription = connectLabel }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val radius = size.minDimension / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(theme.accent.copy(alpha = 0.22f), theme.backgroundMid.copy(alpha = 0.75f), theme.backgroundBottom.copy(alpha = 0.95f)),
                                center = center,
                                radius = radius
                            ),
                            radius = radius,
                            center = center
                        )
                        drawCircle(color = theme.accent.copy(alpha = 0.30f), radius = radius - 1.5f, center = center, style = Stroke(width = 1.2.dp.toPx()))
                        drawCircle(color = theme.secondaryText.copy(alpha = 0.28f), radius = radius + 9.dp.toPx(), center = center, style = Stroke(width = 1.dp.toPx()))
                        if (connectionState != AuroraConnectionState.Disconnected) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    colors = listOf(Color.Transparent, theme.accent.copy(alpha = 0.85f), theme.warm.copy(alpha = 0.8f), Color.Transparent),
                                    center = center
                                ),
                                startAngle = haloDegrees - 90f,
                                sweepAngle = if (connectionState == AuroraConnectionState.Connected) 360f else 110f,
                                useCenter = false,
                                topLeft = Offset(center.x - radius - 9.dp.toPx(), center.y - radius - 9.dp.toPx()),
                                size = Size((radius + 9.dp.toPx()) * 2f, (radius + 9.dp.toPx()) * 2f),
                                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                    val hAlpha = when (connectionState) {
                        AuroraConnectionState.Connected -> 1f
                        AuroraConnectionState.Connecting -> 0.78f
                        AuroraConnectionState.Disconnected -> 0.38f
                    }
                    Image(
                        painter = painterResource(R.drawable.h_glass),
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(buttonDiameter * theme.hWidthFraction)
                            .alpha(hAlpha)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = statusText,
                color = statusColor,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(4.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = formatElapsed(elapsedSeconds),
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 20.sp,
                        letterSpacing = 1.5.sp
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Selected server card: the server the service starts (by GUID), across all subscriptions.
            val cardShape = RoundedCornerShape(theme.cardRadius)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = theme.horizontalMargin)
                    .clip(cardShape)
                    .background(theme.cardBackground)
                    .border(1.dp, theme.cardBorder, cardShape)
                    .clickable { showServerPicker = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selectedEntry?.countryCode != null) {
                        FlagBadge(selectedEntry.countryCode, width = 36.dp, height = 22.dp)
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
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selectedEntry != null && selectedEntry.subscriptionName.isNotBlank()) {
                            Text(
                                text = selectedEntry.subscriptionName,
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
                            Text(text = pingText(selectedEntry, health), color = healthColor(health), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                if (selectedEntry != null) {
                    Spacer(Modifier.height(8.dp))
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

            // Exit details: real values from the tunnel test; nothing is shown before it answers.
            if (isRunning) {
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = theme.horizontalMargin)
                        .clip(cardShape)
                        .background(theme.cardBackground)
                        .border(1.dp, theme.cardBorder, cardShape)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    val test = exitTest
                    when {
                        test == null -> Text(
                            text = if (uiState.isTesting) stringResource(R.string.hamin_checking) else stringResource(R.string.hamin_exit_not_tested),
                            color = theme.secondaryText,
                            fontSize = 13.sp
                        )
                        test.delayMillis < 0 -> Text(
                            text = stringResource(R.string.hamin_exit_test_failed, test.errorMessage.ifBlank { "—" }),
                            color = HaminColors.Danger,
                            fontSize = 13.sp
                        )
                        else -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (exitFlag != null || exitCode != null) {
                                    FlagBadge(exitCode, width = 26.dp, height = 17.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.hamin_exit_country) + ": " +
                                            (exitCode?.let { CountryResolver.displayName(it) } ?: unknown),
                                        color = Color.White,
                                        fontSize = 13.sp
                                    )
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = "IP: " + (exitIp ?: unknown),
                                            color = theme.secondaryText,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = stringResource(R.string.hamin_ping_ms, test.delayMillis),
                                        color = HaminColors.Success,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            val declared = selectedEntry?.countryCode
                            if (declared != null && exitCode != null && declared != exitCode) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(
                                        R.string.hamin_exit_mismatch,
                                        CountryResolver.displayName(declared),
                                        CountryResolver.displayName(exitCode)
                                    ),
                                    color = HaminColors.Warning,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Traffic card: real measured speeds, history from real samples only
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = theme.horizontalMargin)
                    .clip(cardShape)
                    .background(theme.cardBackground)
                    .border(1.dp, theme.cardBorder, cardShape)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "↑ " + stringResource(R.string.hamin_upload), color = theme.warm, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(text = formatSpeed(uploadMbps), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(text = "↓ " + stringResource(R.string.hamin_download), color = theme.accent, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(text = formatSpeed(downloadMbps), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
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
            Text(stringResource(R.string.hamin_choose_server), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
            FlagBadge(entry.countryCode, width = 24.dp, height = 16.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.remarks.ifBlank { entry.endpoint }, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(entry.protocol, entry.subscriptionName).filter { it.isNotBlank() }.joinToString(" · "),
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
                Text(CountryResolver.displayName(code), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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

@Composable
private fun AuroraMap(
    theme: AuroraTheme,
    origin: AuroraCountry?,
    dest: AuroraCountry?,
    destFlag: ImageBitmap?,
    markers: List<Pair<AuroraCountry, CountryGroup>>,
    animTimeMs: Long,
    reducedMotion: Boolean,
    routeAlpha: Float,
    flagAlpha: Float,
    onTapCountry: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val mapBitmap = rememberMapBitmap(theme)
    Canvas(
        modifier = modifier.pointerInput(markers) {
            detectTapGestures { tap ->
                val scale = size.width / AuroraMapData.REF_WIDTH
                // Nearest country that has configs, within ~18 reference px; a tap elsewhere selects nothing.
                val hit = markers.minByOrNull { (c, _) ->
                    val p = refPoint(c)
                    hypot(p.x * scale - tap.x, p.y * scale - tap.y)
                }
                if (hit != null) {
                    val p = refPoint(hit.first)
                    if (hypot(p.x * scale - tap.x, p.y * scale - tap.y) <= 18f * scale) onTapCountry(hit.first.code)
                }
            }
        }
    ) {
        val scale = size.width / AuroraMapData.REF_WIDTH
        drawImage(
            image = mapBitmap,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
        )
        fun point(country: AuroraCountry): Offset = refPoint(country) * scale

        // Countries that have configs: size by count, color by real health.
        markers.forEach { (country, group) ->
            val p = point(country)
            val color = when {
                group.available > 0 -> healthColor(ConfigHealth.Available)
                group.failed == group.total -> healthColor(ConfigHealth.Failed)
                else -> theme.accentSoft
            }
            val r = (2.6f + min(group.total, 40) * 0.12f) * scale
            drawCircle(color = color.copy(alpha = 0.22f), radius = r * 2.2f, center = p)
            drawCircle(color = color.copy(alpha = 0.9f), radius = r, center = p)
        }

        var lightT = 0f
        if (origin != null && dest != null && origin.code != dest.code) {
            val p0 = point(origin)
            val p1 = point(dest)
            val midX = (p0.x + p1.x) / 2f
            val midY = min(p0.y, p1.y) - abs(p1.x - p0.x) * 0.45f
            val alpha = routeAlpha
            val path = Path().apply {
                moveTo(p0.x, p0.y)
                quadraticTo(midX, midY, p1.x, p1.y)
            }
            drawPath(path, color = theme.accent.copy(alpha = 0.22f * alpha), style = Stroke(width = 7f * scale, cap = StrokeCap.Round))
            drawPath(path, color = theme.accent.copy(alpha = 0.85f * alpha), style = Stroke(width = 1.8f * scale, cap = StrokeCap.Round))
            drawCircle(color = theme.accent.copy(alpha = 0.9f * alpha), radius = 4.5f * scale, center = p0)
            drawCircle(color = theme.warm.copy(alpha = 0.9f * alpha), radius = 4.0f * scale, center = p1)

            val half = theme.motion.lightTravelMs.toFloat()
            val cycle = ((animTimeMs % (theme.motion.lightTravelMs * 2L)) / half).coerceIn(0f, 2f)
            lightT = if (cycle <= 1f) cycle else 2f - cycle
            val inv = 1f - lightT
            val lx = inv * inv * p0.x + 2f * inv * lightT * midX + lightT * lightT * p1.x
            val ly = inv * inv * p0.y + 2f * inv * lightT * midY + lightT * lightT * p1.y
            drawCircle(color = theme.accentSoft.copy(alpha = 0.25f * alpha), radius = 9f * scale, center = Offset(lx, ly))
            drawCircle(color = Color.White.copy(alpha = alpha), radius = 3.2f * scale, center = Offset(lx, ly))
        } else if (origin != null) {
            drawCircle(color = theme.accent.copy(alpha = 0.9f), radius = 4.5f * scale, center = point(origin))
        }

        if (dest != null && destFlag != null) {
            val p = point(dest)
            val flagW = 50.4f * scale
            val flagH = 29.4f * scale
            val poleH = flagH + 8f * scale
            val openLeft = p.x > size.width - flagW - 16f * scale
            val poleX = p.x
            val baseY = p.y
            val topY = baseY - poleH
            val xStart = if (openLeft) poleX - flagW else poleX
            val nearDest = if (origin != null) ((lightT - 0.86f) / 0.14f).coerceIn(0f, 1f) else 0f
            val amplitude = (theme.motion.flagAmplitude + (theme.motion.flagAmplitudePeak - theme.motion.flagAmplitude) * nearDest) * scale
            val fade = flagAlpha

            val haloRadius = flagW * 0.85f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.warm.copy(alpha = 0.22f * fade), Color.Transparent),
                    center = Offset(poleX, topY + flagH / 2f),
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = Offset(poleX, topY + flagH / 2f)
            )
            drawLine(
                color = theme.secondaryText.copy(alpha = 0.8f * fade),
                start = Offset(poleX, baseY),
                end = Offset(poleX, topY),
                strokeWidth = 1.6f * scale
            )
            drawCircle(color = theme.warm.copy(alpha = fade), radius = 2.2f * scale, center = Offset(poleX, topY))

            val cols = 20
            val phase = if (reducedMotion) 0f else (animTimeMs % theme.motion.flagPeriodMs) / theme.motion.flagPeriodMs.toFloat() * (2f * PI.toFloat())
            val colW = flagW / cols
            val srcW = max(1, destFlag.width / cols)
            for (i in 0 until cols) {
                val u = i / (cols - 1f)
                val wave = sin(phase - u * 3.4f)
                val dy = amplitude * u * wave
                drawImage(
                    image = destFlag,
                    srcOffset = IntOffset(i * srcW, 0),
                    srcSize = IntSize(srcW, destFlag.height),
                    dstOffset = IntOffset((xStart + i * colW).roundToInt(), (topY + dy).roundToInt()),
                    dstSize = IntSize((colW + 1.5f).roundToInt(), flagH.roundToInt()),
                    alpha = fade
                )
                val shade = (0.16f + 0.22f * sin(phase - u * 3.4f + 1.2f)).coerceIn(0f, 0.4f) * fade
                drawRect(
                    color = Color.Black.copy(alpha = shade),
                    topLeft = Offset(xStart + i * colW, topY + dy),
                    size = Size(colW + 1f, flagH)
                )
                val light = (0.10f * sin(phase - u * 3.4f + 3.6f)).coerceAtLeast(0f) * fade
                if (light > 0f) {
                    drawRect(
                        color = Color.White.copy(alpha = light),
                        topLeft = Offset(xStart + i * colW, topY + dy),
                        size = Size(colW + 1f, flagH)
                    )
                }
            }
            if (nearDest > 0.05f) {
                drawCircle(
                    color = theme.warm.copy(alpha = 0.75f * nearDest),
                    radius = (12f + 6f * nearDest) * scale,
                    center = p,
                    style = Stroke(width = 1.6f * scale)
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
