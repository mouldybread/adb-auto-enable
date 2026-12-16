Another significant release, only two weeks after the last one. I'm sorry for the noise, and I hope the quality of the work makes up for it.

Everything in this release is quality of life. If your install is up and running and you're happy with it, nothing here requires an update. There are some fairly significant enhancements though, and the move to TLS is a breaking change (see "Upgrading from 0.4.x").

This is a pre-release so I have a few days to test it before promoting it to a full release. In the meantime, if you're reading this, consider it a fairly safe release candidate.

## Home Assistant (ESPHome)
The app can now pose as an ESPHome device. Home Assistant finds it on its own and shows the state of wireless debugging: whether it is on, which port, whether the last boot setup worked, when, and how often it has failed. A "Run setup now" button is always there. The other controls (switch port, find port, request the permission, port switching, target port) sit behind a second switch. It is off by default, the connection is encrypted with a key shown in the app and the web interface, and it uses port 6053 or the next free port up to 6072. See `docs/esphome.md`.

## Connection monitoring
Modern ADB drops every time the connection does. Legacy ADB was much more robust in testing, and this became obvious once switching to legacy ADB became optional. With port switching off, the app now watches the device's network interfaces. If wireless debugging has been turned off, it turns it back on and finds the new port by itself. A new network may need approval on the device first. A Find Port button in the System Status box does the same by hand.

## New look
The app has a new logo, which now appears throughout. The app shows up in launchers and has a new on-device screen. The web interface has been overhauled too: emoji are replaced with vector icons, help tooltips stay hidden until you select them, and wasted space is gone. The log viewer is the improved one from Stream Viewer.

## HTTPS
The web interface and API now use TLS instead of plain HTTP. Firefox now tries TLS first, which wasted time on every connection, and it doesn't allow exceptions scoped by subnet, so here we are. There is very little security benefit; the point is an encrypted connection and a direct https:// address.

## Upgrading from 0.4.x
* Use `https://<device-ip>:9093`. The certificate is self-signed, so the browser warns once; accept it.
* Scripts and Home Assistant REST setups need `https://` and must accept the certificate (`curl -k`).
* The certificate is made on first start and kept. It is made again only when the device gets an address it doesn't name, or when it is about to expire. Your browser will warn again then.

Happy holidays!

<!-- Release notes generated using configuration in .github/release.yml at v0.5.0 -->

## What's Changed
### Changes
* Show "Not found" for a failed run even when a port is stored by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/63
* Recover the wireless debugging port after network changes (port switching off) by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/65
* Web: drop 'unsafe-inline' from the Content-Security-Policy by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/75
* docs: new logo with light/dark variants in README header by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/77
* feat: app logo, adaptive icon, Android TV banner and web UI logo by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/78
* Web UI overhaul: plan and chunked work by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/79
* Serve the web interface over HTTPS (self-signed certificate) by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/80
* Feat/favicon by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/81
* ESPHome CP0: design note, emulator tests only for PRs into main, off-by-default switch by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/83
* ESPHome CP1: protocol core (protobuf codec, plaintext frames, base messages), no network by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/84
* ESPHome CP2: server, port fallback, device identity, supervisor, interop CI job by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/85
* ESPHome CP3: read-only entities, run recording, Run setup now button by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/86
* ESPHome CP4: controls (draft) by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/89
* ESPHome CP6: Noise encryption by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/90
* ESPHome CP7: mDNS discovery by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/91
* ESPHome CP8: web page box and API routes by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/92
* ESPHome CP9: end to end and docs by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/93
* ESPHome integration: show ADB state in Home Assistant as an ESPHome device by @mouldybread in https://github.com/mouldybread/adb-auto-enable/pull/82


**Full Changelog**: https://github.com/mouldybread/adb-auto-enable/compare/v0.4.1...v0.5.0
