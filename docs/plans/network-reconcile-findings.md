# CP0: device behaviour findings

Parent plan: [network-reconcile.md](network-reconcile.md)

Status: complete for the agreed scope. One device was tested (no VPN, no Ethernet). The reconcile will run only when port switching is off, see section 5.

The reconcile design assumes things about adbd and Android that are not documented in one place. This file collects what is documented or reported, records what the first device actually did, and defines the test protocol for further devices.

## 1. What is documented or reported

Reliability: **official** = Google or AOSP documentation, **press** = tech press, **community** = forum, Q&A or blog reports (anecdotal, versions often unstated), **claim** = a single project's statement, not independently confirmed.

| # | Finding | Source type |
|---|---------|-------------|
| F1 | With ADB Wi-Fi 2.0, adbd turns ADB Wi-Fi off when it detects an untrusted network and re-enables itself on a user-allowed network (announced Sept 2026). | official (Android Developers blog) |
| F2 | Android is getting automatic enabling of wireless debugging on trusted Wi-Fi, found in Canary builds. A stable release was expected around Android 16 QPR3 or Android 17. Wireless debugging also turns itself off after a period of inactivity. | press (Android Authority, Dec 2025) |
| F3 | Wireless debugging is tied to the network it was enabled on. Leaving that network or losing Wi-Fi switches it off, and turning it on again prompts to allow the network. | community (adbkit.com, Oct 2026) |
| F4 | The toggle goes off whenever Wi-Fi is turned off, and the port is new each time it is enabled or after a reboot. | community (XDA 2022, Reddit 2020, several others) |
| F5 | One Android 11 report says that with "always allow on this network" set, turning Wi-Fi off and on never reconnected until a reboot. | community (single report, Android 11) |
| F6 | On Android 13, switching Wi-Fi networks or turning Wi-Fi off stops wireless ADB. `AdbDebuggingManager` checks the network and sets the setting to 0 when there is none, and setting `adb_wifi_enabled` after a switch is ineffective if the new network is not trusted. | community (CSDN, from AOSP reading) |
| F7 | `adb tcpip 5555` changes adbd's listening port in memory only. It does not persist across reboot. Nothing found either way on whether it survives a Wi-Fi bounce. | community |
| F8 | Writing `adb_wifi_enabled` can exit successfully while the framework discards the write, and some vendors do this on purpose. | claim (adb-wireless-manager README) |
| F9 | The current wireless debugging port can be read from `dumpsys adb` (`adb_wifi.tls_port`). | claim (ADB_X module page) |
| F10 | adbd keeps its endpoint alive across SSID transitions. | claim (ADB_X module page), contradicts F3 to F6 |

Sources were found by web search on 2026-12-15 and have not been re-verified against AOSP source.

### 1.1 Status after the first device

| # | Result on Thomson 140G, Android 14 |
|---|-----------------------------------|
| F1, F2 | Not seen. Wireless debugging did not re-enable itself on a network that had been allowed before (T1, T7b). The idle timeout (T10) was not run. |
| F3, F4 | Confirmed. The setting dropped to 0 on Wi-Fi off, on AP loss, and on every network switch. The TLS port changed on every re-enable. |
| F5 | Not reproduced. The setting stayed 0 after the Wi-Fi bounce, but a plain setting write brought it back with no reboot (T5). |
| F6 | Consistent. On a new network or AP, wireless debugging came back only after the on-device "allow this network" prompt was accepted (T2, T7a). Whether roaming between APs of the same SSID counts as a new network is not confirmed. |
| F7 | On this device 5555 survived a Wi-Fi bounce, an AP outage, an IP change and two network switches (T1, T2, T4, T7). |
| F8 | Not seen. `settings put global adb_wifi_enabled 1` worked from the shell, with WRITE_SECURE_SETTINGS granted to the app. |
| F9 | Not tested. |
| F10 | Contradicted on this device. The wireless debugging endpoint did not survive a Wi-Fi bounce. |

### 1.2 How this affects the design

- Android turns wireless debugging off on network events and does not turn it back on by itself on this device. This supports a reconcile path.
- Every drop of the setting followed a visible network event (Wi-Fi off, AP loss, network switch). The one exception, T4, was a test artefact (see 4.2), so a network callback is enough as the trigger. A ContentObserver on `adb_wifi_enabled` is a safety net, not a requirement.
- A new network or AP needs the user to accept an on-device prompt. The reconcile must read the setting back after writing it, and must not loop on a write that has no effect.
- The TLS port changes on every re-enable, so `last_port` is stale after every recovery.
- 5555 survived every event here, so users with port switching on were not affected. The reconcile does not run for them (section 5).
- Opening the app re-enables wireless debugging (the service start runs Step 0), but nothing triggers that path on a network event.

## 2. Open questions for device testing

