package com.v2ray.ang.hamin

import com.v2ray.ang.hamin.geo.GeoIpCountry
import com.v2ray.ang.hamin.geo.GeoIpTable
import com.v2ray.ang.vm.ConfigCatalog
import com.v2ray.ang.vm.CountrySource
import com.v2ray.ang.vm.ResolvedCountry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress

class GeoIpCountryTest {

    // ---- a tiny geoip.dat writer (protobuf GeoIPList) ----

    private fun varint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    private fun bytesField(out: ByteArrayOutputStream, field: Int, data: ByteArray) {
        varint(out, (field.toLong() shl 3) or 2)
        varint(out, data.size.toLong())
        out.write(data)
    }

    private fun cidr(ip: String, prefix: Int): ByteArray {
        val o = ByteArrayOutputStream()
        bytesField(o, 1, InetAddress.getByName(ip).address) // literal only: no DNS in the test either
        varint(o, (2L shl 3) or 0)
        varint(o, prefix.toLong())
        return o.toByteArray()
    }

    private fun entry(code: String, vararg cidrs: Pair<String, Int>, reverse: Boolean = false, nameLast: Boolean = false): ByteArray {
        val o = ByteArrayOutputStream()
        if (!nameLast) bytesField(o, 1, code.toByteArray())
        cidrs.forEach { (ip, p) -> bytesField(o, 2, cidr(ip, p)) }
        if (nameLast) bytesField(o, 1, code.toByteArray())
        if (reverse) {
            varint(o, (3L shl 3) or 0)
            varint(o, 1)
        }
        return o.toByteArray()
    }

    private fun dat(vararg entries: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        entries.forEach { bytesField(o, 1, it) }
        return o.toByteArray()
    }

    private val sample = dat(
        entry("US", "8.0.0.0" to 8, "2600::" to 16),
        entry("DE", "8.8.0.0" to 16, "2a00:1450::" to 32),
        entry("NL", "8.8.8.0" to 24),
        entry("IR", "5.160.0.0" to 13, "2a01:5ec0::" to 29),
        entry("CLOUDFLARE", "104.16.0.0" to 13, "2606:4700::" to 32),
        entry("US", "104.0.0.0" to 8),
        entry("PRIVATE", "10.0.0.0" to 8),
        entry("CN", "1.0.1.0" to 24, reverse = true),
        entry("FR", "51.0.0.0" to 8, nameLast = true),
        entry("SE", "255.255.255.0" to 24, "0.0.0.0" to 24),
    )

    private var opens = 0
    private fun country() = GeoIpCountry { opens++; ByteArrayInputStream(sample) }

    @Test fun ipv4MostSpecificCidrWins() {
        val g = country()
        assertEquals("us", g.countryOf("8.1.2.3"))
        assertEquals("de", g.countryOf("8.8.4.4"))
        assertEquals("nl", g.countryOf("8.8.8.8"))
        assertEquals("us", g.countryOf("8.255.255.255"))
        assertEquals("ir", g.countryOf("5.167.255.1"))
        assertEquals("fr", g.countryOf("51.1.1.1"))
        assertEquals("se", g.countryOf("255.255.255.255"))
        assertEquals("se", g.countryOf("0.0.0.1"))
    }

    @Test fun anycastPrivateReverseAndUnlistedGiveNoCountry() {
        val g = country()
        assertNull(g.countryOf("104.16.1.1")) // Cloudflare anycast inside a US /8
        assertEquals("us", g.countryOf("104.200.1.1"))
        assertNull(g.countryOf("10.1.2.3"))
        assertNull(g.countryOf("1.0.1.5")) // reverse_match list skipped
        assertNull(g.countryOf("9.9.9.9"))
    }

    @Test fun ipv6AndMappedAddresses() {
        val g = country()
        assertEquals("de", g.countryOf("2a00:1450:4001:81a::200e"))
        assertEquals("us", g.countryOf("2600:1f18::1"))
        assertEquals("ir", g.countryOf("[2a01:5ec0:1000::1]"))
        assertEquals("ir", g.countryOf("2a01:5ec0::1%wlan0"))
        assertNull(g.countryOf("2606:4700::1111"))
        assertNull(g.countryOf("2001:db8::1"))
        assertEquals("nl", g.countryOf("::ffff:8.8.8.8"))
    }

