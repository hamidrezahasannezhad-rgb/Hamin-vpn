package com.v2ray.ang.ui.mobile.home.aurora

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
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
import com.v2ray.ang.ui.mobile.compose.ServerSelectListDialog
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.vm.MainViewModel
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class AuroraConnectionState { Disconnected, Connecting, Connected, Error }

private val CountryList = AuroraMapData.countries

private fun countryName(code: String): String {
    if (code.isEmpty()) return "—"
    return runCatching {
        Locale("", code.uppercase(Locale.US)).getDisplayCountry(Locale.getDefault())
    }.getOrDefault(code.uppercase(Locale.US)).ifBlank { code.uppercase(Locale.US) }
}

private fun pick(fa: String, en: String, rtl: Boolean): String = if (rtl) fa else en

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
private fun rememberFlag(code: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(code) {
        if (code.isEmpty()) null else runCatching {
            context.assets.open("flags/$code.png").use { BitmapFactory.decodeStream(it).asImageBitmap() }
        }.getOrNull()
    }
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

@Composable
fun AuroraHomeScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
) {
    val theme = MidnightAuroraTheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val configuration = LocalConfiguration.current
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val selectedGuid = uiState.selectedGuid
    val groupId = uiState.selectedGroupId
    val groupStateFlow = remember(groupId) { mainViewModel.serverGroupState(groupId) }
    val groupState by groupStateFlow.collectAsStateWithLifecycle()
    val rows = groupState.rows
    val selectedRow = rows.firstOrNull { it.guid == selectedGuid }

    val isRunning = uiState.isRunning
    val status = uiState.status
    val connectionState = when {
        status is MainStatus.ConnectionTest && status.result.delayMillis < 0 -> AuroraConnectionState.Error
        isRunning && status == MainStatus.Connected -> AuroraConnectionState.Connected
        status is MainStatus.Connecting -> AuroraConnectionState.Connecting
        isRunning -> AuroraConnectionState.Connecting
        else -> AuroraConnectionState.Disconnected
    }

    val resumed = rememberIsResumed()
    val reducedMotion = rememberReducedMotion()
    val clockActive = resumed && connectionState != AuroraConnectionState.Disconnected
    val animTime = rememberAuroraClock(active = clockActive, reducedMotion = reducedMotion)

    // Country route: only user-selected countries; unknown means no guessed route.
    var originCode by rememberSaveable { mutableStateOf("") }
    var destCode by rememberSaveable { mutableStateOf("") }
    var pickerTarget by remember { mutableStateOf("") }
    var showServerPicker by remember { mutableStateOf(false) }
    val origin = CountryList.firstOrNull { it.code == originCode }
    val dest = CountryList.firstOrNull { it.code == destCode }
    val destFlag = rememberFlag(destCode)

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

    // Repeated taps must not start parallel requests: ignore taps until the state changes.
    var togglePending by remember { mutableStateOf(false) }
    LaunchedEffect(connectionState, isRunning) {
        if (connectionState != AuroraConnectionState.Connecting) togglePending = false
    }

    val routeAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    val flagAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(originCode, destCode, connectionState) {
        val target = when (connectionState) {
            AuroraConnectionState.Connected -> 1f
            AuroraConnectionState.Disconnected -> 0.18f
            else -> 0.45f
        }
        routeAlpha.animateTo(target, androidx.compose.animation.core.tween(theme.motion.routeFadeMs))
    }
    LaunchedEffect(destCode) {
        if (destCode.isNotEmpty()) {
            flagAlpha.snapTo(0f)
            flagAlpha.animateTo(1f, androidx.compose.animation.core.tween(theme.motion.flagSwitchMs))
        }
    }

    val connectedText = pick("متصل", "Connected", rtl)
    val disconnectedText = pick("قطع", "Disconnected", rtl)
    val connectingText = (status as? MainStatus.Connecting)?.message?.takeIf { it.isNotBlank() }
        ?: pick("در حال اتصال…", "Connecting…", rtl)
    val errorText = pick("خطا", "Error", rtl)
    val statusText = when (connectionState) {
        AuroraConnectionState.Connected -> connectedText
        AuroraConnectionState.Connecting -> connectingText
        AuroraConnectionState.Error -> errorText
        AuroraConnectionState.Disconnected -> disconnectedText
    }
    val statusColor = when (connectionState) {
        AuroraConnectionState.Connected -> theme.accent
        AuroraConnectionState.Connecting -> theme.accentSoft
        AuroraConnectionState.Error -> Color(0xFFFF8A80)
        AuroraConnectionState.Disconnected -> theme.secondaryText
    }

    val buttonDiameter = (configuration.screenWidthDp.dp * theme.buttonWidthFraction).coerceIn(140.dp, 240.dp)

    if (showServerPicker) {
        ServerSelectListDialog(
            options = rows.map { it.remarks }.distinct(),
            selectedOption = selectedRow?.remarks,
            title = pick("انتخاب سرور", "Choose server", rtl),
            onSelected = { remark ->
                val row = rows.firstOrNull { it.remarks == remark }
                if (row != null) onAction(MainAction.SelectServer(row.guid))
                showServerPicker = false
            },
            onDismiss = { showServerPicker = false }
        )
    }

    if (pickerTarget.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pickerTarget = "" },
            containerColor = Color(0xFF0B2036),
            title = {
                Text(
                    text = if (pickerTarget == "origin") pick("کشور مبدأ", "Origin country", rtl)
                    else pick("کشور مقصد", "Destination country", rtl),
                    color = Color.White
                )
            },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(CountryList, key = { it.code }) { country ->
                        val flag = rememberFlag(country.code)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (pickerTarget == "origin") originCode = country.code else destCode = country.code
                                    pickerTarget = ""
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (flag != null) {
                                Image(
                                    bitmap = flag,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(32.dp, 18.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Spacer(Modifier.width(32.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(text = countryName(country.code), color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pickerTarget = "" }) {
                    Text(pick("لغو", "Cancel", rtl), color = theme.secondaryText)
                }
            }
        )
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
                .padding(bottom = 108.dp)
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
                Text(text = "HAMIN", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(text = "VPN", color = theme.accent, fontSize = 24.sp, fontWeight = FontWeight.Light, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onNavigate(MainDestination.Settings) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_settings_24dp),
                        contentDescription = pick("تنظیمات", "Settings", rtl),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // Map with route, waving destination flag and light point
            AuroraMap(
                theme = theme,
                origin = origin,
                dest = dest,
                destFlag = destFlag,
                animTimeMs = animTime,
                reducedMotion = reducedMotion,
                routeAlpha = routeAlpha.value,
                flagAlpha = flagAlpha.value,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(AuroraMapData.REF_WIDTH / AuroraMapData.REF_HEIGHT)
                    .clickable {
                        if (originCode.isEmpty()) pickerTarget = "origin"
                        else if (destCode.isEmpty()) pickerTarget = "dest"
                        else pickerTarget = "dest"
                    }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = theme.horizontalMargin),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = pick("مبدأ: ", "Origin: ", rtl) + (if (origin != null) countryName(origin.code) else "—"),
                    color = theme.secondaryText,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { pickerTarget = "origin" }
                )
                Text(
                    text = pick("مقصد: ", "Destination: ", rtl) + (if (dest != null) countryName(dest.code) else "—"),
                    color = theme.secondaryText,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { pickerTarget = "dest" }
                )
            }

            Spacer(Modifier.height(8.dp))

            // Connect button with glass H and halo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val haloDegrees = if (reducedMotion) 0f else (animTime % theme.motion.haloRotateMs) / theme.motion.haloRotateMs.toFloat() * 360f
                Box(
                    modifier = Modifier
                        .size(buttonDiameter)
                        .clip(CircleShape)
                        .clickable {
                            if (connectionState != AuroraConnectionState.Connecting && !togglePending) {
                                togglePending = true
                                onAction(MainAction.ToggleService)
                            }
                        }
                        .semantics { contentDescription = if (isRunning) pick("قطع اتصال", "Disconnect", rtl) else pick("اتصال", "Connect", rtl) }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val radius = size.minDimension / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        // glass disc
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
                        if (connectionState == AuroraConnectionState.Connecting || connectionState == AuroraConnectionState.Connected) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    colors = listOf(Color.Transparent, theme.accent.copy(alpha = 0.85f), theme.warm.copy(alpha = 0.8f), Color.Transparent),
                                    center = center
                                ),
                                startAngle = haloDegrees - 90f,
                                sweepAngle = 110f,
                                useCenter = false,
                                topLeft = Offset(center.x - radius - 9.dp.toPx(), center.y - radius - 9.dp.toPx()),
                                size = Size((radius + 9.dp.toPx()) * 2f, (radius + 9.dp.toPx()) * 2f),
                                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                    val hAlpha = when {
                        connectionState == AuroraConnectionState.Connected -> 1f
                        connectionState == AuroraConnectionState.Connecting -> 0.78f
                        connectionState == AuroraConnectionState.Error -> 0.55f
                        else -> 0.38f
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
                androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = formatElapsed(elapsedSeconds),
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 20.sp,
                        letterSpacing = 1.5.sp
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Server card: opens the real server selector
            val cardShape = RoundedCornerShape(theme.cardRadius)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = theme.horizontalMargin)
                    .clip(cardShape)
                    .background(theme.cardBackground)
                    .border(1.dp, theme.cardBorder, cardShape)
                    .clickable { showServerPicker = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back_24dp),
                    contentDescription = null,
                    tint = theme.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                val cardFlag = rememberFlag(destCode)
                if (cardFlag != null) {
                    Image(
                        bitmap = cardFlag,
                        contentDescription = null,
                        modifier = Modifier
                            .size(36.dp, 20.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(text = "—", color = theme.secondaryText, fontSize = 16.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedRow?.remarks?.takeIf { it.isNotBlank() } ?: "—",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = selectedRow?.typeDescription?.takeIf { it.isNotBlank() } ?: "—",
                            color = theme.secondaryText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                val delayMillis = selectedRow?.testDelayMillis ?: 0L
                val pingText = if (delayMillis > 0L) "$delayMillis ms" else "—"
                androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = pingText,
                        color = theme.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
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
                        Text(
                            text = "↑ " + pick("آپلود", "Upload", rtl),
                            color = theme.warm,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = formatSpeed(uploadMbps),
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(
                            text = "↓ " + pick("دانلود", "Download", rtl),
                            color = theme.accent,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = formatSpeed(downloadMbps),
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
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

        // Pill bottom navigation, clear of the gesture area
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = theme.horizontalMargin, vertical = 10.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xE60E2238))
                .border(1.dp, theme.cardBorder, RoundedCornerShape(30.dp))
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AuroraNavItem(
                iconRes = R.drawable.ic_aurora_home,
                label = pick("خانه", "Home", rtl),
                selected = true,
                theme = theme,
                modifier = Modifier.weight(1f),
                onClick = {}
            )
            AuroraNavItem(
                iconRes = R.drawable.ic_subscriptions_24dp,
                label = pick("کانفیگ‌ها", "Configs", rtl),
                selected = false,
                theme = theme,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(MainDestination.Subscriptions) }
            )
            AuroraNavItem(
                iconRes = R.drawable.ic_routing_24dp,
                label = pick("روش‌ها", "Methods", rtl),
                selected = false,
                theme = theme,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(MainDestination.Routing) }
            )
            AuroraNavItem(
                iconRes = R.drawable.ic_settings_24dp,
                label = pick("تنظیمات", "Settings", rtl),
                selected = false,
                theme = theme,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(MainDestination.Settings) }
            )
        }
    }
}

@Composable
private fun AuroraNavItem(
    iconRes: Int,
    label: String,
    selected: Boolean,
    theme: AuroraTheme,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) theme.accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            tint = if (selected) theme.accent else Color.White.copy(alpha = 0.65f),
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = if (selected) theme.accent else Color.White.copy(alpha = 0.65f),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun AuroraMap(
    theme: AuroraTheme,
    origin: AuroraCountry?,
    dest: AuroraCountry?,
    destFlag: ImageBitmap?,
    animTimeMs: Long,
    reducedMotion: Boolean,
    routeAlpha: Float,
    flagAlpha: Float,
    modifier: Modifier = Modifier
) {
    val mapBitmap = rememberMapBitmap(theme)
    Canvas(modifier = modifier) {
        val scale = size.width / AuroraMapData.REF_WIDTH
        drawImage(
            image = mapBitmap,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
        )
        fun point(country: AuroraCountry): Offset = Offset(
            (190f + 1.18f * country.longitude) * scale,
            (135f - 1.18f * country.latitude) * scale
        )

        var lightT = 0f
        if (origin != null && dest != null) {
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
