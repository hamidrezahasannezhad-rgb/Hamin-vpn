package com.v2ray.ang.ui.mobile.hamin

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import com.v2ray.ang.hamin.geo.OriginCountry

/**
 * HAMIN: whether any VPN (ours or another app's) carries the active network. The optional "check my IP" request
 * is refused while it does, since its answer would be that VPN's exit rather than the user's own connection.
 */
fun isAnyVpnActive(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
}.getOrDefault(false)

/**
 * HAMIN: ISO country of the cell network the phone is registered on (from the network's MCC), or null when there is
 * none (Wi-Fi only device, airplane mode, no SIM). Read on the device: no request, no permission, and not changed
 * by a VPN or a proxy, so it is the most reliable "where am I" the app has for the map's origin.
 */
fun mobileNetworkCountry(context: Context): String? = runCatching {
    val tm = context.getSystemService(TelephonyManager::class.java) ?: return null
    OriginCountry.fromMobileNetwork(tm.networkCountryIso)
}.getOrNull()
