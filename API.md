# HTTP API

> **Work in progress.** This file reflects the API after the consistency changes in the `feature/api-auth-hardening` PR. Authentication (a 6-digit access code) and the remaining hardening are still to come, and this file will be rewritten when they land.

The web server listens on port `9093` on the device. Every endpoint is also used by the built-in web UI.

## Current limitations

- No authentication yet. Anyone who can reach port 9093 can call every endpoint.
- `error` messages may still contain raw exception text.

## Methods and errors

- Each endpoint accepts exactly one method. Any other method returns `405` with an `Allow` header and a JSON `error`.
- An unknown path under `/api/` returns `404` with a JSON `error`.
- Every string value in a response is JSON-escaped.
- Success: `{"success":true,"message":"..."}`. Failure: `{"error":"..."}`, with status 400 for bad input and 500 for server errors. `/api/switch` also returns `{"success":false,"message":"..."}` with status 200 when port switching is turned off.

Change from earlier versions: `/api/switch` and `/api/test` used to accept `GET` and now require `POST`. `/api/webserver` used to treat a missing `enabled` field as `true` and now returns 400.

## Endpoints

### `GET /api/status`

Returns the current state.

| Field | Type | Meaning |
|---|---|---|
| `lastStatus` | string | Result of the last boot configuration run |
| `currentPort` | number | Port ADB is reachable on (the target port, or the last known port), or `-1` if none |
| `isPaired` | boolean | Whether pairing has completed |
| `adb5555Available` | boolean | Whether the **target** port (not necessarily 5555) accepts connections |
| `targetPort` | number | Configured target port |
| `webServerEnabled` | boolean | Stored web server setting |
| `switchPortEnabled` | boolean | Whether the legacy port switch is on |

### `POST /api/pair`

Pairs the app with the device's own Wireless Debugging.

Form fields: `port` (the pairing port) and `code` (the pairing code). Returns 400 if either is missing or the port is not a number, and 500 if pairing fails. On success the app then tries, in the background, to grant itself `WRITE_SECURE_SETTINGS`. The pairing code is no longer written to the log.

### `POST /api/reset`

Clears the paired flag and deletes the stored ADB keys. Pair again afterwards.

### `POST /api/port`

Stores the target port. Form field `port`, an integer from 1 to 65535. Returns 400 for a missing, non-numeric or out-of-range value.

### `POST /api/switchport`

Turns the legacy port switch on or off. Form field `enabled`, which must be exactly `true` or `false` (case-insensitive); anything else returns 400. Returns `switchPortEnabled` in the response.

```bash
curl -X POST -d 'enabled=false' http://your-device-ip:9093/api/switchport
```

### `POST /api/switch`

Starts a port switch in the background and returns immediately. Check `/api/logs` and `/api/status` for the result. When port switching is turned off it does nothing and returns `success:false`.

```bash
curl -X POST http://your-device-ip:9093/api/switch
```

### `POST /api/test`

Starts the boot configuration sequence in the background and returns immediately.

### `GET /api/logs`

Returns `{"logs":"..."}`, the output of `logcat -d -s ADBAutoEnable:*`.

### `POST /api/webserver`

Stores the web server setting. Form field `enabled`, which must be exactly `true` or `false` (case-insensitive); anything else, including a missing field, returns 400. Setting it to `false` stops the server about half a second later.

## Static content

`GET /`, `/style.css` and `/app.js` serve the web UI. Any other path outside `/api/` returns the HTML page.
