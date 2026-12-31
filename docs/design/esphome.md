# ESPHome integration: design note

Status: CP9. The full plan, with the checkpoints CP0 to CP9, is in the description of the pull request from `feature/esphome-integration` into `main` (#82). Checkpoint branches are named `feature/esphome-integration-cpN-<name>`, are made from `feature/esphome-integration`, and each has its own pull request into it. CP4 (the controls) is described in the section 'Controls (built in CP4)', CP6 (the encryption) in 'Encryption (built in CP6)' and CP7 (the mDNS record) in 'Discovery (built in CP7)'. CP5 was dropped.

## Goal

The app speaks the ESPHome native API and advertises itself over mDNS, so Home Assistant finds it as an ESPHome device. It shows the state of wireless ADB (on or off, which port, did the last boot setup work, when, how often has it failed) and offers a few controls. The app is not an ESP device and claims nothing beyond what the protocol needs. Boot setup, the ADB target port (default 5555) and the web interface on 9093 do not change. The feature is off by default.

## Decisions

- Language: Java, same style as the existing code. No Kotlin, no new Gradle plugin, no new dependency.
- `minSdk` stays 34. X25519 is chosen at run time (CP6): the platform (`XDH`) first, then BouncyCastle's raw routine (already a dependency), then a routine written by hand, each checked against the RFC 7748 vectors the first time it is used.
- The key is the ESPHome Noise key: 32 random bytes, base64, `Noise_NNpsk0_25519_ChaChaPoly_SHA256`. No password login (removed from ESPHome in 2026.1.0; message ids 3 and 4 are reserved and never used). Setting the key from a client (ids 124 and 125) is not built.
- The key, the device name and the MAC live in the device-protected preferences file `ADBAutoEnablePrefs`, like the access code.
- Release builds accept encrypted connections only. Plaintext is for debug builds and the CI client. A debug build is told by `ApplicationInfo.FLAG_DEBUGGABLE` at run time, so `buildFeatures.buildConfig` stays off. `app/build.gradle.kts` has no `buildFeatures` block, and the debug build type only sets `applicationIdSuffix`.
- The feature is off by default (`esphome_enabled`). Turning it off closes the port and removes the mDNS record.
- Counts start when the feature is first turned on (decided). The recorder runs only while `esphome_enabled` is true, so with the feature off the boot path writes nothing new.
- Controls: the Run setup now button needs no opt-in. It is listed whenever the feature is on. The other controls (the switch, the number and three buttons that change settings or start work) are listed only while `esphome_controls_enabled` is true. Its default is off (built in CP4). A change of the setting closes the clients so that Home Assistant lists the entities again.
- Not exposed on purpose: Reset pairing, the Web interface switch, the access code and key regeneration, and a raw wireless-debugging on/off switch. A 'Keep ADB enabled' setting and pairing from Home Assistant are follow-ups, not part of this work.
- Secrets never go to logs, status answers or error messages. A client list is never copied with a method that reads the size and then the elements; use `new ArrayList<>(collection)` or hold the lock.

## Licence

This repo is MIT. The sources are android-stream-viewer and DisplayLauncher, which the plan describes as Apache-2.0. The commit history of both was read on 16 December 2026: every commit of android-stream-viewer (100 commits, back to the first commit that created LICENSE) and of DisplayLauncher (all of the commits listed, fewer than 100) is by mouldybread, except a few dependabot dependency bumps, which are not copied. So the copyright holder is the same person and decided to relicense the copied code under MIT. Ported files carry no Apache-2.0 header. The Java port is also a rewrite of Kotlin code, not a file copy.

`EsphomeMdns` in android-stream-viewer is adapted from `EspHomeMdns` in GlassworksHQ/glassworks (MIT). That notice is kept: `THIRD_PARTY_NOTICES.md` (made in CP7) carries it, and `EsphomeMdns.java` here says so in its header.

## Pinned versions

Read on 16 December 2026 from the GitHub releases of the two projects:

| Item | Value |
|---|---|
| ESPHome release followed | 2026.11.3, published 10 December 2026 (the latest release) |
| Server API version in `HelloResponse` | 1.19 |
| CI client | `aioesphomeapi` 46.34.0, published 7 December 2026 (the latest release) |

Why 1.19 and not 1.20 is read from the android-stream-viewer note (`docs/design/esphome.md`, section 'Pinned protocol version'): the bump to 1.20 is one commit on `dev` (`3de1503`, 5 November 2026) after the 2026.11 beta was cut on 4 November, and the `DeviceCapabilitiesResponse` at the 2026.11.3 tag has no `crash_report` field. The number inside the hello handler at the tag was not read there either; CP9 checks it against a real Home Assistant. This note repeats that conclusion; it did not re-derive it.

Read in CP0 from `esphome/components/api/api.proto` at the 2026.11.3 tag:

- `HelloResponse` has fields 1 `api_version_major`, 2 `api_version_minor`, 3 `server_info` (at most 32 bytes), 4 `name` (at most 31). There is no `keepalive_interval` at the tag.
- `DeviceInfoResponse` fields: 2 `name` (31), 3 `mac_address` (17), 4 `esphome_version` (32), 5 `compilation_time` (25), 6 `model` (127), 8 `project_name` (127) and 9 `project_version` (127) (both compiled only with an ESPHome project), 12 `manufacturer` (20), 13 `friendly_name` (120), 19 `api_encryption_supported`. `uses_password` (1) is deprecated and is not sent.
- `ListEntitiesBinarySensorResponse` (id 12) and `BinarySensorStateResponse` (id 21) match the android-stream-viewer note, with `device_id` as a last field.
- `DeviceCapabilitiesResponse` (id 150) stops at field 6 (`sendspin`).

Not read yet, because the file is longer than one read returns: the sensor, text sensor, switch, number and button messages at the tag. CP1 (base messages) and CP3 (entities) read them from the tag before any codec is written. The android-stream-viewer note lists id 16 for `ListEntitiesSensorResponse`; the id of `SensorStateResponse` is read in CP3. The mDNS TXT records and the allowed `network` values were read in CP7, from `esphome/components/mdns/mdns_component.cpp` at the 2026.11.3 tag (see 'Discovery').

## Port rules

- The ESPHome server prefers port 6056. If another program holds it, it tries 6057 and so on up to 6075 (20 ports in all) and uses the first that binds.
- Only the ESPHome server gets this fallback. The ADB target port and the web interface on 9093 never move.
- Every start begins again at 6056. Nothing is remembered.
- Only a bind failure (`BindException`, or a failure caused by one) moves on. Any other failure is thrown at once.
- When all 20 ports are busy the start fails and the supervisor retries (5, 10, 20, 40 and 80 seconds, then a 60 second check).
- The status, the page, the mDNS record and the docs report the port really bound. When the server is not running they report 6056 as the preferred port.
- The mDNS record is made only after a successful bind. A warning (no secrets) is logged when the port is not 6056.
- A Home Assistant entry added by hand keeps the port it was given. Whether Home Assistant follows a changed port from the mDNS record is not verified; CP9 checks it.

## What the app records today

Read in CP0 from `AdbConfigService.java`, `PortStateStore.java` and the Kotlin-free parts of the boot path on `main`:

- `updateStatus(String)` stores only the text: `getPrefs().edit().putString(KEY_LAST_STATUS, status).apply()`. There is no time with it.
- `PortStateStore` stamps the port state with `SystemClock.elapsedRealtime()` (`port_state_at`). That is time since boot, not wall-clock time, and it is not comparable across reboots.
- So the app keeps no wall-clock time for the last boot run, no count of runs, no count of failures and no coded reason. The new `RunRecorder` (CP3) writes them when a run ends: `System.currentTimeMillis()`, a counter for runs and for failures, and a coded reason from a fixed list.
- A run ends in these places: `configureAdbWithRetries()` (success on an attempt, or all attempts failed, or the stop without retry), the catch in the configuration thread, and `recoverIfTargetPortAnswers()` (a failed attempt that is treated as success). CP3 calls the recorder from there. The `reconcile_last_at` clock was not read and is not used.
- `last_status` is free text and some failure texts include an exception message (`Failed - ` plus `e.getMessage()`), so it is never sent as it is.

## Entities

Keys are the FNV-1 hash of a fixed object id. 'Unavailable' means the value is sent as missing. 'Config' and 'diagnostic' are entity categories.

| Object id | Name | Kind | Source or action | Listed when |
|---|---|---|---|---|
| `wireless_debugging` | Wireless debugging | binary sensor | `Settings.Global` `adb_wifi_enabled` | always |
| `adb_target_port` | ADB on target port | binary sensor | probe of the target port | always |
| `boot_problem` | Boot setup problem | binary sensor, problem | `RunRecorder`; unavailable until a run was recorded | always |
| `paired` | Paired | binary sensor, diagnostic | `is_paired` | always |
| `secure_settings` | Secure Settings permission | binary sensor, diagnostic | `WRITE_SECURE_SETTINGS` granted | always |
| `adb_port` | ADB port | text sensor (a number sensor shows as 5555.0 in Home Assistant) | `CurrentPortResolver`; unavailable when -1 | always |
| `boot_runs` | Boot setup runs | sensor, diagnostic, total | `RunRecorder` | always |
| `boot_failures` | Boot setup failures | sensor, diagnostic, total | `RunRecorder` | always |
| `uptime` | Uptime | sensor, diagnostic | `SystemClock.elapsedRealtime()` | always |
| `last_boot_result` | Last boot result | text sensor | `RunRecorder`, coded text | always |
| `last_boot_time` | Last boot run | text sensor | `RunRecorder`, ISO 8601 UTC | always |
| `last_failure` | Last failure reason | text sensor | `RunRecorder`, coded reason | always |
| `port_state` | Port state | text sensor, diagnostic | `PortStateStore` | always |
| `last_recovery` | Last recovery | text sensor, diagnostic | `reconcile_last_outcome` | always |
| `android_version` | Android version | text sensor, diagnostic | `Build.VERSION` | always |
| `run_setup` | Run setup now | button | same code as `POST /api/test` | always, no opt-in |
| `switch_port` | Switch port now | button | `AdbControls.startPortSwitch`, as `POST /api/switch`; refused while port switching is off or another port configuration runs | controls on |
| `find_port` | Find port now | button | `AdbControls.startFindPort`, as `POST /api/findport`; refused while port switching is on, within 5 s of the last find, or while a port configuration runs | controls on |
| `request_permission` | Request Secure Settings permission | button | `AdbControls.requestSecureSettingsPermission`, as `POST /api/permission`, on a worker thread; refused while a port configuration runs or another request is running; `last_boot_result` is not touched | controls on |
| `port_switching` | Port switching | switch, config, disabled by default in Home Assistant | `AdbControls`, as `POST /api/switchport` | controls on |
| `target_port` | Target port | number 1 to 65535, config, disabled by default in Home Assistant | `AdbControls`, as `POST /api/port` | controls on |

A time as ISO text is used because a float sensor holds epoch seconds with about two minutes of precision. Whether a timestamp-class sensor reads better in Home Assistant is an open question.

The port, name and MAC are not entities: the client already has them. Final names are settled in CP3.

## Controls (built in CP4)

The message ids are those of the android-stream-viewer note, which read them from `api.proto` at the 2026.11.3 tag: list switch 17, switch state 26, switch command 33, list number 49, number state 50, number command 51, button command 62. A switch state has `missing_state` at field 4 and a number state at field 3. The number is listed in box mode, not as a slider.

- **Setting.** `esphome_controls_enabled`, in the same device-protected preferences as `esphome_enabled`. Off by default. A missing value, or a value stored as anything but a boolean, counts as off. The state source (`AdbStateSource.controlsEnabled`) is asked every time, so a command sees a change of the setting at once.
- **The list.** The 16 entities of CP3 are always listed. The five controls follow them while the setting is on, in this order: Switch port now, Find port now, Request Secure Settings permission, Port switching, Target port. That is 21 entities. A source written before the controls existed lists none (the interface methods have defaults).
- **Commands that are ignored.** A command that carries a device id (this device has none), names a key that is not an entity of the right kind (a switch command for a number, a button command for a switch, an unknown key), or names a control while the setting is off. A refused command gets no answer, as in Stream Viewer, and is logged without values.
- **Commands that close the connection.** A switch, number or button command that cannot be decoded: cut short, wrong wire type, or a string where a number belongs. This also follows Stream Viewer.
- **Target port.** Accepted only when it is a whole number from 1 to 65535 (`TargetPortRule.fromNumber`; the same range as `POST /api/port`). A fraction, NaN, infinity, zero, a negative number and a number over 65535 are refused and nothing is saved. A float holds every port exactly, so no valid port is lost.
- **Buttons.** Each button has its own limiter: a press that goes through blocks the same button for 30 seconds (`BUTTON_INTERVAL_MS`). That is stricter than the 5 seconds of the find-port route, and it is checked before `AdbControls` is asked. Every action returns at once: a port switch runs on a thread of its own in `AdbControls`, Find port only starts the service (a service start is one of the reconcile triggers), and the permission request, which waits for the device, runs on a worker.
- **One implementation for the web page and Home Assistant.** `AdbControls` holds the code that was in `WebServer`, and there is one instance for the process. So `PortConfigGuard` (boot setup against a manual switch), the one permission request at a time and the find-port interval hold for both entry points together. `PortConfigGuard.isHeld` lets Find port and the permission request ask whether a configuration is running without taking the guard; they are refused while one is. The web routes are not changed by that.
- **A change of the setting.** The state thread (once a second) compares the setting with the value it saw last. When it changed it closes every client, and Home Assistant connects again and lists the new set. The protocol has no message for a changed entity list, and closing is how Stream Viewer does it too. Nothing is closed while the setting stays the same.
- **States.** The switch and the number have a state, read from `AdbControls` (`port_switching` is true when the preference is missing, as in the app). It is pushed once at the subscribe, and a change is pushed at the next tick, at most a second later. A value that cannot be read is sent as missing.

### Where this differs from Stream Viewer

- Stream Viewer pushes the state right after a command from that client. Here the next tick pushes it, up to a second later.
- Stream Viewer ignores a command from a client that has not listed the entities. Here a client that has said hello can send a command; the CP3 Run setup now button already worked this way.
- Stream Viewer compares a SHA-256 digest of the list a client was given with the list the app would give now. Here only the controls setting changes the list, so only the setting is compared.

### Not verified

- That Home Assistant connects again at once, keeps the entities it has, and shows the two config entities as disabled when the server closes the connection after a change of the setting (CP9, with a real Home Assistant).
- The attribute names used by the interop client (`switch_command`, `number_command`, and `min_value`, `max_value` and `step` of the number) were written from memory of aioesphomeapi 46.34.0; the `esphome-interop` job is the first run.
- Nothing for CP4 was built or run on a device at the time of writing; the setting has no control on the web page until CP8.

## Encryption (built in CP6)

The code is in `esphome/noise` (the handshake, the frames, the ciphers) and `EsphomeKeyStore`, `NoiseChannel`, `PlainChannel` and `EsphomeServer` in `esphome`. It is a Java port of Stream Viewer's `Noise.kt` and the encrypted part of its server. Nothing here was built or run when this was written.

- **One port, both kinds.** The first byte of a connection says how it talks: `0x00` is a plaintext frame, `0x01` an encrypted frame. Any other byte closes the connection without an answer. Plaintext is served only when the server is built with `allowPlaintext` (a debuggable build, and the tests). Otherwise a plaintext client gets the reject frame for a bad indicator byte, which a client shows as 'this device needs encryption', and is closed.
- **The handshake.** The client sends its hello as a frame (at most 128 bytes; its content is not read). The server answers with the server hello: the chosen protocol (1), the device name and the MAC address as 12 lower-case hex digits, each followed by a zero byte. The client's next frame is a status byte (0) and the first Noise message. The reply is a status byte (0) and the second message. The prologue is the text `NoiseAPIInit`, the length of the client hello as two bytes, and the client hello; the server hello is not part of it.
- **After the handshake.** A message is a 16-bit type, a 16-bit size (both big-endian, not varints) and the payload, encrypted as one frame of at most 32768 bytes. Each direction has its own key and counter. A frame that fails its check does not move the counter, and a failed frame closes the connection. A message that is longer than its frame, or shorter than its header, also closes it.
- **Reject frames.** A frame with a status byte of 1 and a text. The texts are those of Stream Viewer's server, which took them from ESPHome's `api_frame_helper_noise.cpp`; they were not read from ESPHome again in CP6. A wrong key or a changed prologue: 'Handshake MAC failure' (the text clients match to say that the key is wrong). A first byte of `0x00` when plaintext is not allowed: 'Bad indicator byte'. A handshake frame over 128 bytes, or a Noise message that is too short: 'Bad handshake packet len'. An empty frame: 'Empty handshake message'. A status byte other than 0: 'Bad handshake error byte'. The server shuts down its side first and reads for up to 200 ms before it closes, so that a reject frame is not lost to a reset.
- **No usable key.** When there is no key, or it is not 32 bytes, or it is all zeros (the key ESPHome reserves for 'none'), or the supplier throws, no client can use encryption: the connection is closed without an answer, and the device info says `api_encryption_supported` false.
- **The key.** `EsphomeKeyStore` keeps 32 random bytes as base64 under `esphome_noise_key` in `ADBAutoEnablePrefs`. It is made the first time it is asked for, on the supervisor thread when the server is created, so no disk write happens on the main thread. A stored value that is not 32 bytes of base64, or is all zeros, is replaced. `regenerate()` saves the new key before it returns it. The server takes a new copy for each connection and wipes it after the handshake. The key is never logged. Showing the key, and regenerating it with `disconnectClients()`, belong to the web page (CP8).
- **The ciphers.** X25519 comes from the first of three implementations that passes the vectors of RFC 7748 on the running device: the platform (`XDH`, Android 13 and later), BouncyCastle's raw routine, and the TweetNaCl routine written out in Java (the same as Stream Viewer's). ChaCha20-Poly1305 uses the first cipher name that does a round trip on the device: `ChaCha20-Poly1305`, then `ChaCha20/Poly1305/NoPadding`. A new cipher object is made for each frame, because the platform refuses to reuse a key and nonce on one object. The platform check is why the choice is made at run time: the emulator is not available while this is written.
- **Tests.** `X25519Test` runs the RFC vectors (including the 1000-iteration loop) against all three implementations. `NoiseHandshakeTest` uses the known-answer vector of Stream Viewer's test, made with the Python `cryptography` package, and covers a wrong key, a wrong prologue, altered bytes, a point of low order, replay and the frame formats. `EsphomeNoiseTest` talks to the server over sockets with a test client. `EsphomeInteropNoiseTest` (4 tests) runs the real aioesphomeapi client: encrypted with the right key, with a wrong key, without a key, and against a server that allows both.

