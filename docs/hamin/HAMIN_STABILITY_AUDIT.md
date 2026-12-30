# HAMIN VPN — Stability, Quality and Safety Audit

Branch: `audit/hamin-stability-251` (base `hamin/v3-core` @ `52bb559`). No merge, no release, no UI change, no signing change.
Audited source: GitHub `hamidrezahasannezhad-rgb/Hamin-vpn`, branch `hamin/v3-core`.
Reference repos checked for recent stability fixes: `2dust/v2rayNG` (master, 2.4.9, 2026-12-25) and `patterniha/PattNG` (master, 2026-12-26).

## Status of this audit

- Pure-Kotlin V3 cores were compiled with JDK 21 and kotlinc 2.2.20 and tested with JUnit Console 1.10.2: **40 tests found, 40 passed, 0 failed**.
- Android glue files (services, handlers, engine bridge) were **not compiled and not run** in this audit: there is no Android SDK, Gradle cache or device here. Every Android-side fix below is a small source edit and still needs a CI build and a device check.
- **No battery, CPU, RAM, APK-size or build-time numbers are claimed.** None of those were measured in this audit. Where a number would be useful, the report says it is unmeasured.
- `HAMIN` has no unit tests that construct Android `Service`/`Context` objects; the tests added here cover pure logic only.

## 1. Memory leak

| # | File | Cause | Importance | Fix | Proof | Result |
|---|------|-------|-----------|-----|-------|--------|
| M1 | `V2rayNG/app/src/main/java/com/v2ray/ang/service/QSTileService.kt` | `onStartListening()` registered a new `BroadcastReceiver` on each call without unregistering the previous one. A second call without `onStopListening()` left the old receiver registered forever. | Medium | Added `unregisterMessageReceiver()`; called before each register and in `onStopListening()`. | Source review; not run. | Fixed in source; needs CI/device check. |
| M2 | `V2rayNG/app/src/main/java/com/v2ray/ang/handler/NotificationManager.kt` | `cancelNotification()` returned early when the service `SoftReference` was cleared, before `speedNotificationJob?.cancel()`. The 3-second stats coroutine then outlived the service. | Medium | Cancel the job and clear static refs first, then stop foreground if the service is still there. | Source review; not run. | Fixed in source; needs CI/device check. |
| M3 | `V2rayNG/app/src/main/java/com/v2ray/ang/hamin/v3/engine/AndroidVpnEngine.kt` | `measureLatency()` created a `RealPingWorkerService` (own thread pool) every monitor tick and never cancelled it after `Result`. The worker kept its dispatcher and native wait until it finished on its own. | Medium | Cancel the worker after the first `Result` and on `Finish`. | Source review; not run. | Fixed in source; needs CI/device check. |
| M4 | `.../service/ProcessService.kt` | `CoroutineScope(Dispatchers.IO).launch { Thread.sleep(50); process?.waitFor() }` is untracked and blocks an IO thread for the whole process life. Root mode only. | Low | Reported: use one managed scope and `process.waitFor()` without `Thread.sleep` in a coroutine. | Source review. | Not changed (low use, no test harness). |
| M5 | `.../core/CoreServiceManager.kt` | `stopCoreLoop()` starts an unmanaged `CoroutineScope(Dispatchers.IO).launch { coreController.stopLoop() }` per stop. | Low | Reported: keep one stop job and await it with a timeout. | Source review. | Not changed (see §5 race). |

No leak found in `NetworkMonitor` (handover scope cancels children on unregister), `RealPingWorkerService` (dispatcher closed after `joinAll`), `SubscriptionUpdateService` (job cancelled in `onDestroy`), `CoreRootService` lifecycle, or the V3 pure classes.

## 2. Unnecessary CPU and RAM use

