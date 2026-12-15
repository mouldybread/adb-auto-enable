# Web UI overhaul plan

Status: in progress. Work lands as commits on `feat/web-ui-overhaul`, one chunk at a time. Tick the boxes in the PR description as chunks finish.

Chunk 1 is pushed (301d953, 01ce11f, 27a3401) and waits for a look in a browser, in light and dark.

## Goals

1. Replace emoji with monochrome icons that follow the text colour.
2. Move the blue "tip" boxes into `?` tooltips.
3. Re-theme the page around the new logo colours, keeping red/green for failure/success only.
4. Stop using full-width cards for small controls.
5. Merge duplicate controls (web server on/off, port switching on/off).
6. Add an always-visible Permissions box.
7. Clean up the pairing box.
8. Replace the logs box with the Device Logs panel from Stream Viewer (adapted).

## Current state (main at 6605d31)

Files: `app/src/main/assets/web/` `index.html`, `app.js`, `style.css`, `login.html`, `login.js`, `theme.js`, `session.js`, `logo.svg`.

- The header in `index.html` and `login.html` already uses `/logo.svg` (new logo, from #78). No wrench is left in the markup. If a wrench still shows, it is a cached favicon or an old build.
- Emoji were used in every card title, every button, the theme toggle and the status values (removed by chunk 1).
- Nine `.instruction` blue boxes: Initial Pairing, Device Paired, Secure Settings, Target Port, Port Switching, Automatic Recovery, Switch Target Port, Web Interface Control, Testing. Plus the `.info` note and a `<p><em>` under pairing.
- Web Interface Control has two buttons (`toggleWebServer` true/false). `/api/status` does not return the web server setting, so the page cannot know which one applies.
- Port switching shows an On/Off row plus two buttons. The state is already clear from the button.
- Secure Settings card is hidden unless paired and not granted. Once granted it disappears and nothing says so.
- "Switch Target Port" card (`switchPort`) and "Save & Switch" overlap.
- Testing card runs `POST /api/test`, which runs the real boot configuration sequence.
- Live Logs polls `/api/logs` every 3 s whether or not anyone is looking, replaces the whole text each time, and pauses only while the mouse is held down on the box.

## Constraints

- The Content-Security-Policy forbids inline scripts and inline `style` attributes (#75). `WebAssetsCspTest` fails the build on `style=`, `on*=` handlers, inline `<script>` and `<style>` in the two pages. Icons are inline `<svg>` elements using the sprite in `index.html`. Show/hide must use the `hidden` class or `element.style` from JS. Buttons keep using `data-action`, and every `data-action` needs an entry in `ACTIONS`.
- The page is used on touch phones, desktop browsers and sometimes a TV browser. Tooltips cannot rely on hover.
- API paths stay as they are. Only additions to `/api/status` are planned.
- Check in light and dark themes and at phone width.
- Nothing here is validated on a real device.

## Chunks

### Chunk 1: Theme and icon foundation (pushed)
- Palette from the logo (navy `#09192E`, ice `#E6EDF3`). One light and one dark variable block. Success green and failure red stay separate semantic variables. Contrast checked for both themes (text 4.5:1, borders and icons 3:1).
- Inline SVG icon sprite, every emoji removed, status values show icon plus word.
- `theme.js` resolves Auto to light or dark itself, so the CSS needs one dark block.
- Done when: no emoji in the web assets, both themes look right in a browser.

### Chunk 2: Tooltips replace tip boxes
- Add a `?` button next to card titles that opens a small popover with the text from the current blue box. `button` with `aria-expanded`/`aria-controls`, Enter/Space toggles, Esc and outside click close, one open at a time.
- Wire through `data-action="toggleHelp"` (CSP-safe). No hover-only behaviour.
- The `.info` "port switching is off" note becomes a disabled-button tooltip.
- Keep the pairing steps visible as a short numbered list.
- Done when: no `.instruction` boxes remain except where noted, popovers work with keyboard only.

### Chunk 3: Layout, compact cards
- Status card stays full width but tighter (two-column grid on wide screens).
- A "Controls" row of small cards that wraps: Run sequence, Web interface, Port switching.
- Port Target card holds the port field, Save, and Save & switch. Proposed: "Switch Target Port Now" folds in as a secondary action, shown only when the port is not available and switching is on.
- Automatic Recovery shrinks to a row, only visible when switching is off.
- The logs card stays full width. Its redesign is chunk 7.
- Done when: nothing narrow stretches full width, phone width has no horizontal scroll.

### Chunk 4: Merged controls
- Web server: one toggle button ("Disable" when on, "Enable" when off). Needs a new `webServerEnabled` field in `/api/status` (from the `web_server_enabled` preference), documented in `API.md` and covered in `emulator-api-test.sh`. Keep the confirm dialog for Disable.
- Port switching: one toggle button, no state row. Save & switch is disabled with a tooltip while off.
- Rename Testing to "Run setup sequence" (button: "Run setup now"). Tooltip says it runs the same sequence as boot. `POST /api/test` unchanged.
- Done when: each is a single control and state survives a refresh.

### Chunk 5: Permissions box
- Always shown once paired (before pairing: "Pair first").
- Granted: green status, no button.
- Not granted: red status, Wireless Debugging state, and a "Request again" button (`POST /api/permission`).
- Optional hint when Wireless Debugging is off: the modern Wireless debugging toggle (not legacy ADB over TCP) must be on. Drop if not wanted.
- Done when: visible in both states and matches `secureSettingsGranted`.

### Chunk 6: Pairing box cleanup
- Three numbered steps, short text. Pairing code and port in one row; Pair button disabled until both are filled. Code field: numeric keypad, no autocomplete.
- Show the pairing result inline as well as in the top bar.
- Replace the separate "Device Paired" card with a row in the status card (Paired, plus a small "Reset pairing" button).
- Done when: pairing needs one card, and the paired state needs no extra card.

### Chunk 7: Device logs panel (from Stream Viewer)
Source: `mouldybread/android-stream-viewer`, `app/src/main/assets/web/` (`index.html`, `app.js`, `sync.js`, `util.js`, `style.css`). Adapt, do not copy: Stream Viewer builds icons from CSS masks with `data:` URLs (this page uses the inline sprite instead, to stay inside the CSP) and its page has a different structure.

What Stream Viewer does that is worth taking:
- One "Device Logs" card with four equal buttons in a row: View/Hide Logs, Pause/Resume Updates, Copy Logs, Download. The log box is hidden until "View Logs" is pressed. The View button carries `aria-expanded` and `aria-controls`.
- Polling only while the box is shown, not paused, and the browser tab is visible. After failures the wait grows (5 s up to 60 s) and resets on success (`SVSync.createLoop`).
- The box is only redrawn when the text changed, and scrolls to the bottom only if the reader was already at the bottom.
- Paused state shows on the box (border turns to the warning colour) and the button reads "Resume Updates".
- Terminal look: dark box in both themes, monospace, 2 px border, `max-height: 400px`, text selectable.
- On phones the four buttons stack full width.
- It keeps the last log lines in the browser (`localStorage`, 500 entries, written in batches) and shows them above the live log when the box opens.

Sub-steps:
- 7a Markup: replace the Live Logs card with the Device Logs card (title with file icon, four buttons, hidden `#logs` box). Add `download`, `eye`, `eye-off` and `pause` icons to the sprite.
- 7b CSS: equal-width button row that wraps, the box states (`visible`, `paused`), stacked buttons under 768 px. Colours come from the existing variables (`--logs-bg`, `--logs-text`, `--btn-warning`).
- 7c Script: state for visible/paused, a polling loop in `app.js` that follows the rules above (this replaces the always-on 3 s interval and the mouse-down pause), skip the redraw while the reader has text selected inside the box, `visibilitychange` handling. New actions `toggleLogs` and `pauseLogs` in `ACTIONS`; `copyLogs` stays.
- 7d Download: save the shown text as `adb-auto-enable-logs-YYYYMMDD-HHMMSS.txt` using a Blob and a temporary link. Check the CSP allows it; if not, add a small `GET /api/logs?download=1` response with `Content-Disposition` in `WebServer.java`.
- 7e Static files: check how `WebServer.java` serves assets. If it uses a list of names, any new JS file must be added there; if that is awkward, keep the code in `app.js`.
- 7f Tests: `WebAssetsCspTest` stays green (no `style=`, no handlers, every `data-action` in `ACTIONS`). `emulator-api-test.sh` already calls `GET /api/logs`, which keeps its JSON shape (`{logs: ...}`).
- Not yet read: the end of Stream Viewer's `app.js` (copy, download and the click handler) was cut off, and the Kotlin side of `/api/logs` was not found. Read both before 7d.
- Done when: logs load only when opened, pause and resume work, copy and download work, nothing polls while the box is hidden or the tab is in the background.

### Chunk 8: Tidy-ups
- Replace the large "Refresh Status" button with an icon button; move Log out into the header next to the theme toggle.
- Replace `style.display` toggles with the `hidden` class.
- `.success` / `.error` generic classes collide with `.status-bar.success`; rename the form message classes.
- Clarify "ADB Target Port" vs "Last known port".
- Visible focus rings and D-pad friendly tab order.
- Match `login.html` to the new theme.
- Update README screenshots and `API.md` if present.

### Chunk 9: Verification
- Screenshots in light and dark at desktop and phone width, attached to the PR.
- Run the emulator API test and unit tests. Confirm the CSP is unchanged.
- No claims of device validation unless done.

## Order

1, 2, 3, 4, 5, 6, 7, 8, 9. Chunk 4 needs the API change and can be a separate commit. Chunks 5 and 6 can swap. Chunk 7 needs chunk 1 (icons) and is easiest after chunk 3 (layout).

## Open decisions

- Final button name ("Run setup now" vs another).
- Whether "Switch Target Port Now" folds into the port card.
- Whether to include the Wireless Debugging hint in the Permissions box.
- Final brand-derived accent colour.
- Logs: whether to keep Stream Viewer's browser-side log history. It stores log lines in the browser, and this app's log can contain device addresses, so the proposal is to leave it out, or make it opt-in.
- Logs: green text on the dark box (Stream Viewer) or the ice-white used now.
