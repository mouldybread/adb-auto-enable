(function () {
    const originalFetch = window.fetch.bind(window);

    // If the session is no longer valid (for example the code was regenerated), reload to show the login page.
    window.fetch = function () {
        return originalFetch.apply(null, arguments).then(function (response) {
            if (response.status === 401) {
                window.location.reload();
            }
            return response;
        });
    };

    window.logout = function () {
        originalFetch('/api/logout', {method: 'POST'}).finally(function () {
            window.location.reload();
        });
    };
})();
