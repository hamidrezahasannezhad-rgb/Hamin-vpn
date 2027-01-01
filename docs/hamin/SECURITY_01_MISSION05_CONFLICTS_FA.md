# HAMIN VPN — تداخل MISSION SECURITY-01 با کار محلی MISSION-05

- شاخه SECURITY-01: `hamin/v3-security-01` (مبنا `89b67489` از `hamin/v3-qa-recovery`)
- کار MISSION-05: فقط در `/workspace/work/hamin-dev` (شاخه محلی `hamin/v3-ui-completion`، ۷ کامیت Push‌نشده روی `ee8bbc80`، سرشاخه `8b36e8d4`، به‌اضافه فایل‌های Commit‌نشده).
- روش: `hamin-dev` **دست نخورد** (بدون Commit، Reset، Stash، Push). یک کپی در `/tmp/m05-copy` ساخته شد (پوشه‌های خروجی Build یعنی `V2rayNG/app/build`، `V2rayNG/build` و `V2rayNG/.gradle` کپی نشدند؛ همه سورس‌ها، `.git` و `app/libs` کپی شدند و `git status`/`git diff --stat` کپی با اصل یکسان بود). در کپی، فایل‌های Commit‌نشده در یک کامیت محلی `WIP` ثبت شدند و Rebase و Merge آزمایشی روی `hamin/v3-security-01` اجرا شد. هیچ‌کدام Push نشد.
- تنها اثر جانبی روی `hamin-dev`: یک بار `git status` / `git log` / `git diff --stat` (فقط خواندنی؛ ممکن است Git کش زمان فایل‌ها را در `.git/index` تازه کند؛ محتوا تغییر نمی‌کند).

---

### ۱. فهرست کار MISSION-05

| # | کامیت | موضوع | فایل‌ها |
|---|---|---|---|
| 1 | `3c19b159` | گزارش ممیزی پایداری | `docs/hamin/HAMIN_STABILITY_AUDIT.md` |
| 2 | `e181d766` | حفظ تاریخچه قطع در امتیاز پایداری | `V3EngineMonitor.kt`، `V3EngineMonitorTest.kt` |
| 3 | `26973326` | آزادسازی Real-ping worker و کلید Restore بر اساس متغیر | `AndroidEngineAutoActions.kt`، `AndroidVpnEngine.kt` |
| 4 | `4b63b6ed` | نشت Receiver کاشی و پاک شدن Upstream با onLost قدیمی | `QSTileService.kt`، `NetworkMonitor.kt` |
| 5 | `3c38dcc0` | توقف Job اعلان سرعت | `NotificationManager.kt` |
| 6 | `3263b442` | لاگ نکردن URL اشتراک با توکن | `AngConfigManager.kt` |
| 7 | `8b36e8d4` | لاگ نکردن کانفیگ Xray هنگام شروع | `CoreServiceManager.kt` |
| WIP | (Commit‌نشده) | ترافیک، ریتم نمونه‌گیری، کلید شبکه، Connection Doctor، گزارش تشخیصی | جدید: `core/TrafficTotals.kt`، `hamin/v3/engine/V3Cadence.kt`، `hamin/v3/memory/NetworkKeys.kt`، `hamin/v3/health/ConnectionDoctor.kt`، `hamin/v3/diag/DiagnosticReport.kt` — تغییرکرده: `CoreServiceManager.kt`، `AndroidVpnEngine.kt`، `V3EngineRuntime.kt`، `V3Storage.kt`، `NotificationManager.kt`، `AuroraHomeScreen.kt` |

نکته مبنا: `hamin/v3-security-01` روی `89b67489` است که **از قبل** شامل `ee8bbc80..89b67489` است: `fd5412af` (2.5.1 XDRIVE و «omit config from startup logs»)، `aadf7dce` (RouteEvidence/جداسازی شواهد شبکه)، `d48543c8` و چهار کامیت CI/QA. MISSION-05 روی `ee8bbc80` است و هیچ‌کدام از این‌ها را ندارد.

---

### ۲. نتیجه Rebase آزمایشی (MISSION-05 روی `hamin/v3-security-01`)

