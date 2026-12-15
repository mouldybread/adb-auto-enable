# ESPHome integration: protocol note

Read on 16 December 2026 from `esphome/components/api/api.proto` at the ESPHome 2026.11.3 tag. The design note is `esphome.md`; this note holds the message facts the codecs follow.

## Framing

- Plaintext frame: a zero byte, the payload size as a varint (the type is not part of it), the message type as a varint, then the payload.
- Our limits, applied before anything is allocated: payload at most 64 KiB, message type at most 16 bits, a frame size or type that does not fit 32 bits is refused, a stream that ends inside a frame is refused, a stream that ends between frames is a clean end.
- Noise frames come in CP6.

## Base messages (built in CP1)

| Id | Message | Fields |
|---|---|---|
| 1 | HelloRequest | 1 `client_info` (our limit 255), 2 `api_version_major`, 3 `api_version_minor`, 4 `outgoing_connection_target` (read and ignored) |
| 2 | HelloResponse | 1 `api_version_major`, 2 `api_version_minor`, 3 `server_info` (32), 4 `name` (31). No `keepalive_interval` at the tag. |
| 5 | DisconnectRequest | 1 `reason` (0 unspecified, 1 provisioning closed) |
| 6 | DisconnectResponse | none |
| 7, 8 | PingRequest, PingResponse | none |
| 9 | DeviceInfoRequest | none |
| 10 | DeviceInfoResponse | 2 `name` (31), 3 `mac_address` (17), 4 `esphome_version` (32), 5 `compilation_time` (25), 6 `model` (127), 8 `project_name` (127), 9 `project_version` (127), 12 `manufacturer` (20), 13 `friendly_name` (120), 19 `api_encryption_supported`. Field 1 `uses_password` is deprecated and never sent. |
| 11 | ListEntitiesRequest | none |
| 19 | ListEntitiesDoneResponse | none |
| 20 | SubscribeStatesRequest | none |
| 149, 150 | DeviceCapabilitiesRequest, DeviceCapabilitiesResponse | none sent; every response field is optional |

Ids 3 and 4 (password login) were removed in ESPHome 2026.1.0 and are never decoded.

The codecs follow these rules: a zero number, a false flag and an empty string are not written; every string has a limit and must be valid UTF-8; unknown fields are skipped; groups, a number over ten bytes or over 64 bits, a 32-bit number that does not fit, a field cut short and a length past the end are refused; a known field with the wrong wire type is refused; a MAC address must look like `AA:BB:CC:DD:EE:FF`. Error texts hold sizes and field numbers, never the data.

## Entity messages (used from CP3)

Every `ListEntities...Response` starts with 1 `object_id` (120), 2 `key` (fixed32) and 3 `name` (120); field 4 is reserved and `device_id` is the last field. Every state message has 1 `key`, 2 `state` and a `missing_state` flag, except the switch, whose `device_id` is field 3 and `missing_state` field 4.

| Entity | List id | State id | Command id | List fields after 1 to 3 |
|---|---|---|---|---|
| Sensor | 16 | 25 | none | 5 `icon`, 6 `unit_of_measurement`, 7 `accuracy_decimals`, 8 `force_update`, 9 `device_class`, 10 `state_class`, 11 deprecated, 12 `disabled_by_default`, 13 `entity_category`, 14 `device_id` |
| Text sensor | 18 | 27 | none | 5 `icon`, 6 `disabled_by_default`, 7 `entity_category`, 8 `device_class`, 9 `device_id` |
| Switch | 17 | 26 | 33 | 5 `icon`, 6 `assumed_state`, 7 `disabled_by_default`, 8 `entity_category`, 9 `device_class`, 10 `device_id` |
| Number | 49 | 50 | 51 | 5 `icon`, 6 `min_value`, 7 `max_value`, 8 `step`, 9 `disabled_by_default`, 10 `entity_category`, 11 `unit_of_measurement`, 12 `mode`, 13 `device_class`, 14 `device_id` |
| Button | 61 | none | 62 | 5 `icon`, 6 `disabled_by_default`, 7 `entity_category`, 8 `device_class`, 9 `device_id` |
| Binary sensor | 12 | 21 | none | 5 `device_class`, 6 `is_status_binary_sensor`, 7 `disabled_by_default`, 8 `icon`, 9 `entity_category`, 10 `device_id` |

Commands: switch 1 `key`, 2 `state`, 3 `device_id`; number 1 `key`, 2 `state` (float), 3 `device_id`; button 1 `key`, 2 `device_id`. Sensor and number states are floats; the text sensor state is a string.

`SensorStateClass`: 0 none, 1 measurement, 2 total increasing, 3 total, 4 measurement angle.

Changes to the entity table in `esphome.md` that follow from this:

- Boot setup runs and Boot setup failures never go down, so their state class is total increasing (2), not total (3).
- Uptime goes back to zero at every reboot, so its state class is measurement (1), with device class duration and unit `s`.