| # | File | Cause | Importance | Fix | Proof | Result |
|---|------|-------|-----------|-----|-------|--------|
| C1 | `.../hamin/v3/engine/V3EngineRuntime.kt` | The daemon loop woke every 15 s even while the VPN service was stopped, after any component (tile, widget) started the `:daemon` process. | Low | Idle poll is now `IDLE_DELAY_MS = 60_000`; running poll stays 15 s. | Source review; not run. | Reduced, not eliminated. Proper start/stop lifecycle is in §9 (architecture). |
| C2 | `.../hamin/v3/engine/AndroidVpnEngine.kt` + `V3EngineRuntime.kt` | While VPN runs, every 15 s tick does: real-ping delay test (builds a full Xray test config + native probe), an exit-IP HTTP request (5 s timeout), a DNS lookup, 4 tunnel-counter reads and 5 MMKV writes. This runs also with the screen off. | High (battery/CPU) | Report only: adaptive interval (slower when screen off / dozing), exit-IP check every N minutes, reuse traffic/latency data instead of a full real-ping every tick, skip unchanged MMKV writes. | Source review. No power measurement done. | Not changed (architecture; needs device measurement). |
| C3 | `.../core/CoreServiceManager.kt` + `NotificationManager.kt` + `AndroidVpnEngine.kt` | `queryAllOutboundTrafficStats()` resets the core counters on each read. The speed notification reads every 3 s and the V3 monitor reads every 15 s, so each reader steals bytes from the other and both throughput values are wrong. | Medium | Report only: one owner that reads on a fixed cadence and publishes a cached snapshot to both consumers. | Source review. | Not changed (cross-module change). |
| C4 | `.../core/CoreServiceManager.kt` | `launchCore()` reads and decodes the selected profile, and `orderedCandidates()` decodes every profile on every 15 s tick. | Low | Report only: cache profile version list; invalidate on profile change. | Source review. | Not changed. |
| C5 | `.../handler/NotificationManager.kt` | Speed job is stopped on `ACTION_SCREEN_OFF` (good) but the V3 monitor keeps full sampling (see C2). | High (same as C2) | Covered by C2. | Source review. | Not changed. |

## 3. Battery during long connections

- No battery measurement was done (no device). The items below are from source review only.
- Highest expected drain: the 15 s V3 monitor tick with real ping + exit-IP HTTP + DNS + native stats reads, active during the whole connection including screen off (§2 C2). The app holds a foreground service with `specialUse` type and `setOngoing(true)` (required for VPN); `foregroundServiceType="specialUse"` avoids the `dataSync` 6 h limit on Android 15/16.
- No `WakeLock`, `AlarmManager` or `Handler.postDelayed` loops exist outside `DialerWebviewService` (UI helper). `NetworkMonitor` uses only the platform network callback.
- `useLegacyPackaging = true` and `keepDebugSymbols` affect size, not runtime.
- Proposed before/after test on a device: 30 min idle VPN with screen off, compare `adb shell dumpsys batterystats com.hamin.vpn` partial wakelocks, mobile-radio active time, CPU time and wakeup count, with the current 15 s tick vs an adaptive tick. Record the numbers; do not publish estimates.

## 4. Coroutine and thread management

- `V3EngineRuntime`: single `SupervisorJob + Dispatchers.IO` scope, `CancellationException` rethrown, tick errors logged and loop continues. Good. `stop()` cancels job and scope. No unstructured child scopes.
- `CoreServiceManager`: `connectionTestScope` and `aetherScope` only cancel children, not the scope; that is intended for process-lifetime singletons. `stopCoreLoop()` and the restart handler use unmanaged `CoroutineScope(Dispatchers.IO/Default)` (see M5, §5).
- `RootLanSharing.stopClientSharing()` calls `runBlocking { lanShareJob?.cancelAndJoin() }` on the caller thread; the caller is the service stop path on the main thread. When root LAN sharing is enabled this can block the main thread behind a `su` call. **Report only** (root-only feature): make teardown async or bound it.
- `AndroidEngineAutoActions.measure()` wraps up to ~20 s of waiting and probing in `runBlocking`. It has no production caller yet. **Report only:** make `measure` `suspend` or guarantee it never runs on the main thread.
- `RealPingWorkerService.cancel()` starts a dedicated thread for the JNI cancel call; correct (does not block caller). Bounded by one thread per cancel.
- `NotificationManager.updateSpeedNotificationOnce` skips stats queries when called too soon; duplicate work is covered in §2 C3.

## 5. VpnService lifecycle

