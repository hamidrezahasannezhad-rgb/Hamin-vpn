package com.v2ray.ang.ui.mobile.hamin

import java.util.Locale

/**
 * HAMIN: the country a config *declares* in its name (remarks), only when that is unambiguous.
 *
 * Sources, in order: a flag emoji (two regional-indicator symbols), a full country name (English or Persian),
 * or a delimited upper-case ISO code from a conservative list. When a name carries two different countries
 * (as a relay "IR → DE"), or nothing reliable, the result is null: the UI then shows no flag rather than a guess.
 * The server address is never used (a host name or IP says nothing reliable about the exit location without a
 * GeoIP database, which the app does not ship).
 */
object CountryResolver {

    private const val REGIONAL_A = 0x1F1E6
    private const val REGIONAL_Z = 0x1F1FF

    /** Lower-case ISO 3166-1 alpha-2 code declared in [remarks], or null. */
    fun fromRemarks(remarks: String?): String? {
        if (remarks.isNullOrBlank()) return null
        flagCodes(remarks).let { flags ->
            if (flags.size == 1) return flags.first()
            if (flags.size > 1) return null
        }
        val byName = nameCodes(remarks)
        if (byName.size == 1) return byName.first()
        if (byName.size > 1) return null
        val byCode = isoTokenCodes(remarks)
        return if (byCode.size == 1) byCode.first() else null
    }

    /** Distinct countries named by flag emojis in [text]. */
    internal fun flagCodes(text: String): Set<String> {
        val result = linkedSetOf<String>()
        val cps = text.codePoints().toArray()
        var i = 0
        while (i < cps.size - 1) {
            val a = cps[i]
            val b = cps[i + 1]
            if (a in REGIONAL_A..REGIONAL_Z && b in REGIONAL_A..REGIONAL_Z) {
                val code = "" + ('a' + (a - REGIONAL_A)) + ('a' + (b - REGIONAL_A))
                result += if (code == "uk") "gb" else code
                i += 2
            } else {
                i++
            }
        }
        return result
    }

    private val englishNames: List<Pair<String, String>> = listOf(
        "united arab emirates" to "ae", "united kingdom" to "gb", "united states" to "us", "south africa" to "za",
        "south korea" to "kr", "hong kong" to "hk", "saudi arabia" to "sa", "czech republic" to "cz",
        "netherlands" to "nl", "holland" to "nl", "germany" to "de", "france" to "fr", "turkey" to "tr",
        "türkiye" to "tr", "turkiye" to "tr", "england" to "gb", "britain" to "gb", "america" to "us", "usa" to "us",
        "canada" to "ca", "finland" to "fi", "sweden" to "se", "russia" to "ru", "emirates" to "ae", "uae" to "ae",
        "japan" to "jp", "singapore" to "sg", "iran" to "ir", "poland" to "pl", "switzerland" to "ch",
        "austria" to "at", "spain" to "es", "italy" to "it", "armenia" to "am", "kazakhstan" to "kz",
        "lithuania" to "lt", "latvia" to "lv", "estonia" to "ee", "romania" to "ro", "bulgaria" to "bg",
        "hungary" to "hu", "czechia" to "cz", "ukraine" to "ua", "ireland" to "ie", "australia" to "au",
        "korea" to "kr", "india" to "in", "brazil" to "br", "iraq" to "iq", "qatar" to "qa", "bahrain" to "bh",
        "kuwait" to "kw", "norway" to "no", "denmark" to "dk", "belgium" to "be", "portugal" to "pt",
        "greece" to "gr", "cyprus" to "cy", "moldova" to "md", "serbia" to "rs", "azerbaijan" to "az",
        "indonesia" to "id", "malaysia" to "my", "thailand" to "th", "vietnam" to "vn", "china" to "cn",
        "taiwan" to "tw", "afghanistan" to "af", "pakistan" to "pk", "egypt" to "eg", "mexico" to "mx",
        "argentina" to "ar", "slovakia" to "sk", "slovenia" to "si", "croatia" to "hr", "luxembourg" to "lu",
        "iceland" to "is", "belarus" to "by", "israel" to "il", "georgia" to "ge", "oman" to "om",
    ).sortedByDescending { it.first.length }