### Not verified

- That the real aioesphomeapi 46.34.0 raises `InvalidEncryptionKeyAPIError` for a wrong key and `RequiresEncryptionAPIError` for our 'Bad indicator byte' answer. Both exist in the library and are documented for these cases, but the `esphome-interop` job is the first run.
- That `org.bouncycastle.math.ec.rfc7748.X25519.scalarMult` exists with that signature in the bundled BouncyCastle. If it does not, the build fails at that line.
- The platform X25519 and the ChaCha20-Poly1305 cipher name on a real Android device. The JVM unit tests use the JDK's providers. CP9 runs the emulator.
- Home Assistant itself: adding the device with the key, the 'invalid key' message, and a reconnect after the key is regenerated (CP9).

## Discovery (built in CP7)

The code is `EsphomeMdnsRecord` (what the record says), `EsphomeMdns` (puts it on the network with `NsdManager`), `ServiceAdvertiser` (the interface between them and the tests), `MdnsBridge` (joins the supervisor and the advertiser) and a listener on `EsphomeSupervisor`. `EsphomeHost` makes the bridge and attaches it. Nothing here was built or run when this was written.

### What ESPHome publishes

Read on 16 December 2026 from `esphome/components/mdns/mdns_component.cpp` at the 2026.11.3 tag (`compile_records_`), for the service `_esphomelib._tcp` on the API port:

- `friendly_name`, only when it is not empty; `version`; `config_hash`; `mac`; `platform` (ESP8266, ESP32 and so on); `board`.
- `network`: `wifi`, `ethernet` or `thread`. On a device that has both Wi-Fi and Ethernet the value follows the connected interface and is updated when it changes; with no interface connected it keeps the last value.
- `api_encryption` when the device has a key, or `api_encryption_supported` when it has none; both carry `Noise_NNpsk0_25519_ChaChaPoly_SHA256`. A device without a key also publishes `api_provisioning` with the value `zero-psk`.
- Only when built in: `ota_signed`, `project_name` and `project_version`, `package_import_url`.

### What this app publishes

| Record | Value | Note |
|---|---|---|
| `friendly_name` | `ADB Auto Enable` | left out when empty, as ESPHome does |
| `version` | `2026.11.3` | the same as `DeviceInfoResponse` |
| `mac` | 12 lower-case hex digits | the same as the server hello |
| `network` | `ethernet` or `wifi` | see below |
| `api_encryption` | `Noise_NNpsk0_25519_ChaChaPoly_SHA256` | the server always has a key |

Left out, because they describe an ESP firmware build or a state this server never has: `platform`, `board`, `config_hash`, `ota_signed`, `project_name`, `project_version`, `package_import_url`, `api_encryption_supported` and `api_provisioning` (the all-zero key is never accepted). Stream Viewer leaves out the same ones. Each entry is checked against the 255-byte limit of RFC 6763, counted in UTF-8 bytes.

