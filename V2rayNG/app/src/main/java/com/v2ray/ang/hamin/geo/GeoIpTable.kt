package com.v2ray.ang.hamin.geo

import java.io.EOFException
import java.io.InputStream
import java.util.Locale

/**
 * HAMIN: offline IP -> country lookup over the geoip.dat the app already ships for Xray routing (vendored snapshot,
 * see ci/geo/PROVENANCE.md; the same file the core reads, so no new database or license comes with it).
 *
 * geoip.dat is a protobuf `GeoIPList { repeated GeoIP entry = 1; }`, `GeoIP { string country_code = 1;
 * repeated CIDR cidr = 2; bool reverse_match = 3; }`, `CIDR { bytes ip = 1; uint32 prefix = 2; }`. Only two-letter
 * country lists are used; the provider lists of anycast CDNs (Cloudflare, Akamai, ...) mark their ranges as
 * "no reliable location" so a CDN edge IP never shows as a country; every other non-country list (private, tor,
 * google, ...) is ignored. Lists with reverse_match are skipped.
 *
 * The CIDRs of one address family are flattened into sorted, non-overlapping ranges (CIDRs are nested or disjoint,
 * so the most specific one wins) and adjacent ranges of the same result are merged. A lookup is one binary search.
 * IPv6 is kept at /64 granularity (the upper 64 bits), which is finer than any country assignment needs; a longer
 * prefix counts as its /64.
 */
class GeoIpTable internal constructor(
    /** Range starts, ascending, as signed-comparable keys (see [key4]/[key6]). */
    private val starts: LongArray,
    private val ends: LongArray,
    /** Index into [codes]; [ANYCAST] for "no reliable location". */
    private val values: ShortArray,
    private val codes: Array<String>,
) {
    val size: Int get() = starts.size

    /** Lower-case ISO code for [key], [ANYCAST_CODE] for an anycast CDN range, or null when not listed. */
    internal fun lookupKey(key: Long): String? {
        var lo = 0
        var hi = starts.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= key) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (found < 0 || key > ends[found]) return null
        val v = values[found].toInt()
        return if (v == ANYCAST) ANYCAST_CODE else codes[v]
    }

    companion object {
        internal const val ANYCAST = -2
        internal const val ANYCAST_CODE = "*"

        /** Provider lists whose ranges are anycast or edge networks: their location says nothing about the server. */
        val ANYCAST_LISTS = setOf(
            "CLOUDFLARE", "CLOUDFRONT", "FASTLY", "AKAMAI", "GCORE", "BUNNYCDN", "CDN", "ARVANCLOUD", "DERAKCLOUD",
        )

        /** IPv4 address (as unsigned 32-bit value) to a table key. */
        fun key4(ipv4: Long): Long = ipv4 and 0xFFFF_FFFFL

        /** Upper 64 bits of an IPv6 address to a signed-comparable key (unsigned order kept). */
        fun key6(upper64: Long): Long = upper64 xor Long.MIN_VALUE

        /**
         * Reads [input] (a geoip.dat stream) and builds the table of one family: [ipv6] false for IPv4, true for IPv6.
         * The stream is read once, front to back, and is not closed here.
         */
        fun parse(input: InputStream, ipv6: Boolean): GeoIpTable {
            val reader = ProtoReader(input.buffered(1 shl 16))
            val codeIndex = LinkedHashMap<String, Int>()
            val builder = RangeBuilder()
            while (true) {
                val tag = reader.readTagOrEnd() ?: break
                if (tag.field == 1 && tag.wireType == 2) {
                    val len = reader.readVarint()
                    readEntry(reader, reader.position + len, ipv6, codeIndex, builder)
                } else {
                    reader.skip(tag.wireType)
                }
            }
            return builder.build(codeIndex.keys.toTypedArray())
        }

        private fun readEntry(
            reader: ProtoReader,
            end: Long,
            ipv6: Boolean,
            codeIndex: MutableMap<String, Int>,
            builder: RangeBuilder,
        ) {
            var value: Int? = null
            var skipEntry = false
            val pending = RangeBuilder()
            while (reader.position < end) {
                val tag = reader.readTag()
                when {
                    tag.field == 1 && tag.wireType == 2 -> {
                        val name = String(reader.readBytes(reader.readVarint().toInt()), Charsets.UTF_8).trim()
                        val upper = name.uppercase(Locale.ROOT)
                        value = when {
                            upper in ANYCAST_LISTS -> ANYCAST
                            upper.length == 2 && upper.all { it in 'A'..'Z' } ->
                                codeIndex.getOrPut(upper.lowercase(Locale.ROOT)) { codeIndex.size }
                            else -> null
                        }
                        if (value == null) skipEntry = true
                    }
                    tag.field == 2 && tag.wireType == 2 -> {
                        val cidrEnd = reader.position + reader.readVarint()
                        var ip: ByteArray? = null
                        var prefix = -1
                        while (reader.position < cidrEnd) {
                            val t = reader.readTag()
                            when {
                                t.field == 1 && t.wireType == 2 -> ip = reader.readBytes(reader.readVarint().toInt())
                                t.field == 2 && t.wireType == 0 -> prefix = reader.readVarint().toInt()
                                else -> reader.skip(t.wireType)
                            }
                        }
                        if (!skipEntry && ip != null && prefix >= 0) pending.addCidr(ip, prefix, ipv6, 0)
                    }
                    tag.field == 3 && tag.wireType == 0 -> if (reader.readVarint() != 0L) skipEntry = true
                    else -> reader.skip(tag.wireType)
                }
            }
            // The name may come after the CIDRs in a hand-made file: the value is applied once the entry is read.
            val v = value
            if (!skipEntry && v != null) builder.addAll(pending, v)
        }
    }
}

