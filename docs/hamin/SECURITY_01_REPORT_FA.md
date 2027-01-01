# HAMIN VPN 3.0 — MISSION SECURITY-01
## امنیت و حریم خصوصی اشتراک‌ها — گزارش نهایی

- شاخه: `hamin/v3-security-01` (فقط همین شاخه Push شده است)
- مبنا: `hamin/v3-qa-recovery` در Commit `89b67489a3c6401f28c6b68448306aef1d917f29`
- Commit کد: `a5289d7583c29c8b2e84ef5010a35b083edd7233` (این گزارش در Commit بعدی همین شاخه ثبت شده است)
- هویت Commit: `hamidrezahasannezhad-rgb <274967339+hamidrezahasannezhad-rgb@users.noreply.github.com>`
- بدون Merge، PR، Tag، Release، بازنویسی تاریخچه، Force-push، حذف Artifact یا تغییر Visibility. شاخه‌های دیگر دست نخورده‌اند.

---

### فهرست فایل‌های تغییرکرده (Commit کد)

جدید:
- `V2rayNG/app/src/main/java/com/v2ray/ang/util/SubscriptionUrlPolicy.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/util/LogSanitizer.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/ui/DirectFetchConsentActivity.kt`
- `V2rayNG/app/src/test/java/com/v2ray/ang/util/SubscriptionUrlPolicyTest.kt`
- `V2rayNG/app/src/test/java/com/v2ray/ang/util/LogSanitizerTest.kt`
- `V2rayNG/app/src/test/java/com/v2ray/ang/dto/SubscriptionUpdateResultTest.kt`

تغییرکرده:
- `V2rayNG/app/src/main/AndroidManifest.xml` (ثبت `DirectFetchConsentActivity` با `exported=false`)
- `V2rayNG/app/src/main/java/com/v2ray/ang/handler/AngConfigManager.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/util/HttpUtil.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/util/Utils.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/util/LogUtil.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/dto/UrlContentRequest.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/dto/SubscriptionUpdateResult.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/ui/UrlSchemeActivity.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/ui/shortcut/ScScannerActivity.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/vm/UrlSchemeViewModel.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/vm/LogcatViewModel.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/vm/MainRepository.kt`
- `V2rayNG/app/src/main/java/com/v2ray/ang/vm/SubscriptionUpdateViewModel.kt`
- `V2rayNG/app/src/main/res/values/strings.xml`، `V2rayNG/app/src/main/res/values-fa/strings.xml` (۹ رشته جدید)
- `V2rayNG/app/src/test/java/com/v2ray/ang/handler/SubscriptionIndexTest.kt` (۳ تست اضافه)

Commit گزارش: `docs/hamin/SECURITY_01_REPORT_FA.md`

---

### ۰. انتخاب مبنا

| شاخه | سرشاخه | وضعیت |
|---|---|---|
| `hamin/v3-ui-completion` | `ee8bbc80` | قدیمی‌ترین؛ جدِ همه |
| `release/hamin-2.5.1-xdrive` | `fd5412af` | = ui-completion + کامیت 2.5.1 (XDRIVE، حذف کانفیگ از لاگ شروع) |
| `hamin/family-qa` | `d48543c8` | = xdrive + دو کامیت QA |
| `hamin/v3-qa-recovery` | `89b67489` | = family-qa + چهار کامیت CI/QA اندروید 16 (2026-12-31 22:25) |

زنجیره کاملاً خطی است (`ui-completion ⊂ xdrive ⊂ family-qa ⊂ qa-recovery`) و هیچ واگرایی وجود ندارد؛ با `git merge-base --is-ancestor` بررسی شد. پس `hamin/v3-qa-recovery` تنها شاخه‌ای است که همه کار 2.5.1 و QA را دارد و مبنا شد. تفاوتش با family-qa فقط `.github/workflows/hamin-build.yml` و `ci/hamin-family-smoke.sh` است که در این مأموریت تغییر داده نشدند.

---

### ۱. امنیت ورود اشتراک خارجی — **انجام شد**

