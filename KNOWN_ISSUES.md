# Known issues — HAMIN VPN Aurora 2.5.0 (Phase 1) and 2.5.1 (branch hamin/v3-ui-completion)

1. **Partial device coverage.** The owner tested 2.5.0 on A73. The complete device matrix and subsequent UI changes remain unverified.
2. **Legacy install only.** Moving from the old 2.4.7 throw-away key required uninstalling once. Preserve the 2.5.0 install and its data when testing 3.0.0.
3. **Signing.** Release signing and certificate verification passed in run 52354429153. Recheck the signer on every candidate.
4. **Native cores cannot be built in the sandbox** (no NDK/Go/Rust): a local APK has no Aether/Psiphon/lyrebird/hev
   libraries and must not be installed as a real build. CI is the only source of installable APKs.
5. **Check for updates** is not offered: `AppConfig.UPDATE_CHECK_ENABLED = false`; the repo is private, so the app
   cannot read releases without a token (and no token may ship in the APK). Needs a public update channel.
6. **Inherited screens** (Settings, Routing, per-app, logs, editors) now use the Aurora colors but keep the inherited
   layouts; full glass redesign is Phase 2. Their texts are only partly translated to Persian (inherited translations).
7. **Country of a config** (2.5.1): a literal server IP is looked up offline in the bundled geoip.dat
   (anycast CDN ranges give no country); a host name is never resolved, so it falls back to the country the name
   declares, else "Unknown". GeoIP data age = the vendored snapshot (or the user's geo update); first lookup cost on a
   phone not measured yet.
8. **Backups** (2.5.1): encrypted backups (AES-256-GCM, PBKDF2-SHA256 600k) are offered on every
   backup; "No password" still writes a plain zip (PattNG-compatible) that holds subscription URLs and keys in clear,
   minus the WebDAV password. A forgotten backup password cannot be recovered. TV restore refuses encrypted files.
   No selective (configs-only / settings-only) backup. Not device-tested.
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
16. **P87 core.** CI run 52354429153 built the patched AAR from source. Earlier local tests using the P85 AAR do not establish device compatibility.
17. **Connect best** (2.5.1) uses the real-delay test service and the app's connection test; untested on a
    device (VPN-permission first run, restart timing, many configs). Its test round replaces the shown test results of
    the tested configs, like any other test.
18. **Android cloud backup**: `android:allowBackup="true"` (inherited) lets Android's own backup copy the app data,
    secrets included, in the platform's format. Not changed here (it would affect device-to-device moves); decide
    separately.
19. v3-ui-completion commits were split per task after the work; only the branch head was compiled and tested.
