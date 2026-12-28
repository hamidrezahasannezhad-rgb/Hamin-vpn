# PORT_P87 — PattNG 2.4.9-P86 / 2.4.9-P87 → HAMIN VPN (Aurora)

Branch `hamin/pattng-p87-port`, created from tag `aurora-baseline-2026-12-28` (= `hamin/aurora` @ 7b3b758a).
Date 2026-12-28. CI **not** triggered. Legend: **[V]** verified (source/API/hash), **[I]** inferred from source, **[U]** unverified / needs device or CI.

## 1. Upstream reference points [V]

| | PattNG tag → commit (date) | AndroidLibXrayLite (patterniha) | patterniha/xray-core (go.mod replace) | Aether | hev |
|---|---|---|---|---|---|
| P85 (HAMIN base) | 2.4.7-P85 → 68caae91 (2026-12-23) | a1798deb | v0.0.0-20261222204406-**9af0f0cd3a00** | 84b2eb3c | 74a76b9e |
| P86 | 2.4.9-P86 → 7698fc97 (2026-12-26) | e97ee50d | v0.0.0-20261225210107-**1d9d88dfb28c** (v26.12.25) | 84b2eb3c | 74a76b9e |
| P87 | 2.4.9-P87 → 09cc99b7 (2026-12-27) | **c4f9fe83** | v0.0.0-20261226214725-**a961f9a47fe6** (v26.12.27) | 84b2eb3c | 74a76b9e |

There is no 2.4.8 PattNG tag; upstream v2rayNG 2.4.8 and 2.4.9 were merged into PattNG's `my-releases` branch by merges a29b5f36, 5f9c8a7b, 11c377bd. PattNG's own conflict resolutions in those merges differ from plain v2rayNG (e.g. the freedom firewall rule uses `delay: 0` instead of an HTTP reply), so the port uses the **resolved P87 file contents**, not the raw v2rayNG commits.

Go toolchain: AndroidLibXrayLite and xray-core both stay at `go 1.27` (no Go bump; `GO_XRAY_VERSION=go1.27.4` unchanged). No upstream CI/workflow, Gradle wrapper, AGP, Kotlin, NDK or SDK change between P85 and P87 [V].

## 2. Changes P85 → P87, classified

### (a) Xray core (patterniha/xray-core 9af0f0cd3a00 → a961f9a47fe6, 26 linear commits, no merges) [V source]

| Upstream commit(s) | What it does | Class |
|---|---|---|
| 614cf2d, 5ecad1d, divert_windows/filter changes | Decoy222 on Windows / WinDivert | not relevant (Windows only) |
| 462f847 | Decoy222: decoy = Chrome 120 ClientHello; `decoyHello` moved to `decoy.ClientHello` | useful, compatible (Android uses Decoy222 Linux path) |
| 017ae2e, 1dedf35, 6c67638, 7b2f7c7 | Decoy222: cut real ClientHello into TLS records; new `cut3`/`cut4` options (cut4 default) | useful; **behaviour change** of existing Decoy222 dialMode (default now cuts at decoy end and inside the SNI) — device test |
| 26603f6, 32d6e68, ff0baac, 23116a0, 85445e7 | Decoy222: close silent conns after decoy, ≥30 ms gap, longer wait when RTT unknown, embed closes unanswered conns, wait for whole ClientHello | useful, compatible |
| 6069a88, 848a191, 472c15a, 8377e71 | Decoy222 auto: md5 before ipopt, fixed SYN rounds for distance, others wait 6 s for a search, find TTL when RTT unknown | useful (Linux/Android); md5/ipopt behaviour on Android kernels **[U]** |
| 3438fe9 | Decoy222: don't close working conns on Linux < 4.1 | compatible (no effect on Android ≥ 10 kernels) |
| ad72c53 | Transport: ignore original dest equal to local address (sockopt/dokodemo) | useful, compatible |
| 8dbfc3a | Tunnel(dokodemo) inbound: use SNI as address only when original dest unknown; still sets MITM server name | useful, compatible |
| 162e0cd | common/buf: TimeoutWrapperReader / EndpointOverrideReader propagate Interrupt/Close (leak fix) | useful, compatible |
| 9f48141 | HTTP inbound: non-http absolute-URI scheme → 501 instead of mis-proxying | useful, compatible |
| d30b410 | SOCKS inbound: no panic on UDP ASSOCIATE when `settings.ip` is a domain/empty | useful, compatible |
| 1631029 | XDRIVE: remove empty S3 dirs when session deletion fails | compatible (only xdrive users) |
| 749e3aa | Early merge of XTLS/Xray-core#7761: CLI fixes; **JSON/YAML config with trailing data after the object is now an error**; log ReplaceWithSeverityLogger → stderr; yaml.v2 direct dep | **risky-low**: app-generated JSON is clean, but a user "custom config" with trailing garbage that loaded before will now be refused — device test with custom configs |
| 1d9d88d, a961f9a | version bumps 26.12.22 → 26.12.25 → 26.12.27 | — |