- `UrlSchemeActivity` / `UrlSchemeViewModel`: لینک `v2rayng://install-sub|install-config` و متن Share‌شده دیگر خودکار وارد نمی‌شود. متن فقط Parse می‌شود (`AngConfigManager.previewExternalImport`) و یک دیالوگ تأیید با همان `ConfirmDialog` موجود برنامه نمایش داده می‌شود که **Host اشتراک(ها)** و Host سرورهای کانفیگ‌ها را نشان می‌دهد.
- قبل از تأیید: هیچ درخواست شبکه و هیچ ذخیره‌ای انجام نمی‌شود (فقط Parse در حافظه). لغو یا بستن دیالوگ = هیچ اثری.
- `importBatchConfig`: به‌روزرسانی **همه** اشتراک‌ها (`updateConfigViaSubAll`) حذف شد؛ فقط اشتراک‌هایی که همین Import اضافه کرده دریافت می‌شوند (`updateNewSubscriptions`).
- `updateConfigViaSub(..., allowDirect = false)`: دریافت مستقیم (بدون پراکسی) پس از شکست پراکسی به‌صورت پیش‌فرض **خاموش** است. در این حالت اشتراک در `SubscriptionUpdateResult.directBlockedIds` برگردانده می‌شود.
- `DirectFetchConsentActivity` (جدید، `exported=false`): فقط با تأیید صریح کاربر، فقط برای همان اشتراک‌ها و همان یک بار، دریافت مستقیم انجام می‌شود. متن دیالوگ Host‌ها را نام می‌برد و توضیح می‌دهد که IP واقعی دیده می‌شود.
- راه‌اندازی اولیه حفظ شد: وقتی هنوز VPN/پراکسی وجود ندارد، تلاش پراکسی شکست می‌خورد و همین دیالوگ رضایت، دریافت مستقیم را ممکن می‌کند. این دیالوگ از Deep link، Import داخل برنامه (Clipboard/QR/فایل از صفحه اصلی)، میانبر اسکن QR و دکمه «به‌روزرسانی» اشتراک‌ها باز می‌شود.
- به‌روزرسانی خودکار پس‌زمینه (`SubscriptionUpdateService`) هرگز بدون پراکسی دریافت نمی‌کند، چون در پس‌زمینه رضایت لحظه‌ای ممکن نیست (رفتار عمدی؛ بخش «باقی‌مانده‌ها» را ببینید).

### ۲. اعتبارسنجی آدرس اشتراک — **انجام شد**

- `SubscriptionUrlPolicy` (جدید، JVM خالص): تصمیم بر اساس URI و Host واقعی، بدون DNS.
- بررسی ساده وجود رشته `127.0.0.1` (`value.contains(LOOPBACK)`) از `Utils.isValidSubUrl` حذف شد؛ این تابع اکنون فقط به Policy واگذار می‌کند.
- سیاست مستند:
  - `https` با Host معتبر: مجاز (پیش‌فرض).
  - `http` فقط برای Host نوشته‌شده به شکل: loopback (`127.0.0.0/8`، `::1`، IPv4-mapped loopback، `localhost`) یا IP خصوصی LAN طبق RFC 1918 (`10/8`، `172.16/12`، `192.168/16`).
  - `http` به Host عمومی فقط وقتی کاربر گزینه موجود «Allow insecure URL» را برای همان اشتراک روشن کرده باشد (قابلیت قبلی حفظ شد).
  - طرح‌های دیگر، URL بدون Host، `\`، کاراکتر کنترلی، IP به شکل Octal/Hex/عدد صحیح یا صفر پیشرو: رد.
  - دیگر پذیرفته نمی‌شوند: `http://example.com/?x=127.0.0.1`، `http://127.0.0.1.example.com`، `http://127.0.0.1@example.com`، و همچنین `http://169.254.x`، `http://0.0.0.0`، `http://224.x` که فهرست قبلی `PRIVATE_IP_LIST` اجازه می‌داد.
- Redirect: در `HttpUtil.getUrlContentWithUserAgent` آدرس اول و **هر** Redirect با همان قوانین بررسی می‌شود؛ HTTPS→HTTP ممنوع؛ Host عمومی نمی‌تواند به Host loopback/LAN هدایت کند؛ حداکثر ۳ Redirect (`MAX_REDIRECTS`).
- سازگاری: اشتراک‌های HTTPS، IDN (تبدیل به Punycode)، userinfo، پورت، IPv6 و پنل‌های محلی HTTP روی loopback/LAN مثل قبل کار می‌کنند.

