# ESPHome integration: server note (CP2)

The design note is `esphome.md`, the message facts are in `esphome-protocol.md`. This note records what the server does and the choices that are ours.

## Versions re-read for CP2

On 16 December 2026 the latest ESPHome release is still 2026.11.3 (10 December) and the latest `aioesphomeapi` is still 46.34.0 (7 December). The server answers with API version 1.19 and ESPHome version 2026.11.3. Both are checked against a real Home Assistant in CP9.

## What the server does

- Binds the first free port from 6053 (`PortFallback`, 20 ports). Every start begins at 6053. Only a bind failure moves on; any other failure is thrown. When all 20 are busy the error says `All ports 6053 to 6072 are busy`.
- `getPort()` is the port really bound, or 6053 when the server is not running. A warning is logged when the port is not 6053.
- One accept thread, one thread for each client, at most 4 clients (ours). A client that has not said hello within 10 seconds is closed (ours); after the hello a client that sends nothing for 90 seconds is closed (ours; Home Assistant pings about every 20 seconds).
- Before the hello only a `HelloRequest` is accepted; anything else closes the connection. A second hello closes it. Frames are limited to 64 KiB. Unknown message ids are ignored.
- Answers: Hello, DeviceInfo, Ping, DeviceCapabilities (empty), ListEntities (only the done message, there are no entities yet), SubscribeStates (nothing to send), Disconnect.
- Plaintext only when the caller allows it: debug builds (`FLAG_DEBUGGABLE`) and the tests. Otherwise every connection is closed at once, because encryption comes in CP6. `api_encryption_supported` is false until then.
- `server_info` is `adb-auto-enable`. The device info has the name, the MAC, ESPHome version 2026.11.3, `Build.MODEL`, `Build.MANUFACTURER` (cut to 20 bytes) and the friendly name `ADB Auto Enable`. It has no compilation time and no project name or version, because this is not an ESPHome build. How Home Assistant shows the device with these is checked in CP9.

## Identity

The name `adb-auto-enable-` plus 6 random hex digits and a random locally administered MAC are made at the first start of the server and kept in `ADBAutoEnablePrefs` (`esphome_device_name`, `esphome_mac`). A stored value that does not look right is made again. The steps share one process-wide lock. They run on the supervisor thread, never on the main thread.

## Supervisor

Starts the server on its own thread. A failed start is tried again after 5, 10, 20, 40 and 80 seconds and then every 60 seconds. While the server runs it is checked every 60 seconds and started again if it died. `stop()` wakes it at once.

## Wiring

`EsphomeHost` reads `esphome_enabled`. Off: nothing starts. On: the supervisor starts. Stopping happens on a separate thread so the service thread never waits.

## CI

The `esphome-interop` job in `ci.yml` installs `aioesphomeapi==46.34.0` into a virtual environment (the runner's own Python 3, so no extra action is added) and runs `EsphomeInteropTest`, which starts the real server on the JVM and runs `app/src/test/python/esphome_client.py` against it. A check step fails the job when the number of tests that ran is not 2 or when any was skipped, failed or errored. In the normal unit test run these two tests are skipped, because `ESPHOME_INTEROP` is not set.

## Not done in CP2

Entities and state (CP3), controls (CP4), encryption (CP6), the mDNS record (CP7), the page and routes (CP8). Nothing reaches the server from outside a debug build until the setting can be switched on, which needs CP8 or a manual edit of the preferences.
