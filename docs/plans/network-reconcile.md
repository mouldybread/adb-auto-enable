# Plan: handle network and interface changes after boot

Status: draft, discussion only. No app code changes in this PR.

## Problem

The app resolves addresses and ports at a point in time (boot run, web UI status call) but nothing reacts to changes afterwards.

- The manifest registers only BOOT_COMPLETED and LOCKED_BOOT_COMPLETED. There is no connectivity listener, and no code in the files reviewed registers a NetworkCallback.
- `AdbConfigService.onStartCommand` re-asserts `adb_wifi_enabled` on every start, but nothing starts the service when the network changes.
- After a Wi-Fi drop, IP change, adbd restart, or Android turning wireless debugging off, `last_port` can be stale. `CurrentPortResolver` only probes the target port and the last known port, so the UI reports -1 / "not responding".
- The boot run gives up on Wi-Fi after 60s and makes 3 attempts about 10s apart. If it ends in FAILED, nothing retries it except a manual "Run Test Now".
- #29 (last comment) asks for a "Find port" button after a short outage left the UI showing an old port. A button is a stop gap. The app should notice and recover by itself.

What already exists and must not regress: #7 (stale IP), #5 (VPN/Tailscale), #8 (loopback then device IP), #10 (full-range scan), #21 (VPN address chosen as device IP, fixed in #28), #32 (stale mDNS adverts), #60 (scan fallback when port switching is off).

## Goals

1. After boot, recover automatically from: Wi-Fi/Ethernet loss and return, IP changes, VPN up/down, wireless debugging switched off, adbd restart or port change.
2. Treat every interface (including VPN) as an event source.
3. Keep the idle cost near zero.

## Non-goals

- No change to how the app starts. BootReceiver and the boot run stay as they are.
- No change to which addresses are candidates for ADB, except VPN addresses as a last-priority fallback (CP2).
- Roaming between access points on the same network is not handled specially.

## Design summary

Add a second path, the reconcile, alongside the boot run. It runs only after the boot run has finished. It is triggered by (a) a ConnectivityManager network callback covering Wi-Fi, Ethernet and VPN, (b) a ContentObserver on `Settings.Global.adb_wifi_enabled`, (c) a slow periodic probe, and (d) every service start. It starts with one cheap TCP probe of the known port and escalates (re-assert settings, rediscover, switch port) only when the probe fails.

Two jobs that are fused today are separated:

- Event sources: any network, including VPN.
- Candidate hosts for ADB: physical LAN first (unchanged, protects #21), VPN addresses last.

## Checkpoints

Each checkpoint is its own sub branch off `feat/network-reconcile` and its own PR into it. Names use dashes because Git cannot hold both `feat/network-reconcile` and `feat/network-reconcile/x`.

### CP0: characterize device behaviour (no code)

Branch: `feat/network-reconcile-cp0-characterize`

The design rests on assumptions about adbd that are not documented. Establish them first.

- Write a test matrix and log what changes (port, adb_wifi_enabled, mDNS advert, which callbacks fire): Wi-Fi off/on, router reboot, DHCP lease change, VPN up/down, wireless debugging toggled, adbd restarted, device on Ethernet and Wi-Fi.
- Record whether `tcpip 5555` survives a Wi-Fi bounce.
- Record whether Android 14 to 17 behaviour differs (ADB Wi-Fi 2.0 untrusted-network behaviour).
- Output: `docs/plans/network-reconcile-findings.md`. Later checkpoints are adjusted to the findings.

### CP1: pure Java reconcile core

Branch: `feat/network-reconcile-cp1-core`

Follow the existing pattern (RequestGuard, CurrentPortResolver, AttemptRecovery): no Android classes, injected clock and probe, unit tested.

- `ReconcilePolicy`: decides the next step from probe results (nothing to do, re-assert settings, rediscover, switch).
- Debouncer: collapse bursts of triggers into one run.
- Backoff schedule for retries (initial proposal: +2s, +5s, +15s, +30s, then stop until the next trigger).
- Generation counter: a newer trigger cancels an in-flight reconcile.
- Address-set diff: only react when the set of local addresses actually changes (filters IPv6 privacy rotation noise).

### CP2: address model and VPN handling

Branch: `feat/network-reconcile-cp2-addresses`

- New `NetworkUtils.getAllLocalAddresses()` including VPN networks, classified by transport. `getPhysicalAddresses()` and `getAdbCandidateHosts()` keep their current behaviour so #21 does not regress.
- Candidate order: loopback, physical LAN addresses, then VPN addresses as a last fallback.
- `WebServer.allowedHostnames()` uses all local addresses so the UI is reachable via a Tailscale or ZeroTier IP. This only widens the exact-match Host allowlist. Access code and Origin checks are unchanged.
- Regression tests for #21: with a VPN active, the selected device IP and the first ADB candidate stay the LAN address.

### CP3: triggers

Branch: `feat/network-reconcile-cp3-triggers`

- `registerNetworkCallback` with a request covering Wi-Fi, Ethernet and VPN transports. Handle onAvailable, onLost and onLinkPropertiesChanged. Initial callbacks on registration are ignored while the boot run is active.
- `ContentObserver` on `Settings.Global.adb_wifi_enabled` (reading needs no permission).
- Periodic probe every few minutes: one TCP connect to loopback on the known port. mDNS and the port scan run only if it fails.
- Registered in `AdbConfigService` and re-registered on every service start, so OEM freezers or process death are covered by the next start.
- Unregister in onDestroy.

### CP4: reconcile executor

Branch: `feat/network-reconcile-cp4-executor`

- Serialize with the boot run and manual switches through `PortConfigGuard`. While the boot run is active, triggers are dropped or deferred.
- Sequence: probe known port, then re-assert `adb_wifi_enabled` if needed, then rediscover (cached port, mDNS, scan), then switch to the target port only if port switching is on and the target is not answering.
- Retry with CP1 backoff, because adbd may not have bound its listener when the network event arrives.
- With port switching off, use `AdbTlsProbe` as in `discoverPortForDisplay`.
- Set `PortState` to DISCOVERING during a reconcile, then DISCOVERED or SWITCHED, or FAILED after the schedule is exhausted. Update `last_port`.

### CP5: boot failure recovery and lifecycle

Branch: `feat/network-reconcile-cp5-recovery`

- A boot run that ends in FAILED no longer ends there: the reconcile retries on the next network event or periodic probe. This does not change how the boot run starts or runs.
- Covers Wi-Fi arriving after the boot run's 60s wait and retry window.
- Notification text and cached device IP refresh after an IP change.

### CP6: UI, API, docs, release

Branch: `feat/network-reconcile-cp6-ui-docs`

- Status API: add last reconcile time and reason. Document in API.md.
- Optional "Find port" button in Target Port Configuration (#29 request) that triggers the same executor. Kept as a manual override, not the main fix.
- README troubleshooting section for network changes.
- Release candidate. Test on devices from the CP0 matrix, including a VPN device and a dual-homed device.

## Order and dependencies

CP0 first. CP1 and CP2 are independent and can run in parallel. CP3 needs CP1 and CP2. CP4 needs CP1 and CP3. CP5 needs CP4. CP6 last.

## Risks

- adbd and ADB Wi-Fi 2.0 behaviour on network change is not documented. CP0 exists to settle this.
- VPN event noise. Mitigated by debounce, address-set diff and the cheap first probe.
- A reconcile racing the boot run or a manual switch. Mitigated by PortConfigGuard and the generation counter.
- Widening the Host allowlist. It stays exact-match, and the access code and Origin checks remain.
- Untested on VPN devices: the maintainer's own devices are static, so VPN behaviour needs reporter or loaner devices.

## Open questions

- Periodic probe interval (proposal: every 3 to 5 minutes).
- Debounce window (proposal: 3 to 5 seconds).
- Whether to keep a long-lived mDNS watch as an optional extra. It would need a multicast lock and a persistent NSD session.
- minSdk implications for the callback API variants in use.
