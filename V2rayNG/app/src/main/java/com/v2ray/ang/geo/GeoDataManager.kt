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

    data class GeoResult(val ok: Boolean, val message: String)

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

    fun lastResult(): String? = MmkvManager.decodeSettingsString(PREF_LAST_RESULT)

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
            val store = store(dir)
            val active = store.status().meta
            if (active != null && active.repo == repo && active.tag == release.tag) {
                GeoResult(true, "$repo ${release.tag} is already active")
            } else {
                val staged = store.stage(release, { url, file -> ports.any { HttpUtil.downloadToFile(UrlContentRequest(url, 60000, it, user, pass), file) } }, text)
                val required = requiredRouting()
                val missingNew = GeoRouting.missing(required, staged.ipCodes, staged.siteCodes)
                val missingActive = store.activeCodes()?.let { GeoRouting.missing(required, it.first, it.second) }
                val lost = GeoRouting.regressions(missingNew, missingActive)
                if (lost.isNotEmpty()) {
                    store.stagingDir.deleteRecursively()
                    throw GeoUpdateException("routing", "not activated: routing rules need ${lost.joinToString()}")
                }
                val meta = store.activate(staged)
                GeoResult(true, "activated $repo ${meta.tag}" + if (missingNew.isEmpty()) "" else "; still missing ${missingNew.joinToString()}")
            }
        } catch (e: GeoUpdateException) {
            GeoResult(false, "${e.stage}: ${e.message}")
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Geo update failed", e)
            GeoResult(false, "error: ${e.message}")
        }
        MmkvManager.encodeSettings(PREF_LAST_RESULT, "${System.currentTimeMillis()} ${result.message}")
        return result
    }

    fun rollback(dir: File): GeoResult {
        val result = try {
            val meta = store(dir).rollback()
            GeoResult(true, "rolled back to " + (meta?.let { "${it.repo} ${it.tag}" } ?: "the bundled dataset"))
        } catch (e: GeoUpdateException) {
            GeoResult(false, "${e.stage}: ${e.message}")
        }
        MmkvManager.encodeSettings(PREF_LAST_RESULT, "${System.currentTimeMillis()} ${result.message}")
        return result
    }

    internal fun parseRelease(repo: String, json: String?): GeoReleaseInfo {
        if (json.isNullOrBlank()) throw GeoUpdateException("release", "cannot read the latest release of $repo")
        val r = JsonUtil.fromJsonSafe(json, ApiRelease::class.java) ?: throw GeoUpdateException("release", "bad release data")
        val tag = r.tagName ?: throw GeoUpdateException("release", "release without tag")
        val assets = r.assets.orEmpty().mapNotNull { a ->
            val name = a.name ?: return@mapNotNull null
            val url = a.url ?: return@mapNotNull null
            if (!url.startsWith("https://github.com/$repo/releases/download/")) return@mapNotNull null
            GeoReleaseAsset(name, url, a.size, a.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
        }
        return GeoReleaseInfo(repo, tag, r.publishedAt.orEmpty(), assets)
    }
}

/** HAMIN: weekly automatic update; it only updates the selected source and keeps the active files on any failure. */
class GeoUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): androidx.work.ListenableWorker.Result {
        if (GeoDataManager.isAutoUpdate()) {
            val r = GeoDataManager.update(GeoDataManager.assetDir(applicationContext))
            LogUtil.i(AppConfig.TAG, "Geo auto update: ${r.message}")
        }
        return androidx.work.ListenableWorker.Result.success()
    }
}
