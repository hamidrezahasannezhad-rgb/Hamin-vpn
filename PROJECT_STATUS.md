# HAMIN VPN Aurora — project status

Updated: 2026-12-30 (Asia/Tehran; v3 UI completion and 2.5.1 hardening sections added). Earlier sections: 2026-12-28. Branch: `hamin/aurora-phase1` (repo `hamidrezahasannezhad-rgb/Hamin-vpn`, public as of 2026-12-30).
Version: **2.5.0**, versionCode **4000768**, applicationId `com.hamin.vpn`.

Legend: ✅ done and tested · 🟡 implemented, needs real-device test · 🔵 in progress · 🔴 not done / blocked.
"Tested" = compiled and covered by the unit-test run in the sandbox. **No Phase 1 build has been installed on a phone.** Release-signed APKs built in CI run 52354429153.

## 2.5.1 pre-device-test hardening — 2026-12-30 (branch `hamin/v3-ui-completion`)
Still **2.5.1 / versionCode 4000769**. Not merged, no tag, no CI run, no device test. Details: CHANGELOG.md (2.5.1 hardening),
KNOWN_ISSUES #18 and #20–24, TEST_REPORT.md (2.5.1 pre-device-test hardening section).

| Area | Status | Notes |
|---|---|---|
| Map origin (2.5.0 showed "United Kingdom" in Iran) | 🟡 | mobile-network country first; consented IP check refused while a VPN is on; offline/service disagreement → "Unknown". Unit-tested; device check pending (A73, dual-SIM/roaming) |
| OS backup / device transfer | 🟡 | `allowBackup=false`, data-extraction and full-backup rules exclude everything; in-app Backup & Restore unchanged. Smart Switch behaviour pending |
| Network security config | 🟡 | system CAs only outside debug; HAMIN's own hosts HTTPS-only; cleartext kept for user-typed hosts (documented) |
| CI workflow | 🟡 | `workflow_dispatch` only; signing defaults to `test`; release secrets only in release-only steps; actionlint clean. Not run |
| Upgrade 2.5.0 → 2.5.1 | ✅ (static) | same applicationIds, every versionCode higher, same signer when built with `signing=release`; device upgrade test pending |
| Compile 4 variants + unit tests | ✅ | 1220/1220 per flavor (playstore, fdroid), 0 failures |
| Lint (`lintPlaystoreDebug`) | 🟡 | 306 errors (all MissingTranslation, inherited locales), 472 warnings, 5 hints; was 311 / 472 / 4. 0 LocalContextGetResourceValueCall |
| gitleaks over the new commits | ✅ | no secrets; one comment-text false positive, reworded |
| Device test (A73) | 🔴 | Pending Device Test; needs a release-signed 2.5.1 to test the in-place upgrade (KNOWN_ISSUES #23) |

## 2.5.1 UI completion pass — 2026-12-30 (branch `hamin/v3-ui-completion`, from `hamin/v3-integration` @ 6b74145d)
Version **2.5.1 / versionCode 4000769** (base 769; owner decision: ships as 2.5.1, not 3.0.0). Not merged, no tag, no CI run, no device test. See
[V3_UI_COMPLETION.md](docs/hamin/V3_UI_COMPLETION.md).

| Area | Status | Notes |
|---|---|---|
| Connect best (Servers + Home), multi-factor score, fallback | 🟡 | unit-tested logic; device test pending |
| Offline GeoIP country (literal IPs, bundled geoip.dat) | 🟡 | unit-tested incl. vendored snapshot; device timing pending |
| Encrypted backup & restore (AES-256-GCM, PBKDF2 600k) | 🟡 | unit-tested crypto; UI/device pending |
| Selective backup | 🔴 | not cleanly possible on whole-MMKV backup (documented) |
| Persian strings completeness | ✅ | 983/983 translatable keys present in values-fa |
| 16 KB page alignment (arm64 libs, CI test APK 52509627998) | ✅ | all LOAD segments ≥ 16 KB |
| Compile 4 variants + unit tests | ✅ | see TEST_REPORT.md (v3 UI completion section) |
| Lint (`lintPlaystoreDebug`) | 🟡 | at that pass: 311 errors (309 MissingTranslation in non-Persian locales, 2 inherited LocalContextGetResourceValueCall in EditorOutcomeEffect.kt), 472 warnings, 4 hints; now 306 / 472 / 5 after the hardening pass |

## Summary
| Area | Status | Notes |
|---|---|---|
| Source ↔ installed APK match | ✅ | 2.4.7/4000767 = `7b3b758a`, CI run 52288546936 (cert-matched; AUDIT in `/workspace/repos/aurora-audit/AUDIT.md`, outside repo) |
| Baseline backup | ✅ | tag `aurora-baseline-2026-12-28`, branch `backup/aurora-baseline-2026-12-28` |
| Compile (playstore/fdroid × debug/release Kotlin) | ✅ | sandbox, see TEST_REPORT.md |
| Unit tests CI runs (`testPlaystoreDebugUnitTest`, `testFdroidDebugUnitTest`) | ✅ | see TEST_REPORT.md for counts |
| Navigation (5 tabs) | 🟡 | |
| Servers / config manager / manual selection | 🟡 | |
| Real ping (TCP + real delay), active config on Home | 🟡 | |
| Map origin/exit from real data only | 🟡 | |
| Subscriptions tab | 🟡 | |
| Import sheet with preview | 🟡 | |
| Backup & Restore (preview, safety copy, undo) | 🟡 | PattNG zip restore untested |
| About / Privacy | 🟡 | "Check for updates" not offered (KNOWN_ISSUES #5) |
| Rebrand sweep + Aurora theme (light/dark/AMOLED) | 🟡 | layouts of inherited screens unchanged |
| CI release signing with permanent key | ✅ | secrets added; run 52354429153 signed all 10 APKs with cert `67:64:63:C4…6D:8B` (CI check + local apksigner) |
| PattNG P86/P87 port merged | 🟡 | compile + unit tests in sandbox (old AAR); new core AAR, device test pending — PORT_P87.md |
| Installable Phase 1 APK | 🟡 | CI run 52354429153 @ b5f727b6: `HAMIN-VPN_2.5.0_arm64-v8a.apk` SHA-256 `413686ba1da1700024c8e1201cb5fa6aa8c58c08fa8c004495bad80af9cd4b90`; device test pending |
| Device tests (A73) | 🔴 | Pending Device Test |
| Phase 2 / 3 | 🔴 | ROADMAP.md |

## Signing
- Permanent HAMIN release key (outside the repo): CN=HAMIN VPN, O=HAMIN, C=IR, RSA 4096, 2026-12-28 → 2057-12-28,
  alias `hamin-release`, cert **SHA-256 `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B`**.
- Secrets to add in GitHub: `HAMIN_KEYSTORE_B64`, `HAMIN_KEYSTORE_PASSWORD`, `HAMIN_KEY_ALIAS`, `HAMIN_KEY_PASSWORD`.
- Release runs fail without them; `signing=test` produces TEST-named APKs with a throw-away key.
- Installed 2.4.7 build uses a lost throw-away key → one uninstall before the first release-signed install; after that,
  in-place updates (upgrade test = Pending Device Test, procedure in BUILD_INSTRUCTIONS.md §4).

## Engines (from pins / submodules; Aether/hev/Psiphon/lyrebird versions read from the 2.4.7 APK, unchanged pins)
| Engine | Version |
|---|---|
| Xray (patched) | `patterniha/xray-core v0.0.0-20261226214725-a961f9a47fe6` (v26.12.27, P87), Go 1.27.4, AndroidLibXrayLite @ c4f9fe83 — built from source in CI run 52354429153 (AAR sha256 63c3fabf…3ce5df) |
| Aether | 2.5.4, submodule @ 84b2eb3c |
| Psiphon tunnel-core | 83aa73b9b982 (2026-08-28), Go 1.26.11 |
| lyrebird (Tor PT) | fc105a03c0e0 (2026-03-12) |
| hev-socks5-tunnel | 2.5, submodule @ 74a76b9e |
| Upstream base | PattNG 2.4.9-P87 functional level (diff port); `PATTNG_COMMIT` stays 68caae91 (P85) |

Pins were changed only by the P86/P87 port (AndroidLibXrayLite / Xray); see PORT_P87.md. Behaviour changes: Mux per profile
(default off), Decoy222 defaults, strict JSON configs (KNOWN_ISSUES #13–16).

## Last successful build
- CI run **52354429153** — https://github.com/hamidrezahasannezhad-rgb/Hamin-vpn/actions/runs/52354429153
- Commit `b5f727b66c60df67f6299d4dea0eb659986612f6` (`hamin/aurora-phase1`), inputs `gradle_mode=strict`, `signing=release`.
- Duration 73 min (AAR job 9 min, APK job 64 min). Artifact `hamin-baseline-apks` (zip sha256 `6a0505fb0e6c4bee0c6df086dc73cf477d48ee4c988511fbed72baf4724b1aaa`, expires 2027-01-11).
- `HAMIN-VPN_2.5.0_arm64-v8a.apk`: 84,948,330 bytes, SHA-256 `413686ba1da1700024c8e1201cb5fa6aa8c58c08fa8c004495bad80af9cd4b90`.
- Signature: apksigner `Verifies`, v2 true, Number of signers 1, cert SHA-256 `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B` — all 10 APKs.
- Badging: `com.hamin.vpn` 4000768 / 2.5.0, minSdk 29, targetSdk 37 (fdroid flavour: `com.hamin.vpn.fdroid`, 5076801).

## Next step (previous plan, build part done)
Owner adds the four secrets → dispatch `hamin-build.yml` (`gradle_mode=strict`, `signing=release`) on
`hamin/aurora-phase1` → deliver `HAMIN-VPN_2.5.0_arm64-v8a.apk` + SHA-256 → device test checklist (TEST_REPORT.md).