/** Growable parallel arrays of CIDR ranges; [build] flattens them into a [GeoIpTable]. */
internal class RangeBuilder {
    private var starts = LongArray(1024)
    private var ends = LongArray(1024)
    private var values = ShortArray(1024)
    var size = 0
        private set

    fun add(start: Long, end: Long, value: Int) {
        if (size == starts.size) {
            val n = size * 2
            starts = starts.copyOf(n)
            ends = ends.copyOf(n)
            values = values.copyOf(n)
        }
        starts[size] = start
        ends[size] = end
        values[size] = value.toShort()
        size++
    }

    fun addAll(other: RangeBuilder, value: Int) {
        for (i in 0 until other.size) add(other.starts[i], other.ends[i], value)
    }

    /** Adds one CIDR of the wanted family; others are ignored. */
    fun addCidr(ip: ByteArray, prefix: Int, ipv6: Boolean, value: Int) {
        if (!ipv6 && ip.size == 4) {
            val p = prefix.coerceIn(0, 32)
            var addr = 0L
            for (b in ip) addr = (addr shl 8) or (b.toLong() and 0xFF)
            val hostBits = 32 - p
            val mask = if (hostBits == 32) 0L else (0xFFFF_FFFFL shl hostBits) and 0xFFFF_FFFFL
            val start = addr and mask
            val end = start or (mask.inv() and 0xFFFF_FFFFL)
            add(GeoIpTable.key4(start), GeoIpTable.key4(end), value)
        } else if (ipv6 && ip.size == 16) {
            val p = prefix.coerceIn(0, 128).coerceAtMost(64)
            var upper = 0L
            for (i in 0 until 8) upper = (upper shl 8) or (ip[i].toLong() and 0xFF)
            val hostBits = 64 - p
            val mask = if (hostBits == 64) 0L else -1L shl hostBits
            val start = upper and mask
            val end = start or mask.inv()
            add(GeoIpTable.key6(start), GeoIpTable.key6(end), value)
        }
    }

