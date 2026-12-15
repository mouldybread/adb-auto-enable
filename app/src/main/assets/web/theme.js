// Theme for the login page and the main page: sets data-theme (light or dark) from localStorage or
// the system setting before the page paints, then wires the Auto / Light / Dark button. It is an
// external file, and not inline, because the Content-Security-Policy does not allow inline script.
// The login page is served without the access code and cannot use app.js, so both pages load this
// file. The button icons are drawn here so they also work on the login page.
(function () {
    var KEY = 'adb-theme';
    var NS = 'http://www.w3.org/2000/svg';
    var modes = ['auto', 'light', 'dark'];
    var labels = {auto: 'Auto', light: 'Light', dark: 'Dark'};
    var icons = {
        auto: [['circle', {cx: 12, cy: 12, r: 9}], ['path', {d: 'M12 3a9 9 0 0 1 0 18z', fill: 'currentColor'}]],
        light: [['circle', {cx: 12, cy: 12, r: 4}], ['path', {d: 'M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4'}]],
        dark: [['path', {d: 'M21 12.8A9 9 0 1 1 11.2 3 7 7 0 0 0 21 12.8z'}]]
    };
    var current = 'auto';
    var query = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;

    try {
        var saved = localStorage.getItem(KEY);
        if (saved === 'light' || saved === 'dark') {
            current = saved;
        }
    } catch (e) {}

    function resolve(mode) {
        if (mode === 'auto') {
            return query && query.matches ? 'dark' : 'light';
        }
        return mode;
    }

    function setTheme(mode) {
        document.documentElement.setAttribute('data-theme', resolve(mode));
    }

    function drawIcon(mode) {
        var svg = document.createElementNS(NS, 'svg');
        svg.setAttribute('class', 'icon');
        svg.setAttribute('viewBox', '0 0 24 24');
        svg.setAttribute('aria-hidden', 'true');
        icons[mode].forEach(function (shape) {
            var el = document.createElementNS(NS, shape[0]);
            Object.keys(shape[1]).forEach(function (name) {
                el.setAttribute(name, shape[1][name]);
            });
            svg.appendChild(el);
        });
        return svg;
    }

    function apply(mode, button) {
        setTheme(mode);
        while (button.firstChild) {
            button.removeChild(button.firstChild);
        }
        button.appendChild(drawIcon(mode));
        button.appendChild(document.createTextNode(labels[mode]));
        button.setAttribute('aria-label', 'Theme: ' + mode + '. Click to change.');
    }

    setTheme(current);
    if (query) {
        var onChange = function () {
            if (current === 'auto') {
                setTheme('auto');
            }
        };
        if (query.addEventListener) {
            query.addEventListener('change', onChange);
        } else if (query.addListener) {
            query.addListener(onChange);
        }
    }

    function init() {
        var button = document.getElementById('theme-toggle');
        if (!button) {
            return;
        }
        button.addEventListener('click', function () {
            current = modes[(modes.indexOf(current) + 1) % modes.length];
            try {
                if (current === 'auto') {
                    localStorage.removeItem(KEY);
                } else {
                    localStorage.setItem(KEY, current);
                }
            } catch (e) {}
            apply(current, button);
        });
        apply(current, button);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
