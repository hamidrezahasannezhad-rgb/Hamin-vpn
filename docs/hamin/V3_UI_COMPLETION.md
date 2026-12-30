# HAMIN 2.5.1 — UI completion pass (branch `hamin/v3-ui-completion`)

Base: `origin/hamin/v3-integration` @ `6b74145d`. Version set to **2.5.1**, `haminVersionCodeBase = 769` (owner's
decision: this delivery ships as 2.5.1, not 3.0.0). Published codes: playstore `4_000_000 + 769 = 4000769` for every ABI;
F-Droid `5_000_000 + 100 × 769 + ABI code` (arm64-v8a 5076901, armeabi-v7a 5076902, x86_64 5076903, x86 5076904,
universal 5076900). Signing config untouched.
Nothing merged, tagged, released or run in CI. All checks below are local sandbox checks; nothing here has been
installed on a phone.

## 1. Connect best (Servers tab and Home)

**What the user sees.** Servers tab: a bolt button in the header and "Connect best of shown (N)" in the test menu.
Home: a "Connect best" button under the destination card. A card shows the steps (testing N → connecting, attempt
k of n → checking the connection → connected / failed / stopped) with Cancel; failures say why (empty view, test did
not finish, nothing passed the real-delay test, the best k configs failed to connect or carry data).

**Scope.** Servers: exactly the configs shown (subscription chip, health filter, protocol, search). With the
Favourites filter on, favourites are ranked first. Home: every config.

**Flow** (`hamin/v3/select/BestConnector.kt`, driven by `MainViewModel.connectBest`):
1. Plan a bounded round (`BestServerSelector.planTests`, max 40): past real successes first (best past score first),
   then untested ones, then the ones whose last real test failed.
2. Real-delay test through the existing test service (`testServers(..., onlyTcp = false)` →
   `CoreTestService`/`RealPingWorkerService`: the user's concurrency setting, per-profile timeouts, cancelable).
   The round is capped at 120 s; on timeout it is cancelled and what came in is ranked.
3. Rank (`BestServerSelector.rank`). Select and start through the Activity (VPN permission dialog) via a command
   channel collected in `HaminRoot` (`SelectServer`, then `ToggleService` when stopped; a running service restarts on
   selection as before). Wait for the core's start result (45 s).
4. Post-connect verify with the app's existing connection test through the tunnel (`testCurrentServerRealPing`,
   real delay > 0; 2 tries, 15 s each).
5. On a failed start or check, the next candidate; at most 3 attempts. Cancel stops the round; a connection already
   made stays.

**Scoring — not ping-only** (`hamin/v3/select/BestServerSelector.kt`). Eligible only when the newest *real* delay
result is a success from this round (TCP-only success never qualifies). Score:

| Part | Weight / rule | Source |
|---|---|---|
| Real delay | 45 × (1 − d/3000), d = 0.6 × fresh + 0.4 × median of last ≤5 successes | test history |
| Consistency | 35 × smoothed success rate (Laplace), each result weighted 0.5^(age/24 h) | test history |
| Jitter | 15 × (1 − j/500); unknown (< 3 successes) = neutral 7.5 | `JitterEstimator` (v3 health) |
| Recent failures | −6 per real failure, −3 per TCP failure in the last 24 h, max −18 | test history |
| Weak connection | −8 if d > 800 ms, −5 if jitter > 200 ms, −5 if success < 80 % (≥ 3 results) | `HealthThresholds` (v3 health) |
| Network memory | +10 × memory score/100 (half when it needs revalidation); −15 for a slow real-traffic route | `NetworkMemory.rank` for this network + day part |
| Age | samples older than 7 days ignored; older samples weigh less | `TestHistory.MAX_AGE_MILLIS` |

Ties: lower delay, then guid (deterministic). The V3 auto-optimizer (`AutoOptimizer`/`LabEngine`) acts on a running
connection's variables, not on picking among configs, so it is not used for this choice.

**Test history** (`hamin/v3/select/TestHistory.kt`): last 8 results per profile (`r|t:delay:epochSeconds`), stored in
`ServerAffiliationInfo.recentResults` (new nullable field; old records and PattNG backups read as empty, PattNG ignores
the field). Written by `MmkvManager.encodeServerTestDelayMillis(guid, delay, realDelay)` from `CoreTestService` (kind
from the request) and `SubscriptionUpdateService` (real). Clearing the last result before a test keeps the history.
The catalog mirrors new results in memory (de-duplicated against the stored copy).

## 2. Offline GeoIP country

