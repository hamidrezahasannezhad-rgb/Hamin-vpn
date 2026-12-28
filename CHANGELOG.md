# Changelog — HAMIN VPN Aurora

Statuses: ✅ done and tested · 🟡 implemented, needs real-device test · 🔵 in progress · 🔴 not done / blocked.
"Tested" here means compiled + unit tests in the sandbox; nothing below has been run on a phone yet.

## 2.5.0 (versionCode 4000768) — Phase 1, branch `hamin/aurora-phase1` — unreleased, no APK built yet

Version / build
- 🟡 versionName 2.5.0, versionCode 4000768 (> installed 4000767); applicationId `com.hamin.vpn` unchanged.
- 🟡 `Utils.isXray()` recognises `com.hamin.vpn` (no extra HTTP inbound on socks+1) — 567ffa86.
- 🟡 `BuildConfig.HAMIN_BUILD_NUMBER` from `-PhaminBuildNumber` (CI run number; "local" otherwise) — 191d8dce.
- 🟡 CI release signing with the permanent HAMIN key only; fails without the secrets; apksigner fingerprint check;
  explicit `signing=test` mode with TEST-named APKs — e56be586. (Not run in CI yet.)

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

Not in this release: see ROADMAP.md / KNOWN_ISSUES.md.

## 2.4.7 (versionCode 4000767) — Aurora baseline, `7b3b758a`, CI run 52288546936
Rebranded PattNG 2.4.7-P85 with the Aurora home; tested by the owner; signed with a lost throw-away key.
Tag `aurora-baseline-2026-12-28`.
