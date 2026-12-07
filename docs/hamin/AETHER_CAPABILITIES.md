# Aether capability inventory (HAMIN Aether Lab, Priority 1)

Engine: CluvexStudio/aether **d58f9d568083129ce2c767c85054021eb3ee6a38** (tag v2.4.0), read from a checkout of that commit; the submodule pointer in this repository is unchanged.
App: this branch (`hamin/aether-lab`, from `hamin/aether-autoconfig` 6230da39, base `main` 5d5db325).
Core paths below are relative to `aether/aether/src/`; app paths to `V2rayNG/app/src/main/java/com/v2ray/ang/`.
Rule: an option is listed only if it appears in `cli.rs` `parse_args` (lines 570-740). The full option list is mirrored in `core/aether/AetherCapabilityRegistry.kt` (`KNOWN_FLAGS`) and was compared mechanically against `cli.rs`: 0 missing, 0 extra, value/flag arity identical.

## How the app runs the core

- The core is the CLI binary `libaether.so`, launched as a child process (`core/AetherCoreManager.kt:72`, `runUntil` :984, `start` :1003). The crate also builds a cdylib/ffi (`Cargo.toml:12`, `ffi.rs`) which the app does **not** use.
- Built by `compile-aether.sh:124` with `cargo build --release --locked --features tor`, ABIs `armeabi-v7a arm64-v8a x86_64` (`compile-aether.sh:27`, API 29). **No x86 (32-bit) build.** Psiphon is a separate Go binary `libpsiphon-tunnel-core.so` (`AetherCoreManager.kt:75`); Tor bridges need `liblyrebird.so` (:106). CI checks all three per ABI (`.github/workflows/build.yml:215-219`).
- Keys: TOML files in the app's private `files/aether/` (`core/AetherIdentityManager.kt:42-54`), passed to the core as `AETHER_CONFIG`, `AETHER_MASQUE_CONFIG`, `AETHER_WG_CONFIG` (`AetherCoreManager.kt:815-817`).
- Profiles: MMKV, unencrypted, like every other profile (`handler/MmkvManager.kt:75-81`). The app uses no Android Keystore and no encrypted preferences. `AndroidManifest.xml:46` has `android:allowBackup="true"` (see Security).

## Inventory

