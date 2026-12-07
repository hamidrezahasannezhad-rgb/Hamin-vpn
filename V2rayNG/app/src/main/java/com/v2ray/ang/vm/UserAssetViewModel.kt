package com.v2ray.ang.vm

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.dto.entities.AssetUrlCache
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.extension.concatUrl
import com.v2ray.ang.geo.GeoDataManager
import com.v2ray.ang.geo.GeoDatasetStatus
import com.v2ray.ang.geo.GeoEngine
import com.v2ray.ang.geo.GeoRouting
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class AssetFileMetadata(val length: Long, val lastModified: Long)

internal data class UserAssetUiState(
    val assets: List<AssetUrlCache> = emptyList(),
    val fileMetadata: Map<String, AssetFileMetadata> = emptyMap(),
    val downloadingItem: String? = null
)

/** HAMIN: the runtime geo dataset as the Asset files screen shows it. */
internal data class GeoUiState(
    val status: GeoDatasetStatus? = null,
    val missing: List<String> = emptyList(),
    val recommendation: GeoRouting.Recommendation? = null,
    val autoUpdate: Boolean = false,
    val lastResult: GeoDataManager.LastResult? = null,
)

class UserAssetViewModel(application: Application) : BaseViewModel(application) {
    private val builtInGeoFiles = listOf(AppConfig.GEOSITE_DAT, AppConfig.GEOIP_DAT, AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT)

    private val _uiState = MutableStateFlow(UserAssetUiState())
    internal val uiState: StateFlow<UserAssetUiState> = _uiState.asStateFlow()

    private val _geoFilesSource = MutableStateFlow(loadGeoFilesSource())
    val geoFilesSource: StateFlow<String> = _geoFilesSource.asStateFlow()

    private var reloadJob: Job? = null

    private val _geoState = MutableStateFlow(GeoUiState())
    internal val geoState: StateFlow<GeoUiState> = _geoState.asStateFlow()

