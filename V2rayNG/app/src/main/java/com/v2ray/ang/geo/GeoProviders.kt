package com.v2ray.ang.geo

/** HAMIN: routing engines a geo dataset can be meant for. Only [XRAY] runs in this app. */
enum class GeoEngine { XRAY, SING_BOX }

/**
 * HAMIN: one geo data source, as audited on 2026-12-07 (see docs/hamin/GEO_DATA_MANAGER.md).
 *
 * [xrayDat]: the release ships geoip.dat and geosite.dat in Xray's protobuf format (GeoIPList / GeoSiteList), checked by
 * loading every routing category the app's presets use through the patched Xray core's own loader.
 * [singBoxRuleSet]: the release also ships a sing-box rule-set bundle. Informational only: this app has no sing-box
 * engine and never downloads or reads it.
 * [knownMissing]: categories used by the app's routing presets that the audited release did not contain. Only a hint
 * for [GeoRouting.recommend]; the real check runs on the downloaded files before they are activated.
 */
data class GeoProvider(
    val repo: String,
    val region: String,
    val xrayDat: Boolean,
    val singBoxRuleSet: Boolean,
    val knownMissing: Set<String> = emptySet(),
)

object GeoProviders {
    /** The two files a dataset is made of; both come from the same release and are activated together. */
    val DATASET_FILES = listOf("geoip.dat", "geosite.dat")

    val ALL = listOf(
        GeoProvider("FDeghy/Iran-v2ray-rules", "ir", xrayDat = true, singBoxRuleSet = false, knownMissing = setOf("geosite:gfw")),
        GeoProvider("Chocolate4U/Iran-v2ray-rules", "ir", xrayDat = true, singBoxRuleSet = false, knownMissing = setOf("geosite:gfw")),
        GeoProvider("Loyalsoldier/v2ray-rules-dat", "cn", xrayDat = true, singBoxRuleSet = false),
        GeoProvider("runetfreedom/russia-v2ray-rules-dat", "ru", xrayDat = true, singBoxRuleSet = true),
    )

    fun byRepo(repo: String?): GeoProvider? = ALL.firstOrNull { it.repo == repo }

    /** True if the app can use [repo]'s dataset with [engine]. */
    fun supports(repo: String?, engine: GeoEngine): Boolean {
        val p = byRepo(repo) ?: return false
        return when (engine) {
            GeoEngine.XRAY -> p.xrayDat
            GeoEngine.SING_BOX -> false // no sing-box engine in this app
        }
    }
}
