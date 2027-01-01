# HTTP API

The app's web server listens on port `9093` of the device, over HTTPS with a self-signed certificate. The examples use `curl -k` for that reason. The built-in web interface is a client of this API, so everything you can do in the interface you can do from a script.

Examples use `your-device-ip` for the device and `123456` for the access code.

```bash
curl -k -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/status
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/switch
```

## Authentication

Every endpoint except `POST /api/login` needs the 6-digit access code. The code is shown on the main screen of the app on the device. The **Generate new code** button there replaces it, logs out every browser and script, and removes the API token.

There are three ways to authenticate:

1. Send it on every request in the `X-Access-Code` header:

   ```bash
   curl -k -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/status
   ```

2. Log in once and reuse the session cookie. The cookie is `HttpOnly`, `SameSite=Strict` and lasts one year. A new code invalidates it.

   ```bash
   curl -k -c cookies.txt -d 'code=123456' https://your-device-ip:9093/api/login
   curl -k -b cookies.txt https://your-device-ip:9093/api/status
   ```

3. Send an API token in the `Authorization` header. This suits Home Assistant and scripts best: the token is not rate limited, so wrong codes from other devices cannot lock it out. Generate it on the web interface (**API Token**, **Generate token**) or with `POST /api/token/regenerate`. It is 64 hex characters and shown once; the device keeps only its hash. A wrong token gets `401` and never falls back to the code.

   ```bash
   curl -k -H 'Authorization: Bearer <token>' https://your-device-ip:9093/api/status
   ```

Browsers without a session see a login page instead of the web interface.

### Rate limits

- After 5 wrong codes from one address, that address is locked out for 1 minute. Each further lockout doubles the wait, up to 1 hour.
- 20 wrong codes within 10 minutes from any addresses lock out everyone, including requests with the right code, until the window clears. Someone on the network can keep this going for as long as they keep sending wrong codes. An address that repeats the same wrong code, such as a script with a stale code, counts towards its own lockout but only once towards the twenty.
- Requests that use a valid session cookie or the API token are not affected.
- Lockout counters are kept in memory and reset when the web server restarts.

A locked-out request gets `429` with a `Retry-After` header (seconds).

## Request checks

These checks run before the access code is looked at.

| Check | Result |
|---|---|
| The `Host` header must be the device's current IP address, any other numeric address the device has (including a VPN address such as Tailscale), `127.0.0.1`, `localhost` or `[::1]`, with port `9093`. Other hostnames are refused, including DNS names that point at the device | `403` |
| A `POST` whose `Origin` header (or `Referer`, when there is no `Origin`) is not this server is refused. Requests with neither header, such as `curl`, are not affected | `403` |
| Request bodies of 1024 bytes or more are refused | `413` |
| `OPTIONS` requests, and any method other than `GET` or `HEAD` outside `/api/` | `405` |

Use the device's IP address in the URL, not a hostname. A reverse proxy or a hostname in front of the device is refused. If the device's IP changes, use the new one.

Every response carries `X-Frame-Options: DENY`, a `Content-Security-Policy` that allows only this server's own scripts and styles (no inline code) and forbids framing, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store` and `Cross-Origin-Resource-Policy: same-origin`. No CORS headers are sent, so other websites cannot read API responses.

## Requests and responses

- Send request data as form fields (`application/x-www-form-urlencoded`), which is what `curl -d` does.
- Each endpoint accepts one method. Any other method returns `405` with an `Allow` header.
- Success: `{"success":true,"message":"..."}`. Failure: `{"error":"..."}`. Every string value is JSON-escaped.
- A `500` never contains exception details. They are only written to the device log.

| Status | Meaning |
|---|---|
| `200` | Success. `/api/switch` also answers `200` with `"success":false` when port switching is turned off, or when another port configuration is already running. `/api/permission` answers `200` with `"success":false` and a message when the permission was not granted |
| `400` | Missing or invalid input |
| `401` | No code, a wrong code, or a session that is no longer valid |
| `403` | Refused `Host` or `Origin` |
| `404` | Unknown path under `/api/` (after authentication) |
| `405` | Wrong method |
| `413` | Request body too large |
| `429` | Too many wrong codes, or a pairing attempt less than 3 seconds after the previous one |
| `500` | Server error. See the device log |

