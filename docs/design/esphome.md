# ESPHome integration: design note

Status: CP0. The full plan, with the checkpoints CP0 to CP9, is in the description of the pull request from `feature/esphome-integration` into `main` (#82). Checkpoint branches are named `feature/esphome-integration-cpN-<name>`, are made from `feature/esphome-integration`, and each has its own pull request into it.

## Goal

The app speaks the ESPHome native API and advertises itself over mDNS, so Home Assistant finds it as an ESPHome device. It shows the state of wireless ADB (on or off, which port, did the last boot setup work, when, how often has it failed) and offers a few controls. The app is not an ESP device and claims nothing beyond what the protocol needs. Boot setup, the ADB target port (default 5555) and the web interface on 9093 do not change. The feature is off by default.

## Decisions

- Language: Java, same style as the existing code. No Kotlin, no new Gradle plugin, no new dependency.
- `minSdk` stays 34. X25519 comes from the platform first (`XDH`), then BouncyCastle (already a dependency), and is written by hand only if both fail. CP6 decides on the emulator.
- The key is the ESPHome Noise key: 32 random bytes, base64, `Noise_NNpsk0_25519_ChaChaPoly_SHA256`. No password login (removed from ESPHome in 2026.1.0; message ids 3 and 4 are reserved and never used). Setting the key from a client (ids 124 and 125) is not built.
- The key, the device name and the MAC live in the device-protected preferences file `ADBAutoEnablePrefs`, like the access code.
- Release builds accept encrypted connections only. Plaintext is for debug builds and the CI client. A debug build is told by `ApplicationInfo.FLAG_DEBUGGABLE` at run time, so `buildFeatures.buildConfig` stays off. `app/build.gradle.kts` has no `buildFeatures` block, and the debug build type only sets `applicationIdSuffix`.
- The feature is off by default (`esphome_enabled`). Turning it off closes the port and removes the mDNS record.
- Counts start when the feature is first turned on (decided). The recorder runs only while `esphome_enabled` is true, so with the feature off the boot path writes nothing new.
- Controls: the Run setup now button needs no opt-in. It is listed whenever the feature is on. The other controls (toggles, numbers, buttons that change settings) are listed only while `esphome_controls_enabled` is true. Its default is off; this default is recommended and still to be confirmed.
- Not exposed on purpose: Reset pairing, the Web interface switch, the access code and key regeneration, and a raw wireless-debugging on/off switch. A 'Keep ADB enabled' setting and pairing from Home Assistant are follow-ups, not part of this work.
- Secrets never go to logs, status answers or error messages. A client list is never copied with a method that reads the size and then the elements; use `new ArrayList<>(collection)` or hold the lock.

## Licence

This repo is MIT. The sources are android-stream-viewer and DisplayLauncher, which the plan describes as Apache-2.0. The commit history of both was read on 16 December 2026: every commit of android-stream-viewer (100 commits, back to the first commit that created LICENSE) and of DisplayLauncher (all of the commits listed, fewer than 100) is by mouldybread, except a few dependabot dependency bumps, which are not copied. So the copyright holder is the same person and decided to relicense the copied code under MIT. Ported files carry no Apache-2.0 header. The Java port is also a rewrite of Kotlin code, not a file copy.

`EsphomeMdns` in android-stream-viewer is adapted from `EspHomeMdns` in GlassworksHQ/glassworks (MIT). That notice is kept: CP7 creates `THIRD_PARTY_NOTICES.md` here with it.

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

Not read yet, because the file is longer than one read returns: the sensor, text sensor, switch, number and button messages at the tag. CP1 (base messages) and CP3 (entities) read them from the tag before any codec is written. The android-stream-viewer note lists id 16 for `ListEntitiesSensorResponse`; the id of `SensorStateResponse` is read in CP3. The mDNS TXT records and the allowed `network` values are read in CP7.

## Port rules

- The ESPHome server prefers port 6053. If another program holds it, it tries 6054 and so on up to 6072 (20 ports in all) and uses the first that binds.
- Only the ESPHome server gets this fallback. The ADB target port and the web interface on 9093 never move.
- Every start begins again at 6053. Nothing is remembered.
- Only a bind failure (`BindException`, or a failure caused by one) moves on. Any other failure is thrown at once.
- When all 20 ports are busy the start fails and the supervisor retries (5, 10, 20, 40 and 80 seconds, then a 60 second check).
- The status, the page, the mDNS record and the docs report the port really bound. When the server is not running they report 6053 as the preferred port.
- The mDNS record is made only after a successful bind. A warning (no secrets) is logged when the port is not 6053.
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
| `adb_port` | ADB port | sensor | `CurrentPortResolver`; unavailable when -1 | always |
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
| `switch_port` | Switch port now | button | same code as `POST /api/switch` | controls on |
| `find_port` | Find port now | button | same code as `POST /api/findport`; unavailable while port switching is on | controls on |
| `request_permission` | Request Secure Settings permission | button | same code as `POST /api/permission`; result in `last_boot_result` is not touched | controls on |
| `port_switching` | Port switching | switch, config, disabled by default in Home Assistant | same code as `POST /api/switchport` | controls on |
| `target_port` | Target port | number 1 to 65535, config, disabled by default in Home Assistant | same code as `POST /api/port` | controls on |

A time as ISO text is used because a float sensor holds epoch seconds with about two minutes of precision. Whether a timestamp-class sensor reads better in Home Assistant is an open question.

The port, name and MAC are not entities: the client already has them. Final names are settled in CP3.

## CI

- `smoke-test.yml` and `reconcile-test.yml` now run their pull request trigger only for pull requests into `main` (pushes to `main` and manual runs are unchanged). Pull requests into `feature/esphome-integration` run `ci.yml` (build, unit tests, lint) and skip the emulator tests, which take 30 minutes or more each. The emulator tests run on the final pull request (#82) into `main`.
- Whether branch protection on `main` or on the integration branch requires the two emulator checks cannot be read without admin rights. If it does, the CP0 pull request shows the check as missing and the protection needs the check removed for this branch.
- The `esphome-interop` job (a pinned `aioesphomeapi` client against the JVM server) is added in CP2.

## Not supported

ESP-only features (Bluetooth proxy, voice assistant, OTA, log streaming, camera frames, crash reports), acting as an ESPHome client, any entity kind not in the table, reading or setting the key from a client, `add_stream`-like actions that carry secrets.
