# HAMIN VPN 3.0.0 — progress record

HAMIN Development Team · updated 2026-12-29

This file records real progress on the single 3.0.0 release. Status words: verified (real check passed), in progress
(code exists, check pending), not done. Build results and test results are listed separately.

## Branch

- Work branch for this step: `hamin/v3-core`, created from `hamin/aurora-route-ui` at `c605606`. Base branch
  `hamin/aurora-route-ui` and stable 2.5.0 (`b5f727b6`, CI run 52354429153) are unchanged. No merge, release, tag or
  signing change was made.
- Cert reference: `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B`.
- Version stays 2.5.0 / 4000768 until 3.0.0 is ready and accepted.

## Upstream review (checked 2026-12-29, separate repositories)

| Project | Current release | Commit / date | Benefit | Risk | Decision |
|---|---|---|---|---|---|
| 2dust/v2rayNG | stable 2.3.15 (2026-11-01); pre-release 2.4.9 (2026-12-25) | pre-release target `master` | MASQUE (+WARP), JSON custom outbound import, proxy-chain note fix, TV UI work | 2.4.x is still pre-release; core and dependency changes untested on A73 | Do not upgrade now. Re-check after 2.4.x becomes stable. |
| patterniha/PattNG | 2.4.9-P87 (2026-12-26) | `09cc99b7` | Already the functional level of 2.5.0 (P87 port, PORT_P87.md) | Re-import would duplicate done work | No change. |

## Delivered modules

All pure Kotlin files are in `V2rayNG/app/src/main/java/com/v2ray/ang/hamin/v3/`. No new dependency.

| Module | File | What it does | Status |
|---|---|---|---|
| Real Connect + Stability | `health/ConnectionHealth.kt` | Four-stage classification (healthy, weak, connected without data, disconnected); single failed destination is not a full disconnect; unknown data never shown as healthy; stability score 0–100 needs at least 5 samples; `buildProbe`/`dataTransferStatus` detect a successful latency test with zero real tunnel bytes as CONNECTED_NO_DATA | Logic: verified by unit tests. Engine wiring: in progress (Android glue not compiled or device-tested) |
| Smart Failover | `failover/FailoverPolicy.kt` | Switch only after confirmed failures, cooldown between switches, cap per window, stop and report when exhausted | Logic: verified by unit tests. Engine wiring: in progress (`V3EngineRuntime` switches profile and restarts core; not device-tested) |
| Network Memory | `memory/NetworkMemory.kt` | Local ranking by network, day part, profile version, outage and freshness; revalidation after network change or old data | Logic: verified by unit tests. Storage + candidate ranking wiring: in progress (`V3ObservationStore` + `AndroidVpnEngine.orderedCandidates`) |
| Network Lab | `lab/LabEngine.kt` | Single-variable trial: keep only clear verified improvement (≥5%), roll back failed or uncertain change, redacted CSV export; score now includes measured throughput (log scale, 15 of 100 points) | Logic: verified by unit tests. Real measurements: adapter added in `AndroidEngineAutoActions`, not device-tested |
| Automatic button flow | `auto/AutoOptimizer.kt` | Baseline gate, preview guard check before apply, apply one validated variable, guard check again, real-traffic measurement, keep or roll back. Roll back on apply/measure exceptions, measurement failure and cancellation (cancellation rethrown). At most `maxTrials` total attempts including rolled-back attempts | Logic: verified by unit tests (13 optimizer tests). Engine actions: `AndroidEngineAutoActions` added, not device-tested; UI not wired |
| Engine monitor + storage | `engine/V3EngineMonitor.kt`, `engine/V3ObservationStore.kt` | Stateful monitor over real samples: health, no-data failover trigger, stability, network memory observation, IP Lock. Compact non-secret observation codec with TTL cleanup and cap | Logic: verified by unit tests |
| Android engine glue | `engine/AndroidVpnEngine.kt`, `engine/V3EngineRuntime.kt`, `engine/AndroidEngineAutoActions.kt`, `AngApplication.kt` | Reads real outbound traffic counters, real-ping worker, tunneled exit-IP request, DNS resolution, selected profile and active network. Daemon-process loop every 15 s while the service runs; saves state under `hamin_v3_*` keys; confirmed failover selects the memory-ranked next profile and calls the existing restart path. AutoActions changes only selected profile, per-profile Mux, remote DNS and IP version, with restore on rollback | In progress: code committed, Android compile not run, no device test |
| Online analysis privacy | `ai/OnlineAnalysisPolicy.kt` | Whitelisted category-only payload, explicit consent required, strict validation of model suggestion (never executed directly), local fallback on API failure | Logic: verified by unit tests. Service connection: not done (no official API access or key) |
| Secure Backup | `backup/EncryptedBackup.kt` | AES-256-GCM container with PBKDF2-HMAC-SHA256 (120k iterations), fresh salt/IV, wrong password and tamper rejected | Logic: verified by unit tests. Backup UI wiring: not done |
| IP Lock | `iplock/IpLock.kt` | Baseline and change warning for exit IP and country; warns, does not claim a fixed IP | Logic: verified by unit tests. Engine monitor wiring: in progress |
| Routing guard | `routing/SecureRoutingGuard.kt` | Automation may change only profile, DNS, Mux, IP version; never disable Kill Switch or touch per-app routing | Logic: verified by unit tests. Now enforced on previewed policy before apply and again on applied policy |

