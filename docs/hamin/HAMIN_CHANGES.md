# HAMIN-VPN — changes on top of upstream PattNG

Upstream base: patterniha/PattNG tag 2.4.4-P78, commit 79e2b783a692e8926a2060bfa4e1dafcf11cbfba (preserved unmodified as branch `upstream-2.4.4-P78` and tag `upstream-2.4.4-P78` in this repo).

| # | Change | Why |
|---|--------|-----|
| 1 | Added `.github/workflows/hamin-build.yml` | Builds libv2ray.aar (patched Xray) from pinned source and the APK with it; manual trigger only; nothing published. |
| 2 | Added `ci/` (pins.env, geo.sha256, install-go.sh, install-jdk.sh, fetch-geo.sh, check-pins.sh) | Exact versions + sha256 for every downloaded toolchain/data; fail on mismatch. |
| 3 | Upstream `build.yml`, `test.yml`, `fastlane.yml`: `on:` changed to `workflow_dispatch` only (original block kept as comment), rest unchanged | build.yml downloads the prebuilt AAR and needs release secrets; test.yml downloads the UNPATCHED 2dust AAR. They must not run automatically. |
| 5 | Removed the Donate feature: top-bar Donate button, Donate dialog, donation wallet list, copy-address action, author-Telegram link shown only in that dialog (MainTopBar.kt, MainScreen.kt, MainDialogs.kt, MainContract.kt, MainActivity.kt, MainViewModel.kt, AppConfig.kt) | User request 2026-12-05: no PattNG donation links in HAMIN. Unused string `title_donate` and drawable `ic_donate_24dp` left in place (no effect). |
| 6 | README.md replaced with a short English note crediting PattNG and v2rayNG, the upstream commit and the licence | User request 2026-12-05: drop the Persian README text and donation section; keep attribution. |
| 4 | (after bootstrap run) Add `V2rayNG/gradle/verification-metadata.xml` | Pins every Gradle/Maven dependency by sha256. |

Not changed (except items 5-6): app source, UI, app name, applicationId (com.patterniha.pattng / .fdroid), features, Aether submodule, any submodule pointer, upstream build scripts.
