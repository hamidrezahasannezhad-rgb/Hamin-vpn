package com.v2ray.ang.geo

import com.v2ray.ang.dto.entities.RulesetItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
        val meta = store.activate(staged, now = 42)
        assertEquals("t1", meta.tag)
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(newIp))
        assertEquals(listOf(GeoFileState.VERIFIED, GeoFileState.VERIFIED), store.status().files.map { it.state })
        assertTrue(store.hasBackup())
        assertFalse(store.stagingDir.exists())

        File(dir, "geosite.dat").appendBytes(byteArrayOf(0))
        assertEquals(GeoFileState.MODIFIED, store.status().files[1].state)
        File(dir, "geosite.dat").writeBytes(newSite)

        assertNull(store.rollback()) // back to the bundled files, which have no record
        assertTrue(File(dir, "geoip.dat").readBytes().contentEquals(oldIp))
        assertEquals(GeoFileState.BUNDLED, store.status().files[0].state)
        assertEquals("t1", store.rollback()!!.tag) // and forward again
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