## Test evidence (run locally, 2026-12-29)

- Toolchain in sandbox: JDK 21.0.13.1, kotlinc 2.2.20, JUnit Platform Console 1.10.2.
- Pure Kotlin V3 sources and tests: compiled with 0 errors; **39 tests, 39 passed, 0 failed**:
  `V3CoreTest` (10), `V3LabAiTest` (6), `V3SecurityTest` (4), `V3AutoOptimizerTest` (13), `V3EngineMonitorTest` (6).
- New regression tests cover: rollback on apply exception, measure exception, NOT_DONE measurement, cancellation (also when
  rollback fails), rollback failure not masking the original failure; guard rejection and unknown preview refused before
  apply; post-apply guard rollback; `maxTrials` counted on total attempts and zero cap; throughput-only keep/rollback;
  latency success with zero tunnel bytes reported as CONNECTED_NO_DATA; monitor failover after confirmed no-data or
  disconnect; observation store round trip, expiry, cap and ranking.
- Earlier local check (not yet committed): NetLab port from `hamin/aether-lab` passed 85/85 tests.

Not run: Android Gradle compile of the Android glue (`AndroidVpnEngine`, `V3EngineRuntime`,
`AndroidEngineAutoActions`, `AngApplication` hook), full unit-test tasks, `hamin-build.yml`, APK build, any A73 device
test. The sandbox has no Android SDK, Gradle cache, NDK, Go or Rust. The Android glue was written against existing app
APIs and read in source, but it has not been compiled yet; CI must run before anyone treats this branch as buildable.

## Commits on `hamin/v3-core`

- `b01a0a8` fix(v3): harden AutoOptimizer rollback, trial cap and pre-apply guard
- `3b53002` test(v3): add AutoOptimizer regression tests for rollback, cap and guard
- `b5a9dd9` feat(v3): include measured throughput in trial scoring
- `82a5eb0` feat(v3): detect latency success without real data transfer
- `6da9d5d` test(v3): cover throughput part in trial decision
- `d9515cc` feat(v3): add engine monitor and observation store for real VPN samples
- `edb5524` feat(v3): connect monitor, failover, memory and optimizer actions to Android engine
- `4485460` feat(v3): start engine monitor in the daemon process

## Next steps

1. Run CI `hamin-build.yml` on `hamin/v3-core` (`gradle_mode=strict`, `signing=release`) and fix any Android compile
   errors in the engine glue. First check `AndroidVpnEngine.measureLatency` (RealPingWorkerService callback typing),
   `AndroidEngineAutoActions` settings calls and `AngApplication.getProcessName()`.
2. Device acceptance on A73: verify traffic stats reading, real-ping result, exit-IP request, DNS check, failover
   restart, stability samples, memory ranking and the optimizer trial rollback on real traffic.
3. Wire the UI later (home HAMIN AI button, health card, IP Lock alert) using the saved `hamin_v3_*` keys; UI, map,
   backup screens, profile management and legacy lab modules were intentionally not modified in this step.
4. Port the NetLab cores from `hamin/aether-lab` if still wanted; not needed for the fixes in this step.
5. Bump to 3.0.0 (versionCode > 4000768) only after CI and device acceptance pass.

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

HAMIN AI, network lab and statistics screens are built on the integration branch (see the checkpoint below).
Screens without a UI yet (HAMIN AI, network lab, statistics) have no design work to apply; new screens should use
`Aurora.palette`, `GlassCard`, `AuroraButton`, `StatusPill`, `AuroraChoiceRow`, `AuroraBottomSheet` and `AuroraAlertDialog`.

## Integration checkpoint (branch `hamin/v3-integration`, 2026-12-29)

Branch `hamin/v3-integration` from `hamin/v3-aurora-design` @ `b48a5c5d`, with `hamin/v3-core` @ `52bb559c` merged
(`--no-ff`, base `c605606a`). This section supersedes the "Not run" notes above for the merged code.

| Commit | Section |
|---|---|
| `ff48968e` | Merge of `hamin/v3-core` (no textual conflicts; this file auto-merged with both histories kept) |
| `1fcb12ca` | Merge fixes: missing `cancel` import in the engine runtime; IPv6 setting read with `DEFAULT_IPV6_ENABLED` (existing source test) |
| `0c0639a7` | Scoring fixes a/b/c with tests (`V3ScoringFixesTest`, 13) |
| `457fab83` | Engine lifecycle, persisted history and UI state (`V3IntegrationStateTest`, 7) |
| `483ce64f` | HAMIN AI, Network Lab and Statistics screens; Tools tab entry points; en + fa strings |