## Endpoints

| Endpoint | Purpose |
|---|---|
| `POST /api/login` | Log in with the access code |
| `POST /api/logout` | End the session |
| `GET /api/status` | Current state |
| `POST /api/pair` | Pair the app with Wireless Debugging |
| `POST /api/permission` | Ask for the Secure Settings permission again |
| `POST /api/reset` | Forget the pairing |
| `POST /api/port` | Store the target port |
| `POST /api/switchport` | Turn port switching on or off |
| `POST /api/findport` | Look for the wireless debugging port again (port switching off) |
| `POST /api/switch` | Switch ADB to the target port now |
| `POST /api/test` | Run the boot configuration sequence |
| `GET /api/logs` | App log |
| `POST /api/webserver` | Store the web server setting |
| `GET /api/esphome/status` | State of the Home Assistant (ESPHome) feature |
| `POST /api/esphome/settings` | Turn the feature or its controls on or off |
| `GET /api/esphome/key` | The ESPHome encryption key |
| `POST /api/esphome/regenerate-key` | Make a new key and disconnect every client |
| `GET /api/token` | Whether an API token exists |
| `POST /api/token/regenerate` | Generate a new API token |
| `POST /api/token/revoke` | Remove the API token |

### `POST /api/login`

Form field `code`: the access code (spaces are ignored). On success returns `{"success":true,"message":"Logged in"}` and sets the `adb_session` cookie. A wrong code returns `401` and counts towards the lockouts.

```bash
curl -k -c cookies.txt -d 'code=123456' https://your-device-ip:9093/api/login
```

### `POST /api/logout`

Ends the session that sent the cookie and clears the cookie.

```bash
curl -k -b cookies.txt -X POST https://your-device-ip:9093/api/logout
```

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
| `switchPortEnabled` | boolean | Whether port switching is on |
| `portState` | string | How the last port configuration run is going or ended. One of the values below |
| `lastKnownPort` | number | The last port ADB was known to be on, or `-1` if none: the Wireless Debugging port once it is found, the target port once the switch to it is verified. It is not checked for reachability |
| `secureSettingsGranted` | boolean | Whether the app holds the Secure Settings permission (`WRITE_SECURE_SETTINGS`). Read on every request |
| `wirelessDebuggingOn` | boolean | Whether Wireless Debugging is on. A value that cannot be read counts as off |
| `reconcileActive` | boolean | Whether the app recovers by itself after network changes. True when port switching is off |
| `lastReconcile` | string or null | How the last automatic recovery run ended: `healthy`, `recovered`, `refused` or `exhausted`. `null` if none has run. `refused` means Android turned wireless debugging off again, usually because the current network needs approval on the device |
| `lastReconcileAt` | number | When that run ended, in milliseconds since the Unix epoch, or `0` |

`portState` is one of:

| Value | Meaning |
|---|---|
| `unknown` | Nothing has run since install, or a run was started and never finished (see below) |
| `discovering` | The boot configuration, or a manual switch, is running. A port may not have been found yet |
| `discovered` | A Wireless Debugging port was found. This is the final state when port switching is off |
| `switched` | ADB was switched to the target port and the target port accepted connections |
| `failed` | The last run ended without success: no port was found, the switch failed, or the target port did not come up |

A `discovering` state that has not been refreshed for 2 minutes, or that was left by a previous boot, is reported as `unknown`, so a service that was killed mid-run does not look busy forever.

`currentPort` says what is reachable now. `portState` says how the last run ended. They can disagree: after a manual switch that could not find a port again, `portState` is `failed` while `currentPort` may still be the target port. Trust `currentPort` for "can I connect", and `portState` for "what happened".

`lastStatus` describes the last boot configuration run or, with port switching off, the last automatic recovery run (see `lastReconcile`). A manual switch with `/api/switch` updates `portState` and `lastKnownPort` but not `lastStatus`, so afterwards they can describe different runs. For example, `lastStatus` can still report a boot with port switching off while `portState` is `switched`.

