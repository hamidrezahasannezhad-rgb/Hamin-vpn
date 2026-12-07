package com.v2ray.ang.core.aether

/**
 * HAMIN Aether Lab: takes secrets out of any text the lab logs, shows or returns as an error detail. What counts as a
 * secret comes from the pinned core's identity file (aether/src/config.rs:10-31: access_token, key_pem, wg_private_key,
 * client_id), the WARP API's JSON answers (account.rs: "token", "private_key", "key"), the Authorization header the core
 * sends (account.rs:319) and the Zero Trust options that carry credentials (cli.rs:313-316). Public values (device id,
 * the WARP addresses, the peer's public key) stay, since they are what a user needs to tell keys apart.
 */
object AetherRedactor {

    const val MASK = "<redacted>"

    private val pemBlock = Regex("""-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\s\S]*?(-----END [A-Z0-9 ]*PRIVATE KEY-----|$)""")

    /** TOML or env style: access_token = "…", wg_private_key = '…', key_pem = """…""". */
    private val tomlSecret = Regex(
        """(?i)\b(access_token|wg_private_key|key_pem|client_id|private_key|secret|license|access_secret)(\s*=\s*)("{3}[\s\S]*?("{3}|$)|'{3}[\s\S]*?('{3}|$)|"[^"\n]*"?|'[^'\n]*'?|[^\s,;]+)""",
    )

    /** JSON style: "token": "…", "private_key": "…". */
    private val jsonSecret = Regex(
        """(?i)(\\?"(?:token|access_token|private_key|privateKey|key|secret|license|client_secret|wg_private_key|key_pem)\\?"\s*:\s*)(\\?)"[^"\\]*\\?"""",
    )

    private val bearer = Regex("""(?i)\b(Bearer)\s+[A-Za-z0-9._~+/=-]+""")

    private val secretFlagValue = Regex(
        """(${AetherCapabilityRegistry.SECRET_VALUE_FLAGS.joinToString("|") { Regex.escape(it) }})(\s+|=)("[^"]*"|'[^']*'|\S+)""",
    )

    /** [text] with every secret it holds replaced by [MASK]; null stays null. */
    fun redact(text: String?): String? = text?.let(::redactText)

    private fun redactText(text: String): String {
        var out = pemBlock.replace(text, MASK)
        out = tomlSecret.replace(out) { m -> "${m.groupValues[1]}${m.groupValues[2]}\"$MASK\"" }
        out = jsonSecret.replace(out) { m -> "${m.groupValues[1]}${m.groupValues[2]}\"$MASK${m.groupValues[2]}\"" }
        out = bearer.replace(out) { m -> "${m.groupValues[1]} $MASK" }
        out = secretFlagValue.replace(out) { m -> "${m.groupValues[1]}${m.groupValues[2]}$MASK" }
        return out
    }

    /** [arguments] as they may be shown: the value after an option of [AetherCapabilityRegistry.SECRET_VALUE_FLAGS] masked. */
    fun redactArguments(arguments: List<String>): List<String> =
        arguments.mapIndexed { i, word ->
            if (i > 0 && arguments[i - 1] in AetherCapabilityRegistry.SECRET_VALUE_FLAGS) MASK else redactText(word)
        }

    /**
     * The text of a Rust Debug string as main.rs prints an error ("Error: Api(\"...\")"): the surrounding quotes
     * removed and \" and \\ unescaped, so that the JSON inside reads as JSON.
     */
    fun unescapeDebug(text: String): String {
        val t = text.trim()
        if (!(t.length >= 2 && t.startsWith('"') && t.endsWith('"'))) return t
        return t.substring(1, t.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
    }

    /** Whether [text] still looks like it carries a secret; a guard for tests and for code that logs. */
    fun looksSecret(text: String): Boolean = redactText(text) != text
}