### ۳. حفاظت از اطلاعات حساس در لاگ — **انجام شد**

- `LogSanitizer` (جدید، تابع مرکزی، JVM خالص، Idempotent):
  - لینک کامل کانفیگ (`vmess://`، `vless://`، `trojan://`، `ss://`، `ssr://`، `socks://`، `hysteria(2)://`، `hy2://`، `tuic://`، `wireguard://`، `anytls://`، `v2rayng://` و…) ← فقط `scheme://***`.
  - URL‌های http(s) ← فقط `scheme://host:port/***` (userinfo، مسیر، Query و Fragment پنهان).
  - مقدار کلیدهای password/token/secret/auth/private key/psk/uuid و `"id"` در JSON، هدر Authorization/Proxy-Authorization، UUID و بلوک PEM کلید خصوصی پنهان می‌شوند.
  - Host، پورت، کد خطا، نام Exception، زمان‌ها و شناسه‌های داخلی بدون خط تیره باقی می‌مانند تا عیب‌یابی ممکن بماند.
- `LogUtil`: همه پیام‌ها و Stack trace‌ها پیش از نوشتن Sanitize می‌شوند.
- `AngConfigManager`: خط `LogUtil.i(TAG, url)` که URL کامل اشتراک را ثبت می‌کرد، با `Updating subscription from https://host/***` جایگزین شد.
- `LogcatViewModel`: خطوط Logcat (شامل لاگ هسته‌ها `GoLog` و Crash‌ها) هنگام خواندن Sanitize می‌شوند؛ خروجی **Copy Log** و **Export/Share Log** هم دوباره Sanitize می‌شود.

---

### ۴. آزمایش و کنترل کیفیت

همه تست‌ها با داده مصنوعی (`example.com`، `.invalid`، محدوده‌های مستند IP، توکن‌های ساختگی) هستند؛ هیچ سرور یا لینک واقعی استفاده نشده است.

تست‌های جدید (۳۰ تست):
- `util/SubscriptionUrlPolicyTest` — ۱۲ تست (HTTPS، HTTP عمومی، ترفندهای قدیمی LOOPBACK، loopback واقعی، LAN، IP‌های خارج از سیاست، opt-in، طرح‌های نامعتبر، Host نمایشی، Redirect، سقف Redirect، Parse سخت‌گیر IPv4)
- `util/LogSanitizerTest` — ۱۳ تست (URL اشتراک، userinfo، ۱۰ نوع لینک کانفیگ، UUID، کلید-مقدار، JSON، هدر Auth، PEM، حفظ متن عیب‌یابی، Idempotent، Copy/Export)
- `dto/SubscriptionUpdateResultTest` — ۲ تست
- `handler/SubscriptionIndexTest` — ۳ تست Regression جدید (Import فقط اشتراک جدید را ذخیره می‌کند و اشتراک موجود دست نمی‌خورد؛ URL تکراری ذخیره نمی‌شود؛ HTTP عمومی به‌عنوان اشتراک وارد نمی‌شود؛ پنل HTTP روی loopback هنوز وارد می‌شود)

نتیجه اجرای واقعی (محلی، JDK 21، AGP 9.5.3، Gradle 9.9.4):
- `:app:testPlaystoreDebugUnitTest` — **1269 تست، 1269 موفق، 0 شکست، 0 Skip**
- `:app:testFdroidDebugUnitTest` — **1269 تست، 1269 موفق، 0 شکست، 0 Skip**
- (1239 تست قبلی + 30 تست جدید؛ هیچ تست قبلی تغییر یا حذف نشد. پس از افزودن توضیح `gitleaks:allow` به دو خط تست، اجرای دوباره Gradle تست‌ها را UP-TO-DATE دانست چون Bytecode یکسان بود؛ نتیجه بالا برای همین کد است.)

