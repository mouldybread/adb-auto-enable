<div align="center">

[![GitHub stars](https://img.shields.io/github/stars/mouldybread/adb-auto-enable?style=for-the-badge)](https://github.com/mouldybread/adb-auto-enable)
[![GitHub release](https://img.shields.io/github/v/release/mouldybread/adb-auto-enable?style=for-the-badge)](https://github.com/mouldybread/adb-auto-enable/releases)
[![GitHub All Releases](https://img.shields.io/github/downloads/mouldybread/adb-auto-enable/total?style=for-the-badge)](https://github.com/mouldybread/adb-auto-enable/releases)
[![GitHub license](https://img.shields.io/github/license/mouldybread/adb-auto-enable?style=for-the-badge)](https://github.com/mouldybread/adb-auto-enable/blob/main/LICENSE)
[![GitHub issues](https://img.shields.io/github/issues/mouldybread/adb-auto-enable?style=for-the-badge)](https://github.com/mouldybread/adb-auto-enable/issues)


<picture>
  <source media="(prefers-color-scheme: dark)" srcset="logo_small_dark.svg">
  <img src="logo_small.svg" alt="ADB Auto-Enable logo" height="160">
</picture>
 
# ADB Auto-Enable


</div>



**Automatically enable wireless ADB debugging and switch to your chosen port (default 5555) on every boot, no root required!**

Android 14 introduces enhanced ADB security which disables and randomises the port used after sleep/reboot, breaking automation setups. Auto ADB Enable automatically re-enables wireless ADB, maintaining remote access for non-interactive devices.

> [!WARNING]
> This application enables Android Debug Bridge (ADB) on your configured port (default 5555), which provides remote access to your device with full system privileges. While ADB connections require RSA key authentication (users must accept the connection on first pairing), **once a computer is authorized, it has permanent unrestricted access** to install applications, access all data, execute shell commands, and take complete control of your device without further prompts. Additionally, the RSA authentication prompt is vulnerable to overlay attacks where malicious apps can trick users into authorizing connections. **This app should ONLY be used on isolated or trusted networks** (such as a home network behind a firewall with no port forwarding) and **NEVER on public WiFi, guest networks, or any network you do not fully control**. Exposing ADB to the internet or untrusted networks can result in complete device compromise if an attacker gains authorization, either through social engineering, overlay attacks, or physical access to previously paired computers. Use this tool only on devices you own and ensure your network is properly secured with a firewall blocking external access. The web interface on port 9093 is protected by a 6-digit access code and served over HTTPS with a self-signed certificate (see [Web Interface and API](#web-interface-and-api)).

## Quick Start

<a href="docs/images/web-interface.png"><img src="docs/images/web-interface.png" alt="The ADB Auto-Enable web interface. Click for the full-size image." align="right" width="50%"></a>

### Requirements:

- Android 14+ (tested on Chromecast with Google TV and modern Android builds)
- A Wi-Fi connection: It may be possible to use a dummy wifi connection to start the service, see issue [#24](https://github.com/mouldybread/adb-auto-enable/issues/24)
- WRITE_SECURE_SETTINGS: The app asks for this permission itself after pairing. Some OEM builds block the request, so it fails or doesn't persist. Without it the app can still set up ADB at boot if wireless debugging is already on. See [Secure Settings Permission](#secure-settings-permission) and issue [#25](https://github.com/mouldybread/adb-auto-enable/issues/25).
- Users must approve Android's "allow wireless debugging on this network" prompt once, with "Always allow on this network". Without it, the boot-time enable is reverted.
  
### 1. Installation

Download and install the APK from [Releases](https://github.com/mouldybread/adb-auto-enable/releases), or build from source:

```bash
git clone https://github.com/mouldybread/adb-auto-enable.git
cd adb-auto-enable
./gradlew assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

> [!IMPORTANT]
> After installing the APK, you **must open the app on your device once** (via *Settings → Apps → See All Apps → ADB Auto-Enable*) to start the background web server before you can access `https://your-device-ip:9093`. The app's main screen also shows the 6-digit **access code** that the web interface asks for.

### 2. Initial Pairing

1. Navigate to `https://your-device-ip:9093` in a browser (the certificate is self-signed, so the browser warns once; accept it) and enter the 6-digit access code shown on the app's main screen on the device.
2. On your Android device:
   - Go to **Settings → Developer Options → Wireless Debugging**
   - Tap **"Pair device with pairing code"**
3. Keep the "Pair device with pairing code" screen open on your device. Enter the **pairing code** and **pairing port** into the web interface.
4. Click **"Pair Device"**.

### 3. Verify Setup

1. (Optional) Click **"Switch Now"** (it appears in the Target Port card while the target port is not available) or **"Save & Switch"** in the web interface to test the configuration manually.
2. (Optional) Wait 30 seconds and check status: **Target Port Status** should show **Available**.
3. Reboot your device and wait 30-60 seconds (service initialization + 30s system stabilization delay), then connect to your configured port:

```bash
adb connect your-device-ip:5555
```

## Secure Settings Permission

The app uses Android's Secure Settings permission (`WRITE_SECURE_SETTINGS`) to turn Wireless Debugging on at boot and to stop Android from expiring its ADB authorization. After pairing, the app asks for the permission itself, through its own local ADB connection.

Some device makers refuse that request unless an extra developer-security control is allowed first. On Xiaomi/HyperOS, for example, **Settings → Developer options → USB debugging (Security settings)** may have to be on before the grant is accepted. That is Xiaomi's label, not a universal Android setting: other devices use a different name or a different control, such as a permission-monitoring, enterprise-security or device-management setting.

### What the app does without it

| Situation | What happens at boot |
|---|---|
| Permission granted | Wireless Debugging is turned on as usual |
| Permission missing, Wireless Debugging already on | The app skips turning it on and carries on with port discovery and the port switch |
| Permission missing, Wireless Debugging off | The app stops at once, without retries. **Last Boot Status** reads `Failed - Secure Settings permission unavailable and wireless debugging is off` |

Without the permission the app cannot turn Wireless Debugging on for you, and it cannot keep Android from revoking its authorization.

### Asking again

Once the device is paired and the permission is missing, the **Secure Settings** row in the System Status box of the web interface shows **Not granted**, with a small **Retry** button (and a note when Wireless Debugging is off). After allowing the control your device needs, press **Retry**. The page reports the real result: granted, refused by the device, not paired, or Wireless Debugging port not found. From a script, use `POST /api/permission` (see [API.md](API.md)).

You can also request the permission from a trusted computer while the device is connected over USB debugging:

```bash
adb shell pm grant com.tpn.adbautoenable android.permission.WRITE_SECURE_SETTINGS
```

If the device rejects that command too, the restriction is enforced by the system and the app cannot get around it without root or system-level integration.

## Port Switching (Optional)

By default the app switches ADB to a fixed TCP port (5555 unless you change it) after every boot, so `adb connect your-device-ip:5555` always works. If you only want Wireless Debugging enabled at boot, and are happy to use its own port, you can turn port switching off.

| | Port switching on (default) | Port switching off |
|---|---|---|
| Wireless Debugging enabled at boot | Yes | Yes |
| Port discovery and `tcpip` switch | Yes | No |
| Connect with | `adb connect your-device-ip:5555` (or your target port) | `adb connect your-device-ip:<port>`, using the port shown under **Settings → Developer Options → Wireless Debugging** |

Android picks a new Wireless Debugging port at random, so with switching off you need to read the current port from the device. The web interface also shows it in the **Wireless Debugging Port** row (see [The Wireless Debugging Port row](#the-wireless-debugging-port-row)).

### Changing the setting

- **On the device:** use the **Switch ADB to legacy TCP port on boot** switch on the app's main screen.
- **In the web interface:** use the **Port Switching** card (**Turn On** or **Turn Off**).
- **Over HTTPS** (send the access code with every request, see [Web Interface and API](#web-interface-and-api)):

```bash
# turn port switching off (use enabled=true to turn it back on)
curl -k -X POST -H 'X-Access-Code: 123456' -d 'enabled=false' https://your-device-ip:9093/api/switchport
```

`GET /api/status` includes `switchPortEnabled`.

### What changes when it is off

- After boot the app enables Wireless Debugging and checks that Android kept it enabled. It then looks up the Wireless Debugging port, for display only. The boot run then ends and the recovery described below takes over. The status line reads `Success - wireless debugging enabled (port switch off)`. The lookup never changes the port and never changes whether the boot counts as successful.
- **Save & Switch** is disabled and **Switch Now** is hidden in the web interface, and `/api/switch` returns `success: false` without doing anything. **Save Port** still stores the target port for when switching is turned back on.
- Turning the setting off does not undo a switch that has already happened. ADB stays on the target port until `adbd` restarts, for example on reboot.
- On TCL devices, the step that applies the `AUTO_START` permission when the service starts connects to the target port, so it may not complete while port switching is off.

### Recovery after network changes

With port switching off, the app keeps working after the boot run. It watches for Wi-Fi, Ethernet and VPN changes, for wireless debugging being turned off, and for the service starting. Every 4 minutes it also does a slow check. Each time it checks that wireless debugging is on and that its port still answers. If not, it turns wireless debugging back on and looks for the new port, because Android picks a new one every time.

- **Port switching on is unchanged.** None of this is registered and nothing new runs.
- **A new network may need approval.** Android can ask on the device whether to allow wireless debugging on this network. Until you allow it, Android turns the setting off again. The app writes the setting once per run, reports `Failed - Android turned wireless debugging off again. A new network may need approval on the device`, and tries again only after the next network event or service start. It never loops.
- **Find Port**, the small button in the **Wireless Debugging Port** row of the web interface, or `POST /api/findport`, starts the same check by hand. It is only available with port switching off.
- **VPN support is best effort and untested.** A VPN address counts as a network change and is accepted as a `Host` name for the web interface. It is the last choice when looking for the ADB port, so it never replaces a Wi-Fi or Ethernet address.
- The result goes to the log. A port that was found shows in the **Wireless Debugging Port** row, and a failed run shows `Not found` there. `GET /api/status` has `lastReconcile` and `lastReconcileAt`.

### The Wireless Debugging Port row

The **Wireless Debugging Port** row in the System Status box of the web interface shows the port ADB is on, or the last port the app knew about:

| The row shows | Meaning |
|---|---|
| `Discovery in progress` | The boot configuration, or a manual switch, is running and no port answers yet |
| A port number | That port accepts connections now. With port switching on this is normally your target port; with it off it is the Wireless Debugging port |
| `<port> (not responding)` | The app knows this port, but nothing is answering on it now. The number is kept so you can see what it was |
| `Not found` | The last run failed and no port the app knows about answers. An older port number is not shown, because it is almost never the right one |
| `Not discovered yet` | Nothing has run since install |

The page checks every 5 seconds, so it can take a few seconds to catch up. The same information is in `GET /api/status` as `currentPort`, `portState` and `lastKnownPort` (see [API.md](API.md)).

## Web Interface and API

The web interface (`https://your-device-ip:9093`) and the HTTPS API need a 6-digit **access code**. The device generates it and shows it on the app's main screen. **Generate new code** on that screen replaces it and logs out every browser and script.

- **Browser:** enter the code on the login page. The browser stays logged in for a year, or until you log out or generate a new code.
- **Scripts:** send the code in an `X-Access-Code` header, or log in once with `POST /api/login` and reuse the session cookie.

```bash
curl -k -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/status
```

Wrong codes are rate limited. Five wrong codes from one address lock that address out for a minute, and each further lockout doubles the wait, up to an hour. Every endpoint, with examples, is documented in [API.md](API.md).

Good to know:

- Use the device's IP address in the URL. Requests that use another hostname, or that come through a reverse proxy, are refused. Any other numeric address the device has is accepted too, including a VPN address such as Tailscale.
- The server uses HTTPS with a self-signed certificate, so the code is encrypted on the network, but nothing vouches for the certificate. Your browser warns once, and `curl` needs `-k`. Use it on a network you trust.
- To keep the web server off, turn off **Enable Web Interface on Boot** on the app's main screen.

### Light and dark theme

The web interface follows your browser's light or dark setting. The button at the top right of the page switches between **Auto** (follow the browser), **Light** and **Dark**. The browser remembers the choice for this address, and it applies to the login page too. The choice is stored in the browser only, not on the device.

### Upgrading from 0.4.x

The web interface and the API are now HTTPS only.

1. Use `https://your-device-ip:9093`. The certificate is self-signed, so the browser warns once; accept it.
2. Scripts and Home Assistant REST setups need `https://` and must accept the self-signed certificate (`curl -k`).
3. The certificate is made on first start and kept. It is made again only when the device gets an address it does not name, or when it is about to expire. The browser warns again then.

### Upgrading from a version without the access code

1. Open the app once and note the access code on its main screen.
2. Add the code to every script, Home Assistant setup or other tool that calls the API (the `X-Access-Code` header).
3. `/api/switch` and `/api/test` now require `POST`. They used to accept `GET`.
4. `/api/webserver` now requires `enabled=true` or `enabled=false`. It used to treat a missing value as `true`.
5. Call the device by its IP address, not by a hostname.

## Home Assistant (ESPHome)

The app can show up in Home Assistant as an ESPHome device. Home Assistant then shows whether wireless ADB is on, which port it is on, whether the last boot setup worked and when, and how often it has failed. It is **off by default**: with it off nothing listens, nothing is advertised and nothing is recorded.

- **Turn it on** with the **Home Assistant (ESPHome)** switch on the app's main screen, or with **Enable** on the **Server** row of the ESPHome box in the web interface (the **ESPHome** button at the top of the page opens it).
- **The port** is 6053 when it is free. If another program holds it (for example another ESPHome app on the same device), the app uses the next free port up to 6072. The web interface shows the port really in use. A device added to Home Assistant by hand needs that port.
- **The connection is encrypted.** Home Assistant asks for an encryption key. The ESPHome box in the web interface shows it (Show, Copy) and can make a new one (Regenerate key, which disconnects Home Assistant until it has the new key).
- **Controls are a second opt-in.** *Run setup now* is always offered. The other controls (switch port, find port, request the Secure Settings permission, port switching and target port) appear only after you turn on **Control** in the ESPHome box (or the matching switch on the app's main screen).

The full guide, the entity list and troubleshooting are in [docs/esphome.md](docs/esphome.md). The HTTP routes are in [API.md](API.md).

## Troubleshooting
### Pairing fails
If pairing fails please open an issue and include your device, version, logs from the web-based gui and/or ADB logs:
```
adb logcat "adbd:V ADBAutoEnable:V *:S"
```

### Boot Configuration Not Running

Check logs in the web UI at `https://device-ip:9093` or via ADB:

```bash
adb logcat "adbd:V ADBAutoEnable:V *:S"
```

Look for:
- `"Boot event detected, starting ADB configuration service immediately..."`
- `"Step 0: Immediately enabling wireless debugging setting..."`
- `"Waiting for WiFi connection..."`
- `"Successfully configured ADB on port 5555!"`

Without the Secure Settings permission, step 0 is skipped and the log says so instead (see [Secure Settings Permission](#secure-settings-permission)).

### Port 5555 Unreachable After the Device Sleeps

If `adb connect your-device-ip:5555` works after a reboot but fails after the device has been asleep or in standby for a few hours, the device is most likely powering down its network stack. The app only configures ADB at boot, it does not change the device's power policy.

Wake the device (for example with the remote), then try again:

```bash
adb connect your-device-ip:5555
```

If it connects after waking, try these:

1. Disable any battery, energy-saving or background-restriction setting for the system network components and this app (on some Android TV builds this is under **Settings → Apps** or **Settings → Device Preferences → Power/Energy**).
2. Disable any Wi-Fi power-saving or "turn off Wi-Fi in standby" option if your device has one.
3. If your device supports it, use wired Ethernet for the connection you use to reach 5555, and keep Wi-Fi connected so wireless debugging can still start at boot.

### Web Server Not Accessible

The web server runs on port 9093 in a foreground service. If you can't access it:

1. Check that the service is running:
   ```bash
   adb shell dumpsys activity services | grep AdbConfigService
   ```
2. Verify the device IP address on the main app screen.
3. Ensure you are accessing from the same network subnet: `https://device-ip:9093`. The web server speaks HTTPS only, so an `http://` address does not work, and the browser warns once about the self-signed certificate.
4. `403 Unrecognized Host header` means the URL uses a hostname or an IP that is not the device's current IP. Use the IP address shown on the main app screen.
5. `401` means the access code is missing or wrong. The code is on the app's main screen. After a `429`, wait the number of seconds in the message or the `Retry-After` header.

##  How It Works

1. **One-Time Pairing**: App pairs with itself via localhost, storing authentication keys.
2. **Permission Request**: After pairing, the app asks for `WRITE_SECURE_SETTINGS` through local ADB. Whether the device grants it is shown in the web interface (see [Secure Settings Permission](#secure-settings-permission)).
3. **Boot Activation**: On device boot, `BootReceiver` instantly launches `AdbConfigService` to satisfy Android 14+ foreground service launch rules.
4. **Early Setting Enforcement**: With the permission, writes `adb_wifi_enabled = 1` to `Settings.Global` before any network or sleep delays. Without it, this step is skipped.
5. **Stabilization & Network Wait**: Service waits for an active Wi-Fi/Ethernet IP and allows a 30-second system stabilization period.
6. **Port Discovery**: Discovers the randomized ADB port using mDNS or a 64-thread parallel socket sweep (`32768–60999`). Skipped when port switching is turned off, except for a lookup (mDNS, then the port scan) that only feeds the **Wireless Debugging Port** row.
7. **Self-Connection & Switch**: Connects to the local ADB daemon (127.0.0.1 loopback -> device LAN IP fallback) and sends the tcpip:<target_port> command. Skipped when port switching is turned off.
8. **Done!**: ADB is available on your target port for external connections!

With port switching off, steps 6 and 7 are skipped and the app keeps watching for network changes instead (see [Recovery after network changes](#recovery-after-network-changes)).

## Technical Details

###  Project Structure

```text
adb-auto-enable/
├── app/src/main/java/com/tpn/adbautoenable/
│   ├── MainActivity.java          # Shows the web UI address, access code and on-device switches
│   ├── AdbConfigService.java      # Foreground service executing boot sequence
│   ├── BootReceiver.java          # Instant boot broadcast receiver
│   ├── AdbHelper.java             # Wire protocol implementation & port switcher
│   ├── NetworkUtils.java          # Live IP resolution & connectivity checks
│   ├── AccessControl.java         # Access code, sessions and brute-force limits
│   ├── PrefsAccessStore.java      # Stores the access code and session hashes
│   ├── RequestGuard.java          # Host, Origin and request size checks
│   ├── TlsWebServer.java          # HTTPS server the web interface runs on
│   ├── TlsIdentity.java           # Self-signed certificate: made once, kept, renewed when needed
│   ├── Reconcile*.java            # Recovery after network changes (port switching off)
│   └── WebServer.java             # NanoHTTPD web server, API and live logs
├── app/src/main/assets/web/       # Web UI served by WebServer (index.html, login.html, style.css, app.js, esphome.js, login.js, session.js, theme.js)
├── app/src/main/AndroidManifest.xml
├── app/src/main/java/com/tpn/adbautoenable/esphome/   # Home Assistant (ESPHome) server, entities, encryption and mDNS
├── API.md                         # HTTP API reference
├── docs/esphome.md                # Home Assistant (ESPHome) user guide
├── docs/design/esphome.md         # Design note for the ESPHome feature
└── README.md
```

Authentication keys are generated locally and stored in `/data/data/com.tpn.adbautoenable/files/`.

### Boot Process Flow

```text
LOCKED_BOOT_COMPLETED / BOOT_COMPLETED → BootReceiver
  ↓
Start AdbConfigService Foreground Service (Immediate)
  ↓
Start Web Server (port 9093)
  ↓
Step 0: Write adb_wifi_enabled = 1 immediately (only with the Secure Settings permission)
  ↓
Step 1: Wait for WiFi connection (up to 60s)
  ↓
Step 2: Wait for system stabilization (30s)
  ↓
No permission and Wireless Debugging off? Stop with a clear status, no retries
  ↓
Port switching off? Confirm Wireless Debugging stayed enabled, look up its port for display, then end the boot run (recovery takes over)
  ↓
Step 3: Discover randomized ADB port (mDNS → 64-thread socket sweep fallback)
  ↓
Step 4: Connect to ADB daemon (127.0.0.1 loopback → Device LAN IP fallback)
  ↓
Send tcpip:<target_port> command
  ↓
Success! (with 3 retry attempts if needed)
```

## Acknowledgments

- Google, for forcing my hardware to update consequently creating this mess
- [This Home Assistant Issue](https://github.com/home-assistant/core/issues/148359)
- Uses [NanoHTTPD](https://github.com/NanoHttpd/nanohttpd) for embedded web server
- Uses [libadb-android](https://github.com/MuntashirAkon/libadb-android) for ADB protocol implementation