- Reviewed `CoreVpnService`: `onCreate` registers the `SoftReference` control, `onStartCommand` enters foreground first, supports always-on start (`intent == null || SERVICE_INTERFACE`), uses a start lock, falls back from IPv6 to IPv4, fails closed when tun2socks cannot start, `onRevoke` stops, `onDestroy` stops the core and closes the interface. This is solid.
- **Race found (not changed, medium risk):** `stopAllService()` calls `stopSelf()`, sleeps 100 ms on the **main thread**, then closes `mInterface`; `CoreServiceManager.stopCoreLoop()` stops the native loop asynchronously in an untracked coroutine. Fast restart can start a new loop before the old stop finished; `CoreProxyOnlyService.onDestroy()` does not wait at all. Proposed fix: one tracked stop job in `CoreServiceManager` with `join`/timeout, and remove the main-thread `Thread.sleep(100)`.
- **Failover/restart from background (not changed, high risk on Android 12+/16):** `AndroidVpnEngine.switchProfile()` and the notification restart action go through `LauncherManager.restartService()` → broadcast → stop service → after 500 ms `LauncherManager.startService()` from a background coroutine. Android 12+ limits starting a foreground service from the background; if the system refuses it, `LauncherManager` catches the exception and the VPN stays stopped. Proposed fix: restart the core in place using the existing reload path (`CoreServiceManager.reloadCore`, currently private) while the foreground service stays up, instead of stop + start. Needs design + device test.
- The V3 `RoutingPolicy.killSwitchEnabled` is read from `SettingsManager.isVpnMode()`; it is the VPN-mode flag, not an OS kill switch. The guard therefore can never observe a real kill-switch change. Report only; document it for the AI feature.

## 6. Background service on Android 16 (targetSdk 37)

All three core services and the test/subscription services declare `foregroundServiceType="specialUse"` with a `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` property and start with `startForegroundService`; `NotificationManager.ensureForeground()` fulfils the 5 s contract even on duplicate starts. `specialUse` is not subject to the Android 15/16 `dataSync`/`mediaProcessing` timeouts. Not tested on an Android 16 device. Open points to verify on device:
- Always-on VPN restart (system start with null intent) after process death;
- Boot start with `specialUse` FGS on Android 16 (direct boot path skips when the user is locked);
- Restart/failover from background (see §5; most likely failure point).

## 7. Possible crashes and ANRs

- Fixed sensitive/unbounded items are in §1–§2. Other findings, report only:
  - `CoreVpnService.stopAllService()` main-thread 100 ms sleep (§5).
  - `AndroidEngineAutoActions.measure()` `runBlocking` (§4).
  - `RootLanSharing.stopClientSharing()` `runBlocking` on main thread (§4).
  - `CoreServiceManager.onAetherExit()` returns silently when the `SoftReference` to the service is cleared, leaving Xray running without its Aether core. Consider logging + main-executor retry.
  - `CoreVpnService.configureVpnService()` uses `builder.establish()!!` — an `establish()` null is caught by the surrounding `try/catch` and stops the service cleanly, so it does not crash; keep it that way.
  - New V3 pure fix: see §12 D1 (stability score dropped disconnect history).

## 8. Service stop and restart

- Stop paths: notification action, UI broadcast, `onRevoke`, `onDestroy`, QS tile, `RootServiceLifecycle`. Each calls `stopAllService`/`stopCoreLoop`; receivers are unregistered with try/catch; notifications cancelled.
- Restart paths: `MSG_STATE_RESTART` ordered broadcast, `LauncherManager.restartServiceOrStart()`, and V3 failover. Risks are the async native stop (§5) and background FGS start (§5).
- `stopCoreLoop()` guards `if (isRunning())` before the native stop; `stopLoop()` itself is async as noted.
- QS tile receiver duplication is fixed (§1 M1).

## 9. Old or incompatible dependencies

