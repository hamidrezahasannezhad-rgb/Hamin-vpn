package com.v2ray.ang.ui.mobile.hamin

/**
 * HAMIN: version facts shown on the About page.
 *
 * The Xray core and libv2ray versions are read at run time from the native library (see [parseLibVersion]); the
 * vendor prefix of the patched fork ("patterniha/") is not shown in the UI, its attribution is in the licenses screen.
 * The other cores are built in CI from the pins in ci/pins.env and the submodules; their versions below were read
 * from the native libraries of the Aurora APK built from these same pins (CI run 52288546936, see PROJECT_STATUS.md)
 * and must be updated together with those pins.
 */
object HaminBuildInfo {
    /** PattNG / v2rayNG base this HAMIN build is derived from. */
    const val UPSTREAM_BASE = "PattNG 2.4.7-P85 (v2rayNG lineage)"
    const val AETHER_VERSION = "2.5.4"
    const val HEV_VERSION = "2.5"
    const val PSIPHON_VERSION = "tunnel-core 2026-08-28 (83aa73b9b982)"
    const val LYREBIRD_VERSION = "2026-03-12 (fc105a03c0e0)"

    data class LibVersions(val xray: String?, val lib: String?)

    /** Parses "Lib v42, patterniha/Xray-core v26.x.y" (or the upstream "Xray-core v…" form). */
    fun parseLibVersion(raw: String?): LibVersions {
        if (raw.isNullOrBlank()) return LibVersions(null, null)
        val xray = Regex("Xray-core\\s+v?([0-9A-Za-z.+\\-]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
        val lib = Regex("Lib\\s+v?([0-9A-Za-z.+\\-]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.trimEnd(',')
        return LibVersions(xray, lib)
    }
}
