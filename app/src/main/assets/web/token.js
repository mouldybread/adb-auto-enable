// API token box on the main page. Loaded after app.js; it uses showResult from there when it
// exists. The device keeps only a hash of the token, so a new token is shown once, right after it
// is made. It is held in one variable until Hide, a new action or leaving the page, and is never
// stored. Replace and Remove need a second press within three seconds.
(function () {
    'use strict';
    var ARM_MS = 3000;

    var exists = null;
    var token = null;
    var armed = null;
    var armTimer = null;
    var busy = false;

    function el(id) {
        return document.getElementById(id);
    }

    function say(text, ok) {
        if (typeof showResult === 'function') {
            showResult(text, ok);
        }
    }

    function request(path, post) {
        return fetch(path, post ? {method: 'POST'} : {}).then(function (r) {
            return r.json().catch(function () { return {}; }).then(function (data) {
                if (!r.ok) {
                    throw new Error(data.error || 'Request failed (' + r.status + ')');
                }
                return data;
            });
        });
    }

    function render() {
        el('token-state').textContent = exists === null ? 'Checking…' : (exists ? 'Set' : 'None');
        var shown = token !== null;
        el('token-value').textContent = shown ? token : '';
        el('token-row').classList.toggle('hidden', !shown);
        var make = el('token-make');
        make.textContent = armed === 'replace' ? 'Press again to confirm' : (exists ? 'Replace' : 'Generate token');
        make.disabled = busy || exists === null;
        var revoke = el('token-revoke');
        revoke.textContent = armed === 'revoke' ? 'Press again to confirm' : 'Remove';
        revoke.disabled = busy || exists !== true;
    }

    function disarm() {
        clearTimeout(armTimer);
        armTimer = null;
        armed = null;
    }

    function arm(what, warning) {
        disarm();
        armed = what;
        armTimer = setTimeout(function () {
            armTimer = null;
            armed = null;
            render();
        }, ARM_MS);
        say(warning, false);
        render();
    }

    function refresh() {
        request('/api/token').then(function (data) {
            exists = data.exists === true;
            render();
        }).catch(function (e) {
            say('API token: ' + e.message, false);
        });
    }

    function make() {
        if (busy) {
            return;
        }
        if (exists && armed !== 'replace') {
            arm('replace', 'Press Replace again. Scripts that use the old token stop working.');
            return;
        }
        disarm();
        token = null;
        busy = true;
        render();
        request('/api/token/regenerate', true).then(function (data) {
            if (typeof data.token !== 'string' || !/^[0-9a-f]{64}$/.test(data.token)) {
                throw new Error('the device sent no token');
            }
            token = data.token;
            exists = true;
            say('New API token made. Copy it now: it is shown only once.', true);
        }).catch(function (e) {
            say('API token: ' + e.message, false);
        }).then(function () {
            busy = false;
            render();
        });
    }

    function revoke() {
        if (busy || exists !== true) {
            return;
        }
        if (armed !== 'revoke') {
            arm('revoke', 'Press Remove again. Scripts that use the token stop working.');
            return;
        }
        disarm();
        token = null;
        busy = true;
        render();
        request('/api/token/revoke', true).then(function () {
            exists = false;
            say('API token removed.', true);
        }).catch(function (e) {
            say('API token: ' + e.message, false);
        }).then(function () {
            busy = false;
            render();
        });
    }

    function copy() {
        if (token === null) {
            return;
        }
        var done = function () { say('Token copied.', true); };
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(token).then(done, function () {
                say('Copy failed. Select the token and copy it by hand.', false);
            });
        } else {
            say('Copy failed. Select the token and copy it by hand.', false);
        }
    }

    function hide() {
        token = null;
        render();
    }

    function init() {
        if (!el('token-card')) {
            return;
        }
        el('token-make').addEventListener('click', make);
        el('token-revoke').addEventListener('click', revoke);
        el('token-copy').addEventListener('click', copy);
        el('token-hide').addEventListener('click', hide);
        window.addEventListener('pagehide', function () {
            token = null;
            disarm();
        });
        render();
        refresh();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
}());