### The network record

Stream Viewer always publishes `wifi`. Many Google TV devices sit on Ethernet, so this app publishes `ethernet` when Android's default network has the Ethernet transport, and `wifi` otherwise (also when the network is not known, or is a VPN that does not say). It is read when the record is made. While the record is on, a default-network callback watches for a change between the two, and registers the record again with the new value. A change with no network at all is not seen by the callback, so the last value stays, as in ESPHome. Whether Home Assistant uses the value at all, and how, is not verified.

### When the record is made and removed

- It is made after a successful bind, with the port really bound (`EsphomeSupervisor.Listener.onServerStarted`). When the supervisor starts the server again, on the same port or another, the record follows.
- It is removed when the server is found dead, when the supervisor stops (the feature is turned off, or the service ends) and when the host stops. The call that ends a supervisor is `EsphomeHost.stop()` from `AdbConfigService.onDestroy()`, which also runs when the service is stopped by the web switch.
- A new port or a new network value unregisters the old record first, and the new one is registered when Android reports the old one gone, so that the device does not collide with its own name. `stop()` before a registration has finished marks it, and it removes itself when Android reports it.
- A registration that fails is logged. It is tried again only for a different port; the same one again could fail for ever. The next server start or network change tries once more.
- `MdnsBridge` makes one advertiser for the life of the host, on the supervisor thread, so a replaced record is unregistered by the object that registers the next one. Each supervisor has its own link and only the newest has an effect, so a late call from an old supervisor cannot remove the record of a new one when the feature is turned off and on again quickly. The host detaches the link before it stops a supervisor and settles after, which takes the service off unless a newer supervisor has started. All calls hold one lock, so a start that races with a stop cannot advertise after the stop.
- With the feature off nothing is made: no advertiser, no `NsdManager`, no network callback.

