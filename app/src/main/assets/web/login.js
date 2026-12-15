document.getElementById('login-form').addEventListener('submit', function (event) {
    event.preventDefault();

    const code = document.getElementById('code').value;
    const errorDiv = document.getElementById('login-error');
    errorDiv.classList.add('hidden');

    fetch('/api/login', {
        method: 'POST',
        headers: {'Content-Type': 'application/x-www-form-urlencoded'},
        body: 'code=' + encodeURIComponent(code)
    })
    .then(function (response) {
        return response.json().then(function (data) {
            return {ok: response.ok, data: data};
        });
    })
    .then(function (result) {
        if (result.ok && result.data.success) {
            window.location.reload();
            return;
        }
        errorDiv.textContent = result.data.error || 'Login failed';
        errorDiv.classList.remove('hidden');
    })
    .catch(function (e) {
        errorDiv.textContent = 'Error: ' + e.message;
        errorDiv.classList.remove('hidden');
    });
});