- `V2rayNG/gradle/libs.versions.toml`: AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, AndroidX Core 1.20.0, Activity 1.13.1, AppCompat 1.8.0, OkHttp 5.5.1, Coroutines 1.11.0, Gson 2.15.0, MMKV 1.3.17, WorkManager 2.12.0, Lifecycle 2.11.1, CameraX 1.6.2, Coil 3.7.0, zxing 3.6.0, JUnit 6.1.3, Mockito 5.25.0. These match the latest upstream `2dust/v2rayNG` 2.4.9 bump set (checked 2026-12-30). Gradle wrapper 9.9.4 and NDK 30.0.16248370 are current with upstream.
- `.github/workflows/test.yml` uses floating action tags (`actions/checkout@v7`, `gradle/actions/setup-gradle@v6`, `robinraju/release-downloader@v1.13`) and downloads an upstream `libv2ray.aar`; the pinned, reproducible build is `hamin-build.yml`, which pins actions by SHA. Treat `test.yml` as convenience only.
- **Android 16 KB page size:** Android 15+ devices with 16 KB pages require 16 KB-aligned native libraries. CI does not run `zipalign -c -P 16` on the release APK. Proposed CI check; not added here (workflow change).
- Submodule `AndroidLibXrayLite` points to `patterniha/AndroidLibXrayLite` (pinned in `ci/pins.env`), `hev-socks5-tunnel` to `heiher/hev-socks5-tunnel`; versions could not be checked here because submodules are not present in the archive.

