# Aether auto-configuration — audit and HAMIN implementation

Branch `hamin/aether-autoconfig`, based on `main` 5d5db3258a1b856a21b05b06ab58f3984c8e19a4 (PattNG 2.4.4-P78, 79e2b783).
Aether submodule unchanged: CluvexStudio/aether d58f9d568083129ce2c767c85054021eb3ee6a38 (= tag v2.4.0).

## 1. What PattNG 2.4.5-P79 and 2.4.5-P80 contain

| Tag | Commit | Release note | Aether-related change |
|-----|--------|--------------|-----------------------|
| 2.4.5-P79 | 1c24df0e73e8199e864314c90a008c258ce2a830 | "." | **None.** 71 files, +869/−445: subscription update options, per-subscription refresh, TV D-pad/UI fixes, translations, Kotlin 2.5.0 / Compose BOM / Mockito bumps, CI lockfile. The only "aether"/"warp" hits in the diff are context lines and Luri-Bakhtiari WARP key strings (translation only). |
| 2.4.5-P80 | 3b6e3e8c1b5a3c204e1342da312a1d81102c35af | "Fix geo files update bug" | **None.** One change: AndroidLibXrayLite submodule 21404f2a → a746c541. |

Submodule pointers: aether `d58f9d56` and hev-socks5-tunnel `75dbc1e9` are identical in P78, P79 and P80.
Upstream branches checked as well: `my-releases` (one commit after P80, DNS routing), `copilot/change-aether-settings-implementation` (Sept 2026, older than P78). No newer Aether auto-configuration code exists in PattNG.

**Conclusion:** there is nothing Aether-related to port from P79/P80. The features in the goal list either already exist in our baseline (inherited from P78) or exist in no PattNG release.

## 2. What the baseline (P78) and the pinned engine already do

The app runs Aether as a CLI child process (`AetherCoreManager`, `binary(context)`), not via JNI, although the crate also builds a cdylib/ffi.

| Goal | Present in baseline? | Where | Engine (d58f9d56) support |
|------|----------------------|-------|---------------------------|
| Get new WARP keys | **Yes** | `ServerAetherKeysActivity`, `AetherKeysViewModel`, `AetherKeysRepository`, `core/AetherKeys.kt`, `AetherIdentityManager.renew` | `--register all|wg|masque|gool|gool-classic|mim`; Cloudflare WARP client API `https://api.devices.cloudflare.com/v0a4471/reg` (Host fallback `api.cloudflareclient.com`), `--api-address/--api-sni/--api-host`, fragment, ECH, TLS fingerprint. Keys stored as files in the app's Aether identity dir; old keys kept until new ones are ready. |
| Scan for endpoint | **Yes** | Editor "Scan" button → `ServerAetherViewModel.scan` → `AetherScanner.scan` → `AetherCoreManager.runUntil(buildArguments(scan=true))`; endpoint read from core log lines; 8 min timeout; Cancel button; blocked while a live session uses the same key (`AetherSession.disturbedByScanOf`) | `--scan turbo|balanced|thorough|verified|ironclad`, `-4/-6/--dual`, `--noize`, `--exit-loc`, scan runs in the Rust engine (`prober.rs`, `wg_prober.rs`). |
| Config without fixed IP/port, reuse last good endpoint, rescan when needed | **Yes (engine side)** | A profile with blank address/port gets no `--peer`; sessions get `--quick-reconnect` | `lastconn.rs`: remembers the last working peer + up to 8 recent ones per carrier (masque-h3 / masque-h2 / wireguard); with `AETHER_QUICK_RECONNECT=1` it verifies each before use, scans fresh if none answers; the MASQUE loop also rescans after a failed scan ("rescanning shortly", lib.rs). WireGuard path checked only for the cache (lib.rs ~2504). Note: one cache per carrier, shared by all profiles, not per profile. |
| Test protocol/transport/IP combinations and save working ones | **No** (not in any PattNG release) | — | Supported: every combination is a normal scan. **Implemented here** (section 3). |
| Edit / rename / duplicate / reconnect / rescan of saved profiles | Yes (generic v2rayNG profile list + Aether editor) | — | — |
| Multi-hop chain builder | Two-hop WARP protocols exist (GOOL, MIM, WG-over-MASQUE with `--wiw-scan/--mim-scan`); generic proxy chains exist (`ProxyChainMembers`) | — | **Deferred** (section 5). |

