package com.v2ray.ang.geo

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** HAMIN: a geo file is not in the format Xray reads. */
class GeoFormatException(message: String) : Exception(message)

enum class GeoKind { IP, SITE }

/**
 * HAMIN: reads geoip.dat / geosite.dat the way Xray's protobuf schema defines them, without the protobuf runtime:
 *
 *   GeoIPList   { repeated GeoIP   entry = 1 }   GeoIP   { string country_code = 1; repeated CIDR cidr = 2; bool reverse_match = 3 }
 *   CIDR        { bytes ip = 1; uint32 prefix = 2 }
 *   GeoSiteList { repeated GeoSite entry = 1 }   GeoSite { string country_code = 1; repeated Domain domain = 2 }
 *   Domain      { Type type = 1 (0 Plain, 1 Regex, 2 Domain, 3 Full); string value = 2; repeated Attribute attribute = 3 }
 *
 * A file with the right name but another format (for example a sing-box rule-set or an MMDB) fails here, so it is never
 * activated. The file is memory-mapped, so a large geosite.dat is not copied onto the heap.
 */
object GeoDatReader {

    /** Returns the lower-case category codes in [file], after validating every entry; throws [GeoFormatException]. */
    fun readCodes(file: File, kind: GeoKind): Set<String> {
        if (!file.isFile || file.length() == 0L) throw GeoFormatException("${file.name}: missing or empty")
        RandomAccessFile(file, "r").use { raf ->
            val buf = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
            return readCodes(buf, kind, file.name)
        }
    }

    fun readCodes(bytes: ByteArray, kind: GeoKind, name: String = "data"): Set<String> =
        readCodes(ByteBuffer.wrap(bytes), kind, name)

    private fun readCodes(buf: ByteBuffer, kind: GeoKind, name: String): Set<String> {
        val codes = LinkedHashSet<String>()
        var pos = 0
        val end = buf.limit()
        while (pos < end) {
            val (key, p1) = varint(buf, pos, end, name)
            if (key != (1L shl 3 or 2L)) throw GeoFormatException("$name: unexpected top-level field at $pos")
            val (len, p2) = varint(buf, p1, end, name)
            val entryEnd = checkedEnd(p2, len, end, name)
            codes.add(readEntry(buf, p2, entryEnd, kind, name))
            pos = entryEnd
        }
        if (codes.isEmpty()) throw GeoFormatException("$name: no categories")
        return codes
    }

    private fun readEntry(buf: ByteBuffer, start: Int, end: Int, kind: GeoKind, name: String): String {
        var code: String? = null
        var items = 0
        var pos = start
        while (pos < end) {
            val (key, p1) = varint(buf, pos, end, name)
            val field = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            when {
                field == 1 && wire == 2 -> {
                    val (len, p2) = varint(buf, p1, end, name)
                    val e = checkedEnd(p2, len, end, name)
                    code = string(buf, p2, e)
                    pos = e
                }
                field == 2 && wire == 2 -> {
                    val (len, p2) = varint(buf, p1, end, name)
                    val e = checkedEnd(p2, len, end, name)
                    if (kind == GeoKind.IP) checkCidr(buf, p2, e, name) else checkDomain(buf, p2, e, name)
                    items++
                    pos = e
                }
                kind == GeoKind.IP && field == 3 && wire == 0 -> pos = varint(buf, p1, end, name).second
                else -> throw GeoFormatException("$name: unexpected field $field/$wire in entry")
            }
        }
        if (code.isNullOrEmpty()) throw GeoFormatException("$name: entry without country_code")
        if (items == 0) throw GeoFormatException("$name: category $code is empty")
        return code.lowercase()
    }

    private fun checkCidr(buf: ByteBuffer, start: Int, end: Int, name: String) {
        var ipLen = -1
        var prefix = 0L
        var pos = start
        while (pos < end) {
            val (key, p1) = varint(buf, pos, end, name)
            when (key) {
                (1L shl 3 or 2L) -> {
                    val (len, p2) = varint(buf, p1, end, name)
                    pos = checkedEnd(p2, len, end, name); ipLen = len.toInt()
                }
                (2L shl 3) -> { val (v, p2) = varint(buf, p1, end, name); prefix = v; pos = p2 }
                else -> throw GeoFormatException("$name: unexpected field in CIDR")
            }
        }
        val max = when (ipLen) { 4 -> 32L; 16 -> 128L; else -> throw GeoFormatException("$name: CIDR ip of $ipLen bytes") }
        if (prefix > max) throw GeoFormatException("$name: CIDR prefix $prefix > $max")
    }

    private fun checkDomain(buf: ByteBuffer, start: Int, end: Int, name: String) {
        var hasValue = false
        var pos = start
        while (pos < end) {
            val (key, p1) = varint(buf, pos, end, name)
            val field = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            when {
                field == 1 && wire == 0 -> {
                    val (t, p2) = varint(buf, p1, end, name)
                    if (t > 3) throw GeoFormatException("$name: domain type $t")
                    pos = p2
                }
                (field == 2 || field == 3) && wire == 2 -> {
                    val (len, p2) = varint(buf, p1, end, name)
                    pos = checkedEnd(p2, len, end, name)
                    if (field == 2 && len > 0) hasValue = true
                }
                else -> throw GeoFormatException("$name: unexpected field $field/$wire in domain")
            }
        }
        if (!hasValue) throw GeoFormatException("$name: domain without value")
    }

    private fun string(buf: ByteBuffer, start: Int, end: Int): String {
        val b = ByteArray(end - start)
        for (i in b.indices) b[i] = buf.get(start + i)
        return String(b, Charsets.UTF_8)
    }

    private fun checkedEnd(start: Int, len: Long, end: Int, name: String): Int {
        if (len < 0 || start + len > end) throw GeoFormatException("$name: truncated at $start")
        return (start + len).toInt()
    }

    private fun varint(buf: ByteBuffer, start: Int, end: Int, name: String): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var pos = start
        while (true) {
            if (pos >= end || shift > 63) throw GeoFormatException("$name: bad varint at $start")
            val b = buf.get(pos++).toInt()
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result to pos
            shift += 7
        }
    }
}