With port switching off, the boot configuration still looks up the Wireless Debugging port, for display only. It never switches the port and never changes whether the boot counts as successful. `portState` ends as `discovered` with that port in `lastKnownPort`, or as `failed` if none was found.

```bash
curl -k -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/status
```

### `POST /api/pair`

Pairs the app with the device's own Wireless Debugging.

Form fields: `port`, the pairing port (1 to 65535), and `code`, the 6-digit pairing code shown by Android (not the access code; spaces are ignored). Returns `400` if either is missing or invalid, `429` if another pairing attempt was made in the last 3 seconds, and `500` if pairing fails. On success the app then tries, in the background, to grant itself `WRITE_SECURE_SETTINGS`. The pairing code is not written to the log.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' -d 'port=37123&code=654321' https://your-device-ip:9093/api/pair
```

### `POST /api/permission`

Asks for `WRITE_SECURE_SETTINGS` again, the same way pairing does, and waits for the result. That can take several seconds, because the Wireless Debugging port may have to be looked up first. No form fields.

The answer says what happened. `"success":true` means the app now holds the permission. Otherwise the response is `200` with `"success":false` and one of these messages: the device refused the permission, the device is not paired, or the Wireless Debugging port was not found. A refusal is an expected outcome, not an error. Only one request runs at a time; a second one gets `"success":false` until the first finishes. Check `secureSettingsGranted` in `/api/status` for the current state.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/permission
```

### `POST /api/reset`

Clears the paired flag and deletes the stored ADB keys. Pair again afterwards.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/reset
```

### `POST /api/port`

Stores the target port. Form field `port`, an integer from 1 to 65535. Returns `400` for a missing, non-numeric or out-of-range value. It does not switch the port; use `/api/switch` for that.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' -d 'port=5555' https://your-device-ip:9093/api/port
```

### `POST /api/switchport`

Turns port switching on or off. Form field `enabled`, which must be exactly `true` or `false` (case-insensitive); anything else returns `400`. The response includes `switchPortEnabled`.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' -d 'enabled=false' https://your-device-ip:9093/api/switchport
```

### `POST /api/findport`

Looks for the wireless debugging port again by starting the same recovery that runs after network changes. It returns at once. Check `lastReconcile`, `portState` and `lastKnownPort` in `/api/status` a few seconds later. When port switching is on it does nothing and returns `"success":false`. A request less than 5 seconds after the previous one gets `429`. No form fields.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/findport
```

### `POST /api/switch`

Starts a port switch in the background and returns immediately. Check `/api/logs` and `/api/status` for the result: `portState` becomes `switched` once the target port accepts connections, or `failed`. When port switching is turned off it does nothing and returns `"success":false`. It also returns `"success":false` without starting when the boot configuration or another switch is still running.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/switch
```

### `POST /api/test`

Starts the boot configuration sequence in the background and returns immediately. If the boot configuration or a manual switch is already running, the request is ignored and only noted in the log.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/test
```

### `GET /api/logs`

Returns `{"logs":"..."}`, the output of `logcat -d -s ADBAutoEnable:*`.

```bash
curl -k -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/logs
```

### `POST /api/webserver`

