package com.v2ray.ang.geo

import com.v2ray.ang.dto.entities.RulesetItem

/** HAMIN: routing rules against geo categories, and a source recommendation that never switches anything. */
object GeoRouting {

    /** Category codes the enabled rules need: [ip] from geoip.dat, [site] from geosite.dat (lower case, no prefix). */
    data class Required(val ip: Set<String>, val site: Set<String>) {
        fun isEmpty() = ip.isEmpty() && site.isEmpty()
        fun all(): List<String> = ip.sorted().map { "geoip:$it" } + site.sorted().map { "geosite:$it" }
    }

    /**
     * Reads the geoip:/geosite: entries of the enabled [rules]. "ext:" files are user files and not part of the dataset,
     * so they are skipped. A leading "!" (negated geoip) and a geosite "@attribute" are not part of the category code.
     */
    fun requiredCodes(rules: List<RulesetItem>): Required {
        val ip = sortedSetOf<String>()
        val site = sortedSetOf<String>()
        rules.filter { it.enabled }.forEach { rule ->
            (rule.ip.orEmpty() + rule.domain.orEmpty()).forEach { raw ->
                val v = raw.trim().removePrefix("!").lowercase()
                when {
                    v.startsWith("geoip:") -> v.removePrefix("geoip:").removePrefix("!").takeIf { it.isNotEmpty() }?.let(ip::add)
                    v.startsWith("geosite:") -> v.removePrefix("geosite:").substringBefore('@').takeIf { it.isNotEmpty() }?.let(site::add)
                }
            }
        }
        return Required(ip, site)
    }

    /** The required categories ("geoip:x" / "geosite:y") that the given dataset does not contain. */
    fun missing(required: Required, ipCodes: Set<String>, siteCodes: Set<String>): List<String> =
        required.ip.filterNot { it in ipCodes }.sorted().map { "geoip:$it" } +
            required.site.filterNot { it in siteCodes }.sorted().map { "geosite:$it" }

    /**
     * A new dataset may be activated only if it is missing no category that the active dataset has: it may not make the
     * routing worse. Returns the categories it would lose (empty = allowed).
     */
    fun regressions(missingNew: List<String>, missingActive: List<String>?): List<String> =
        if (missingActive == null) missingNew else missingNew.filterNot { it in missingActive }

    data class Recommendation(val repo: String?, val reason: String)

    private val regionHints = mapOf(
        "ir" to setOf("geoip:ir", "geosite:ir", "geosite:category-ir", "geoip:arvancloud", "geoip:derakcloud", "geoip:iranserver", "geoip:parspack"),
        "ru" to setOf("geoip:ru", "geosite:category-ru", "geosite:ru-blocked", "geosite:ru-available-only-inside"),
        "cn" to setOf("geoip:cn", "geosite:cn", "geosite:gfw", "geosite:greatfire", "geosite:geolocation-!cn", "geosite:geolocation-cn"),
    )

    /**
     * Suggests a source for the [required] categories and [engine]. It is only a suggestion: the caller shows it and the
     * user decides; nothing here changes the selected source. Keeps [current] when it fits.
     */
    fun recommend(required: Required, engine: GeoEngine, current: String?): Recommendation {
        if (engine == GeoEngine.SING_BOX) {
            return Recommendation(null, "sing-box is not an engine in this app; these .dat files are Xray-only")
        }
        val needed = required.all().toSet()
        val fits = GeoProviders.ALL.filter { p -> p.xrayDat && p.knownMissing.none { it in needed } }
        val score = { p: GeoProvider -> regionHints[p.region].orEmpty().count { it in needed } }
        val currentFit = fits.firstOrNull { it.repo == current }
        val best = fits.maxByOrNull(score)
        return when {
            best == null -> Recommendation(null, "no audited source has every required category")
            currentFit != null && score(currentFit) >= score(best) -> Recommendation(currentFit.repo, "current source covers the routing rules")
            else -> Recommendation(best.repo, "best match for the routing rules (${best.region})")
        }
    }
}