دستور: `git rebase sec01/hamin/v3-security-01` روی شاخه `m05-local` (۷ کامیت + WIP).

| مرحله | کامیت | نتیجه |
|---|---|---|
| 1–5 | `3c19b159`، `e181d766`، `26973326`، `4b63b6ed`، `3c38dcc0` | **بدون تداخل** اعمال شدند |
| 6 | `3263b442` | **تداخل** در `AngConfigManager.kt` ← با نسخه SECURITY-01 حل شد ← کامیت **خالی** شد و Git آن را حذف کرد |
| 7 | `8b36e8d4` | **تداخل** در `CoreServiceManager.kt` ← با نسخه مبنا (`fd5412af`) حل شد ← کامیت **خالی** شد و حذف شد |
| 8 | WIP | **تداخل** در `AndroidVpnEngine.kt`؛ بقیه فایل‌ها (`CoreServiceManager.kt`، `V3EngineRuntime.kt`، `V3Storage.kt`، `NotificationManager.kt`، `AuroraHomeScreen.kt` و ۵ فایل جدید) خودکار ادغام شدند |

نتیجه نهایی Rebase: ۶ کامیت روی `hamin/v3-security-01` (۵ کامیت + WIP)، ۱۷ فایل تغییر، `+642/−65`.

Merge آزمایشی (`git merge m05-local` روی `hamin/v3-security-01`): همان ۳ فایل تداخل دارند — `AngConfigManager.kt`، `CoreServiceManager.kt`، `AndroidVpnEngine.kt` — و Merge لغو شد (`merge --abort`).

---

### ۳. تداخل‌های دقیق

#### ۳.۱ `V2rayNG/app/src/main/java/com/v2ray/ang/handler/AngConfigManager.kt` — کامیت `3263b442` (اصلاح تکراری)

- SECURITY-01 (خط ~675–677 در `updateConfigViaSub`):
  ```kotlin
  // HAMIN SECURITY-01: never the full URL, whose path or query is often the account's token.
  LogUtil.i(AppConfig.TAG, "Updating subscription from ${LogSanitizer.redactUrl(url)}")
  val allowInsecureHttp = it.subscription.allowInsecureUrl
  ```
- MISSION-05 (خط ~608 در نسخه `ee8bbc80`):
  ```kotlin
  // Subscription URLs often carry a secret token in the path; log only the profile name.
  LogUtil.i(AppConfig.TAG, "Subscription update: ${it.subscription.remarks}")
  ```
- هر دو همان خط `LogUtil.i(AppConfig.TAG, url)` را اصلاح می‌کنند. نسخه SECURITY-01 کامل‌تر است (Host برای عیب‌یابی می‌ماند، مسیر/Query/userinfo پنهان است، و `LogUtil` هم همه پیام‌ها را Sanitize می‌کند). خط `val allowInsecureHttp` هم فقط در SECURITY-01 وجود دارد و نباید حذف شود.
- **توصیه:** نسخه SECURITY-01 را نگه دارید و `3263b442` را کنار بگذارید (`git rebase --skip` یا خالی‌شدن خودکار).

#### ۳.۲ `V2rayNG/app/src/main/java/com/v2ray/ang/core/CoreServiceManager.kt` — کامیت `8b36e8d4` (اصلاح تکراری با `fd5412af`)

- مبنا (`fd5412af`، خط ~211): خط `LogUtil.d(AppConfig.TAG, result.content)` **حذف** شده است.
- MISSION-05: همان خط را با `LogUtil.d(TAG, "StartCore-Manager: config built, status=…, length=…")` جایگزین کرده است.
- **توصیه:** نسخه مبنا را نگه دارید و `8b36e8d4` را کنار بگذارید. (اگر خط متادیتای وضعیت/طول لازم است، می‌شود جداگانه اضافه‌اش کرد؛ محتوای حساسی ندارد.)
- بقیه تغییرات WIP در همین فایل (`directUpTotal`/`directDownTotal`، `trafficTotals()`، جدا کردن `TAG_DIRECT` در `queryAllOutboundTrafficStats`) **بدون تداخل** ادغام شدند؛ `proxiedTrafficTotals()` که `AndroidEngineAutoActions` مبنا استفاده می‌کند، مثل قبل باقی می‌ماند.

