#!/usr/bin/env node
'use strict';
// Snapshot of the web interface for the README: the real index.html, style.css and scripts from the
// app's assets, served to headless Chromium together with a fake device that answers with fixed
// example data. The picture is drawn twice, once with the dark theme and once with the light theme,
// and each is the same on every run, apart from fonts, so the same runner (the GUI snapshot
// workflow) always gives the same files.
//
// Needs Playwright, which is not a dependency of the app and is not saved in the repository:
//
//   npm install --no-save playwright@1.66.0
//   npx playwright install chromium
//   node scripts/ci/gui-snapshot.js [output folder]
//
// The default output folder is docs/images. It gets web-interface-dark.png and
// web-interface-light.png.

const fs = require('fs');
const http = require('http');
const path = require('path');
const { chromium } = require('playwright');

const ROOT = path.join(__dirname, '..', '..');
const WEB = path.join(ROOT, 'app', 'src', 'main', 'assets', 'web');
const OUT_DIR = path.resolve(process.argv[2] || path.join(ROOT, 'docs', 'images'));

const THEMES = ['dark', 'light'];
// The browser window is wider than the page, and the picture is cut to the page plus PAD pixels.
const WIDTH = 1000;
const PAD = 20;
const SCALE = 2;

// What the device reports: paired, the target port answers, the last boot run worked, and every
// setting is on. The fixed address replaces the {{deviceIP}} placeholder the real server fills in.
const DEVICE_IP = '192.168.1.50';
const STATUS = {
    isPaired: true,
    adb5555Available: true,
    lastStatus: 'Success: ADB is available on port 5555',
    currentPort: 41735,
    lastKnownPort: 41735,
    portState: 'found',
    targetPort: 5555,
    secureSettingsGranted: true,
    wirelessDebuggingOn: true,
    switchPortEnabled: true,
    webServerEnabled: true,
};
const ESPHOME_STATUS = {
    enabled: true,
    running: true,
    controls: true,
    name: 'adb-auto-enable-1a2b',
    port: 6056,
    clients: 1,
};
const LOGS = [
    '12-16 08:00:01 Boot completed received',
    '12-16 08:00:02 Waiting for the network',
    '12-16 08:00:06 Network is up at 192.168.1.50',
    '12-16 08:00:07 Wireless debugging is on',
    '12-16 08:00:09 Discovered the wireless debugging port 41735',
    '12-16 08:00:10 Connected to the device over wireless debugging',
    '12-16 08:00:11 Switching ADB to port 5555',
    '12-16 08:00:14 Port 5555 answers',
    '12-16 08:00:14 Boot setup finished',
].join('\n');

const TYPES = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'application/javascript; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.svg': 'image/svg+xml; charset=utf-8',
};
const JSON_TYPE = 'application/json';

function send(res, status, type, body) {
    res.writeHead(status, { 'Content-Type': type, 'Cache-Control': 'no-store' });
    res.end(body);
}

function handle(req, res) {
    const url = new URL(req.url, 'http://localhost');
    const route = url.pathname;
    if (req.method === 'POST') {
        req.resume();
        req.on('end', () => send(res, 200, JSON_TYPE, JSON.stringify({ success: true, message: 'ok' })));
        return;
    }
    if (route === '/api/status') return send(res, 200, JSON_TYPE, JSON.stringify(STATUS));
    if (route === '/api/esphome/status') return send(res, 200, JSON_TYPE, JSON.stringify(ESPHOME_STATUS));
    if (route === '/api/token') return send(res, 200, JSON_TYPE, JSON.stringify({ exists: true }));
    if (route === '/api/logs') return send(res, 200, JSON_TYPE, JSON.stringify({ logs: LOGS }));
    if (route.startsWith('/api/')) return send(res, 200, JSON_TYPE, '{}');

    const name = route === '/' ? 'index.html' : route.slice(1);
    const file = path.join(WEB, name);
    if (!/^[A-Za-z0-9._-]+$/.test(name) || !fs.existsSync(file)) return send(res, 404, 'text/plain', 'Not Found');
    let body = fs.readFileSync(file);
    if (name === 'index.html') body = body.toString('utf8').split('{{deviceIP}}').join(DEVICE_IP);
    return send(res, 200, TYPES[path.extname(name)] || 'application/octet-stream', body);
}