    fun build(codes: Array<String>): GeoIpTable {
        if (size == 0) return GeoIpTable(LongArray(0), LongArray(0), ShortArray(0), codes)
        sortByStartThenLargest()
        // Sweep: CIDRs are nested or disjoint, so a stack of open ranges gives the innermost value at each point.
        val outS = LongArray(size * 2 + 1)
        val outE = LongArray(size * 2 + 1)
        val outV = ShortArray(size * 2 + 1)
        var n = 0
        fun emit(s: Long, e: Long, v: Short) {
            if (s > e) return
            if (n > 0 && outV[n - 1] == v && outE[n - 1] != Long.MAX_VALUE && outE[n - 1] + 1 == s) {
                outE[n - 1] = e
            } else {
                outS[n] = s; outE[n] = e; outV[n] = v; n++
            }
        }
        val stackEnd = LongArray(130)
        val stackVal = ShortArray(130)
        var depth = 0
        var cursor = Long.MIN_VALUE
        var cursorDone = false // true when cursor passed Long.MAX_VALUE
        for (i in 0 until size) {
            val s = starts[i]
            val e = ends[i]
            while (depth > 0 && stackEnd[depth - 1] < s) {
                val te = stackEnd[depth - 1]
                if (!cursorDone && cursor <= te) emit(cursor, te, stackVal[depth - 1])
                if (te == Long.MAX_VALUE) cursorDone = true else cursor = maxOf(cursor, te + 1)
                depth--
            }
            if (depth > 0 && !cursorDone && cursor < s) emit(cursor, s - 1, stackVal[depth - 1])
            if (!cursorDone) cursor = maxOf(cursor, s)
            if (depth == stackEnd.size) continue // deeper nesting than a CIDR tree allows: ignore
            stackEnd[depth] = e
            stackVal[depth] = values[i]
            depth++
        }
        while (depth > 0) {
            val te = stackEnd[depth - 1]
            if (!cursorDone && cursor <= te) emit(cursor, te, stackVal[depth - 1])
            if (te == Long.MAX_VALUE) cursorDone = true else cursor = maxOf(cursor, te + 1)
            depth--
        }
        return GeoIpTable(outS.copyOf(n), outE.copyOf(n), outV.copyOf(n), codes)
    }

    /** Heap sort of the parallel arrays: start ascending, then end descending (the outer range first). */
    private fun sortByStartThenLargest() {
        fun less(a: Int, b: Int): Boolean =
            starts[a] < starts[b] || (starts[a] == starts[b] && ends[a] > ends[b])

        fun swap(a: Int, b: Int) {
            val s = starts[a]; starts[a] = starts[b]; starts[b] = s
            val e = ends[a]; ends[a] = ends[b]; ends[b] = e
            val v = values[a]; values[a] = values[b]; values[b] = v
        }

        fun siftDown(startIndex: Int, endExclusive: Int) {
            var root = startIndex
            while (true) {
                var child = 2 * root + 1
                if (child >= endExclusive) return
                if (child + 1 < endExclusive && less(child, child + 1)) child++
                if (less(root, child)) {
                    swap(root, child)
                    root = child
                } else {
                    return
                }
            }
        }
        for (i in size / 2 - 1 downTo 0) siftDown(i, size)
        for (end in size - 1 downTo 1) {
            swap(0, end)
            siftDown(0, end)
        }
    }
}

/** Minimal streaming protobuf reader: varints and length-delimited fields, with the position counted. */
internal class ProtoReader(private val input: InputStream) {
    data class Tag(val field: Int, val wireType: Int)

    var position = 0L
        private set

    private fun readByte(): Int {
        val b = input.read()
        if (b < 0) throw EOFException()
        position++
        return b
    }

    fun readTagOrEnd(): Tag? {
        val first = input.read()
        if (first < 0) return null
        position++
        var result = (first and 0x7F).toLong()
        var shift = 7
        var b = first
        while (b and 0x80 != 0) {
            b = readByte()
            result = result or ((b and 0x7F).toLong() shl shift)
            shift += 7
        }
        return Tag((result ushr 3).toInt(), (result and 7).toInt())
    }

    fun readTag(): Tag = readTagOrEnd() ?: throw EOFException()

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            val b = readByte()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
        throw IllegalStateException("bad varint")
    }

    fun readBytes(len: Int): ByteArray {
        require(len in 0..(1 shl 24)) { "bad length" }
        val out = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = input.read(out, off, len - off)
            if (r < 0) throw EOFException()
            off += r
        }
        position += len
        return out
    }

    fun skipBytes(len: Long) {
        var left = len
        while (left > 0) {
            val s = input.skip(left)
            if (s <= 0) {
                readByte()
                left--
            } else {
                left -= s
                position += s
            }
        }
    }

    fun skip(wireType: Int) {
        when (wireType) {
            0 -> readVarint()
            1 -> skipBytes(8)
            2 -> skipBytes(readVarint())
            5 -> skipBytes(4)
            else -> throw IllegalStateException("unsupported wire type $wireType")
        }
    }
}