Stores the web server setting. Form field `enabled`, which must be exactly `true` or `false` (case-insensitive); anything else, including a missing field, returns `400`. Setting it to `false` stops the server about half a second later, and you then have to start it again from the app on the device. Setting it to `true` while the server is running only stores the setting.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' -d 'enabled=true' https://your-device-ip:9093/api/webserver
```

### `GET /api/esphome/status`

State of the Home Assistant (ESPHome) feature. The answer never has the key.

| Field | Type | Meaning |
|---|---|---|
| `enabled` | boolean | Whether the feature is on |
| `controls` | boolean | Whether Home Assistant may start actions and change the port settings. Run setup now is listed whenever the feature is on |
| `running` | boolean | Whether the ESPHome server is listening. It can be `false` for a moment after the feature was turned on |
| `name` | string | The device name given to Home Assistant, or an empty string before the first start |
| `port` | number | The port the server really listens on. It prefers 6056 and uses the first free port up to 6075 (20 ports) when another program holds it. While the server is not running this is 6056, the preferred port. A client added to Home Assistant by hand stores the port it was given, so it needs this port |
| `clients` | number | Connected Home Assistant clients |

```bash
curl -k -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/esphome/status
```

### `POST /api/esphome/settings`

Form fields `enabled` and `controls`, each exactly `true` or `false` (case-insensitive). At least one is needed; anything else returns `400`. Returns the same object as `/api/esphome/status`. Turning the feature on starts the server in the background, so `running` can still be `false` in this answer.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' -d 'enabled=true' https://your-device-ip:9093/api/esphome/settings
```

### `GET /api/esphome/key`

Returns `{"key":"..."}`: the 32-byte ESPHome encryption key as base64, the form Home Assistant asks for. The key is made the first time it is asked for. Treat it as a secret. The answer is sent with `Cache-Control: no-store`.

```bash
curl -k -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/esphome/key
```

### `POST /api/esphome/regenerate-key`

Saves a new key, then disconnects every connected client. Home Assistant needs the new key. Returns `{"success":true,"message":"Key regenerated"}`; the key is not in the answer, read it with `GET /api/esphome/key`. No form fields.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/esphome/regenerate-key
```

### `GET /api/token`

Returns `{"exists":true}` or `{"exists":false}`. It never returns the token.

```bash
curl -k -H 'Authorization: Bearer <token>' https://your-device-ip:9093/api/token
```

### `POST /api/token/regenerate`

Generates a new API token, replacing any old one, and returns `{"success":true,"message":"...","token":"<64 hex characters>"}`. This is the only time the token is shown. No form fields.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/token/regenerate
```

### `POST /api/token/revoke`

Removes the API token. Returns `{"success":true,"message":"API token removed"}`. No form fields.

```bash
curl -k -X POST -H 'X-Access-Code: 123456' https://your-device-ip:9093/api/token/revoke
```

## Static content

`/style.css`, `/login.js`, `/session.js` and `/theme.js` are served without the code. `GET /` returns the web interface when authenticated and the login page otherwise. `/app.js`, `/esphome.js` and `/token.js` need authentication. Any other `GET` path outside `/api/` behaves like `GET /`.

## Changes from earlier versions

- Every endpoint now needs the access code.
- `/api/switch` and `/api/test` used to accept `GET` and now require `POST`.
- `/api/webserver` used to treat a missing `enabled` field as `true` and now returns `400`.
- Wrong methods return `405` and unknown API paths return a JSON `404`, where they used to return the web page.
- Requests with another `Host`, a cross-origin `Origin`, or a body of 1024 bytes or more are refused.
- `/api/status` has two new fields, `portState` and `lastKnownPort`. `currentPort` is unchanged.
- `/api/status` has two more fields, `secureSettingsGranted` and `wirelessDebuggingOn`, and there is a new endpoint, `POST /api/permission`.
- `/api/status` has three more fields, `reconcileActive`, `lastReconcile` and `lastReconcileAt`, and there is a new endpoint, `POST /api/findport`. The `Host` check also accepts the device's other numeric addresses, including VPN addresses.
- New endpoints for the Home Assistant (ESPHome) feature: `GET /api/esphome/status`, `POST /api/esphome/settings`, `GET /api/esphome/key` and `POST /api/esphome/regenerate-key`.

- The API token is new: `Authorization: Bearer <token>`, with `GET /api/token`, `POST /api/token/regenerate` and `POST /api/token/revoke`. It is optional; the code and the session cookie work as before. **Generate new code** now also removes the token.

## Limitations

- The server uses HTTPS with a self-signed certificate, so the code and cookie are encrypted on the network. Nothing vouches for the certificate, so a client that skips the check (`curl -k`) can be fooled by someone who sits between it and the device.
- A 6-digit code behind a rate limit slows guessing but does not stop an attacker who can watch the traffic.
