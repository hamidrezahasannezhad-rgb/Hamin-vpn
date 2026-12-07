package com.v2ray.ang.core.aether

import com.v2ray.ang.enums.AetherKeyKind
import java.util.Base64

/**
 * HAMIN Aether Lab: the pure side of a WARP key registration with the pinned core's `--register`.
 *
 * The arguments themselves are built by the existing, UI-backed [com.v2ray.ang.core.AetherKeys.arguments] (kind,
 * --api-address/--api-sni/--api-host, fragment, ECH, the TLS fingerprint); this does not build them a second time. It
 * checks a built list against the pinned core ([checkArguments]), decides whether a registration is needed at all
 * without replacing keys that are still good ([decide]), reads what the core says while it registers ([parseLine],
 * [outcome]), and checks the identity files it writes ([checkIdentity]). Every text it returns is redacted.
 *
 * Formats, from aether/src at d58f9d56:
 * - lib.rs:1100-1135: the words --register takes and the identities each registers.
 * - lib.rs:1153-1230: one "[+] <label> identity ready: device=<id> ipv4=<a> ipv6=<b>" per identity, labels
 *   "wireguard", "wireguard inner", "masque", "masque inner", "gool", in that order, then
 *   "[+] identities ready: <labels joined by ', '>".
 * - lib.rs:984,1001,1059,1068,3075,3079: "loaded existing <warp|masque> identity from <path>" / "loaded the gool
 *   wireguard identity from <path>" when a file was kept, "provisioned and saved new <warp|masque> identity to <path>" /
 *   "gool wireguard identity registered and saved to <path>" when one was made.
 * - lib.rs:1040: "[-] the saved masque identity was refused: <reason>"; lib.rs:993,1094: a fresh account replaces a
 *   refused one unless AETHER_REPROVISION=0.
 * - error.rs + main.rs: a failing run ends with "Error: <Variant>(\"…\")" on stderr.
 * - config.rs:10-31: the identity file (TOML): device_id, access_token, cert_pem, key_pem, cert_issued_at, ipv4, ipv6,
 *   wg_private_key and wg_peer_public_key (base64 of 32 bytes each, config.rs:77-78), client_id, organization, ...
 */
object AetherRegistrationManager {

    /** The identity labels the core logs, with the file the app keeps each in (core/AetherIdentityManager.kt:42-54). */
    enum class Identity(val label: String, val file: String, val masque: Boolean) {
        WIREGUARD("wireguard", "aether-wg.toml", false),
        WIREGUARD_INNER("wireguard inner", "aether-wg-secondary.toml", false),
        MASQUE("masque", "aether-masque.toml", true),
        MASQUE_INNER("masque inner", "aether-masque-secondary.toml", true),
        GOOL("gool", "aether-masque-gool.toml", false);

        companion object {
            fun ofLabel(label: String): Identity? = entries.find { it.label == label.trim() }
            fun ofFile(file: String): Identity? = entries.find { it.file == file }
        }
    }

    /** The identities a registration of [kind] makes, in the core's order (lib.rs:1100-1135, 1181-1206). */
    fun identitiesOf(kind: AetherKeyKind): List<Identity> = when (kind) {
        AetherKeyKind.ALL -> Identity.entries
        AetherKeyKind.WIREGUARD -> listOf(Identity.WIREGUARD)
        AetherKeyKind.MASQUE -> listOf(Identity.MASQUE)
        AetherKeyKind.GOOL -> listOf(Identity.WIREGUARD, Identity.WIREGUARD_INNER)
        AetherKeyKind.MIM -> listOf(Identity.MASQUE, Identity.MASQUE_INNER)
        AetherKeyKind.WG_OVER_MASQUE -> listOf(Identity.MASQUE, Identity.GOOL)
    }

    // ---------------------------------------------------------------- arguments

    data class ArgumentCheck(val kind: AetherKeyKind?, val errors: List<String>, val warnings: List<String>) {
        val ok: Boolean get() = errors.isEmpty() && kind != null
    }

