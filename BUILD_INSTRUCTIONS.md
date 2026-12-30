# HAMIN VPN Aurora — build instructions

App: `com.hamin.vpn`, versionName **2.5.0** ("HAMIN VPN Aurora 2.5.0"), versionCode **4000768**
(`V2rayNG/app/build.gradle.kts`: `haminVersionCodeBase = 768`, `haminVersionName = "2.5.0"`; non-F-Droid builds publish
`4_000_000 + base` for every ABI). Toolchain: AGP 9.5.3, Kotlin 2.5.0, Gradle 9.9.4, JDK 21, compileSdk 37.1,
NDK 30.0.16248370, minSdk 29.

## 1. Official build = GitHub Actions "HAMIN baseline build"

Workflow `.github/workflows/hamin-build.yml`, **manual trigger only** (`workflow_dispatch`, one run at a time, ~72 min).

Inputs:
- `gradle_mode`: `strict` (normal; enforces `V2rayNG/gradle/verification-metadata.xml`) or `bootstrap` (regenerates
  the metadata only — needed once after adding/upgrading any Gradle dependency).
- `signing`: `release` (default) or `test`.

Exact command (GitHub CLI, from a checkout with access):

```
gh workflow run hamin-build.yml --repo hamidrezahasannezhad-rgb/Hamin-vpn \
  --ref hamin/aurora-phase1 -f gradle_mode=strict -f signing=release
```

Jobs:
1. **xray-aar** — builds `libv2ray.aar` from `AndroidLibXrayLite` (patched Xray, pins in `ci/pins.env`).
2. **apk** — builds the native cores (Aether/Rust, Psiphon, lyrebird, hev-socks5-tunnel), then in `V2rayNG/`:
   ```
   ./gradlew --no-daemon --dependency-verification strict :app:testPlaystoreDebugUnitTest :app:testFdroidDebugUnitTest
   ./gradlew --no-daemon --dependency-verification strict licenseFdroidReleaseReport
   ./gradlew --no-daemon --dependency-verification strict assembleRelease -PNDK_VERSION=$NDK_APP -PhaminBuildNumber=$GITHUB_RUN_NUMBER -Pandroid.injected.signing.*=…
   ```
   then checks native libs/ABIs, verifies signatures, writes `SHA256SUMS` + `BUILD_MANIFEST.txt`.
3. Artifact `hamin-baseline-apks` (release) or `hamin-TEST-apks` (test): APKs for arm64-v8a, armeabi-v7a, x86, x86_64,
   universal, playstore + fdroid flavors; 14-day retention; private repo → signed-in download.
   The phone APK is `HAMIN-VPN_2.5.0_arm64-v8a.apk`.

### Signing

**Permanent HAMIN release key** (lives outside the repo; never commit it):

| Field | Value |
|---|---|
| Subject | CN=HAMIN VPN, O=HAMIN, C=IR |
| Key | RSA 4096, PKCS12, alias `hamin-release` (key password = store password) |
| Validity | 2026-12-28 → 2057-12-28 |
| **Cert SHA-256** | `67:64:63:C4:D8:0C:1D:4C:C1:D3:4F:11:E5:6E:9E:7A:3B:18:D3:76:EB:87:3C:DD:F5:3A:6C:6F:EE:F1:6D:8B` |

Repo secrets (set by the owner in GitHub → Settings → Secrets → Actions): `HAMIN_KEYSTORE_B64` (base64 of the .p12),
`HAMIN_KEYSTORE_PASSWORD`, `HAMIN_KEY_ALIAS` (`hamin-release`), `HAMIN_KEY_PASSWORD`.

- `signing=release`: the run **fails** if any of the four secrets is missing — there is no fallback key. The keystore
  is decoded to `$RUNNER_TEMP` (mode 600), its certificate is checked against the fingerprint above before the build,
  every APK is checked with `apksigner verify --print-certs` after the build (v2 signature present, exactly one signer,
  SHA-256 = the fingerprint above), and the keystore is deleted in an `always()` step. Only the fingerprint is printed.
