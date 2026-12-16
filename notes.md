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