Supply chain [V]: go.sum `h1:Z1HOkNqgDbofFToBrweKnul/kqPH0SiFSXE3H0IyY0Y=` recomputed locally from the proxy.golang.org module zip and identical to the sum.golang.org record (tree 74968914); `/go.mod h1:nUCpPx2/0NX7h9Bg9WYm/tkkypcAoXGCi5y+2wrUEvo=` per sum.golang.org. Proxy zip was **not** compared file-by-file with git tree a961f9a4 (timed out on blobless clone) **[U]**; the pseudo-version embeds commit a961f9a47fe6.

### (b) AndroidLibXrayLite a1798deb → c4f9fe83 [V]
- 00e805b (2dust, merged by f81c7f0): Xray core/stats integration update — only import reordering/comment/formatting in `libv2ray_main.go`, `libv2ray_utils.go`; no API change.
- e97ee50, c4f9fe8: go.mod/go.sum replace bumps (P86 → 1d9d88dfb28c, P87 → a961f9a47fe6). Upstream `require` moved to xtls/xray-core v1.260327.1-0.20261222153708-cb0b20ee851d (only affects the `go list -m` string; replace wins).
- Class: useful, compatible. **Ported.**

### (c) App Kotlin / resources (24 non-merge upstream commits) [V source, I behaviour]

| Upstream | Change | Class | HAMIN commit |
|---|---|---|---|
| acd876d0, c5d9141f, a69ceb40 | Base64Util: tolerant decoding (URL-safe, missing padding, stray chars), Utils.decode/encode moved | useful, compatible | 002a38f8 |
| b6f19bbc | v2rayN import sets the destination subscription | useful | same |
| 679d634b, 4bdf0b31 | Mux moved from global Settings to each VMess/VLESS profile; Xray `settings.multiplex {maxInnerConns, xudpMaxInnerConns, xudpProxyUDP443, maxReuseTimes, xudpMaxReuseTimes}`; old `outbound.mux` removed | useful but **behaviour change**: old global `pref_mux_*` are ignored, Mux off for every profile until enabled per profile; share-link import can carry mux | 5529e2a5 + ca0ea2f5 |
| b925a50a (PattNG resolution) | `block` outbound: blackhole → freedom + firewall `{action: block, delay: 0}` in v2ray_config*.json, FreedomFirewallBean DTO | useful (xray fork supports `firewall` at both 9af0f0cd and a961f9a4 [V]) | 5529e2a5 |
| eb148230 | Keep load-balancing strategy of imported v2rayN policy groups (+ normalisation of stored value) | useful | 5529e2a5 |
| 9e09f9bd | Don't save inactive XHTTP extras in outbound profiles | useful | 5529e2a5 |
| 07d95c11 | Discard stale certificate lookups; same guard for Hysteria2 editor | useful | bb6231a4 |
| 86338171 (+ PattNG TvOutboundPattFields.kt from 5f9c8a7b) | TV UI batch 8: D-pad outbound editor, new non-exported `TvOutboundEditorActivity` | not used on phones; ported because it shares ServerViewModel.kt with 07d95c11 and is upstream's TV path HAMIN still ships | bb6231a4 |
| 56897a6c | Geo assets: retry a 404'd locked asset from the previous GitHub release of the selected source | useful (only for latest/download URLs of the geo source; HAMIN's vendored build-time geo is untouched) | 1c2b2de9 |
| d9e46006 | az translation fix | trivial | ca0ea2f5 |
| 19a25205, 49a17b3d | versionName/Code 2.4.8/2.4.9 (768/769) | **skipped**: HAMIN versioning is its own (Aurora 2.5.0 is decided by HAMIN; versionCode base 4_000_000) | — |
| 1aa63296 | remove CLAUDE.md, GEMINI.md | **skipped**: repo tooling files, not app | — |