| Capability | In pinned source? | Core location | Exact CLI args / env | Dependencies / Android notes | Exposed in HAMIN/PattNG UI | Action |
|---|---|---|---|---|---|---|
| **MASQUE over HTTP/3** | Yes (default) | cli.rs:56,121; quic.rs | `--masque`, `--h3`/`--quic`; `--no-quic-v2` | UDP; ports 443,500,1701,4500,4443,8443,8095 (prober.rs:364) | Yes (editor protocol + transport) | Lab: generated |
| **MASQUE over HTTP/2** | Yes | cli.rs:120; masque_h2.rs | `--h2`/`--http2`, `--h2-peer` | TCP; `--fragment` only applies here and to API calls | Yes | Lab: generated |
| **WireGuard (WARP)** | Yes | cli.rs:57; wireguard.rs | `--wg`/`--wireguard`/`--warp`, `--keepalive`, `--no-profile-retry` | UDP; ports `wireguard.rs:743` | Yes (`--no-profile-retry` only via hand-written command) | Lab: generated |
| **AmneziaWG** | **No** | — | none | Not implemented. `aethernoize.rs` has AmneziaWG-*style* junk presets (jc/jmin/jmax/i1-i5) reachable only through `--noize` profile names, talking to Cloudflare's plain WireGuard; no AWG server, no user Jc/S1/H1 params | No | **Unsupported — never offer** |
| **WARP-in-WARP** (classic gool) | Yes | cli.rs:68,76-88; lib.rs:283 | `--gool-classic`, `--wiw-outer`, `--wiw-inner`, `--wiw-peers`, `--wiw-scan` (+ aliases `--gool-outer/--gool-inner/--outer-peer/--inner-peer/--gool-peers/--gool-scan`) | Two WG keys; refused under Tor/Psiphon reverse (cli.rs:236,262) | Yes (editor, outer/inner) | Multi-hop: out of scope |
| **MASQUE-in-MASQUE** | Yes | cli.rs:69-73,90-98; lib.rs:2009 | `--mim`/`--masque-in-masque`, `--mim-outer`, `--mim-inner`, `--mim-peers`, `--mim-scan` | Two MASQUE keys; same carrier both hops | Yes | Out of scope |
| **WireGuard over MASQUE** (gool) | Yes | cli.rs:59-67; lib.rs:271 | `--gool`/`--wiw`, `--gool-peer` | MASQUE key + `aether-masque-gool.toml` | Yes | Out of scope |
| **WARP registration** | Yes | cli.rs:344-356; lib.rs:1095-1230 | `--register all\|masque\|wg\|gool\|gool-classic\|mim` (aliases wireguard, warp, wg-over-masque, wiw, warp-in-warp, masque-in-masque) | Core keeps an existing identity file, never replaces (lib.rs:1148); the app's renewal registers into an empty `aether-renewal/` dir and swaps atomically (`AetherIdentityManager.renew`) | Yes (WARP keys page: all/WG/MASQUE/nested kinds) | Lab: `AetherRegistrationManager` (check, keep/replace, parse) |
| Nested registration | Yes | lib.rs:1118-1133 | `gool-classic` = wg+wg inner; `mim` = masque+masque inner; `gool` = masque+gool WG | — | Yes (`AetherKeyKind`) | Covered |
| API address | Yes | cli.rs:357-363 | `--api-address <ip\|name[:port]>` | IP only with `--mark` and no `--upstream` | Yes (keys page) | — |
| API SNI | Yes | cli.rs:364-366 | `--api-sni` | must equal Host or Cloudflare refuses (cli.rs:373) | Yes | — |
| API Host | Yes | cli.rs:367-374 | `--api-host` (default api.devices.cloudflare.com, fallback api.cloudflareclient.com) | — | Yes | — |
| TLS fingerprint | Yes (as individual TLS options) | cli.rs:169-217 | `--tls-ciphers`, `--tls13-ciphers`, `--tls-groups`, `--tls-key-shares`, `--tls-sigalgs`, `--tls-cert-compression`, `--tls-alps`, `--tls-trust-anchors`, `--tls-server-padding`, `--disable-grease`, `--enable-grease-sigalgs`, `--enable-ech-grease`, `--disable-ocsp-stapling`, `--disable-sct`, `--disable-session-ticket`, `--disable-extension-permutation` | There is no `--fingerprint` option: the app's presets (`enums/AetherOption.kt` `AetherFingerprint`: chrome, chrome-120, firefox, semi-python, go) expand to these | Partial: 5 presets; free-form cipher/group/sigalg lists only via hand-written command | — |
| Fragment ClientHello | Yes | cli.rs:131-137 | `--fragment`, `--fragment-size n\|a-b`, `--fragment-delay n\|a-b` | Applies to MASQUE over HTTP/2 and WARP API calls only | Yes (editor + keys page) | — |
| ECH | Yes | cli.rs:154-168 | `--ech auto\|<base64>`, `--ech-dns`, `--ech-domain` | Refuses to send the name in clear if no key | Yes | — |
| MASQUE SNI | Yes | cli.rs:144-150 | `--masque-sni` | — | Yes | — |
| **Exit-node** | **App-side only** (Xray) | `core/AetherCore.kt:322` (`AetherExit`), `core/AetherKeys.kt:34` | — (the core gets `--upstream` to the app's Xray) | — | Yes (editor + keys page) | — |
| **FinalMask raw JSON** | **App-side only** (Xray freedom outbound) | `core/AetherCore.kt:402` | — | Not an Aether option | Yes | — |
| **Exit-node dialMode** | **App-side only** (Xray) | `core/AetherCore.kt:324` | — | preset `oob.0` (`res/values/arrays.xml`) | Yes | — |
| TLS cipher / group / signature (registration) | Yes | cli.rs:169-194 | as TLS fingerprint row | applies to API calls too | Via fingerprint preset | — |
| **Endpoint scan** | Yes | cli.rs:100-111; prober.rs:472-555; wg_prober.rs:50-105 | `--scan turbo\|balanced\|thorough\|verified\|ironclad` (also `--turbo` … `--ironclad`, `--stealth` = verified; unknown word = balanced) | Per-mode fixed deadlines: MASQUE 45/120/300/60/180 s, WG 30/80/250/60/180 s | Yes (editor Scan, Cancel; 8 min app timeout `core/AetherScanner.kt:17`) | Lab: `AetherEndpointScanner` |
| Scan fingerprint / SNI | Yes (MASQUE) | lib.rs:1255-1273 (probe uses `masque_sni`, session ECH) | scan reuses `--masque-sni`, TLS options, ECH | WireGuard scan has no TLS | Yes (scan uses profile's) | — |
| IPv4 / IPv6 / both | Yes | cli.rs:48-51; prober.rs:446,606-613 | `-4`, `-6`, `--dual`, `--ip v4\|v6\|both` | No IPv6 route: dual→v4, v6-only fails | Yes | Lab: `chooseIpVersion` |
| Auto obfuscation | Yes | cli.rs:113-117 | omit `--noize` (= firewall for MASQUE, balanced for WG/gool); else `--noize off\|light\|firewall\|balanced\|gfw\|aggressive` | No obfuscation on MASQUE/HTTP-2 (app omits it) | Yes | — |
| **Scan timeout option** | **No** | — | none | Only per-mode deadlines in the core; timeouts are app-side | App: fixed 8 min | Lab: app-side run & attempt limits |
| **Scan candidate-count option** | **No** | — | none | `target_successes`/`sample_per_cidr` fixed per mode | No | Lab: app-side limit on combinations tried |
| Quick reconnect / previous endpoint | Yes | cli.rs:46-47; lastconn.rs; lib.rs:1502,1546,2504 | `--quick-reconnect`, `--no-quick-reconnect` (`AETHER_QUICK_RECONNECT`) | Ring of **8 in total** incl. newest (lastconn.rs:6,36-41), per carrier `masque-h3`/`masque-h2`/`wireguard`; files `aether-masque-lastconn.toml` (shared by MASQUE and WG-over-MASQUE) and `aether-wg-lastconn.toml`; none for WARP-in-WARP / MASQUE-in-MASQUE; per key, **not per profile** | Automatic (sessions always get `--quick-reconnect`, scans `--no-quick-reconnect`, `AetherCoreManager.kt:446`); no UI toggle | Lab: parse + reconnect decision |
| Exit country check | Yes | cli.rs:37-42; exitloc.rs | `--exit-loc`, `--exit-loc-secs` | — | Yes (`--exit-loc`) | — |
| **Psiphon** | Yes | cli.rs:258-295; psiphon.rs | `--psiphon` (chain), `--psiphon-reverse`, `--psiphon-only` | needs `libpsiphon-tunnel-core.so`; reverse forces MASQUE/HTTP-2, refuses `--wg`/`--gool-classic` | Yes | — |
| Psiphon mode (Automatic / CDN / Direct) | Yes | cli.rs:265-267 | `--psiphon-mode auto\|cdn\|direct` | This is the only "automatic/direct" mode switch in the core; "direct-only" in the spec was read as `--psiphon-mode direct`. (Routing `--route-direct` is a different feature) | Yes | — |
| Psiphon exit country | Yes | cli.rs:285-286; psiphon.rs:652,716 | `--psiphon-region <cc>`; core logs `psiphon can leave from: …` | — | Yes (editor region, list from `AetherEditorRepository.psiphonRegions`) | — |
| Psiphon server list | Yes | cli.rs:268-270,291-295 | `--psiphon-server-entries <path>`, `--psiphon-config <path>` | App ships a signed list (`core/PsiphonServerList.kt`), toggle `aetherPsiphonBundledList`, "clear Psiphon data" (`AetherEditorRepository.kt:107`) | Partial (bundled on/off, clear data; no custom config file) | — |
| Psiphon CDN fronting | Yes | cli.rs:271-281 | `--psiphon-cdn-ips`, `--psiphon-cdn-sni`, `--psiphon-cdn-sets` | — | Yes | — |
| **Tor** | Yes (feature `tor`) | cli.rs:223-256,297-309; tor.rs; bridges.rs | `--tor`, `--tor-reverse`, `--tor-only`, `--tor-bridges`, `--no-tor-bridges`, `--tor-bridge`, `--tor-relays`, … | built with `--features tor`; bridges need lyrebird; reverse forces MASQUE/HTTP-2, refuses `--wg`/`--gool-classic` | Yes | — |
| Zero Trust | Yes | cli.rs:311-320; zerotrust.rs | `--team`, `--access-id`, `--access-secret`, `--access-email`, `--access-token`, `--gateway` | credentials on the command line | Only via hand-written command | Not in lab; secrets redacted |
| Routing | Yes | cli.rs:322-336 | `--route-block`, `--route-direct`, `--routes` | — | Only via hand-written command | — |
| Other: stats, mark, upstream, DNS, data check | Yes | cli.rs:22-45,126-130 | `--stats`, `--mark`, `--upstream`, `--dns`, `--no-data-check`, `--validate-secs`, `--startup-secs`, `--reconnect-secs` | `--upstream` is how the app routes the core through Xray | DNS yes; others app-internal or hand-written | — |

## Compatibility matrix (single hop, what the lab generates)

| Protocol \ transport, carrier | none | Tor/Psiphon **chain** (inside) | Tor/Psiphon **reverse** (around) | Tor/Psiphon **only** |
|---|---|---|---|---|
| MASQUE HTTP/3 | ✔ | ✔ | ✘ → core runs HTTP/2 (lab collapses to h2) | n/a (no WARP) |
| MASQUE HTTP/2 | ✔ | ✔ | ✔ | n/a |
| WireGuard | ✔ | ✔ | ✘ refused by core | n/a |

IP version: every cell × {v4, v6, both}; v6 needs an IPv6 default route on the device (prober.rs:606-613). Registration kinds × carrier: any kind may register through `--tor-reverse` or `--psiphon-reverse`, not both at once (lib.rs:1155-1161).

## Verification of the prior findings

| Claim | Verdict |
|---|---|
| P79/P80 no Aether changes | Not re-checked here (no network); recorded in AETHER_AUTOCONFIG.md §1 from the previous audit. |
| WARP key regeneration `--register` | Confirmed (cli.rs:344-356, lib.rs:1153). |
| Endpoint scan, 8-min timeout, cancel | Confirmed: 8 min is the app's (`core/AetherScanner.kt:17`), cancel is `ServerAetherViewModel.cancelScan` (:198); the core's own deadlines are per mode. |
| Quick reconnect, last endpoint + 8 recent | **Corrected:** the ring holds 8 entries in total, newest first, the newest included (lastconn.rs:6,36-41). |
| Psiphon/Tor fronts exist; Tor/Psiphon front restricts MASQUE to h2 | Confirmed for **reverse** only (cli.rs:232-237,260-263); chain mode does not restrict. |
| Two-hop exists in editor | Confirmed (`aetherWiwOuter/aetherWiwInner`, `AetherCoreManager.buildArguments` :428-440). |
