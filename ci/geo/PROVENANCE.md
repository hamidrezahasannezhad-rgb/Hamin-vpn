# Geo data snapshot (2026-12-06)

These files are vendored so the build never downloads geo data. `ci/fetch-geo.sh`
copies them into `AndroidLibXrayLite/assets` only after each matches its sha256 in
`ci/geo.sha256`. No network fallback exists. To update, replace the files, update
`ci/geo.sha256` and this file in one reviewed commit.

Retrieved: 2026-12-06T23:51:41Z (UTC) over HTTPS from github.com release assets.
Verified three ways for each file: computed sha256 = GitHub release API `digest`
= the release's own `<file>.sha256sum` asset; byte size = API `size`.

| File | Source repo | Release tag (published) | Size (bytes) | SHA256 |
|---|---|---|---|---|
| geoip.dat | FDeghy/Iran-v2ray-rules | 202612061537 (2026-12-06T15:39Z) | 17234644 | 5866e1dc066dbab69c6c5310999e715921ea421e71c8ca71870a875ee2c6e1f1 |
| geosite.dat | FDeghy/Iran-v2ray-rules | 202612061537 (2026-12-06T15:39Z) | 13452867 | 20d0a3efd89ddf1c53521fc2df66ef9c994a761627d6babc47e2bc23e0b3f58d |
| geoip-only-cn-private.dat | Loyalsoldier/geoip | 202611260018 (2026-11-26T00:19Z) | 139710 | 1fa57f750a091a1d721c47ebd1292518da0cb2d7e7c2a422f5d240f98f833bdc |

Download URLs:
- https://github.com/FDeghy/Iran-v2ray-rules/releases/download/202612061537/geoip.dat
- https://github.com/FDeghy/Iran-v2ray-rules/releases/download/202612061537/geosite.dat
- https://github.com/Loyalsoldier/geoip/releases/download/202611260018/geoip-only-cn-private.dat

geoip-only-cn-private.dat is unchanged from the previous pin (same release, same hash).
geoip.dat and geosite.dat replace release 202612012301, which upstream deleted
(HTTP 404 on 2026-12-06, build run 47717678081).

## Licenses
- FDeghy/Iran-v2ray-rules: project GPL-3.0; upstream data keeps its own licenses
  (README "Sources"). geoip.dat is built with Loyalsoldier/geoip tooling from MaxMind
  GeoLite2 (CC BY-SA 4.0, MaxMind terms) and IP2Location LITE (CC BY-SA 4.0), plus
  CDN/service IP lists some of which are marked "All rights reserved" upstream.
  geosite.dat is built from v2fly/domain-list-community (MIT) and lists under MIT,
  GPL-3.0, AGPL-3.0, CC0, and some "All rights reserved".
- Loyalsoldier/geoip: CC-BY-SA-4.0; data from MaxMind GeoLite2.
- Attribution: "This product includes GeoLite2 data created by MaxMind, available
  from https://www.maxmind.com" and IP2Location LITE data from https://lite.ip2location.com.
- Same data sources the PattNG base already bundled; HAMIN repo is private and not distributed.

## Not used by the build
`AndroidLibXrayLite/gen_assets.sh` (submodule, unmodified) downloads `releases/latest`
geo data. No workflow or script calls it; do not run it.
The app's in-app "user assets" screen can update geo files at runtime when the user
asks; that is app behaviour, not part of the build, and is unchanged here.
