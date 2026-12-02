# HTTP API

> **Work in progress.** This file reflects the API after the access code and the first hardening checks were added in the `feature/api-auth-hardening` PR. It will be rewritten when that work is finished.

The web server listens on port `9093` on the device. Every endpoint is also used by the built-in web UI.

## Authentication

Every endpoint except `POST /api/login` needs the 6-digit access code. The code is shown on the main screen of the app on the device, and the **Generate new code** button there replaces it and logs out every browser and script.

There are two ways to use it:

1. Send it on every request in the `X-Access-Code` header:

   ```bash
   curl -H 'X-Access-Code: 123456' http://your-device-ip:9093/api/status
   ```

2. Log in once and reuse the session cookie. The cookie is `HttpOnly`, `SameSite=Strict` and lasts one year:

   ```bash
   curl -c cookies.txt -d 'code=123456' http://your-device-ip:9093/api/login
   curl -b cookies.txt http://your-device-ip:9093/api/status
   ```

Browsers without a session see a login page instead of the web UI.

| Status | Meaning |
|---|---|
| `401` | No code, a wrong code, or a session that is no longer valid |
| `429` | Too many wrong codes. The `Retry-After` header and the error message give the wait in seconds |

Rate limits: after 5 wrong codes from one address, that address is locked out for 1 minute, then 2 minutes, doubling up to 1 hour. Separately, 20 wrong codes within 10 minutes from any addresses lock out everyone, including requests with the right code, until the window clears. Requests that use a valid session cookie are not affected. Lockout counters are kept in memory and reset when the web server restarts.

## Request checks

These checks run before the access code is looked at.

| Check | Result |
|---|---|
| The `Host` header must be the device's current IP address, `127.0.0.1`, `localhost` or `[::1]`, with port `9093`. Other hostnames are refused, including DNS names that point at the device | `403` |
| A `POST` whose `Origin` header (or `Referer`, when there is no `Origin`) is not this server is refused. Requests with neither header, such as `curl`, are not affected | `403` |
| Request bodies larger than 1024 bytes are refused | `413` |
| `OPTIONS` requests, and any method other than `GET`/`HEAD` outside `/api/` | `405` |

Consequences for scripts: use the device's IP address in the URL, not a hostname. A reverse proxy or a hostname in front of the device is refused. If the device's IP changes, use the new one.

Every response carries `X-Frame-Options: DENY`, a `Content-Security-Policy` that forbids framing, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store` and `Cross-Origin-Resource-Policy: same-origin`. No CORS headers are sent, so other websites cannot read API responses.

## Current limitations

- The code and cookie travel over plain HTTP, so someone who can watch the network can read them.

## Methods and errors

- Each endpoint accepts exactly one method. Any other method returns `405` with an `Allow` header and a JSON `error`.
- An unknown path under `/api/` returns `404` with a JSON `error`, once the request is authenticated.
- Every string value in a response is JSON-escaped.
- Success: `{"success":true,"message":"..."}`. Failure: `{"error":"..."}`, with status 400 for bad input and 500 for server errors. A 500 never contains exception details; they are only written to the device log. `/api/switch` also returns `{"success":false,"message":"..."}` with status 200 when port switching is turned off.

Change from earlier versions: `/api/switch` and `/api/test` used to accept `GET` and now require `POST`. `/api/webserver` used to treat a missing `enabled` field as `true` and now returns 400.

## Endpoints

### `POST /api/login`

Form field `code`, the access code (spaces are ignored). On success returns `{"success":true,"message":"Logged in"}` and sets the `adb_session` cookie. Wrong codes return 401 and count towards the lockouts above.

### `POST /api/logout`

Ends the session that sent the cookie and clears the cookie.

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

Form fields: `port` (the pairing port, 1 to 65535) and `code` (the 6-digit pairing code shown by Android, not the access code; spaces are ignored). Returns 400 if either is missing or invalid, 429 if another pairing attempt was made in the last 3 seconds, and 500 if pairing fails. On success the app then tries, in the background, to grant itself `WRITE_SECURE_SETTINGS`. The pairing code is not written to the log.

### `POST /api/reset`

Clears the paired flag and deletes the stored ADB keys. Pair again afterwards.

### `POST /api/port`

Stores the target port. Form field `port`, an integer from 1 to 65535. Returns 400 for a missing, non-numeric or out-of-range value.

### `POST /api/switchport`

Turns the legacy port switch on or off. Form field `enabled`, which must be exactly `true` or `false` (case-insensitive); anything else returns 400. Returns `switchPortEnabled` in the response.

```bash
curl -X POST -H 'X-Access-Code: 123456' -d 'enabled=false' http://your-device-ip:9093/api/switchport
```

### `POST /api/switch`

Starts a port switch in the background and returns immediately. Check `/api/logs` and `/api/status` for the result. When port switching is turned off it does nothing and returns `success:false`.

```bash
curl -X POST -H 'X-Access-Code: 123456' http://your-device-ip:9093/api/switch
```

### `POST /api/test`

Starts the boot configuration sequence in the background and returns immediately.

### `GET /api/logs`

Returns `{"logs":"..."}`, the output of `logcat -d -s ADBAutoEnable:*`.

### `POST /api/webserver`

Stores the web server setting. Form field `enabled`, which must be exactly `true` or `false` (case-insensitive); anything else, including a missing field, returns 400. Setting it to `false` stops the server about half a second later.

## Static content

`/style.css`, `/login.js` and `/session.js` are served without the code. `GET /` returns the web UI when authenticated and the login page otherwise. `/app.js` needs authentication. Any other `GET` path outside `/api/` behaves like `GET /`.