1. After a Wi-Fi off/on, does `adb_wifi_enabled` go to 0, stay 1, or return to 1 by itself? Answered for device 1: goes to 0, does not return.
2. Does the TLS port change on Wi-Fi off/on, on router reboot, on DHCP lease change, and on toggling the setting? Answered for device 1: new port on every re-enable.
3. Does mDNS re-advertise the new port, and how long after the network is back? Not needed for the decisions. With port switching off, mDNS only feeds the "Last known port" display.
4. Does the `tcpip` target port (5555) survive each of those events? Answered for device 1: yes.
5. How long after the interface is up does adbd accept a connection? Device 1: IP within 4.6s of Wi-Fi enable, 5555 on the first sample with an IP, TLS server within 0.5s of the setting write.
6. Does behaviour differ by Android version, vendor or trusted-network setting? Open, one device only.
7. With a VPN up or down, does anything above change? Not tested. VPN handling is best effort, no VPN device is available.

Note: which `NetworkCallback` methods fire, and when, cannot be measured without code. Recording that needs a small throwaway logger and is moved to the start of CP3.

## 3. Test protocol

### 3.1 Per-device setup

Record in the Devices table: model, Android version and security patch, vendor skin, `com.android.adbd` version code, connection type (Wi-Fi, Ethernet, both), app version, port switching on or off, paired or not, VPN in use. The app must be installed and the secure settings permission granted. The device must be on USB (not wireless adb), because Wi-Fi tests cut the wireless link.

### 3.2 Logging and sampling

The campaign script (PowerShell, run from a PC on the same LAN with the device on USB; not in the repo) does the following:

- Starts logcat for the tags ADBAutoEnable, adbd, AdbDebuggingManager and CP0, and writes BEGIN, ACTION and END markers into it.
- Samples every 4 seconds: `adb_wifi_enabled`, `service.adb.tcp.port`, the wlan0 IPv4 address, the TLS port parsed from adbd's "adb wifi started on port N" log line, TCP reachability of 5555 and of the TLS port from the PC, and the app's `/api/status` (`currentPort`, `portState`) when an access code is given.
- Idle tests sample every 60 seconds with no UI calls.
- Writes state.csv, actions.csv, results.csv, summary.md, logcat.log and device-info.json.

