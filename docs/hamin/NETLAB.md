# HAMIN NetLab — engine-agnostic benchmark, optimizer and IP manager

Status: pure-Kotlin cores for HAMIN Aether Lab spec Priority 2 (benchmark + Smart Performance
Optimizer) and Priority 3 (Smart IP Manager, service compatibility, IP reputation). Unit-tested on
the JVM. **No UI, no Android wiring, no engine wiring yet.**

**Capability status: `IMPLEMENTED_UNVERIFIED`.** Nothing here has run through a real tunnel or on
a device. No performance figure is claimed anywhere; every number in tests and in this document is
fixture input. The default benchmark endpoints, Cloudflare `speed.cloudflare.com/__down` and
`/__up`, are **undocumented and not an official public API** (`EndpointStatus.UNDOCUMENTED_NOT_OFFICIAL_PUBLIC_API`);
the base URL must stay configurable. Each `BenchmarkRunResult` carries the source's
`VerificationStatus` in its notes.

Package: `com.v2ray.ang.hamin.netlab` (`core`, `benchmark`, `optimizer`, `ipmanager`).
Tests: `V2rayNG/app/src/test/java/com/v2ray/ang/hamin/netlab/`.
No new dependencies, no Gradle changes, nothing Aether-specific.

## 1. Architecture

```
            ProfileRef(engine, profileId, configVersion)      <- any engine: aether, xray, ...
                     |
   ConnectionUnderTest ─────────────┐
                                    v
 MeasurementSource (interface) ── BenchmarkEngine ──> BenchmarkRunResult ──> BenchmarkSeries
   ├ HttpProxyMeasurementSource      (budgets, consent,       (per run)        (N runs, medians,
   │  (JVM, via engine's local       foreground-only,                          repeatability)
   │   SOCKS inbound;                cancellation,                                  |
   │   IMPLEMENTED_UNVERIFIED)       deadline watchdog)                             v
   └ test fakes                                        SmartPerformanceOptimizer ── Ranking + explanation
                                                       HistoryComparator ───────── trend per metric

 EgressObservation ──> StaticEgressVerifier ("Static IP" label)
                   ──> IpChangeDetector (IpChangeEvent -> notification)
                   ──> DnsLeakChecker (+ ResolverObservation, TunnelExpectation, UnderlyingNetwork)
 FallbackController (user selection is never silently replaced)
 ServiceProbe (interface) ──> ServiceCompatibilityChecker ──> ServiceCompatibilityResult
 IPReputationProvider (interface; only NoReputationProvider shipped) ──> ReputationAggregator
 NetLabPrivacyManifest: every external endpoint, purpose, data sent
```

Engines plug in by (a) describing a profile as `ProfileRef` and (b) exposing a local SOCKS inbound
that `HttpProxyMeasurementSource` / a future `ServiceProbe` implementation sends traffic through.

## 2. Benchmark (BenchmarkEngine)

Phases: establish → idle RTT probes → download (+ loaded RTT) → upload (+ loaded RTT).

Recorded per run (`BenchmarkRunResult`): download / upload sustained Mbps (+p10/p90, interval CV,
consistency flag), idle latency (median/p90/min), loaded latency during download and during upload,
jitter, probe loss (+ loss kind), connection establishment time, failure rate, timestamp, network
type, device info, engine + config version (in `ProfileRef`), test duration, bytes consumed,
budget-overrun flag, notes.

**Unavailable metrics.** Every metric is `Metric.Available(value)` or
`Metric.Unavailable(reason, detail)` with reason `NOT_SUPPORTED_BY_SOURCE`, `INSUFFICIENT_SAMPLES`,
`ALL_ATTEMPTS_FAILED`, `BUDGET_EXHAUSTED`, `NOT_ATTEMPTED`, `PLATFORM_UNKNOWN`. Nothing is defaulted
to 0. Aggregation across runs skips unavailable runs for that metric.

### Formulas
- Interval rate: `r_i = 8·(B_i − B_{i−1}) / (t_i − t_{i−1})` bit/s → Mbps (10^6 bit/s), using only
  intervals that **start at or after the warm-up** (`warmupMillis`, default 2 s, TCP slow start).
