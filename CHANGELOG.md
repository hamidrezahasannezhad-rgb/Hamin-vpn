# Changelog — HAMIN VPN Aurora

Statuses: ✅ done and tested · 🟡 implemented, needs real-device test · 🔵 in progress · 🔴 not done / blocked.
"Tested" here means compiled + unit tests in the sandbox; partial device observations are recorded separately in TEST_REPORT.md.

## Unreleased — target 3.0.0

- Route UI work (c044d3fc) awaits Android validation. [Full scope](ROADMAP.md) is planned, not shipped.
- 🟡 3.0.0 pure-Kotlin cores, unit-tested on JVM only and not wired to UI or engine yet: four-stage health and
  stability score, smart failover rules, network memory ranking, single-variable lab with rollback and redacted CSV
  export, online analysis privacy whitelist and suggestion validation, AES-256-GCM encrypted backup container,
  IP/country change watch, routing safety guard. 18 JUnit 5 tests passed locally (kotlinc 2.2.20, JUnit Console
  1.10.2, JDK 21). See [3.0.0 progress](docs/hamin/HAMIN_V3_PROGRESS.md). Android build and device tests: not run.

## 2.5.0 (versionCode 4000768) — Phase 1, branch `hamin/aurora-phase1` — release-signed CI build 52354429153

Version / build
- 🟡 versionName 2.5.0, versionCode 4000768 (> previous 4000767); applicationId `com.hamin.vpn` unchanged.
- 🟡 `Utils.isXray()` recognises `com.hamin.vpn` (no extra HTTP inbound on socks+1) — 567ffa86.
- 🟡 `BuildConfig.HAMIN_BUILD_NUMBER` from `-PhaminBuildNumber` (CI run number; "local" otherwise) — 191d8dce.
- 🟡 CI release signing with the permanent HAMIN key only; fails without the secrets; apksigner fingerprint check;
  explicit `signing=test` mode with TEST-named APKs — e56be586. (Verified in CI.)

Features (commits 3e0f63e6 … bdfc48e8, 4340e390, 63b0492f)
- 🟡 Navigation: five tabs Home / Servers / Subscriptions / Tools / Settings (`ui/mobile/hamin/HaminRoot.kt`).
- 🟡 Servers (config manager): all configs across every subscription group (`vm/ConfigCatalog.kt`,
  `ui/mobile/hamin/ServersScreen.kt`): name, country (only when the name declares it), subscription, protocol,
  transport, security, ping, last test time, health; select, connect, edit, copy, share, QR, delete, favorites,
  multi-select, search, sort, filters, duplicate finder.
- 🟡 Real tests: TCP ping and real delay (existing engine paths) for one/selected/shown/all configs, progress + cancel;
  results stored with a timestamp (`ServerAffiliationInfo.testTimeMillis`).
- 🟡 Home shows the server that is really selected (any group); connect uses that server.
- 🟡 Map: origin only after an explicit "Check my IP" (direct request, warned when another VPN is active); exit
  country/IP only from the tunnel test after connecting; unknown stays unknown; labelled approximate.
- 🟡 Subscriptions tab: counts, update one/all, enable/disable, edit, delete, traffic/expiry when the provider sends them.
- 🟡 Import sheet: clipboard, QR scan, QR from gallery, file, subscription URL, with valid / invalid / duplicate preview.
- 🟡 Backup & Restore reachable from Settings, Tools and the import sheet; restore preview (what the zip holds),
  confirmation, automatic safety backup of current data before restore, "undo last restore". Same MMKV zip format as
  PattNG/v2rayNG.
- 🟡 About (HAMIN logo, AURORA EDITION, Powered by HAMIN AI, "HAMIN VPN Aurora 2.5.0", version name/code, build number,
  application id, core versions, What's new, Privacy, Open-source licenses) and a Privacy page.
- 🟡 Brand sweep: 2dust discussion link removed from the insecure-node warning (all 13 locales; the explanation kept);
  per-app "auto select" uses the bundled list instead of downloading it from the upstream author's repo.
- 🟡 Theme: Aurora color scheme for every inherited screen (light, dark, new AMOLED mode), dynamic (wallpaper) color off
  by default.
- 🟡 String generator moved into the repo: `tools/strings/`.

Upstream PattNG 2.4.9-P86/P87 port (branch `hamin/pattng-p87-port`, merged into `hamin/aurora-phase1`; details in PORT_P87.md)
- 🟡 Xray core: AndroidLibXrayLite c4f9fe83, `patterniha/xray-core` a961f9a47fe6 (v26.12.27); `ci/pins.env` updated
  (PIN_ANDROIDLIBXRAYLITE, XRAY_MODULE_EXPECTED, XRAY_GOSUM_H1). Go 1.27.4 unchanged. AAR built in CI run 52354429153.
- 🟡 **Mux is now per profile** (VMess/VLESS editors; Xray `multiplex` settings). The old global Mux settings were
  removed from Settings; old global values are ignored, so Mux is **off for every profile** until enabled per profile.
  Share links can carry Mux.
- 🟡 **Decoy222 default behaviour changed** in the core (Chrome 120 decoy ClientHello, ClientHello cut into TLS records,
  `cut4` default, new waits/close rules).
- 🟡 **Strict JSON**: a custom JSON config with trailing data after the object is now refused by the core.
- 🟡 `block` outbound = `freedom` + firewall block (delay 0) instead of blackhole.
- 🟡 Tolerant Base64 decoding for subscriptions/share links (`Base64Util`, URL-safe, missing padding, stray chars);
  HAMIN import sheet preview uses it too.
- 🟡 v2rayN policy-group import keeps its load-balancing strategy; inactive XHTTP extras not saved; stale certificate
  lookups discarded (also Hysteria2); Geo asset 404 → retry from the previous GitHub release; TV D-pad outbound editor.
- 🟡 Dependencies: core-ktx 1.20.0, activity 1.13.1, zxing 3.6.0, coil 3.7.0 (+45 verification-metadata components).
- 🟡 About "Base" now reads `PattNG 2.4.9-P87 (v2rayNG lineage)`.
- Not taken from upstream: versionName/versionCode (HAMIN stays 2.5.0 / 4000768), CLAUDE.md/GEMINI.md removal.

Not in this release: see ROADMAP.md / KNOWN_ISSUES.md.

## 2.4.7 (versionCode 4000767) — Aurora baseline, `7b3b758a`, CI run 52288546936
Rebranded PattNG 2.4.7-P85 with the Aurora home; tested by the owner; signed with a lost throw-away key.
Tag `aurora-baseline-2026-12-28`.
