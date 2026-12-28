# Roadmap — HAMIN VPN Aurora

✅ done+tested · 🟡 implemented, needs device test · 🔵 in progress · 🔴 not started / blocked

## Phase 1 — critical functional completion (branch `hamin/aurora-phase1`)
| Item | Status |
|---|---|
| APK ↔ source audit, baseline tag/branch | ✅ (AUDIT, tag `aurora-baseline-2026-12-28`) |
| Navigation (5 tabs) | 🟡 |
| Config manager / server list / manual selection | 🟡 |
| Real ping (TCP + real delay) | 🟡 |
| Active config on Home | 🟡 |
| Map origin/exit from real data only | 🟡 |
| Subscription manager | 🟡 |
| Import (clipboard/QR/gallery/file/URL + preview) | 🟡 |
| Backup & Restore (incl. PattNG zip) | 🟡 |
| About + Privacy | 🟡 |
| Rebranding + Aurora theme on inherited screens | 🟡 |
| Permanent signing in CI | 🟡 workflow ready; secrets to be added by owner; not run |
| First release-signed CI build + APK to owner | 🔴 waiting for secrets + a dispatched run |
| Device tests (TEST_REPORT.md checklist) | 🔴 pending device |

## Phase 2 — advanced features
Home completion, HAMIN Live Route, GPS spoof (manual / server / custom coordinates), advanced settings, engine
compatibility, diagnostics, theme completion (glass styling of inherited screens' layouts, not just colors),
full Persian/English localisation of inherited screens. Port of PattNG P86/P87 is being done by a separate agent on
its own branch (do not touch AndroidLibXrayLite / Xray pins here).

## Phase 3 — intelligence & optimisation
Smart server selection, automatic failover, stability analysis, HAMIN Network Lab (work exists on unmerged
`hamin/aether-lab`, P78-based — needs rebase onto P85), AI auto-setup (user's own API key), performance, security
review (Keystore-encrypted secrets from `work/sec-*`), HAMIN update channel, final production build.
