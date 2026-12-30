package com.v2ray.ang.vm

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.hamin.v3.select.TestHistory
import com.v2ray.ang.hamin.v3.select.TestSample
import com.v2ray.ang.ui.mobile.hamin.CountryResolver
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** HAMIN: where the shown country of a config comes from. */
enum class CountrySource { GeoIp, Name, None }

/** HAMIN: a config's shown country and where it came from. */
data class ResolvedCountry(val code: String?, val source: CountrySource)

/** HAMIN: health of a config as its last real test left it. Timeout is not told apart: the core reports -1 for both. */
enum class ConfigHealth { Available, Failed, Testing, Untested }

/** HAMIN: one config as the Servers tab, the Home card and the map show it. Built from stored data only. */
data class ConfigEntry(
    val guid: String,
    val profile: ProfileItem,
    val remarks: String,
    val subscriptionId: String,
    val subscriptionName: String,
    val protocol: String,
    val transport: String,
    val security: String,
    /**
     * ISO code shown for the config: from an offline GeoIP lookup of a literal server IP when listed, otherwise the
     * one declared in the name ([CountryResolver]); null when neither is reliable. See [countrySource].
     */
    val countryCode: String?,
    /** >0 delay in ms, <0 failed, 0 untested. */
    val delayMillis: Long,
    /** When the last result was stored (ms since epoch); 0 when unknown (results stored before HAMIN kept the time). */
    val testedAt: Long,
    val favorite: Boolean,
    /** HAMIN: recent test results, oldest first (see [TestHistory]); scored by "connect best". */
    val history: List<TestSample> = emptyList(),
    /** HAMIN: the country the name declares ([CountryResolver]), kept for the "declared vs. measured exit" check. */
    val nameCountryCode: String? = countryCode,
    val countrySource: CountrySource = if (countryCode != null) CountrySource.Name else CountrySource.None,
) {
    fun health(testing: Set<String>): ConfigHealth = when {
        guid in testing -> ConfigHealth.Testing
        delayMillis > 0L -> ConfigHealth.Available
        delayMillis < 0L -> ConfigHealth.Failed
        else -> ConfigHealth.Untested
    }

    /** Address and port, for display and for the share/QR dialogs; empty for complex types. */
    val endpoint: String
        get() = if (profile.configType.isComplexType()) "" else listOfNotNull(
            profile.server?.takeIf { it.isNotBlank() },
            profile.serverPort?.takeIf { it.isNotBlank() }
        ).joinToString(":")
}

data class CatalogSubscription(val id: String, val name: String, val enabled: Boolean, val url: String)

/** HAMIN: progress of a bulk test started from the HAMIN UI. Counts only what the service reported. */
data class TestProgressState(
    val total: Int,
    val done: Int,
    val ok: Int,
    val failed: Int,
    val onlyTcp: Boolean,
)

data class CatalogState(
    val loaded: Boolean = false,
    val entries: List<ConfigEntry> = emptyList(),
    val subscriptions: List<CatalogSubscription> = emptyList(),
    val testing: Set<String> = emptySet(),
    val progress: TestProgressState? = null,
) {
    fun entry(guid: String?): ConfigEntry? = if (guid.isNullOrEmpty()) null else entries.firstOrNull { it.guid == guid }
}

/**
 * HAMIN: every stored config across all subscriptions, read lazily (only once a HAMIN screen asks, see [activate]),
 * through [source], so the main screen's group tabs and their tests are untouched. Test results are coalesced and
 * applied in batches so thousands of results do not recompose the list thousands of times.
 */
