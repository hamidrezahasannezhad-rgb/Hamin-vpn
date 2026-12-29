# HAMIN VPN Aurora — release plan

## Current decision · 2026-12-29

One integrated **3.0.0** release replaces the proposed 2.5.1–2.8.0 sequence. Test modules separately and together. Deliver one verified release-signed arm64-v8a APK for the Galaxy A73. Internal builds are allowed. No scheduled publication.

- [Detailed feature scope and acceptance criteria (FA)](docs/hamin/HAMIN_AI_ROADMAP_FA.md)
- [HAMIN 3.0.0 implementation plan (FA)](docs/hamin/HAMIN_V3_IMPLEMENTATION_FA.md)

## Baseline and evidence

- 2.5.0 (4000768), P87 port, permanent signing, CI [52354429153](https://github.com/hamidrezahasannezhad-rgb/Hamin-vpn/actions/runs/52354429153). Owner reports 7–8 hours of use with several profiles on A73. See [test report](TEST_REPORT.md) for outstanding cases.
- Existing app includes five tabs, server selection, TCP and real-delay tests, import, subscriptions, backup/restore, About and Privacy. Preserve these features and existing profiles.
- UI work at c044d3fcb180bdbd56ab3854e90f22642bd98e01 passed four isolated location tests. Full Android build and device validation for this change are pending.
- The old hamin/aether-lab code is a candidate for selective integration. Its benchmarks have not been verified through a real tunnel.

## 3.0.0 scope · planned

- Finish Aurora and Live Route, readable navigation, Persian RTL and English LTR, consistent themes.
- Real Connect, Stability Score, Smart Failover, Connection Doctor and Live Traffic.
- Network Memory, Network Lab and one fully automatic HAMIN AI button. Local operation, measured rollback, optional privacy-preserving online analysis.
- IP Lock, Smart Routing and encrypted Secure Backup. Preserve existing security controls.

## Later reviews

Review both upstream projects independently roughly every two weeks. Ship only useful tested changes. Explore Iran Network Intelligence using local network history. Earlier backlog items (GPS simulation, engine compatibility, update channel, remaining localization and security review) remain tracked for separate review. Never use simulated location as a measured exit.
