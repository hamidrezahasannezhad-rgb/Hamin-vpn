package com.v2ray.ang.hamin.netlab.ipmanager

/** A service whose reachability through the tunnel is checked. */
data class ServiceTarget(
    val id: String,
    val displayName: String,
    val host: String,
    val port: Int = 443,
    /** Path requested with a plain, unauthenticated GET. No cookies, no credentials. */
    val path: String = "/",
    /** HTTP statuses that mean "the service answered as expected for an anonymous probe". */
    val expectedAnonymousStatuses: Set<Int> = setOf(200, 301, 302, 303, 307, 308),
    val userDefined: Boolean = false,
) {
    init {
        require(HOST.matches(host)) { "invalid hostname: $host" }
        require(port in 1..65535)
        require(path.startsWith("/"))
    }

    companion object {
        private val HOST = Regex("""(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+[a-zA-Z]{2,63}""")

        /**
         * Presets. Hostnames verified against Google's public docs (2026-12):
         *  - gemini.google.com: Gemini web app.
         *  - aistudio.google.com: Google AI Studio (also serves the Gemini API docs).
         *  - generativelanguage.googleapis.com: Gemini API base URL. An anonymous GET returns an
         *    auth/HTTP error by design, which still proves the API front end answered.
         */
        val GEMINI = ServiceTarget("gemini", "Gemini", "gemini.google.com")
        val AI_STUDIO = ServiceTarget("aistudio", "Google AI Studio", "aistudio.google.com")
        val GEMINI_API = ServiceTarget(
            "gemini-api", "Gemini API", "generativelanguage.googleapis.com", path = "/",
            expectedAnonymousStatuses = setOf(200, 400, 401, 403, 404),
        )
        val PRESETS = listOf(GEMINI, AI_STUDIO, GEMINI_API)

        fun userDefined(id: String, name: String, host: String, path: String = "/"): ServiceTarget =
            ServiceTarget(id, name, host.trim().lowercase(), path = path, userDefined = true)
    }
}

/** Raw outcome of one network step, produced by a [ServiceProbe] implementation. */
sealed class StepOutcome {
    data class Ok(val detail: String = "") : StepOutcome()
    data class Failed(val error: String, val kind: FailureKind) : StepOutcome()
    object NotRun : StepOutcome()
}

enum class FailureKind { TIMEOUT, REFUSED, RESET, NXDOMAIN, CERT_INVALID, OTHER }

data class HttpOutcome(val step: StepOutcome, val status: Int? = null, val finalHost: String? = null)

/**
 * Performs the raw steps through the tunnel. Implementation (Android) is separate; this
 * interface keeps the classification testable and engine-agnostic.
 */
interface ServiceProbe {
    fun resolve(host: String, family: IpFamily): StepOutcome
    fun tlsHandshake(host: String, port: Int, family: IpFamily): StepOutcome
    fun httpGet(target: ServiceTarget, family: IpFamily): HttpOutcome
}

enum class CheckState { PASS, FAIL, TIMEOUT, BLOCKED_SUSPECTED, NOT_TESTED, UNKNOWN }

enum class ServiceResponse {
    /** The service answered with a status expected for an anonymous probe. Says nothing about accounts. */
    RESPONDED_AS_EXPECTED,
    /** 401/403 on a target that normally answers anonymously: could be geo/IP block OR anything else. */
    ACCESS_DENIED_SIGNAL,
    /** 451, or redirect to a different host: a possible regional restriction signal, not proof. */
    RESTRICTION_SIGNAL,
    RATE_LIMITED,
    SERVER_ERROR,
    UNEXPECTED_STATUS,
    NO_RESPONSE,
    UNKNOWN,
}

/**
 * Whether the user's account may use the service. A network probe CANNOT determine this
 * (eligibility depends on account, age, region of the account, subscription, ToS), so the checker
 * always reports UNKNOWN. Kept as an enum so UI code has to handle it explicitly.
 */
enum class AccountEligibility { UNKNOWN }

data class FamilyResult(
    val family: IpFamily,
    val dns: CheckState,
    val tls: CheckState,
    val http: CheckState,
    val httpStatus: Int?,
    val response: ServiceResponse,
)

data class ServiceCompatibilityResult(
    val target: ServiceTarget,
    val ipv4: FamilyResult,
    val ipv6: FamilyResult,
    val accountEligibility: AccountEligibility = AccountEligibility.UNKNOWN,
    val summary: String,
)

/**
 * Classifies DNS, TLS, HTTP and service response separately per IP family. An HTTP 200 means
 * "the front end answered"; it is never presented as "you can use this service".
 */