### The name

The service name is the device name, `adb-auto-enable-` plus 6 hex digits, which is kept. `NsdManager` cannot set the SRV host name, so Android uses its own. This follows Stream Viewer and Glassworks, who say that Home Assistant takes the device name from the hello once it connects. That is not verified for this app. A custom responder is a follow-up only if CP9 shows the name or the discovery is wrong. Android may rename the service ('name (2)') when the name is taken on the network.

### Tests

`EsphomeMdnsRecordTest` (8 tests): the records and their order, the MAC form, the two network values and nothing else, an empty friendly name, no encryption record when not encrypted, none of the ESP-build records, and the byte limit counted in bytes. `EsphomeSupervisorListenerTest` (4 tests): the bound port is reported, a stop is the last call, a dead server is reported and started again, and a listener that throws does not stop the supervisor. `MdnsBridgeTest` (8 tests): a fake advertiser for the lazy make, the detached and the newest link, and settle; and a real supervisor for the bound port, the removal at stop and the advertising again after a dead server. `EsphomeMdns` itself, the network callback and `EsphomeHost` are Android code and have no JVM test.

### Not verified

- That any of the CP7 code compiles or passes. The first run is CI. `EsphomeMdns` and the host wiring run for the first time in CP9.
- That Home Assistant discovers the device from this record and shows the right name. Which records its zeroconf step needs (`mac`, `friendly_name`, `api_encryption`) comes from the Stream Viewer note, not from the Home Assistant source (CP9).
- That `NsdManager` registration works on Google TV without holding a multicast lock (CP9). The permission `CHANGE_WIFI_MULTICAST_STATE` is already declared.
- What Home Assistant does with `network`, and whether it follows a changed port from the record (CP9).
- That the record is registered again after a real change between Wi-Fi and Ethernet, and that a replaced record does not come back as 'name (2)'.
- That Android removes the record when the process dies before `EsphomeHost.stop()` has finished. The stop runs on its own thread, so a service that ends at once may not finish it.
- The commit hash of Glassworks in `THIRD_PARTY_NOTICES.md` was copied from Stream Viewer's notice, not checked against the Glassworks repository.

