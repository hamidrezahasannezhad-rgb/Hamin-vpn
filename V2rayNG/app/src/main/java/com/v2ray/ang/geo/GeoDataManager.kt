package com.v2ray.ang.geo

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import com.google.gson.annotations.SerializedName
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * HAMIN: verified runtime updates of geoip.dat/geosite.dat for the source picked on the Asset files screen
 * (AppConfig.PREF_GEO_FILES_SOURCES, unchanged). Downloads go through [HttpUtil] like the screen's own downloads,
 * first through the local HTTP proxy port and then directly.
 */
object GeoDataManager {
    private const val PREF_AUTO_UPDATE = "pref_hamin_geo_auto_update"
    private const val PREF_LAST_RESULT = "pref_hamin_geo_last_result"
    private const val WORK_NAME = "hamin_geo_auto_update"
    private const val API_LATEST = "https://api.github.com/repos/%s/releases/latest"

    /** [ok] is true only when the requested dataset is active and verified (a backup warning may still be in [message]). */
    data class GeoResult(val ok: Boolean, val message: String)

    /** Last result as stored: when, whether it succeeded, and its message. */
    data class LastResult(val at: Long, val ok: Boolean, val message: String)

    private data class ApiRelease(
        @SerializedName("tag_name") val tagName: String? = null,
        @SerializedName("published_at") val publishedAt: String? = null,
        @SerializedName("assets") val assets: List<ApiAsset>? = null,
    )

    private data class ApiAsset(
        @SerializedName("name") val name: String? = null,
        @SerializedName("browser_download_url") val url: String? = null,
        @SerializedName("size") val size: Long = 0,
        @SerializedName("digest") val digest: String? = null,
    )

    fun assetDir(context: Context): File = File(Utils.userAssetPath(context))

    /** The store for [dir]; refuses an unresolved folder so nothing is ever written relative to the root. */
    fun store(dir: File): GeoDatasetStore {
        if (dir.path.isEmpty() || !dir.isAbsolute || !dir.isDirectory) throw GeoUpdateException("storage", "asset folder unavailable")
        return GeoDatasetStore(dir)
    }

    fun selectedRepo(): String =
        MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES) ?: AppConfig.GEO_FILES_SOURCES.first()

    fun requiredRouting(): GeoRouting.Required = GeoRouting.requiredCodes(MmkvManager.decodeRoutingRulesets().orEmpty())

    fun lastResult(): LastResult? = MmkvManager.decodeSettingsString(PREF_LAST_RESULT)?.let(::parseLastResult)

    internal fun formatLastResult(at: Long, r: GeoResult) = "$at ${if (r.ok) "OK" else "FAILED"} ${r.message}"

    internal fun parseLastResult(v: String): LastResult? {
        val parts = v.split(' ', limit = 3)
        if (parts.size < 3 || parts[1] !in setOf("OK", "FAILED")) return null
        return LastResult(parts[0].toLongOrNull() ?: return null, parts[1] == "OK", parts[2])
    }

    private fun record(r: GeoResult): GeoResult {
        MmkvManager.encodeSettings(PREF_LAST_RESULT, formatLastResult(System.currentTimeMillis(), r))
        return r
    }

    fun isAutoUpdate(): Boolean = MmkvManager.decodeSettingsBool(PREF_AUTO_UPDATE, false)

    /** Turns the weekly automatic update on or off. Off by default; the worker never changes the selected source. */
    fun setAutoUpdate(context: Context, enabled: Boolean) {
        MmkvManager.encodeSettings(PREF_AUTO_UPDATE, enabled)
        val rw = RemoteWorkManager.getInstance(context)
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<GeoUpdateWorker>(7, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .build()
            rw.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            rw.cancelUniqueWork(WORK_NAME)
        }
    }

    /** Fetches, verifies and activates the latest release of the selected source. Blocking; call off the main thread. */
    fun update(dir: File): GeoResult {
        val repo = selectedRepo()
        val result = try {
            if (!GeoProviders.supports(repo, GeoEngine.XRAY)) throw GeoUpdateException("source", "$repo is not an audited Xray source")
            val ports = SettingsManager.getHttpPort().let { if (it == 0) listOf(0) else listOf(it, 0) }
            val user = SettingsManager.getSocksUsername()
            val pass = SettingsManager.getSocksPassword()
            val text: (String) -> String? = { url -> ports.firstNotNullOfOrNull { HttpUtil.getUrlContent(UrlContentRequest(url, 15000, it, user, pass)) } }
            val release = parseRelease(repo, text(String.format(API_LATEST, repo)))
            val download: (String, File) -> Boolean = { url, file -> ports.any { HttpUtil.downloadToFile(UrlContentRequest(url, 60000, it, user, pass), file) } }
            store(dir).applyRelease(release, requiredRouting(), download, text).let { GeoResult(it.ok, it.message) }
        } catch (e: GeoUpdateException) {
            GeoResult(false, "${e.stage}: ${e.message}")
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Geo update failed", e)
            GeoResult(false, "error: ${e.message}")
        }
        return record(result)
    }

    fun rollback(dir: File): GeoResult {
        val result = try {
            store(dir).applyRollback().let { GeoResult(it.ok, it.message) }
        } catch (e: GeoUpdateException) {
            GeoResult(false, "${e.stage}: ${e.message}")
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Geo rollback failed", e)
            GeoResult(false, "error: ${e.message}")
        }
        return record(result)
    }

    internal fun parseRelease(repo: String, json: String?): GeoReleaseInfo {
        if (json.isNullOrBlank()) throw GeoUpdateException("release", "cannot read the latest release of $repo")
        val r = JsonUtil.fromJsonSafe(json, ApiRelease::class.java) ?: throw GeoUpdateException("release", "bad release data")
        val tag = r.tagName ?: throw GeoUpdateException("release", "release without tag")
        val assets = r.assets.orEmpty().mapNotNull { a ->
            val name = a.name ?: return@mapNotNull null
            val url = a.url ?: return@mapNotNull null
            if (!url.startsWith("https://github.com/$repo/releases/download/")) {
                // A dataset file or its .sha256sum elsewhere is refused, never silently dropped (that would skip the sidecar check).
                if (name in GeoProviders.DATASET_FILES || name.removeSuffix(".sha256sum") in GeoProviders.DATASET_FILES) {
                    throw GeoUpdateException("release", "$name is not served from the $repo release")
                }
                return@mapNotNull null
            }
            GeoReleaseAsset(name, url, a.size, a.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
        }
        return GeoReleaseInfo(repo, tag, r.publishedAt.orEmpty(), assets)
    }
}

/** HAMIN: weekly automatic update; it only updates the selected source and keeps the active files on any failure. */
class GeoUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): androidx.work.ListenableWorker.Result {
        if (GeoDataManager.isAutoUpdate()) {
            // The result (success or failure) is recorded by update() and shown on the Asset files screen.
            // A failure is not retried with backoff: the active files are untouched and the next weekly run tries again.
            val r = GeoDataManager.update(GeoDataManager.assetDir(applicationContext))
            if (r.ok) LogUtil.i(AppConfig.TAG, "Geo auto update: ${r.message}") else LogUtil.w(AppConfig.TAG, "Geo auto update failed: ${r.message}")
        }
        return androidx.work.ListenableWorker.Result.success()
    }
}