Build:
- `compilePlaystoreDebugKotlin` و `compileFdroidDebugKotlin`: **موفق**
- `assemblePlaystoreDebug` و `assembleFdroidDebug`: **موفق** — ۵ APK برای هر Flavor (arm64-v8a، armeabi-v7a، x86، x86_64، universal). `aapt2 dump badging`: `com.hamin.vpn`، `versionName=2.5.1`، `versionCode=4000769`، `compileSdk=37`؛ `DirectFetchConsentActivity` با `exported=false` در Manifest است. چون NDK نصب نبود، کتابخانه‌های native بدون Strip بسته‌بندی شدند (فقط هشدار)، پس این APK‌ها فقط برای آزمایش محلی‌اند و منتشر یا آپلود نشده‌اند. Build نسخه Release (امضای Release) اجرا نشد.
- Lint اجرا نشد. رشته‌های جدید فقط انگلیسی و فارسی دارند؛ Lint برای زبان‌های دیگر `MissingTranslation` جدید گزارش خواهد کرد (همان دسته‌ای که قبلاً هم وجود داشت).
- محیط: Sandbox روی aarch64 بود؛ `aapt2` رسمی فقط x86_64 است، پس `aapt2` استاتیک aarch64 (lzhiyong/android-sdk-tools 37.0.0) با `android.aapt2FromMavenOverride` استفاده شد. `libv2ray.aar` از نسخه محلی موجود کپی شد (Commit نشده؛ در `.gitignore` است). NDK نصب نبود.

بررسی نشت: `gitleaks 8.30.1` روی Diff کامل: فقط ۲ مورد، هر دو داده ساختگی تست در `LogSanitizerTest` (کلید PEM و WireGuard ساختگی) که با `gitleaks:allow` علامت خوردند. Grep برای ایمیل شخصی، `ghp_`، `AKIA`، `AIza` و کلید خصوصی واقعی: هیچ.

---

### ۵. موارد نیازمند تست روی Samsung Galaxy A73 (Android 16)

1. باز کردن لینک `v2rayng://install-sub?url=https://...#name` از مرورگر/تلگرام: دیالوگ «وارد کردن از لینک خارجی؟» باید Host درست را نشان دهد؛ «لغو» نباید چیزی اضافه کند؛ «وارد کن» اشتراک را اضافه کند.
2. همان لینک وقتی VPN **وصل نیست** (نصب تازه): بعد از «وارد کن» باید دیالوگ «دریافت بدون VPN؟» با Host بیاید؛ «فقط این بار مستقیم دریافت کن» کانفیگ‌ها را بیاورد؛ لغو آن، اشتراک را خالی نگه دارد.
3. همان لینک وقتی VPN **وصل است**: دریافت از مسیر VPN و بدون دیالوگ دوم.
4. Share متن شامل `vless://…` از یک برنامه دیگر به HAMIN: دیالوگ با تعداد کانفیگ و Host سرور.
5. Import دستی، QR (داخل برنامه و میانبر)، Clipboard و فایل: باید مثل قبل کار کنند؛ برای اشتراک جدید بدون VPN دیالوگ دریافت مستقیم ظاهر شود.
6. ورود اشتراک جدید نباید بقیه اشتراک‌ها را به‌روزرسانی کند (زمان «آخرین به‌روزرسانی» اشتراک‌های قدیمی ثابت بماند).
7. دکمه به‌روزرسانی اشتراک‌ها بدون VPN: دیالوگ رضایت؛ با VPN: بدون دیالوگ.
8. اشتراک روی پنل محلی `http://127.0.0.1:…` یا `http://192.168.x.x/…` باید هنوز کار کند؛ `http://` عمومی فقط با گزینه «Allow insecure URL».
9. صفحه لاگ: لینک‌ها، توکن‌ها و UUID نباید دیده شوند؛ Copy و Export را در یک یادداشت Paste کنید و بررسی کنید؛ Host و پیام خطاها باید دیده شوند.
10. چرخش صفحه و حالت تاریک/AMOLED روی دو دیالوگ جدید، و فارسی بودن متن‌ها.

---

### ۶. باقی‌مانده‌ها، محدودیت‌ها و تداخل احتمالی

