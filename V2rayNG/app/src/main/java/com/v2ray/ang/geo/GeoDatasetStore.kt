package com.v2ray.ang.geo

import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import java.security.MessageDigest
import java.util.Properties

/** HAMIN: one release asset as the GitHub release API lists it. [sha256] comes from its "digest" field, if any. */
data class GeoReleaseAsset(val name: String, val url: String, val size: Long, val sha256: String?)

data class GeoReleaseInfo(val repo: String, val tag: String, val publishedAt: String, val assets: List<GeoReleaseAsset>)

/** HAMIN: what is active, written only after a verified activation. Files with no record are the build's bundled copy. */
data class GeoDatasetMeta(
    val repo: String,
    val tag: String,
    val publishedAt: String,
    val activatedAt: Long,
    val sha256: Map<String, String>,
    val size: Map<String, Long>,
)

enum class GeoFileState { VERIFIED, MODIFIED, MISSING, BUNDLED }

data class GeoFileStatus(val name: String, val state: GeoFileState, val size: Long)

data class GeoDatasetStatus(val meta: GeoDatasetMeta?, val files: List<GeoFileStatus>, val hasBackup: Boolean, val backupMeta: GeoDatasetMeta?)

/** A downloaded and verified dataset waiting in staging; [ipCodes]/[siteCodes] are its categories. */
data class GeoStaged(val release: GeoReleaseInfo, val sha256: Map<String, String>, val size: Map<String, Long>, val ipCodes: Set<String>, val siteCodes: Set<String>)

class GeoUpdateException(val stage: String, message: String) : Exception(message)

/** What an update or rollback did; [ok] is true only when the requested files are active and verified. */
data class GeoUpdateOutcome(val ok: Boolean, val message: String)

/** Result of an activation or rollback; [backupWarning] is set when the new files are active but the replaced ones could not be stored as the backup. */
data class GeoActivated(val meta: GeoDatasetMeta?, val backupWarning: String?)

/**
 * HAMIN: runtime geo dataset in the app's asset folder (where Xray reads geoip.dat/geosite.dat).
 *
 * Downloads go to [stagingDir] inside the same folder, are checked (size, sha256 from the release, Xray format) and only
 * then moved over the active files. The files they replace are kept in [backupDir] for one-step rollback. The build-time
 * snapshot (ci/geo, copied into the APK) is never written here by this class; it is only what the folder holds before
 * the first runtime update, shown as [GeoFileState.BUNDLED].
 */