### (d) CI / build / dependency bumps
- `libs.versions.toml`: core-ktx 1.19.1→1.20.0 (6dcfb58a), activity 1.13.0→1.13.1 (e8a8a8a2), zxing core 3.5.4→3.6.0 (f5c46cb8), coil 3.6.3→3.7.0 (d6701083). Useful, compatible. **Ported** (6364a723). Requires new Gradle verification-metadata entries — see §4.
- No Go, Gradle, AGP, Kotlin, NDK, SDK, workflow change upstream. HAMIN CI pins updated only for AndroidLibXrayLite/Xray (ci/pins.env).

### (e) Aether / other cores
- Aether submodule unchanged (84b2eb3c, aether 2.5.4) in P86 and P87. hev-socks5-tunnel unchanged. No Psiphon/lyrebird change. Nothing to port; manifests unchanged.

## 3. What was ported (upstream → ours)

Branch `hamin/pattng-p87-port` (commit ids below are the ones pushed; see `git log aurora-baseline-2026-12-28..hamin/pattng-p87-port`):

| Ours | Upstream source | Content |
|---|---|---|
| 243341c9 | PattNG 4f9b2a6e, 7698fc97, 09cc99b7 (submodule); AndroidLibXrayLite f81c7f0, e97ee50, c4f9fe8; xray-core 9af0f0cd..a961f9a4 | AndroidLibXrayLite pointer → c4f9fe83; ci/pins.env PIN_ANDROIDLIBXRAYLITE, XRAY_MODULE_EXPECTED, XRAY_GOSUM_H1; docs/hamin/HAMIN_CHANGES.md entry |
| 6364a723 | 6dcfb58a, e8a8a8a2, f5c46cb8, d6701083 | libs.versions.toml dependency bumps |
| 002a38f8 | acd876d0, c5d9141f, a69ceb40, b6f19bbc | Base64Util + fmt/* callers + tests; v2rayN subscription id |
| 5529e2a5 | 679d634b, b925a50a (PattNG resolution in 11c377bd), eb148230, 9e09f9bd | per-profile Mux, freedom/firewall block, policy-group strategy, XHTTP extras (HAMIN-untouched files only) |
| ca0ea2f5 | 679d634b, 4bdf0b31, d9e46006 | **separate commit, HAMIN-touched files**: AppConfig.kt, SettingsActivity.kt, TvSettingsForm.kt, 13× strings.xml (3-way; HAMIN edits preserved). Needs 5529e2a5 and vice-versa to compile |
| 1c2b2de9 | 56897a6c | Geo asset retry (HttpUtil, UserAssetViewModel) |
| bb6231a4 | 86338171 (+ TvOutboundPattFields.kt from PattNG merge 5f9c8a7b), 07d95c11 | TV outbound editor + manifest entry; certificate-lookup guard (ServerViewModel, ServerHysteria2Activity) |
| 1d4aaa8b | — (HAMIN supply chain) | gradle/verification-metadata.xml: +45 components for the bumps (see §4) |
| (last commit) | — | this file |

All 45 upstream-changed files that HAMIN had never touched are now byte-identical to tag 2.4.9-P87 [V, checked by blob id]. The 17 HAMIN-touched files (AppConfig.kt, SettingsActivity.kt, TvSettingsForm.kt, 13× strings.xml) got the upstream hunks by 3-way apply; HAMIN's own delta in each of them is identical before and after [V, diff of diffs]. No upstream branding, URL, update URL, Telegram, donation, promotion or wiki link was added [V, grep of added lines].

`PATTNG_COMMIT` stays 68caae91 (P85): this is a diff port, not a merge, and `ci/check-pins.sh` requires PATTNG_COMMIT to be an ancestor of HEAD. A comment in ci/pins.env records the P87 level.

## 4. Skipped / not done
- versionName/versionCode bumps, CLAUDE.md/GEMINI.md removal (reasons above).
- AAR build: **not possible locally** — no Go toolchain and no NDK in /workspace/work/tools (only JDK 21, SDK platforms/build-tools). Left to CI.
- Kotlin compile / unit tests: not run locally (2 CPU / 8 GB shared with the other agent's active Gradle build in /workspace/repos/aurora; a second compile risked starving it). **[U]** until CI.
- Gradle verification metadata **was** regenerated locally (commit 1d4aaa8b) with the CI bootstrap command (`--write-verification-metadata sha256 -I ../ci/resolve-all.gradle help haminResolveAll`, BUILD SUCCESSFUL, every configuration resolved, separate GRADLE_USER_HOME `/workspace/work/p87gh`, other agent's cache used read-only). +45 components, no existing entry changed. Notable transitive additions from coil-compose 3.7.0: `org.jetbrains.compose.{runtime,ui,foundation,animation}` 1.13.0 and okio 3.18.2; no androidx.compose version changed [V]. Hashes are trust-on-first-use, same as the bootstrap job [U against an independent source].

## 5. Risks
1. **Mux migration** (679d634b): users who had global Mux on lose it silently; per-profile editor fields are new UI inside the server editors (upstream screens HAMIN did not restyle). Aurora home is unaffected.
2. **Decoy222 default behaviour** changed (cut4 default, new waits/timeouts) — anyone using a Decoy222 dialMode may see different success rates in Iran networks.
3. **Strict JSON** (749e3aa): custom JSON configs with trailing data now fail to load.
4. `block` outbound is now `freedom` + firewall block (delay 0): routing rules to `block` should behave the same (connection closed immediately) **[I]**.
5. Base64 decoder is more permissive: may now accept subscription payloads it rejected before (intended), could mis-detect plain text as Base64 in edge cases **[I]**; upstream unit tests ported (Base64UtilTest).
6. Geo retry adds one api.github.com request per geo update when a locked asset 404s.
7. Dependency bumps need fresh verification metadata; a CI `strict` run fails if it is missing/incomplete.

## 6. Needs device / CI test
- CI: `check-pins.sh`, `go mod verify` + `go list -m` == XRAY_MODULE_EXPECTED, AAR build, unit tests (CoreOutboundBuilderMuxTest, Base64UtilTest, V2rayNShareItemTest, CoreConfigManagerTest), assembleRelease with strict verification.
- Device: connect VLESS-Reality/XTLS, VMess-WS, Trojan, SS, Hysteria2 profiles; Mux on/off per profile (VMess, VLESS without flow, VLESS+Vision → only XUDP mux); routing rule to `block` (ads/ir rules) still blocks; Decoy222 dialMode profiles; subscription import of Base64 payloads (padded / URL-safe / with stray whitespace); v2rayN policy-group import keeps strategy; Geo update from Settings; custom JSON config load; Hysteria2 editor certificate fetch; TV build on a TV device (optional).

## 8. Merge into `hamin/aurora-phase1` (2026-12-28)

Real merge commit (no rebase, no force push): `hamin/aurora-phase1` @ f8a2342c (Phase 1: HAMIN UI, branding,
2.5.0/4000768, workflow signing) ← `hamin/pattng-p87-port` @ 83a7da32. Merge base 7b3b758a.

**Textual conflicts: none.** Git auto-merged all 20 files both sides touched (AndroidManifest.xml, AppConfig.kt,
AngConfigManager.kt, MmkvManager.kt, SettingsActivity.kt, TvSettingsForm.kt, Utils.kt, 13× strings.xml).
Checked after the auto-merge:
- **gradle/verification-metadata.xml**: Phase 1 never changed it (667 components = base); merged file = port's 712
  components, i.e. the union. Strict dependency verification passed in every Gradle run below.
- **ci/pins.env**: only the port changed it → port values (AndroidLibXrayLite c4f9fe83, xray-core a961f9a47fe6).
- **strings.xml × 13**: for every locale the merged key set = base + both sides' additions − both sides' removals; every
  value equals the HAMIN value where Phase 1 changed it, else the port value; no key changed on both sides; no duplicate
  keys across `strings.xml` / `strings_hamin.xml`. The 6 per-profile `server_lab_mux_*` strings are in all 13 locales.
  `python3 tools/strings/genstrings.py` re-run → `strings_hamin.xml` (en/fa) byte-identical (172 strings).
- **AppConfig.kt / SettingsActivity.kt / TvSettingsForm.kt**: global `PREF_MUX_*` constants and the Mux section are gone;
  HAMIN edits kept. `grep` shows no reference to `PREF_MUX_*`, `pref_mux_*`, `DEFAULT_MUX_XUDP_CONCURRENCY`,
  `muxConcurrency`/`buildXdriveMux` or the removed `mux_xudp_quic_*` arrays anywhere in `app/src`.
- **HAMIN screens** (`ui/mobile/hamin/*`, `MainViewModel`, `vm/ConfigCatalog.kt`): never used Mux settings; unchanged by
  the merge. Mux is edited only in the inherited VMess/VLESS server editors (per profile).
- HAMIN version 2.5.0 / 4000768, `app/build.gradle.kts`, `.github/workflows/hamin-build.yml` (signing) and every
  `ui/mobile/hamin/*` file are identical to f8a2342c.

**Semantic fixes made in the merge commit**
1. `handler/AngConfigManager.kt`: the Phase 1 import-sheet preview (2 call sites, from 5f9d3cde) called
   `Utils.decode(text)`, which upstream moved to `Base64Util.decode` → switched to `Base64Util.decode` (also gives the
   preview the tolerant decoder). Without this the merge does not compile.
2. `ui/mobile/hamin/HaminBuildInfo.kt`: About "Base" `PattNG 2.4.7-P85` → `PattNG 2.4.9-P87 (v2rayNG lineage)`.
3. Docs: CHANGELOG.md, HANDOVER.md, PROJECT_STATUS.md, KNOWN_ISSUES.md (#13 Mux per profile/default off, #14 Decoy222
   defaults, #15 strict JSON, #16 P87 AAR not built yet).

**Sandbox results at the merge** (`/workspace/work/tools/gradle.sh`, `--dependency-verification strict`, JDK 21,
`app/libs/libv2ray.aar` = OLD P85 Xray AAR, so this checks Kotlin/API only):
- `:app:compilePlaystoreDebugKotlin :app:compileFdroidDebugKotlin :app:compilePlaystoreReleaseKotlin
  :app:compileFdroidReleaseKotlin` → BUILD SUCCESSFUL, 0 errors (warnings only, inherited).
- `:app:testPlaystoreDebugUnitTest` → 1100 tests, 0 failures, 0 errors, 0 skipped (102 classes).
- `:app:testFdroidDebugUnitTest` → 1100 tests, 0 failures, 0 errors, 0 skipped (102 classes).
  (Phase 1 alone: 1092 each; +8 from the port, incl. CoreOutboundBuilderMuxTest 5, Base64UtilTest 4.)
- `ci/check-pins.sh` at merge commit bdb39e2f → `pins OK: pattng-base=68caae91… libxraylite=c4f9fe83… aether=84b2eb3c…
  hev=74a76b9e…` (exit 0; separate worktree, submodules incl. hev nested submodules at their pinned commits; aether and
  hev content manifests matched).
- Not run: AAR build (no Go/NDK), assembleRelease, CI.
