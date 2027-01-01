package com.v2ray.ang

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * HAMIN SECURITY-01: the confirmation strings the mission added are translated in every language folder of the app, with
 * the same format arguments as the default, so a translation can neither crash String.format nor leave a host list out.
 */
class Security01TranslationsTest {

    private val keys = listOf(
        "external_import_title",
        "external_import_message",
        "external_import_subscriptions",
        "external_import_profiles",
        "external_import_other",
        "external_import_confirm",
        "direct_fetch_title",
        "direct_fetch_message",
        "direct_fetch_confirm",
    )

    private val formatArgument = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z]""")

    private fun strings(file: File): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) }
            .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
    }

    private fun arguments(text: String) = formatArgument.findAll(text).map { it.value }.sorted().toList()

    @Test
    fun everyLanguageHasTheSecurity01StringsWithTheSameArguments() {
        val res = File("src/main/res")
        assertTrue(res.isDirectory, "${res.absolutePath} is where the unit tests run from")
        val default = strings(File(res, "values/strings.xml"))
        val locales = res.listFiles()!!
            .filter { it.isDirectory && it.name.startsWith("values-") && File(it, "strings.xml").isFile }
            .sortedBy { it.name }
        assertTrue(locales.size >= 12, "language folders found: ${locales.map { it.name }}")
        for (folder in locales) {
            val translated = strings(File(folder, "strings.xml"))
            for (key in keys) {
                val text = translated[key]
                assertTrue(!text.isNullOrBlank(), "${folder.name} has no $key")
                assertEquals(arguments(default.getValue(key)), arguments(text!!), "${folder.name}/$key format arguments")
            }
        }
    }
}
