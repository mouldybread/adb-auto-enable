        let autoRefreshPaused = false;
        let logsRefreshInterval;
        
        // Icons come from the sprite at the top of index.html. They are drawn in the text colour.
        function icon(name) {
            return '<svg class="icon" aria-hidden="true"><use href="#i-' + name + '"></use></svg>';
        }
        
        // A status value is always an icon and a word, so it never relies on colour alone.
        function badge(ok, text) {
            return '<span class="status ' + (ok ? 'good' : 'bad') + '">' + icon(ok ? 'check' : 'x') + text + '</span>';
        }
        
        // A button that flips a setting. It always names what pressing it does, so the button is
        // also the state: "Disable" means it is on now, "Enable" means it is off now.
        function setToggle(button, arg, iconName, text, kind) {
            button.disabled = false;
            button.dataset.arg = arg;
            button.className = kind;
            button.innerHTML = icon(iconName) + text;
        }
        
        // The ? buttons next to a card title open a short help note under the title. One note is
        // open at a time. A click elsewhere or the Escape key closes it.
        function setHelp(id, open) {
            const note = document.getElementById(id);
            const button = document.querySelector('[data-action="toggleHelp"][data-arg="' + id + '"]');
            if (note) {
                note.classList.toggle('hidden', !open);
            }
            if (button) {
                button.setAttribute('aria-expanded', String(open));
            }
        }
        
        function closeHelp(exceptId) {
            document.querySelectorAll('.help-pop').forEach(note => {
                if (note.id !== exceptId && !note.classList.contains('hidden')) {
                    setHelp(note.id, false);
                }
            });
        }
        
        function toggleHelp(id) {
            const note = document.getElementById(id);
            if (!note) {
                return;
            }
            const willOpen = note.classList.contains('hidden');
            closeHelp(id);
            setHelp(id, willOpen);
        }
        
        function showActivity(text) {
            const bar = document.getElementById('top-status-bar');
            const spinner = document.getElementById('status-spinner');
            const textEl = document.getElementById('status-text');
            bar.className = 'status-bar';
            spinner.style.display = 'block';
            textEl.textContent = text;
        }
        
        function showResult(text, isSuccess) {
            const bar = document.getElementById('top-status-bar');
            const spinner = document.getElementById('status-spinner');
            const textEl = document.getElementById('status-text');
            bar.className = 'status-bar ' + (isSuccess ? 'success' : 'error');
            spinner.style.display = 'none';
            textEl.textContent = text;
        }
        
        // The pairing outcome also shows under the pairing fields, as an icon and a word, so it
        // is next to the thing the user just did and not only in the bar at the top.
        function setPairResult(ok, text) {
            const el = document.getElementById('pair-result');
            el.className = 'status ' + (ok ? 'good' : 'bad');
            el.innerHTML = icon(ok ? 'check' : 'x');
            el.appendChild(document.createTextNode(text));
        }
        
        function clearPairResult() {
            const el = document.getElementById('pair-result');
            el.className = 'status hidden';
            el.textContent = '';
        }
        
        // The Pair button stays off until both the code and the port are filled in.
        function updatePairButton() {
            const code = document.getElementById('pair-code').value.trim();
            const port = document.getElementById('pair-port').value.trim();
            document.getElementById('pair-button').disabled = !(code && port);
        }
        
        function onPairInput() {
            clearPairResult();
            updatePairButton();
        }
        
        // What the "Last known port" box says. A port that answers always wins; otherwise the
        // boot state explains why there is none. A failed run shows "Not found" even when a port
        // is stored, because that port is old (Fixes #62). A known port that stopped answering
        // after a run that worked keeps its number.
        function lastKnownPortText(data) {
            if (data.currentPort > 0) {
                return String(data.currentPort);
            }
            if (data.portState === 'discovering') {
                return 'Discovery in progress';
            }
            if (data.portState === 'failed') {
                return 'Not found';
            }
            if (data.lastKnownPort > 0) {
                return data.lastKnownPort + ' (not responding)';
            }
            return 'Not discovered yet';
        }
        
        // What the "Last Boot Status" line says. It describes how the last boot run ended, not what
        // is true now: the target port can come up after a run gave up, or be fixed by hand. So when
        // the run reported a failure but the target port answers, say so next to it. Not done when
        // port switching is off, because the target port is not the goal then.
        function lastStatusText(data) {
            const status = data.lastStatus || '';
            const portSwitching = data.switchPortEnabled !== false;
            if (portSwitching && data.adb5555Available && /^Failed/.test(status)) {
                return status + ' (but port ' + data.targetPort + ' is available now)';
            }
            return status;
        }
        
        // What the "Last recovery" line says. Only shown with port switching off, where the app
        // recovers by itself after network changes.
        function lastRecoveryText(data) {
            const labels = {
                healthy: 'Checked, nothing to fix',
                recovered: 'Wireless debugging restored',
                refused: 'Android turned wireless debugging off again. Approve this network on the device',
                exhausted: 'Wireless debugging port not found'
            };
            if (!data.lastReconcile) {
                return 'None yet';
            }
            const text = labels[data.lastReconcile] || data.lastReconcile;
            return data.lastReconcileAt > 0
                ? text + ' (' + new Date(data.lastReconcileAt).toLocaleString() + ')'
                : text;
        }
        
        function findPort() {
            const button = document.getElementById('find-port-button');
            button.disabled = true;
            showActivity('Looking for the wireless debugging port...');
            
            fetch('/api/findport', {method: 'POST'})
                .then(r => r.json())
                .then(data => {
                    if (data.success) {
                        showResult(data.message, true);
                    } else {
                        showResult(data.message || data.error || 'Find port failed', false);
                    }
                    setTimeout(() => {
                        refreshStatus();
                        refreshLogs();
                    }, 5000);
                })
                .catch(e => {
                    showResult('Error: ' + e.message, false);
                })
                .finally(() => {
                    button.disabled = false;
                });
        }

        function refreshStatus() {
            fetch('/api/status')
                .then(r => r.json())
                .then(data => {
                    const switchPortEnabled = data.switchPortEnabled !== false;
                    const webServerEnabled = data.webServerEnabled !== false;
                    
                    document.getElementById('pairing-status').innerHTML =
                        badge(data.isPaired, data.isPaired ? 'Paired' : 'Not paired');
                    if (!switchPortEnabled) {
                        document.getElementById('port-status').innerHTML =
                            '<span class="status">Not used (port switching is off)</span>';
                    } else {
                        document.getElementById('port-status').innerHTML =
                            badge(data.adb5555Available, data.adb5555Available ? 'Available' : 'Not available');
                    }
                    document.getElementById('last-status').textContent = lastStatusText(data);
                    document.getElementById('current-port').textContent = lastKnownPortText(data);
                    
                    const portInput = document.getElementById('target-port-input');
                    if (document.activeElement !== portInput) {
                        portInput.value = data.targetPort;
                    }
                    
                    // Pairing needs one card. Once paired it goes away, and the status card shows the
                    // paired state with a small Reset Pairing button in the same row.
                    document.getElementById('pairing-card').style.display = data.isPaired ? 'none' : 'block';
                    document.getElementById('reset-pairing-button').classList.toggle('hidden', !data.isPaired);
                    
                    // The permission box is always shown. A granted permission shows as granted
                    // whether or not the device is paired. Without it, the box says "Pair first"
                    // before pairing, and after pairing it shows the Wireless debugging state and
                    // the button to ask again.
                    const granted = data.secureSettingsGranted === true;
                    const missing = data.isPaired && !granted;
                    let permissionHtml = '<span class="status">Pair first</span>';
                    if (granted) {
                        permissionHtml = badge(true, 'Granted');
                    } else if (data.isPaired) {
                        permissionHtml = badge(false, 'Not granted');
                    }
                    document.getElementById('permission-status').innerHTML = permissionHtml;
                    document.getElementById('wireless-debugging-status').innerHTML =
                        badge(!!data.wirelessDebuggingOn, data.wirelessDebuggingOn ? 'On' : 'Off');
                    document.getElementById('wireless-debugging-row').classList.toggle('hidden', !missing);
                    document.getElementById('wireless-debugging-hint').classList.toggle('hidden', !(missing && !data.wirelessDebuggingOn));
                    document.getElementById('secure-settings-retry-button').classList.toggle('hidden', !missing);
                    
                    // "Switch Now" sits in the port card and only shows when the target port is not
                    // available and port switching is on.
                    document.getElementById('switch-now-button').style.display =
                        (data.adb5555Available || !switchPortEnabled) ? 'none' : 'inline-block';
                    
                    setToggle(document.getElementById('switch-port-button'),
                        switchPortEnabled ? 'false' : 'true',
                        switchPortEnabled ? 'power' : 'play',
                        switchPortEnabled ? 'Turn Off' : 'Turn On',
                        switchPortEnabled ? 'warning' : 'secondary');
                    setToggle(document.getElementById('web-server-button'),
                        webServerEnabled ? 'false' : 'true',
                        webServerEnabled ? 'power' : 'play',
                        webServerEnabled ? 'Disable' : 'Enable',
                        webServerEnabled ? 'danger' : 'secondary');
                    
                    const saveSwitchBtn = document.getElementById('save-switch-button');
                    saveSwitchBtn.disabled = !switchPortEnabled;
                    saveSwitchBtn.style.opacity = switchPortEnabled ? '' : '0.5';
                    saveSwitchBtn.style.cursor = switchPortEnabled ? '' : 'not-allowed';
                    saveSwitchBtn.title = switchPortEnabled ? '' : 'Port switching is off. Turn it on to switch the port.';
                    document.getElementById('find-port-card').style.display = switchPortEnabled ? 'none' : 'block';
                    document.getElementById('last-recovery').textContent = lastRecoveryText(data);
                });
        }
        
        function saveTargetPort() {
            const port = document.getElementById('target-port-input').value;
            
            showActivity('Saving target port...');
            
            fetch('/api/port', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'port=' + port
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    showResult(data.message, true);
                    refreshStatus();
                } else {
                    showResult(data.error || 'Failed to update port', false);
                }
            })
            .catch(e => {
                showResult('Error: ' + e.message, false);
            });
        }
        
        function saveAndSwitchPort() {
            const port = document.getElementById('target-port-input').value;
            
            showActivity('Saving port and switching...');
            
            fetch('/api/port', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'port=' + port
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    return fetch('/api/switch', {method: 'POST'});
                } else {
                    throw new Error(data.error || 'Failed to update port');
                }
            })
            .then(r => r.json())
            .then(data => {
                if (data.success === false) {
                    showResult('Port saved. ' + data.message, true);
                    refreshStatus();
                    return;
                }
                showResult('Port saved and switch initiated! Check logs below.', true);
                refreshStatus();
                refreshLogs();
            })
            .catch(e => {
                showResult('Error: ' + e.message, false);
            });
        }
        
        function toggleSwitchPort(enable) {
            showActivity('Updating port switching setting...');
            
            fetch('/api/switchport', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'enabled=' + enable
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    const detail = data.switchPortEnabled ?
                        'The port switch will run on the next boot.' :
                        'Wireless Debugging will be enabled on the next boot and recovered after network changes.';
                    showResult(data.message + '. ' + detail, true);
                    refreshStatus();
                } else {
                    showResult(data.error || 'Failed to update setting', false);
                }
            })
            .catch(e => {
                showResult('Error: ' + e.message, false);
            });
        }
        
        function toggleWebServer(enable) {
            if (!enable && !confirm('Are you sure you want to disable the web server? Once disabled, you will need to restart the app or use another method to access configuration settings.')) {
                return;
            }
            
            showActivity('Updating web server setting...');
            
            fetch('/api/webserver', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'enabled=' + enable
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    showResult(data.message, true);
                    refreshStatus();
                } else {
                    showResult(data.error || 'Failed to update setting', false);
                }
            })
            .catch(e => {
                showResult('Web server setting updated. If disabled, connection will close shortly.', true);
            });
        }
        
        function refreshLogs() {
            fetch('/api/logs')
                .then(r => r.json())
                .then(data => {
                    const container = document.getElementById('logs-container');
                    const wasScrolledToBottom = container.scrollHeight - container.clientHeight <= container.scrollTop + 1;
                    container.textContent = data.logs || 'No logs available';
                    if (wasScrolledToBottom) {
                        container.scrollTop = container.scrollHeight;
                    }
                })
                .catch(e => {
                    document.getElementById('logs-container').textContent = 'Error loading logs: ' + e.message;
                });
        }
        
        // The button keeps its icon; only the text in .label changes for two seconds.
        function flashCopied(btn) {
            const label = btn.querySelector('.label');
            const originalText = label.textContent;
            label.textContent = 'Copied';
            setTimeout(() => { label.textContent = originalText; }, 2000);
        }
        
        function copyLogs(btn) {
            const logs = document.getElementById('logs-container').textContent;
            
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(logs).then(() => {
                    flashCopied(btn);
                }).catch(e => {
                    copyLogsViaTextarea(logs, btn);
                });
            } else {
                copyLogsViaTextarea(logs, btn);
            }
        }
        
        function copyLogsViaTextarea(text, btn) {
            const textarea = document.createElement('textarea');
            textarea.value = text;
            document.body.appendChild(textarea);
            textarea.select();
            document.execCommand('copy');
            document.body.removeChild(textarea);
            flashCopied(btn);
        }
        
        function resetPairing() {
            if (confirm('Are you sure you want to reset pairing? You will need to pair again.')) {
                showActivity('Resetting pairing credentials...');
                fetch('/api/reset', {
                    method: 'POST'
                })
                .then(r => r.json())
                .then(data => {
                    if (data.success) {
                        showResult(data.message, true);
                        clearPairResult();
                        document.getElementById('pair-code').value = '';
                        document.getElementById('pair-port').value = '';
                        updatePairButton();
                        setTimeout(refreshStatus, 3000);
                    } else {
                        showResult('Reset failed: ' + (data.error || 'Unknown error'), false);
                    }
                })
                .catch(e => {
                    showResult('Error: ' + e.message, false);
                });
            }
        }
        
        function pairDevice() {
            const port = document.getElementById('pair-port').value.trim();
            const code = document.getElementById('pair-code').value.trim();
            
            if (!port || !code) {
                updatePairButton();
                return;
            }
            
            document.getElementById('pair-button').disabled = true;
            showActivity('Pairing device and requesting self-grant permissions...');
            
            fetch('/api/pair', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'port=' + encodeURIComponent(port) + '&code=' + encodeURIComponent(code)
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    const message = data.message || 'Device paired';
                    showResult(message, true);
                    setPairResult(true, message);
                    document.getElementById('pair-code').value = '';
                    setTimeout(refreshStatus, 2000);
                } else {
                    const message = data.error || 'Pairing failed';
                    showResult(message, false);
                    setPairResult(false, message);
                }
            })
            .catch(e => {
                showResult('Error: ' + e.message, false);
                setPairResult(false, 'Error: ' + e.message);
            })
            .finally(() => {
                updatePairButton();
            });
        }
        
        // Asks the app for the Secure Settings permission again and shows what really happened.
        // The request waits for the result, which can take a while if the port has to be found.
        function retrySecureSettingsPermission() {
            const button = document.getElementById('secure-settings-retry-button');
            
            button.disabled = true;
            showActivity('Requesting the Secure Settings permission...');
            
            fetch('/api/permission', {method: 'POST'})
                .then(r => r.json())
                .then(data => {
                    if (data.success) {
                        showResult(data.message, true);
                    } else {
                        showResult(data.message || data.error || 'The permission request failed', false);
                    }
                    refreshStatus();
                    refreshLogs();
                })
                .catch(e => {
                    showResult('The request did not finish (' + e.message + '). Check the status again in a moment.', false);
                })
                .finally(() => {
                    button.disabled = false;
                });
        }
        
        function switchPort() {
            showActivity('Switching ADB target port...');
            
            fetch('/api/switch', {method: 'POST'})
                .then(r => r.json())
                .then(data => {
                    if (data.success === false) {
                        showResult(data.message, false);
                    } else {
                        showResult(data.message || 'Port switch initiated successfully!', true);
                    }
                    setTimeout(() => {
                        refreshStatus();
                        refreshLogs();
                    }, 5000);
                })
                .catch(e => {
                    showResult('Switch failed: ' + e.message, false);
                });
        }
        
        // Runs the same boot configuration sequence on request (POST /api/test).
        function runTest() {
            showActivity('Running the setup sequence...');
            
            fetch('/api/test', {method: 'POST'})
                .then(r => r.json())
                .then(data => {
                    showResult(data.message || 'Setup sequence started successfully!', true);
                    setTimeout(refreshLogs, 3000);
                })
                .catch(e => {
                    showResult('Setup sequence failed: ' + e.message, false);
                });
        }
        
        document.addEventListener('DOMContentLoaded', function() {
            const logsContainer = document.getElementById('logs-container');
            const pausedIndicator = document.getElementById('paused-indicator');
            
            logsContainer.addEventListener('mousedown', function() {
                autoRefreshPaused = true;
                pausedIndicator.style.display = 'inline';
                clearInterval(logsRefreshInterval);
            });
            
            document.addEventListener('mouseup', function() {
                setTimeout(() => {
                    if (window.getSelection().toString().length === 0) {
                        autoRefreshPaused = false;
                        pausedIndicator.style.display = 'none';
                        startLogsAutoRefresh();
                    }
                }, 100);
            });
        });
        
        function startLogsAutoRefresh() {
            if (!autoRefreshPaused) {
                logsRefreshInterval = setInterval(() => {
                    if (!autoRefreshPaused) {
                        refreshLogs();
                    }
                }, 3000);
            }
        }
        
        document.getElementById('pair-code').addEventListener('input', onPairInput);
        document.getElementById('pair-port').addEventListener('input', onPairInput);
        
        refreshStatus();
        refreshLogs();
        
        // Buttons name their action in data-action (and an optional data-arg) because the
        // Content-Security-Policy does not allow inline onclick handlers. The clicked button is
        // passed as the second argument.
        const ACTIONS = {
            refreshStatus: () => refreshStatus(),
            logout: () => logout(),
            pairDevice: () => pairDevice(),
            resetPairing: () => resetPairing(),
            retrySecureSettingsPermission: () => retrySecureSettingsPermission(),
            saveTargetPort: () => saveTargetPort(),
            saveAndSwitchPort: () => saveAndSwitchPort(),
            toggleSwitchPort: arg => toggleSwitchPort(arg === 'true'),
            switchPort: () => switchPort(),
            toggleWebServer: arg => toggleWebServer(arg === 'true'),
            runTest: () => runTest(),
            copyLogs: (arg, button) => copyLogs(button),
            findPort: () => findPort(),
            toggleHelp: arg => toggleHelp(arg)
        };
        
        document.addEventListener('click', function (event) {
            if (!event.target.closest('.help-pop, .help-btn')) {
                closeHelp();
            }
            const button = event.target.closest('[data-action]');
            const action = button && ACTIONS[button.dataset.action];
            if (action) {
                action(button.dataset.arg, button);
            }
        });
        
        document.addEventListener('keydown', function (event) {
            if (event.key === 'Escape') {
                closeHelp();
            }
        });
        
        setInterval(refreshStatus, 5000);
        startLogsAutoRefresh();
    