function listen() {
    return new Promise((resolve) => {
        const server = http.createServer(handle);
        server.listen(0, '127.0.0.1', () => resolve(server));
    });
}

async function draw(browser, base, theme, problems) {
    const context = await browser.newContext({
        viewport: { width: WIDTH, height: 2400 },
        deviceScaleFactor: SCALE,
        colorScheme: theme,
    });
    // theme.js reads this before the first paint, so the page uses this theme whatever the browser prefers.
    await context.addInitScript((mode) => {
        try { window.localStorage.setItem('adb-theme', mode); } catch (e) { /* storage blocked */ }
    }, theme);
    const page = await context.newPage();
    page.on('pageerror', (error) => problems.push(theme + ' page error: ' + error.message));
    page.on('console', (message) => { if (message.type() === 'error') problems.push(theme + ' console: ' + message.text()); });

    await page.goto(base + '/');
    await page.waitForFunction(() => document.getElementById('pairing-status').textContent === 'Paired');
    const applied = await page.evaluate(() => document.documentElement.getAttribute('data-theme'));
    if (applied !== theme) throw new Error('The page used the theme "' + applied + '", not "' + theme + '"');

    // Open the ESPHome box and the log box, so the picture shows the whole interface.
    await page.click('#esphome-toggle');
    await page.waitForFunction(() => document.getElementById('esphome-state').textContent === 'Running');
    await page.click('#logs-toggle-button');
    await page.waitForFunction(() => document.getElementById('logs-container').textContent.indexOf('Boot setup finished') >= 0);
    await page.waitForFunction(() => Array.from(document.images).every((img) => img.complete && img.naturalWidth > 0));

    // Move the pointer away so no button is drawn in its hover state, and let the transitions end.
    await page.mouse.move(0, 0);
    await page.waitForTimeout(600);

    // The page's own edges: the header and every visible card.
    const box = await page.evaluate(() => {
        const items = Array.from(document.querySelectorAll('.page-header, .card')).filter((el) => el.offsetParent !== null);
        const rects = items.map((el) => el.getBoundingClientRect());
        return {
            left: Math.min.apply(null, rects.map((r) => r.left)),
            right: Math.max.apply(null, rects.map((r) => r.right)),
            bottom: Math.max.apply(null, rects.map((r) => r.bottom)) + window.scrollY,
        };
    });
    const x = Math.max(0, Math.floor(box.left) - PAD);
    const width = Math.min(WIDTH, Math.ceil(box.right) + PAD) - x;
    const out = path.join(OUT_DIR, 'web-interface-' + theme + '.png');
    await page.screenshot({
        path: out,
        clip: { x, y: 0, width, height: Math.ceil(box.bottom) + PAD },
        animations: 'disabled',
    });
    await context.close();
    console.log('Wrote ' + out + ' (' + fs.statSync(out).size + ' bytes)');
}

async function main() {
    const server = await listen();
    const base = 'http://127.0.0.1:' + server.address().port;
    const browser = await chromium.launch();
    const problems = [];
    try {
        fs.mkdirSync(OUT_DIR, { recursive: true });
        for (const theme of THEMES) {
            await draw(browser, base, theme, problems);
        }
    } finally {
        await browser.close();
        server.close();
    }
    if (problems.length > 0) {
        console.error(problems.join('\n'));
        throw new Error('The page reported errors while it was drawn');
    }
}

main().catch((error) => {
    console.error('FAIL ' + (error && error.message ? error.message : error));
    process.exit(1);
});
