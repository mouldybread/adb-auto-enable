// Theme for the login page and the main page: sets data-theme from localStorage before the page
// paints, then wires the Auto / Light / Dark button. It is an external file, and not inline,
// because the Content-Security-Policy does not allow inline script. The login page is served
// without the access code and cannot use app.js, so both pages load this file.
(function () {
    var KEY = 'adb-theme';
    var modes = ['auto', 'light', 'dark'];
    var labels = {
        auto: '\uD83C\uDF13 Auto',
        light: '\u2600\uFE0F Light',
        dark: '\uD83C\uDF19 Dark'
    };
    var current = 'auto';

    try {
        var saved = localStorage.getItem(KEY);
        if (saved === 'light' || saved === 'dark') {
            current = saved;
            document.documentElement.setAttribute('data-theme', saved);
        }
    } catch (e) {}

    function apply(mode, button) {
        if (mode === 'auto') {
            document.documentElement.removeAttribute('data-theme');
        } else {
            document.documentElement.setAttribute('data-theme', mode);
        }
        button.textContent = labels[mode];
        button.setAttribute('aria-label', 'Theme: ' + mode + '. Click to change.');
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