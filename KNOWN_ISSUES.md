# Known issues — HAMIN VPN Aurora 2.5.0 (Phase 1)

1. **No device test yet.** Every Phase 1 feature is compiled and unit-tested only; behaviour on the Galaxy A73 is
   unverified (TEST_REPORT.md).
2. **One-time uninstall required.** The installed 2.4.7 (4000767) is signed with a lost throw-away key. The first
   release-signed APK cannot update it; data of the old install cannot be exported (it had no reachable backup UI).
3. **Release signing needs the four `HAMIN_KEYSTORE_*` secrets** in the repo; until the owner adds them a
   `signing=release` run stops at the signing step (by design). The new signing/verification steps have not run in CI.
4. **Native cores cannot be built in the sandbox** (no NDK/Go/Rust): a local APK has no Aether/Psiphon/lyrebird/hev
   libraries and must not be installed as a real build. CI is the only source of installable APKs.
5. **Check for updates** is not offered: `AppConfig.UPDATE_CHECK_ENABLED = false`; the repo is private, so the app
   cannot read releases without a token (and no token may ship in the APK). Needs a public update channel.
6. **Inherited screens** (Settings, Routing, per-app, logs, editors) now use the Aurora colors but keep the inherited
   layouts; full glass redesign is Phase 2. Their texts are only partly translated to Persian (inherited translations).
7. **Country of a config** is shown only when its name declares it (flag emoji / code / name); otherwise "Unknown" —
   no GeoIP lookup of the server address (deliberate: no hard-coded or guessed locations).
8. **Backups contain secrets in plain form** (subscription URLs, keys), same as PattNG; the UI warns. Encrypted secret
   storage exists only on unmerged branches.
9. **TV UI** (`ui/tv/*`) is not rebranded beyond the name; AMOLED mode is phone-only (TV treats it as system mode).
10. **Logo** in About uses the existing `h_glass` drawable; no new artwork was made.
11. Commit split: Phase 1 items were committed per feature after the fact; intermediate commits 3e0f63e6…f6d273bd do
    not compile individually (they depend on each other). Build from bdfc48e8 or later.
12. Upstream warnings (unused values, deprecated APIs) remain in the compile log; no errors.
13. **Mux is per profile now, default off** (P87 port). Global Mux settings are gone from Settings; any global Mux the
    user had enabled is ignored after the update, so Mux is off on every profile until switched on in that profile's
    editor (VMess / VLESS; VLESS+Vision gets XUDP mux only). The Mux fields live in the inherited server editors, not in
    the HAMIN screens. Needs device test.
14. **Decoy222 default behaviour changed** in the patched Xray (v26.12.27): Chrome 120 decoy, ClientHello split into TLS
    records with `cut4` as default, new wait/close timings, TTL/md5/ipopt probing changes. Success rates on Iranian
    networks may differ from 2.4.7; md5/ipopt behaviour on Android kernels unverified.
15. **Strict JSON config loading**: the core now refuses JSON/YAML configs with trailing data after the top-level object.
    App-generated configs are clean; a user "custom config" that loaded before may now fail — fix by removing the
    trailing text.
16. **P87 core not built yet**: the sandbox AAR is the old Xray (P85); compile/unit tests ran against it. The new AAR
    (AndroidLibXrayLite c4f9fe83 / xray-core a961f9a47fe6) is built only by CI.