- Sustained throughput = **median** of post-warm-up interval rates; needs ≥ 8 intervals.
- Percentiles: linear interpolation between closest ranks (Hyndman–Fan type 7).
- Latency stats: median, p90, min of successful probes; needs ≥ 5 samples.
- **Jitter** = mean absolute difference of consecutive successful idle RTTs,
  `J = Σ|R_i − R_{i−1}| / (n−1)`. This is the unsmoothed form of the RFC 3550 §6.4.1 estimator;
  `Stats.rfc3550Jitter` (J += (|D|−J)/16) is provided for comparison but not used for ranking.
- Probe loss = lost / sent over idle + loaded probes; needs ≥ 10 probes. With HTTP/TCP probes this
  is **application-probe loss**, not raw packet loss, and is labelled so.
- Failure rate = failed operations / attempted operations (establish, idle probes, transfers).
- Run consistency: interval CV ≤ 0.25 → `consistent`.
- Repeatability (series): CV across runs of sustained down (and up), max of the two;
  ≥ 3 runs and CV ≤ 0.15 → `REPEATABLE`, else `NOT_REPEATABLE`, < 3 runs → `INSUFFICIENT_RUNS`.

### Budgets and consent
| Setting | Default |
|---|---|
| per-direction time cap | 10 s |
| download / upload byte cap | 100 MB / 40 MB |
| total byte cap / time cap per run | 150 MB / 45 s |
| consent threshold (planned bytes) | 50 MB |
| hard ceilings (consent cannot lift) | 1 GB, 120 s |

- Runs are refused unless `RunContext.userInitiated && appInForeground` (no background or scheduled tests).
- Planned bytes above the threshold require `userConsentedToDataUse`.
- Each phase gets `min(phase cap, remaining budget)`; a phase that cannot fit warm-up + minimum
  intervals is skipped as `BUDGET_EXHAUSTED`. Idle probes get `min(probeTimeoutMs, time left)`.
  A source that moves more than allowed is counted honestly and flagged `budgetOverrun`.

### Stopping, timeouts and resources
- `BenchmarkEngine.run(source, ctx, env, cancellation)` is blocking. It checks the
  `NetLabCancellation` before every probe and phase and forwards a cancel to
  `MeasurementSource.cancel()`. A wall-clock watchdog fires at `maxTotalMillis + deadlineGraceMillis`
  (default 2 s) and cancels a source that ignores its own timeouts. A stopped run has status
  `RunStatus.CANCELLED` and a note saying why (caller or overall deadline); do not feed it into a
  `BenchmarkSeries` as a normal run. The source is closed in a `finally` block.
- `runCancellable(...)` (suspend): cancelling the coroutine cancels the run (token + socket close +
  thread interrupt).
- `HttpProxyMeasurementSource` uses a minimal HTTP/1.1 client on a raw `Socket` (SOCKS proxy with
  an unresolved target, so DNS is resolved by the proxy) so that it owns the socket:
  one wall-clock deadline per call that covers the **whole** call (review fix 3b, below),
  `cancel()` closes every open call's sockets (blocking connect/handshake/reads/writes abort) and
  loops check the cancel flag per chunk, `Connection: close` on every request, socket closed in
  `finally` on success / HTTP error / timeout / exception / cancel, and downloads never read past
  `maxBytes`. HttpURLConnection was dropped because, on the JDK, `disconnect()` from another
  thread did not abort a read blocked in the response body (caught by the cancel test).
  Limits: HTTP/1.1 only, no redirects, a chunked body is counted as raw bytes on the wire;
  a successful HTTPS exchange (TLS + hostname verification) is not exercised by any test (only
  stalled TLS handshakes are, see below).
