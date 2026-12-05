# Dependency lock report (2026-12-05)

## Four hidden dependencies (upstream AAR build) -> pins
| Dependency | Upstream | Pinned | Verification |
|---|---|---|---|
| gomobile/gobind | `@latest` | golang.org/x/mobile v0.0.0-20261117202452-47699113848a (same as go.mod) | Go checksum DB (sum.golang.org) |
| `go mod tidy` before build | may change deps | removed; `-mod=readonly`, `go mod verify`, `git diff --exit-code go.mod go.sum` | build fails if anything changes |
| Geo data | `releases/latest` | FDeghy 202612012301 geoip.dat 4e8b4983…1064, geosite.dat 4335c29b…fa46; Loyalsoldier 202611260018 geoip-only-cn-private.dat 1fa57f75…3bdc | sha256 -c; these are byte-identical to the files in the released AAR |
| Go toolchain | newest 1.27.x | go1.27.4 (same version found inside released AAR) sha256 7226736c…4840; GOTOOLCHAIN=local | sha256 -c |

Patched Xray: go list must print `github.com/xtls/xray-core … => github.com/patterniha/xray-core v0.0.0-20261201165146-15494e07126f`, go.sum h1:suVuyO…KDs=.

## Other pins
Go (Psiphon/lyrebird) go1.26.11 sha256 9849f4e0…10ec · Rust 1.100.1 (was "stable") · JDK Temurin 21.0.13.1+2 sha256 bb8a93f9…222e · NDK 29.0.14206865 (AAR) / 30.0.16248370 (app) · Gradle wrapper 9.9.3 (sha in wrapper props, upstream) · Gradle deps: verification-metadata.xml after bootstrap.
Actions by SHA: checkout 3d3c42e5…, upload-artifact cf430e03…, download-artifact 90008…, setup-android be39fa83…, rust-toolchain df2a88e9…

## Known residual non-determinism
- Psiphon server list fetched at build (signed, content changes daily) — kept, hash recorded.
- Android SDK/NDK via sdkmanager (checked by Google's repo checksums; versions pinned).
- ubuntu-24.04 runner image updates over time.
- Byte-identical AAR vs upstream release not expected; proof is go list + go.sum + per-ABI libgojni.so hash match into the APK.

## Tests honesty
JVM unit tests do not load native libgojni.so. Real patched-core coverage: `go test` in AndroidLibXrayLite (patched core) + device test.
