# ESPHome entities and state (CP3)

This note says how the entity list, the state pushes and the Run setup now button work. The table of entities is in `esphome.md`; this note does not repeat it.

## What the server does

- `LIST_ENTITIES` sends one list message for each entity of `EntityCatalog` (16: 5 binary sensors, 4 sensors, 6 text sensors, the Run setup now button), then the done message. Keys are the FNV-1 hash of the object id, so they do not change between runs.
- `SUBSCRIBE_STATES` sends the state of the 15 entities that have one, then marks the client as subscribed. One thread (`esphome-state`) runs once a second while the server has a state source. For each subscribed client it sends only the entities whose message differs from the one last sent to that client. A client that has not subscribed gets no state.
- A value that is not known or cannot be read is sent as missing, never a guess. A value of the wrong kind for its entity is sent as missing too.
- The probes (does the target port answer, which port is ADB on) run at most every 15 seconds, the uptime at most every 60 seconds. They run on the state thread or on the thread of a client that is subscribing, never on the main thread.
- A server built without a state source lists no entities and pushes no state.

## Run setup now

The button does what `POST /api/test` does: `PrefsAdbStateSource.runSetupNow()` hands a `BOOT_COMPLETED` broadcast to `BootReceiver` on its own thread. The service already ignores a boot request while a boot setup or a manual port switch is running (`isConfiguring` and `PortConfigGuard`), so the button needs no check of its own for that. A press is ignored when it carries a device id, names another key, or comes less than 30 seconds after the last press that went through. No setting is needed; the button is listed whenever the feature is on.

## What the recorder keeps

`RunRecorder` keeps a count of runs, a count of failures, the time of the last run and the reason of the last run and of the last failure, in the device-protected preferences (`esphome_runs`, `esphome_failures`, `esphome_last_run_at`, `esphome_last_run_reason`, `esphome_last_failure_reason`). It writes only while `esphome_enabled` is true, so the counts start when the feature is first turned on. Only a code from a fixed list is stored, never the status line or an exception message. A failed attempt is mapped from its status line by `RunReason.fromFailureStatus`; a line that is not one of the known ones is `ERROR`.

A run that fails an attempt but is then treated as a success (`recoverIfTargetPortAnswers`) is one successful run. It is recorded where `configureAdbWithRetries()` reports success, not a second time inside `recoverIfTargetPortAnswers()`.

## Not in CP3

The controls (CP4), encryption (CP6), mDNS (CP7), the page and routes (CP8). The recorder is not called from the service yet.
