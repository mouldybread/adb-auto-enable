# HTTP API

> **Baseline.** This file describes the API as it behaves on `main` today, before the authentication and hardening work in the `feature/api-auth-hardening` PR. It will be rewritten as that work lands.

The web server listens on port `9093` on the device. Every endpoint is also used by the built-in web UI.

## Current limitations

- No authentication. Anyone who can reach port 9093 can call every endpoint.
- Endpoints that change state (`/api/switch`, `/api/test`) accept any HTTP method, including `GET`.
- A request to an endpoint with the wrong method does not return an error. It falls through and returns the HTML page with status 200.
- Responses are built by string concatenation, so values containing quotes or backslashes (for example in `lastStatus` or `error`) are not escaped.

## Response shape

Success: `{"success":true,"message":"..."}`. Failure: `{"error":"..."}`, with status 400 for bad input and 500 for server errors. `/api/switch` also returns `{"success":false,"message":"..."}` with status 200 when port switching is turned off.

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

Form fields: `port` (the pairing port) and `code` (the pairing code). Returns 400 if either is missing or the port is not a number, and 500 if pairing fails. On success the app then tries, in the background, to grant itself `WRITE_SECURE_SETTINGS`.

### `POST /api/reset`

Clears the paired flag and deletes the stored ADB keys. Pair again afterwards.

### `POST /api/port`

Stores the target port. Form field `port`, an integer from 1 to 65535. Returns 400 for a missing, non-numeric or out-of-range value.

### `POST /api/switchport`

Turns the legacy port switch on or off. Form field `enabled`, which must be exactly `true` or `false` (case-insensitive); anything else returns 400. Returns `switchPortEnabled` in the response.

```bash
curl -X POST -d 'enabled=false' http://your-device-ip:9093/api/switchport
```

### `GET /api/switch`

Starts a port switch in the background and returns immediately. Check `/api/logs` and `/api/status` for the result. When port switching is turned off it does nothing and returns `success:false`.

### `GET /api/test`

Starts the boot configuration sequence in the background and returns immediately.

### `GET /api/logs`

Returns `{"logs":"..."}`, the output of `logcat -d -s ADBAutoEnable:*`.

### `POST /api/webserver`

Stores the web server setting. Form field `enabled`. If the field is missing it is treated as `true`, and any value other than `true` is treated as `false`. Setting it to `false` stops the server about half a second later.

## Static content

`GET /`, `/style.css` and `/app.js` serve the web UI. Any other path returns the HTML page.