- **Per-call deadline coverage (review fix 3b).** Before fix 3b the watchdog was scheduled only
  after `connect()` returned, but `connect()` includes the SOCKS/TCP connect and the TLS handshake,
  so those stages were bounded only by per-operation timeouts (connect timeout, then a read timeout
  that restarts on every byte): a server trickling handshake bytes could hold a call for as long as
  it liked, and SOCKS delay + a silent TLS server took connect time + a full read timeout. Now each
  call (`exchange`) computes one absolute deadline, registers a `Call` with the source, and arms its
  watchdog **before any blocking operation**. The raw `Socket` is published on the `Call` as soon as
  it is created (before `connect`), and the `SSLSocket` as soon as it is created (before the
  handshake). The watchdog and `cancel()` close the raw socket first (unblocks SOCKS/TCP connect,
  TLS handshake, request write, response headers, body, upload, download), then the `SSLSocket`.
  Connect timeout and read timeout are set to the time **left** until the deadline. A deadline
  abort is reported as a timeout (`SocketTimeoutException` -> `ProbeOutcome.Failed(timedOut=true)`;
  a time-capped transfer ends without an error, as before). TLS is unchanged: platform default
  trust (`SSLSocketFactory.getDefault()`), SNI from the host name, endpoint identification
  `HTTPS`, plus `HttpsURLConnection` default hostname verification. No `SSLSocketFactory` injection
  was added (the stalled-handshake tests never reach certificate checks, so none was needed).
  Covered by `HttpProxyDeadlineTest` (in-JVM fakes, 127.0.0.1 only): silent TLS handshake,
  trickling TLS handshake (record header for 12 KiB, then 1 byte / 100 ms), cancel during that
  handshake, stalled SOCKS greeting (deadline and cancel), SOCKS reply after 500 ms + silent TLS
  under one 800 ms deadline, trickling response headers (deadline and cancel), and a transfer stuck
  in the TLS handshake. Measured on the JDK (see the test log): every deadline case returned within
  0-11 ms after its deadline and every cancel within 0-2 ms; server/proxy saw each socket closed.
  Timeout and cancellation mid-body stay covered by `HttpProxyMeasurementSourceTest`.

## 3. Smart Performance Optimizer

### Maximum Speed
Key = sustained down + up (Mbps). If any candidate lacks upload, everyone is compared on download
only (common basis; stated in the explanation). Guards: failure rate > 25 % or `NOT_REPEATABLE`
→ demoted below stable candidates; candidates within 5 % of a group leader are ordered by lower
run-to-run CV, then lower failure rate. Ignores latency by design.

### Balanced
`score = Σ w_i·s_i / Σ w_i` over **available** metrics (weights renormalised). Coverage `= Σ w_i`
available; coverage < 0.5 or no download → not scored. Confidence = coverage × min(1, runs/3),
capped at 0.6 if not repeatable: ≥ 0.8 HIGH, ≥ 0.5 MEDIUM, else LOW.

| Metric | Weight | Sub-score s ∈ [0,1] (absolute scale) |
|---|---|---|
| download | 0.20 | log10(1+x)/log10(501), clamp |
| upload | 0.10 | log10(1+x)/log10(101), clamp |
| idle latency | 0.15 | (300 − x)/(300 − 20) |
| loaded latency (bufferbloat) | **0.25** | (500 − x)/(500 − 50) |
| jitter | 0.10 | (50 − x)/(50 − 1) |
| probe loss | 0.10 | (0.05 − x)/0.05 |
| reliability | 0.05 | 1 − failure rate |
| consistency | 0.05 | 1 − CV/0.5 (needs ≥ 2 runs) |

Absolute scales (not relative to the candidate set) make scores comparable across days, which the
`HistoryComparator` relies on. Loaded latency carries the largest weight so the highest-download
config does not win by default.

**Reference fixture** (figures the user reported from one speed test run outside NetLab — MCI 5G,
Samsung A73, PattNG Aether: 666.33 Mbps down, idle 20 ms, loaded 472 ms, jitter 2 ms; upload in the
fixture is an assumed value. NetLab did not measure these and claims nothing from them). Loaded-latency
sub-score = (500−472)/450 ≈ 0.06. Against a 150 Mbps config with 60 ms loaded latency the scores
are ≈ 0.74 vs ≈ 0.93, so Balanced picks the slower, responsive config; Maximum Speed still picks
the 666 Mbps one. This is a test fixture, not a target.

The explanation names the winner, its measured values, the runner-up, the two metrics that most
helped and hurt (weighted sub-score difference), and any unavailable metrics.