`service.adb.tls.port` was empty on a device where wireless debugging was working (in #29, and again on the first test device), so the TLS port is taken from adbd's log line and not from the property.

### 3.3 Test cases

Start each case from a settled state: wireless debugging on, app idle, UI showing a working port.

| ID | Action | Why | Run on device 1? |
|----|--------|-----|------------------|
| T1 | Wi-Fi off, wait 20s, Wi-Fi on (`svc wifi`) | Basic drop and return | Yes, once |
| T2 | Reboot the router or AP, wait for it to return | Real outage | Yes |
| T3 | Unplug the uplink only (router stays up) | Internet outage without LAN loss, matches the report in #29 | No |
| T4 | Change the device's IP via the router | IP change | Yes, but the IP changed through a link drop, not in place |
| T5 | Wireless debugging off then on (`settings put`) | Setting-only change, no interface event | Yes, once |
| T6 | `setprop ctl.restart adbd` | adbd restart | Yes, refused on this build |
| T7 | Switch to a second Wi-Fi network, then back | Network change, allowed and not allowed network | Yes |
| T8 | VPN off, VPN on | VPN as an event source, #21 regression check | No VPN available |
| T9 | Ethernet unplug and replug | Dual-homed case | No Ethernet device |
| T10 | Idle 30 minutes, then 2 hours, screen off | Inactivity timeout, Doze | No |
| T11 | Probe 5555 after the above | Does `tcpip` survive | Folded into every sample |

A better adbd restart simulation than T6 is `adb tcpip 5556` followed by `adb tcpip 5555`, which restarts adbd's listener the way the app's own switch does.

## 4. Results

### 4.1 Devices

| Device | Android | adbd | Connection | VPN | Port switch | Notes |
|--------|---------|------|------------|-----|-------------|-------|
| Thomson 140G (SEI Robotics) | 14 (SDK 34), patch 2025-12-01 | com.android.adbd 340090000 (same version as in #29) | Wi-Fi 5 GHz only | none | on | App 0.4.1-4-gabd8d40 debug build, paired, WRITE_SECURE_SETTINGS granted, web UI checks on |

### 4.2 Per-case results (device 1)

Times are seconds after the first ACTION of the test unless stated. Source: state.csv and actions.csv from the 2026-12-15 20:29 run.

| Case | `adb_wifi_enabled` | TLS port | Time to connectable | 5555 survives? | UI self-corrected? | Notes |
|------|--------------------|----------|---------------------|----------------|--------------------|-------|
| T1 | 1 to 0 within 0.5s of Wi-Fi off, still 0 at the end of the 122s window | none after (35043 before) | IP back within 4.6s of Wi-Fi enable | Yes, up on the first sample with an IP | Yes, 5555/switched immediately | The app logged nothing. One run only. |
| T5 | 0 at +0.4s of the write, 1 at +0.4s of the re-enable | 35643 to 41659 | TLS server up within 0.5s of the re-enable | Yes, never down | Yes | One run only. |
| T2 | 0 at +10.2s (link lost), stayed 0 until the app was opened about 4.7 min later | 41659 to 45607 | IP back unchanged at +82.7s, 5555 up on the first sample with an IP | Yes | Yes | Opening the app showed an "allow debugging on this network" prompt, then wireless debugging came on. Probes began failing about 60s before the start press, so the start time is late. |
| T4 | 0 at +317s with the IP unchanged, stayed 0 to the end | 45607, none after | New IP .147 on the first sample after a short link drop (one sample with no IP) | Yes, up on the new IP at once | Yes | Not an in-place IP change. The early drop of the setting and the bursts of failed 5555 probes (`currentPort` -1) are attributed to the system Wi-Fi dialog being open on an isolated test network with no internet. Android was running its connectivity check, and it stopped when the dialog was closed. Treated as a test artefact. |
| T6 | no change | no change | n/a | n/a | n/a | `setprop ctl.restart adbd` refused: "Failed to set property". Test void. |
| T7a | 0 on the switch, 1 only after the network was allowed (+100s) | 36611 to 33093 | IP on the other subnet (192.168.2.x) within 5s | Yes, up within about 5s | Yes | Opening the app ran Step 0, and the system showed the wireless debugging notification. |
| T7b | 0 on the switch, still 0 at the last sample, 85s after returning to the original network | 46833, none after | IP back (192.168.3.x) at once | Yes | Yes | Returning to a previously allowed network did not restore the setting. |

### 4.3 What the app did

- No app log lines on any network event, excluding status polling. The only app log lines after the first action are service starts caused by opening the app (T2, T7a).
- Opening the app re-enabled wireless debugging (Step 0). That is the only recovery path that exists today.

### 4.4 Data-quality notes

- logcat.log (1.7 MB) has not been analysed. The decisions in section 5 do not depend on it.
- The AdbdTlsStopS column in summary.md is blank for every test, so the logcat-derived columns are unreliable. The state.csv columns are sound.
- T1 and T5 were run once, not three times.
- Probe columns during the router-side tests (T2, T4) are noisy, as the PC's path to the device was itself affected.

## 5. Decisions the results feed

| Question answered | Decision it settles | Status |
|-------------------|---------------------|--------|
| Whether 5555 survives (Q4, T11) and who is affected | Scope of the reconcile | Decided: the reconcile runs only when port switching is off. With port switching on, 5555 survived every event and the existing behaviour must not change, so the callback and observer are not registered. The preference is read at runtime and the triggers are registered or removed when it changes. Known gap: a port switching user on a device where 5555 does not survive a network event or an adbd restart gets no recovery, as today. |
| Time to connectable after the network returns (Q5) | Backoff schedule and number of steps in CP1 | The TLS server is up within 0.5s of a setting write and the IP within about 5s of Wi-Fi returning, so a short schedule works: first retry after 1 to 2s, then 5s, then 15s. |
| Whether the setting goes to 0 with no interface event (T4) | Whether the ContentObserver is required or just useful (CP3) | Useful, not required. The one case seen was a test artefact. Keep it as a safety net. |
| Whether the TLS port changes on re-enable (Q2) | Whether a network event alone can leave `last_port` stale | It changes on every re-enable, so `last_port` is stale after every recovery. Re-discover after re-enabling, reusing the existing display lookup. |
| New or untrusted networks need user approval (T2, T7a) | Reconcile behaviour on refusal | Write the setting, read it back, and stop with a visible state if it does not stick or the TLS server does not start. Do not retry in a loop. |
| mDNS re-advert delay (Q3) | How long to wait on mDNS before the port scan fallback | Not needed. With port switching off, mDNS only feeds the "Last known port" display. |
| Idle behaviour (T10) | Periodic probe interval (CP3) | Not tested. Use the plan's proposal. |
| VPN cases (T8) | Debounce window and VPN event handling (CP1, CP2) | Best effort. Not tested, no VPN device is available. |
| Differences by Android version or vendor (Q6) | Whether CP4 needs per-device handling | One device only. No per-device handling planned. |

## 6. Exit criteria for CP0

CP0 is complete for the reconcile scope (port switching off). Optional follow-ups: a second device, T3 and T10, a three-run repeat of T1 and T5, and a VPN or Ethernet device if one becomes available. The parent plan is updated to match.
