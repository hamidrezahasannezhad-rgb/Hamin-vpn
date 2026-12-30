package com.v2ray.ang.hamin.geo

import java.io.InputStream

/**
 * HAMIN: country of a server from its *literal* IP address, offline. A host name is never resolved here (no DNS
 * query leaves the device for this; see [parseLiteral]), so the caller falls back to the name-based country.
 *
 * Tables are built lazily, one per address family, on the first lookup of that family, from [source] (the
 * geoip.dat the core uses), then kept; results are cached per address. Thread-safe. When the data is missing or
 * unreadable every lookup returns null and the app behaves as before.
 */
class GeoIpCountry(private val source: () -> InputStream?) {
    private val lock = Any()
    private var v4: GeoIpTable? = null
    private var v6: GeoIpTable? = null
    private var v4Failed = false
    private var v6Failed = false
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > CACHE_SIZE
    }

    /**
     * Lower-case ISO 3166-1 alpha-2 code of [address] when it is an IP literal listed in the data; null for a host
     * name, a private/reserved address, an anycast CDN range, an unlisted address, or when the data is unavailable.
     */
    fun countryOf(address: String?): String? {
        val literal = parseLiteral(address) ?: return null
        val cacheKey = literal.cacheKey
        synchronized(lock) { cache[cacheKey] }?.let { return it.ifEmpty { null } }
        val table = table(literal.ipv6) ?: return null
        val code = table.lookupKey(literal.key)?.takeIf { it != GeoIpTable.ANYCAST_CODE }
        synchronized(lock) { cache[cacheKey] = code.orEmpty() }
        return code
    }

    private fun table(ipv6: Boolean): GeoIpTable? = synchronized(lock) {
        if (ipv6) {
            v6 ?: if (v6Failed) null else load(true).also { if (it == null) v6Failed = true else v6 = it }
        } else {
            v4 ?: if (v4Failed) null else load(false).also { if (it == null) v4Failed = true else v4 = it }
        }
    }

    private fun load(ipv6: Boolean): GeoIpTable? = try {
        source()?.use { GeoIpTable.parse(it, ipv6) }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /** A parsed IP literal: the family and the table key (IPv4 value, or the upper 64 bits of IPv6). */
    data class Literal(val ipv6: Boolean, val key: Long, val cacheKey: String)

    companion object {
        private const val CACHE_SIZE = 2048

        /**
         * Parses an IPv4 dotted quad or an IPv6 literal (optionally in brackets, with an embedded IPv4 tail or a
         * zone id). Pure string parsing: never a DNS lookup. Returns null for anything else.
         */
        fun parseLiteral(raw: String?): Literal? {
            if (raw.isNullOrBlank()) return null
            var s = raw.trim()
            if (s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length - 1)
            parseV4(s)?.let { return Literal(false, GeoIpTable.key4(it), "4:$it") }
            if (!s.contains(':')) return null
            val zone = s.indexOf('%')
            if (zone >= 0) s = s.substring(0, zone)
            val words = parseV6(s) ?: return null
            var upper = 0L
            for (i in 0 until 4) upper = (upper shl 16) or words[i].toLong()
            // IPv4-mapped (::ffff:a.b.c.d) addresses are looked up as IPv4.
            if (words[0] == 0 && words[1] == 0 && words[2] == 0 && words[3] == 0 && words[4] == 0 && words[5] == 0xFFFF) {
                val v4 = (words[6].toLong() shl 16) or words[7].toLong()
                return Literal(false, GeoIpTable.key4(v4), "4:$v4")
            }
            return Literal(true, GeoIpTable.key6(upper), "6:$upper")
        }

        private fun parseV4(s: String): Long? {
            val parts = s.split('.')
            if (parts.size != 4) return null
            var v = 0L
            for (p in parts) {
                if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
                if (p.length > 1 && p[0] == '0') return null // no octal-looking forms
                val n = p.toInt()
                if (n > 255) return null
                v = (v shl 8) or n.toLong()
            }
            return v
        }

        private fun parseV6(s: String): IntArray? {
            if (s.isEmpty() || s.count { it == ':' } < 2 && !s.contains("::")) return null
            val doubleColon = s.indexOf("::")
            if (doubleColon >= 0 && s.indexOf("::", doubleColon + 1) >= 0) return null
            val head = if (doubleColon >= 0) s.substring(0, doubleColon) else s
            val tail = if (doubleColon >= 0) s.substring(doubleColon + 2) else ""
            val headWords = words(head) ?: return null
            val tailWords = words(tail) ?: return null
            val total = headWords.size + tailWords.size
            if (doubleColon < 0 && total != 8) return null
            if (doubleColon >= 0 && total > 7) return null
            val out = IntArray(8)
            headWords.forEachIndexed { i, w -> out[i] = w }
            tailWords.forEachIndexed { i, w -> out[8 - tailWords.size + i] = w }
            return out
        }

        /** Hex groups of one side of "::"; a dotted IPv4 tail counts as two groups. */
        private fun words(part: String): List<Int>? {
            if (part.isEmpty()) return emptyList()
            val groups = part.split(':')
            val out = ArrayList<Int>(8)
            groups.forEachIndexed { i, g ->
                if (i == groups.size - 1 && g.contains('.')) {
                    val v4 = parseV4(g) ?: return null
                    out += ((v4 ushr 16) and 0xFFFF).toInt()
                    out += (v4 and 0xFFFF).toInt()
                } else {
                    if (g.isEmpty() || g.length > 4 || !g.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                    out += g.toInt(16)
                }
            }
            return out
        }
    }
}
