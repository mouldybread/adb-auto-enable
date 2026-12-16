        let logsVisible = false;
        let logsPaused = false;
        let logsText = null;
        let logsTimer = null;
        let logsFailures = 0;
        let logsInFlight = false;
        let logsScrollToEnd = true;
        let webServerArmed = false;
        let webServerArmTimer = null;
        let resetArmed = false;
        let resetArmTimer = null;
        
        // Icons come from the sprite at the top of index.html. They are drawn in the text colour.
        function icon(name) {
            return '<svg class="icon" aria-hidden="true"><use href="#i-' + name + '"></use></svg>';
        }
        
        // A status value is always an icon and a word, so it never relies on colour alone. The
        // optional extra class makes it smaller ("compact").
        function badge(ok, text, extraClass) {
            return '<span class="status ' + (ok ? 'good' : 'bad') + (extraClass ? ' ' + extraClass : '') + '">' + icon(ok ? 'check' : 'x') + text + '</span>';
        }
        
        // A button that flips a setting. It always names what pressing it does, so the button is
        // also the state: "Disable" means it is on now, "Enable" means it is off now.
        function setToggle(button, arg, iconName, text, kind) {
            button.disabled = false;
            button.dataset.arg = arg;
            button.className = kind;
            button.innerHTML = icon(iconName) + text;
        }
        
        // A button with an icon and a label in its own span, used by the log buttons.
        function setLabelButton(button, iconName, text) {
            button.innerHTML = icon(iconName) + '<span class="label">' + text + '</span>';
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
            spinner.classList.remove('hidden');
            textEl.textContent = text;
        }
        
        function showResult(text, isSuccess) {
            const bar = document.getElementById('top-status-bar');
            const spinner = document.getElementById('status-spinner');
            const textEl = document.getElementById('status-text');
            bar.className = 'status-bar ' + (isSuccess ? 'success' : 'error');
            spinner.classList.add('hidden');
            textEl.textContent = text;
        }
        
        // A pairing failure also shows under the pairing fields, as an icon and a word, so it is
        // next to the thing the user just did. A success only shows in the bar at the top.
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
        
        // What the "Wireless Debugging Port" row says. A port that answers always wins; otherwise
        // the boot state explains why there is none. A failed run shows "Not found" even when a
        // port is stored, because that port is old (Fixes #62). A known port that stopped answering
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
        
        // The "Last Boot Status" row shows one short badge, Success or Failed. Pressing it opens
        // the full text under the status rows. A run that has not happened yet has no details.
        // The badge is drawn again on every refresh, so it takes its open or closed state from
        // the details box.
        function renderLastStatus(data) {
            const status = data.lastStatus || '';
            const target = document.getElementById('last-status');
            const detail = document.getElementById('last-status-detail');
            if (!status || status === 'Not run yet') {
                setHelp('last-status-detail', false);
                target.innerHTML = '<span class="status compact">Not run yet</span>';
                return;
            }
            const failed = /^Failed/.test(status);
            const open = !detail.classList.contains('hidden');
            detail.textContent = lastStatusText(data);
            target.innerHTML = '<button type="button" class="status compact status-btn ' + (failed ? 'bad' : 'good') + '"' +
                ' data-action="toggleHelp" data-arg="last-status-detail" aria-expanded="' + open + '"' +
                ' aria-controls="last-status-detail">' + icon(failed ? 'x' : 'check') + (failed ? 'Failed' : 'Success') + '</button>';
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
                        badge(data.isPaired, data.isPaired ? 'Paired' : 'Not paired', 'compact');
                    if (!switchPortEnabled) {
                        document.getElementById('port-status').innerHTML =
                            '<span class="status compact">Not used (port switching is off)</span>';
                    } else {
                        document.getElementById('port-status').innerHTML =
                            badge(data.adb5555Available, data.adb5555Available ? 'Available' : 'Not available', 'compact');
                    }
                    renderLastStatus(data);
                    document.getElementById('current-port').textContent = lastKnownPortText(data);
                    
                    const portInput = document.getElementById('target-port-input');
                    if (document.activeElement !== portInput) {
                        portInput.value = data.targetPort;
                    }
                    
                    // Pairing needs one card. Once paired it goes away, and the status card shows the
                    // paired state with a small Reset Pairing button in the same row.
                    document.getElementById('pairing-card').classList.toggle('hidden', data.isPaired);
                    document.getElementById('reset-pairing-button').classList.toggle('hidden', !data.isPaired);
                    
                    // The permission is a row in the status box. A granted permission shows as granted
                    // whether or not the device is paired. Without it, the row says "Pair first"
                    // before pairing, and after pairing it says "Not granted", with a small Retry
                    // button in the same row (like Reset Pairing) and a note when Wireless
                    // debugging is off.
                    const granted = data.secureSettingsGranted === true;
                    const missing = data.isPaired && !granted;
                    let permissionHtml = '<span class="status compact">Pair first</span>';
                    if (granted) {
                        permissionHtml = badge(true, 'Granted', 'compact');
                    } else if (data.isPaired) {
                        permissionHtml = badge(false, 'Not granted', 'compact');
                    }
                    document.getElementById('permission-status').innerHTML = permissionHtml;
                    document.getElementById('wireless-debugging-hint').classList.toggle('hidden', !(missing && !data.wirelessDebuggingOn));
                    document.getElementById('secure-settings-retry-button').classList.toggle('hidden', !missing);
                    
                    // "Switch Now" sits in the port card and only shows when the target port is not
                    // available and port switching is on.
                    document.getElementById('switch-now-button').classList.toggle('hidden',
                        data.adb5555Available || !switchPortEnabled);
                    
                    setToggle(document.getElementById('switch-port-button'),
                        switchPortEnabled ? 'false' : 'true',
                        switchPortEnabled ? 'power' : 'play',
                        switchPortEnabled ? 'Turn Off' : 'Turn On',
                        switchPortEnabled ? 'accent' : 'secondary');
                    // While the Disable button waits for its second press, the refresh leaves it alone.
                    if (!webServerArmed) {
                        setToggle(document.getElementById('web-server-button'),
                            webServerEnabled ? 'false' : 'true',
                            webServerEnabled ? 'power' : 'play',
                            webServerEnabled ? 'Disable' : 'Enable',
                            webServerEnabled ? 'danger' : 'secondary');
                    }
                    
                    const saveSwitchBtn = document.getElementById('save-switch-button');
                    saveSwitchBtn.disabled = !switchPortEnabled;
                    saveSwitchBtn.title = switchPortEnabled ? '' : 'Port switching is off. Turn it on to switch the port.';
                    document.getElementById('find-port-card').classList.toggle('hidden', switchPortEnabled);
                    document.getElementById('find-port-button').classList.toggle('hidden', switchPortEnabled);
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
        
        // Putting the Disable button back to normal after the three seconds are over.
        function disarmWebServer() {
            webServerArmed = false;
            clearTimeout(webServerArmTimer);
            webServerArmTimer = null;
            refreshStatus();
        }
        
        // Disabling the web server takes two presses within three seconds, so a stray tap cannot
        // switch it off. The first press turns the button into "Press again"; enabling is one press.
        function toggleWebServer(enable) {
            if (!enable) {
                if (!webServerArmed) {
                    webServerArmed = true;
                    const button = document.getElementById('web-server-button');
                    button.className = 'warning';
                    button.innerHTML = icon('power') + 'Press again';
                    webServerArmTimer = setTimeout(disarmWebServer, 3000);
                    return;
                }
                webServerArmed = false;
                clearTimeout(webServerArmTimer);
                webServerArmTimer = null;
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
        
        // ---- Device logs ----
        // The log box starts hidden. The page asks for the log only while the box is shown, not
        // paused and the browser tab is in front. After a failed request the wait grows from 5 s up
        // to 60 s, and goes back to 3 s after the next success. The box is only redrawn when the
        // text changed, is kept where it is while the reader has text selected in it, and follows
        // new lines only when the reader was already at the bottom. Nothing is kept in the browser.
        
        function logsBox() {
            return document.getElementById('logs-container');
        }
        
        function logsShouldPoll() {
            return logsVisible && !logsPaused && !document.hidden;
        }
        
        function logsDelay() {
            return logsFailures === 0 ? 3000 : Math.min(60000, 5000 * Math.pow(2, logsFailures - 1));
        }
        
        function selectionInLogs() {
            const selection = window.getSelection();
            return !!selection && !selection.isCollapsed && logsBox().contains(selection.anchorNode);
        }
        
        function renderLogs() {
            if (!logsVisible || logsText === null || selectionInLogs()) {
                return;
            }
            const box = logsBox();
            const shown = logsText || 'No logs available';
            if (box.textContent === shown) {
                return;
            }
            const wasAtBottom = box.scrollHeight - box.clientHeight <= box.scrollTop + 50;
            box.textContent = shown;
            if (wasAtBottom || logsScrollToEnd) {
                box.scrollTop = box.scrollHeight;
            }
            logsScrollToEnd = false;
        }
        
        function fetchLogs() {
            return fetch('/api/logs')
                .then(r => {
                    if (!r.ok) {
                        throw new Error('Log fetch failed');
                    }
                    return r.json();
                })
                .then(data => {
                    logsText = data.logs || '';
                    renderLogs();
                    return true;
                })
                .catch(e => {
                    if (logsText === null) {
                        logsBox().textContent = 'Error loading logs: ' + e.message;
                    }
                    return false;
                });
        }
        
        function scheduleLogs() {
            clearTimeout(logsTimer);
            logsTimer = null;
            if (logsShouldPoll()) {
                logsTimer = setTimeout(pollLogs, logsDelay());
            }
        }
        
        function pollLogs() {
            logsTimer = null;
            if (logsInFlight || !logsShouldPoll()) {
                return;
            }
            logsInFlight = true;
            fetchLogs().then(ok => {
                logsInFlight = false;
                logsFailures = ok ? 0 : logsFailures + 1;
                scheduleLogs();
            });
        }
        
        function startLogs() {
            clearTimeout(logsTimer);
            logsTimer = null;
            pollLogs();
        }
        
        function stopLogs() {
            clearTimeout(logsTimer);
            logsTimer = null;
        }
        
        // Other actions call this to show fresh log lines. It does nothing while the box is
        // hidden, paused, or the tab is in the background.
        function refreshLogs() {
            if (logsShouldPoll()) {
                startLogs();
            }
        }
        
        function toggleLogs() {
            logsVisible = !logsVisible;
            const button = document.getElementById('logs-toggle-button');
            setLabelButton(button, logsVisible ? 'eye-off' : 'eye', logsVisible ? 'Hide Logs' : 'View Logs');
            button.setAttribute('aria-expanded', String(logsVisible));
            logsBox().classList.toggle('hidden', !logsVisible);
            if (logsVisible) {
                logsScrollToEnd = true;
                logsBox().textContent = 'Loading logs...';
                renderLogs();
                startLogs();
            } else {
                stopLogs();
            }
        }
        
        // One button: "Pause" while the log is live, "Resume" while it is paused. A paused box
        // gets a warning-coloured border.
        function pauseLogs() {
            logsPaused = !logsPaused;
            const button = document.getElementById('logs-pause-button');
            setLabelButton(button, logsPaused ? 'play' : 'pause', logsPaused ? 'Resume' : 'Pause');
            logsBox().classList.toggle('paused', logsPaused);
            if (logsPaused) {
                stopLogs();
            } else if (logsVisible) {
                startLogs();
            }
        }
        
        // Copy and Download use the text that is on screen. If the log was never loaded, they load
        // it first.
        function getLogsText() {
            if (logsText !== null) {
                return Promise.resolve(logsText);
            }
            return fetch('/api/logs')
                .then(r => {
                    if (!r.ok) {
                        throw new Error('Log fetch failed');
                    }
                    return r.json();
                })
                .then(data => {
                    logsText = data.logs || '';
                    return logsText;
                });
        }
        
        // The button keeps its icon; only the text in .label changes for two seconds.
        function flashLabel(btn, text) {
            const label = btn.querySelector('.label');
            const original = label.dataset.original || label.textContent;
            label.dataset.original = original;
            label.textContent = text;
            setTimeout(() => {
                label.textContent = original;
                delete label.dataset.original;
            }, 2000);
        }
        
        function copyLogs(btn) {
            getLogsText()
                .then(text => {
                    if (navigator.clipboard && navigator.clipboard.writeText) {
                        return navigator.clipboard.writeText(text).catch(() => copyLogsViaTextarea(text));
                    }
                    copyLogsViaTextarea(text);
                })
                .then(() => flashLabel(btn, 'Copied'))
                .catch(e => showResult('Copy failed: ' + e.message, false));
        }
        
        function copyLogsViaTextarea(text) {
            const textarea = document.createElement('textarea');
            textarea.value = text;
            document.body.appendChild(textarea);
            textarea.select();
            document.execCommand('copy');
            document.body.removeChild(textarea);
        }
        
        function logFileStamp() {
            const d = new Date();
            const pad = n => String(n).padStart(2, '0');
            return d.getFullYear() + pad(d.getMonth() + 1) + pad(d.getDate()) + '-' +
                pad(d.getHours()) + pad(d.getMinutes()) + pad(d.getSeconds());
        }
        
        function downloadLogs(btn) {
            getLogsText()
                .then(text => {
                    const blob = new Blob([text || ''], {type: 'text/plain;charset=utf-8'});
                    const url = URL.createObjectURL(blob);
                    const link = document.createElement('a');
                    link.href = url;
                    link.download = 'adb-auto-enable-logs-' + logFileStamp() + '.txt';
                    document.body.appendChild(link);
                    link.click();
                    document.body.removeChild(link);
                    setTimeout(() => URL.revokeObjectURL(url), 1000);
                    flashLabel(btn, 'Saved');
                })
                .catch(e => showResult('Download failed: ' + e.message, false));
        }
        
        // Putting the Reset Pairing button back to normal. The button keeps its hidden class, so
        // only the colour class and the label change.
        function disarmReset() {
            resetArmed = false;
            clearTimeout(resetArmTimer);
            resetArmTimer = null;
            const button = document.getElementById('reset-pairing-button');
            button.classList.remove('warning');
            button.classList.add('danger');
            button.innerHTML = icon('reset') + 'Reset Pairing';
        }
        
        // Resetting pairing takes two presses within three seconds, the same as disabling the web
        // interface, so a stray tap cannot throw the pairing away. No dialog box.
        function resetPairing() {
            const button = document.getElementById('reset-pairing-button');
            if (!resetArmed) {
                resetArmed = true;
                button.classList.remove('danger');
                button.classList.add('warning');
                button.innerHTML = icon('reset') + 'Press again';
                resetArmTimer = setTimeout(disarmReset, 3000);
                return;
            }
            disarmReset();
            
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
                    showResult(data.message || 'Device paired', true);
                    clearPairResult();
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
        
        document.getElementById('pair-code').addEventListener('input', onPairInput);
        document.getElementById('pair-port').addEventListener('input', onPairInput);
        
        refreshStatus();
        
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
            toggleLogs: () => toggleLogs(),
            pauseLogs: () => pauseLogs(),
            copyLogs: (arg, button) => copyLogs(button),
            downloadLogs: (arg, button) => downloadLogs(button),
            findPort: () => findPort(),
            toggleHelp: arg => toggleHelp(arg)
        };
        
        document.addEventListener('click', function (event) {
            if (!event.target.closest('.help-pop, .help-btn, .status-btn')) {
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
        
        // A background tab stops asking for the log. Coming back asks again at once.
        document.addEventListener('visibilitychange', function () {
            if (document.hidden) {
                stopLogs();
            } else if (logsShouldPoll()) {
                startLogs();
            }
        });
        
        setInterval(refreshStatus, 5000);
    