### History
`HistoryComparator.compare(previous, current)` (same engine+profile): per metric relative change,
`WITHIN_NOISE` if |Δ| ≤ max(10 %, 2 × run CV), else `IMPROVED`/`REGRESSED` by metric direction;
unavailable on either side → `NOT_COMPARABLE`. Config-version changes are flagged.

## 4. Smart IP Manager

- **EgressObservation**: IP, family (v4/v6), echo source, timestamp, connection session id,
  optional ASN/region attribution (dropped unless ≥ MEDIUM confidence).
- **Static IP label**: only when the last N (default 3) **distinct reconnect sessions** all report
  the same egress for that family. Many observations inside one session do not count. A fixed
  server endpoint is not evidence of a fixed egress (CDN/WARP pools, carrier NAT).
  **Aggregation (review fix 3a):** (1) keep observations of the exact (engine, profileId) and
  family; (2) sort by `observedAtEpochMillis`, ties broken by ip, source, session id; (3) each
  `connectionSessionId` is represented by its **latest** observation (its settled egress);
  (4) order sessions by their representative (time, then session id) and take the last N;
  (5) the verdict is computed **only from those N representatives**: all equal -> `STATIC_VERIFIED`,
  any difference -> `CHANGING`, fewer than N sessions -> `INSUFFICIENT_OBSERVATIONS`.
  Before fix 3a step 5 used every observation of the selected sessions, so an egress that moved
  while a tunnel was settling and then stayed put was wrongly called `CHANGING`. Earlier
  observations inside a session are now diagnostics only (`EgressVerdict.intraSessionChanges`,
  also appended to the explanation) and never decide the verdict. `EgressVerdict.windowSessions`
  lists the window oldest -> newest. Verdict and window order are identical under every
  permutation / seeded shuffle of the input (tested).
- **IP change**: `IpChangeDetector` emits `IpChangeEvent` (old/new, family, sources, whether it
  happened across a reconnect, ready-made message) per (engine, profile, family); out-of-order
  observations are ignored.
- **Fallback**: `FallbackController` keeps `userSelected` separate from `active`. Default
  `ASK_USER` only suggests after K consecutive failures; `AUTO_TEMPORARY_WITH_NOTICE` (explicit
  opt-in) switches `active` with a notice event and reverts when the selection is healthy. Only
  `userSelects()` changes the user's choice.
- **DNS consistency / leak** (`DnsLeakChecker`): resolver seen by a whoami echo through the tunnel is
  compared with the tunnel's expected resolver IPs/ASNs and the underlying ISP resolvers/ASN;
  egress is compared with the direct (non-tunnel) public IP, and IPv6 egress when the tunnel does
  not route IPv6. Only egress observations whose **engine AND profileId** equal the expectation's
  profile are used; others are ignored (finding `EGRESS_OTHER_PROFILE_IGNORED`, never evidence).
  Verdicts, by precedence: `LEAK_DETECTED` > `SUSPICIOUS` > `UNKNOWN` (no resolver echo answered)
  > `INCOMPLETE` (DNS answered and looked clean, but no valid matching egress observation, finding
  `NO_EGRESS_DATA`; the UI must not show this as "no leak" and should offer to re-run the egress
  check) > `NO_LEAK_DETECTED` (both halves had data and nothing pointed at a leak — absence of
  evidence, not proof). `INCOMPLETE` was chosen over reusing `UNKNOWN` so the two different
  remedies (DNS path unobservable vs. egress check missing) stay distinguishable.

### Service compatibility
Separate per family (IPv4, IPv6): DNS, TLS, HTTP (`PASS/FAIL/TIMEOUT/BLOCKED_SUSPECTED/NOT_TESTED/UNKNOWN`)
and service response (`RESPONDED_AS_EXPECTED, ACCESS_DENIED_SIGNAL, RESTRICTION_SIGNAL (451 or
off-site redirect), RATE_LIMITED, SERVER_ERROR, UNEXPECTED_STATUS, NO_RESPONSE, UNKNOWN`).
`accountEligibility` is always `UNKNOWN`: an HTTP 200 shows the front end answered; it never means
the account may use the service. Reset / invalid certificate → `BLOCKED_SUSPECTED` (pattern, not proof).