    @Test fun hostNamesAndGarbageAreNeverLookedUp() {
        val g = country()
        assertNull(g.countryOf("example.com"))
        assertNull(g.countryOf("de.example.com"))
        assertNull(g.countryOf("8.8.8"))
        assertNull(g.countryOf("8.8.8.256"))
        assertNull(g.countryOf("08.8.8.8"))
        assertNull(g.countryOf("1:2:3"))
        assertNull(g.countryOf("1::2::3"))
        assertNull(g.countryOf(""))
        assertNull(g.countryOf(null))
        // A host name does not even load the data.
        assertEquals(0, opens)
    }

    @Test fun parseLiteralIsPure() {
        assertNotNull(GeoIpCountry.parseLiteral("192.168.1.1"))
        assertTrue(GeoIpCountry.parseLiteral("2001:db8::1")!!.ipv6)
        assertFalse(GeoIpCountry.parseLiteral("::ffff:1.2.3.4")!!.ipv6)
        assertTrue(GeoIpCountry.parseLiteral("1:2:3:4:5:6:7:8")!!.ipv6)
        assertTrue(GeoIpCountry.parseLiteral("::")!!.ipv6)
        assertNull(GeoIpCountry.parseLiteral("1:2:3:4:5:6:7:8:9"))
        assertNull(GeoIpCountry.parseLiteral("localhost"))
    }

    @Test fun tablesAreLoadedLazilyOncePerFamilyAndCached() {
        val g = country()
        g.countryOf("8.8.8.8")
        g.countryOf("8.8.4.4")
        g.countryOf("8.8.8.8")
        assertEquals(1, opens)
        g.countryOf("2600::1")
        assertEquals(2, opens)
        g.countryOf("2a00:1450::1")
        assertEquals(2, opens)
    }

    @Test fun missingOrBrokenDataFallsBackToNull() {
        assertNull(GeoIpCountry { null }.countryOf("8.8.8.8"))
        assertNull(GeoIpCountry { ByteArrayInputStream(byteArrayOf(0x0A, 0x7F, 0x01)) }.countryOf("8.8.8.8"))
        assertNull(GeoIpCountry { throw java.io.IOException("gone") }.countryOf("8.8.8.8"))
    }

    @Test fun adjacentRangesAreMergedAndLookupIsBinarySearch() {
        val data = dat(entry("DE", "1.0.0.0" to 24, "1.0.1.0" to 24, "1.0.2.0" to 23))
        val table = GeoIpTable.parse(ByteArrayInputStream(data), ipv6 = false)
        assertEquals(1, table.size)
    }

    @Test fun countryOrderGeoIpThenNameThenNone() {
        val geo: (String) -> String? = { if (it == "8.8.8.8") "nl" else null }
        assertEquals(ResolvedCountry("nl", CountrySource.GeoIp), ConfigCatalog.resolveCountry("8.8.8.8", "de", geo))
        // Host name: never looked up, the name's country is used.
        var called = false
        val spy: (String) -> String? = { called = true; "us" }
        assertEquals(ResolvedCountry("de", CountrySource.Name), ConfigCatalog.resolveCountry("de1.example.com", "de", spy))
        assertFalse(called)
        // Literal IP not listed: name.
        assertEquals(ResolvedCountry("de", CountrySource.Name), ConfigCatalog.resolveCountry("9.9.9.9", "de", geo))
        assertEquals(ResolvedCountry(null, CountrySource.None), ConfigCatalog.resolveCountry("9.9.9.9", null, geo))
        assertEquals(ResolvedCountry(null, CountrySource.None), ConfigCatalog.resolveCountry(null, null, geo))
    }

    /** Reads the vendored snapshot when the test runs from a checkout (skipped silently otherwise). */
    @Test fun vendoredSnapshotParses() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "ci/geo/geoip.dat") }
            .firstOrNull { it.isFile } ?: return
        val g = GeoIpCountry { file.inputStream() }
        // Private and documentation ranges are never a country.
        assertNull(g.countryOf("10.0.0.1"))
        assertNull(g.countryOf("192.0.2.1"))
        // A well-known Iranian network (AS12880 range) resolves to Iran in this dataset.
        assertEquals("ir", g.countryOf("2.176.0.1"))
    }
}
