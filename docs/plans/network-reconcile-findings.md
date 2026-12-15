# CP0: device behaviour findings

Parent plan: [network-reconcile.md](network-reconcile.md)

Status: research done, device results not yet recorded. The tables in "Results" are empty on purpose and are filled in from real devices.

The reconcile design assumes things about adbd and Android that are not documented in one place. This file collects what is documented or reported, marks how reliable each item is, and defines the test protocol that settles the rest.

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

### How this affects the design

- F1 to F6 agree that Android itself turns wireless debugging off on network changes, and that the port changes when it comes back. This supports having a reconcile path at all, and a ContentObserver on `adb_wifi_enabled`.
- F3, F4 and F6 show the setting can go off with no change to the interface the app would see once Wi-Fi is back. The network callback alone is not enough.
- F6 and F8 mean re-asserting `adb_wifi_enabled` may fail silently on some devices or networks. The reconcile must verify by reading the setting back, as `verifyWirelessDebuggingEnabled` already does at boot, and must not loop on a refused write.
- F7 means a reconcile cannot assume the target port (5555) is still open after a network change. It has to probe, and switch again only if needed.
- F10 contradicts the rest, so it needs a device test before anything relies on it.
- Android 17 changes (F1, F2) may make the setting come back on its own on trusted networks. The reconcile should treat an already-restored setting as success and do nothing.

## 2. Open questions for device testing

1. After a Wi-Fi off/on, does `adb_wifi_enabled` go to 0, stay 1, or return to 1 by itself?
2. Does the TLS port change on Wi-Fi off/on, on router reboot, on DHCP lease change, and on toggling the setting?
3. Does mDNS re-advertise the new port, and how long after the network is back?
4. Does the `tcpip` target port (5555) survive each of those events?
5. How long after the interface is up does adbd accept a connection (this sets the backoff schedule in CP1)?
6. Does behaviour differ by Android version, vendor or trusted-network setting?
7. With a VPN up or down, does anything above change?

Note: which `NetworkCallback` methods fire, and when, cannot be measured without code. Recording that needs a small throwaway logger and is moved to the start of CP3. CP0 collects the setting, port, address and connectivity state only.

## 3. Test protocol

### 3.1 Per-device setup

Record in the Devices table: model, Android version and security patch, vendor skin, `com.android.adbd` version code (`pm list packages --apex-only --show-versioncode | grep -i adbd`), connection type (Wi-Fi, Ethernet, both), app version, port switching on or off, paired or not, VPN in use.

The app must be installed and the secure settings permission granted, so the app behaves as in normal use. Keep the web UI open on a second device to see what it reports.

### 3.2 Logging

Run on the device (Termux, or `adb shell` over USB so the test does not depend on the wireless link under test). One line per second to a file:

```
while true; do
  printf '%s wifi=%s tls=%s tcp=%s addr=%s\n' "$(date +%T)" \
    "$(settings get global adb_wifi_enabled)" \
    "$(getprop service.adb.tls.port)" \
    "$(getprop service.adb.tcp.port)" \
    "$(ip -4 -o addr show | awk '{print $2"="$4}' | tr '\n' ' ')"
  sleep 1
done | tee /sdcard/Download/cp0-state.log
```

Note: in issue #29 `service.adb.tls.port` was empty on a device where wireless debugging worked, so also capture `dumpsys adb | grep -i tls_port` (F9, unverified) before and after each step. Port-open checks use `nc -z 127.0.0.1 <port>` or the app's own web UI status.

In a second terminal: `adb logcat -v time -s ADBAutoEnable:V` (or the app's web UI log view), and note the wall-clock time of every manual action.

### 3.3 Test cases

Start each case from a settled state: wireless debugging on, app idle, boot run finished, UI shows a working port. Wait 60 seconds after each action.

| ID | Action | Why |
|----|--------|-----|
| T1 | Wi-Fi off, wait 20s, Wi-Fi on | Basic drop and return (F3, F4, F5) |
| T2 | Reboot the router or AP, wait for it to return | Real outage, device may not toggle Wi-Fi itself |
| T3 | Unplug the uplink only (router stays up) | Internet outage without LAN loss, matches the report in #29 |
| T4 | Force a DHCP lease change (shorten the lease or change the reservation) | IP change on the same network |
| T5 | Toggle wireless debugging off then on in Settings | Setting-only change, no interface event |
| T6 | Restart adbd without a network change if the device allows it (`adb shell setprop ctl.restart adbd` over USB) | adbd restart (may be refused on user builds) |
| T7 | Switch to a second Wi-Fi network, then back | Network change (F6, F10), allowed and not allowed network |
| T8 | With a VPN (Tailscale or ZeroTier): VPN off, VPN on | VPN as an event source, regression check for #21 |
| T9 | If the device has Ethernet: unplug and replug cable with Wi-Fi up, then with Wi-Fi off | Dual-homed case |
| T10 | Leave idle for 30 minutes, then 2 hours, with screen off | Inactivity timeout (F2) and Doze |
| T11 | After T1, with port switching on: probe port 5555 | Does `tcpip` survive (F7) |

Repeat T1, T4 and T5 three times to see whether results are consistent.

### 3.4 What to record per case

For each case fill one row in Results: the value of `adb_wifi_enabled` right after the action, 30s after and 60s after; the TLS port before and after (same or different); the time until a TCP connect to the TLS port succeeds; whether mDNS advertised the new port (log from `AdbDiscovery`) and how long it took; whether port 5555 answers after; what the web UI showed and whether the app corrected it without help.

## 4. Results

### 4.1 Devices

| Device | Android | adbd version | Connection | VPN | Port switch | Notes |
|--------|---------|--------------|------------|-----|-------------|-------|
| (to fill in) | | | | | | |

### 4.2 Per-case results

| Device | Case | wifi setting at +0/30/60s | TLS port changed? | Time to connectable | mDNS re-advert delay | 5555 survives? | UI self-corrected? | Notes |
|--------|------|---------------------------|-------------------|---------------------|----------------------|----------------|--------------------|-------|
| | T1 | | | | | | | |
| | T2 | | | | | | | |
| | T3 | | | | | | | |
| | T4 | | | | | | | |
| | T5 | | | | | | | |
| | T6 | | | | | | | |
| | T7 | | | | | | | |
| | T8 | | | | | | | |
| | T9 | | | | | | | |
| | T10 | | | | | | | |
| | T11 | | | | | | | |

## 5. Decisions the results feed

| Question answered | Decision it settles |
|-------------------|--------------------|
| Time to connectable after the network returns (Q5) | Backoff schedule and number of steps in CP1 |
| Whether the setting goes to 0 with no interface event (Q1, T5) | Whether the ContentObserver is required or just useful (CP3) |
| Whether 5555 survives (Q4, T11) | Whether the reconcile must re-run `tcpip` after a network change (CP4) |
| Whether the TLS port changes on Wi-Fi toggle and on DHCP change (Q2) | Whether a network event alone can leave `last_port` stale |
| mDNS re-advert delay (Q3) | How long to wait on mDNS before falling back to the port scan (CP4) |
| Idle behaviour (T10) | Periodic probe interval (CP3) |
| VPN cases (T8) | Debounce window, and whether VPN events can be ignored when the address set is unchanged (CP1, CP2) |
| Differences by Android version or vendor (Q6) | Whether CP4 needs per-device handling |

## 6. Exit criteria for CP0

- At least two devices recorded, one of them with a VPN, and ideally one dual-homed or Ethernet device.
- Every row of 4.2 filled in or marked not applicable for each device.
- Section 5 updated with the chosen values, and the parent plan's open questions revised to match.
