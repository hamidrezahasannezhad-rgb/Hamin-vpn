extra = {
"hamin_about_version_section": ("Version", "نسخه"),
"hamin_about_version_name": ("Version name", "نام نسخه"),
"hamin_about_version_code": ("Version code", "کد نسخه"),
"hamin_about_build_number": ("Build", "شماره ساخت"),
"hamin_about_app_id": ("Application ID", "شناسه برنامه"),
"hamin_about_cores_section": ("Core versions", "نسخه هسته‌ها"),
"hamin_whats_new_title": ("What's new", "تازه‌ها"),
"hamin_licenses_title": ("Open-source licenses", "مجوزهای متن‌باز"),
"hamin_licenses_libraries": ("Android library licenses", "مجوز کتابخانه‌های اندروید"),
"hamin_whats_new_body": (
"2.5.1\n\n"
"• Connect best: tests the configs you see with real delay and connects to the best one by delay, recent success, failures, jitter and network memory; checks the connection and tries the next one if needed.\n"
"• Country by IP: configs with an IP address show their country from the offline GeoIP data already in the app (no extra requests).\n"
"• Encrypted backups: protect a backup with a password (AES-256-GCM). A forgotten password cannot be recovered.\n\n"
"Aurora Phase 1\n\n"
"• Five tabs: Home, Servers, Subscriptions, Tools, Settings.\n"
"• Servers: every config with name, country (when its name declares one), subscription, protocol, transport, security, ping, last test time and health; select, connect, edit, copy, share, QR, delete, favorites, multi-select, search, sort, filters, duplicate finder.\n"
"• Real tests: TCP ping and real delay through each config, for one, selected, shown or all configs; progress, cancel and counts. Tests run beside the active connection.\n"
"• Home shows the server that is really selected, and the exit IP/country measured through the tunnel after connecting.\n"
"• Map: origin only after an explicit IP check, exit only after the tunnel test; unknown stays unknown.\n"
"• Subscriptions: counts, update one/all, enable/disable, edit, delete, traffic and expiry when the provider sends them.\n"
"• Import sheet with a preview of valid, invalid and duplicate configs.\n"
"• Backup & Restore reachable from Settings, Tools and the import sheet.\n"
"• New About and Privacy pages.",
"۲.۵.۱\n\n"
"• اتصال به بهترین: کانفیگ‌های نمایش‌داده‌شده را با تأخیر واقعی تست می‌کند و بر اساس تأخیر، موفقیت اخیر، خطاها، نوسان و حافظهٔ شبکه به بهترین وصل می‌شود؛ اتصال را بررسی و در صورت نیاز مورد بعدی را امتحان می‌کند.\n"
"• کشور از روی IP: کانفیگ‌های دارای آدرس IP کشورشان را از دادهٔ GeoIP آفلاینِ موجود در برنامه نشان می‌دهند (بدون درخواست اضافه).\n"
"• پشتیبان رمزنگاری‌شده: از پشتیبان با رمز محافظت کنید (AES-256-GCM). رمز فراموش‌شده قابل بازیابی نیست.\n\n"
"مرحله اول Aurora\n\n"
"• پنج زبانه: خانه، سرورها، اشتراک‌ها، ابزارها، تنظیمات.\n"
"• سرورها: همه کانفیگ‌ها با نام، کشور (اگر در نام آمده باشد)، اشتراک، پروتکل، ترنسپورت، امنیت، پینگ، زمان آخرین تست و وضعیت؛ انتخاب، اتصال، ویرایش، کپی، اشتراک‌گذاری، QR، حذف، علاقه‌مندی، انتخاب چندتایی، جستجو، مرتب‌سازی، فیلتر و یافتن تکراری‌ها.\n"
"• تست واقعی: پینگ TCP و تأخیر واقعی از طریق هر کانفیگ برای یک، چند، نمایش‌داده‌شده‌ها یا همه؛ پیشرفت، لغو و شمارش. تست‌ها کنار اتصال فعال اجرا می‌شوند.\n"
"• صفحه خانه سرور واقعاً انتخاب‌شده و IP/کشور خروجی اندازه‌گیری‌شده از تونل را پس از اتصال نشان می‌دهد.\n"
"• نقشه: مبدأ فقط پس از بررسی IP با اجازه شما، خروجی فقط پس از تست تونل؛ نامشخص، نامشخص می‌ماند.\n"
"• اشتراک‌ها: شمارش، بروزرسانی تکی/همگانی، فعال/غیرفعال، ویرایش، حذف، حجم و انقضا در صورت ارسال توسط سرویس‌دهنده.\n"
"• منوی افزودن با پیش‌نمایش کانفیگ‌های معتبر، نامعتبر و تکراری.\n"
"• پشتیبان‌گیری و بازیابی از تنظیمات، ابزارها و منوی افزودن.\n"
"• صفحه‌های جدید درباره و حریم خصوصی."),
"hamin_privacy_body": (
"HAMIN VPN — privacy policy (Aurora edition)\n\n"
"What stays on your phone\n"
"Your configs, subscriptions, settings, favorites and test results are stored only in the app's private storage on this device. HAMIN has no account system, no analytics, no ads and no tracking SDK.\n\n"
"Requests the app makes\n"
"• Your VPN traffic goes to the servers in the configs you add; their operators can see it as with any VPN.\n"
"• Subscription updates download from the subscription URLs you add.\n"
"• Delay tests request the test URL set in Settings (default: a Google 204 page) through each config.\n"
"• After you connect, one request through the tunnel to the IP-info service set in Settings (default: api.ip.sb) reads the exit IP and country. \"Check my IP\" makes one direct request to the same service, only when you tap it and confirm, while HAMIN is not connected.\n"
"• Geo-file updates, WebDAV backup and the Psiphon/Tor/WARP engines contact their own servers only when you use them.\n\n"
"Location\n"
"HAMIN does not request your GPS location. Countries shown are approximate IP-based locations or names declared in configs, never your physical position.\n\n"
"Backups\n"
"A backup file contains your configs, subscription URLs and settings without encryption. Keep it private; anyone with the file can use your configs.\n\n"
"Permissions\n"
"Camera: only to scan QR codes. Notifications: connection status. App list: to choose apps for per-app proxy. Network and foreground-service permissions: to run the VPN.",
"HAMIN VPN — سیاست حریم خصوصی (نسخه Aurora)\n\n"
"آنچه روی گوشی شما می‌ماند\n"
"کانفیگ‌ها، اشتراک‌ها، تنظیمات، علاقه‌مندی‌ها و نتایج تست فقط در حافظه خصوصی برنامه روی همین دستگاه ذخیره می‌شوند. HAMIN حساب کاربری، ابزار آمارگیری، تبلیغات یا SDK ردیابی ندارد.\n\n"
"درخواست‌هایی که برنامه می‌فرستد\n"
"• ترافیک VPN شما به سرورهای کانفیگ‌هایی که اضافه می‌کنید می‌رود؛ مانند هر VPN دیگری، گرداننده آن سرورها می‌تواند آن را ببیند.\n"
"• بروزرسانی اشتراک از لینک‌های اشتراکی که خودتان وارد کرده‌اید دانلود می‌شود.\n"
"• تست تأخیر، آدرس تست تعیین‌شده در تنظیمات (پیش‌فرض: صفحه 204 گوگل) را از طریق هر کانفیگ درخواست می‌کند.\n"
"• پس از اتصال، یک درخواست از طریق تونل به سرویس اطلاعات IP تعیین‌شده در تنظیمات (پیش‌فرض: api.ip.sb) فرستاده می‌شود تا IP و کشور خروجی خوانده شود. «بررسی IP من» فقط با لمس و تأیید شما و زمانی که HAMIN متصل نیست، یک درخواست مستقیم به همان سرویس می‌فرستد.\n"
"• بروزرسانی فایل‌های Geo، پشتیبان WebDAV و موتورهای Psiphon/Tor/WARP فقط هنگام استفاده شما با سرورهای خودشان ارتباط می‌گیرند.\n\n"
"موقعیت مکانی\n"
"HAMIN به موقعیت GPS شما دسترسی نمی‌خواهد. کشورهای نمایش‌داده‌شده تقریبی و بر اساس IP یا نام کانفیگ هستند و هرگز موقعیت فیزیکی شما نیستند.\n\n"
"پشتیبان‌ها\n"
"فایل پشتیبان شامل کانفیگ‌ها، لینک‌های اشتراک و تنظیمات بدون رمزنگاری است. آن را خصوصی نگه دارید؛ هر کس فایل را داشته باشد می‌تواند از کانفیگ‌های شما استفاده کند.\n\n"
"دسترسی‌ها\n"
"دوربین: فقط برای اسکن کد QR. اعلان‌ها: وضعیت اتصال. فهرست برنامه‌ها: برای انتخاب برنامه‌ها در پروکسی جداگانه. دسترسی‌های شبکه و سرویس پیش‌زمینه: برای اجرای VPN."),
"hamin_yes": ("yes", "بله"),
"hamin_no": ("no", "خیر"),
"hamin_backup_not_a_backup": ("This file is not a HAMIN / v2rayNG-family backup (no known data files inside).", "این فایل پشتیبان HAMIN یا خانواده v2rayNG نیست (فایل داده شناخته‌شده‌ای ندارد)."),
"hamin_backup_safety_failed": ("Could not make a safety copy of the current data, so nothing was restored.", "نسخه ایمنی از داده‌های فعلی ساخته نشد؛ بنابراین چیزی بازیابی نشد."),
"hamin_backup_restore_failed": ("Restore failed. Your previous data was saved first: use \"Undo last restore\" if anything looks wrong.", "بازیابی ناموفق بود. داده‌های قبلی شما پیش از آن ذخیره شد؛ اگر مشکلی دیدید از «بازگردانی آخرین بازیابی» استفاده کنید."),
"hamin_backup_undo_title": ("Undo last restore", "بازگردانی آخرین بازیابی"),
"hamin_backup_undo_desc": ("Put back the data saved automatically before the last restore", "بازگرداندن داده‌هایی که پیش از آخرین بازیابی خودکار ذخیره شد"),
"hamin_backup_undo_confirm": ("Replace the current data with the copy saved before the last restore?", "داده‌های فعلی با نسخه ذخیره‌شده پیش از آخرین بازیابی جایگزین شود؟"),
"hamin_backup_note": ("A backup contains your configs, subscription URLs and settings. Protect it with a password to encrypt it (AES-256-GCM); without a password it is a plain zip that anyone with the file can read (the WebDAV password is left out). Before every restore HAMIN saves the current data so it can be undone. Restoring replaces the current data (it does not merge).", "پشتیبان شامل کانفیگ‌ها، لینک‌های اشتراک و تنظیمات است. با تعیین رمز، پشتیبان رمزنگاری می‌شود (AES-256-GCM)؛ بدون رمز یک فایل zip ساده است که هر کس فایل را داشته باشد می‌تواند آن را بخواند (رمز WebDAV در آن ذخیره نمی‌شود). HAMIN پیش از هر بازیابی، داده‌های فعلی را ذخیره می‌کند تا قابل بازگشت باشد. بازیابی، داده‌های فعلی را جایگزین می‌کند (ادغام نمی‌کند)."),
"hamin_backup_preview_title": ("Restore this backup?", "این پشتیبان بازیابی شود؟"),
"hamin_backup_preview_message": ("Configs: %1$d\nSubscription entries: %2$d\nSettings included: %3$s\nData files: %4$s\n\nThe current data will be saved first, then replaced.", "کانفیگ‌ها: %1$d\nاشتراک‌ها: %2$d\nتنظیمات: %3$s\nفایل‌های داده: %4$s\n\nداده‌های فعلی ابتدا ذخیره و سپس جایگزین می‌شوند."),
# Aurora design system: appearance settings
"hamin_settings_appearance": ("Appearance", "ظاهر"),
"hamin_theme_title": ("Color theme", "تم رنگی"),
"hamin_theme_aurora_dark": ("Aurora Dark", "Aurora تیره"),
"hamin_theme_amoled": ("Pure AMOLED", "AMOLED مشکی"),
"hamin_theme_crystal_light": ("Crystal Light", "Crystal روشن"),
"hamin_theme_system": ("Follow system", "پیروی از سیستم"),
"hamin_dashboard_title": ("Dashboard style", "سبک داشبورد"),
"hamin_dashboard_route": ("Live route", "مسیر زنده"),
"hamin_dashboard_minimal": ("Minimal", "ساده"),
"hamin_dashboard_desc": ("Changes only the home layout; the color theme stays separate.", "فقط چیدمان صفحهٔ خانه را تغییر می‌دهد؛ تم رنگی جداگانه است."),
# Aurora dashboard and live route
"hamin_state_error": ("Couldn't connect", "اتصال برقرار نشد"),
"hamin_state_error_hint": ("Tap to try again, or choose another server", "برای تلاش دوباره لمس کنید یا سرور دیگری انتخاب کنید"),
"hamin_tap_to_connect": ("Tap to connect", "برای اتصال لمس کنید"),
"hamin_destination": ("Destination", "مقصد"),
"hamin_live_route_title": ("HAMIN Live Route", "مسیر زنده HAMIN"),
"hamin_live_route_hint": ("No mobile network country. Check your IP to show where the route starts.", "کشور شبکهٔ موبایل در دسترس نیست. برای نمایش نقطهٔ شروع مسیر، IP خود را بررسی کنید."),
# HAMIN AI, Network Lab, Statistics (v3 integration)
"hamin_v3_back": ("Back", "بازگشت"),
"hamin_v3_no_data": ("No data yet", "هنوز داده‌ای نیست"),
"hamin_v3_needs_connection": ("Connect first: measurements run only on a live connection.", "ابتدا متصل شوید: اندازه‌گیری فقط روی اتصال واقعی انجام می‌شود."),
"hamin_v3_last_reading": ("Last reading %1$s", "آخرین اندازه‌گیری %1$s"),
"hamin_v3_ms": ("%1$d ms", "%1$d ms"),
"hamin_v3_kbps": ("%1$d kb/s", "%1$d kb/s"),
"hamin_v3_mbps": ("%1$s Mb/s", "%1$s Mb/s"),
"hamin_v3_cancel": ("Cancel", "انصراف"),
"hamin_v3_delete": ("Delete", "حذف"),
"hamin_v3_clear": ("Clear", "پاک کردن"),
"hamin_v3_evaluating": ("Evaluating", "در حال ارزیابی"),
"hamin_tools_smart": ("HAMIN smart tools", "ابزارهای هوشمند HAMIN"),
"hamin_tools_ai_desc": ("Automatic optimization, live status and decisions", "بهینه‌سازی خودکار، وضعیت زنده و تصمیم‌ها"),
"hamin_tools_lab_desc": ("One-variable tests on your real profiles", "آزمون تک‌متغیره روی پروفایل‌های واقعی"),
"hamin_tools_stats_desc": ("Session history and traffic charts", "تاریخچهٔ جلسه‌ها و نمودار ترافیک"),
"hamin_ai_title": ("HAMIN AI", "HAMIN AI"),
"hamin_ai_subtitle": ("Automatic optimization and failover", "بهینه‌سازی و جایگزینی خودکار"),
"hamin_ai_auto_title": ("Automatic mode", "حالت خودکار"),
"hamin_ai_auto_desc": ("Switches to another server when this one stops passing data, and tries one safe change at a time when it stays weak. Kill switch and app routing are never changed, and every switch can be undone.", "وقتی سرور فعلی داده عبور ندهد به سرور دیگری می‌رود و وقتی ضعیف بماند هر بار یک تغییر امن را امتحان می‌کند. کیل‌سوییچ و مسیریابی برنامه‌ها هرگز تغییر نمی‌کند و هر جابه‌جایی قابل بازگردانی است."),
"hamin_ai_live": ("Live status", "وضعیت زنده"),
"hamin_ai_health_healthy": ("Healthy", "سالم"),
"hamin_ai_health_weak": ("Weak", "ضعیف"),
"hamin_ai_health_no_data": ("Connected, no data", "متصل، بدون داده"),
"hamin_ai_health_disconnected": ("Disconnected", "قطع"),
"hamin_ai_flow_flowing": ("Data flowing", "داده در جریان است"),
"hamin_ai_flow_idle": ("Idle, no traffic", "بیکار، بدون ترافیک"),
"hamin_ai_flow_waiting": ("Waiting for a response", "در انتظار پاسخ"),
"hamin_ai_flow_no_response": ("Sending without response", "ارسال بدون پاسخ"),
"hamin_ai_latency": ("Real delay", "تأخیر واقعی"),
"hamin_ai_jitter": ("Jitter", "نوسان"),
"hamin_ai_throughput": ("Throughput", "توان عبور"),
"hamin_ai_stability": ("Stability", "پایداری"),
"hamin_ai_route": ("Current server", "سرور فعلی"),
"hamin_ai_best_route": ("Best known server on this network", "بهترین سرور شناخته‌شده در این شبکه"),
"hamin_ai_memory_count": ("Network memory: %1$d readings", "حافظهٔ شبکه: %1$d اندازه‌گیری"),
"hamin_ai_check_now": ("Check now", "بررسی اکنون"),
"hamin_ai_optimize_now": ("Optimize now", "بهینه‌سازی اکنون"),
"hamin_ai_optimizing": ("Optimizing…", "در حال بهینه‌سازی…"),
"hamin_ai_undo": ("Undo", "بازگردانی"),
"hamin_ai_decisions": ("Recent decisions", "تصمیم‌های اخیر"),
"hamin_ai_ev_failover_switch": ("Switched server: %1$s → %2$s", "جابه‌جایی سرور: %1$s ← %2$s"),
"hamin_ai_ev_failover_suggested": ("%1$s is failing; %2$s suggested (automatic mode is off)", "%1$s کار نمی‌کند؛ %2$s پیشنهاد شد (حالت خودکار خاموش است)"),
"hamin_ai_ev_failover_exhausted": ("No more automatic switches for now", "فعلاً جابه‌جایی خودکار دیگری انجام نمی‌شود"),
"hamin_ai_ev_no_response": ("Sending without response on %1$s", "ارسال بدون پاسخ روی %1$s"),
"hamin_ai_ev_ip_changed": ("Exit IP changed during the session", "IP خروجی در طول جلسه تغییر کرد"),
"hamin_ai_ev_kept": ("Kept: %1$s", "نگه داشته شد: %1$s"),
"hamin_ai_ev_rolled_back": ("Tried %1$s, restored (%2$s)", "%1$s امتحان شد و برگردانده شد (%2$s)"),
"hamin_ai_ev_guard": ("Blocked by the routing guard: %1$s", "مسدود توسط محافظ مسیریابی: %1$s"),
"hamin_ai_ev_no_baseline": ("Current connection could not be verified; nothing was changed", "اتصال فعلی تأیید نشد؛ چیزی تغییر نکرد"),
"hamin_ai_ev_undo": ("Undone: back to %1$s", "بازگردانی شد: برگشت به %1$s"),
"hamin_ai_reason_improved": ("clear improvement", "بهبود روشن"),
"hamin_ai_reason_no_gain": ("no measurable gain", "بهبود قابل اندازه‌گیری نداشت"),
"hamin_ai_reason_baseline": ("baseline not verified", "وضعیت پایه تأیید نشد"),
"hamin_ai_reason_failed": ("change failed", "تغییر ناموفق بود"),
"hamin_ai_reason_more_samples": ("more samples needed", "نمونهٔ بیشتری لازم است"),
"hamin_ai_reason_slower": ("slower real traffic", "ترافیک واقعی کندتر"),
"hamin_lab_title": ("Network Lab", "آزمایشگاه شبکه"),
"hamin_lab_subtitle": ("One change at a time on your real connection; each change is restored after it is measured.", "هر بار یک تغییر روی اتصال واقعی شما؛ هر تغییر پس از اندازه‌گیری برگردانده می‌شود."),
"hamin_lab_variable": ("What to test", "چه چیزی آزمایش شود"),
"hamin_lab_var_profile": ("Server", "سرور"),
"hamin_lab_var_dns": ("DNS", "DNS"),
"hamin_lab_var_mux": ("Mux", "Mux"),
"hamin_lab_var_ip": ("IP version", "نسخهٔ IP"),
"hamin_lab_run": ("Run", "اجرا"),
"hamin_lab_stop": ("Stop", "توقف"),
"hamin_lab_running": ("Running %1$d of %2$d", "در حال اجرا %1$d از %2$d"),
"hamin_lab_stopping": ("Stopping after the current test…", "توقف پس از آزمون فعلی…"),
"hamin_lab_results": ("Results", "نتایج"),
"hamin_lab_before_after": ("Before %1$s · After %2$s", "قبل %1$s · بعد %2$s"),
"hamin_lab_success": ("%1$d/%2$d ok", "%1$d/%2$d موفق"),
"hamin_lab_better": ("Better", "بهتر"),
"hamin_lab_not_better": ("Not better", "بهتر نبود"),
"hamin_lab_blocked": ("Blocked by guard", "مسدود توسط محافظ"),
"hamin_stats_title": ("Statistics", "آمار"),
"hamin_stats_subtitle": ("Real sessions recorded on this device", "جلسه‌های واقعی ثبت‌شده روی این دستگاه"),
"hamin_stats_sessions": ("Sessions", "جلسه‌ها"),
"hamin_stats_time": ("Connected time", "زمان اتصال"),
"hamin_stats_down": ("Downloaded", "دریافت"),
"hamin_stats_up": ("Uploaded", "ارسال"),
"hamin_stats_daily": ("Traffic, last 14 days", "ترافیک، ۱۴ روز اخیر"),
"hamin_stats_lengths": ("Session length, last 20", "طول جلسه، ۲۰ جلسهٔ اخیر"),
"hamin_stats_history": ("Connection history", "تاریخچهٔ اتصال"),
"hamin_stats_current": ("Current session", "جلسهٔ فعلی"),
"hamin_stats_end_stopped": ("Stopped", "متوقف شد"),
"hamin_stats_end_failover": ("Automatic switch", "جابه‌جایی خودکار"),
"hamin_stats_end_optimizer": ("Optimizer", "بهینه‌ساز"),
"hamin_stats_end_undo": ("Undo", "بازگردانی"),
"hamin_stats_end_unknown": ("Ended", "پایان یافت"),
"hamin_stats_clear": ("Clear history", "پاک کردن تاریخچه"),
"hamin_stats_clear_confirm": ("Delete all stored sessions and decisions from this device?", "همهٔ جلسه‌ها و تصمیم‌های ذخیره‌شده از این دستگاه حذف شود؟"),
"hamin_stats_up_down": ("↑ %1$s · ↓ %2$s", "↑ %1$s · ↓ %2$s"),
# V3 UI completion: connect best
"hamin_best_connect": ("Connect best", "اتصال به بهترین"),
"hamin_best_connect_shown": ("Connect best of shown (%1$d)", "اتصال به بهترینِ نمایش‌داده‌شده‌ها (%1$d)"),
"hamin_best_testing": ("Finding the best config · testing %1$d", "یافتن بهترین کانفیگ · تست %1$d مورد"),
"hamin_best_testing_hint": ("Real delay test, then a score from delay, recent success rate, failures, jitter and network memory.", "تست تأخیر واقعی، سپس امتیاز از تأخیر، نرخ موفقیت اخیر، خطاها، نوسان و حافظهٔ شبکه."),
"hamin_best_connecting": ("Connecting · attempt %1$d of %2$d", "در حال اتصال · تلاش %1$d از %2$d"),
"hamin_best_verifying": ("Checking the connection…", "بررسی اتصال…"),
"hamin_best_connected": ("Connected to the best config", "به بهترین کانفیگ وصل شد"),
"hamin_best_failed": ("Could not connect to a good config", "اتصال به کانفیگ مناسب ممکن نشد"),
"hamin_best_cancelled": ("Connect best stopped", "اتصال به بهترین متوقف شد"),
"hamin_best_err_empty": ("No configs in this view.", "کانفیگی در این نما نیست."),
"hamin_best_err_test": ("The real delay test did not finish. Try again or check the test settings.", "تست تأخیر واقعی کامل نشد. دوباره تلاش کنید یا تنظیمات تست را بررسی کنید."),
"hamin_best_err_none": ("No config passed the real delay test.", "هیچ کانفیگی از تست تأخیر واقعی عبور نکرد."),
"hamin_best_err_attempts": ("%1$d best configs failed to connect or carry data.", "%1$d کانفیگ برتر وصل نشدند یا داده عبور ندادند."),
# V3 UI completion: offline GeoIP country
"hamin_country_by_ip": ("%1$s (by IP)", "%1$s (از روی IP)"),
# V3 UI completion: encrypted backup
"hamin_backup_protect_title": ("Protect this backup", "محافظت از این پشتیبان"),
"hamin_backup_protect_message": ("Enter a password to encrypt the backup. A forgotten password cannot be recovered: the backup can then never be restored.", "برای رمزنگاری پشتیبان یک رمز وارد کنید. رمز فراموش‌شده قابل بازیابی نیست و پشتیبان دیگر بازیابی نخواهد شد."),
"hamin_backup_password": ("Password", "رمز"),
"hamin_backup_password_confirm": ("Repeat password", "تکرار رمز"),
"hamin_backup_password_mismatch": ("The passwords do not match.", "رمزها یکسان نیستند."),
"hamin_backup_strength_too_short": ("Too short: at least %1$d characters", "خیلی کوتاه: دست‌کم %1$d نویسه"),
"hamin_backup_strength_weak": ("Strength: weak", "قدرت: ضعیف"),
"hamin_backup_strength_fair": ("Strength: fair", "قدرت: متوسط"),
"hamin_backup_strength_strong": ("Strength: strong", "قدرت: قوی"),
"hamin_backup_encrypt": ("Encrypt", "رمزنگاری"),
"hamin_backup_no_password": ("No password", "بدون رمز"),
"hamin_backup_unlock_title": ("Encrypted backup", "پشتیبان رمزنگاری‌شده"),
"hamin_backup_unlock_message": ("This backup is encrypted. Enter its password to read it. Nothing is restored before you confirm.", "این پشتیبان رمزنگاری شده است. برای خواندن آن رمزش را وارد کنید. پیش از تأیید شما چیزی بازیابی نمی‌شود."),
"hamin_backup_unlock": ("Unlock", "باز کردن"),
"hamin_backup_wrong_password": ("Wrong password, or the file is damaged. Nothing was restored.", "رمز اشتباه است یا فایل آسیب دیده است. چیزی بازیابی نشد."),
"hamin_backup_encrypted_needs_phone": ("This backup is encrypted. Restore it from the phone screen (Backup & restore), where you can enter its password.", "این پشتیبان رمزنگاری شده است. آن را از صفحهٔ گوشی (پشتیبان‌گیری و بازیابی) بازیابی کنید تا بتوانید رمز را وارد کنید."),
# 2.5.1: map origin (docs/hamin/MAP_ORIGIN_ROOT_CAUSE.md)
"hamin_origin_conflict": ("The IP service and the offline data disagree about your country, so it is shown as unknown.", "سرویس IP و داده‌های آفلاین دربارهٔ کشور شما هم‌نظر نیستند، پس «نامشخص» نمایش داده می‌شود."),
"hamin_origin_from_network": ("Origin: from the mobile network this phone is on (read on the device).", "مبدأ: از شبکهٔ موبایلی که این گوشی به آن وصل است (روی خود دستگاه خوانده شده)."),
}
