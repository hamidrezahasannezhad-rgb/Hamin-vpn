package com.v2ray.ang.util

/**
 * HAMIN SECURITY-01: the one place that takes secrets out of log text, before it is written (see [LogUtil]) and again
 * before the log screen shows, copies or exports it (see LogcatViewModel), which also covers the cores' own lines.
 * Pure JVM code, unit tested directly. The result is stable: sanitizing it again changes nothing.
 *
 * What goes, and what stays for diagnosis:
 *  - a config share link (vmess://, vless://, trojan://, ss://, hysteria2://, …) keeps only its scheme;
 *  - an http(s) URL keeps its scheme, host and port; user info, path, query and fragment are masked;
 *  - a PEM private key block is removed;
 *  - the value of a password, token, secret, auth, private key, pre-shared key, uuid or JSON "id" field is masked;
 *  - an Authorization or Proxy-Authorization credential is masked;
 *  - a UUID (the form of VMess/VLESS user ids) is masked. The app's own dash-less ids stay, since they carry no secret.
 * Error names, hosts, ports, status codes, timings and the rest of each line stay as they were.
 */
object LogSanitizer {

    const val MASK = "***"

    private val CONFIG_SCHEMES = listOf(
        "vmess", "vless", "trojan", "ss", "ssr", "socks", "socks4", "socks4a", "socks5", "hysteria", "hysteria2", "hy2",
        "tuic", "wireguard", "wg", "anytls", "juicity", "naive\\+https", "naive\\+quic", "brook", "masque", "xdrive",
        "shadowtls", "mieru", "snell", "sing-box", "v2rayng", "pattng", "aether", "psiphon", "warp"
    )

    private val PEM_PRIVATE_KEY = Regex(
        "-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z0-9 ]*PRIVATE KEY-----|$)"
    )

    private val CONFIG_LINK = Regex(
        "(?i)\\b(" + CONFIG_SCHEMES.joinToString("|") + ")://[^\\s\"'<>`]*"
    )

    private val HTTP_URL = Regex("(?i)\\b(https?)://([^\\s\"'<>`]+)")

    private val AUTH_HEADER = Regex(
        "(?i)\\b((?:proxy-)?authorization)(\\s*[:=]\\s*)(?:(basic|bearer|digest)\\s+)?([^\\s,;\"']+)"
    )

    private val SECRET_KEYS =
        "password|passwd|pwd|token|access_token|refresh_token|id_token|auth|auth_str|authstr|secret|secret_key|" +
            "secretkey|private_key|privatekey|private-key|pre_shared_key|presharedkey|pre-shared-key|psk|uuid|" +
            "obfs-password|obfs_password|api_key|apikey"

    /** key=value or key: value in free text or a query string. */
    private val KEY_VALUE = Regex("(?i)(?<![A-Za-z0-9_-])($SECRET_KEYS)(\\s*[=:]\\s*)(?![\\s\"'{\\[])([^\\s&,;\"'}\\]]+)")

    /** "key": "value" in JSON, including the "id" of a VMess/VLESS user. */
    private val JSON_VALUE = Regex("(?i)(\"(?:$SECRET_KEYS|id|user|username)\"\\s*:\\s*\")([^\"]*)(\")")

    private val UUID = Regex("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b")

    /** [text] with the secrets described above masked; null becomes "". */
    fun sanitize(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        var out = PEM_PRIVATE_KEY.replace(text, "[private key $MASK]")
        out = CONFIG_LINK.replace(out) { m -> "${m.groupValues[1].lowercase()}://$MASK" }
        out = HTTP_URL.replace(out) { m -> redactUrl(m.value) }
        out = AUTH_HEADER.replace(out) { m ->
            val scheme = m.groupValues[3].takeIf { it.isNotEmpty() }?.let { "$it " } ?: ""
            "${m.groupValues[1]}${m.groupValues[2]}$scheme$MASK"
        }
        out = JSON_VALUE.replace(out) { m -> "${m.groupValues[1]}$MASK${m.groupValues[3]}" }
        out = KEY_VALUE.replace(out) { m ->
            if (m.groupValues[3] == MASK) m.value else "${m.groupValues[1]}${m.groupValues[2]}$MASK"
        }
        out = UUID.replace(out, MASK)
        return out
    }

    /** Each line of [lines] sanitized, for the log screen and its copy and export. */
    fun sanitizeLines(lines: List<String>): List<String> = lines.map(::sanitize)

    /**
     * [url] as scheme://host[:port] with everything else masked, for a log line that needs to say which server was
     * asked: "https://sub.example.com/" followed by the mask. Not a URL: the mask alone.
     */
    fun redactUrl(url: String?): String {
        if (url.isNullOrBlank()) return MASK
        val text = url.trim()
        val schemeEnd = text.indexOf("://")
        if (schemeEnd <= 0) return MASK
        val scheme = text.substring(0, schemeEnd).lowercase()
        val rest = text.substring(schemeEnd + 3)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        val hostPort = authority.substringAfterLast('@')
        val hadUserInfo = authority.contains('@')
        val tail = rest.substring(authorityEnd)
        val keepsTail = tail.isNotEmpty() && tail != "/"
        val prefix = if (hadUserInfo) "$MASK@" else ""
        return "$scheme://$prefix$hostPort" + when {
            keepsTail -> "/$MASK"
            tail == "/" -> "/"
            else -> ""
        }
    }
}
