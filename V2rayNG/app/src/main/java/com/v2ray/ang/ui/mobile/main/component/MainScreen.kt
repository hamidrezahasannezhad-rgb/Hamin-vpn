package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.runtime.Composable
import com.v2ray.ang.ui.mobile.hamin.HaminHost
import com.v2ray.ang.ui.mobile.hamin.HaminRoot
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.MainViewModel

/**
 * Main screen entry point. HAMIN Phase 1: a five-tab shell (Home, Servers, Subscriptions, Tools, Settings) around the
 * Aurora home; the connection engine, service, profile storage and secondary screens stay unchanged.
 */
@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    host: HaminHost,
) {
    HaminRoot(
        mainViewModel = mainViewModel,
        onAction = onAction,
        onNavigate = onNavigate,
        host = host,
    )
}
