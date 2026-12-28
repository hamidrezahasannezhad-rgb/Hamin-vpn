package com.v2ray.ang.vm

import android.app.Application
import android.content.Context
import android.os.Build
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.ui.mobile.hamin.HaminBuildInfo
import com.v2ray.ang.util.Utils

/** HAMIN About page data: real values from the package and the native library; nothing invented. */
class AboutViewModel(application: Application) : BaseViewModel(application) {

    val versionName: String = BuildConfig.VERSION_NAME

    /** The installed package's version code (the published 4_000_000-based code), read from the package manager. */
    val versionCode: String by lazy {
        runCatching {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toString()
            else @Suppress("DEPRECATION") info.versionCode.toString()
        }.getOrDefault(BuildConfig.VERSION_CODE.toString())
    }

    val buildNumber: String = BuildConfig.HAMIN_BUILD_NUMBER + " · " + BuildConfig.DISTRIBUTION

    val appIdText: String = BuildConfig.APPLICATION_ID

    /** Core name to version; the Xray/libv2ray versions come from the loaded native library at run time. */
    val coreVersions: List<Pair<String, String>> by lazy {
        val lib = HaminBuildInfo.parseLibVersion(CoreNativeManager.getLibVersion())
        listOf(
            "Xray core" to (lib.xray?.let { "v$it" } ?: "—"),
            "libv2ray" to (lib.lib?.let { "v$it" } ?: "—"),
            "Aether core" to HaminBuildInfo.AETHER_VERSION,
            "hev-socks5-tunnel" to HaminBuildInfo.HEV_VERSION,
            "Psiphon" to HaminBuildInfo.PSIPHON_VERSION,
            "Tor lyrebird" to HaminBuildInfo.LYREBIRD_VERSION,
            "Base" to HaminBuildInfo.UPSTREAM_BASE,
        )
    }

    /** One-line version for the TV About screen, without the patched fork's vendor prefix. */
    val versionText: String by lazy {
        val lib = HaminBuildInfo.parseLibVersion(CoreNativeManager.getLibVersion())
        "v${BuildConfig.VERSION_NAME}" + (lib.xray?.let { " (Xray core v$it)" } ?: "")
    }

    // The TV UI (out of HAMIN phone scope) still offers these rows; kept so it compiles and behaves as before.
    fun openSourceCodeUrl(context: Context) {
        Utils.openUri(context, AppConfig.APP_URL)
    }

    fun openIssuesUrl(context: Context) {
        Utils.openUri(context, AppConfig.APP_ISSUES_URL)
    }

    fun openAetherCoreUrl(context: Context) {
        Utils.openUri(context, AppConfig.AETHER_URL)
    }
}
