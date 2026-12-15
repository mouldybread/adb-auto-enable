# ESPHome integration: server note (CP2)

The design note is `esphome.md`, the message facts are in `esphome-protocol.md`. This note records what the server does and where it follows android-stream-viewer (`esphome/server/EsphomeServer.kt`, `PortFallback.kt`, `supervisor/`), which was read for this checkpoint.

## Versions re-read for CP2

On 16 December 2026 the latest ESPHome release is still 2026.11.3 (10 December) and the latest `aioesphomeapi` is still 46.34.0 (7 December). The server answers with API version 1.19 and ESPHome version 2026.11.3. Both are checked against a real Home Assistant in CP9.

## What the server does

- Binds the first free port from 6053 (`PortFallback`, 20 ports). Every start begins at 6053. Only a bind failure moves on; any other failure is thrown. When all 20 are busy the error says `All ports 6053 to 6072 are busy`.
- `getPort()` is the port really bound, or 6053 when the server is not running. A warning is logged when the port is not 6053.
- One accept thread and one thread for each client. Limits, the same as Stream Viewer: at most 4 clients, 30 seconds for each read until the hello, 120 seconds of silence after it (Home Assistant pings every 20 seconds). The timeouts are per read, so a client that sends one byte at a time can hold a slot; with 4 slots and a local network that is accepted.
- Before the hello only a `HelloRequest` is accepted; anything else closes the connection. A second hello closes it. Frames are limited to 64 KiB. Unknown message ids are ignored.
- When the server ends a connection it shuts down its own side first and reads what the client still sends for up to 200 ms (at most 64 KiB) before it closes, as Stream Viewer does, so that what was written is not lost to a reset.
- Answers: Hello, DeviceInfo, Ping, DeviceCapabilities (empty), ListEntities (only the done message, there are no entities yet), SubscribeStates (nothing to send), Disconnect.
- Plaintext only when the caller allows it: debug builds (`FLAG_DEBUGGABLE`) and the tests. Otherwise every connection is closed at once, because encryption comes in CP6. Stream Viewer answers a plaintext client in a release build with ESPHome's "Bad indicator byte" reject frame, so that Home Assistant says the device needs encryption; that needs the Noise frame code and is done in CP6. `api_encryption_supported` is false until then.
- `server_info` is `adb-auto-enable`. The device info has the name, the MAC, ESPHome version 2026.11.3, `Build.MODEL`, `Build.MANUFACTURER` (cut to 20 bytes) and the friendly name `ADB Auto Enable`. This differs from Stream Viewer, which uses fixed strings ("Android app" and its own name) and never reports the hardware; here the real model is shown on purpose, so that several TVs can be told apart. It has no compilation time and no project name or version, because this is not an ESPHome build. How Home Assistant shows the device with these is checked in CP9.

## Identity

The name `adb-auto-enable-` plus 6 random hex digits (Stream Viewer: 4) and a random locally administered, unicast MAC are made at the first start of the server and kept in `ADBAutoEnablePrefs` (`esphome_device_name`, `esphome_mac`). A stored value that does not look right is made again. The steps share one process-wide lock. They run on the supervisor thread, never on the main thread.

## Supervisor

Starts the server on its own thread. A failed start is tried again after 5, 10, 20, 40 and 80 seconds, as Stream Viewer does (five retries, then the periodic check); here it then tries every 60 seconds. While the server runs it is checked every 60 seconds and started again if it died. `stop()` wakes it at once.

## Wiring

`AdbConfigService.onStartCommand` calls `EsphomeHost.sync()` after `reconcileExecutor.sync()` and before the boot block, and `onDestroy` calls `EsphomeHost.stop()`. It is before the boot block, not after the boot thread starts, because that block returns early in two cases and a call after it would be skipped at those boots. The call only reads one boolean and, when the feature is on, creates the supervisor thread; it never blocks, and it catches everything. Off: nothing starts. On: the supervisor starts. Stopping happens on a separate thread so the service thread never waits. The notification text is not changed in this checkpoint.

## CI

The `esphome-interop` job in `ci.yml` installs `aioesphomeapi==46.34.0` into a virtual environment (the runner's own Python 3, so no extra action is added) and runs `EsphomeInteropTest`, which starts the real server on the JVM and runs `app/src/test/python/esphome_client.py` against it. A check step fails the job when the number of tests that ran is not 2 or when any was skipped, failed or errored. In the normal unit test run these two tests are skipped, because `ESPHOME_INTEROP` is not set.

## Not done in CP2

Entities and state (CP3), controls (CP4), encryption and the reject frame for plaintext (CP6), the mDNS record (CP7), the page, routes and the notification text (CP8). Nothing reaches the server from outside a debug build until the setting can be switched on, which needs CP8 or a manual edit of the preferences.
