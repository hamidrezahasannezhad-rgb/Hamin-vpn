# HAMIN VPN 3.0.0 — progress record

HAMIN Development Team · updated 2026-12-29

This file records real progress on the single 3.0.0 release. Status words: verified (real check passed), in progress
(code exists, check pending), not done. Build results and test results are listed separately.

## Starting point

- Branch `hamin/aurora-route-ui`, starting commit `2237b22eec6853a228158c8a4e939fa03b237a75` (docs on top of route UI
  change `c044d3fc`). No half-finished feature code was found on the branch; the route UI change is the newest code.
- Stable reference kept unchanged: 2.5.0 (versionCode 4000768), commit `b5f727b6`, CI run 52354429153, cert
  `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B`.
- No release, tag or version change was made. Version stays 2.5.0 / 4000768 until 3.0.0 is ready and accepted.

## Upstream review (checked 2026-12-29, separate repositories)

| Project | Current release | Commit / date | Benefit | Risk | Decision |
|---|---|---|---|---|---|
| 2dust/v2rayNG | stable 2.3.15 (2026-11-01); pre-release 2.4.9 (2026-12-25) | pre-release target `master` | MASQUE (+WARP), JSON custom outbound import, proxy-chain note fix, TV UI work | 2.4.x is still pre-release; core and dependency changes untested on A73 | Do not upgrade now. Re-check after 2.4.x becomes stable. |
| patterniha/PattNG | 2.4.9-P87 (2026-12-26) | `09cc99b7` | Already the functional level of 2.5.0 (P87 port, PORT_P87.md) | Re-import would duplicate done work | No change. |

## Delivered modules (in progress for 3.0.0: logic done, not wired yet)

All files are pure Kotlin in `V2rayNG/app/src/main/java/com/v2ray/ang/hamin/v3/`. No new dependency.

| Module | File | What it does | Status |
|---|---|---|---|
| Real Connect + Stability | `health/ConnectionHealth.kt` | Four-stage classification (healthy, weak, connected without data, disconnected); single failed destination is not a full disconnect; unknown data never shown as healthy; stability score 0–100 needs at least 5 samples | Logic: verified by unit tests. UI/engine wiring: not done |
| Smart Failover | `failover/FailoverPolicy.kt` | Switch only after confirmed failures, cooldown between switches, cap per window, stop and report when exhausted | Logic: verified by unit tests. Engine wiring: not done |
| Network Memory | `memory/NetworkMemory.kt` | Local ranking by network, day part, profile version, outage and freshness; revalidation after network change or old data | Logic: verified by unit tests. Local storage wiring: not done |
| Network Lab | `lab/LabEngine.kt` | Single-variable trial: keep only clear verified improvement (≥5%), roll back failed or uncertain change, redacted CSV export | Logic: verified by unit tests. UI and real measurements: not done |
| Automatic button flow | `auto/AutoOptimizer.kt` | Baseline gate, apply one validated variable, routing guard check, real-traffic measurement, keep or roll back, stop with evaluating when not ready; at most 3 kept changes | Logic: verified by unit tests. UI and engine actions: not done |
| Online analysis privacy | `ai/OnlineAnalysisPolicy.kt` | Whitelisted category-only payload, explicit consent required, strict validation of model suggestion (never executed directly), local fallback on API failure | Logic: verified by unit tests. Service connection: not done (no official API access or key) |
| Secure Backup | `backup/EncryptedBackup.kt` | AES-256-GCM container with PBKDF2-HMAC-SHA256 (120k iterations), fresh salt/IV, wrong password and tamper rejected | Logic: verified by unit tests. Backup UI wiring: not done |
| IP Lock | `iplock/IpLock.kt` | Baseline and change warning for exit IP and country; warns, does not claim a fixed IP | Logic: verified by unit tests. UI wiring: not done |
| Routing guard | `routing/SecureRoutingGuard.kt` | Automation may change only profile, DNS, Mux, IP version; never disable Kill Switch or touch per-app routing | Logic: verified by unit tests. Optimizer wiring: done in AutoOptimizer; app policy source: not done |

## Test evidence (run locally, 2026-12-29)

- Toolchain in sandbox: JDK 21.0.13.1, kotlinc 2.2.20, JUnit Platform Console 1.10.2.
- `V3CoreTest`, `V3LabAiTest`, `V3SecurityTest`, `V3AutoOptimizerTest`: compiled with 0 errors; **21 tests, 21 passed,
  0 failed**.
- First run found 3 failures (one test expectation on hour boundary, one too strict 10% keep threshold, one consequence
  of that threshold in the CSV test). The threshold is now 5% and the test was corrected; later runs passed 21/21.
- Separate local check: the `hamin/aether-lab` NetLab source (pure Kotlin) compiled and its 6 test classes passed
  **85/85** with the same toolchain. It is not committed to this branch yet.

Not run: Android Gradle compile, full unit-test tasks, `hamin-build.yml`, APK build, any A73 device test. The sandbox
has no Android SDK, Gradle cache, NDK, Go or Rust. The synchronous Android module has not been compiled against the
app sources yet, so CI must run before anyone treats this branch as buildable.

## Next steps

1. Port the compatible NetLab cores from `hamin/aether-lab` into `hamin/v3/netlab` with their tests.
2. Wire the cores to real sources in the app: existing ping/real-delay paths, tunnel traffic statistics, tunnel IP
   check, MMKV storage, backup file flow, per-profile settings; add en/fa strings in resources.
3. HAMIN AI automatic button state machine (baseline → one variable → measure → keep or roll back → Persian report).
4. Run CI `hamin-build.yml` on this branch (`gradle_mode=strict`, `signing=release`), then device acceptance on A73.

## Open limits

- Online model use needs an approved provider key outside the repo; until then only local operation is active.
- Real Connect, failover and lab need real tunnel traffic; unit tests with fixture numbers prove logic only.
- 3.0.0 version bump, upgrade test over 2.5.0 and final APK delivery are not done.
