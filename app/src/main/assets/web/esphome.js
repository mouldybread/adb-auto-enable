// ESPHome box on the main page. Loaded after app.js; it uses showActivity and showResult from
// there when they exist. It is an external file because the Content-Security-Policy does not
// allow inline script. The box starts hidden and opens with the ESPHome button. Its open state
// is remembered in localStorage and restored only while the server is on. The key is never
// stored: it is fetched on request, shown for at most 60 seconds, and dropped on Hide, on a
// hidden tab and when a new key is made.
(function () {
    'use strict';
    var OPEN_KEY = 'adb-esphome-open';
    var KEY_SHOW_MS = 60000;
    var POLL_MS = 5000;
    var DOTS = '\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022';

    var card = null;
    var toggle = null;
    var state = null;
    var isOpen = false;
    var keyValue = null;
    var pollTimer = null;
    var keyTimer = null;
    var regenTimer = null;
    var regenArmed = false;

    function el(id) {
        return document.getElementById(id);
    }

    function icon(name) {
        return '<svg class="icon" aria-hidden="true"><use href="#i-' + name + '"></use></svg>';
    }

    function badge(ok, text) {
        return '<span class="status ' + (ok ? 'good' : 'bad') + ' compact">' + icon(ok ? 'check' : 'x') + text + '</span>';
    }

    function plain(text) {
        return '<span class="status compact">' + text + '</span>';
    }

    function setLabel(button, iconName, text) {
        button.innerHTML = icon(iconName) + '<span class="label">' + text + '</span>';
    }

    function flash(button, text) {
        var label = button.querySelector('.label');
        var original = label.dataset.original || label.textContent;
        label.dataset.original = original;
        label.textContent = text;
        setTimeout(function () {
            label.textContent = original;
            delete label.dataset.original;
        }, 2000);
    }

    function working(text) {
        if (typeof showActivity === 'function') {
            showActivity(text);
        }
    }

    function say(text, ok) {
        if (typeof showResult === 'function') {
            showResult(text, ok);
        }
    }

    function request(path, body) {
        var options = body === undefined ? {} : {
            method: 'POST',
            headers: {'Content-Type': 'application/x-www-form-urlencoded'},
            body: body
        };
        return fetch(path, options).then(function (r) {
            return r.json().catch(function () { return {}; }).then(function (data) {
                if (!r.ok) {
                    throw new Error(data.error || 'Request failed (' + r.status + ')');
                }
                return data;
            });
        });
    }

    // ---- Key ----

    function renderKey() {
        var shown = keyValue !== null;
        el('esphome-key').textContent = shown ? keyValue : DOTS;
        setLabel(el('esphome-key-show'), shown ? 'eye-off' : 'eye', shown ? 'Hide' : 'Show');
    }

    function hideKey() {
        clearTimeout(keyTimer);
        keyTimer = null;
        keyValue = null;
        if (card) {
            renderKey();
        }
    }

    function showKey() {
        if (keyValue !== null) {
            hideKey();
            return;
        }
        request('/api/esphome/key').then(function (data) {
            keyValue = data.key;
            renderKey();
            keyTimer = setTimeout(hideKey, KEY_SHOW_MS);
        }).catch(function (e) {
            say('Key: ' + e.message, false);
        });
    }

    function copyText(text) {
        if (navigator.clipboard && navigator.clipboard.writeText) {
            return navigator.clipboard.writeText(text).catch(function () { copyViaTextarea(text); });
        }
        copyViaTextarea(text);
        return Promise.resolve();
    }

    function copyViaTextarea(text) {
        var area = document.createElement('textarea');
        area.value = text;
        document.body.appendChild(area);
        area.select();
        document.execCommand('copy');
        document.body.removeChild(area);
    }

    function copyKey() {
        var button = el('esphome-key-copy');
        request('/api/esphome/key').then(function (data) {
            var key = data.key;
            data = null;
            return copyText(key).then(function () { key = null; });
        }).then(function () {
            flash(button, 'Copied');
        }).catch(function (e) {
            say('Copy failed: ' + e.message, false);
        });
    }

    function disarmRegenerate() {
        regenArmed = false;
        clearTimeout(regenTimer);
        regenTimer = null;
        var button = el('esphome-key-regenerate');
        button.className = 'small secondary';
        setLabel(button, 'reset', 'Regenerate');
    }

    function regenerateKey() {
        if (!regenArmed) {
            regenArmed = true;
            var button = el('esphome-key-regenerate');
            button.className = 'small warning';
            setLabel(button, 'reset', 'Press again');
            regenTimer = setTimeout(disarmRegenerate, 3000);
            return;
        }
        disarmRegenerate();
        hideKey();
        working('Making a new key...');
        request('/api/esphome/regenerate-key', '').then(function () {
            say('New key saved', true);
            refresh();
        }).catch(function (e) {
            say('Key: ' + e.message, false);
        });
    }

    // ---- State ----

    function render() {
        if (!state) {
            return;
        }
        card.classList.toggle('esphome-on', state.enabled);

        var status = el('esphome-state');
        status.innerHTML = !state.enabled ? plain('Off') : (state.running ? badge(true, 'Running') : plain('Starting'));
        status.title = state.name || '';

        var server = el('esphome-server-button');
        server.disabled = false;
        server.className = 'small ' + (state.enabled ? 'danger' : 'secondary');
        setLabel(server, state.enabled ? 'power' : 'play', state.enabled ? 'Disable' : 'Enable');

        el('esphome-control-state').innerHTML = state.controls ? badge(true, 'Allowed') : plain('Off');
        var control = el('esphome-control-button');
        control.disabled = false;
        control.className = 'small secondary';
        setLabel(control, state.controls ? 'power' : 'play', state.controls ? 'Disable' : 'Enable');

        var port = el('esphome-port');
        port.textContent = String(state.port);
        port.title = state.running ? 'Port in use' : 'Preferred port. The server is not running';
        el('esphome-clients').textContent = String(state.clients);
    }

    function schedule() {
        clearTimeout(pollTimer);
        pollTimer = null;
        if (isOpen && !document.hidden) {
            pollTimer = setTimeout(refresh, POLL_MS);
        }
    }

    function refresh() {
        return request('/api/esphome/status').then(function (data) {
            state = data;
            render();
        }).catch(function () {
            // The next poll tries again.
        }).then(schedule);
    }

    function change(body, doneText) {
        el('esphome-server-button').disabled = true;
        el('esphome-control-button').disabled = true;
        working('Updating ESPHome...');
        request('/api/esphome/settings', body).then(function (data) {
            state = data;
            render();
            say(doneText, true);
            setTimeout(refresh, 1500);
            setTimeout(refresh, 4000);
        }).catch(function (e) {
            say('ESPHome: ' + e.message, false);
            render();
        });
    }

    function toggleServer() {
        if (state) {
            change('enabled=' + (!state.enabled), state.enabled ? 'ESPHome disabled' : 'ESPHome enabled');
        }
    }

    function toggleControl() {
        if (state) {
            change('controls=' + (!state.controls), state.controls ? 'Control disabled' : 'Control enabled');
        }
    }

    // ---- Box ----

    function setOpen(next, persist) {
        isOpen = next;
        card.classList.toggle('hidden', !next);
        toggle.setAttribute('aria-expanded', String(next));
        if (persist) {
            try {
                localStorage.setItem(OPEN_KEY, next ? '1' : '0');
            } catch (e) {}
        }
        if (next) {
            refresh();
        } else {
            clearTimeout(pollTimer);
            pollTimer = null;
            hideKey();
            disarmRegenerate();
        }
    }

    function init() {
        card = el('esphome-card');
        toggle = el('esphome-toggle');
        if (!card || !toggle) {
            return;
        }
        toggle.addEventListener('click', function () {
            setOpen(!isOpen, true);
        });
        el('esphome-server-button').addEventListener('click', toggleServer);
        el('esphome-control-button').addEventListener('click', toggleControl);
        el('esphome-key-show').addEventListener('click', showKey);
        el('esphome-key-copy').addEventListener('click', copyKey);
        el('esphome-key-regenerate').addEventListener('click', regenerateKey);
        document.addEventListener('visibilitychange', function () {
            if (document.hidden) {
                hideKey();
                clearTimeout(pollTimer);
                pollTimer = null;
            } else if (isOpen) {
                refresh();
            }
        });
        renderKey();
        setLabel(el('esphome-key-copy'), 'copy', 'Copy');
        setLabel(el('esphome-key-regenerate'), 'reset', 'Regenerate');

        request('/api/esphome/status').then(function (data) {
            state = data;
            render();
            var saved = false;
            try {
                saved = localStorage.getItem(OPEN_KEY) === '1';
            } catch (e) {}
            if (data.enabled && saved) {
                setOpen(true, false);
            }
        }).catch(function () {});
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();