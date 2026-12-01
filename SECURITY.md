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

## Verifying releases

Release APKs ship with a SHA-256 checksum and a build provenance attestation:
`gh attestation verify <apk> --repo mouldybread/adb-auto-enable`