class GeoDatasetStore(
    private val activeDir: File,
    /** File rename; replaceable in tests to simulate failures. */
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
) {
    val stagingDir = File(activeDir, ".geo_staging")
    val backupDir = File(activeDir, ".geo_backup")
    /** Files replaced by the last activation until they become the backup; kept on disk if that step fails. */
    val swapDir = File(activeDir, ".geo_swap")
    private val oldBackupDir = File(activeDir, ".geo_backup_old")
    private val lockFile = File(activeDir, ".geo_lock")
    private val metaName = "geo_dataset.properties"
    private val files = GeoProviders.DATASET_FILES

    /**
     * Downloads both dataset files of [release] into staging and verifies them. [download] writes a URL to a file and
     * returns false on failure; [fetchText] returns a small text asset (the ".sha256sum" files) or null.
     */
    fun stage(release: GeoReleaseInfo, download: (String, File) -> Boolean, fetchText: (String) -> String?): GeoStaged {
        stagingDir.deleteRecursively()
        if (!stagingDir.mkdirs()) throw GeoUpdateException("staging", "cannot create staging folder")
        val shas = mutableMapOf<String, String>()
        val sizes = mutableMapOf<String, Long>()
        try {
            for (name in files) {
                val asset = release.assets.firstOrNull { it.name == name }
                    ?: throw GeoUpdateException("release", "${release.repo} ${release.tag} has no $name")
                val expected = expectedSha256(release, asset, fetchText)
                val target = File(stagingDir, name)
                if (!download(asset.url, target) || !target.isFile) throw GeoUpdateException("download", "$name download failed")
                if (asset.size > 0 && target.length() != asset.size) {
                    throw GeoUpdateException("verify", "$name size ${target.length()} != ${asset.size}")
                }
                val actual = sha256(target)
                if (actual != expected) throw GeoUpdateException("verify", "$name sha256 $actual != $expected")
                shas[name] = actual
                sizes[name] = target.length()
            }
            val ip = try { GeoDatReader.readCodes(File(stagingDir, "geoip.dat"), GeoKind.IP) } catch (e: GeoFormatException) { throw GeoUpdateException("format", e.message ?: "geoip.dat") }
            val site = try { GeoDatReader.readCodes(File(stagingDir, "geosite.dat"), GeoKind.SITE) } catch (e: GeoFormatException) { throw GeoUpdateException("format", e.message ?: "geosite.dat") }
            return GeoStaged(release, shas, sizes, ip, site)
        } catch (e: Exception) {
            stagingDir.deleteRecursively()
            throw e
        }
    }

    /** Full sha256 from the API digest; the release's own "<name>.sha256sum" must agree when present. One is required. */
    private fun expectedSha256(release: GeoReleaseInfo, asset: GeoReleaseAsset, fetchText: (String) -> String?): String {
        val fromApi = asset.sha256?.lowercase()?.takeIf { HEX64.matches(it) }
        if (asset.sha256 != null && fromApi == null) throw GeoUpdateException("verify", "${asset.name}: malformed API digest")
        val sumAsset = release.assets.firstOrNull { it.name == asset.name + ".sha256sum" }
        // Fail closed: a published sidecar that cannot be fetched or parsed rejects the update, API digest or not.
        val fromFile = sumAsset?.let { parseSha256Sum(fetchText(it.url), asset.name) }
        if (fromApi != null && fromFile != null && fromApi != fromFile) {
            throw GeoUpdateException("verify", "${asset.name}: API digest and .sha256sum disagree")
        }
        return fromApi ?: fromFile ?: throw GeoUpdateException("verify", "${asset.name}: release publishes no sha256")
    }

    /**
     * The whole update for one fetched [release], under the folder lock: a release already active is accepted only
     * if every active file still matches its record, otherwise it is downloaded again and verified (repair). Staging,
     * the routing check and activation follow; [GeoUpdateOutcome.ok] is true only once the active files verify.
     */
    fun applyRelease(
        release: GeoReleaseInfo,
        required: GeoRouting.Required,
        download: (String, File) -> Boolean,
        fetchText: (String) -> String?,
    ): GeoUpdateOutcome = try {
        locked {
            val repo = release.repo
            if (isIntact(repo, release.tag)) return@locked GeoUpdateOutcome(true, "$repo ${release.tag} is already active and verified")
            val repair = status().meta?.let { it.repo == repo && it.tag == release.tag } == true
            val staged = stage(release, download, fetchText)
            val missingNew = GeoRouting.missing(required, staged.ipCodes, staged.siteCodes)
            val active = activeCodes()
            // Unreadable or missing active files have nothing to lose; a verified dataset replaces them.
            val lost = if (active == null) emptyList() else GeoRouting.regressions(missingNew, GeoRouting.missing(required, active.first, active.second))
            if (lost.isNotEmpty()) {
                stagingDir.deleteRecursively()
                throw GeoUpdateException("routing", "not activated: routing rules need ${lost.joinToString()}")
            }
            val done = activate(staged)
            if (!isIntact(repo, release.tag)) throw GeoUpdateException("activate", "active files do not match after activation")
            GeoUpdateOutcome(
                true,
                (if (repair) "repaired $repo ${release.tag}" else "activated $repo ${release.tag}") +
                    (if (missingNew.isEmpty()) "" else "; still missing ${missingNew.joinToString()}") +
                    (done.backupWarning?.let { "; warning: $it" } ?: "")
            )
        }
    } catch (e: GeoUpdateException) {
        GeoUpdateOutcome(false, "${e.stage}: ${e.message}")
    }

    /** Rollback under the folder lock, as an outcome. */
    fun applyRollback(): GeoUpdateOutcome = try {
        val done = locked { rollback() }
        GeoUpdateOutcome(true, "rolled back to " + (done.meta?.let { "${it.repo} ${it.tag}" } ?: "the bundled dataset") +
            (done.backupWarning?.let { "; warning: $it" } ?: ""))
    } catch (e: GeoUpdateException) {
        GeoUpdateOutcome(false, "${e.stage}: ${e.message}")
    }

    /** True only when [repo]/[tag] is recorded as active and every active file still matches its record. */
    fun isIntact(repo: String, tag: String): Boolean {
        val st = status()
        return st.meta?.repo == repo && st.meta.tag == tag && st.files.all { it.state == GeoFileState.VERIFIED }
    }

    /**
     * Runs [block] holding an exclusive lock on the asset folder, so the screen (main process) and the weekly worker
     * (":bg" process) never stage or swap at the same time.
     */
    fun <T> locked(block: () -> T): T {
        RandomAccessFile(lockFile, "rw").use { raf ->
            val lock = try { raf.channel.tryLock() } catch (e: OverlappingFileLockException) { null }
                ?: throw GeoUpdateException("busy", "another geo update is running")
            try { return block() } finally { lock.release() }
        }
    }

    /** Categories of the active files, or null if they cannot be read. */
    fun activeCodes(): Pair<Set<String>, Set<String>>? = runCatching {
        GeoDatReader.readCodes(File(activeDir, "geoip.dat"), GeoKind.IP) to GeoDatReader.readCodes(File(activeDir, "geosite.dat"), GeoKind.SITE)
    }.getOrNull()

    /** Moves [staged] over the active files; the replaced files become the backup. Restores them on any failure. */
    fun activate(staged: GeoStaged, now: Long = System.currentTimeMillis()): GeoActivated {
        for (name in files) {
            val f = File(stagingDir, name)
            if (!f.isFile || sha256(f) != staged.sha256[name]) throw GeoUpdateException("activate", "$name changed in staging")
        }
        val meta = GeoDatasetMeta(staged.release.repo, staged.release.tag, staged.release.publishedAt, now, staged.sha256, staged.size)
        finishPendingBackup()
        val warning = swap(fromDir = stagingDir, newMeta = meta)
        stagingDir.deleteRecursively()
        return GeoActivated(meta, warning)
    }

    /** Puts the backup back as the active dataset; the current one becomes the backup, so rollback can be undone. */
    fun rollback(): GeoActivated {
        finishPendingBackup()
        if (!hasBackup()) throw GeoUpdateException("rollback", "no backup")
        val backupMeta = readMeta(File(backupDir, metaName))
        for (name in files) {
            val f = File(backupDir, name)
            if (backupMeta != null && sha256(f) != backupMeta.sha256[name]) throw GeoUpdateException("rollback", "backup $name does not match its record")
            try { GeoDatReader.readCodes(f, if (name == "geoip.dat") GeoKind.IP else GeoKind.SITE) } catch (e: GeoFormatException) {
                throw GeoUpdateException("rollback", "backup ${e.message}")
            }
        }
        val staging = File(activeDir, ".geo_rollback")
        staging.deleteRecursively()
        if (!rename(backupDir, staging)) throw GeoUpdateException("rollback", "cannot move backup")
        val warning = try {
            swap(fromDir = staging, newMeta = backupMeta)
        } catch (e: Exception) {
            if (!rename(staging, backupDir)) throw GeoUpdateException("rollback", "${e.message}; backup left in ${staging.name}")
            throw e
        }
        staging.deleteRecursively()
        return GeoActivated(backupMeta, warning)
    }

    /** True when files replaced by an earlier activation are still waiting in [swapDir] to become the backup. */
    fun hasPendingBackup(): Boolean = swapDir.isDirectory && !swapDir.list().isNullOrEmpty()

    /** Stores a pending [swapDir] as the backup before anything else moves; refuses to go on if it cannot, so it is never lost. */
    private fun finishPendingBackup() {
        if (!hasPendingBackup()) return
        storeSwapAsBackup()?.let { throw GeoUpdateException("activate", "earlier replaced files are still in ${swapDir.name}: $it") }
    }

    /**
     * Makes [swapDir] the backup. The old backup is set aside first and only deleted once the new one is in place.
     * Returns null on success, or why it failed; then [swapDir] and the old backup are both kept.
     */
    private fun storeSwapAsBackup(): String? {
        oldBackupDir.deleteRecursively()
        if (backupDir.exists() && !rename(backupDir, oldBackupDir)) return "cannot set the old backup aside"
        if (!rename(swapDir, backupDir)) {
            if (oldBackupDir.exists() && !rename(oldBackupDir, backupDir)) return "cannot store the backup; old backup left in ${oldBackupDir.name}"
            return "cannot store the backup"
        }
        oldBackupDir.deleteRecursively()
        return null
    }

    fun hasBackup(): Boolean = files.all { File(backupDir, it).isFile }

    fun status(): GeoDatasetStatus {
        val meta = readMeta(File(activeDir, metaName))
        val list = files.map { name ->
            val f = File(activeDir, name)
            val state = when {
                !f.isFile -> GeoFileState.MISSING
                meta == null -> GeoFileState.BUNDLED
                meta.size[name] == f.length() && meta.sha256[name] == sha256(f) -> GeoFileState.VERIFIED
                else -> GeoFileState.MODIFIED
            }
            GeoFileStatus(name, state, if (f.isFile) f.length() else 0L)
        }
        return GeoDatasetStatus(meta, list, hasBackup(), readMeta(File(backupDir, metaName)))
    }

    /**
     * Active files -> new backup, [fromDir] files -> active. Each step is a rename inside one folder. On failure every
     * moved file goes back where it was and the old backup stays.
     */
    private fun swap(fromDir: File, newMeta: GeoDatasetMeta?): String? {
        if (hasPendingBackup()) throw GeoUpdateException("activate", "${swapDir.name} is not empty")
        swapDir.deleteRecursively()
        if (!swapDir.mkdirs()) throw GeoUpdateException("activate", "cannot create backup folder")
        val movedOut = mutableListOf<String>()
        val movedIn = mutableListOf<String>()
        val activeMeta = File(activeDir, metaName)
        val hadMeta = activeMeta.exists()
        fun undo(): List<String> {
            val stuck = mutableListOf<String>()
            movedIn.forEach { if (!rename(File(activeDir, it), File(fromDir, it))) stuck.add(it) }
            movedOut.forEach { if (!rename(File(swapDir, it), File(activeDir, it))) stuck.add(it) }
            // Only an empty swap folder is removed; anything that could not go back stays recoverable there.
            if (stuck.isEmpty()) swapDir.deleteRecursively()
            return stuck
        }
        try {
            for (name in files + metaName) {
                val cur = File(activeDir, name)
                if (cur.exists()) {
                    if (!rename(cur, File(swapDir, name))) throw GeoUpdateException("activate", "cannot back up $name")
                    movedOut.add(name)
                }
            }
            for (name in files) {
                if (!rename(File(fromDir, name), File(activeDir, name))) throw GeoUpdateException("activate", "cannot activate $name")
                movedIn.add(name)
            }
            if (newMeta != null) writeMeta(activeMeta, newMeta)
        } catch (e: Exception) {
            // The active record is ours to remove only if the old one was moved away or there was none.
            if (!hadMeta || movedOut.contains(metaName)) activeMeta.delete()
            val stuck = undo()
            val msg = e.message ?: "failed"
            throw GeoUpdateException("activate", if (stuck.isEmpty()) msg else "$msg; could not restore ${stuck.joinToString()} (kept in ${swapDir.name}/${fromDir.name})")
        }
        // The new files are active. Keep the replaced ones if they cannot become the backup.
        return storeSwapAsBackup()?.let { "new dataset active, but $it; replaced files kept in ${swapDir.name}" }
    }

    private fun writeMeta(target: File, m: GeoDatasetMeta) {
        val p = Properties()
        p["repo"] = m.repo; p["tag"] = m.tag; p["publishedAt"] = m.publishedAt; p["activatedAt"] = m.activatedAt.toString()
        files.forEach { p["sha256.$it"] = m.sha256[it].orEmpty(); p["size.$it"] = (m.size[it] ?: -1L).toString() }
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.outputStream().use { p.store(it, "HAMIN runtime geo dataset") }
        if (!rename(tmp, target)) { tmp.delete(); throw GeoUpdateException("activate", "cannot write $metaName") }
    }

    private fun readMeta(f: File): GeoDatasetMeta? = runCatching {
        if (!f.isFile) return null
        val p = Properties().apply { f.inputStream().use { load(it) } }
        GeoDatasetMeta(
            p.getProperty("repo"), p.getProperty("tag"), p.getProperty("publishedAt", ""), p.getProperty("activatedAt").toLong(),
            files.associateWith { p.getProperty("sha256.$it") }, files.associateWith { p.getProperty("size.$it").toLong() },
        )
    }.getOrNull()

    companion object {
        private val HEX64 = Regex("^[0-9a-f]{64}$")

        /**
         * Parses a "<name>.sha256sum" sidecar: exactly one line "<64 hex>  [*]<name>" (or the bare hash). Anything else,
         * including a missing body or another file's name, throws, so the update is refused.
         */
        internal fun parseSha256Sum(text: String?, assetName: String): String {
            val lines = text?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            if (lines.size != 1) throw GeoUpdateException("verify", "$assetName: unreadable .sha256sum")
            val parts = lines[0].split(Regex("\\s+"))
            val hash = parts[0].lowercase()
            if (!HEX64.matches(hash) || parts.size > 2) throw GeoUpdateException("verify", "$assetName: unreadable .sha256sum")
            if (parts.size == 2 && parts[1].removePrefix("*").substringAfterLast('/') != assetName) {
                throw GeoUpdateException("verify", "$assetName: .sha256sum names ${parts[1]}")
            }
            return hash
        }

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(f).use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
