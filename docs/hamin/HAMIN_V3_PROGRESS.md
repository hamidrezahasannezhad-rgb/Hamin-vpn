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

## Open limits

- Online model use needs an approved provider key outside the repo; until then only local operation is active.
- Real Connect, failover, memory and optimizer measure live on real tunnel traffic; unit tests with fixture numbers
  prove logic only.
- The outbound traffic counters reset on each read and the speed notification also reads them; the monitor
  additionally treats a successful tunneled exit-IP response as proof of data flow. This needs device confirmation.
- `AndroidEngineAutoActions` restarts the core to apply a change and waits for it in `measure`; timing on a real
  device is not yet tested, and its DNS/IP-version value mapping follows existing settings keys only.
- 3.0.0 version bump, upgrade test over 2.5.0 and final APK delivery are not done.
