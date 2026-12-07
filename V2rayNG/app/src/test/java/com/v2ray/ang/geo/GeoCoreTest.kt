package com.v2ray.ang.geo

import com.v2ray.ang.dto.entities.RulesetItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/** HAMIN: unit tests for the geo dataset reader, routing check, recommendation, staging, activation and rollback. */
class GeoCoreTest {

    // ---- minimal protobuf writer for test data ----
    private fun varint(out: ByteArrayOutputStream, v0: Long) { var v = v0; while (v >= 0x80) { out.write(((v and 0x7f) or 0x80).toInt()); v = v ushr 7 }; out.write(v.toInt()) }
    private fun len(field: Int, data: ByteArray) = ByteArrayOutputStream().also { varint(it, (field.toLong() shl 3) or 2); varint(it, data.size.toLong()); it.write(data) }.toByteArray()
    private fun num(field: Int, v: Long) = ByteArrayOutputStream().also { varint(it, field.toLong() shl 3); varint(it, v) }.toByteArray()
    private fun cat(vararg parts: ByteArray) = ByteArrayOutputStream().also { o -> parts.forEach { o.write(it) } }.toByteArray()

    private fun geoip(vararg codes: String, prefix: Long = 24, ipLen: Int = 4) = cat(*codes.map { c ->
        len(1, cat(len(1, c.toByteArray()), len(2, cat(len(1, ByteArray(ipLen)), num(2, prefix)))))
    }.toTypedArray())

    private fun geosite(vararg codes: String, type: Long = 2) = cat(*codes.map { c ->
        len(1, cat(len(1, c.toByteArray()), len(2, cat(num(1, type), len(2, "example.com".toByteArray())))))
    }.toTypedArray())

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    // ---- reader ----
    @Test
    fun readerReturnsLowerCaseCodes() {
        assertEquals(setOf("ir", "private"), GeoDatReader.readCodes(geoip("IR", "PRIVATE"), GeoKind.IP))
        assertEquals(setOf("category-ir", "gfw"), GeoDatReader.readCodes(geosite("CATEGORY-IR", "GFW"), GeoKind.SITE))
    }

