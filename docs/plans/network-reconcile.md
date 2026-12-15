# Plan: handle network and interface changes after boot

Status: draft, discussion only. No app code changes in this PR. CP0 device findings are in `network-reconcile-findings.md` (PR #66) and narrow the scope below.

## Problem

The app resolves addresses and ports at a point in time (boot run, web UI status call) but nothing reacts to changes afterwards.

- The manifest registers only BOOT_COMPLETED and LOCKED_BOOT_COMPLETED. There is no connectivity listener, and no code in the files reviewed registers a NetworkCallback.
- `AdbConfigService.onStartCommand` re-asserts `adb_wifi_enabled` on every start, but nothing starts the service when the network changes.
- After a Wi-Fi drop, IP change, adbd restart, or Android turning wireless debugging off, `last_port` can be stale. `CurrentPortResolver` only probes the target port and the last known port, so the UI reports -1 / "not responding".
- The boot run gives up on Wi-Fi after 60s and makes 3 attempts about 10s apart. If it ends in FAILED, nothing retries it except a manual "Run Test Now".
- #29 (last comment) asks for a "Find port" button after a short outage left the UI showing an old port. A button is a stop gap. The app should notice and recover by itself.

What already exists and must not regress: #7 (stale IP), #5 (VPN/Tailscale), #8 (loopback then device IP), #10 (full-range scan), #21 (VPN address chosen as device IP, fixed in #28), #32 (stale mDNS adverts), #60 (scan fallback when port switching is off).

## What CP0 found

On the first test device (Thomson 140G, Android 14), Android turned wireless debugging off on every Wi-Fi drop, AP loss and network switch, and did not turn it back on by itself. The TLS port changed on every re-enable. Port 5555 survived every event, so users with port switching on recovered on their own and the web UI corrected itself. The affected users are those with port switching off, who depend on wireless debugging staying on. Details are in the findings file.

## Scope

The reconcile runs only when port switching is off. With port switching on, the existing behaviour does not change: no network callback, no observer and no periodic probe are registered. The preference is read at runtime, and the triggers are registered or removed when the user changes it.

Known gap: a port switching user on a device where 5555 does not survive a network event or an adbd restart gets no recovery, as today.

## Goals

1. With port switching off, after boot, recover automatically from: Wi-Fi/Ethernet loss and return, IP changes, VPN up/down (best effort), and wireless debugging switched off.
2. Treat every interface (including VPN) as an event source.
3. Keep the idle cost near zero.

## Non-goals

- No change to how the app starts. BootReceiver and the boot run stay as they are.
- No change in behaviour for users with port switching on.
- No change to which addresses are candidates for ADB, except VPN addresses as a last-priority fallback (CP2).
- Roaming between access points on the same network is not handled specially. A new network or AP can need the user to accept an on-device prompt, which the app cannot do.

## Design summary

Add a second path, the reconcile, alongside the boot run. It runs only after the boot run has finished and only with port switching off. It is triggered by (a) a ConnectivityManager network callback covering Wi-Fi, Ethernet and VPN, (b) a ContentObserver on `Settings.Global.adb_wifi_enabled` as a safety net, (c) a slow periodic probe, and (d) every service start. It starts with one cheap check and escalates (re-assert `adb_wifi_enabled`, read it back, rediscover the port for display) only when the check fails.

Two jobs that are fused today are separated:

- Event sources: any network, including VPN.
- Candidate hosts for ADB: physical LAN first (unchanged, protects #21), VPN addresses last.

## Checkpoints

Each checkpoint is its own sub branch off `feat/network-reconcile` and its own PR into it. Names use dashes because Git cannot hold both `feat/network-reconcile` and `feat/network-reconcile/x`.

### CP0: characterize device behaviour (no code)

Branch: `feat/network-reconcile-cp0-characterize` (PR #66)

Done for the agreed scope on one device. Results and the decisions they feed are in `docs/plans/network-reconcile-findings.md`. A second device, T3 (uplink only) and T10 (idle) are optional follow-ups. VPN is best effort and untested.

### CP1: pure Java reconcile core

Branch: `feat/network-reconcile-cp1-core`

Follow the existing pattern (RequestGuard, CurrentPortResolver, AttemptRecovery): no Android classes, injected clock and probe, unit tested.

- `ReconcilePolicy`: decides the next step from probe results (nothing to do, re-assert settings, rediscover for display).
- Debouncer: collapse bursts of triggers into one run.
- Backoff schedule for retries: about +1 to 2s, +5s, +15s, then stop until the next trigger. CP0 measured the TLS server up within 0.5s of a setting write and the IP within about 5s of Wi-Fi returning.
- Generation counter: a newer trigger cancels an in-flight reconcile.
- Address-set diff: only react when the set of local addresses actually changes (filters IPv6 privacy rotation noise).
- Refusal handling: after writing `adb_wifi_enabled`, read it back. If it does not stick, or the TLS server does not start (new or untrusted network), stop in a visible state and wait for the next trigger. Never loop on a write that has no effect.

### CP2: address model and VPN handling

Branch: `feat/network-reconcile-cp2-addresses`

- New `NetworkUtils.getAllLocalAddresses()` including VPN networks, classified by transport. `getPhysicalAddresses()` and `getAdbCandidateHosts()` keep their current behaviour so #21 does not regress.
- Candidate order: loopback, physical LAN addresses, then VPN addresses as a last fallback.
- `WebServer.allowedHostnames()` uses all local addresses so the UI is reachable via a Tailscale or ZeroTier IP. This only widens the exact-match Host allowlist. Access code and Origin checks are unchanged.
- Regression tests for #21: with a VPN active, the selected device IP and the first ADB candidate stay the LAN address.

### CP3: triggers

Branch: `feat/network-reconcile-cp3-triggers`

- Registered only while port switching is off. Registered or removed when the preference changes, and checked again on every service start.
- `registerNetworkCallback` with a request covering Wi-Fi, Ethernet and VPN transports. Handle onAvailable, onLost and onLinkPropertiesChanged. Initial callbacks on registration are ignored while the boot run is active.
- `ContentObserver` on `Settings.Global.adb_wifi_enabled` (reading needs no permission), as a safety net. CP0 saw no drop of the setting without a visible network event.
- Periodic probe every few minutes: one cheap check. The port scan runs only if it fails.
- Registered in `AdbConfigService` and re-registered on every service start, so OEM freezers or process death are covered by the next start.
- Unregister in onDestroy.

### CP4: reconcile executor

Branch: `feat/network-reconcile-cp4-executor`

- Serialize with the boot run and manual switches through `PortConfigGuard`. While the boot run is active, triggers are dropped or deferred.
- Sequence: check wireless debugging, re-assert `adb_wifi_enabled` if it is off and read it back, then look up the new TLS port with `AdbTlsProbe` as in `discoverPortForDisplay` (the port changes on every re-enable). There is no `tcpip` switch, because port switching is off.
- Retry with CP1 backoff, because adbd may not have bound its listener when the network event arrives.
- Set `PortState` to DISCOVERING during a reconcile, then DISCOVERED, or FAILED after the schedule is exhausted or the write is refused. Update `last_port`.

### CP5: boot failure recovery and lifecycle

Branch: `feat/network-reconcile-cp5-recovery`

- With port switching off, a boot run that ends in FAILED no longer ends there: the reconcile retries on the next network event or periodic probe. This does not change how the boot run starts or runs.
- Covers Wi-Fi arriving after the boot run's 60s wait and retry window.
- Notification text and cached device IP refresh after an IP change.

### CP6: UI, API, docs, release

Branch: `feat/network-reconcile-cp6-ui-docs`

- Status API: add last reconcile time and reason. Document in API.md.
- Optional "Find port" button in Target Port Configuration (#29 request) that triggers the same executor. Kept as a manual override, not the main fix.
- README troubleshooting section for network changes, including that a new network or AP needs the on-device allow prompt.
- Release candidate. Test with port switching on and off, to confirm nothing changes with it on.

## Order and dependencies

CP0 first. CP1 and CP2 are independent and can run in parallel. CP3 needs CP1 and CP2. CP4 needs CP1 and CP3. CP5 needs CP4. CP6 last.

## Risks

- A change that alters behaviour for port switching users. Mitigated by registering nothing when port switching is on, and by a test that confirms it.
- A new or untrusted network blocks wireless debugging until the user accepts a prompt. Mitigated by reading back the setting and not retrying in a loop.
- Findings come from one device on Android 14. Other Android versions or vendors may behave differently, including the ADB Wi-Fi 2.0 behaviour in newer releases.
- VPN event noise. Mitigated by debounce, address-set diff and the cheap first check. VPN behaviour is best effort and not tested, because the maintainer's own devices are static.
- A reconcile racing the boot run or a manual switch. Mitigated by PortConfigGuard and the generation counter.
- Widening the Host allowlist. It stays exact-match, and the access code and Origin checks remain.

## Open questions

- Periodic probe interval (proposal: every 3 to 5 minutes). Idle behaviour was not tested.
- Debounce window (proposal: 3 to 5 seconds).
- minSdk implications for the callback API variants in use.