What changed:

- Lifecycle: `V3EngineRuntime.onCoreStarted` / `onCoreStopping` are called from `CoreServiceManager` (daemon process).
  No loop while disconnected; the `AngApplication` always-on hook was removed. One real sample every 20 s (delay through
  the running core + one DNS lookup); exit IP through the tunnel at most every 5 min; app requests read from local
  storage every 5 s while connected.
- Traffic: `CoreServiceManager.queryAllOutboundTrafficStats` also adds proxied bytes to process-lifetime totals
  (`proxiedTrafficTotals`), so the speed notification and the monitor no longer take each other's counter reads.
- Automatic actions run only when the HAMIN AI automatic switch is on (default off). Failover switch and optimizer
  changes pass `SecureRoutingGuard`, keep the session open across their own restarts, and record the previous profile so
  the user can undo a switch. With the switch off a failing route is only reported (`FAILOVER_SUGGESTED`).
- Optimizer: existing `AutoOptimizer` unchanged; runs after 3 weak samples in a row (at most every 30 min) or on
  "Optimize now". Candidates: best two other profiles not known as slow, then the Mux flip.
- Network Lab: `LabRunner` runs one variable (server, DNS, Mux, IP version) on real profiles, guard-checks preview and
  applied policy, measures before/after, and always restores; Stop takes effect after the current trial.
- Storage (settings MMKV, multi-process, bounded): sessions 200, events 100, lab results 60, live status, lab status,
  automatic switch, request slot. No server address, credential or exit IP is stored (exit country only). These keys are
  part of the existing whole-MMKV backup.
- UI state: `V3UiRepository.state` (StateFlow) polls local storage every 2 s only while a screen collects it.
- Scoring: (a) `LabEngine` throughput weight 25/100 and `SLOWER_REAL_TRAFFIC` guard (candidate below 50 % of current
  throughput when current ≥ 256 kb/s, or real delay > 2 × current + 200 ms, is never kept); `NetworkMemory` keeps
  throughput and ranks routes below 25 % of the best known throughput last. (b) `TrafficFlowTracker`: uplink ≥ 256 B per
  window with flat downlink for 20 s is `SENDING_NO_RESPONSE` (data failure); both counters flat is `IDLE` and stays
  healthy. (c) Unknown jitter (fewer than 3 delays) is left out and the other weights renormalized, in both
  `StabilityScorer` and `LabEngine`. Changed expectations in old tests: zero bytes both ways is now idle, not no-data;
  `decide(high, low)` now reports `SLOWER_REAL_TRAFFIC`.

Checks (local Gradle, `--dependency-verification strict`, CI-built AAR): four variants compile
(playstore/fdroid × debug/release); `testPlaystoreDebugUnitTest` and `testFdroidDebugUnitTest` 1169/1169 each
(1131 before the merge, 1149 after it); `ci/check-pins.sh` passed. Not run: lint, instrumented tests, APK build, CI,
device test on A73.

Not changed: VPN core (Xray, AAR, native), signing, versionName/versionCode, `hamin-build.yml`, dependencies,
verification metadata, kill switch, IP lock, routing settings and guard, undo/rollback, encrypted backup.

Next (exact checkpoint):
1. Device test on A73 (debug build): connect, open Tools → HAMIN AI; confirm live status fills within ~20 s, delay and
   throughput are plausible, idle shows "Idle, no traffic", Statistics records a session on disconnect with bytes and
   exit country.
2. Turn automatic mode on, block the server (or pick a dead profile) and confirm one failover switch, its event and Undo.
3. Network Lab: run DNS and Mux on a live connection; confirm results persist and settings are restored after each trial.
4. Watch battery/CPU for 30 min connected; the loop must stop on disconnect.
5. Then CI `hamin-build.yml` on this branch (only when the owner asks), and 3.0.0 version bump after acceptance.

## Open limits

- Online model use needs an approved provider key outside the repo; until then only local operation is active.
- Real Connect, failover, memory and optimizer measure live on real tunnel traffic; unit tests with fixture numbers
  prove logic only.
- The outbound traffic counters reset on each read and the speed notification also reads them; the monitor
  additionally treats a successful tunneled exit-IP response as proof of data flow. This needs device confirmation.
- `AndroidEngineAutoActions` restarts the core to apply a change and waits for it in `measure`; timing on a real
  device is not yet tested, and its DNS/IP-version value mapping follows existing settings keys only.
- 3.0.0 version bump, upgrade test over 2.5.0 and final APK delivery are not done.

## 2.5.1 UI completion pass (2026-12-30, branch `hamin/v3-ui-completion`)

Connect best (reuses JitterEstimator, HealthThresholds, NetworkMemory), offline GeoIP country from the bundled
geoip.dat, encrypted backup wired into the Backup screen (EncryptedBackup v2 format), AMOLED window background,
version 2.5.1 / 769. Details and device checklist: [V3_UI_COMPLETION.md](V3_UI_COMPLETION.md).