    @Test
    fun readerRejectsWrongFormats() {
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes(geoip("ir", prefix = 33), GeoKind.IP) }
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes(geoip("ir", ipLen = 5), GeoKind.IP) }
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes(geosite("cn", type = 7), GeoKind.SITE) }
        // a geosite file read as geoip, a truncated file, an mmdb-like header and an empty file
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes(geosite("cn"), GeoKind.IP) }
        val ok = geoip("ir")
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes(ok.copyOf(ok.size - 2), GeoKind.IP) }
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes("\u00ab\u00cd\u00efMaxMind.com".toByteArray(), GeoKind.IP) }
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes(ByteArray(0), GeoKind.IP) }
        assertThrows(GeoFormatException::class.java) { GeoDatReader.readCodes(len(1, len(2, cat(len(1, ByteArray(4)), num(2, 8)))), GeoKind.IP) }
    }

    // ---- routing ----
    private fun rule(ip: List<String>? = null, domain: List<String>? = null, enabled: Boolean = true) =
        RulesetItem(ip = ip, domain = domain, enabled = enabled)

    @Test
    fun requiredCodesReadsOnlyEnabledGeoEntries() {
        val req = GeoRouting.requiredCodes(listOf(
            rule(ip = listOf("geoip:private", "geoip:!cn", "1.1.1.1", "ext:my.dat:x"), domain = listOf("geosite:category-ads-all@ads", "domain:a.com", "GEOSITE:IR")),
            rule(ip = listOf("geoip:ru"), enabled = false),
        ))
        assertEquals(setOf("private", "cn"), req.ip)
        assertEquals(setOf("category-ads-all", "ir"), req.site)
    }

    @Test
    fun missingAndRegressions() {
        val req = GeoRouting.Required(setOf("ir", "private"), setOf("gfw", "category-ir"))
        val missingNew = GeoRouting.missing(req, setOf("ir", "private"), setOf("category-ir"))
        assertEquals(listOf("geosite:gfw"), missingNew)
        // the active dataset lacks gfw too: no regression, allowed
        assertTrue(GeoRouting.regressions(missingNew, listOf("geosite:gfw")).isEmpty())
        // the active dataset had gfw: blocked
        assertEquals(listOf("geosite:gfw"), GeoRouting.regressions(missingNew, emptyList()))
        // active unreadable: everything missing counts
        assertEquals(missingNew, GeoRouting.regressions(missingNew, null))
    }

    @Test
    fun recommendationIsOnlyASuggestion() {
        val iran = GeoRouting.Required(setOf("ir", "private"), setOf("category-ir"))
        assertEquals("FDeghy/Iran-v2ray-rules", GeoRouting.recommend(iran, GeoEngine.XRAY, "FDeghy/Iran-v2ray-rules").repo)
        // current Iran source kept when it fits as well as any other
        assertEquals("Chocolate4U/Iran-v2ray-rules", GeoRouting.recommend(iran, GeoEngine.XRAY, "Chocolate4U/Iran-v2ray-rules").repo)
        val russia = GeoRouting.Required(setOf("ru"), setOf("category-ru"))
        assertEquals("runetfreedom/russia-v2ray-rules-dat", GeoRouting.recommend(russia, GeoEngine.XRAY, "FDeghy/Iran-v2ray-rules").repo)
        // gfw is known missing in both Iran sources
        val black = GeoRouting.Required(setOf("ir"), setOf("gfw"))
        assertFalse(GeoRouting.recommend(black, GeoEngine.XRAY, "FDeghy/Iran-v2ray-rules").repo!!.contains("Iran"))
        assertNull(GeoRouting.recommend(iran, GeoEngine.SING_BOX, "FDeghy/Iran-v2ray-rules").repo)
        assertFalse(GeoProviders.supports("runetfreedom/russia-v2ray-rules-dat", GeoEngine.SING_BOX))
        assertFalse(GeoProviders.supports("unknown/repo", GeoEngine.XRAY))
    }

    // ---- store ----
    private class Server(val files: MutableMap<String, ByteArray>) {
        val requested = mutableListOf<String>()
        fun download(url: String, f: File): Boolean { requested += url; val b = files[url] ?: return false; f.writeBytes(b); return true }
        fun text(url: String): String? = files[url]?.toString(Charsets.UTF_8)
    }

    private fun release(tag: String, ip: ByteArray, site: ByteArray, withDigest: Boolean = true, withSumFiles: Boolean = true,
                        sumOverride: String? = null): Pair<GeoReleaseInfo, Server> {
        val base = "https://github.com/o/r/releases/download/$tag/"
        val files = mutableMapOf(base + "geoip.dat" to ip, base + "geosite.dat" to site)
        val assets = mutableListOf(
            GeoReleaseAsset("geoip.dat", base + "geoip.dat", ip.size.toLong(), if (withDigest) sha(ip) else null),
            GeoReleaseAsset("geosite.dat", base + "geosite.dat", site.size.toLong(), if (withDigest) sha(site) else null),
        )
        if (withSumFiles) for ((n, b) in listOf("geoip.dat" to ip, "geosite.dat" to site)) {
            files[base + "$n.sha256sum"] = "${sumOverride ?: sha(b)}  $n\n".toByteArray()
            assets += GeoReleaseAsset("$n.sha256sum", base + "$n.sha256sum", 80, null)
        }
        return GeoReleaseInfo("o/r", tag, "2026-12-06T15:39:00Z", assets) to Server(files)
    }

    private fun bundled(dir: File) { File(dir, "geoip.dat").writeBytes(geoip("ir", "private", "cn")); File(dir, "geosite.dat").writeBytes(geosite("category-ir", "gfw")) }

    @Test
    fun activateKeepsBackupAndRollbackRestoresIt(@TempDir dir: File) {
        bundled(dir)
        val oldIp = File(dir, "geoip.dat").readBytes()
        val store = GeoDatasetStore(dir)
        assertEquals(listOf(GeoFileState.BUNDLED, GeoFileState.BUNDLED), store.status().files.map { it.state })

        val newIp = geoip("ir", "private"); val newSite = geosite("category-ir")
        val (rel, srv) = release("t1", newIp, newSite)
        val staged = store.stage(rel, srv::download, srv::text)
        assertEquals(setOf("ir", "private"), staged.ipCodes)
        // still the old files until activation
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(oldIp))
        val done = store.activate(staged, now = 42)
        assertEquals("t1", done.meta!!.tag)
        assertNull(done.backupWarning)
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(newIp))
        assertEquals(listOf(GeoFileState.VERIFIED, GeoFileState.VERIFIED), store.status().files.map { it.state })
        assertTrue(store.hasBackup())
        assertFalse(store.stagingDir.exists())

        File(dir, "geosite.dat").appendBytes(byteArrayOf(0))
        assertEquals(GeoFileState.MODIFIED, store.status().files[1].state)
        File(dir, "geosite.dat").writeBytes(newSite)

        assertNull(store.rollback().meta) // back to the bundled files, which have no record
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(oldIp))
        assertEquals(GeoFileState.BUNDLED, store.status().files[0].state)
        assertEquals("t1", store.rollback().meta!!.tag) // and forward again
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(newIp))
    }

    @Test
    fun verificationFailuresNeverTouchActiveFiles(@TempDir dir: File) {
        bundled(dir)
        val before = File(dir, "geosite.dat").readBytes()
        val store = GeoDatasetStore(dir)
        val ip = geoip("ir"); val site = geosite("ir")

        // content differs from the published digest
        val (r1, s1) = release("a", ip, site); s1.files[r1.assets[1].url] = geosite("xx")
        assertEquals("verify", assertThrows(GeoUpdateException::class.java) { store.stage(r1, s1::download, s1::text) }.stage)
        // API digest and .sha256sum disagree
        val (r2, s2) = release("b", ip, site, sumOverride = "0".repeat(64))
        assertEquals("verify", assertThrows(GeoUpdateException::class.java) { store.stage(r2, s2::download, s2::text) }.stage)
        // no sha256 published at all
        val (r3, s3) = release("c", ip, site, withDigest = false, withSumFiles = false)
        assertEquals("verify", assertThrows(GeoUpdateException::class.java) { store.stage(r3, s3::download, s3::text) }.stage)
        // right hash, wrong format (a geosite file published as geoip.dat)
        val (r4, s4) = release("d", site, site)
        assertEquals("format", assertThrows(GeoUpdateException::class.java) { store.stage(r4, s4::download, s4::text) }.stage)
        // download failure
        val (r5, s5) = release("e", ip, site); s5.files.remove(r5.assets[0].url)
        assertEquals("download", assertThrows(GeoUpdateException::class.java) { store.stage(r5, s5::download, s5::text) }.stage)

        // only the .sha256sum file published: accepted
        val (r6, s6) = release("f", ip, site, withDigest = false)
        store.stage(r6, s6::download, s6::text)

        assertTrue(File(dir, "geosite.dat").readBytes().contentEquals(before))
        assertFalse(store.hasBackup())
    }

    @Test
    fun stagedFileChangedBeforeActivationIsRefused(@TempDir dir: File) {
        bundled(dir)
        val store = GeoDatasetStore(dir)
        val (rel, srv) = release("t", geoip("ir"), geosite("ir"))
        val staged = store.stage(rel, srv::download, srv::text)
        File(store.stagingDir, "geoip.dat").writeBytes(geoip("xx"))
        assertEquals("activate", assertThrows(GeoUpdateException::class.java) { store.activate(staged) }.stage)
        assertEquals(GeoFileState.BUNDLED, store.status().files[0].state)
    }

    // ---- review corrections (2026-12-07) ----
    private val noRules = GeoRouting.requiredCodes(emptyList())

    @Test
    fun sameReleaseIsRepairedWhenActiveFilesChanged(@TempDir dir: File) {
        bundled(dir)
        val store = GeoDatasetStore(dir)
        val ip = geoip("ir", "private"); val site = geosite("category-ir")
        val (rel, srv) = release("t1", ip, site)
        val first = store.applyRelease(rel, noRules, srv::download, srv::text)
        assertTrue(first.ok, first.message); assertTrue(first.message.startsWith("activated"))

        srv.requested.clear()
        val again = store.applyRelease(rel, noRules, srv::download, srv::text)
        assertTrue(again.ok); assertTrue(again.message.contains("already active and verified"))
        assertTrue(srv.requested.isEmpty(), "an intact dataset is not downloaded again")

        // modified but still a valid geo file: same tag is downloaded, verified and re-activated
        File(dir, "geosite.dat").writeBytes(geosite("tampered"))
        assertEquals(GeoFileState.MODIFIED, store.status().files[1].state)
        val repaired = store.applyRelease(rel, noRules, srv::download, srv::text)
        assertTrue(repaired.ok, repaired.message); assertTrue(repaired.message.startsWith("repaired"))
        assertEquals(2, srv.requested.count { it.endsWith(".dat") })
        assertTrue(File(dir, "geosite.dat").readBytes().contentEquals(site))
        assertTrue(store.isIntact("o/r", "t1"))

        // corrupted (unreadable) and missing files are repaired too
        File(dir, "geoip.dat").writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(store.applyRelease(rel, noRules, srv::download, srv::text).message.startsWith("repaired"))
        File(dir, "geosite.dat").delete()
        assertEquals(GeoFileState.MISSING, store.status().files[1].state)
        assertTrue(store.applyRelease(rel, noRules, srv::download, srv::text).ok)
        assertTrue(store.isIntact("o/r", "t1"))

        // a repair whose download fails reports failure and does not claim the dataset is active
        File(dir, "geoip.dat").writeBytes(geoip("tampered"))
        srv.files.remove(rel.assets[0].url)
        val failed = store.applyRelease(rel, noRules, srv::download, srv::text)
        assertFalse(failed.ok); assertTrue(failed.message.startsWith("download"))
        assertFalse(store.isIntact("o/r", "t1"))
    }

    @Test
    fun publishedSidecarFailsClosed(@TempDir dir: File) {
        bundled(dir)
        val before = File(dir, "geoip.dat").readBytes()
        val store = GeoDatasetStore(dir)
        val ip = geoip("ir"); val site = geosite("ir")
        fun stageStage(r: GeoReleaseInfo, srv: Server) = assertThrows(GeoUpdateException::class.java) { store.stage(r, srv::download, srv::text) }
        // sidecar listed but cannot be fetched, although the API digest exists
        val (r1, s1) = release("a", ip, site); s1.files.remove(r1.assets.first { it.name == "geoip.dat.sha256sum" }.url)
        assertEquals("verify", stageStage(r1, s1).stage)
        // sidecar unparseable
        val (r2, s2) = release("b", ip, site); s2.files[r2.assets.first { it.name == "geoip.dat.sha256sum" }.url] = "not a hash\n".toByteArray()
        assertEquals("verify", stageStage(r2, s2).stage)
        // sidecar names another file
        val (r3, s3) = release("c", ip, site); s3.files[r3.assets.first { it.name == "geoip.dat.sha256sum" }.url] = "${sha(ip)}  geosite.dat\n".toByteArray()
        assertEquals("verify", stageStage(r3, s3).stage)
        // sidecar empty
        val (r4, s4) = release("d", ip, site); s4.files[r4.assets.first { it.name == "geosite.dat.sha256sum" }.url] = ByteArray(0)
        assertEquals("verify", stageStage(r4, s4).stage)
        // both published, disagree
        val (r5, s5) = release("e", ip, site, sumOverride = "f".repeat(64))
        assertEquals("verify", stageStage(r5, s5).stage)
        // malformed API digest, valid sidecar: refused
        val (r6, s6) = release("f", ip, site)
        val r6b = r6.copy(assets = r6.assets.map { if (it.name == "geoip.dat") it.copy(sha256 = "xyz") else it })
        assertEquals("verify", stageStage(r6b, s6).stage)
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(before))

        // accepted: both agree; only API; only sidecar
        val (ok1, so1) = release("g", ip, site); store.stage(ok1, so1::download, so1::text)
        val (ok2, so2) = release("h", ip, site, withSumFiles = false); store.stage(ok2, so2::download, so2::text)
        val (ok3, so3) = release("i", ip, site, withDigest = false); store.stage(ok3, so3::download, so3::text)

        val h = sha(ip)
        assertEquals(h, GeoDatasetStore.parseSha256Sum("$h  geoip.dat\n", "geoip.dat"))
        assertEquals(h, GeoDatasetStore.parseSha256Sum("$h *geoip.dat", "geoip.dat"))
        assertEquals(h, GeoDatasetStore.parseSha256Sum(h.uppercase(), "geoip.dat"))
        for (bad in listOf(null, "", "$h  geoip.dat\n$h  geoip.dat", "$h  geoip.dat extra", h.take(63), "$h  other.dat")) {
            assertThrows(GeoUpdateException::class.java) { GeoDatasetStore.parseSha256Sum(bad, "geoip.dat") }
        }
    }

    /** A store whose renames fail when [fail] says so. */
    private fun failing(dir: File, fail: (File, File) -> Boolean) = GeoDatasetStore(dir) { a, b -> if (fail(a, b)) false else a.renameTo(b) }

    private fun activateRelease(store: GeoDatasetStore, tag: String, ip: ByteArray, site: ByteArray): GeoActivated {
        val (rel, srv) = release(tag, ip, site)
        return store.activate(store.stage(rel, srv::download, srv::text))
    }

    @Test
    fun failedBackupRenameKeepsReplacedFiles(@TempDir dir: File) {
        bundled(dir)
        val bundledIp = File(dir, "geoip.dat").readBytes()
        val ip1 = geoip("ir", "a"); val site1 = geosite("a")
        val ip2 = geoip("ir", "b"); val site2 = geosite("b")
        activateRelease(GeoDatasetStore(dir), "t1", ip1, site1) // backup = bundled

        var failFinal = true
        val store = failing(dir) { a, b -> failFinal && a.name == ".geo_swap" && b.name == ".geo_backup" }
        val done = activateRelease(store, "t2", ip2, site2)
        assertNotNull(done.backupWarning, "the failure is reported")
        assertTrue(store.isIntact("o/r", "t2"), "new files are active and verified")
        // the replaced t1 files were not deleted
        assertTrue(store.hasPendingBackup())
        assertTrue(File(store.swapDir, "geoip.dat").readBytes().contentEquals(ip1))
        assertTrue(File(store.swapDir, "geosite.dat").readBytes().contentEquals(site1))
        // the older backup is restored to its place, not lost
        assertTrue(File(store.backupDir, "geoip.dat").readBytes().contentEquals(bundledIp))
        assertFalse(File(dir, ".geo_backup_old").exists())

        // while the pending backup still cannot be stored, nothing else moves
        val (rel3, srv3) = release("t3", geoip("ir", "c"), geosite("c"))
        val st3 = store.stage(rel3, srv3::download, srv3::text)
        assertEquals("activate", assertThrows(GeoUpdateException::class.java) { store.activate(st3) }.stage)
        assertEquals("activate", assertThrows(GeoUpdateException::class.java) { store.rollback() }.stage)
        assertTrue(store.isIntact("o/r", "t2"))
        assertTrue(File(store.swapDir, "geoip.dat").readBytes().contentEquals(ip1))

        // once renames work again, the pending files become the backup first, then the normal rotation runs
        failFinal = false
        val d3 = store.activate(st3)
        assertNull(d3.backupWarning)
        assertTrue(store.isIntact("o/r", "t3"))
        assertFalse(store.hasPendingBackup())
        assertEquals("t2", store.status().backupMeta!!.tag)
        assertEquals("t2", store.rollback().meta!!.tag)
        assertTrue(store.isIntact("o/r", "t2"))
    }

    @Test
    fun failedOldBackupSetAsideKeepsBoth(@TempDir dir: File) {
        bundled(dir)
        val bundledIp = File(dir, "geoip.dat").readBytes()
        val ip1 = geoip("ir", "a")
        activateRelease(GeoDatasetStore(dir), "t1", ip1, geosite("a"))
        val store = failing(dir) { a, b -> a.name == ".geo_backup" && b.name == ".geo_backup_old" }
        val done = activateRelease(store, "t2", geoip("ir", "b"), geosite("b"))
        assertNotNull(done.backupWarning)
        assertTrue(store.isIntact("o/r", "t2"))
        assertTrue(File(store.swapDir, "geoip.dat").readBytes().contentEquals(ip1))
        assertTrue(File(store.backupDir, "geoip.dat").readBytes().contentEquals(bundledIp))
    }

    @Test
    fun failedActivationRenameRestoresEverything(@TempDir dir: File) {
        bundled(dir)
        val ip1 = geoip("ir", "a"); val site1 = geosite("a")
        activateRelease(GeoDatasetStore(dir), "t1", ip1, site1)
        val backupIp = File(dir, ".geo_backup/geoip.dat").readBytes()

        // staged geosite.dat cannot be moved in: everything goes back
        val store = failing(dir) { a, b -> a.parentFile.name == ".geo_staging" && a.name == "geosite.dat" && b.parentFile == dir }
        val (rel, srv) = release("t2", geoip("ir", "b"), geosite("b"))
        val st = store.stage(rel, srv::download, srv::text)
        val e = assertThrows(GeoUpdateException::class.java) { store.activate(st) }
        assertEquals("activate", e.stage)
        assertTrue(store.isIntact("o/r", "t1"), "previous dataset and its record are back")
        assertTrue(File(dir, ".geo_backup/geoip.dat").readBytes().contentEquals(backupIp))
        assertFalse(store.hasPendingBackup())
        val outcome = store.applyRelease(rel, noRules, srv::download, srv::text)
        assertFalse(outcome.ok, "a failed activation is never reported as success")
        assertTrue(outcome.message.startsWith("activate"))

        // the move-in fails and so does putting an old file back: it stays recoverable in .geo_swap
        val store2 = failing(dir) { a, b ->
            (a.parentFile.name == ".geo_staging" && a.name == "geosite.dat" && b.parentFile == dir) ||
                (a.parentFile.name == ".geo_swap" && a.name == "geoip.dat")
        }
        val st2 = store2.stage(rel, srv::download, srv::text)
        val e2 = assertThrows(GeoUpdateException::class.java) { store2.activate(st2) }
        assertTrue(e2.message!!.contains("could not restore geoip.dat"), e2.message)
        assertTrue(File(store2.swapDir, "geoip.dat").readBytes().contentEquals(ip1), "old file kept, not deleted")
        assertTrue(File(dir, "geosite.dat").readBytes().contentEquals(site1))
    }

    @Test
    fun rollbackUnderRenameFailures(@TempDir dir: File) {
        bundled(dir)
        val bundledIp = File(dir, "geoip.dat").readBytes()
        val ip1 = geoip("ir", "a")
        activateRelease(GeoDatasetStore(dir), "t1", ip1, geosite("a"))

        // the backup cannot be moved into place: rollback fails, nothing changes, backup stays
        val s1 = failing(dir) { a, b -> a.parentFile.name == ".geo_rollback" && b.parentFile == dir && a.name == "geosite.dat" }
        val o1 = s1.applyRollback()
        assertFalse(o1.ok)
        assertTrue(s1.isIntact("o/r", "t1"))
        assertTrue(File(s1.backupDir, "geoip.dat").readBytes().contentEquals(bundledIp))
        assertFalse(File(dir, ".geo_rollback").exists())

        // rollback succeeds but the replaced t1 files cannot become the backup: reported, kept in .geo_swap
        val s2 = failing(dir) { a, b -> a.name == ".geo_swap" && b.name == ".geo_backup" }
        val o2 = s2.applyRollback()
        assertTrue(o2.ok, o2.message); assertTrue(o2.message.contains("warning"))
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(bundledIp))
        assertTrue(File(s2.swapDir, "geoip.dat").readBytes().contentEquals(ip1))
        // after recovery the t1 files are the backup again
        val s3 = GeoDatasetStore(dir)
        assertEquals("t1", s3.applyRollback().let { assertTrue(it.ok, it.message); s3.status().meta!!.tag })
    }

    @Test
    fun secondUpdateWhileLockedIsRefused(@TempDir dir: File) {
        bundled(dir)
        val store = GeoDatasetStore(dir)
        val (rel, srv) = release("t1", geoip("ir"), geosite("ir"))
        val inner = store.locked { store.applyRelease(rel, noRules, srv::download, srv::text) }
        assertFalse(inner.ok); assertTrue(inner.message.startsWith("busy"))
        assertEquals(GeoFileState.BUNDLED, store.status().files[0].state)
    }

    /** Runs only when GEO_AUDIT_DIR points at downloaded real releases (one sub-folder per source with both files). */
    @Test
    fun realReleasesParse() {
        val root = System.getenv("GEO_AUDIT_DIR")?.let(::File)
        assumeTrue(root?.isDirectory == true)
        root!!.listFiles()!!.filter { File(it, "geosite.dat").isFile }.sortedBy { it.name }.forEach { d ->
            val ip = GeoDatReader.readCodes(File(d, "geoip.dat"), GeoKind.IP)
            val site = GeoDatReader.readCodes(File(d, "geosite.dat"), GeoKind.SITE)
            val expectedIp = File(d, "geoip.tags").readLines().filter { it.isNotBlank() }.toSet()
            val expectedSite = File(d, "geosite.tags").readLines().filter { it.isNotBlank() }.toSet()
            assertEquals(expectedIp, ip, d.name)
            assertEquals(expectedSite, site, d.name)
            println("REAL ${d.name}: geoip ${ip.size} categories, geosite ${site.size} categories, gfw=${"gfw" in site}")
        }
    }
}