    /**
     * Whether [arguments] are a registration the pinned core runs: every option known to it, a --register with a word
     * it takes (the last one counts, as cli.rs sets an environment variable per option), no value that reads as an
     * option. Options that do not bear on a registration (a scan mode, a peer, ...) are warnings: the core ignores them
     * there (lib.rs:116 returns before any scan).
     */
    fun checkArguments(arguments: List<String>): ArgumentCheck {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        AetherCapabilityRegistry.problemOf(arguments)?.let { errors += it }
        var i = 0
        var word: String? = null
        while (i < arguments.size) {
            val flag = arguments[i]
            val takesValue = AetherCapabilityRegistry.KNOWN_FLAGS[flag]
            if (takesValue == null) {
                i++
                continue
            }
            val value = if (takesValue) arguments.getOrNull(i + 1) else null
            if (flag == "--register") word = value
            if (value != null && value.startsWith("-") && flag != "--tls-ciphers") errors += "value of $flag starts with '-'"
            if (flag !in AetherCapabilityRegistry.REGISTRATION_FLAGS) warnings += "$flag has no effect on a registration"
            i += if (takesValue) 2 else 1
        }
        val kind = AetherKeyKind.ofRegister(word)
        when {
            word == null -> errors += "no --register"
            kind == null -> errors += "--register takes masque, wg, gool, gool-classic, mim or all, not '$word'"
        }
        if ("--tor-reverse" in arguments && "--psiphon-reverse" in arguments) {
            errors += "--tor-reverse and --psiphon-reverse both want to carry the registration" // lib.rs:1155-1161
        }
        return ArgumentCheck(kind, errors.map { AetherRedactor.redact(it)!! }, warnings)
    }

    // ---------------------------------------------------------------- keep or replace

    /** What a key file holds now, as [checkIdentity] reads it. */
    data class IdentityCheck(val identity: Identity, val present: Boolean, val problems: List<String>) {
        val valid: Boolean get() = present && problems.isEmpty()
    }

    sealed interface Decision {
        /** Every key [kind] needs is there and valid, and no replacement was asked: nothing runs. */
        data class KeepExisting(val kind: AetherKeyKind) : Decision

        /**
         * Run a registration of [kind]. [keep] are the valid files of it that must survive: the app's renewal
         * (AetherIdentityManager.renew) registers into an empty folder, so these are to be copied there first, where
         * the core keeps a file it finds (lib.rs:1148: "An identity file already there is kept, never replaced").
         * [replace] lists the files that will be new.
         */
        data class Register(val kind: AetherKeyKind, val keep: List<Identity>, val replace: List<Identity>) : Decision
    }

    /**
     * Whether to register keys of [kind] given what the folder holds now ([current], one entry per file; a file missing
     * from it counts as absent). Without [replaceExisting], a valid key is never replaced: only the missing or broken
     * ones are registered. With it, every key of [kind] is new — the explicit "get new keys" action.
     */
    fun decide(kind: AetherKeyKind, current: List<IdentityCheck>, replaceExisting: Boolean): Decision {
        val wanted = identitiesOf(kind)
        if (replaceExisting) return Decision.Register(kind, keep = emptyList(), replace = wanted)
        val valid = current.filter { it.valid }.map { it.identity }.toSet()
        val missing = wanted.filter { it !in valid }
        if (missing.isEmpty()) return Decision.KeepExisting(kind)
        return Decision.Register(kind, keep = wanted.filter { it in valid }, replace = missing)
    }

    /**
     * The kind that registers exactly the files [decision] replaces, so that a renewal which writes every file of the
     * kind it runs (AetherIdentityManager.renew) leaves the kept ones alone; null when no kind does (for example only
     * the inner MASQUE key is missing: --register mim would also make a new outer key). Null means: ask the user to
     * replace explicitly, never replace silently.
     */
    fun narrowedKind(decision: Decision.Register): AetherKeyKind? {
        if (decision.keep.isEmpty()) return decision.kind
        val wanted = decision.replace.toSet()
        return AetherKeyKind.entries.firstOrNull { identitiesOf(it).toSet() == wanted }
    }

