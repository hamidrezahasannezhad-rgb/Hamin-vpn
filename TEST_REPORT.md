# Test report — 2.5.1 pre-device-test hardening (branch `hamin/v3-ui-completion`), 2026-12-30

Same sandbox environment as the section below (JDK 21.0.13.1 aarch64, SDK 37.1, build-tools 37.0.0, aapt2 via qemu,
Gradle 9.9.4 `--no-daemon`, Kotlin in-process, `libv2ray.aar` from CI run 52509627998). No phone; no CI run.

| Check | Result |
|---|---|
| `compilePlaystoreDebugKotlin compileFdroidDebugKotlin compilePlaystoreReleaseKotlin compileFdroidReleaseKotlin` | ✅ BUILD SUCCESSFUL at the final source state, 0 errors (20 inherited warnings) |
| `:app:testPlaystoreDebugUnitTest` | ✅ 1220 tests / 116 classes, 0 failures, 0 errors, 0 skipped (1204 + 16 new); re-run with `--rerun` after the last resource edit |
| `:app:testFdroidDebugUnitTest` | ✅ 1220 tests / 116 classes, 0 failures, 0 errors, 0 skipped |
| New test classes | `OriginCountryTest` 11 (2.5.0 origin bug reproduced; VPN refusal; offline/service agree, disagree, offline-only, service-only; mobile-network precedence; vendored geoip.dat), `PlatformSecurityConfigTest` 5 (manifest backup flags, both backup rule files, NSC trust anchors, HTTPS-only built-in hosts, loopback) |
| `:app:lintPlaystoreDebug` | 🟡 **306 errors** (all `MissingTranslation`, 11 inherited non-Persian locales; KNOWN_ISSUES #22), **472 warnings**, **5 hints**. Before this pass: 311 errors (309 MissingTranslation + 2 `LocalContextGetResourceValueCall`), 472 warnings, 4 hints. `LocalContextGetResourceValueCall`: 0. New hint: one more `AutoboxingStateCreation` in `AuroraHomeScreen.kt` (map origin change). Warnings include the expected `InsecureBaseConfiguration` for the documented cleartext exception (KNOWN_ISSUES #20). Lint exits non-zero on the MissingTranslation errors, as before. |
| Workflow `hamin-build.yml` | ✅ actionlint 1.7.12: no workflow errors; 8 shellcheck style notes, identical to before the change. Not run. |
| gitleaks 8.30.1 over the new commits | ✅ no secrets. One `generic-api-key` hit in cb600098, `data_extraction_rules.xml` line 9: the word "credentials" in the XML comment followed by plain prose — a false positive. The comment is reworded in the docs commit, so the current tree scans clean; the hit stays in that one commit's history. |
| `assemblePlaystoreRelease -PABI_FILTERS=arm64-v8a` + `aapt2 dump badging` | ✅ BUILD SUCCESSFUL (unsigned: the Gradle build has no release signing config; CI signs). `package: name='com.hamin.vpn' versionCode='4000769' versionName='2.5.1'`, minSdk 29, targetSdk 37, native-code arm64-v8a. Manifest: `allowBackup=false`, `fullBackupContent`, `dataExtractionRules` and `networkSecurityConfig` present; no `usesCleartextTraffic`. Local APK deleted after the check. |
| Generated strings | ✅ `tools/strings/genstrings.py` reproduces both `strings_hamin.xml` exactly |
| Upgrade compatibility vs 2.5.0 | see table below |

### Upgrade compatibility 2.5.0 (run 52354429153, b5f727b6) → 2.5.1
| Item | 2.5.0 | 2.5.1 | Verdict |
|---|---|---|---|
| applicationId playstore / fdroid | `com.hamin.vpn` / `com.hamin.vpn.fdroid` | same | ✅ unchanged |
| versionCode playstore (every ABI and universal; `4_000_000 + base`) | 4000768 | 4000769 | ✅ +1 for each |
| versionCode fdroid (`5_000_000 + 100 × base + abi`) | universal 5076800, arm64-v8a 5076801, armeabi-v7a 5076802, x86_64 5076803, x86 5076804 | 5076900, 5076901, 5076902, 5076903, 5076904 | ✅ each greater (+100); every 2.5.1 code > every 2.5.0 code |
| APK names (CI) | `HAMIN-VPN_2.5.0_<abi>.apk`, `HAMIN-VPN_fdroid_2.5.0_<abi>.apk` | `…_2.5.1_…` (release); test runs add `-TEST` | ✅ |
| Signing | CI injected signing, permanent key, cert SHA-256 `67:64:63:C4:…:6D:8B`, checked in CI | same secrets, same injection, same fingerprint check (release-only steps now) | ✅ same key when built with `signing=release` |
| minSdk / targetSdk / compileSdk | 29 / 37 / 37.1 | 29 / 37 / 37.1 | ✅ unchanged (build.gradle.kts differs only in version lines) |
| sharedUserId | none | none | ✅ |
| Permissions | 11 `<uses-permission>` | identical list | ✅ no change |
| Manifest `<application>` | allowBackup=true, usesCleartextTraffic=true | allowBackup=false + backup rules; usesCleartextTraffic removed (NSC governs) | ✅ no upgrade impact (data stays; only OS backup stops) |
| Data format | MMKV stores | unchanged; no migration added | ✅ |
Verdict: a **release-signed** 2.5.1 installs over 2.5.0 in place, for every ABI and both flavors. A test-signed 2.5.1
cannot (different certificate) — see KNOWN_ISSUES #23.

---

# Test report — 2.5.1 UI completion (branch `hamin/v3-ui-completion`), 2026-12-30

Environment: sandbox aarch64 Debian 13, 2 CPUs, 7 GB RAM; Temurin JDK 21.0.13.1 (aarch64); Android SDK platform 37.1 +
build-tools 37.0.0 (aapt2 is x86-64 only, run through qemu-user via `android.aapt2FromMavenOverride`, sandbox only);
Gradle 9.9.4 wrapper, `--dependency-verification strict --no-daemon --max-workers=2`, `-Xmx3g`, Kotlin in-process;
`libv2ray.aar` from CI run 52509627998 artifact `libv2ray-aar` (sha256 `63c3fabf…3ce5df`, = the AAR of run
52354429153), copied to the git-ignored `V2rayNG/app/libs/`. No phone; no CI run.

| Check | Result |
|---|---|
| `:app:compilePlaystoreDebugKotlin :app:compileFdroidDebugKotlin :app:compilePlaystoreReleaseKotlin :app:compileFdroidReleaseKotlin` | ✅ BUILD SUCCESSFUL at `2e21afd5` (2.5.1/769), warnings only, 0 errors |
| `:app:testPlaystoreDebugUnitTest` | ✅ 1204 tests / 114 classes, 0 failures, 0 errors, 0 skipped (1169 before + 35 new); re-run 2026-12-30 with the `ServersScreen.kt` lint fix: same result |
| `:app:testFdroidDebugUnitTest` | ✅ 1204 tests / 114 classes, 0 failures, 0 errors, 0 skipped (also re-run with the lint fix) |
| New test classes | `BestServerSelectorTest` 17, `GeoIpCountryTest` 10 (incl. parsing the vendored `ci/geo/geoip.dat`), `BackupEncryptionTest` 8 — all pass; `V3SecurityTest` size assertion updated to the v2 header |
| `:app:lintPlaystoreDebug` | 🟡 task fails on pre-existing errors: 311 errors, 472 warnings, 4 hints. Errors = 309 `MissingTranslation` (new strings lack non-Persian translations; not mass-fixed) + 2 `LocalContextGetResourceValueCall` in inherited `ui/mobile/base/EditorOutcomeEffect.kt` (unchanged since `6b74145d`). The `NonObservableLocale` error in `ServersScreen.kt` `localizedCount` is fixed (`LocalConfiguration.current.locales.get(0)`), 0 remaining. Report: `V2rayNG/app/build/reports/lint-results-playstoreDebug.*` (sandbox only) |
| 16 KB pages (CI test APK of run 52509627998, arm64-v8a) | ✅ every `lib/arm64-v8a/*.so` has ELF LOAD alignment ≥ 16384 (Psiphon, lyrebird 65536); libs stored compressed (`useLegacyPackaging`) |
| Strings | `values-fa` has 983/983 translatable keys of `values`; generated `strings_hamin.xml` reproducible from `tools/strings` |

Pending device tests (A73) for 2.5.1: listed in [V3_UI_COMPLETION.md §5](docs/hamin/V3_UI_COMPLETION.md).

---

# Test report — HAMIN VPN Aurora 2.5.0 (Phase 1)

Date: 2026-12-28 (Asia/Tehran). Environment: development sandbox (aarch64 Linux, JDK 21.0.13, Android SDK 37.1,
Gradle 9.9.4 with `--dependency-verification strict`, CI-built `libv2ray.aar`). The initial sandbox run did not include a phone.

Build results and test results are listed separately. ✅ = actually run and passed here.

## A. Build verification (sandbox)
| Check | Result |
|---|---|
| `:app:compilePlaystoreDebugKotlin :app:compileFdroidDebugKotlin :app:compilePlaystoreReleaseKotlin :app:compileFdroidReleaseKotlin` | ✅ BUILD SUCCESSFUL, 0 errors (warnings only, inherited code) |
| `:app:assemblePlaystoreDebug -PABI_FILTERS=arm64-v8a` | ✅ BUILD SUCCESSFUL → `V2rayNG/app/build/outputs/apk/playstore/debug/HAMIN-VPN_2.5.0_arm64-v8a.apk` (77.5 MB, sandbox only) |
| Debug APK badging (aapt2) | ✅ `com.hamin.vpn`, versionCode 4000768, versionName 2.5.0, minSdk 29, compileSdk 37 |
| Debug APK signature (apksigner) | ✅ v2 verified, one signer (Android debug key) |
| CI signature-check script (extracted from `hamin-build.yml`, run on the debug APK) | ✅ release mode rejects a non-HAMIN cert (exit 1); test mode passes; release mode passes when the expected fingerprint matches; keytool fingerprint parsing checked on the debug keystore |
| `release` signing with the permanent key, `assembleRelease` | ✅ CI run 52354429153 (see section A2) |

**The local debug APK is not an installable test build.** It contains only `libgojni.so` (Xray), `libmmkv.so` and
AndroidX helpers; the Aether, Psiphon, lyrebird and hev-socks5-tunnel libraries are built only in CI (the sandbox
has no NDK/Go/Rust), `psiphon_servers.dat` is absent, and it is signed with the Android debug key. Do not give it to
the owner.

## A2. Last successful build (CI)
CI run **52354429153** — https://github.com/hamidrezahasannezhad-rgb/Hamin-vpn/actions/runs/52354429153 — commit `b5f727b6`, `gradle_mode=strict`, `signing=release`, conclusion success.
CI steps passed: source pins, Go unit tests against the patched core, gomobile bind, `testPlaystoreDebugUnitTest` +
`testFdroidDebugUnitTest` (strict dependency verification), `assembleRelease`, native-library/ABI check (libgojni.so in
every APK = source-built AAR), release-certificate check.

Local re-check of the downloaded artifact (apksigner/aapt2 build-tools 37.0.0, JDK 21.0.13.1):
| Check | Result |
|---|---|
| `SHA256SUMS` in artifact | ✅ all 10 APKs OK |
| `apksigner verify --print-certs -v` (all 10 APKs) | ✅ Verifies; v2 true; Number of signers: 1; cert DN CN=HAMIN VPN, O=HAMIN, C=IR; cert SHA-256 `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B`; RSA 4096 |
| `aapt2 dump badging` arm64-v8a | ✅ `com.hamin.vpn`, versionCode 4000768, versionName 2.5.0, minSdk 29, targetSdk 37, native-code arm64-v8a |
| Native libs arm64-v8a | ✅ libaether, libgojni, libpsiphon-tunnel-core, liblyrebird, libhev-socks5-tunnel, libhevsockstun, libmmkv (+ AndroidX helpers) |
| Xray in libgojni.so (arm64) | ✅ sha256 `b50742f0…dded5311` = AAR build; module `xtls/xray-core v1.260327.1-0.20261222153708-cb0b20ee851d => patterniha/xray-core v0.0.0-20261226214725-a961f9a47fe6` |
| `HAMIN-VPN_2.5.0_arm64-v8a.apk` SHA-256 | `413686ba1da1700024c8e1201cb5fa6aa8c58c08fa8c004495bad80af9cd4b90` |

x86 APKs carry no Aether/Psiphon/lyrebird (by design: CI builds those for arm64-v8a, armeabi-v7a, x86_64 only).

## B. Unit tests (the tasks CI runs)
| Task | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|
| `:app:testPlaystoreDebugUnitTest` | 1092 | 0 | 0 | 0 |
| `:app:testFdroidDebugUnitTest` | 1092 | 0 | 0 | 0 |

✅ Both passed (BUILD SUCCESSFUL, 100 test classes each). No pre-existing failures. Note: the unit tests cover the
inherited engine/config code; the new Phase 1 Compose screens have no unit tests.
`licenseFdroidReleaseReport` (CI step) was not run locally.

## C. Pending Device Test (Galaxy A73, Android 16, MCI) — full checklist still pending
Install: uninstall the old 2.4.7 build once, install the CI `HAMIN-VPN_2.5.0_arm64-v8a.apk` (release-signed).

| # | Test | Status |
|---|---|---|
| 1 | App starts; five tabs switch; back button behaviour | 🟡 Pending Device Test |
| 2 | Add subscription URL, update, configs appear in Servers with names/protocols | 🟡 Pending Device Test |
| 3 | Import from clipboard / QR / gallery QR / file; preview counts valid/invalid/duplicate | 🟡 Pending Device Test |
| 4 | Select a config manually (any subscription); Home card shows it; Connect uses it | 🟡 Pending Device Test |
| 5 | TCP ping and real-delay test: one / selected / shown / all; progress; cancel; sort by result | 🟡 Pending Device Test |
| 6 | Tests while connected (beside the active tunnel) | 🟡 Pending Device Test |
| 7 | After connect: exit IP/country from the tunnel test; map exit; "Unknown" when not measured | 🟡 Pending Device Test |
| 8 | "Check my IP" before connect (consent dialog, warning when another VPN is active) | 🟡 Pending Device Test |
| 9 | Favorites, multi-select delete, duplicate finder, search, filters | 🟡 Pending Device Test |
| 10 | Subscriptions tab: update one/all, enable/disable, edit, delete, traffic/expiry display | 🟡 Pending Device Test |
| 11 | Backup to file + WebDAV; restore preview; restore a **PattNG** backup zip; undo last restore | 🟡 Pending Device Test |
| 12 | About: "HAMIN VPN Aurora 2.5.0", version code 4000768, build number, core versions, What's new, Privacy, licenses | 🟡 Pending Device Test |
| 13 | Theme: light / dark / AMOLED / dynamic color toggle across Settings, Routing, Per-app, Logs | 🟡 Pending Device Test |
| 14 | Persian UI / RTL on the new screens | 🟡 Pending Device Test |
| 15 | Engines: Xray configs, Aether/WARP/MASQUE, Psiphon, Tor PT connect | 🟡 Pending Device Test |
| 16 | Stability 5 / 15 / 30 / 60 / 120 min, screen off, Wi-Fi ↔ mobile switch, battery optimisation | 🟡 Pending Device Test |
| 17 | Many configs (hundreds): list scroll, test-all memory/CPU | 🟡 Pending Device Test |
| 18 | **In-place upgrade**: two consecutive release builds, install 2nd over 1st, data kept (BUILD_INSTRUCTIONS.md §4) | 🟡 Pending Device Test |

Owner observation (2026-12-29): 2.5.0 installed on A73; 7–8 hours of use with multiple profiles reported. The recording showed navigation overlap, crowded map, mixed themes and a reported Indonesia/Poland discrepancy. The actual exit was not independently verified. No raw recording or credentials are included.

Post-baseline: four isolated route tests passed for c044d3fc. Full build, device regression and in-place upgrade to 3.0.0 remain pending. See [acceptance plan](docs/hamin/HAMIN_V3_IMPLEMENTATION_FA.md).
