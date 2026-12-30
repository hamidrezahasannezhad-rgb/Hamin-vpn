package com.v2ray.ang.hamin

import com.v2ray.ang.AppConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/**
 * HAMIN 2.5.1: OS backup off for sensitive data, and the network security config of release builds
 * (docs/hamin/SECURITY_BACKUP_AND_NETWORK.md). Reads the sources from the module folder the unit tests run in.
 */
class PlatformSecurityConfigTest {

    private val android = "http://schemas.android.com/apk/res/android"

    private fun xml(path: String): Element {
        val f = File(path)
        assertTrue(f.isFile, "${f.absolutePath} is where the unit tests run from")
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(f).documentElement
    }

    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

    private val application: Element by lazy { xml("src/main/AndroidManifest.xml").children("application").single() }

    @Test fun manifest_osBackupOff_withRulesForBothPaths() {
        assertEquals("false", application.getAttributeNS(android, "allowBackup"))
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
        assertEquals("@xml/backup_rules", application.getAttributeNS(android, "fullBackupContent"))
        // Cleartext policy is the network security config's alone.
        assertEquals("", application.getAttributeNS(android, "usesCleartextTraffic"))
        assertEquals("@xml/network_security_config", application.getAttributeNS(android, "networkSecurityConfig"))
    }

    private val allDomains31 = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    private fun excludedEverything(section: Element, domains: Set<String>) {
        assertTrue(section.children("include").isEmpty(), "no include in <${section.tagName}>")
        val excluded = section.children("exclude").filter { it.getAttribute("path") == "." }.map { it.getAttribute("domain") }.toSet()
        assertEquals(domains, excluded, "<${section.tagName}> excludes every domain")
    }

    @Test fun dataExtractionRules_cloudAndDeviceTransferExcludeEverything_noCrossPlatform() {
        val root = xml("src/main/res/xml/data_extraction_rules.xml")
        excludedEverything(root.children("cloud-backup").single(), allDomains31)
        // An omitted <device-transfer> would mean "transfer everything" on Android 12+.
        excludedEverything(root.children("device-transfer").single(), allDomains31)
        // Android 16 QPR2 cross-platform (iOS) transfer is opt-in: it must stay absent.
        assertTrue(root.children("cross-platform-transfer").isEmpty())
    }

    @Test fun fullBackupContent_excludesEverything() {
        excludedEverything(xml("src/main/res/xml/backup_rules.xml"), setOf("root", "file", "database", "sharedpref", "external"))
    }

    private val nsc: Element by lazy { xml("src/main/res/xml/network_security_config.xml") }

    private fun Element.trustSources(): Set<String> =
        children("trust-anchors").flatMap { it.children("certificates") }.map { it.getAttribute("src") }.toSet()

    @Test fun nsc_releaseTrustsSystemCasOnly_userCasOnlyInDebugOverrides() {
        val base = nsc.children("base-config").single()
        assertEquals(setOf("system"), base.trustSources())
        nsc.children("domain-config").forEach { assertFalse("user" in it.trustSources(), "no user CAs in a domain-config") }
        assertEquals(setOf("system", "user"), nsc.children("debug-overrides").single().trustSources())
    }

    private fun domainConfig(cleartext: Boolean): List<Pair<String, Boolean>> =
        nsc.children("domain-config").filter { it.getAttribute("cleartextTrafficPermitted") == cleartext.toString() }
            .flatMap { it.children("domain") }.map { it.textContent.trim() to (it.getAttribute("includeSubdomains") == "true") }

    private fun covered(host: String, rules: List<Pair<String, Boolean>>): Boolean =
        rules.any { (d, sub) -> host == d || (sub && host.endsWith(".$d")) }

    @Test fun nsc_builtInHostsAreHttpsOnly_loopbackAllowed() {
        val denied = domainConfig(false)
        listOf(
            AppConfig.APP_API_URL, AppConfig.GITHUB_URL, AppConfig.GITHUB_RAW_URL, AppConfig.GEOIP_ONLY_CN_PRIVATE_URL,
            AppConfig.IP_API_URL, AppConfig.PSIPHON_SERVERS_URL,
            "https://objects.githubusercontent.com/x", "https://release-assets.githubusercontent.com/x",
        ).forEach { url ->
            val host = URI(url).host
            assertTrue(covered(host, denied), "$host must be HTTPS-only")
        }
        // Connection-test hosts stay open to http:// (users set e.g. http://www.gstatic.com/generate_204).
        listOf(AppConfig.DELAY_TEST_URL, AppConfig.DELAY_TEST_URL2, "http://cp.cloudflare.com/").forEach { url ->
            assertFalse(covered(URI(url).host, denied), "${URI(url).host} must not be HTTPS-only")
        }
        val loopback = domainConfig(true)
        assertTrue(covered("127.0.0.1", loopback))
        assertTrue(covered("localhost", loopback))
    }
}