class ServiceCompatibilityChecker(private val probe: ServiceProbe) {

    fun check(target: ServiceTarget, families: Set<IpFamily> = setOf(IpFamily.V4, IpFamily.V6)): ServiceCompatibilityResult {
        val v4 = if (IpFamily.V4 in families) checkFamily(target, IpFamily.V4) else notTested(IpFamily.V4)
        val v6 = if (IpFamily.V6 in families) checkFamily(target, IpFamily.V6) else notTested(IpFamily.V6)
        return ServiceCompatibilityResult(target, v4, v6, AccountEligibility.UNKNOWN, summarize(target, v4, v6))
    }

    private fun notTested(f: IpFamily) = FamilyResult(f, CheckState.NOT_TESTED, CheckState.NOT_TESTED, CheckState.NOT_TESTED, null, ServiceResponse.UNKNOWN)

    private fun checkFamily(t: ServiceTarget, f: IpFamily): FamilyResult {
        val dns = state(safe { probe.resolve(t.host, f) }, isDns = true)
        if (dns != CheckState.PASS) return FamilyResult(f, dns, CheckState.NOT_TESTED, CheckState.NOT_TESTED, null, ServiceResponse.UNKNOWN)
        val tls = state(safe { probe.tlsHandshake(t.host, t.port, f) }, isDns = false)
        if (tls != CheckState.PASS) return FamilyResult(f, dns, tls, CheckState.NOT_TESTED, null, ServiceResponse.NO_RESPONSE)
        val http = try { probe.httpGet(t, f) } catch (e: Exception) { HttpOutcome(StepOutcome.Failed(e.message ?: "error", FailureKind.OTHER)) }
        val httpState = if (http.status != null) CheckState.PASS else state(http.step, isDns = false)
        return FamilyResult(f, dns, tls, httpState, http.status, classify(t, http))
    }

    private inline fun safe(block: () -> StepOutcome): StepOutcome =
        try { block() } catch (e: Exception) { StepOutcome.Failed(e.message ?: "error", FailureKind.OTHER) }

    private fun state(o: StepOutcome, isDns: Boolean): CheckState = when (o) {
        is StepOutcome.Ok -> CheckState.PASS
        StepOutcome.NotRun -> CheckState.NOT_TESTED
        is StepOutcome.Failed -> when (o.kind) {
            FailureKind.TIMEOUT -> CheckState.TIMEOUT
            // A reset mid-handshake or a forged/invalid cert is a typical interference pattern, but not proof.
            FailureKind.RESET, FailureKind.CERT_INVALID -> CheckState.BLOCKED_SUSPECTED
            FailureKind.NXDOMAIN -> if (isDns) CheckState.FAIL else CheckState.UNKNOWN
            FailureKind.REFUSED, FailureKind.OTHER -> CheckState.FAIL
        }
    }

    internal fun classify(t: ServiceTarget, h: HttpOutcome): ServiceResponse {
        val s = h.status ?: return if (h.step is StepOutcome.Failed) ServiceResponse.NO_RESPONSE else ServiceResponse.UNKNOWN
        if (h.finalHost != null && !sameSite(h.finalHost, t.host)) return ServiceResponse.RESTRICTION_SIGNAL
        return when {
            s in t.expectedAnonymousStatuses -> ServiceResponse.RESPONDED_AS_EXPECTED
            s == 451 -> ServiceResponse.RESTRICTION_SIGNAL
            s == 401 || s == 403 -> ServiceResponse.ACCESS_DENIED_SIGNAL
            s == 429 -> ServiceResponse.RATE_LIMITED
            s in 500..599 -> ServiceResponse.SERVER_ERROR
            else -> ServiceResponse.UNEXPECTED_STATUS
        }
    }

    /** Redirects within the same registrable-ish domain (e.g. accounts.google.com for *.google.com) are normal. */
    private fun sameSite(a: String, b: String): Boolean {
        fun base(h: String) = h.lowercase().split('.').takeLast(2).joinToString(".")
        return base(a) == base(b)
    }

    private fun summarize(t: ServiceTarget, v4: FamilyResult, v6: FamilyResult): String {
        fun line(r: FamilyResult) = "${r.family}: DNS ${r.dns}, TLS ${r.tls}, HTTP ${r.http}${r.httpStatus?.let { " ($it)" } ?: ""}, response ${r.response}"
        return "${t.displayName} [${t.host}] — ${line(v4)}; ${line(v6)}. " +
            "Network reachability only: account eligibility and service authorisation are NOT determined by this check."
    }
}
