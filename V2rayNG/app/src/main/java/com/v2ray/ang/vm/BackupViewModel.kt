package com.v2ray.ang.vm

import android.app.Application
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.WebDavManager
import com.v2ray.ang.hamin.v3.backup.BackupCryptoException
import com.v2ray.ang.hamin.v3.backup.EncryptedBackup
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.ZipUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

class BackupViewModel(application: Application) : BaseViewModel(application) {

    private val _webDavConfig = MutableStateFlow(MmkvManager.decodeWebDavConfig())
    val webDavConfig: StateFlow<WebDavConfig?> = _webDavConfig.asStateFlow()

    sealed interface BackupViewModelEvent : ViewModelEvent {
        data class ShareFile(val filePath: String) : BackupViewModelEvent
        object RestoreSuccess : BackupViewModelEvent
    }

    fun saveWebDavConfig(config: WebDavConfig) {
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { MmkvManager.encodeWebDavConfig(config) }
                if (saved) {
                    _webDavConfig.value = config
                    toastSuccess(R.string.toast_success)
                } else {
                    LogUtil.e(AppConfig.TAG, "WebDAV configuration write rejected")
                    toastError(R.string.toast_failure)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to save WebDAV configuration", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun cleanupProfileStorage() {
        if (isLoading.value) return
        launchLoading {
            try {
                val removed = withContext(Dispatchers.IO) {
                    MmkvManager.removeOrphanedServerProfiles()
                }
                if (removed == null) {
                    toastError(R.string.toast_profile_storage_cleanup_skipped)
                } else {
                    toastSuccess(getString(R.string.toast_profile_storage_cleanup, removed))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to clean up profile storage", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun generateBackupFileName(appName: String, encrypted: Boolean = false): String {
        val dateFormatted = SimpleDateFormat(
            "yyyy-MM-dd-HH-mm-ss",
            Locale.US
        ).format(System.currentTimeMillis())
        return "${appName}_${dateFormatted}" + if (encrypted) ENCRYPTED_EXTENSION else ".zip"
    }

    /**
     * Shares a backup. HAMIN: with [password] the file is an encrypted backup (see [EncryptedBackup]); without, the
     * plain PattNG-compatible zip, which leaves out the WebDAV password. [password] is wiped when done.
     */
    fun shareBackup(cacheDir: File, appName: String, password: CharArray? = null) {
        launchFileOperation("share backup", password) {
            val archive = backupConfigurationToCache(cacheDir, appName, forShare = true, password = password) ?: return@launchFileOperation
            try {
                _viewModelEvent.send(BackupViewModelEvent.ShareFile(archive.absolutePath))
            } catch (e: CancellationException) {
                archive.delete()
                throw e
            }
        }
    }

    fun exportBackupToUri(cacheDir: File, appName: String, targetUri: Uri, password: CharArray? = null) {
        if (isLoading.value) {
            password?.fill('\u0000')
            return
        }
        launchLoading {
            withContext(Dispatchers.IO) {
                var cacheFile: File? = null
                try {
                    cacheFile = backupConfigurationToCache(cacheDir, appName, password = password) ?: return@withContext
                    app.contentResolver.openOutputStream(targetUri)?.use { output ->
                        cacheFile.inputStream().use { input ->
                            input.copyTo(output)
                        }
                    } ?: throw IOException("Unable to open output stream for targetUri: $targetUri")

                    toastSuccess(R.string.toast_success)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to copy backup to Uri", e)
                    toastError(R.string.toast_failure)
                } finally {
                    password?.fill('\u0000')
                    cacheFile?.delete()
                }
            }
        }
    }

    fun restoreFromUri(cacheDir: File, uri: Uri) {
        if (isLoading.value) return
        launchLoading {
            withContext(Dispatchers.IO) {
                var tempFile: File? = null
                try {
                    tempFile = File(cacheDir.absolutePath, "${System.currentTimeMillis()}.zip")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { fileOut ->
                            input.copyTo(fileOut)
                        }
                    } ?: throw IOException("Unable to open input stream for Uri: $uri")

                    if (isEncryptedFile(tempFile)) {
                        toastError(R.string.hamin_backup_encrypted_needs_phone)
                        return@withContext
                    }
                    val success = performRestore(cacheDir, tempFile)
                    if (success) {
                        toastSuccess(R.string.toast_success)
                        _viewModelEvent.send(BackupViewModelEvent.RestoreSuccess)
                    } else {
                        toastError(R.string.toast_failure)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Error during file restore from Uri", e)
                    toastError(R.string.toast_failure)
                } finally {
                    tempFile?.delete()
                }
            }
        }
    }

    /** Uploads a backup to WebDAV; with [password] the uploaded file is the encrypted backup. */
    fun backupViaWebDav(cacheDir: File, appName: String, password: CharArray? = null) {
        val config = _webDavConfig.value
        if (config == null || (config.baseUrl.isEmpty())) {
            password?.fill('\u0000')
            toastError(R.string.title_webdav_config_setting_unknown)
            return
        }

        launchFileOperation("upload WebDAV backup", password) {
            val archive = backupConfigurationToCache(cacheDir, appName, password = password) ?: return@launchFileOperation
            try {
                WebDavManager.init(config)
                if (WebDavManager.uploadFile(archive, AppConfig.WEBDAV_BACKUP_FILE_NAME)) {
                    toastSuccess(R.string.toast_success)
                } else {
                    toastError(R.string.toast_failure)
                }
            } finally {
                archive.delete()
            }
        }
    }

    fun restoreViaWebDav(cacheDir: File) {
        val config = _webDavConfig.value
        if (config == null || (config.baseUrl.isEmpty())) {
            toastError(R.string.title_webdav_config_setting_unknown)
            return
        }

        launchFileOperation("download WebDAV backup") {
            val target = File.createTempFile("download_", ".zip", cacheDir)
            try {
                WebDavManager.init(config)
                val ok = WebDavManager.downloadFile(AppConfig.WEBDAV_BACKUP_FILE_NAME, target)
                if (ok && isEncryptedFile(target)) {
                    toastError(R.string.hamin_backup_encrypted_needs_phone)
                    return@launchFileOperation
                }
                if (ok && performRestore(cacheDir, target)) {
                    toastSuccess(R.string.toast_success)
                    _viewModelEvent.send(BackupViewModelEvent.RestoreSuccess)
                } else {
                    toastError(R.string.toast_failure)
                }
            } finally {
                target.delete()
            }
        }
    }

    // ---------- HAMIN: restore preview, confirmation and safety backup ----------

    /** What a backup file holds, read from its MMKV files before anything is restored. */
    data class RestorePreview(
        val zipPath: String,
        val files: List<String>,
        val recognized: Boolean,
        val profiles: Int,
        val subscriptions: Int,
        val hasSettings: Boolean,
    )

    private val _restorePreview = MutableStateFlow<RestorePreview?>(null)
    val restorePreview: StateFlow<RestorePreview?> = _restorePreview.asStateFlow()

    private val _hasSafetyBackup = MutableStateFlow(false)
    val hasSafetyBackup: StateFlow<Boolean> = _hasSafetyBackup.asStateFlow()

    private val safetyDir: File get() = File(app.filesDir, SAFETY_DIR)

    fun refreshSafetyBackupState() {
        _hasSafetyBackup.value = latestSafetyBackup() != null
    }

    private fun latestSafetyBackup(): File? =
        safetyDir.listFiles { f -> f.isFile && f.name.endsWith(".zip") }?.maxByOrNull { it.lastModified() }

    /** Copies the chosen file, reads what it holds, and asks for confirmation (see [restorePreview]). */
    fun previewRestoreFromUri(cacheDir: File, uri: Uri) {
        launchFileOperation("read backup") {
            val zip = File(cacheDir, "restore_preview_${System.currentTimeMillis()}.zip")
            app.contentResolver.openInputStream(uri)?.use { input ->
                zip.outputStream().use { input.copyTo(it) }
            } ?: throw IOException("Unable to open input stream for Uri: $uri")
            showPreview(cacheDir, zip)
        }
    }

    /** Downloads the WebDAV backup, reads what it holds, and asks for confirmation. */
    fun previewRestoreViaWebDav(cacheDir: File) {
        val config = _webDavConfig.value
        if (config == null || config.baseUrl.isEmpty()) {
            toastError(R.string.title_webdav_config_setting_unknown)
            return
        }
        launchFileOperation("download WebDAV backup") {
            val zip = File(cacheDir, "restore_preview_${System.currentTimeMillis()}.zip")
            WebDavManager.init(config)
            if (!WebDavManager.downloadFile(AppConfig.WEBDAV_BACKUP_FILE_NAME, zip)) {
                zip.delete()
                toastError(R.string.toast_failure)
                return@launchFileOperation
            }
            showPreview(cacheDir, zip)
        }
    }

    /** HAMIN: an encrypted backup waiting for its password before it can be read or previewed. */
    data class EncryptedRestore(val path: String, val wrongPassword: Boolean = false)

    private val _encryptedRestore = MutableStateFlow<EncryptedRestore?>(null)
    val encryptedRestore: StateFlow<EncryptedRestore?> = _encryptedRestore.asStateFlow()

    /**
     * Decrypts the pending encrypted backup with [password] (wiped when done) into a plain zip in [cacheDir], then
     * shows the usual preview. A wrong password or a damaged file restores nothing and asks again.
     */
    fun unlockEncryptedRestore(cacheDir: File, password: CharArray) {
        val pending = _encryptedRestore.value
        if (pending == null) {
            password.fill('\u0000')
            return
        }
        launchFileOperation("decrypt backup", password) {
            val encrypted = File(pending.path)
            val plain = try {
                EncryptedBackup.decrypt(encrypted.readBytes(), password)
            } catch (e: BackupCryptoException) {
                _encryptedRestore.value = pending.copy(wrongPassword = true)
                return@launchFileOperation
            }
            val zip = File(cacheDir, "restore_preview_${System.currentTimeMillis()}.zip")
            try {
                zip.writeBytes(plain)
            } finally {
                plain.fill(0)
            }
            encrypted.delete()
            _encryptedRestore.value = null
            showPreview(cacheDir, zip)
        }
    }

    fun cancelEncryptedRestore() {
        _encryptedRestore.value?.let { File(it.path).delete() }
        _encryptedRestore.value = null
    }

    private suspend fun showPreview(cacheDir: File, zip: File) {
        if (isEncryptedFile(zip)) {
            _encryptedRestore.value = EncryptedRestore(zip.absolutePath)
            return
        }
        val preview = inspectBackup(cacheDir, zip)
        if (preview == null) {
            zip.delete()
            toastError(R.string.hamin_backup_not_a_backup)
            return
        }
        _restorePreview.value = preview
    }

    private fun inspectBackup(cacheDir: File, zip: File): RestorePreview? {
        val dir = File(cacheDir, "restore_inspect_${System.nanoTime()}")
        try {
            if (!ZipUtil.unzipToFolder(zip, dir.absolutePath)) return null
            val names = dir.walkTopDown().filter { it.isFile }.map { it.name }.toList()
            val ids = names.filterNot { it.endsWith(".crc") }.toSet()
            val recognized = ids.any { it in KNOWN_MMKV_IDS }
            if (!recognized) return null
            // The MMKV files sit at the archive root (MMKV.backupAllToDirectory); count keys without touching live data.
            val root = names.firstOrNull { it == "PROFILE_FULL_CONFIG" || it == "SUB" }
                ?.let { n -> dir.walkTopDown().first { it.name == n }.parentFile } ?: dir
            fun countKeys(id: String): Int {
                if (!File(root, id).exists()) return 0
                val kv = MMKV.mmkvWithID(id, MMKV.SINGLE_PROCESS_MODE, null, root.absolutePath) ?: return 0
                return try {
                    kv.count().toInt()
                } finally {
                    kv.close()
                }
            }
            return RestorePreview(
                zipPath = zip.absolutePath,
                files = ids.sorted(),
                recognized = true,
                profiles = countKeys("PROFILE_FULL_CONFIG"),
                subscriptions = countKeys("SUB"),
                hasSettings = "SETTING" in ids,
            )
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "HAMIN: failed to inspect backup", e)
            return null
        } finally {
            dir.deleteRecursively()
        }
    }

    fun cancelRestore() {
        _restorePreview.value?.let { File(it.zipPath).delete() }
        _restorePreview.value = null
    }

    /** Restores the previewed file, after a safety backup of the current data. */
    fun confirmRestore(cacheDir: File) {
        val preview = _restorePreview.value ?: return
        _restorePreview.value = null
        launchFileOperation("restore backup") {
            val zip = File(preview.zipPath)
            try {
                if (!makeSafetyBackup(cacheDir)) {
                    toastError(R.string.hamin_backup_safety_failed)
                    return@launchFileOperation
                }
                if (performRestore(cacheDir, zip)) {
                    toastSuccess(R.string.toast_success)
                    _viewModelEvent.send(BackupViewModelEvent.RestoreSuccess)
                } else {
                    toastError(R.string.hamin_backup_restore_failed)
                }
            } finally {
                zip.delete()
                refreshSafetyBackupState()
            }
        }
    }

    /** Puts back the data as it was before the last restore. */
    fun restoreSafetyBackup(cacheDir: File) {
        val backup = latestSafetyBackup() ?: return
        launchFileOperation("undo restore") {
            if (performRestore(cacheDir, backup)) {
                backup.delete()
                toastSuccess(R.string.toast_success)
                _viewModelEvent.send(BackupViewModelEvent.RestoreSuccess)
            } else {
                toastError(R.string.toast_failure)
            }
            refreshSafetyBackupState()
        }
    }

    /** Zips the current MMKV data into the app's private files (the last [SAFETY_KEEP] are kept). */
    private fun makeSafetyBackup(cacheDir: File): Boolean {
        val snapshot = File(cacheDir, "safety_${System.nanoTime()}")
        return try {
            if (MMKV.backupAllToDirectory(snapshot.absolutePath) <= 0) return false
            safetyDir.mkdirs()
            val target = File(safetyDir, "pre_restore_${System.currentTimeMillis()}.zip")
            val ok = ZipUtil.zipFromFolder(snapshot.absolutePath, target.absolutePath)
            if (!ok) target.delete()
            safetyDir.listFiles { f -> f.isFile && f.name.endsWith(".zip") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(SAFETY_KEEP)
                ?.forEach { it.delete() }
            ok
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "HAMIN: safety backup failed", e)
            false
        } finally {
            snapshot.deleteRecursively()
        }
    }

    /** Runs [block] on IO behind the loading state; [secret], when given, is wiped afterwards whatever happens. */
    private fun launchFileOperation(operation: String, secret: CharArray? = null, block: suspend () -> Unit) {
        if (isLoading.value) {
            secret?.fill('\u0000')
            return
        }
        launchLoading {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to $operation", e)
                toastError(R.string.toast_failure)
            } finally {
                secret?.fill('\u0000')
            }
        }
    }

    /**
     * Writes a backup into [cacheDir]: the MMKV snapshot zipped (PattNG / v2rayNG layout), then, with [password],
     * encrypted. A plain backup leaves out the WebDAV password (it stays on this device); an encrypted one keeps it.
     */
    private fun backupConfigurationToCache(
        cacheDir: File,
        appName: String,
        forShare: Boolean = false,
        password: CharArray? = null,
    ): File? {
        val snapshot = File(cacheDir, "backup_${System.nanoTime()}")
        var zip: File? = null
        try {
            if (MMKV.backupAllToDirectory(snapshot.absolutePath) > 0) {
                if (password == null) stripWebDavPassword(snapshot)
                val zipFile = if (forShare && password == null) {
                    File(cacheDir, generateBackupFileName(appName))
                } else {
                    File.createTempFile(appName, ".zip", cacheDir)
                }
                zip = zipFile
                if (ZipUtil.zipFromFolder(snapshot.absolutePath, zipFile.absolutePath)) {
                    if (password == null) {
                        zip = null // handed to the caller, not deleted below
                        return zipFile
                    }
                    val plain = zipFile.readBytes()
                    val blob = try {
                        EncryptedBackup.encrypt(plain, password)
                    } finally {
                        plain.fill(0)
                    }
                    val target = if (forShare) {
                        File(cacheDir, generateBackupFileName(appName, encrypted = true))
                    } else {
                        File.createTempFile(appName, ENCRYPTED_EXTENSION, cacheDir)
                    }
                    target.writeBytes(blob)
                    return target
                }
            }
            toastError(R.string.toast_failure)
            return null
        } finally {
            zip?.delete()
            snapshot.deleteRecursively()
        }
    }

    /** Removes the WebDAV password from the MAIN store of an MMKV snapshot (not from the live data). */
    private fun stripWebDavPassword(snapshotDir: File) {
        try {
            val root = snapshotDir.walkTopDown().firstOrNull { it.isFile && it.name == "MAIN" }?.parentFile ?: return
            val kv = MMKV.mmkvWithID("MAIN", MMKV.SINGLE_PROCESS_MODE, null, root.absolutePath) ?: return
            try {
                val json = kv.decodeString(KEY_WEBDAV_CONFIG) ?: return
                val config = JsonUtil.fromJsonSafe(json, WebDavConfig::class.java) ?: return
                if (config.password.isNullOrEmpty()) return
                kv.encode(KEY_WEBDAV_CONFIG, JsonUtil.toJson(config.copy(password = null)))
                kv.sync()
            } finally {
                kv.close()
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "HAMIN: could not strip the WebDAV password from a plain backup", e)
        }
    }

    private fun isEncryptedFile(file: File): Boolean = try {
        file.inputStream().use { input ->
            val head = ByteArray(EncryptedBackup.HEADER_BYTES + 1)
            var read = 0
            while (read < head.size) {
                val r = input.read(head, read, head.size - read)
                if (r < 0) break
                read += r
            }
            EncryptedBackup.isEncryptedHeader(head, read)
        }
    } catch (e: Exception) {
        false
    }

    private suspend fun performRestore(cacheDir: File, zipFile: File): Boolean =
        withContext(Dispatchers.IO) {
            val backupDir = File(cacheDir, "restore_${System.nanoTime()}")
            try {
                if (!ZipUtil.unzipToFolder(zipFile, backupDir.absolutePath)) {
                    return@withContext false
                }

                // A plain backup carries no WebDAV password: keep this device's one for the same server and user.
                val before = MmkvManager.decodeWebDavConfig()
                if (MMKV.restoreAllFromDirectory(backupDir.absolutePath) <= 0) {
                    return@withContext false
                }
                val restored = MmkvManager.decodeWebDavConfig()
                if (before != null && !before.password.isNullOrEmpty() && restored != null &&
                    restored.password.isNullOrEmpty() && restored.baseUrl == before.baseUrl && restored.username == before.username
                ) {
                    MmkvManager.encodeWebDavConfig(restored.copy(password = before.password))
                }

                _webDavConfig.value = MmkvManager.decodeWebDavConfig()
                SettingsChangeManager.makeSetupGroupTab()
                SettingsChangeManager.makeRestartService()
                true
            } finally {
                backupDir.deleteRecursively()
            }
        }

    companion object {
        private const val SAFETY_DIR = "hamin_safety_backups"
        private const val SAFETY_KEEP = 2
        const val ENCRYPTED_EXTENSION = ".hbk"
        private const val KEY_WEBDAV_CONFIG = "WEBDAV_CONFIG" // MmkvManager's key in MAIN

        /** MMKV ids the app (and PattNG / v2rayNG, which share this storage layout) writes, see MmkvManager. */
        private val KNOWN_MMKV_IDS = setOf("MAIN", "PROFILE_FULL_CONFIG", "SERVER_RAW", "SERVER_AFF", "SUB", "ASSET", "SETTING")
    }
}
