// The code is shown on the device as "123 456", so the box adds that space as the digits are
// typed or pasted. Anything that is not a digit is dropped, and at most six digits are kept.
document.getElementById('code').addEventListener('input', function (event) {
    const digits = event.target.value.replace(/\D/g, '').slice(0, 6);
    event.target.value = digits.length > 3 ? digits.slice(0, 3) + ' ' + digits.slice(3) : digits;
});

document.getElementById('login-form').addEventListener('submit', function (event) {
    event.preventDefault();

    const code = document.getElementById('code').value.replace(/\D/g, '');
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
