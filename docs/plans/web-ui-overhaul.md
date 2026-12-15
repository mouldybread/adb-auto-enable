# Web UI overhaul plan

Status: chunks 1 to 8 are pushed to `feat/web-ui-overhaul`. Chunk 9 (verification) is open. Work lands as commits on this branch, one chunk at a time. Progress is ticked in the PR description.

Nothing here has been looked at in a browser or run on a device yet. The owner will check everything at the end of the PR and fix problems then.

Known commits: chunk 1 (301d953, 01ce11f, 27a3401), chunk 6 (4c769ac), chunk 7 (7ecd003), chunk 8 (f280b07).

## Goals

1. Replace emoji with monochrome icons that follow the text colour.
2. Move the blue "tip" boxes into `?` tooltips.
3. Re-theme the page around the new logo colours, keeping red/green for failure/success only.
4. Stop using full-width cards for small controls.
5. Merge duplicate controls (web server on/off, port switching on/off).
6. Add an always-visible Permissions box.
7. Clean up the pairing box.
8. Replace the logs box with the Device Logs panel from Stream Viewer (adapted).

## Starting point (main at 6605d31)

Files: `app/src/main/assets/web/` `index.html`, `app.js`, `style.css`, `login.html`, `login.js`, `theme.js`, `session.js`, `logo.svg`.