Presets (hostnames checked against Google's docs, Dec 2026 — aistudio.google.com/api-reference,
aistudio.google.com/docs/api-key):
- Gemini — `gemini.google.com`
- Google AI Studio — `aistudio.google.com`
- Gemini API — `generativelanguage.googleapis.com` (anonymous GET normally returns 4xx; counted as "responded")

User-defined targets: hostname validated, HTTPS (port 443 default), no credentials.

### IP reputation
`IPReputationProvider` interface; results carry source, timestamp, verdict, provider score,
confidence and limitations. Only `NoReputationProvider` ships (contacts nothing, returns UNKNOWN).
`ReputationAggregator` returns UNKNOWN/LOW when providers disagree. API keys, if ever used, come
from the user's vault at runtime — never hardcoded.

Candidate providers (terms must be re-checked before integration; none integrated):
| Provider | Access | Notes on terms |
|---|---|---|
| AbuseIPDB | free tier with user's own API key | ToS limits automated bulk use; attribution expected; user key required |
| IPinfo (privacy detection) | user's API key; VPN/proxy flags on paid plans | commercial terms; free tier excludes privacy flags |
| ip-api.com | free non-commercial, HTTP only | free tier forbids commercial use; no HTTPS on free tier → not acceptable for a shipped app |
| Spamhaus DNSBL (ZEN) | DNS queries | free only for low-volume non-commercial use; public resolvers are blocked |
| Cloudflare Radar / ASN data | API token | aggregate data, not a per-IP verdict |
| MaxMind GeoLite2 ASN | local DB, account + licence key | EULA requires attribution and update within 30 days |

## 5. Privacy — external endpoints (mirrors `NetLabPrivacyManifest`)

All requests go through the tunnel being tested, without cookies, credentials or device ids.

| Diagnostic | Host | Sent |
|---|---|---|
| benchmark (default, configurable) | speed.cloudflare.com (`/__down`, `/__up`) | egress IP, byte counts, upload filler bytes |
| egress IP (default, configurable) | api.ipify.org, api6.ipify.org | plain GET; host sees egress IP |
| DNS leak | o-o.myaddr.l.google.com (TXT), whoami.akamai.net (A) | one DNS query each |
| service compatibility | gemini.google.com, aistudio.google.com, generativelanguage.googleapis.com (+ user targets) | anonymous TLS + GET |
| IP reputation | none shipped | user-enabled provider would receive only the egress IP |

Benchmarks never run in the background. Device info and network type stay on the device.

## 6. Limitations / not verified
- No Android wiring: no `EnvironmentProvider` (ConnectivityManager / Build) implementation, no
  `ServiceProbe`/egress-echo/whoami implementation, no UI, no persistence of results.
- `HttpProxyMeasurementSource` is `IMPLEMENTED_UNVERIFIED`: tested only against an in-JVM fake
  HTTP server and an in-JVM SOCKS5 relay (which confirms the target name is sent unresolved on
  the JVM); never against a live tunnel, a real engine SOCKS inbound, a completed HTTPS exchange, or on Android. Its RTT
  is HTTP-over-SOCKS RTT (includes proxy/TCP/HTTP overhead); the Cloudflare speed endpoints are
  undocumented and not an official public API. Whether `Socket(Proxy SOCKS)` + `close()`-aborts
  behave the same on Android as on the JDK is not verified; in particular, that closing the raw
  socket aborts a blocked SOCKS negotiation and a blocked `SSLSocket.startHandshake()` on Android's
  socket/Conscrypt TLS stack is verified only on the JDK (`HttpProxyDeadlineTest`).
- Not deterministically tested: a stalled raw TCP `connect()` to an unreachable host (SYN never
  answered) - it cannot be reproduced in-JVM without external network or root; the SOCKS-stage
  tests cover a stalled connect through the proxy, which is how the source connects in production.
  Closing the `SSLSocket` after the raw socket is belt-and-braces and is not separately tested
  (closing the raw socket is what unblocks the handshake).
- Built with kotlinc 17-target outside Gradle; the Android Gradle build and lint were not run.
- Weights and scales are engineering judgement; they need tuning on real measurements.
- Loss with application probes is not packet loss.
- DNS leak logic depends on accurate ISP resolver/ASN and direct-IP inputs.
