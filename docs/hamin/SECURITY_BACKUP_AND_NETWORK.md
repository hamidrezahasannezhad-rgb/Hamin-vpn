# HAMIN 2.5.1 — OS backup and network security decisions

Applies from 2.5.1 (branch `hamin/v3-ui-completion`). Tests: `PlatformSecurityConfigTest` (JVM, reads the sources).
Needs a real-device check before release: see "Device checks" at the end.

## 1. Android OS backup: off for all app data

### Decision
- `android:allowBackup="false"` (was `true`, inherited from v2rayNG/PattNG).
- `android:dataExtractionRules="@xml/data_extraction_rules"` (Android 12+): `<cloud-backup>` and `<device-transfer>`
  both exclude every domain (`root`, `file`, `database`, `sharedpref`, `external`, and the `device_*` ones).
- `android:fullBackupContent="@xml/backup_rules"` (Android 10–11; minSdk is 29): excludes every domain, a second
  guard should `allowBackup` ever be switched back on.
- No `<cross-platform-transfer>` section: Android 16 QPR2 Android→iOS transfer is opt-in, so it stays off.

### Why everything and not a partial list
All user data sits together and is sensitive as a whole:
- MMKV stores under `files/mmkv` (IDs `MAIN`, `PROFILE_FULL_CONFIG`, `SERVER_RAW`, `SERVER_AFF`, `SUB`, `ASSET`,
  `SETTING`): server profiles with UUIDs/passwords/keys, subscription URLs (usually carrying an access token),
  WebDAV URL, user name and password, local SOCKS/HTTP inbound credentials, routing and per-app settings.
- `files/` subfolders: Aether/Psiphon identity and state (keys), root-mode runtime, hev-tunnel config.
There is no subset that is both useful and safe to copy, so nothing is copied.

### Why the explicit device-transfer section
For apps targeting API 31+ (HAMIN targets 37), `allowBackup="false"` stops cloud backup but, on some vendors'
builds, not device-to-device (D2D) migration; and an omitted `<device-transfer>` section means "transfer
everything except cache/no_backup". The explicit all-exclude section covers both.
Sources: developer.android.com/about/versions/12/backup-restore,
developer.android.com/identity/data/autobackup, developer.android.com/guide/topics/manifest/application-element.

### What still works (unchanged)
In-app Backup & Restore does not use the Android backup framework (no `BackupAgent`/`BackupManager` anywhere):
- ZIP backup of the MMKV stores, encrypted `.hbk` (AES-256-GCM, PBKDF2-SHA256 600k), share, and WebDAV upload/
  restore read and write the app's own files directly, so these rules do not affect them.
- Moving to a new phone = make an in-app backup (encrypted recommended), restore it on the new phone.

### Upgrade effect
None on the installed data. After the update, Google backup simply stops taking new snapshots of HAMIN; an older
Google snapshot (from 2.5.0 or earlier) is not restored automatically by an update and expires per Google's policy.

## 2. Network security config (release builds)

Scope: the app's own Java/OkHttp/WebView requests. Not in scope: traffic carried through the tunnel by the
Xray/sing-box/Aether cores (native code) and the cores' own delay tests.

### Trust
- Release (and every non-debuggable build): system CA store only. User-added CAs are no longer trusted (2.5.0
  trusted them in all builds), so a CA installed on the device (MDM, "security" apps, a malicious profile) cannot
  intercept subscription downloads, update checks, WebDAV backups or the IP check.
- Debuggable builds: `<debug-overrides>` adds user CAs for traffic inspection during development.

### Cleartext (http://)
`usesCleartextTraffic` was removed from the manifest; the network security config alone governs cleartext.

| Host(s) | Cleartext | Why |
|---|---|---|
| `github.com`, `*.githubusercontent.com` (update check, release downloads, geo files and their redirects) | **denied** | Fixed HTTPS URLs built into HAMIN; can never fall back to http. |
| `*.ip.sb` (default IP-info service) | **denied** | Fixed HTTPS default. |
| `s3.amazonaws.com` (Psiphon server list) | **denied** | Fixed HTTPS URL (locked asset). |
| `localhost`, `127.0.0.1` | allowed (explicit) | Core's local HTTP inbound, browser-dialer page. Listed so they keep working if the base flag is ever turned off. |
| Everything else (base-config) | **allowed — the one remaining exception** | See below. |

The remaining exception, and why it is not removed in 2.5.1: Android cannot scope cleartext per URL, only per host
name, and these hosts are typed in by the user:
- subscriptions the user explicitly marked **"Allow insecure URL"** (the app refuses `http://` subscriptions
  otherwise: `Utils.isValidSubUrl` + `SubscriptionItem.allowInsecureUrl`);
- WebDAV servers (commonly a NAS on the LAN over http);
- custom geo-file, routing-rule, IP-check and connection-test URLs (`http://cp.cloudflare.com/`,
  `http://www.gstatic.com/generate_204` are common test URLs; the Aether delay test fetches them through OkHttp);
- the browser dialer's native mode, which carries a profile's non-TLS `ws://`/`http` transport to the user's own
  server through OkHttp.
Denying base cleartext would break all of these silently on upgrade (OkHttp refuses with "CLEARTEXT
communication not permitted by network security policy", also when the request goes through the local proxy,
because the check uses the destination host). For that reason connection-test hosts (gstatic.com, google.com,
cp.cloudflare.com) are deliberately not in the denied list.

Lint reports this as `InsecureBaseConfiguration` (warning); it is left visible on purpose, not suppressed.

### Option for a later release (owner decision)
Flip `base-config cleartextTrafficPermitted` to `false` once the UI warns about `http://` WebDAV/custom URLs and
offers an explicit per-feature opt-in; the loopback entries are already in place for that.

### Other network change in 2.5.1
The optional "Check my IP" request is sent with `Proxy.NO_PROXY` (not the system/Wi-Fi/VPN-supplied HTTP proxy),
and is refused while any VPN is active. See MAP_ORIGIN_ROOT_CAUSE.md.

## Device checks (Samsung A73, Android 16, MCI)
1. Settings → Google → Backup: HAMIN is not listed / backs up nothing. `adb shell bmgr backupnow com.hamin.vpn`
   reports the package as not eligible.
2. Smart Switch / Android D2D to a second phone: HAMIN data must not arrive (fresh app state).
3. In-app backup: plain ZIP, encrypted `.hbk` and WebDAV upload + restore still work.
4. Subscription over https, an `http://` subscription with "Allow insecure URL" on, `http://` WebDAV on the LAN:
   all still work. An `http://` subscription without the toggle is still refused (as before).
5. Update check and geo-file update work (https).
6. With a user CA installed: release build refuses an intercepted https subscription; debug build accepts it.
