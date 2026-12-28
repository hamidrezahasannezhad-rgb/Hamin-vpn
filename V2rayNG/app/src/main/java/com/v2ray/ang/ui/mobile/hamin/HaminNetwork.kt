package com.v2ray.ang.ui.mobile.hamin

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * HAMIN: whether any VPN (ours or another app's) carries the active network. Used to warn before the optional
 * "check my IP" request, whose answer would then be that VPN's exit rather than the user's own connection.
 */
fun isAnyVpnActive(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
}.getOrDefault(false)