**Nothing needs a newer Aether.** Upstream aether HEAD (ef06971, 2026-11-19) is 74 commits ahead of d58f9d56, 48 files, +6969/−5683, same crate version 2.4.0, untagged. Relevant but not required: `f317050 api: honour excluded gateways in a MASQUE scan`, `c937531 cli: run WireGuard when only --wg-peer is given`, `9db7e8d account: try the API edges when --mark rules out names`. Bumping would need a separate review (large Rust diff, new content manifest `ci/manifests/aether.sha256`, Cargo.lock review, rebuild of all ABIs).

## 3. Implemented on this branch (HAMIN, not a port)

- `core/AetherAutoConfig.kt` (pure Kotlin): plans combinations (MASQUE × {h3,h2} × {v4,v6,both}, WireGuard × {v4,v6,both}; max 12; two-hop protocols refused; with Tor/Psiphon *reverse* MASQUE collapses to h2 as the core does), builds the scan candidate as a copy of a base profile with endpoints cleared (base untouched), turns a scan result into a new profile — either **pinned** (address/port written) or **auto** (no endpoint → engine lastconn + rescan) — and makes unique remarks (`Aether auto MASQUE h3 v4`, then ` 2`, ` 3`…). Refuses non-Aether bases, hand-written commands, Tor-only/Psiphon-only.
- `core/AetherAutoConfigRunner.kt` (pure Kotlin + coroutines): runs the plan sequentially; per-combination timeout (default 3 min, below the scanner's 8 min); cancellation propagates into the scan (whose core `runUntil` ends); events `Started / Trying(i of n) / Output / Saved / Failed(NOT_FOUND|TIMED_OUT|INVALID_RESULT|INVALID_PROFILE|ERROR)`; refuses to start, and stops mid-run, when a scan would disturb a live Aether session using the same key; validates each profile with the editor's checks before saving; saves **only as new profiles**; optional stop-at-first-success.
- `vm/AetherAutoConfigRepository.kt` (Android glue, **not compiled**): reuses `AetherEditorRepository` (core present, live session, scan, taken ports, listen port), `AetherFmt.normalize` for validation, `MmkvManager.encodeServerConfig("", …)` to add (blank id → new id, never overwrite), `AngConfigManager.generateDescription`.

VPN lifecycle: the scan core is a child process of the app; `CoreVpnService.configurePerAppProxy` always leaves the app's own package out of the VPN, so scans dial WARP directly through the app's Xray Aether exit-node, never through the tunnel. Upstream only blocks a scan when the live Aether session shares the scanned protocol's key; the runner applies the same rule before each combination.

## 3b. Aether Lab, Priority 1 (branch `hamin/aether-lab`)

Capability inventory and compatibility matrix: `docs/hamin/AETHER_CAPABILITIES.md`. New pure-Kotlin modules in `core/aether/` (package `com.v2ray.ang.core.aether`), all JVM-unit-tested; they reuse `AetherAutoConfig`, `AetherAutoConfigSource`, `AetherAutoConfigFailure`, `AetherEndpoint`, the option enums and `AetherFingerprint.arguments`, and leave `AetherAutoConfig.kt`/`AetherAutoConfigRunner.kt` unchanged:

- `AetherCapabilityRegistry`: capabilities with support level (core / app-only / unsupported), location, exact options, UI exposure; `KNOWN_FLAGS` = the exact option list of `cli.rs` (checked mechanically: identical); `problemOf(args)` rejects any unknown option or missing value. AmneziaWG, a core scan-timeout option and a core candidate-count option are marked unsupported.
- `AetherRegistrationManager`: does **not** build arguments a second time (`AetherKeys.arguments` stays the builder); checks a built list against the core, reads the kind as the core does (last `--register`), keeps valid keys unless `replaceExisting` (`decide`), narrows a renewal to the missing keys or refuses when that is impossible (`narrowedKind`), validates identity files as `config.rs` loads them, parses the core's registration lines and errors into a redacted outcome.
- `AetherRedactor`: masks `access_token`, `wg_private_key`, `key_pem`/PEM private keys, API JSON `token`/`private_key`, `Bearer` headers, `--access-secret/--access-token/--access-id` values; used on every event, report and error detail of the lab.
- `AetherEndpointScanner`: contract check of the runtime scan arguments (`expectedScanArguments`/`checkScanArguments`), progress parsing (scan header, candidate ok with RTT, best, selected, deadline, IPv6 fallback, cached gateways, errors), `lastconn` parsing with per-carrier reuse, IPv4/IPv6 choice as the core falls back, reconnect decision (pinned → dial; auto → quick-reconnect on remembered gateways of its IP version, or scan; repeated failures → lab rescan, rate-limited).
- `AetherAutoConfigGenerator`: stages `ENDPOINT_FOUND → CONFIG_GENERATED → CONFIG_VALIDATED → CONNECTED → INTERNET_VERIFIED → BENCHMARKED`, each reached only on its own evidence; limits for whole-run duration, per-combination timeout, candidate count, stop after N successes, the stage required to save; cancel propagates into the scan; per-combination report with failure kind, failed stage and redacted detail. A live check needs an `AetherLiveVerifier`.
- `AetherProfileRepository`: save as a new pinned/auto profile, rename (the only in-place change, remarks only, unique), duplicate, delete only with confirmation, rescan saved as a new profile, reconnect plan; never overwrites an original.
- `vm/AetherLabRepository.kt` (**not compiled**): MMKV store, live check through `AetherDelayTester.measure` (cannot separate "no tunnel" from "no internet", so CONNECTED is only claimed with an answered request), registration through `AetherKeys.runArguments` + `AetherIdentityManager.renew`, lastconn file reading, IPv4/IPv6 detection from `LinkProperties`.

Limits of what the lab can promise: the core has no option to cap its scan time or candidate count, so those limits are the app's (per combination and per run). A remembered gateway is per key and carrier, not per profile. "Benchmarked" is one HTTP round trip through the tunnel (best of two), not a throughput test.

## 4. Not done (needs a build to verify)

- No ViewModel, screen, menu entry or strings yet: neither the runner nor the Aether Lab modules are reachable from the UI. Wiring it (a Compose screen with the plan choices, progress list, Cancel, "pin endpoint" switch) is the next step and should be done together with the first build that can compile it.
- `AetherAutoConfigRepository` and `AetherLabRepository` were written against the baseline APIs but never compiled; nothing was run on a device.
- A "found endpoint" means the core completed its scan (handshake; plus data check in `verified`/`ironclad` modes). It is not a speed/real-traffic benchmark.

## 5. Multi-hop decision: deferred

Reasons: (a) two-hop WARP needs distinct outer/inner hops and protocol-specific scan rules already encoded in the editor (`--wiw-scan`, `--mim-scan`, gateway-only result for WG-over-MASQUE); auto-generating them doubles the scan time per combination and the editor's own result handling (`applyScanResult`) is UI code not yet covered by a pure helper; (b) generic proxy chains (Aether behind/ahead of Xray profiles) depend on user profiles whose reachability cannot be tested without a running build; (c) no PattNG release provides a builder to port. Revisit after the UI for single-hop auto-configuration is built and tested on a device.
