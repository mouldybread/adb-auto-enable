# Web UI overhaul plan

Status: draft plan. Work lands as commits on `feat/web-ui-overhaul`, one chunk at a time. Tick the boxes in the PR description as chunks finish.

## Goals

1. Replace emoji with monochrome icons that follow the text colour.
2. Move the blue "tip" boxes into `?` tooltips.
3. Re-theme the page around the new logo colours, keeping red/green for failure/success only.
4. Stop using full-width cards for small controls.
5. Merge duplicate controls (web server on/off, port switching on/off).
6. Add an always-visible Permissions box.
7. Clean up the pairing box.

## Current state (main at 6605d31)

Files: `app/src/main/assets/web/` `index.html`, `app.js`, `style.css`, `login.html`, `login.js`, `theme.js`, `session.js`, `logo.svg`.

- The header in `index.html` and `login.html` already uses `/logo.svg` (new logo, from #78). No wrench is left in the markup. If a wrench still shows, it is a cached favicon or an old build. Chunk 1 checks this.
- Emoji are used in every card title, every button, the theme toggle (`🌓 Auto`) and the status values (`✓`, `✗`, `✅`).
- Seven `.instruction` blue boxes: Initial Pairing, Device Paired, Secure Settings, Target Port, Port Switching, Automatic Recovery, Switch Target Port, Web Interface Control, Testing. Plus the `.info` note and a `<p><em>` under pairing.
- Web Interface Control has two buttons (`toggleWebServer` true/false). `/api/status` does not return the web server setting, so the page cannot know which one applies.
- Port switching shows an On/Off row plus two buttons. The state is already clear from the button.
- Secure Settings card is hidden unless paired and not granted. Once granted it disappears and nothing says so.
- "Switch Target Port" card (`switchPort`) and "Save & Switch" overlap.
- Testing card runs `POST /api/test`, which runs the real boot configuration sequence.
- `style.css` repeats the whole dark variable block twice (explicit `data-theme="dark"` and the media query).

## Constraints

- The Content-Security-Policy forbids inline scripts and inline `style` attributes (#75). Icons must be inline `<svg>` elements or same-origin files. Show/hide must use the `hidden` class or `element.style` from JS (not `style="..."` in markup). Buttons keep using `data-action`.
- The page is used on touch phones, desktop browsers and sometimes a TV browser. Tooltips cannot rely on hover.
- API paths stay as they are. Only additions to `/api/status` are planned.
- Nothing here is validated on a real device. Check in light and dark themes and at phone width.

## Chunks

### Chunk 1: Theme and icon foundation
- Palette from the logo (navy `#09192E`, ice `#E6EDF3`). Derive: page background, card, border, heading, primary button, focus ring. Success green and failure red stay separate semantic variables and are not part of the brand colours.
- Check contrast (WCAG AA, 4.5:1 for text, 3:1 for icons/borders) for both themes, including buttons, `.status` pills, the status bar and placeholders.
- Fold the duplicated dark variable block in `style.css` into one.
- Add an inline SVG icon set (stroke icons using `currentColor`): refresh, logout, link, key, check, x, info/help, play, power, theme (sun/moon/auto), copy, shield, plug. Remove every emoji from `index.html`, `login.html`, `app.js` (`✓ Copied!`, status values) and `theme.js` (`🌓 Auto`).
- Status values show icon plus word, never colour alone.
- Confirm the header logo and favicon render with the new logo. Add a cache-friendly check that `/logo.svg` is served without the access code (already done in #78).
- Done when: no emoji in the web assets, both themes pass the contrast check.

### Chunk 2: Tooltips replace tip boxes
- Add a `?` button next to card titles. It opens a small popover with the text from the current blue box. Keyboard and touch friendly: `button` with `aria-expanded`, `aria-controls`, Enter/Space toggles, Esc and outside click close, one popover open at a time.
- Wire through `data-action="toggleHelp"` (CSP-safe). No hover-only behaviour.
- Move each tip: Port Configuration, Port Switching, Automatic Recovery, Web Interface Control, Run sequence, Permissions. The `.info` "port switching is off" note becomes a disabled-button tooltip.
- Keep the pairing steps visible as a short numbered list (needed to complete the task, not an optional tip).
- Done when: no `.instruction` boxes remain except where noted, popovers work with keyboard only.

### Chunk 3: Layout, compact cards
- Status card stays full width but tighter (two-column grid on wide screens).
- A "Controls" row of small cards, wrapping on narrow screens: Run sequence, Web interface, Port switching.
- Port Target card holds the port field, Save, and Save & switch. Decide whether "Switch Target Port Now" folds into this card (proposed: yes, as a secondary action, shown only when the port is not available and switching is on).
- Automatic Recovery shrinks to a row inside the Port switching area, only visible when switching is off.
- Live Logs stays full width and becomes collapsible.
- Done when: nothing narrow stretches full width, phone width has no horizontal scroll.

### Chunk 4: Merged controls
- Web server: one toggle button. It says "Disable" when on and "Enable" when off. Needs a new `webServerEnabled` field in `/api/status` (read from the `web_server_enabled` preference), documented in `API.md` and covered in `emulator-api-test.sh`. Keep the confirm dialog for Disable.
- Port switching: one toggle button, no state row. Label reflects the action ("Turn off port switching" / "Turn on port switching"). Save & switch is disabled with a tooltip while off (replaces the `.info` note).
- Rename Testing to "Run setup sequence" (button: "Run setup now"). Tooltip says it runs the same sequence as boot: enable Wireless Debugging, find the port, switch (if on). Endpoint `POST /api/test` unchanged.
- Done when: each of these is a single control, status survives a refresh.

### Chunk 5: Permissions box
- Always shown once paired (before pairing it says "Pair first").
- Granted: green status, no button.
- Not granted: red status, Wireless Debugging state, and a "Request again" button (`POST /api/permission`).
- Optional hint when Wireless Debugging is off: say that the modern Wireless debugging toggle (not legacy ADB over TCP) must be on. Drop this line if it is not wanted.
- Done when: the box is visible in both states and matches `secureSettingsGranted` from `/api/status`.

### Chunk 6: Pairing box cleanup
- Three numbered steps, short text. Pairing code and port in one row; Pair button disabled until both are filled. Code field: numeric keypad, no autocomplete.
- Show the result of pairing inline in the card as well as in the top bar.
- Replace the separate "Device Paired" card with a status row in the system status card (Paired, plus a small "Reset pairing" danger button).
- Done when: pairing needs one card, and the paired state needs no extra card.

### Chunk 7: Tidy-ups
- Replace the large "Refresh Status" button with an icon button (status already auto-refreshes every 5 s). Put Log out in the header next to the theme toggle.
- Replace `style.display` toggles with the `hidden` class.
- `copyLogs` uses the global `event`; pass the button in instead.
- `.success` / `.error` generic classes collide with `.status-bar.success`; rename the form message classes.
- Clarify labels: "ADB Target Port" vs "Last known port".
- Visible focus rings and D-pad friendly tab order.
- Match `login.html` to the new theme.
- Update README screenshots and `API.md` if present.

### Chunk 8: Verification
- Screenshots in light and dark at desktop and phone width, attached to the PR.
- Run the emulator API test and unit tests. Confirm the CSP is unchanged (no inline `style` attributes in the markup).
- No claims of device validation unless done.

## Order

1 -> 2 -> 3 -> 4 -> 5 -> 6 -> 7 -> 8. Chunk 4 needs the API change and can be a separate commit. Chunks 5 and 6 can swap.

## Open decisions

- Final button name ("Run setup now" vs another).
- Whether "Switch Target Port Now" folds into the port card.
- Whether to include the Wireless Debugging hint in the Permissions box.
- Final brand-derived accent colour.