Upstream and PattNG recent stability fixes (checked, already present or superseded in HAMIN):
- `2dust/v2rayNG` 2.4.9 (2026-12-25): Mux support (#6534), discard stale certificate lookups + Hysteria2 guard (#6651), inactive XHTTP extras cleanup (#6650), clear stale Gecko packet sizes (#6646), reset incompatible TCP/KCP headers on transport change (#6645), QR scan memory limit (#6631), backup archive creation off main thread (#6623), reject malformed download URLs (#6628), deps bumps (Coil 3.7.0, zxing 3.6.0, Activity 1.13.1, Core 1.20.0, Gradle 9.9.4, hev-socks5-tunnel 2.21.0). HAMIN already carries those dependency versions and the PattNG service/network hardening (`HandoverGate`, `ReloadOutcome`, `NetworkMonitor` gate, `releaseAfterStoppedReload`) which is newer than upstream.
- `patterniha/PattNG` (2026-12-26): `AndroidLibXrayLite` updates and the Base64 stray-character fix. HAMIN's HAMIN-specific `CoreServiceManager`/`NetworkMonitor`/`NotificationManager` differ from PattNG and include extra fixes; a periodic rebase on PattNG is recommended to pick future core updates.

## 10. Sensitive data and logs

| # | File | Cause | Importance | Fix | Proof | Result |
|---|------|-------|-----------|-----|-------|--------|
| S1 | `.../core/CoreServiceManager.kt` (`launchCore`) | `LogUtil.d(TAG, result.content)` wrote the full built Xray config (server address, user UUID/password) to logcat on every start when debug level is enabled. | Medium | Log only status and length. | Source review. | Fixed in source; needs CI check. |
| S2 | `.../handler/AngConfigManager.kt` (`updateConfigViaSub`) | `LogUtil.i(TAG, url)` logged the subscription URL, which often contains a secret token, at info level. | Medium | Log the remark (profile name) instead. | Source review. | Fixed in source; needs CI check. |

Report only (need a product decision, not changed):
- **`allowBackup="true"` with no `fullBackupContent`/`dataExtractionRules`** in `AndroidManifest.xml`: Android cloud/device-transfer backup can copy the `files/mmkv` stores (profiles, subscription URLs, credentials, WebDAV config). Proposed: `allowBackup="false"`, or backup rules that exclude `mmkv` (the app already has its own encrypted backup).
- `usesCleartextTraffic="true"` and `network_security_config.xml` with `cleartextTrafficPermitted="true"` and `<certificates src="user"/>` trust user CAs for all hosts. Needed for local proxy? If not, scope cleartext to `127.0.0.1`/localhost and keep system CAs.
- Logging uses `android.util.Log` only (no file logging). Default level is `warning`; the two leaks above only appear if the user raises the level, but they are still removed.

## 11. GitHub Actions and build time

- `hamin-build.yml` is hash-pinned and reproducible: `xray-aar` (Go tests + gomobile bind + geo hash checks, 60 min timeout) then `apk` (hev-socks5-tunnel, Rust Aether, Psiphon Go, lyrebird Go, source AAR, signing check, release build, checks, 120 min timeout). `build.yml` is the Windows video tool and is unrelated to the Android app.
- Build-time findings (no run/measurement done here):
  - The `apk` job starts Gradle three times with `--no-daemon` (unit tests, license report, assembleRelease) and has no Gradle dependency cache action (only `test.yml` has `gradle/actions/setup-gradle`). Combining these into one Gradle invocation and adding the Gradle cache should cut time; measure on a run.
  - Unit tests run twice (`testPlaystoreDebugUnitTest` and `testFdroidDebugUnitTest`); the flavors differ only by applicationId suffix on the same sources.
  - `assembleRelease` builds 2 flavors × (4 ABI splits + universal) APKs; artifacts are all uploaded.
  - `test.yml` is unpinned and pulls an upstream AAR; do not use it as the release gate.
  - No CI change was made in this audit (workflow changes need a run and secrets).

## 12. APK size reduction without dropping features

No APK was built or measured here, so no size numbers are given. Options from source review:
- `release { isMinifyEnabled = false }` and no `isShrinkResources`: code and resources are not shrunk. Enabling R8 + resource shrinking with keep rules (Gson DTOs, MMKV/WorkManager/reflection users) is the largest expected saving but needs an APK build + full smoke test; **high risk, report first**.
- `packaging.jniLibs.keepDebugSymbols += "**/libgojni.so"`: AGP keeps symbols; gomobile already links with `-ldflags='-s -w'`, so the gain is expected to be small, but the CI check compares `libgojni.so` hashes with the source AAR, which depends on this behavior. Leave it.
- `useLegacyPackaging = true` compresses native libs inside the APK (smaller download, larger installed size). Keeping it favors APK size.
- ABIs: release includes `armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64` splits plus a universal APK. `x86`/`x86_64` are mainly emulator targets; dropping them (or from the universal APK) reduces size. Product decision.
- `ci/geo` assets (geoip.dat 17.2 MB, geosite.dat 13.5 MB, geoip-only-cn-private.dat 0.14 MB before compression) are bundled in the AAR assets. Shipping a smaller geo subset or downloading on demand would reduce install size, but HAMIN is offline-first and routing depends on them; keep, or offer optional packs later.
- `androidx.compose.ui.tooling.preview` is in `implementation` (small runtime cost).
- Locales are already filtered (`localeFilters`), so no unused translation savings are expected there.

## Low-risk fixes in this branch

1. `.../hamin/v3/engine/V3EngineMonitor.kt`: `disconnectCount` was reset on every new running session, so the stability score's disconnect penalty could never be non-zero. It now keeps the count across reconnects and resets only in `reset()`. Test: `V3EngineMonitorTest.disconnectBeforeReconnectLowersStabilityScore` (fails before the fix, passes after).
2. `.../hamin/v3/engine/AndroidVpnEngine.kt`: cancel the real-ping worker after its first result/finish (frees its thread pool and native wait).
3. `.../hamin/v3/engine/V3EngineRuntime.kt`: idle poll 60 s when VPN is stopped.
4. `.../hamin/v3/engine/AndroidEngineAutoActions.kt`: restore actions keyed by `variable:value` instead of `value` only, so one variable's rollback can never remove another variable's restore action.
5. `QSTileService.kt`, `NotificationManager.kt`, `NetworkMonitor.kt`: receiver/job leaks and stale `onLost` clearing of underlying networks (on a make-before-break handover, losing the old network no longer clears the new upstream).
6. `CoreServiceManager.kt`, `AngConfigManager.kt`: secret config and subscription-token logs removed.

## Tests and checks run

- Compile + test pure V3 modules (excluding `AndroidVpnEngine.kt`, `V3EngineRuntime.kt`, `AndroidEngineAutoActions.kt`):
  `40 tests found, 40 successful, 0 failed` (JUnit 5, JDK 21, kotlinc 2.2.20).
- No Android build, lint, CI run, device run or battery/APK-size measurement was performed in this audit.

## Next steps (not done here)

1. Push this branch through CI `hamin-build.yml` (`gradle_mode=strict`, `signing=test`) and fix any compile error in the Android glue edits.
2. Decide and implement the architecture items: V3 monitor start/stop tied to the VPN service and its sampling cadence; single owner of traffic counters; awaited native stop; in-place core reload for failover/restart; backup rules; network security config.
3. Device acceptance on Android 16: failover restart from background, always-on VPN, screen-off battery measurement (with before/after numbers), 16 KB page-size APK check.
4. APK-size experiment (R8 + resource shrink + ABI trim) on a separate branch with full smoke test.
