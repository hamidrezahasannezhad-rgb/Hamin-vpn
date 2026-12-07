# HAMIN Geo Data Manager

Runtime updates of `geoip.dat` / `geosite.dat` on the Asset files screen. The build-time snapshot in `ci/geo/`
(2026-12-06, copied into the APK) is not touched: it is only what the app's asset folder holds until the first
verified runtime update, shown there as "Bundled copy".

## Source compatibility (audited 2026-12-07)

Each release was downloaded, checked against the GitHub release API `digest` and the release's own `.sha256sum`,
parsed as Xray protobuf, and every geo category used by the app's routing presets (18) was loaded through the
patched Xray core's own loader (`infra/conf.RouterConfig.Build`, xray-core => patterniha v0.0.0-20261201165146-15494e07126f).

| Source | Tag checked | geoip.dat | geosite.dat | sha256 published | Xray | Preset categories missing | sing-box |
|---|---|---|---|---|---|---|---|
| FDeghy/Iran-v2ray-rules | 202612061537 | 282 cats, 17234644 B | 1569 cats, 13452867 B | API digest + .sha256sum | loads | geosite:gfw | no rule-set in release |
| Chocolate4U/Iran-v2ray-rules | 202612040530 | 278 cats, 16657368 B | 1569 cats, 8250123 B | API digest + .sha256sum | loads | geosite:gfw | no rule-set in release |
| Loyalsoldier/v2ray-rules-dat | 202612062204 | 260 cats, 16752043 B | 1568 cats, 11689463 B | API digest + .sha256sum | loads | none | no rule-set in release |
| runetfreedom/russia-v2ray-rules-dat | 202612062226 | 266 cats, 18203497 B | 1571 cats, 91740832 B | API digest + .sha256sum | loads | none | `sing-box.zip` published, not used |

sing-box: this app has no sing-box engine; sing-box (1.8+) uses `.srs` rule-sets, not these `.dat` files, so no
source is enabled for sing-box. Same file names do not mean the same content: every download is parsed before use.

## Behaviour
- Source list: AppConfig.GEO_FILES_SOURCES (existing picker) plus Chocolate4U again; the old start-up move of a saved
  Chocolate4U pick to FDeghy no longer applies to listed sources.
- Update (button on the screen, the existing download button for the two built-in rows, or the weekly worker if switched on):
  latest release via api.github.com -> both files into `.geo_staging` -> size + full sha256 -> Xray format parse ->
  routing check -> activation. A run holds an exclusive file lock (`.geo_lock`), so the screen and the worker
  (":bg" process) never overlap; the second one reports "busy".
- Already active: the same tag is skipped only if every active file still matches its recorded size and sha256;
  a modified, corrupted or missing file is repaired from the same release, with full verification.
- sha256 (fail closed): a published `<file>.sha256sum` must be fetched and parsed (one line, 64 hex, the right file
  name) or the update is refused, even when the API digest exists; a malformed API digest is refused; when both are
  published they must agree; when neither is, the update is refused. A dataset file or sidecar served from outside
  the release download path is refused, not ignored.
- Routing check: categories of enabled routing rules (`geoip:`/`geosite:`) against the new files. Activation is refused
  if the new files lack a category the active files have; categories missing in both are reported, not blocking.
- Activation: active files -> `.geo_swap`, staged files -> active, record in `geo_dataset.properties`, then
  `.geo_swap` becomes `.geo_backup` (the old backup is set aside in `.geo_backup_old` and deleted only after that).
  Any failure before the new files are in place restores the previous files; a file that cannot be put back stays in
  `.geo_swap` and is named in the error. If only the last step fails, the new dataset is active, the replaced files stay
  in `.geo_swap`, and the result carries a warning; the next update or rollback first stores them as the backup and
  refuses to continue if it cannot. Rollback uses the same path (so it can be undone).
- Reporting: success means the requested files are active and verify after activation. Every result is recorded
  with OK/FAILED and time and shown on the screen (failures in red, error toast); a failed dataset update is shown
  even when other assets on the screen downloaded. The weekly worker records its result the same way and does not
  retry with backoff (active files are untouched; the next weekly run tries again). Scheduling: unique periodic work,
  KEEP policy, network + battery-not-low constraints, cancelled when switched off.
- Suggestion: based on the enabled rules' categories and the engine; shown on the screen; the source changes only after
  the user confirms, and nothing downloads until they run an update. Auto update never changes the source.
- Other assets (geoip-only-cn-private.dat, Psiphon list, user assets) keep the existing download path.