internal class ConfigCatalog(
    private val source: MainDataSource,
    private val scope: CoroutineScope,
    /** Offline country of a literal IP (never a DNS lookup); null when unknown. */
    private val geoLookup: (String) -> String? = { null },
) {
    private val _state = MutableStateFlow(CatalogState())
    val state: StateFlow<CatalogState> = _state.asStateFlow()

    @Volatile
    private var active = false
    private var loadJob: Job? = null
    private val pendingLock = Any()
    private val pending = LinkedHashMap<String, Pair<Long, Long>>()
    private val pendingKinds = HashMap<String, Boolean>()
    private var flushJob: Job? = null
    private val loadMutex = Mutex()

    fun activate() {
        if (active) return
        active = true
        reload()
    }

    fun reload() {
        if (!active) return
        loadJob?.cancel()
        loadJob = scope.launch(Dispatchers.IO) {
            try {
                loadMutex.withLock { load() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "HAMIN: failed to read the config catalog", error)
                _state.update { it.copy(loaded = true) }
            }
        }
    }

    private suspend fun load() {
        val favorites = source.getFavoriteGuids()
        val subs = source.getSubscriptions().filter { it.guid.isNotEmpty() }
        val catalogSubs = subs.map {
            CatalogSubscription(it.guid, it.subscription.remarks, it.subscription.enabled, it.subscription.url)
        }
        val names = catalogSubs.associate { it.id to it.name }
        val seen = HashSet<String>()
        val entries = ArrayList<ConfigEntry>()
        subs.forEach { sub ->
            currentCoroutineContext().ensureActive()
            source.getServerGuidList(sub.guid).forEach { guid ->
                if (seen.add(guid)) {
                    val profile = source.decodeServerConfig(guid)
                    if (profile != null) {
                        val aff = source.decodeAffiliationInfo(guid)
                        entries += buildEntry(
                            guid = guid,
                            profile = profile,
                            subscriptionName = names[profile.subscriptionId.ifEmpty { sub.guid }] ?: sub.subscription.remarks,
                            delayMillis = aff?.testDelayMillis ?: 0L,
                            testedAt = aff?.testTimeMillis ?: 0L,
                            favorite = guid in favorites,
                            history = TestHistory.decode(aff?.recentResults),
                        )
                    }
                }
            }
        }
        val applied = synchronized(pendingLock) { applyPending(entries) }
        _state.update { it.copy(loaded = true, entries = applied, subscriptions = catalogSubs) }
        applyGeoCountries(applied)
    }

    /**
     * Second step of a load: the offline GeoIP country of configs with a literal IP. The list is shown first with the
     * names' countries, since the first lookup reads the GeoIP data (once per process).
     */
    private suspend fun applyGeoCountries(entries: List<ConfigEntry>) {
        val geo = HashMap<String, ResolvedCountry>()
        for (e in entries) {
            currentCoroutineContext().ensureActive()
            val server = if (e.profile.configType.isComplexType()) null else e.profile.server
            if (server.isNullOrBlank() || com.v2ray.ang.hamin.geo.GeoIpCountry.parseLiteral(server) == null) continue
            val resolved = resolveCountry(server, e.nameCountryCode, geoLookup)
            if (resolved.code != e.countryCode || resolved.source != e.countrySource) geo[e.guid] = resolved
        }
        if (geo.isEmpty()) return
        _state.update { s ->
            s.copy(entries = s.entries.map { e -> geo[e.guid]?.let { e.copy(countryCode = it.code, countrySource = it.source) } ?: e })
        }
    }

    private fun applyPending(entries: List<ConfigEntry>): List<ConfigEntry> {
        if (pending.isEmpty()) return entries
        return entries.map { e -> pending[e.guid]?.let { (d, t) -> withResult(e, d, t, pendingKinds[e.guid]) } ?: e }
    }

    /** Marks [guids] as testing, clears their shown result, and starts counting a bulk test. */
    fun onTestStarted(guids: Collection<String>, onlyTcp: Boolean) {
        val set = guids.toHashSet()
        synchronized(pendingLock) {
            pending.clear()
            pendingKinds.clear()
        }
        currentRealKind = !onlyTcp
        _state.update { s ->
            s.copy(
                entries = s.entries.map { if (it.guid in set && (it.delayMillis != 0L || it.testedAt != 0L)) it.copy(delayMillis = 0L, testedAt = 0L) else it },
                testing = set,
                progress = TestProgressState(total = set.size, done = 0, ok = 0, failed = 0, onlyTcp = onlyTcp)
            )
        }
    }

    /** One result reported by the test service; applied in a batch shortly after. */
    fun onTestResult(guid: String, delayMillis: Long) {
        val now = System.currentTimeMillis()
        synchronized(pendingLock) {
            pending[guid] = delayMillis to now
            pendingKinds[guid] = currentRealKind
        }
        if (flushJob?.isActive == true) return
        flushJob = scope.launch {
            delay(FLUSH_MS)
            flush()
        }
    }

    private fun flush() {
        val (batch, kinds) = synchronized(pendingLock) {
            val copy = LinkedHashMap(pending)
            val kindCopy = HashMap(pendingKinds)
            pending.clear()
            pendingKinds.clear()
            copy to kindCopy
        }
        if (batch.isEmpty()) return
        _state.update { s ->
            val entries = s.entries.map { e -> batch[e.guid]?.let { (d, t) -> withResult(e, d, t, kinds[e.guid]) } ?: e }
            val ok = batch.values.count { it.first > 0L }
            val failed = batch.size - ok
            s.copy(
                entries = entries,
                testing = if (s.testing.isEmpty()) s.testing else s.testing - batch.keys,
                progress = s.progress?.let { p ->
                    p.copy(done = (p.done + batch.size).coerceAtMost(p.total), ok = p.ok + ok, failed = p.failed + failed)
                }
            )
        }
    }

    /**
     * The bulk test ended (finished or cancelled): nothing is marked testing any more; the counts stay visible
     * until the next test or [dismissProgress].
     */
    fun onTestsEnded() {
        flushJob?.cancel()
        flush()
        _state.update { it.copy(testing = emptySet()) }
    }

    fun dismissProgress() {
        _state.update { it.copy(progress = null) }
    }

    fun setFavorite(guid: String, favorite: Boolean) {
        scope.launch(Dispatchers.IO) {
            val current = source.getFavoriteGuids().toMutableSet()
            if (favorite) current += guid else current -= guid
            if (source.setFavoriteGuids(current)) {
                _state.update { s -> s.copy(entries = s.entries.map { if (it.guid == guid) it.copy(favorite = favorite) else it }) }
            }
        }
    }

    /** Kind of the bulk test in progress: true for real delay, false for TCP. */
    @Volatile
    private var currentRealKind = true

    companion object {
        private const val FLUSH_MS = 400L

        /**
         * HAMIN country order: a literal IP in the config -> offline GeoIP; a host name is not resolved (no DNS lookup
         * of its own, for privacy) -> the country the name declares; else none.
         */
        internal fun resolveCountry(server: String?, nameCode: String?, geoLookup: (String) -> String?): ResolvedCountry {
            val literal = server?.trim()?.takeIf { com.v2ray.ang.hamin.geo.GeoIpCountry.parseLiteral(it) != null }
            val geo = literal?.let { runCatching { geoLookup(it) }.getOrNull() }
            return when {
                geo != null -> ResolvedCountry(geo, CountrySource.GeoIp)
                nameCode != null -> ResolvedCountry(nameCode, CountrySource.Name)
                else -> ResolvedCountry(null, CountrySource.None)
            }
        }

        /** [e] with a new result; a result of known kind is also added to its in-memory history, as storage does. */
        internal fun withResult(e: ConfigEntry, delayMillis: Long, testedAt: Long, real: Boolean?): ConfigEntry =
            e.copy(
                delayMillis = delayMillis,
                testedAt = testedAt,
                history = if (real == null) e.history else TestHistory.append(e.history, TestSample(delayMillis, testedAt, real), testedAt),
            )

        fun buildEntry(
            guid: String,
            profile: ProfileItem,
            subscriptionName: String,
            delayMillis: Long,
            testedAt: Long,
            favorite: Boolean,
            history: List<TestSample> = emptyList(),
            geoLookup: (String) -> String? = { null },
        ): ConfigEntry {
            val type = profile.configType
            val transport = if (type.isComplexType() || type == EConfigType.AETHER) "" else profile.network.orEmpty()
                .ifBlank { if (type == EConfigType.HYSTERIA2 || type == EConfigType.WIREGUARD) "udp" else "tcp" }
            val security = if (type.isComplexType()) "" else profile.security.orEmpty().let {
                if (it.equals("tls", true) && profile.insecure == true) "tls (insecure)" else it
            }
            val nameCode = CountryResolver.fromRemarks(profile.remarks)
            val country = resolveCountry(
                server = if (type.isComplexType()) null else profile.server,
                nameCode = nameCode,
                geoLookup = geoLookup,
            )
            return ConfigEntry(
                guid = guid,
                profile = profile,
                remarks = profile.remarks,
                subscriptionId = profile.subscriptionId,
                subscriptionName = subscriptionName,
                protocol = type.name,
                transport = transport,
                security = security,
                countryCode = country.code,
                delayMillis = delayMillis,
                testedAt = testedAt,
                favorite = favorite,
                history = history,
                nameCountryCode = nameCode,
                countrySource = country.source,
            )
        }
    }
}