    private fun loadGeoFilesSource(): String {
        return MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES) ?: AppConfig.GEO_FILES_SOURCES.first()
    }

    fun setGeoFilesSource(source: String, extDir: File) {
        MmkvManager.encodeSettings(AppConfig.PREF_GEO_FILES_SOURCES, source)
        _geoFilesSource.value = source
        reload(source, extDir)
    }

    fun reload(extDir: File): Job {
        return reload(_geoFilesSource.value, extDir)
    }

    fun reload(geoFilesSource: String, extDir: File): Job {
        reloadJob?.cancel()
        return viewModelScope.launch(Dispatchers.IO) {
            val snapshot = buildAssetList(MmkvManager.decodeAssetUrls(), geoFilesSource)
            val files = extDir.listFiles().orEmpty().associateBy { it.name }
            val metadata = snapshot.mapNotNull { asset ->
                files[asset.assetUrl.remarks]?.let { file ->
                    asset.guid to AssetFileMetadata(file.length(), file.lastModified())
                }
            }.toMap()
            ensureActive()
            _uiState.value = UserAssetUiState(snapshot, metadata)
            refreshGeoState(extDir, geoFilesSource)
        }.also { reloadJob = it }
    }

    fun initAssets(extDir: File) {
        viewModelScope.launch(Dispatchers.Default) {
            SettingsManager.initAssets(app, app.assets)
            reload(_geoFilesSource.value, extDir)
        }
    }

    fun removeAsset(guid: String, name: String, extDir: File) {
        viewModelScope.launch(Dispatchers.IO) {
            extDir.listFiles()?.find { it.name == name }?.delete()
            MmkvManager.removeAssetUrl(guid)
            initAssets(extDir)
        }
    }

    fun downloadGeoFilesAndRefresh(extDir: File) {
        toast(R.string.msg_downloading_content)
        launchLoading {
            val currentSource = _geoFilesSource.value
            reload(currentSource, extDir).join()

            val proxyUsername = SettingsManager.getSocksUsername()
            val proxyPassword = SettingsManager.getSocksPassword()
            val httpPort = SettingsManager.getHttpPort()

            val result = withContext(Dispatchers.IO) {
                downloadGeoFiles(extDir, httpPort, proxyUsername, proxyPassword)
            }

            if (result.successCount > 0) {
                toast(
                    getQuantityString(
                        R.plurals.title_update_asset_count,
                        result.successCount,
                        result.successCount
                    )
                )
            } else {
                toastError(R.string.toast_failure)
            }
            // HAMIN: a failed verified geo update is always shown, even when other assets downloaded.
            result.geoDatasetError?.let { toastError(it) }

            reload(currentSource, extDir).join()
        }
    }

    /** HAMIN: status of the active dataset, the routing check and the source suggestion (never applied by itself). */
    private fun refreshGeoState(extDir: File, geoFilesSource: String) {
        val state = runCatching {
            val store = GeoDataManager.store(extDir)
            val required = GeoDataManager.requiredRouting()
            val codes = store.activeCodes()
            GeoUiState(
                status = store.status(),
                missing = codes?.let { GeoRouting.missing(required, it.first, it.second) } ?: required.all(),
                recommendation = GeoRouting.recommend(required, GeoEngine.XRAY, geoFilesSource),
                autoUpdate = GeoDataManager.isAutoUpdate(),
                lastResult = GeoDataManager.lastResult(),
            )
        }.getOrElse { GeoUiState(lastResult = GeoDataManager.LastResult(System.currentTimeMillis(), false, it.message ?: "status unavailable")) }
        _geoState.value = state
    }

    /** HAMIN: verified update of geoip.dat/geosite.dat from the selected source (the same as the download button does). */
    fun updateGeoDataset(extDir: File) {
        toast(R.string.msg_downloading_content)
        launchLoading {
            val r = withContext(Dispatchers.IO) { GeoDataManager.update(extDir) }
            if (r.ok) toastSuccess(r.message) else toastError(r.message)
            reload(_geoFilesSource.value, extDir).join()
        }
    }

    /** HAMIN: swaps the backup and the active dataset. */
    fun rollbackGeoDataset(extDir: File) {
        launchLoading {
            val r = withContext(Dispatchers.IO) { GeoDataManager.rollback(extDir) }
            if (r.ok) toastSuccess(r.message) else toastError(r.message)
            reload(_geoFilesSource.value, extDir).join()
        }
    }

    fun setGeoAutoUpdate(enabled: Boolean, extDir: File) {
        GeoDataManager.setAutoUpdate(app, enabled)
        reload(_geoFilesSource.value, extDir)
    }

    internal fun buildAssetList(
        decodedAssets: List<AssetUrlCache>?,
        geoFilesSource: String
    ): List<AssetUrlCache> {
        val savedAssets = decodedAssets ?: emptyList()
        val builtInItems = builtInGeoFiles
            .filter { geoFile -> savedAssets.none { it.assetUrl.remarks == geoFile } }
            .map {
                AssetUrlCache(
                    // Built-in rows have no persisted GUID; keep their UI identity across reloads.
                    "builtin:$it",
                    AssetUrlItem(
                        it,
                        String.format(AppConfig.GITHUB_DOWNLOAD_URL, geoFilesSource).concatUrl(it),
                        locked = true
                    )
                )
            }
        // Force update URL for geoip-only-cn-private.dat
        return (builtInItems + psiphonServerList(savedAssets) + savedAssets).map { cache ->
            if (cache.assetUrl.remarks == AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT) {
                cache.copy(
                    assetUrl = cache.assetUrl.copy(
                        url = AppConfig.GEOIP_ONLY_CN_PRIVATE_URL
                    )
                )
            } else {
                cache
            }
        }
    }

    /** Psiphon's server list beside the geo files: built in with the address its client downloads it from, replaceable like them. */
    private fun psiphonServerList(savedAssets: List<AssetUrlCache>): List<AssetUrlCache> =
        if (savedAssets.any { it.assetUrl.remarks == AppConfig.PSIPHON_SERVERS_DAT }) {
            emptyList()
        } else {
            listOf(
                AssetUrlCache(
                    "builtin:${AppConfig.PSIPHON_SERVERS_DAT}",
                    AssetUrlItem(AppConfig.PSIPHON_SERVERS_DAT, AppConfig.PSIPHON_SERVERS_URL, locked = true)
                )
            )
        }

    suspend fun downloadGeoFiles(
        extDir: File,
        httpPort: Int,
        proxyUsername: String? = null,
        proxyPassword: String? = null,
        onProgress: (suspend (String) -> Unit)? = null
    ): GeoDownloadResult {
        val snapshot = uiState.value.assets
        var successCount = 0
        val failures = mutableListOf<String>()
        // HAMIN: the built-in geoip.dat/geosite.dat rows are one dataset: updated once, verified, with backup.
        var verified: GeoDataManager.GeoResult? = null

        try {
            snapshot.forEach { cache ->
                val item = cache.assetUrl
                _uiState.value = _uiState.value.copy(downloadingItem = item.remarks)
                onProgress?.invoke(item.remarks)
                val portsToTry = if (httpPort == 0) listOf(0) else listOf(httpPort, 0)
                val done = if (cache.guid in verifiedDatasetRows) {
                    (verified ?: GeoDataManager.update(extDir).also { verified = it }).ok
                } else {
                    portsToTry.any { tryDownload(item, extDir, it, proxyUsername, proxyPassword) }
                }
                if (done) {
                    successCount++
                } else {
                    failures.add(item.remarks)
                }
            }
        } finally {
            _uiState.value = _uiState.value.copy(downloadingItem = null)
        }

        return GeoDownloadResult(successCount, failures.size, failures, verified?.takeIf { !it.ok }?.message)
    }

    /** HAMIN: rows that [GeoDataManager] updates; a user's own asset with the same name keeps the plain download. */
    private val verifiedDatasetRows = setOf("builtin:${AppConfig.GEOIP_DAT}", "builtin:${AppConfig.GEOSITE_DAT}")

    private fun tryDownload(
        item: AssetUrlItem,
        extDir: File,
        httpPort: Int,
        proxyUsername: String? = null,
        proxyPassword: String? = null
    ): Boolean {
        val targetTemp = File(extDir, item.remarks + "_temp")
        val target = File(extDir, item.remarks)
        try {
            if (
                HttpUtil.downloadToFile(
                    UrlContentRequest(
                        url = item.url,
                        timeout = 15000,
                        httpPort = httpPort,
                        proxyUsername = proxyUsername,
                        proxyPassword = proxyPassword
                    ),
                    targetTemp
                )
            ) {
                if (!replaceAssetFile(targetTemp, target)) {
                    LogUtil.e(AppConfig.TAG, "Failed to replace geo file: ${item.remarks}")
                    return false
                }
                return true
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to download geo file: ${item.remarks}", e)
        }
        return false
    }

    internal fun replaceAssetFile(temp: File, target: File): Boolean {
        if (!temp.renameTo(target)) {
            temp.delete()
            return false
        }
        return true
    }

    data class GeoDownloadResult(
        val successCount: Int,
        val failureCount: Int,
        val failedAssets: List<String>,
        /** HAMIN: why the verified geoip.dat/geosite.dat update failed, if it did. */
        val geoDatasetError: String? = null,
    )
}
