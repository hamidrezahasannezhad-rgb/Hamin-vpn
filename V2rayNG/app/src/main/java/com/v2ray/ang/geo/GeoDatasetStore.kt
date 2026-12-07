package com.v2ray.ang.geo

import java.io.File
import java.io.FileInputStream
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

/**
 * HAMIN: runtime geo dataset in the app's asset folder (where Xray reads geoip.dat/geosite.dat).
 *
 * Downloads go to [stagingDir] inside the same folder, are checked (size, sha256 from the release, Xray format) and only
 * then moved over the active files. The files they replace are kept in [backupDir] for one-step rollback. The build-time
 * snapshot (ci/geo, copied into the APK) is never written here by this class; it is only what the folder holds before
 * the first runtime update, shown as [GeoFileState.BUNDLED].
 */
class GeoDatasetStore(private val activeDir: File) {
    val stagingDir = File(activeDir, ".geo_staging")
    val backupDir = File(activeDir, ".geo_backup")
    private val swapDir = File(activeDir, ".geo_swap")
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
        val sumAsset = release.assets.firstOrNull { it.name == asset.name + ".sha256sum" }
        val fromFile = sumAsset?.let { fetchText(it.url) }?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.lowercase()
            ?.takeIf { HEX64.matches(it) }
        if (sumAsset != null && fromFile == null && fromApi == null) throw GeoUpdateException("verify", "${asset.name}: unreadable .sha256sum")
        if (fromApi != null && fromFile != null && fromApi != fromFile) {
            throw GeoUpdateException("verify", "${asset.name}: API digest and .sha256sum disagree")
        }
        return fromApi ?: fromFile ?: throw GeoUpdateException("verify", "${asset.name}: release publishes no sha256")
    }

    /** Categories of the active files, or null if they cannot be read. */
    fun activeCodes(): Pair<Set<String>, Set<String>>? = runCatching {
        GeoDatReader.readCodes(File(activeDir, "geoip.dat"), GeoKind.IP) to GeoDatReader.readCodes(File(activeDir, "geosite.dat"), GeoKind.SITE)
    }.getOrNull()

    /** Moves [staged] over the active files; the replaced files become the backup. Restores them on any failure. */
    fun activate(staged: GeoStaged, now: Long = System.currentTimeMillis()): GeoDatasetMeta {
        for (name in files) {
            val f = File(stagingDir, name)
            if (!f.isFile || sha256(f) != staged.sha256[name]) throw GeoUpdateException("activate", "$name changed in staging")
        }
        val meta = GeoDatasetMeta(staged.release.repo, staged.release.tag, staged.release.publishedAt, now, staged.sha256, staged.size)
        swap(fromDir = stagingDir, newMeta = meta)
        stagingDir.deleteRecursively()
        return meta
    }

    /** Puts the backup back as the active dataset; the current one becomes the backup, so rollback can be undone. */
    fun rollback(): GeoDatasetMeta? {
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
        if (!backupDir.renameTo(staging)) throw GeoUpdateException("rollback", "cannot move backup")
        try {
            swap(fromDir = staging, newMeta = backupMeta)
        } catch (e: Exception) {
            staging.renameTo(backupDir)
            throw e
        }
        staging.deleteRecursively()
        return backupMeta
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
    private fun swap(fromDir: File, newMeta: GeoDatasetMeta?) {
        swapDir.deleteRecursively()
        if (!swapDir.mkdirs()) throw GeoUpdateException("activate", "cannot create backup folder")
        val movedOut = mutableListOf<String>()
        val movedIn = mutableListOf<String>()
        val activeMeta = File(activeDir, metaName)
        fun undo() {
            movedIn.forEach { File(activeDir, it).renameTo(File(fromDir, it)) }
            movedOut.forEach { File(swapDir, it).renameTo(File(activeDir, it)) }
            swapDir.deleteRecursively()
        }
        try {
            for (name in files + metaName) {
                val cur = File(activeDir, name)
                if (cur.exists()) {
                    if (!cur.renameTo(File(swapDir, name))) throw GeoUpdateException("activate", "cannot back up $name")
                    movedOut.add(name)
                }
            }
            for (name in files) {
                if (!File(fromDir, name).renameTo(File(activeDir, name))) throw GeoUpdateException("activate", "cannot activate $name")
                movedIn.add(name)
            }
            if (newMeta != null) writeMeta(activeMeta, newMeta)
        } catch (e: Exception) {
            activeMeta.delete()
            undo()
            throw if (e is GeoUpdateException) e else GeoUpdateException("activate", e.message ?: "failed")
        }
        backupDir.deleteRecursively()
        if (!swapDir.renameTo(backupDir)) swapDir.deleteRecursively()
    }

    private fun writeMeta(target: File, m: GeoDatasetMeta) {
        val p = Properties()
        p["repo"] = m.repo; p["tag"] = m.tag; p["publishedAt"] = m.publishedAt; p["activatedAt"] = m.activatedAt.toString()
        files.forEach { p["sha256.$it"] = m.sha256[it].orEmpty(); p["size.$it"] = (m.size[it] ?: -1L).toString() }
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.outputStream().use { p.store(it, "HAMIN runtime geo dataset") }
        if (!tmp.renameTo(target)) { tmp.delete(); throw GeoUpdateException("activate", "cannot write $metaName") }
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