#### ۳.۳ `V2rayNG/app/src/main/java/com/v2ray/ang/hamin/v3/engine/AndroidVpnEngine.kt` — WIP (تکرار قابلیت با `aadf7dce` + ناسازگاری قالب کلید)

- مبنا (`aadf7dce`، خط ~245–290): `networkKey()` = `try { resolveNetworkKey() }`؛ از `CoreServiceManager.measuredUpstream()` (شبکه‌ای که تونل واقعاً رویش است)، فقط یک Transport، اپراتور از **اشتراک داده فعال** با بررسی `caps.subscriptionIds`، و کلیدها از `RouteEvidence`:
  - موبایل: `cell:43211` (همراه اول) — کد نامعتبر یا `000…` ← `""`
  - Wi-Fi/Ethernet: `wifi:<boot>:<networkHandle>` / `ethernet:<boot>:<handle>` (هر اتصال جدا، بدون SSID/BSSID)
  - شواهد ناکافی ← رشته خالی `""` (و `networkKeyNow()` برای Lab/AutoActions)
- MISSION-05 WIP: `networkKey()` با `cm.allNetworks.firstOrNull{…}` و `NetworkKeys`:
  - موبایل: `cell_43211` یا `cellular_other`
  - همه Wi-Fi‌ها یک کلید `wifi`؛ Ethernet = `wifi_other`؛ بدون شبکه = `none`
  - تابع `dataOperator()` با `getDefaultDataSubscriptionId()`
- این دو **همان قابلیت** (جدا کردن حافظه شبکه بر اساس اپراتور) را دو بار و با **قالب کلید ناسازگار** پیاده کرده‌اند. سیاست مبنا صراحتاً «هیچ‌وقت اپراتورهای ناشناخته یا اتصال‌های Wi-Fi را یکی نکن» است؛ WIP همه Wi-Fi‌ها را یکی می‌کند و برای ناشناخته کلید غیرخالی می‌دهد که `V3EngineMonitor`/`RouteEvidence.usableTrial` مبنا آن را «شواهد کافی» حساب می‌کنند.
- **توصیه:** نسخه مبنا را نگه دارید؛ `NetworkKeys.kt` و `dataOperator()` را حذف کنید؛ `DiagnosticReport.networkCategory()` را با قالب `RouteEvidence` بازنویسی کنید:
  - `cell:NNNNN` ← `cellular:NNNNN`
  - `wifi:…` ← `wifi` (boot/handle هرگز در گزارش نیاید)
  - `ethernet:…` ← `ethernet`
  - `""` ← `none` / `insufficient`

---

### ۴. ادغام‌های بدون تداخل متنی که بررسی معنایی لازم دارند

| فایل | SECURITY-01 / مبنا | MISSION-05 | ارزیابی |
|---|---|---|---|
| `V3EngineMonitor.kt` | `aadf7dce`: تغییر شبکه ← `runningSession=false`، حساب نمونه «بلاک‌شده» | `e181d766`: `disconnectCount` در شروع جلسه جدید صفر نمی‌شود | تکراری نیست (مبنا هنوز `disconnectCount = 0` دارد). پس از ادغام، تغییر شبکه جلسه را می‌بندد و قطعی حفظ می‌شود؛ `V3EngineMonitorTest`، `FamilySoakTest` و `RouteEvidenceTest` باید با هم اجرا شوند. |
| `AndroidEngineAutoActions.kt` | `aadf7dce`: `initialRoute` و `RouteEvidence.usableTrial` | `26973326`: `restoreKey = variable:value` | Hunkهای جدا؛ تکراری نیست. |
| `NetworkMonitor.kt` | `aadf7dce`: `currentUpstream()` | `4b63b6ed`: `onLost` فقط برای Upstream فعلی و `upstream = null` | سازگار: بعد از `onLost` مقدار `currentUpstream()` تهی می‌شود و مبنا به `cm.activeNetwork` برمی‌گردد. |
| `V3EngineRuntime.kt` | `aadf7dce` (۱۷ خط) | WIP: `V3Cadence` (۲۰ ثانیه/۶۰ ثانیه با صفحه خاموش) و `publishTrafficLoop()` | خودکار ادغام شد؛ نیاز به Build و تست. |
| `NotificationManager.kt` / `AuroraHomeScreen.kt` / `V3Storage.kt` / `TrafficTotals.kt` | — | WIP | SECURITY-01 و مبنا این فایل‌ها را تغییر نداده‌اند. |
| `strings.xml` (۱۳ پوشه) | SECURITY-01: ۹ رشته در انتهای همه زبان‌ها | MISSION-05 رشته‌ای اضافه نکرده | بدون تداخل. اگر Doctor/گزارش بعداً متن بگیرد، رشته‌ها را **بعد از** بلوک `HAMIN SECURITY-01` اضافه کنید. |