- The header in `index.html` and `login.html` already uses `/logo.svg` (new logo, from #78). No wrench is left in the markup. If a wrench still shows, it is a cached favicon or an old build.
- Emoji were used in every card title, every button, the theme toggle and the status values (removed by chunk 1).
- Nine `.instruction` blue boxes: Initial Pairing, Device Paired, Secure Settings, Target Port, Port Switching, Automatic Recovery, Switch Target Port, Web Interface Control, Testing. Plus the `.info` note and a `<p><em>` under pairing.
- Web Interface Control had two buttons (`toggleWebServer` true/false) and the page did not read the setting.
- Port switching showed an On/Off row plus two buttons.
- Secure Settings card was hidden unless paired and not granted. Once granted it disappeared and nothing said so.
- "Switch Target Port" card (`switchPort`) and "Save & Switch" overlapped.
- Testing card runs `POST /api/test`, which runs the real boot configuration sequence.
- Live Logs polled `/api/logs` every 3 s whether or not anyone was looking, replaced the whole text each time, and paused only while the mouse was held down on the box.

## Constraints

- The Content-Security-Policy forbids inline scripts and inline `style` attributes (#75). `WebAssetsCspTest` fails the build on `style=`, `on*=` handlers, inline `<script>` and `<style>` in the two pages. Icons are inline `<svg>` elements using the sprite in `index.html`. Show/hide uses the `hidden` class. Buttons use `data-action`, and every `data-action` needs an entry in `ACTIONS`.
- The page is used on touch phones, desktop browsers and sometimes a TV browser. Tooltips cannot rely on hover.
- API paths stay as they are.
- Check in light and dark themes and at phone width.
- Nothing here is validated on a real device.

## Chunks

### Chunk 1: Theme and icon foundation (done)
- Palette from the logo (navy `#09192E`, ice `#E6EDF3`). One light and one dark variable block. Success green and failure red stay separate semantic variables. Contrast checked for both themes (text 4.5:1, borders and icons 3:1).
- Inline SVG icon sprite, every emoji removed, status values show icon plus word.
- `theme.js` resolves Auto to light or dark itself, so the CSS needs one dark block.
- Still to check: both themes in a browser, and that the CSP allows the sprite references.

### Chunk 2: Tooltips replace tip boxes (done)
- A `?` button next to card titles opens a short help note under the title. `button` with `aria-expanded`/`aria-controls`, one open at a time, Esc and a click elsewhere close it. Wired through `data-action="toggleHelp"`. No hover-only behaviour.
- The pairing steps stay visible as a short numbered list.

### Chunk 3: Layout, compact cards (done)
- System Status in a two-column grid on wide screens.
- Port Switching, Web Interface and Run Setup Sequence are compact cards in one wrapping row.
- The target port card holds the port field, Save Port, Save & Switch, and Switch Now (shown only when the target port is not available and switching is on).
- Automatic Recovery is a single row, shown only when port switching is off.

### Chunk 4: Merged controls (done)
- Web server: one toggle button ("Disable" when on, "Enable" when off). The confirm dialog stays for Disable.
- Port switching: one toggle button ("Turn Off" / "Turn On"), no state row. Save & Switch is disabled with a tooltip while switching is off.
- "Testing" is now "Run Setup Sequence" (button "Run Setup Now"). `POST /api/test` is unchanged.
- No API change was needed: `GET /api/status` already returns `webServerEnabled` (`WebServer.java`, `API.md` and `emulator-api-test.sh` already cover it). The page only reads it now. An earlier version of this plan said the field had to be added; that was wrong.

### Chunk 5: Permissions box (done)
- Always shown. Before pairing it says "Pair first". Granted shows a green status and no button. Not granted shows a red status, the Wireless Debugging state, a hint when Wireless Debugging is off, and a "Request Permission Again" button (`POST /api/permission`).

### Chunk 6: Pairing box cleanup (done)
- Three numbered steps. Pairing code and port in one row with the Pair button, which stays disabled until both are filled in. Code field uses the numeric keypad and has autocomplete off.
- The pairing result also shows under the fields. The code field is cleared after a successful pair.
- The separate "Device Paired" card is gone. The status card shows Paired with a small Reset Pairing button in the same row.

### Chunk 7: Device logs panel from Stream Viewer (done)
Source: `mouldybread/android-stream-viewer`, `app/src/main/assets/web/`. Adapted, not copied: Stream Viewer builds icons from CSS masks with `data:` URLs, while this page uses the inline sprite to stay inside the CSP.

- One "Device Logs" card with four equal buttons: View/Hide Logs, Pause/Resume Updates, Copy Logs, Download. The log box is hidden until "View Logs" is pressed. The View button carries `aria-expanded` and `aria-controls`.
- Polling only while the box is shown, not paused, and the browser tab is visible. After failures the wait grows (5 s up to 60 s) and resets on success. This replaces the always-on 3 s interval.
- The box is only redrawn when the text changed, is not redrawn while the reader has text selected in it, and scrolls to the bottom only if the reader was already at the bottom.
- A paused box gets a warning-coloured border. On phones the four buttons stack full width.
- Download saves the shown text as `adb-auto-enable-logs-YYYYMMDD-HHMMSS.txt` using a Blob. Written independently: the end of Stream Viewer's `app.js` (copy and download) was cut off when read and was not read again. If the CSP blocks the Blob download, the fallback is a small `GET /api/logs?download=1` response in `WebServer.java`.
- `WebServer.java` serves each asset by name and `app.js` is on that list, so no new file was added and no Java changed. `GET /api/logs` keeps its `{logs: ...}` shape.
- Decided: no browser-side log history (Stream Viewer keeps 500 lines in `localStorage`; this app's log can contain device addresses). Log text stays ice-white on the dark box, not green.

### Chunk 8: Tidy-ups (done)
- Log out moved into the header next to the theme toggle. Refresh Status is a small icon button on the System Status title.
- Every `style.display`, `style.opacity` and `style.cursor` toggle in `app.js` and `login.js` now uses the `hidden` class. `session.js` has none.
- The generic `.success`, `.error`, `.info`, `.instruction` and `code` CSS rules are removed. The login page uses `.form-message` (with `role="alert"`) and `.intro`.
- Labels: "ADB Target Port" is now "Target Port Status", "Last known port" is now "Wireless Debugging Port".
- One global `:focus-visible` ring. Tab order follows the page order.
- Not done: README text and screenshot (see chunk 9). `API.md` needs no change because the API did not change.

### Chunk 9: Verification (open)
Done by reading the code:
- Every `data-action` in `index.html` has an entry in `ACTIONS`, and every element id used in `app.js` exists in `index.html`.
- No `style=`, `on*=` handler, inline `<script>` or inline `<style>` in `index.html` or `login.html`.

Still to do, by the owner (nothing here has been run):
- Build and run `WebAssetsCspTest` and the unit tests.
- Run `.github/scripts/emulator-api-test.sh`. It checks `/api/status` and `GET /api/logs`, neither of which changed.
- Open the page in a browser in light and dark, at desktop and phone width. Check the `?` help notes with keyboard only, the log buttons (view, pause, copy, download), the sprite icons, and the login page.
- Attach screenshots to the PR.
- Update README text and `gui.png`. Stale in the README: the **Last known port** box name and anchor, the **Legacy ADB Port Switching** card name, **Switch Target Port Now** (now **Switch Now**), the "✓ Available" status text, and the pairing steps.
- No claim of device validation unless it is done.

## Decisions made

- Button name: "Run Setup Now".
- "Switch Now" folded into the target port card.
- The Wireless Debugging hint is included in the Permissions box.
- Accent colour: the one set in chunk 1, not changed since.
- Logs: no browser-side history; ice-white text.
