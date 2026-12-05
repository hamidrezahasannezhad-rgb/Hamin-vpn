# HAMIN-VPN — changes on top of upstream PattNG

Upstream base: patterniha/PattNG tag 2.4.4-P78, commit 79e2b783a692e8926a2060bfa4e1dafcf11cbfba (preserved unmodified as branch `upstream-2.4.4-P78` and tag `upstream-2.4.4-P78` in this repo).

| # | Change | Why |
|---|--------|-----|
| 1 | Added `.github/workflows/hamin-build.yml` | Builds libv2ray.aar (patched Xray) from pinned source and the APK with it; manual trigger only; nothing published. |
| 2 | Added `ci/` (pins.env, geo.sha256, install-go.sh, install-jdk.sh, fetch-geo.sh, check-pins.sh) | Exact versions + sha256 for every downloaded toolchain/data; fail on mismatch. |
| 3 | Upstream `build.yml`, `test.yml`, `fastlane.yml`: `on:` changed to `workflow_dispatch` only (original block kept as comment), rest unchanged | build.yml downloads the prebuilt AAR and needs release secrets; test.yml downloads the UNPATCHED 2dust AAR. They must not run automatically. |
| 5 | Removed the Donate feature: top-bar Donate button, Donate dialog, donation wallet list, copy-address action, author-Telegram link shown only in that dialog (MainTopBar.kt, MainScreen.kt, MainDialogs.kt, MainContract.kt, MainActivity.kt, MainViewModel.kt, AppConfig.kt) | User request 2026-12-05: no PattNG donation links in HAMIN. |
| 6 | README.md replaced with a short English note crediting PattNG and v2rayNG, the upstream commit and the licence | User request 2026-12-05: drop the Persian README text and donation section; keep attribution. |
| 7 | Removed the PattNG Telegram channel entry from the main drawer, its About/Activity handlers, `TG_CHANNEL_URL` and the unused upstream `APP_PROMOTION_URL` (MainDrawer.kt, MainActivity.kt, AboutViewModel.kt, AboutActivity.kt, AppConfig.kt) | Promotional links to the upstream project. |
| 8 | Removed now-unused promotional strings (`title_donate`, `title_tg_channel`, `title_pref_promotion`, `summary_pref_tg_group`, `toast_tg_app_not_found`) from all locales and drawables `ic_donate_24dp`, `ic_telegram_24dp` | Leftovers of items 5 and 7. All other translations, including Persian, unchanged. |
| 9 | fastlane metadata (title, short and full description) replaced with neutral HAMIN-VPN text with PattNG/v2rayNG attribution | Inherited store text and 2dust Telegram link. |
| 10 | `.github/ISSUE_TEMPLATE`: inherited Chinese v2rayNG templates replaced by one English HAMIN bug report template | Inherited project text. |
| 11 | About → Source code and Feedback now point to the private HAMIN-VPN repository and its issue tracker (`AppConfig.APP_URL`, `APP_ISSUES_URL`) | Links pointed to PattNG. Repo is private, so the links open only for signed-in collaborators. |
| 12 | In-app update checker disabled: `AppConfig.UPDATE_CHECK_ENABLED = false`, `UpdateCheckerManager.checkForUpdate` refuses to run, drawer entry "Check for update" hidden; PattNG releases API URL removed | HAMIN users must never be offered PattNG APKs. Re-enable only with a HAMIN signed release channel. |
| 13 | About → Privacy policy entry removed (`APP_PRIVACY_POLICY` → 2dust/v2rayNG `CR.md`) | Not an accurate HAMIN policy. `CR.md` file itself kept unchanged. |
| 14 | Settings → Mode → "Click me for more help" (PattNG wiki) removed on phone and TV (`APP_WIKI_MODE`, `openModeHelp`) | Wiki is PattNG's; restore when HAMIN docs exist. Strings kept for later reuse. |
| 15 | `.github/ISSUE_TEMPLATE/config.yml` recreated: `blank_issues_enabled: false`, no contact links | Keeps upstream's restriction (issues only through the template); the v2fly link was another project's. |
| 4 | (after bootstrap run) Add `V2rayNG/gradle/verification-metadata.xml` | Pins every Gradle/Maven dependency by sha256. |

Not changed: app name (PattNG), applicationId (com.patterniha.pattng / .fdroid), translations other than removing the unused promotional strings in item 8, VPN/proxy features and protocols, Aether submodule, any submodule pointer, licences and attribution, upstream build scripts.
App source and UI changed only by items 5, 7, 8, 11, 12, 13 and 14 (removal of donation/promotion, own Source/Feedback links, disabled update checker, removed privacy-policy and wiki links). Items 6, 9, 10 and 15 touch only README, store metadata and issue templates.