**Data.** The `geoip.dat` the app already ships for Xray routing (vendored snapshot `ci/geo/geoip.dat`,
FDeghy/Iran-v2ray-rules 202612061537, see `ci/geo/PROVENANCE.md`; inside the CI-built AAR's assets). Its licences and
attribution are those already recorded for that file; no new database is bundled and nothing is downloaded. At run
time the copy in the user asset folder (refreshed by the existing geo updater) is used when present, else the
packaged asset (`hamin/geo/HaminGeoIp.kt`).

**Lookup** (`hamin/geo/GeoIpTable.kt`, `GeoIpCountry.kt`). Streaming protobuf parse of `GeoIPList`, one table per
address family, built lazily on the first lookup of that family and kept. Only two-letter country lists are used;
anycast CDN lists (Cloudflare, CloudFront, Fastly, Akamai, Gcore, BunnyCDN, CDN, ArvanCloud, DerakCloud) mark their
ranges "no reliable location"; other provider lists and reverse-match lists are ignored. CIDRs are flattened into sorted
non-overlapping ranges (most specific wins), adjacent equal ranges merged, then binary search; per-address LRU cache
(2048). IPv6 at /64 granularity (upper 64 bits). Snapshot: 250 country lists, ~515k IPv4 and ~507k IPv6 CIDRs; the
vendored-file unit test parses the IPv4 table in ~0.5 s on the sandbox JVM (device time: to be measured).

**Order** (`ConfigCatalog.resolveCountry`): literal IP in the config → GeoIP; host name → **not resolved** (no DNS
query of its own; no existing step stores a resolved address) → the country the name declares (`CountryResolver`) →
none. IP literals are parsed by hand (IPv4, IPv6 incl. `::`, brackets, zone id, IPv4-mapped); no `InetAddress` call.
The list is shown first with the name-based countries; GeoIP results replace them once looked up.

**UI.** Server cards, the Home picker rows and the Home destination card show flag + localized country; a GeoIP
country is marked "(by IP)" / "(از روی IP)". Country sort, country search and the country menu use the same value.
The "declared vs. measured exit" warning keeps using the name's country (`ConfigEntry.nameCountryCode`).

## 3. Encrypted backup & restore

**Format v2** (`hamin/v3/backup/EncryptedBackup.kt`, javax.crypto only):
`"HAMINBKP"` | version 2 | kdf 1 (PBKDF2-HMAC-SHA256) | iterations (u32 BE, written 600 000) | salt 16 (random) |
nonce 12 (random) | AES-256-GCM ciphertext + 128-bit tag. The 42-byte header is GCM associated data. A file asking for
fewer than 100 000 or more than 10 000 000 iterations is refused. v1 (`"HAMINBKP1"`, 120k, no AAD; never shipped)
still decrypts. No password is stored; derived keys and plaintext buffers are wiped; password arrays are wiped by the
view model after use.

**UI** (`ui/mobile/BackupActivity.kt`, `vm/BackupViewModel.kt`). Backup to file, Share and WebDAV upload first ask for
a password + confirmation with a local strength hint (min 8 characters) and the note that a forgotten password cannot
be recovered; "No password" keeps the plain zip. Encrypted files are named `HAMIN VPN_<date>.hbk`; WebDAV uploads the
encrypted file under the usual remote name. Restore (file or WebDAV) detects the format by its first bytes: an
encrypted file asks for its password; a wrong password or damaged file shows "Wrong password, or the file is damaged.
Nothing was restored." and asks again; decryption completes before anything is restored, then the usual preview,
safety copy and undo follow. Plain HAMIN / PattNG / v2rayNG zips restore as before.

**WebDAV credentials.** A plain backup now leaves out the WebDAV password (removed from the snapshot copy only, not from
live data). An encrypted backup keeps it. Restoring a plain backup keeps this device's WebDAV password when the restored
server URL and user name match.

**TV.** The TV backup screen keeps plain backups; an encrypted file is refused with a message to restore it from the
phone screen (password entry with a remote is not provided).

**Selective backup** (settings / configs / subscriptions only): not done. The backup is the whole MMKV store
(`MMKV.backupAllToDirectory`), and the subscription lists, selected server and per-subscription profile order live in
the same `MAIN` store as other data; restoring only some stores would leave references between them inconsistent.
Doing it cleanly needs a key-level export format, which is out of scope here.

**Limits.** Compose text fields hold the password as a `String` while typing (immutable on the JVM, cannot be wiped);
the arrays derived from it are wiped. 600 000 PBKDF2 iterations take noticeable time on a phone (to be measured on A73).

## 4. Other items of the previous mission

| Item | Result |
|---|---|
| Map origin/exit | Checked: origin only from the consented direct IP check, exit only from the tunnelled IP lookup; country centroids only place a measured code on the drawing. No change needed. |
| Branding | Checked: no user-visible "v2rayNG"/"PattNG" in any `strings.xml` locale or manifest label; the app name is HAMIN VPN everywhere. The only remaining mention is the upstream credit in About (`HaminBuildInfo.UPSTREAM_BASE`) and the "v2rayNG-family backup" wording, kept deliberately (GPL credit / compatibility). TV layouts stay inherited (KNOWN_ISSUES #9). |
| Persian UI | `values-fa` has all 983 translatable keys of `values` (0 missing); 12 are intentionally identical (technical terms, "HAMIN AI"). All new strings have fa. Numbers formatted through string resources already use Persian digits in Persian; the subscription chip counts on the Servers tab now do too. |
| AMOLED | Hamin screens and inherited Compose screens already use true black background/surface in theme mode 3. The window background now follows the Compose scheme (no navy flash behind transitions/IME on AMOLED). TV stays as before. |
| Android 16 | Edge-to-edge: `BaseComponentActivity` calls `enableEdgeToEdge()`, Hamin tabs pad status bars. Predictive back: only AndroidX `BackHandler`/`OnBackPressedDispatcher`, no `onBackPressed` overrides. FGS: VPN/proxy/test services declare `specialUse` with subtypes; `POST_NOTIFICATIONS` declared. PendingIntents: all `FLAG_IMMUTABLE`. Exported: launcher activities, URL-scheme activity, boot receiver and QS tile (system-permission protected); others not exported. 16 KB pages: every arm64-v8a `.so` in the CI test APK of run 52509627998 has ELF LOAD alignment ≥ 16 KB (16384, Psiphon/lyrebird 65536); libs are stored compressed (`useLegacyPackaging = true`), so zip alignment does not apply. |

## 5. Needs the A73

- Connect best: VPN-permission first run, restart timing while connected, verify step against a real tunnel, cancel
  in each step, behaviour with hundreds of configs, Home and Servers scopes.
- GeoIP: first-load time and memory with the real 17 MB file; cards with IP configs; RTL label.
- Encrypted backup: export/import timing at 600k iterations; WebDAV upload/download of `.hbk`; wrong password;
  restore of an old PattNG zip; TV refusal message.
- AMOLED window background; Persian digits in chips.