## CI

- `smoke-test.yml` and `reconcile-test.yml` now run their pull request trigger only for pull requests into `main` (pushes to `main` and manual runs are unchanged). Pull requests into `feature/esphome-integration` run `ci.yml` (build, unit tests, lint) and skip the emulator tests, which take 30 minutes or more each. The emulator tests run on the final pull request (#82) into `main`.
- Whether branch protection on `main` or on the integration branch requires the two emulator checks cannot be read without admin rights. If it does, the CP0 pull request shows the check as missing and the protection needs the check removed for this branch.
- The `esphome-interop` job (a pinned `aioesphomeapi` client against the JVM server) is added in CP2. It expects 3 tests in `EsphomeInteropTest` since CP4: the device info, the entities with the Run setup now button, and the controls with every command. Since CP6 it also runs `EsphomeInteropNoiseTest` and expects 4 tests there. The check step reads both result files and fails if a count is wrong or a test was skipped. CP7 adds no interop test: the mDNS record is not something the client reads.

## Not supported

ESP-only features (Bluetooth proxy, voice assistant, OTA, log streaming, camera frames, crash reports), acting as an ESPHome client, any entity kind not in the table, reading or setting the key from a client, `add_stream`-like actions that carry secrets.


## Found on a real device (CP9)

Read from the logcat of a Chromecast with Google TV on 16 December 2026.

- **The ADB port is a text sensor.** Home Assistant keeps the raw float of a numeric ESPHome sensor (since 2025.7) and shows `5555.0` in views that do not apply the display precision, even with `accuracy_decimals` 0. The object id and key are unchanged. Home Assistant makes a new entity because the type changed, and the old numeric one stays unavailable until it is deleted.
- **The web server start must not block the main thread.** The TLS setup (key and certificate) held the main thread of `AdbConfigService` for about 46 seconds at boot. The `BOOT_COMPLETED` broadcast then reached `BootReceiver` after the 20-second foreground service allowance had run out, `startForegroundService` threw `ForegroundServiceStartNotAllowedException`, and the uncaught exception killed the process, boot setup thread included. The web server now starts on its own thread, and `BootReceiver` catches the exception.
- **A busy 6053 was seen in practice.** Stream Viewer held 6053; this app bound 6054 and registered the mDNS record on 6054. Since then each app has its own preferred port (Glasshouse 6053, DisplayLauncher 6054, Stream Viewer 6055, this app 6056).
- **The key is shown only in the web interface.** The key view was removed from the on-device screen at the owner's request. The on-device screen keeps the switch for the feature.