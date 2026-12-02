<div align="center">
  
# 🔧 adb-auto-enable

[![GitHub stars](https://img.shields.io/github/stars/mouldybread/adb-auto-enable.svg?style=social)](https://github.com/mouldybread/adb-auto-enable)
[![GitHub release](https://img.shields.io/github/v/release/mouldybread/adb-auto-enable?style=flat-square)](https://github.com/mouldybread/adb-auto-enable/releases)
[![GitHub All Releases](https://img.shields.io/github/downloads/mouldybread/adb-auto-enable/total?style=flat-square)](https://github.com/mouldybread/adb-auto-enable/releases)
[![GitHub license](https://img.shields.io/github/license/mouldybread/adb-auto-enable?style=flat-square)](https://github.com/mouldybread/adb-auto-enable/blob/main/LICENSE)
[![GitHub issues](https://img.shields.io/github/issues/mouldybread/adb-auto-enable?style=flat-square)](https://github.com/mouldybread/adb-auto-enable/issues)

</div>



**Automatically enable wireless ADB debugging and switch to your chosen port (default 5555) on every boot, no root required!**

Android 14 introduces enhanced ADB security which disables and randomises the port used after sleep/reboot, breaking automation setups. Auto ADB Enable automatically re-enables wireless ADB, maintaining remote access for non-interactive devices.

> [!WARNING]
> **SECURITY WARNING:** This application enables Android Debug Bridge (ADB) on your configured port (default 5555), which provides remote access to your device with full system privileges. While ADB connections require RSA key authentication (users must accept the connection on first pairing), **once a computer is authorized, it has permanent unrestricted access** to install applications, access all data, execute shell commands, and take complete control of your device without further prompts. Additionally, the RSA authentication prompt is vulnerable to overlay attacks where malicious apps can trick users into authorizing connections. **This app should ONLY be used on isolated or trusted networks** (such as a home network behind a firewall with no port forwarding) and **NEVER on public WiFi, guest networks, or any network you do not fully control**. Exposing ADB to the internet or untrusted networks can result in complete device compromise if an attacker gains authorization, either through social engineering, overlay attacks, or physical access to previously paired computers. Use this tool only on devices you own and ensure your network is properly secured with a firewall blocking external access.

<p align="center">
  <img src="gui2.png" alt="GUI Description" width="700">
</p>

## Quick Start

### Requirements:

- Android 14+ (tested on Chromecast with Google TV and modern Android builds)
- A Wi-Fi connection: It may be possible to use an unrouted routed wifi connection to start the service, see issue [#24](https://github.com/mouldybread/adb-auto-enable/issues/24)
- WRITE_SECURE_SETTINGS: The app needs this permission and grants it to itself. Some OEM builds block this, so the grant fails or doesn't persist. See issue [#25](https://github.com/mouldybread/adb-auto-enable/issues/25).
- Users must approve Android's "allow wireless debugging on this network" prompt once, with "Always allow on this network". Without it, the boot-time enable is reverted.
  
### 1. Installation

Download and install the APK from [Releases](https://github.com/mouldybread/adb-auto-enable/releases), or build from source:

```bash
git clone [https://github.com/mouldybread/adb-auto-enable.git](https://github.com/mouldybread/adb-auto-enable.git)
cd adb-auto-enable
./gradlew assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

> [!IMPORTANT]
> **First-Time Installation Note:** After installing the APK, you **must open the app on your device once** (via *Settings → Apps → See All Apps → ADB Auto-Enable*) to start the background web server before you can access `http://your-device-ip:9093`.

### 2. Initial Pairing

1. Navigate to `http://your-device-ip:9093` in a browser.
2. On your Android device:
   - Go to **Settings → Developer Options → Wireless Debugging**
   - Tap **"Pair device with pairing code"**
3. Keep the "Pair device with pairing code" screen open on your device. Enter the **pairing code** and **pairing port** into the web interface.
4. Click **"Pair Device"**.

### 3. Verify Setup

1. (Optional) Click **"Switch Target Port Now"** in the web interface to test the configuration manually.
2. (Optional) Wait 30 seconds and check status — should show "✓ Available".
3. Reboot your device and wait 30-60 seconds (service initialization + 30s system stabilization delay), then connect to your configured port:

```bash
adb connect your-device-ip:5555
```

## Port Switching (Optional)

By default the app switches ADB to a fixed TCP port (5555 unless you change it) after every boot, so `adb connect your-device-ip:5555` always works. If you only want Wireless Debugging enabled at boot, and are happy to use its own port, you can turn port switching off.

| | Port switching on (default) | Port switching off |
|---|---|---|
| Wireless Debugging enabled at boot | Yes | Yes |
| Port discovery and `tcpip` switch | Yes | No |
| Connect with | `adb connect your-device-ip:5555` (or your target port) | `adb connect your-device-ip:<port>`, using the port shown under **Settings → Developer Options → Wireless Debugging** |

Android picks a new Wireless Debugging port at random, so with switching off you need to read the current port from the device.

### Changing the setting

- **On the device:** use the **Switch ADB to legacy TCP port on boot** switch on the app's main screen.
- **In the web interface:** use the **Legacy ADB Port Switching** card.
- **Over HTTP:**

```bash
# turn port switching off (use enabled=true to turn it back on)
curl -X POST -d 'enabled=false' http://your-device-ip:9093/api/switchport
```

`GET /api/status` includes `switchPortEnabled`.

### What changes when it is off

- After boot the app enables Wireless Debugging, checks that Android kept it enabled, and stops. The status line reads `Success - wireless debugging enabled (port switch off)`.
- **Save & Switch** and **Switch Target Port Now** are disabled in the web interface, and `/api/switch` returns `success: false` without doing anything. **Save Port** still stores the target port for when switching is turned back on.
- Turning the setting off does not undo a switch that has already happened. ADB stays on the target port until `adbd` restarts, for example on reboot.
- On TCL devices, the step that applies the `AUTO_START` permission when the service starts connects to the target port, so it may not complete while port switching is off.

## Troubleshooting
### Pairing fails
If pairing fails please open an issue and include your device, version, logs from the web-based gui and/or ADB logs:
```
adb logcat "adbd:V ADBAutoEnable:V *:S"
```

### Boot Configuration Not Running

Check logs in the web UI at `http://device-ip:9093` or via ADB:

```bash
adb logcat "adbd:V ADBAutoEnable:V *:S"
```

Look for:
- `"Boot event detected, starting ADB configuration service immediately..."`
- `"Step 0: Immediately enabling wireless debugging setting..."`
- `"Waiting for WiFi connection..."`
- `"Successfully configured ADB on port 5555!"`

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
3. Ensure you are accessing from the same network subnet: `http://device-ip:9093`.

##  How It Works

1. **One-Time Pairing**: App pairs with itself via localhost, storing authentication keys.
2. **Auto-Grant Permission**: After pairing, the app automatically grants itself `WRITE_SECURE_SETTINGS` permission via local ADB.
3. **Boot Activation**: On device boot, `BootReceiver` instantly launches `AdbConfigService` to satisfy Android 14+ foreground service launch rules.
4. **Early Setting Enforcement**: Writes `adb_wifi_enabled = 1` to `Settings.Global` before any network or sleep delays.
5. **Stabilization & Network Wait**: Service waits for an active Wi-Fi/Ethernet IP and allows a 30-second system stabilization period.
6. **Port Discovery**: Discovers the randomized ADB port using mDNS or a 64-thread parallel socket sweep (`32768–60999`). Skipped when port switching is turned off.
7. **Self-Connection & Switch**: Connects to the local ADB daemon (127.0.0.1 loopback -> device LAN IP fallback) and sends the tcpip:<target_port> command. Skipped when port switching is turned off.
8. **Done!**: ADB is available on your target port for external connections!

## Technical Details

###  Project Structure

```text
adb-auto-enable/
├── app/src/main/java/com/tpn/adbautoenable/
│   ├── MainActivity.java          # Shows the web UI address and on-device switches
│   ├── AdbConfigService.java      # Foreground service executing boot sequence
│   ├── BootReceiver.java          # Instant boot broadcast receiver
│   ├── AdbHelper.java             # Wire protocol implementation & port switcher
│   ├── NetworkUtils.java          # Live IP resolution & connectivity checks
│   └── WebServer.java             # NanoHTTPD web server, API and live logs
├── app/src/main/assets/web/       # Web UI served by WebServer (index.html, style.css, app.js)
├── app/src/main/AndroidManifest.xml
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
Step 0: Write adb_wifi_enabled = 1 immediately
  ↓
Step 1: Wait for WiFi connection (up to 60s)
  ↓
Step 2: Wait for system stabilization (30s)
  ↓
Port switching off? Confirm Wireless Debugging stayed enabled, then stop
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
