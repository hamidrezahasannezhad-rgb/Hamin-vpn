package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.runtime.Composable
import com.v2ray.ang.ui.mobile.home.aurora.AuroraHomeScreen
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.MainViewModel

/**
 * Home screen entry point. MISSION-03: Theme 1 (Midnight Aurora) replaces the previous list home.
 * The connection engine, service, profile storage and navigation targets stay unchanged.
 */
@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
) {
    AuroraHomeScreen(
        mainViewModel = mainViewModel,
        onAction = onAction,
        onNavigate = onNavigate,
    )
}
