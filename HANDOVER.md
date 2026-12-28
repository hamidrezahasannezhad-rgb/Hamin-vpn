# HAMIN VPN Aurora — handover

Read first: PROJECT_STATUS.md (state), KNOWN_ISSUES.md, BUILD_INSTRUCTIONS.md, TEST_REPORT.md, ROADMAP.md, CHANGELOG.md.
Owner's master instructions: `/workspace/files/uploads/pasted-text-1077d17bf831.txt` (Persian; sections 1–27).
Audit of the starting point: `/workspace/repos/aurora-audit/AUDIT.md` (outside the repo).

## Current state
- Branch `hamin/aurora-phase1` in `hamidrezahasannezhad-rgb/Hamin-vpn`; working clone `/workspace/repos/aurora`.
- Phase 1 features implemented and committed; compile + CI unit tests pass in the sandbox and in CI; release-signed
  Phase 1 APK built (CI run 52354429153); **no device test yet**.
- Last code/CI commit: `a09040ee` (workflow signature check); docs on top (`c2fd3d54` TEST_REPORT, then this file).
  Final sandbox check at the head: 4 Kotlin compile variants ✅, `testPlaystoreDebugUnitTest` + `testFdroidDebugUnitTest`
  ✅ 1092/1092 each (Gradle reported them up-to-date in the final run: app/test sources unchanged since the full run).
- Local `assemblePlaystoreDebug` (arm64) ✅ but that APK lacks the native cores — not for the owner.
- **P86/P87 port merged** (merge commit on top of `f8a2342c` with `hamin/pattng-p87-port` @ `83a7da32`; see PORT_P87.md
  §8 "Merge into hamin/aurora-phase1"). Sandbox at the merge: 4 Kotlin compile variants and both CI unit-test tasks —
  results in PORT_P87.md §8. Native AAR for the new core (AndroidLibXrayLite c4f9fe83) not built: CI only.