- `signing=test`: throw-away key generated in the run (`CN=HAMIN TEST ONLY`, 30 days); every APK is renamed `*-TEST.apk`
  and the artifact is `hamin-TEST-apks`. A TEST APK cannot update a release install and vice-versa.
- Signature schemes: AGP defaults for minSdk 29 (v2; v1 off). The CI asserts v2.

The APK the owner currently has installed (versionCode 4000767) was signed with a throw-away key that no longer exists:
the **first release-signed build needs one uninstall**; every later release build updates in place.

## 2. Local build (development sandbox)

Prepared toolchain in `/workspace/work/tools/` (not in the repo):
`jdk-21.0.13.1+2/`, `sdk/` (platform 37.1, build-tools 36.0.0/37.0.0), `aar/` (+ `V2rayNG/app/libs/libv2ray.aar`, a CI-built
AAR, gitignored), `fwdproxy.py` (local no-auth proxy on 127.0.0.1:3128 to the sandbox's upstream proxy), `gradle.sh`.

```
# 1. local proxy (once per session; check with: ps aux | grep fwdproxy)
setsid nohup python3 /workspace/work/tools/fwdproxy.py > /workspace/work/tools/fwd.log 2>&1 &
# 2. V2rayNG/local.properties (gitignored):  sdk.dir=/workspace/work/tools/sdk
# 3. build (log goes to /workspace/work/tools/<log>.log, last line "EXIT <code>")
setsid nohup /workspace/work/tools/gradle.sh c1 :app:compilePlaystoreDebugKotlin :app:compileFdroidDebugKotlin \
  :app:compilePlaystoreReleaseKotlin :app:compileFdroidReleaseKotlin > /dev/null 2>&1 &
setsid nohup /workspace/work/tools/gradle.sh t1 :app:testPlaystoreDebugUnitTest :app:testFdroidDebugUnitTest > /dev/null 2>&1 &
```

`gradle.sh` sets `JAVA_HOME`, `ANDROID_HOME`, `GRADLE_USER_HOME=/workspace/work/tools/gh` and runs
`./gradlew --dependency-verification strict <tasks>` in `V2rayNG/`. Sandbox commands stop after 120 s, so run Gradle
detached and poll the log.

aarch64 sandbox (2026-12-30 pass): use an aarch64 JDK; the SDK's aapt2 is x86-64, so run it through qemu-user
(`qemu-x86_64 -L /usr/x86_64-linux-gnu …/build-tools/37.0.0/aapt2`) via a wrapper passed as
`-Pandroid.aapt2FromMavenOverride=<wrapper>`; Java needs a local no-auth proxy and a truststore with the sandbox CA.
Sandbox-only; never commit these settings.

Limits: the sandbox has no NDK/Go/Rust, so the native cores (Aether, Psiphon, lyrebird, hev) cannot be built here; a
local APK lacks them (see TEST_REPORT.md). Use CI for installable APKs.

Never commit: `V2rayNG/app/libs/*.aar`, `V2rayNG/local.properties`, any keystore, password or token.

## 3. Strings

`values/strings_hamin.xml` and `values-fa/strings_hamin.xml` are generated: edit `tools/strings/strings.py` /
`strings_extra.py`, run `python3 tools/strings/genstrings.py`, commit both.

## 4. Upgrade test procedure (Pending Device Test)

1. Run two consecutive `signing=release` builds (e.g. bump `haminVersionCodeBase` 768 → 769 between them, or use two
   commits).
2. Check both `BUILD_MANIFEST.txt` show `signing=HAMIN RELEASE KEY, SHA256: 67:64:…:6D:8B`.
3. Uninstall the old TEST-key build once. Install build 1, add a subscription, select a server, change a setting,
   mark a favorite, make a backup.
4. Install build 2 **over** build 1 (`adb install -r` or the package installer "Update"). Expect no signature error.
5. Verify: subscriptions, configs, selected server, favorites, settings and per-app list are unchanged; connect works.