    /** [arguments] with the word after their last --register set to [kind]'s. */
    fun withKind(arguments: List<String>, kind: AetherKeyKind): List<String> {
        val at = arguments.lastIndexOf("--register")
        if (at < 0 || at + 1 >= arguments.size) return listOf("--register", kind.register) + arguments.filterIndexed { i, _ -> i != at }
        return arguments.toMutableList().also { it[at + 1] = kind.register }
    }

    // ---------------------------------------------------------------- identity files

    private val tomlLine = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$""")

    /** The string fields of an identity file, as the core writes it with toml (single-line or multi-line strings). */
    internal fun parseToml(text: String): Map<String, String> {
        val fields = mutableMapOf<String, String>()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val match = tomlLine.matchEntire(lines[i].trim())
            i++
            if (match == null) continue
            val key = match.groupValues[1]
            val raw = match.groupValues[2].trim()
            val value: String? = when {
                raw.startsWith("\"\"\"") || raw.startsWith("'''") -> {
                    val quote = raw.substring(0, 3)
                    val body = StringBuilder(raw.substring(3))
                    while (!body.contains(quote) && i < lines.size) body.append('\n').append(lines[i++])
                    val end = body.indexOf(quote)
                    if (end < 0) null else body.substring(0, end).removePrefix("\n").let { if (quote == "\"\"\"") unescape(it) else it }
                }

                raw.startsWith("\"") -> raw.drop(1).let { rest ->
                    val end = closingQuote(rest)
                    if (end < 0) null else unescape(rest.substring(0, end))
                }

                raw.startsWith("'") -> raw.drop(1).substringBefore("'", missingDelimiterValue = "\u0000").takeUnless { it == "\u0000" }
                else -> raw.substringBefore('#').trim()
            }
            if (value != null) fields.putIfAbsent(key, value)
        }
        return fields
    }

    private fun closingQuote(text: String): Int {
        var escaped = false
        for ((index, c) in text.withIndex()) {
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> return index
            }
        }
        return -1
    }

    private fun unescape(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (val n = text[i + 1]) {
                    'n' -> append('\n')
                    't' -> append('\t')
                    'r' -> append('\r')
                    '"' -> append('"')
                    '\\' -> append('\\')
                    else -> append('\\').append(n)
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }

    private fun decodesTo32(value: String?): Boolean = try {
        value != null && Base64.getDecoder().decode(value.trim()).size == 32
    } catch (_: IllegalArgumentException) {
        false
    }

    /**
     * What is wrong with [text], the content of [identity]'s file, as the core would load it (config.rs:73-99): a
     * device id and a token, and both WireGuard keys base64 of 32 bytes. A MASQUE identity without its certificate is
     * reported too: the core would enrol one on its next run (lib.rs:1062-1070), which needs the API, so it is not a
     * key ready to use. Problems name fields, never values. Null [text] means the file is absent.
     */
    fun checkIdentity(identity: Identity, text: String?): IdentityCheck {
        if (text == null) return IdentityCheck(identity, present = false, problems = listOf("absent"))
        val f = parseToml(text)
        val problems = buildList {
            if (f["device_id"].isNullOrBlank()) add("device_id missing")
            if (f["access_token"].isNullOrBlank()) add("access_token missing")
            if (f["ipv4"] == null) add("ipv4 missing")
            if (f["ipv6"] == null) add("ipv6 missing")
            if (!decodesTo32(f["wg_private_key"])) add("wg_private_key is not base64 of 32 bytes")
            if (!decodesTo32(f["wg_peer_public_key"])) add("wg_peer_public_key is not base64 of 32 bytes")
            if (identity.masque) {
                if (f["cert_pem"].isNullOrBlank()) add("cert_pem missing")
                if (f["key_pem"].isNullOrBlank()) add("key_pem missing")
            }
        }
        return IdentityCheck(identity, present = true, problems = problems)
    }

    // ---------------------------------------------------------------- output

    sealed interface Event {
        data class IdentityReady(val identity: Identity?, val label: String, val deviceId: String, val ipv4: String, val ipv6: String) : Event
        data class AllReady(val labels: List<String>) : Event
        data class KeptExisting(val kind: String) : Event
        data class Provisioned(val kind: String) : Event
        data class Refused(val reason: String) : Event
        data class ThroughCarrier(val carrier: String) : Event
        data class Failed(val kind: String, val detail: String) : Event
    }

    private val identityReady = Regex("""\[\+] (wireguard inner|wireguard|masque inner|masque|gool) identity ready: device=(\S*) ipv4=(\S*) ipv6=(\S*)""")
    private val allReady = Regex("""\[\+] identities ready: (.*)$""")
    private val kept = Regex("""loaded (?:existing (warp|masque) identity|the (gool) wireguard identity) from """)
    private val provisioned = Regex("""(?:provisioned and saved new (warp|masque) identity|(gool) wireguard identity registered and saved) to """)
    private val refused = Regex("""the saved masque identity was refused: (.*)$""")
    private val carrier = Regex("""the identities are registered through (tor|psiphon)""")
    private val failure = Regex("""^\s*Error: (\w+)(?:\((.*)\))?\s*$""")

    /** One line of the core's output read as an event, or null when it says nothing a registration tracks. */
    fun parseLine(line: String): Event? {
        identityReady.find(line)?.let { m ->
            val (label, device, v4, v6) = m.destructured
            return Event.IdentityReady(Identity.ofLabel(label), label, device, v4, v6)
        }
        allReady.find(line)?.let { m -> return Event.AllReady(m.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }) }
        kept.find(line)?.let { m -> return Event.KeptExisting(m.groupValues[1].ifEmpty { m.groupValues[2] }) }
        provisioned.find(line)?.let { m -> return Event.Provisioned(m.groupValues[1].ifEmpty { m.groupValues[2] }) }
        refused.find(line)?.let { return Event.Refused(AetherRedactor.redact(it.groupValues[1])!!) }
        carrier.find(line)?.let { return Event.ThroughCarrier(it.groupValues[1]) }
        failure.find(line)?.let { m ->
            return Event.Failed(m.groupValues[1], AetherRedactor.redact(AetherRedactor.unescapeDebug(m.groupValues[2]))!!)
        }
        return null
    }

    sealed interface Outcome {
        data class Registered(val identities: List<Event.IdentityReady>, val keptExisting: Int, val provisioned: Int) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    /**
     * How a registration of [kind] ended, from its output [lines]: registered only when the core said every identity
     * of [kind] is ready, in a final "identities ready" line naming exactly those. A run that ended without it (a
     * timeout, a cancellation, an error) failed, with the core's error when it gave one; the detail is redacted.
     */
    fun outcome(kind: AetherKeyKind, lines: List<String>): Outcome {
        val events = lines.mapNotNull(::parseLine)
        events.filterIsInstance<Event.Failed>().lastOrNull()?.let { return Outcome.Failed("${it.kind}: ${it.detail}") }
        val all = events.filterIsInstance<Event.AllReady>().lastOrNull()
            ?: return Outcome.Failed("the core did not report the identities ready")
        val expected = identitiesOf(kind).map { it.label }
        if (all.labels != expected) return Outcome.Failed("the core reported ${all.labels} where $expected were asked for")
        val ready = events.filterIsInstance<Event.IdentityReady>()
        if (ready.map { it.label } != expected) return Outcome.Failed("identity lines ${ready.map { it.label }} do not match $expected")
        if (ready.any { it.deviceId.isBlank() }) return Outcome.Failed("an identity was reported without a device id")
        return Outcome.Registered(
            ready,
            keptExisting = events.count { it is Event.KeptExisting },
            provisioned = events.count { it is Event.Provisioned },
        )
    }
}