- Last successful build: CI run **52354429153** (https://github.com/hamidrezahasannezhad-rgb/Hamin-vpn/actions/runs/52354429153), 2026-12-28, `hamin/aurora-phase1` @ `b5f727b6`,
  `gradle_mode=strict`, `signing=release`, 2.5.0/4000768. Artifact `hamin-baseline-apks` (10 APKs, playstore + fdroid ×
  arm64-v8a/armeabi-v7a/x86/x86_64/universal). `HAMIN-VPN_2.5.0_arm64-v8a.apk` SHA-256 `413686ba1da1700024c8e1201cb5fa6aa8c58c08fa8c004495bad80af9cd4b90`;
  apksigner: v2 verified, 1 signer, cert SHA-256 `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B` (HAMIN release key) on all 10 APKs, checked in CI and again
  locally. Source-built Xray in the APK (libgojni.so arm64 = AAR build, Go 1.27.4, patterniha a961f9a47fe6).
  Not yet installed on a phone; no GitHub Release made. Previous: run 52288546936 (2.4.7, throw-away TEST key).

## Version and signing
- 2.5.0 / 4000768 / `com.hamin.vpn` (`V2rayNG/app/build.gradle.kts` top constants).
- Permanent release key exists outside the repo (never read `/workspace/secure`, never commit a keystore).
  Cert SHA-256 `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B`
  (CN=HAMIN VPN, O=HAMIN, C=IR, RSA 4096, alias `hamin-release`, valid to 2057-12-28).
- CI `signing=release` requires secrets `HAMIN_KEYSTORE_B64`, `HAMIN_KEYSTORE_PASSWORD`, `HAMIN_KEY_ALIAS`,
  `HAMIN_KEY_PASSWORD` (owner adds them) and fails otherwise; APK cert verified against the fingerprint.
- Owner must uninstall the 2.4.7 build once (lost key).

## Engines
Xray patched (`patterniha/xray-core a961f9a47fe6` = v26.12.27, AndroidLibXrayLite c4f9fe83, Go 1.27.4), Aether 2.5.4
(84b2eb3c), Psiphon tunnel-core 83aa73b9b982, lyrebird fc105a03c0e0, hev-socks5-tunnel 2.5 (74a76b9e); functional level
PattNG 2.4.9-P87 (diff port; `PATTNG_COMMIT` stays 68caae91/P85 because check-pins needs an ancestor). Pins in
`ci/pins.env` came from the P87 port; change them only with a new upstream port.

## Files changed in Phase 1 (vs 7b3b758a)
New: `ui/mobile/hamin/{HaminRoot,HaminDesign,ServersScreen,ConfigVisuals,SubscriptionsScreen,ImportSheet,CountryResolver,
HaminNetwork,HaminBuildInfo}.kt`, `vm/ConfigCatalog.kt`, `ui/mobile/PrivacyPolicyActivity.kt`, `res/drawable/ic_hamin_*.xml`,
`res/values{,-fa}/strings_hamin.xml` (generated), `tools/strings/*`, root docs.
Changed: `MainActivity`, `MainScreen`, `MainContract`, `MainViewModel`, `MainDataSource`, `MainRepository`,
`AuroraHomeScreen`, `AuroraMapData`, `AngConfigManager`, `MmkvManager`, `SpeedtestManager`, `ServerAffiliationInfo`,
`AppConfig`, `BackupActivity`, `BackupViewModel`, `AboutActivity`, `AboutViewModel`, `PerAppProxyViewModel`,
`compose/Theme.kt`, `SettingsActivity`, `TvSettingsForm`, `values*/strings.xml`, `values/arrays.xml`, `AndroidManifest.xml`,
`util/Utils.kt`, `app/build.gradle.kts`, `.github/workflows/hamin-build.yml`. (All paths under
`V2rayNG/app/src/main/java/com/v2ray/ang/` or `V2rayNG/app/src/main/res/` unless shown.)

Merged from P87 port: `Base64Util`, per-profile Mux (`ProfileItem.mux*`, server editors, `CoreOutboundBuilder`),
freedom/firewall `block`, TV outbound editor (`ui/tv/server/TvOutbound*`), Geo retry, `libs.versions.toml`,
`gradle/verification-metadata.xml`, `ci/pins.env`, AndroidLibXrayLite submodule. Merge fix: HAMIN import preview
(`AngConfigManager`) now calls `Base64Util.decode` (upstream removed `Utils.decode`); About base string → P87.

## Architecture decisions
- No rewrite: the five tabs are Compose inside the existing `MainActivity`; secondary screens stay Activities
  (Settings, Routing, Per-app, Logcat, editors, Backup, About, Privacy) opened through `HaminHost`.
- All configs are read through `ConfigCatalog` (every subscription group), so Home/Servers no longer depend on the
  selected group (root cause R2 of the audit).
- Tests reuse the engine's existing paths (`CoreTestService`/`RealPingWorkerService`, `measureV2rayDelay`); no fake values.
- Map: no hard-coded or guessed locations. Origin = explicit user IP check (direct, only with consent); exit = IP info
  through the tunnel; config country only from its name.
- Backup format unchanged (MMKV zip, PattNG-compatible); restore adds preview, safety copy and undo.
- Mux: per profile only (upstream P87). HAMIN screens never had Mux controls; global `pref_mux_*` keys are no longer read.
- Theme: one Aurora Material scheme in `compose/Theme.kt` applies to every inherited screen; dynamic color off by default;
  theme mode "3" = AMOLED.
- UI strings for HAMIN screens come from `tools/strings/` (en + fa).

## Incomplete
Installable APK (needs CI run), device tests, check-for-updates channel, glass redesign of inherited layouts,
Phase 2/3 (ROADMAP.md).

## Exact build commands
CI (official): `gh workflow run hamin-build.yml --repo hamidrezahasannezhad-rgb/Hamin-vpn --ref hamin/aurora-phase1 -f gradle_mode=strict -f signing=release`
Local compile/tests: see BUILD_INSTRUCTIONS.md §2 (`/workspace/work/tools/gradle.sh <log> <tasks>`, proxy `fwdproxy.py` first).

## Needs a real device (Galaxy A73, Android 16, MCI)
Everything in TEST_REPORT.md "Pending Device Test", including the in-place upgrade test (BUILD_INSTRUCTIONS.md §4).

## Rules carried over
Never commit `libv2ray.aar`, `local.properties`, keystores, passwords, tokens or personal configs. Don't touch
`/workspace/repos/lab`. Don't trigger CI or create signing keys without the owner's go. Report build results and test
results separately; nothing untested is called tested.
