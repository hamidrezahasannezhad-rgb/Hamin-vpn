package com.v2ray.ang.hamin.geo

import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.Utils
import java.io.File

/**
 * HAMIN: the app-wide [GeoIpCountry], reading the geoip.dat the core uses: the copy in the user asset folder (which
 * the geo data updater may have refreshed) when present, else the one packaged in the APK. Nothing is downloaded.
 */
object HaminGeoIp {
    val instance: GeoIpCountry by lazy {
        GeoIpCountry {
            val context = runCatching { AngApplication.application }.getOrNull() ?: return@GeoIpCountry null
            val user = File(Utils.userAssetPath(context), AppConfig.GEOIP_DAT)
            if (user.isFile && user.length() > 0L) user.inputStream()
            else runCatching { context.assets.open(AppConfig.GEOIP_DAT) }.getOrNull()
        }
    }

    fun countryOf(address: String?): String? = runCatching { instance.countryOf(address) }.getOrNull()
}
