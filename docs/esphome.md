# Home Assistant (ESPHome)

ADB Auto-Enable can appear in Home Assistant as an ESPHome device. It is not an ESP board: the app speaks the ESPHome native API and announces itself on the network, so Home Assistant treats it like one.

It is **off by default**. With it off the app opens no port, makes no network announcement and records nothing extra. Boot setup, the ADB target port and the web interface on port 9093 work the same either way.

## Turn it on

- On the device: switch **Home Assistant (ESPHome)** on the app's main screen.
- In the web interface: open the **ESPHome** box (the button at the top right) and turn the feature on.

Turning the feature off closes the port and removes the network announcement.

## Add it to Home Assistant

1. The device should appear in Home Assistant under **Settings → Devices & services** as a discovered ESPHome device named `adb-auto-enable-` followed by six characters. Add it.
2. Home Assistant asks for the **encryption key**. Open the ESPHome box in the web interface, press **Show** (or **Copy**) and paste the key into Home Assistant. The key is shown for 60 seconds at most.
3. If nothing is discovered, add an ESPHome device by hand with the device's IP address and the **port shown in the ESPHome box**.

The key is only ever shown in the web interface. If you turned the web interface off, turn it on again to read the key.

## The port

The app prefers port **6056**. If another program holds it, the app uses the first free port from 6057 up to 6075 (20 ports in all). This happens when another ESPHome app, such as Stream Viewer or DisplayLauncher, runs on the same device. A debug and a release build of this app on one device also compete for 6056.

Each of these ESPHome apps has its own default port, so several of them on one device do not take each other's port when they start in a different order: Glasshouse 6053, DisplayLauncher 6054, Stream Viewer 6055, ADB Auto Enable 6056. Before this change the app started at 6053. The fallback to the next free port is kept for anything else that holds the port.

- The port really in use is shown in the ESPHome box and in `GET /api/esphome/status`. While the server is not running the box shows 6056, the preferred port.
- Every start begins at 6056 again. Nothing is remembered.
- A device added to Home Assistant **by hand** keeps the port it was given. If the port changes, give Home Assistant the new one. Whether Home Assistant follows a changed port for a discovered device has not been checked yet.

## The key

- **Show** and **Copy** read the key from the device on request. The page does not keep it.
- **Regenerate key** saves a new key and disconnects every client. Home Assistant stays disconnected until it has the new key. The button needs a second press to confirm.
- A wrong key is refused. Release builds accept encrypted connections only.

## What Home Assistant shows

These are always available while the feature is on.

| Entity | Kind | Meaning |
|---|---|---|
| Wireless debugging | binary sensor | Wireless debugging is on |
| ADB on target port | binary sensor | The target port answers |
| Boot setup problem | binary sensor | The last boot setup failed. Unavailable until a run was recorded |
| Paired | binary sensor (diagnostic) | The app is paired with the device's wireless debugging |
| Secure Settings permission | binary sensor (diagnostic) | `WRITE_SECURE_SETTINGS` is granted |
| ADB port | text sensor | The port ADB is reachable on. Unavailable when none is found |
| Boot setup runs | sensor (diagnostic) | Boot setups since the feature was first turned on |
| Boot setup failures | sensor (diagnostic) | Failed boot setups since then |
| Uptime | sensor (diagnostic) | Time since the device booted |
| Last boot result | text sensor | How the last boot setup ended |
| Last boot run | text sensor | When it ended, as an ISO 8601 UTC time |
| Last failure reason | text sensor | A fixed reason, never free text |
| Port state | text sensor (diagnostic) | `unknown`, `discovering`, `discovered`, `switched` or `failed` |
| Last recovery | text sensor (diagnostic) | The last automatic recovery result |
| Android version | text sensor (diagnostic) | Android release and API level |
| Run setup now | button | Runs the boot setup now, the same as `POST /api/test` |

Notes:

- **ADB port is a text sensor** on purpose. Home Assistant keeps the raw number of a numeric ESPHome sensor and some views show `5555.0`. A text sensor shows `5555`. If you used an earlier build, delete the old numeric "ADB port" entity, which shows as unavailable.
- **Counts start** when the feature is first turned on, because the app only records runs while it is on.
- **Time is text** because a numeric sensor holds epoch seconds with only about two minutes of precision.
- Home Assistant keeps entities that were removed as unavailable. Delete them by hand if you want them gone.

## Controls

Controls are a second opt-in. They are listed only while **Allow control from Home Assistant** is on, and changing that setting makes Home Assistant reconnect and read the list again.

| Entity | Kind | Does |
|---|---|---|
| Switch port now | button | Switches ADB to the target port. Refused while port switching is off or a port configuration runs |
| Find port now | button | Looks for the wireless debugging port. Refused while port switching is on, within 5 seconds of the last find, or while a port configuration runs |
| Request Secure Settings permission | button | Asks for the permission again |
| Port switching | switch | Turns port switching on or off. Disabled by default in Home Assistant |
| Target port | number, 1 to 65535 | Sets the target port. Disabled by default in Home Assistant |

Each button ignores a second press for 30 seconds. A value out of range, or a fraction for the port, is refused and nothing is saved. Run setup now works whenever the feature is on, with controls off too.

Not offered, on purpose: reset pairing, the web interface switch, regenerating the access code or the key, a raw wireless debugging on/off switch, and pairing.

## Security

- The port is open to your local network. The key is the only protection, so keep it secret. Home Assistant stores it in plain text.
- That is why controls beyond Run setup now are a separate opt-in, and why port switching and the target port start disabled in Home Assistant.
- The key never goes to logs or status answers. It leaves the device only through `GET /api/esphome/key`, which needs the access code and is sent over HTTPS with `Cache-Control: no-store`.

## Troubleshooting

- **Not discovered:** add it by hand with the device IP, the port from the ESPHome box and the key.
- **Invalid key:** copy the key again. After **Regenerate key** Home Assistant needs the new one.
- **Not on port 6056:** another program holds it. Use the port shown in the ESPHome box.
- **Entities not updating:** the app pushes changes about once a second, and probes of the target port at most every 15 seconds.

See [API.md](API.md) for the routes and [design/esphome.md](design/esphome.md) for the design.