    private val persianNames: List<Pair<String, String>> = listOf(
        "امارات متحده عربی" to "ae", "آفریقای جنوبی" to "za", "کره جنوبی" to "kr", "هنگ کنگ" to "hk",
        "هنگ‌کنگ" to "hk", "عربستان" to "sa", "آلمان" to "de", "هلند" to "nl", "فرانسه" to "fr", "ترکیه" to "tr",
        "انگلستان" to "gb", "انگلیس" to "gb", "بریتانیا" to "gb", "آمریکا" to "us", "امریکا" to "us",
        "کانادا" to "ca", "فنلاند" to "fi", "سوئد" to "se", "روسیه" to "ru", "امارات" to "ae", "ژاپن" to "jp",
        "سنگاپور" to "sg", "ایران" to "ir", "لهستان" to "pl", "سوئیس" to "ch", "اتریش" to "at",
        "اسپانیا" to "es", "ایتالیا" to "it", "ارمنستان" to "am", "گرجستان" to "ge", "قزاقستان" to "kz",
        "لیتوانی" to "lt", "لتونی" to "lv", "استونی" to "ee", "رومانی" to "ro", "بلغارستان" to "bg",
        "مجارستان" to "hu", "اوکراین" to "ua", "ایرلند" to "ie", "استرالیا" to "au", "برزیل" to "br",
        "عراق" to "iq", "قطر" to "qa", "بحرین" to "bh", "کویت" to "kw", "نروژ" to "no", "دانمارک" to "dk",
        "بلژیک" to "be", "پرتغال" to "pt", "یونان" to "gr", "قبرس" to "cy", "مولداوی" to "md",
        "صربستان" to "rs", "آذربایجان" to "az", "اندونزی" to "id", "مالزی" to "my", "تایلند" to "th",
        "ویتنام" to "vn", "تایوان" to "tw", "افغانستان" to "af", "پاکستان" to "pk", "مصر" to "eg",
        "مکزیک" to "mx", "آرژانتین" to "ar", "اسلواکی" to "sk", "اسلوونی" to "si", "کرواسی" to "hr",
        "لوکزامبورگ" to "lu", "ایسلند" to "is", "بلاروس" to "by", "هندوستان" to "in",
    ).sortedByDescending { it.first.length }

    /** Distinct countries named in full in [text]; a name must stand as a word of its own. */
    internal fun nameCodes(text: String): Set<String> {
        val result = linkedSetOf<String>()
        var rest = text.lowercase(Locale.ROOT)
        englishNames.forEach { (name, code) ->
            val match = wordRegex(name).find(rest)
            if (match != null) {
                result += code
                rest = rest.replace(wordRegex(name), " ")
            }
        }
        persianNames.forEach { (name, code) ->
            if (persianWordRegex(name).containsMatchIn(rest)) {
                result += code
                rest = rest.replace(persianWordRegex(name), " ")
            }
        }
        return result
    }

    private val wordRegexCache = HashMap<String, Regex>()
    private fun wordRegex(word: String): Regex = synchronized(wordRegexCache) {
        wordRegexCache.getOrPut(word) { Regex("(?<![\\p{L}])" + Regex.escape(word) + "(?![\\p{L}])") }
    }

    private val persianRegexCache = HashMap<String, Regex>()
    private fun persianWordRegex(word: String): Regex = synchronized(persianRegexCache) {
        persianRegexCache.getOrPut(word) { Regex("(?<![\\p{L}])" + Regex.escape(word) + "(?![\\p{L}])") }
    }

    /**
     * Upper-case two-letter codes, delimited by non-letters, from a list that leaves out codes that are also
     * common English words or abbreviations (AT, BE, IN, IS, IT, NO, ME, MY, TO, DO, ...).
     */
    private val safeIsoCodes = setOf(
        "US", "UK", "GB", "DE", "NL", "FR", "FI", "SE", "TR", "AE", "CA", "JP", "SG", "HK", "RU", "PL", "CH",
        "ES", "IR", "KZ", "LT", "LV", "EE", "RO", "BG", "HU", "CZ", "UA", "IE", "AU", "KR", "TW", "BR", "MX",
        "ZA", "DK", "PT", "GR", "CY", "LU", "MD", "RS", "HR", "SI", "SK", "IQ", "QA", "BH", "KW", "SA", "AZ",
        "VN", "TH", "CN", "IL", "EG", "PK", "AF", "GE",
    )
    private val isoTokenRegex = Regex("(?<![\\p{L}])([A-Z]{2})(?![\\p{L}])")

    internal fun isoTokenCodes(text: String): Set<String> =
        isoTokenRegex.findAll(text)
            .map { it.groupValues[1] }
            .filter { it in safeIsoCodes }
            .map { if (it == "UK") "gb" else it.lowercase(Locale.ROOT) }
            .toCollection(linkedSetOf())

    /** The flag emoji of an ISO code, for countries without a bundled flag image. */
    fun flagEmoji(code: String): String {
        if (code.length != 2) return ""
        val upper = code.uppercase(Locale.ROOT)
        val first = Character.toChars(REGIONAL_A + (upper[0] - 'A'))
        val second = Character.toChars(REGIONAL_A + (upper[1] - 'A'))
        return String(first) + String(second)
    }

    /** Localized display name of an ISO code. */
    fun displayName(code: String, locale: Locale = Locale.getDefault()): String {
        val upper = code.uppercase(Locale.ROOT)
        return runCatching { Locale("", upper).getDisplayCountry(locale) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: upper
    }
}
