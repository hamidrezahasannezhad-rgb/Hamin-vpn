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

## Aurora design system (branch `hamin/v3-aurora-design`, 2026-12-29)

Visual work only; VPN core, optimizer, profile logic and security modules are unchanged.

| Part | Files | Status |
|---|---|---|
| Design system | `ui/mobile/hamin/AuroraTokens.kt` (ARGB tokens), `AuroraDesign.kt` (palette, dashboard style, motion helpers), `AuroraComponents.kt` (button, status pill, choice row, bottom sheet, dialog, divider), `compose/Theme.kt` (Material schemes from the tokens) | Code done, compiled; contrast verified by unit test |
| Themes | Aurora Dark (#08131F bg, #102536 cards, #00D5C4 primary, #459BFF secondary, #24D6A0 connected, #FF6577 error), Pure AMOLED (true #000000), Crystal Light (accents darkened for WCAG AA), Follow system. Stored in the existing `pref_ui_mode_night` (0 system, 1 light, 2 dark, 3 AMOLED) | Code done |
| Dashboard style | `pref_hamin_dashboard_style` (`route` / `minimal`), separate from the color theme; Settings tab → Appearance | Code done |
| Main dashboard | `home/aurora/AuroraHomeScreen.kt`: glass connect button with state ring (disconnected / connecting / connected / error after a start that did not come up within 15 s), status pill, timer, destination card, traffic only while connected | Code done; device check pending |
| HAMIN Live Route | `home/aurora/LiveRoute.kt`: only consented origin and measured exit; one-shot route draw-in; route light ~30 fps only while connected, visible and animations on; the active destination flag waves (cached bitmap drawn as 12 sine-shifted strips with fold shading, same ~30 fps clock, no per-frame allocation) only while connected, visible and animations on, static otherwise; origin has no flag on the map; unknown shows Unknown / نامشخص | Code done; device check pending |
| Internal screens | Servers, subscriptions, import sheet, About, home sheets, shared dialogs, notifications follow the palette; inherited Material screens follow the token schemes | Code done |

Motion rules: no loop while idle; the connecting arc rotates on its layer; animation state is read in the draw phase;
everything stops when the screen is not resumed; system "remove animations" (animator scale 0) turns all motion into
instant changes. No new dependency, no new font (system font; no bundled Vazirmatn was found).

Checks at the branch head (local Gradle, `--dependency-verification strict`, CI-built AAR): Kotlin compile of all
four variants (playstore/fdroid × debug/release) passed; `testPlaystoreDebugUnitTest` 1131/1131 and
`testFdroidDebugUnitTest` 1131/1131 passed (includes `AuroraTokensTest` 6 and the route test 4, whose JUnit 4 imports were
moved to JUnit 5 so it compiles under Gradle); `ci/check-pins.sh` passed. Not run: lint, instrumented tests (no
emulator), APK build, device check on A73, screenshots.

Follow-up pass: Crystal Light multiplies the glass H by the darkened primary (readable on the white disc, idle mark
alpha 0.82 instead of 0.5); routing outbound tag, legacy server pager and bottom bar use scheme/palette colors instead of
dark-theme constants; subscription switch thumb uses `onPrimary`; the back arrow is auto-mirrored for RTL. No new strings. Checked locally (strict verification, CI-built AAR): four
variants compile; `testPlaystoreDebugUnitTest` 1131/1131 and `testFdroidDebugUnitTest` 1131/1131.

HAMIN AI, network lab and statistics screens are still not built: the `hamin/v3` cores are pure logic with no app data
source or stored history wired to them, so a screen today would show nothing real. They need the wiring step above first.
Screens without a UI yet (HAMIN AI, network lab, statistics) have no design work to apply; new screens should use
`Aurora.palette`, `GlassCard`, `AuroraButton`, `StatusPill`, `AuroraChoiceRow`, `AuroraBottomSheet` and `AuroraAlertDialog`.

## Open limits

- Online model use needs an approved provider key outside the repo; until then only local operation is active.
- Real Connect, failover and lab need real tunnel traffic; unit tests with fixture numbers prove logic only.
- 3.0.0 version bump, upgrade test over 2.5.0 and final APK delivery are not done.
