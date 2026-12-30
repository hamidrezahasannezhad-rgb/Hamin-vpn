# Map origin shown as "United Kingdom" for a user in Iran (2.5.0) — root cause and fix (2.5.1)

## Report
2.5.0 (release run 52354429153, `hamin/aurora-phase1` @ b5f727b6): a user in Iran saw the connection **origin**
as United Kingdom on the Home map.

## How 2.5.0 determined the origin (exact path, b5f727b6)
1. `ui/mobile/home/aurora/AuroraHomeScreen.kt` — the origin is empty until the user taps **Check my IP** and
   confirms the consent dialog; the button exists only while HAMIN is not connected (`!isRunning`).
2. On confirm: `SpeedtestManager.getDirectIPInfo()` (`handler/SpeedtestManager.kt`) sends one GET to the IP-info
   URL from Settings (`PREF_IP_API_URL`, default `AppConfig.IP_API_URL` = `https://api.ip.sb/geoip`) via
   `HttpUtil.getUrlContent(UrlContentRequest(url, timeout = 5000, httpPort = 0))`.
3. `parseIpInfo` takes the first non-blank of `country_code` / `country` / `countryCode` / `location.country_code`.
4. `normalizeCountry()` lower-cases a 2-letter code (`uk`→`gb`) or maps an English/Persian country name.
5. That code is stored in `originCode` (rememberSaveable) and drawn as the origin dot and label
   (`CountryResolver.displayName`). Exit = the tunnel test's country, only while connected.

What it was **not**: there are no default coordinates, no timezone/locale/SIM fallback, no cached value from a
previous connection, and `geoip.dat` was not used for the origin in 2.5.0. HAMIN's own VPN excludes HAMIN's package
(`CoreVpnService.configurePerAppProxy`: `addDisallowedApplication(self)` in every mode), so the check did not go
through HAMIN's tunnel. So "UK" can only have come from the IP-info service's answer.

## Root cause
The origin was the third-party service's `country` for whatever address reached it, **taken as fact with no
cross-check**. That answer is wrong for the user's location whenever:
- **another VPN carried the request** — 2.5.0 detected this (`isAnyVpnActive`) but only appended a warning to the
  dialog and still used the answer, i.e. it displayed that VPN's exit country (a UK exit is common) as "origin";
- **an HTTP proxy was in the path** — with `httpPort = 0` the OkHttp client was built without `.proxy(...)`, so it
  used the system default `ProxySelector`, which honours the Wi-Fi proxy setting and a proxy supplied by another
  VPN app (`VpnService.Builder.setHttpProxy`); the request was not actually "direct";
- **the provider's IP-geolocation places the user's ISP range elsewhere** — mobile CGNAT and leased/foreign-
  registered blocks are sometimes geolocated to the registrant's country.
The exact one of the three in the user's case cannot be determined from the code (their IP, VPN apps and proxy
settings are not known); all three end in the same defect: an unverified external country shown as the user's own.

Reproduced in `OriginCountryTest.reproduces250Bug_serviceSaysUkForIranianAddress` (2.5.0 logic gives `gb`).

## Fix (2.5.1) — `hamin/geo/OriginCountry.kt`
Order of sources for the origin:
1. **Mobile network country**: `TelephonyManager.getNetworkCountryIso()` (the registered cell network's MCC). On the
   device, no request, no permission, unaffected by any VPN or proxy. For a phone on MCI in Iran this is `ir`.
   Shown with the note "Origin: from the mobile network this phone is on". Re-read when the screen resumes.
2. Only when there is no mobile network country (Wi-Fi-only device, airplane mode, no SIM): the optional,
   consented **Check my IP**, now:
   - **refused while any VPN is active** (HAMIN's or another app's), checked when the dialog opens and again when
     sending; the dialog and the card say why; no request is sent;
   - sent with **`Proxy.NO_PROXY`** (`UrlContentRequest.noProxy`), so no system/Wi-Fi/VPN proxy is used;
   - the country is taken from the **offline lookup of the returned IP in the bundled geoip.dat**
     (FDeghy/Iran-v2ray-rules, MaxMind GeoLite2 + IP2Location LITE, with curated Iranian ranges;
     `HaminGeoIp.countryOf`, no network); the service's country is used only when the offline data has no entry;
   - **offline and service disagree → no country** ("Unknown" + note "The IP service and the offline data disagree
     about your country"), never the service's value.
3. Nothing certain → "Unknown". A wrong country is never shown.

Third parties: the mobile-network source contacts no one. The IP check still contacts the configured IP-info
service once, only on explicit consent, only without VPN, as before.

## Tests (JVM)
`app/src/test/java/com/v2ray/ang/hamin/OriginCountryTest.kt`: 2.5.0 reproduction, VPN refusal, agree/disagree,
offline-only, service-only, failure, ISO normalisation, mobile-network precedence, and the vendored geoip.dat
placing 2.176.0.1 (AS12880) in Iran while a service "gb" answer yields a conflict.

## Device checks (Samsung A73, Android 16, MCI SIM)
1. Mobile data on, HAMIN disconnected: origin = Iran with the "mobile network" note, without pressing anything.
2. Connected to a UK/DE server: origin stays Iran, exit = server country.
3. Wi-Fi only (SIM removed or airplane + Wi-Fi): origin Unknown; Check my IP with no VPN → Iran (offline lookup).
4. Another VPN app on: Check my IP is refused with the explanation; origin is not changed.
5. Wi-Fi with a manual HTTP proxy: Check my IP ignores the proxy.
