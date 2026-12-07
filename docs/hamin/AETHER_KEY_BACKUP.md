# Aether / WARP keys and Android backup — analysis and proposal (NOT applied)

Status: analysis only. Nothing in the manifest or `res/xml` was changed. The proposed patch is kept
outside the repository (`aether-backup-proposal.diff`, handed over with the review of branch
`hamin/aether-lab`); `git apply --check` succeeds on a6fd3f02 and later.

## 1. Where the keys live (from the code)

All under `Context.getFilesDir()` (`/data/data/<pkg>/files/` = Auto Backup domain `file`):

| Path | Written by | Content |
|---|---|---|
| `files/aether/` (`AetherIdentityManager.WORK_DIR`) | aether core, via `AETHER_CONFIG`, `AETHER_MASQUE_CONFIG`, `AETHER_WG_CONFIG` env (`AetherCoreManager.kt:815-817`) | identities in use: `aether-wg.toml`, `aether-wg-secondary.toml`, `aether-masque.toml`, `aether-masque-secondary.toml`, `aether-masque-gool.toml` (TOML with `device_id`, `access_token`, `cert_pem`, `key_pem`, WireGuard private key, per `AetherRegistrationManager.kt:26`, citing aether `config.rs:10-31`); also `aether.toml`, `aether-*-lastconn.toml`, `psiphon-overlay.json`, `aether.toml-psiphon/` |
| `files/aether-renewal/` (`RENEWAL_DIR`) | core during `--register` (`keysDir = renewalDir`, `AetherIdentityManager.kt:180`) | new keys of a renewal before they replace the old ones, plus the `ready` mark |
| `files/aether-previous/` (`PREVIOUS_DIR`) | older renewal flow; removed by `settleIn()` on first Aether use | old keys an interrupted renewal left behind |
| `files/psiphon/`, `files/psiphon-probe/` | Psiphon carrier state | not WARP keys (carrier state); left as is |
| `cacheDir` | core `TMPDIR` | never backed up (cache is always excluded) |
| `files/mmkv/` (`MmkvManager.initialize`) | MMKV | not keys, but it can hold secrets: a hand-written registration command (`PREF_AETHER_KEYS_COMMAND`) or profile command (`ProfileItem.aetherCommand`) may carry Zero Trust `--access-secret` / `--access-token`; WireGuard profile `secretKey` / `preSharedKey`; subscription URLs |

No temp copies of key files were found in the Kotlin code (`createTempFile`, other directories).
The aether submodule is not checked out in this worktree, so whether the Rust core writes any
other file next to the keys was not verified from its source.

## 2. Current manifest state

- `android:allowBackup="true"`; no `android:fullBackupContent`; no `android:dataExtractionRules`;
  no backup rules file in `res/xml` (only `app_widget_provider`, `cache_paths`,
  `network_security_config`, `shortcuts`). Library manifests were not merged (no Gradle run).
- `minSdk = 29`, `targetSdk = 37` (`V2rayNG/app/build.gradle.kts`).

**Result: on every supported Android version (10 through 17) all of `files/aether*`, and
`files/mmkv`, are included in**
- Google cloud Auto Backup, when the user has backup enabled (end-to-end encrypted with the screen
  lock on Android 9+, per the Auto Backup docs);
- device-to-device transfer: on Android 12+ with targetSdk ≥ 31 D2D copies everything except cache
  and no-backup directories unless a `<device-transfer>` section says otherwise; on Android 10-11 D2D
  follows the same (empty) rules as cloud backup.

Restoring WARP keys on another device clones one WARP device identity onto two devices and moves a
private key off the device it was registered on.

## 3. Options

**A. XML exclusion rules (proposed).** `res/xml/backup_rules.xml` (`android:fullBackupContent`, used
on Android 10-11) and `res/xml/data_extraction_rules.xml` (`android:dataExtractionRules`, Android
12+, with separate `<cloud-backup>` and `<device-transfer>` sections), each excluding `file` paths
`aether`, `aether-renewal`, `aether-previous`. Only `<exclude>` elements, so the default
"everything else is backed up" stays and MMKV profiles still restore.
- Pros: no code change, no migration, covers cloud + D2D on all supported versions, matches the
  current file layout.
- Cons: paths take no wildcards — any future `aether*` directory must be added by hand; after a
  restore Aether profiles exist (MMKV) but their keys do not, so the user must register new keys
  (`AetherIdentityManager` already treats missing files as missing identities; not tested on a
  device); does nothing for the app's own manual MMKV export (`BackupViewModel`).

**B. Move keys to `getNoBackupFilesDir()` with a one-time migration.**
- Pros: excluded by the platform from every backup/transfer type, including future ones (e.g. the
  Android 16 QPR2 cross-platform transfer) without maintaining rules.
- Cons: changes `AetherIdentityManager.workDir/renewalDir/settleIn`, the env paths given to the
  core and the lab/scanner code reading `workDir`; a migration must move live keys atomically and
  respect an in-progress renewal (`ready` mark) — a bug there loses the user's keys; more code to
  test.

**Recommendation:** apply A now (small, declarative). Consider B later as defence in depth.

**MMKV:** left included on purpose. Excluding `files/mmkv` would drop every profile and setting
from cloud restore — a product decision, not part of this fix. Optional hardening: add
`disableIfNoEncryptionCapabilities="true"` to `<cloud-backup>` (Android 12+: no cloud backup at all
without a screen lock; D2D unaffected). Moving hand-written commands' secrets out of MMKV is a
separate change.

## 4. Verifying after applying A (not done)

On a device/emulator: `adb shell bmgr enable true`, select the local transport, `adb shell bmgr
backupnow com.patterniha.pattng`, inspect the backup set for `files/aether*`; repeat on API 29/30 and
on API 31+; for D2D use a cable transfer or the procedure in the "Test backup and restore" docs.

Sources: developer.android.com/identity/data/autobackup (files backed up, include/exclude syntax,
`fullBackupContent` vs `data-extraction-rules`, missing section = mode fully enabled);
developer.android.com/about/versions/12/backup-restore (D2D changes, `fullBackupContent` ignored on
Android 12+ when `dataExtractionRules` is set).