---

### ۵. اصلاحات تکراری (Duplicated fixes)

| کامیت MISSION-05 | معادل موجود در `hamin/v3-security-01` | وضعیت |
|---|---|---|
| `3263b442` لاگ URL اشتراک | `a5289d75` (SECURITY-01: `LogSanitizer.redactUrl` + Sanitize مرکزی در `LogUtil`) | کاملاً پوشش داده شده — کنار گذاشته شود |
| `8b36e8d4` لاگ کانفیگ هنگام شروع | `fd5412af` (2.5.1: «omit config from startup logs»، حذف کامل خط) | کاملاً پوشش داده شده — کنار گذاشته شود |
| WIP `NetworkKeys` + `dataOperator()` | `aadf7dce` (`RouteEvidence.cellular/local` + `resolveNetworkKey`) | همان هدف با پیاده‌سازی دقیق‌تر — نسخه WIP حذف شود |
| `e181d766`، `26973326`، `4b63b6ed`، `3c38dcc0`، `3c19b159` | — | در مبنا نیستند؛ نگه داشته شوند |

---

### ۶. DiagnosticReport و ConnectionDoctor در برابر LogSanitizer

- `ConnectionDoctor`: فقط Enum برمی‌گرداند (Stage/Cause/Action)، هیچ متن، URL یا شناسه‌ای تولید نمی‌کند ← نیاز به Sanitizer ندارد. اگر روزی `Advice` لاگ شود، `LogUtil` خودش Sanitize می‌کند.
- `DiagnosticReport`: تابع `scrub()` جداگانه خودش را دارد (لینک‌ها، UUID، IPv4/IPv6، رشته‌های بلند شبیه توکن) و پروفایل‌ها را با `p1, p2…` نام مستعار می‌دهد. این با `LogSanitizer` **هم‌پوشانی** دارد ولی یکی نیست:
  - `LogSanitizer` مقدار کلیدهای `password/token/secret/auth/psk/uuid`، `"id"` در JSON، هدر `Authorization`، بلوک PEM و userinfo را هم می‌پوشاند؛ `scrub()` این‌ها را ندارد.
  - `scrub()` آدرس IP را هم می‌پوشاند؛ `LogSanitizer` Host/IP را برای عیب‌یابی نگه می‌دارد.
- **توصیه:** خروجی نهایی `DiagnosticReport.build()` از هر دو عبور کند: `scrub(LogSanitizer.sanitize(text))` (یا `scrub` داخلی در `line()` روی `LogSanitizer.sanitize(value)`)، تا یک قاعده مرکزی در همه مسیرهای Copy/Share باشد و اگر `LogSanitizer` بعداً قوی‌تر شد، گزارش تشخیصی هم خودکار قوی‌تر شود. یک تست با داده ساختگی (`vless://…`، UUID، `token=…`، `Authorization: Bearer …`، PEM) برای `DiagnosticReport` اضافه شود. دکمه Copy/Share گزارش تشخیصی (هنوز در UI وصل نشده) باید مثل Copy Log دوباره `LogSanitizer.sanitize` را اعمال کند.

---

### ۷. ترتیب پیشنهادی یکپارچه‌سازی

