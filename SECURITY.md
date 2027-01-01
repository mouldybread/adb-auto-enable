# Security Policy

## Supported versions

Only the latest release receives security fixes.

## Reporting a vulnerability

Please report vulnerabilities privately through GitHub:
**Security** tab > **Report a vulnerability**
(https://github.com/mouldybread/adb-auto-enable/security/advisories/new).

Do not open a public issue for security problems.

Include the app version, device and Android version, steps to reproduce, and the impact you expect.

I aim to acknowledge reports within 7 days and will credit reporters in the fix unless you prefer otherwise.

## Scope

In scope: the app, its web server on port 9093, how it stores ADB keys and settings, and the release build and signing process.
Out of scope: issues that need an already-compromised device, and the Android system's own wireless debugging behavior.

## Web interface and API

The web server asks for a 6-digit access code, which is shown on the app's main screen. Scripts can use an optional API token instead, sent as `Authorization: Bearer`. [API.md](API.md) describes the authentication, the rate limits and the request checks (Host, Origin and request size).

Reports about these are especially useful:

- Ways to use the web interface or API without the access code, or to get around the lockouts.
- Cross-site requests or DNS rebinding that get past the Host and Origin checks.
- Anything that reveals the access code, a session cookie, the API token or a pairing code, including through `/api/logs`.

Known limitations that are already documented:

- The server uses plain HTTP, so someone who can watch the local network can read the access code and the session cookie.
- A 6-digit code behind a rate limit slows guessing but does not stop an attacker who can watch the traffic.

Use the web interface only on a network you trust, and turn it off in the app when you do not need it.

## Verifying releases

Release APKs ship with a SHA-256 checksum and a build provenance attestation:
`gh attestation verify <apk> --repo mouldybread/adb-auto-enable`
