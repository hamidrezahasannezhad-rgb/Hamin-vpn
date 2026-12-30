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