1. (مالک/عامل MISSION-05، نه این مأموریت) از `/workspace/work/hamin-dev` نسخه پشتیبان بگیرید و فایل‌های Commit‌نشده را در یک یا چند کامیت منطقی ثبت کنید.
2. یک شاخه کاری جدید از `hamin/v3-security-01` بسازید (مثلاً `hamin/v3-mission05-on-sec01`) و MISSION-05 را **Rebase** کنید (نه Merge)، چون Rebase تداخل را در ۳ نقطه کوچک نشان می‌دهد و دو کامیت تکراری را خودکار خالی می‌کند:
   - `3263b442` ← نسخه SECURITY-01 (Skip)
   - `8b36e8d4` ← نسخه مبنا (Skip)
   - WIP/`AndroidVpnEngine.kt` ← نسخه مبنا (`RouteEvidence`)
3. در همان شاخه: حذف `NetworkKeys.kt`؛ بازنویسی `DiagnosticReport.networkCategory()` برای قالب `RouteEvidence`؛ عبور خروجی `DiagnosticReport` از `LogSanitizer`؛ تست جدید Sanitize برای گزارش.
4. اجرای کامل `testPlaystoreDebugUnitTest` و `testFdroidDebugUnitTest` (به‌ویژه `V3EngineMonitorTest`، `FamilySoakTest`، `RouteEvidenceTest`، `SubscriptionIndexTest`، `LogSanitizerTest`، `Security01TranslationsTest`) و `lint`.
5. آزمایش روی A73 با `SECURITY_01_A73_CHECKLIST_FA.md` به‌اضافه موارد MISSION-05 (سرعت زنده Aurora، اعلان سرعت، کاشی، Handover Wi-Fi↔همراه اول).
6. فقط پس از تأیید مالک: PR/Merge.

---

### ۸. بررسی Build شاخه Rebase‌شده آزمایشی

شاخه `trial-rebase` در کپی `/tmp/m05-copy` (پس از حل ۳ تداخل به روش بالا، **بدون** حذف `NetworkKeys.kt` و بدون تغییر `DiagnosticReport`) روی `hamin/v3-security-01` در Commit `40b6be14`:

- `:app:testPlaystoreDebugUnitTest --offline` (JDK 21، AGP 9.5.3، Gradle 9.9.4): **موفق** — Compile کامل Kotlin و **1274 تست، 0 شکست، 0 خطا، 0 Skip** (1273 تست SECURITY-01 + 1 تست `V3EngineMonitorTest` از `e181d766`).
  - `V3EngineMonitorTest` 7/7، `FamilySoakTest` 3/3، `RouteEvidenceTest` 6/6، `SubscriptionIndexTest` 52/52، `LogSanitizerTest` 13/13، `Security01TranslationsTest` 1/1.
- Flavor `fdroid`، Lint و APK روی شاخه Rebase‌شده اجرا **نشد**.
- پس این ادغام از نظر Compile و تست‌های واحد سالم است؛ ولی حذف `NetworkKeys`، اصلاح `networkCategory()` و اتصال `DiagnosticReport` به `LogSanitizer` (بخش‌های ۳.۳ و ۶) هنوز انجام نشده و کار مرحله ۳ است. هیچ‌کدام از این‌ها در `hamin-dev` یا در `hamin/v3-security-01` اعمال نشده است.

### ۹. یک نکته مرتبط از Lint (پیش از این مأموریت وجود داشت)

`lintPlaystoreDebug` روی `hamin/v3-security-01` یک خطای `NewApi` نشان می‌دهد: `AndroidVpnEngine.kt:275`، فراخوانی `NetworkCapabilities#getSubscriptionIds` که «version 12 of the U Extensions SDK» می‌خواهد و فقط با `SDK_INT >= S` محافظت شده است. این کد از `aadf7dce` (مبنا) است و **دقیقاً در همان ناحیه‌ای** است که تداخل ۳.۳ رخ می‌دهد؛ هنگام یکپارچه‌سازی، این محافظ را با `SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 12` (یا معادل) اصلاح کنید. SECURITY-01 این فایل را تغییر نداده است.