- به‌روزرسانی خودکار پس‌زمینه و «به‌روزرسانی + تست» که از سرویس اجرا می‌شود، دیگر هرگز بدون VPN دریافت نمی‌کنند (قبلاً بی‌صدا مستقیم دریافت می‌کردند). وقتی VPN خاموش است، این به‌روزرسانی‌ها شکست می‌خورند؛ کاربر می‌تواند با دکمه به‌روزرسانی و رضایت، مستقیم دریافت کند. این تغییر رفتار عمدی است و باید تأیید شود.
- دیالوگ Deep link روی صفحه خالی `UrlSchemeActivity` نمایش داده می‌شود (همان Theme قبلی؛ طراحی تغییر نکرد).
- اشتراک‌های ذخیره‌شده قبلی با `http` به `169.254.x`، `0.0.0.0`، `224.x` یا Host عمومی بدون گزینه insecure، دیگر دریافت نمی‌شوند (قبلاً به‌دلیل بررسی ضعیف پذیرفته می‌شدند).
- حداکثر Redirect‌ها از ۲ (عملاً) به ۳ تغییر کرد؛ هر Redirect بررسی می‌شود.
- `Log.getStackTraceString` برای `UnknownHostException` مثل قبل خالی است (رفتار خود اندروید).
- تداخل احتمالی:
  - **کار محلی MISSION-05** (`/workspace/work/hamin-dev`، Push نشده): اگر `DiagnosticReport`/`ConnectionDoctor` خروجی لاگ یا متن تشخیصی تولید کنند، باید از `LogSanitizer` استفاده کنند. احتمال تداخل متنی در `AngConfigManager.kt`، `LogcatViewModel.kt`، `Utils.kt` و `strings.xml` وجود دارد.
  - **`release/hamin-2.5.1-xdrive`** و **`hamin/family-qa`**: جد این شاخه هستند، پس تداخلی ندارند؛ اما اگر بعداً روی آن‌ها کامیت جدیدی در `AngConfigManager.kt` یا `HttpUtil.kt` زده شود، هنگام Merge باید دستی حل شود.
  - محدوده Smart Engine کودکس (`hamin/v3/*`)، چرخه Restart، Kill Switch، موتورهای Xray/sing-box، P88، CI، Signing، `versionName`/`versionCode` و `applicationId` **تغییر نکرده‌اند**.

---

### ۷. پیگیری پس از تأیید مالک (Commit‌های `40b6be14` و بعدی)

- **به‌روزرسانی خودکار پس‌زمینه بدون VPN** همان‌طور که تأیید شد باقی ماند (مستقیم دریافت نمی‌کند). رفتار تغییر نکرد؛ فقط تست Regression اضافه شد در `SubscriptionIndexTest`:
  - `theBackgroundUpdateWithTheVpnOffNeverDownloadsDirectly`: پورت پراکسی محلی بسته (مثل VPN خاموش)، پنل ساختگی روی loopback؛ `updateConfigViaSub(sub)` دقیقاً مثل `SubscriptionUpdateService` ← **0 درخواست** به پنل و `directBlockedIds = [bg]`.
  - `onlyTheUsersAgreementLetsTheSameUpdateDownloadDirectly` (کنترل): همان شرایط با `allowDirect = true` ← دقیقاً 1 درخواست.
  - `noBackgroundOrWorkerPathAsksForADirectDownload`: `SubscriptionUpdater` (Worker) و `SubscriptionUpdateService` نه `allowDirect` دارند نه `HttpUtil` صدا می‌زنند؛ تنها `allowDirect = true` کل برنامه در `DirectFetchConsentActivity` است.
  - آزمون جهش: با تغییر موقت پیش‌فرض `allowDirect` به `true`، تست اول شکست خورد؛ تغییر برگردانده شد و Commit نشد.
- محدودیت HTTP و بررسی Redirect **بدون تغییر** ماندند.
- ۹ رشته جدید در همه ۱۲ پوشه زبان (`ar`، `az`، `bn`، `bqi-rIR`، `fa`، `ps`، `pt-rBR`، `pt-rPT`، `ru`، `vi`، `zh-rCN`، `zh-rTW`) با همان آرگومان‌های قالب؛ `Security01TranslationsTest` آن را بررسی می‌کند. ترجمه‌های `bqi-rIR` (بختیاری) و `ps` (پشتو) بهتر است توسط گویشور بومی بازبینی شوند.
- تداخل با MISSION-05: `SECURITY_01_MISSION05_CONFLICTS_FA.md`. چک‌لیست A73: `SECURITY_01_A73_CHECKLIST_FA.md`.
