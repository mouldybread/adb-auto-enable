        let autoRefreshPaused = false;
        let logsRefreshInterval;
        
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
        
        // What the "Last known port" box says. A port that answers always wins; otherwise the
        // boot state explains why there is none, and a known port that stopped answering keeps
        // its number.
        function lastKnownPortText(data) {
            if (data.currentPort > 0) {
                return String(data.currentPort);
            }
            if (data.portState === 'discovering') {
                return 'Discovery in progress';
            }
            if (data.lastKnownPort > 0) {
                return data.lastKnownPort + ' (not responding)';
            }
            if (data.portState === 'failed') {
                return 'Not found';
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
        
        function refreshStatus() {
            fetch('/api/status')
                .then(r => r.json())
                .then(data => {
                    const switchPortEnabled = data.switchPortEnabled !== false;
                    
                    document.getElementById('pairing-status').innerHTML = data.isPaired ? 
                        '<span class="status good">✓ Paired</span>' : 
                        '<span class="status bad">✗ Not paired</span>';
                    if (!switchPortEnabled) {
                        document.getElementById('port-status').innerHTML =
                            '<span class="status">Not used (port switching is off)</span>';
                    } else {
                        document.getElementById('port-status').innerHTML = data.adb5555Available ? 
                            '<span class="status good">✓ Available</span>' : 
                            '<span class="status bad">✗ Not available</span>';
                    }
                    document.getElementById('last-status').textContent = lastStatusText(data);
                    document.getElementById('current-port').textContent = lastKnownPortText(data);
                    
                    const portInput = document.getElementById('target-port-input');
                    if (document.activeElement !== portInput) {
                        portInput.value = data.targetPort;
                    }
                    
                    if (data.isPaired) {
                        document.getElementById('pairing-card').style.display = 'none';
                        document.getElementById('paired-card').style.display = 'block';
                    } else {
                        document.getElementById('pairing-card').style.display = 'block';
                        document.getElementById('paired-card').style.display = 'none';
                    }
                    
                    // Only shown once paired, when the app does not hold the permission. With the
                    // permission, or before pairing, nothing about it is shown.
                    if (data.isPaired && data.secureSettingsGranted === false) {
                        document.getElementById('secure-settings-card').style.display = 'block';
                        document.getElementById('wireless-debugging-status').innerHTML = data.wirelessDebuggingOn ?
                            '<span class="status good">On</span>' :
                            '<span class="status bad">Off</span>';
                    } else {
                        document.getElementById('secure-settings-card').style.display = 'none';
                    }
                    
                    if (data.adb5555Available || !switchPortEnabled) {
                        document.getElementById('switch-card').style.display = 'none';
                    } else {
                        document.getElementById('switch-card').style.display = 'block';
                    }
                    
                    document.getElementById('switch-port-status').innerHTML = switchPortEnabled ?
                        '<span class="status good">On</span>' :
                        '<span class="status">Off</span>';
                    document.getElementById('switch-port-off-btn').style.display = switchPortEnabled ? 'inline-block' : 'none';
                    document.getElementById('switch-port-on-btn').style.display = switchPortEnabled ? 'none' : 'inline-block';
                    
                    const saveSwitchBtn = document.getElementById('save-switch-button');
                    saveSwitchBtn.disabled = !switchPortEnabled;
                    saveSwitchBtn.style.opacity = switchPortEnabled ? '' : '0.5';
                    saveSwitchBtn.style.cursor = switchPortEnabled ? '' : 'not-allowed';
                    document.getElementById('port-switch-off-note').style.display = switchPortEnabled ? 'none' : 'block';
                });
        }
        
        function saveTargetPort() {
            const port = document.getElementById('target-port-input').value;
            const successDiv = document.getElementById('port-success');
            const errorDiv = document.getElementById('port-error');
            
            successDiv.style.display = 'none';
            errorDiv.style.display = 'none';
            showActivity('Saving target port...');
            
            fetch('/api/port', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'port=' + port
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    successDiv.textContent = data.message;
                    successDiv.style.display = 'block';
                    showResult(data.message, true);
                    setTimeout(() => { successDiv.style.display = 'none'; }, 3000);
                    refreshStatus();
                } else {
                    errorDiv.textContent = data.error || 'Failed to update port';
                    errorDiv.style.display = 'block';
                    showResult(data.error || 'Failed to update port', false);
                }
            })
            .catch(e => {
                errorDiv.textContent = 'Error: ' + e.message;
                errorDiv.style.display = 'block';
                showResult('Error: ' + e.message, false);
            });
        }
        
        function saveAndSwitchPort() {
            const port = document.getElementById('target-port-input').value;
            const successDiv = document.getElementById('port-success');
            const errorDiv = document.getElementById('port-error');
            
            successDiv.style.display = 'none';
            errorDiv.style.display = 'none';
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
                    successDiv.textContent = 'Port saved. ' + data.message;
                    successDiv.style.display = 'block';
                    showResult('Port saved. ' + data.message, true);
                    setTimeout(() => { successDiv.style.display = 'none'; }, 4000);
                    refreshStatus();
                    return;
                }
                successDiv.textContent = 'Port saved and switch initiated! Check logs below.';
                successDiv.style.display = 'block';
                showResult('Port saved and switch initiated successfully!', true);
                setTimeout(() => { successDiv.style.display = 'none'; }, 4000);
                refreshStatus();
                refreshLogs();
            })
            .catch(e => {
                errorDiv.textContent = 'Error: ' + e.message;
                errorDiv.style.display = 'block';
                showResult('Error: ' + e.message, false);
            });
        }
        
        function toggleSwitchPort(enable) {
            const successDiv = document.getElementById('switch-port-success');
            const errorDiv = document.getElementById('switch-port-error');
            
            successDiv.style.display = 'none';
            errorDiv.style.display = 'none';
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
                        'Only Wireless Debugging will be enabled on the next boot.';
                    successDiv.textContent = data.message + '. ' + detail;
                    successDiv.style.display = 'block';
                    showResult(data.message, true);
                    setTimeout(() => { successDiv.style.display = 'none'; }, 5000);
                    refreshStatus();
                } else {
                    errorDiv.textContent = data.error || 'Failed to update setting';
                    errorDiv.style.display = 'block';
                    showResult(data.error || 'Failed to update setting', false);
                }
            })
            .catch(e => {
                errorDiv.textContent = 'Error: ' + e.message;
                errorDiv.style.display = 'block';
                showResult('Error: ' + e.message, false);
            });
        }
        
        function toggleWebServer(enable) {
            if (!enable && !confirm('Are you sure you want to disable the web server? Once disabled, you will need to restart the app or use another method to access configuration settings.')) {
                return;
            }
            
            const successDiv = document.getElementById('web-server-success');
            const errorDiv = document.getElementById('web-server-error');
            
            successDiv.style.display = 'none';
            errorDiv.style.display = 'none';
            showActivity('Updating web server setting...');
            
            fetch('/api/webserver', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'enabled=' + enable
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    successDiv.textContent = data.message;
                    successDiv.style.display = 'block';
                    showResult(data.message, true);
                } else {
                    errorDiv.textContent = data.error || 'Failed to update setting';
                    errorDiv.style.display = 'block';
                    showResult(data.error || 'Failed', false);
                }
            })
            .catch(e => {
                successDiv.textContent = 'Web server setting updated. If disabled, connection will close shortly.';
                successDiv.style.display = 'block';
                showResult('Web server setting updated', true);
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
        
        function copyLogs() {
            const logs = document.getElementById('logs-container').textContent;
            
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(logs).then(() => {
                    const btn = event.target;
                    const originalText = btn.textContent;
                    btn.textContent = '✓ Copied!';
                    setTimeout(() => { btn.textContent = originalText; }, 2000);
                }).catch(e => {
                    copyLogsViaTextarea(logs, event.target);
                });
            } else {
                copyLogsViaTextarea(logs, event.target);
            }
        }
        
        function copyLogsViaTextarea(text, btn) {
            const textarea = document.createElement('textarea');
            textarea.value = text;
            document.body.appendChild(textarea);
            textarea.select();
            document.execCommand('copy');
            document.body.removeChild(textarea);
            
            const originalText = btn.textContent;
            btn.textContent = '✓ Copied!';
            setTimeout(() => { btn.textContent = originalText; }, 2000);
        }
        
        function resetPairing() {
            const successDiv = document.getElementById('reset-success');
            const errorDiv = document.getElementById('reset-error');
            
            if (confirm('Are you sure you want to reset pairing? You will need to pair again.')) {
                showActivity('Resetting pairing credentials...');
                fetch('/api/reset', {
                    method: 'POST'
                })
                .then(r => r.json())
                .then(data => {
                    if (data.success) {
                        successDiv.textContent = data.message;
                        successDiv.style.display = 'block';
                        errorDiv.style.display = 'none';
                        showResult(data.message, true);
                        setTimeout(() => {
                            successDiv.style.display = 'none';
                            refreshStatus();
                        }, 3000);
                    } else {
                        errorDiv.textContent = 'Reset failed: ' + (data.error || 'Unknown error');
                        errorDiv.style.display = 'block';
                        successDiv.style.display = 'none';
                        showResult('Reset failed', false);
                    }
                })
                .catch(e => {
                    errorDiv.textContent = 'Error: ' + e.message;
                    errorDiv.style.display = 'block';
                    successDiv.style.display = 'none';
                    showResult('Error: ' + e.message, false);
                });
            }
        }
        
        function pairDevice() {
            const port = document.getElementById('pair-port').value;
            const code = document.getElementById('pair-code').value;
            const successDiv = document.getElementById('pair-success');
            const errorDiv = document.getElementById('pair-error');
            
            successDiv.style.display = 'none';
            errorDiv.style.display = 'none';
            showActivity('Pairing device and requesting self-grant permissions...');
            
            fetch('/api/pair', {
                method: 'POST',
                headers: {'Content-Type': 'application/x-www-form-urlencoded'},
                body: 'port=' + port + '&code=' + code
            })
            .then(r => r.json())
            .then(data => {
                if (data.success) {
                    successDiv.textContent = data.message;
                    successDiv.style.display = 'block';
                    showResult(data.message, true);
                    setTimeout(refreshStatus, 2000);
                } else {
                    errorDiv.textContent = data.error || 'Pairing failed';
                    errorDiv.style.display = 'block';
                    showResult(data.error || 'Pairing failed', false);
                }
            })
            .catch(e => {
                errorDiv.textContent = 'Error: ' + e.message;
                errorDiv.style.display = 'block';
                showResult('Error: ' + e.message, false);
            });
        }
        
        // Asks the app for the Secure Settings permission again and shows what really happened.
        // The request waits for the result, which can take a while if the port has to be found.
        function retrySecureSettingsPermission() {
            const successDiv = document.getElementById('secure-settings-success');
            const errorDiv = document.getElementById('secure-settings-error');
            const button = document.getElementById('secure-settings-retry-button');
            
            successDiv.style.display = 'none';
            errorDiv.style.display = 'none';
            button.disabled = true;
            showActivity('Requesting the Secure Settings permission...');
            
            fetch('/api/permission', {method: 'POST'})
                .then(r => r.json())
                .then(data => {
                    if (data.success) {
                        successDiv.textContent = data.message;
                        successDiv.style.display = 'block';
                        showResult(data.message, true);
                    } else {
                        const message = data.message || data.error || 'The permission request failed';
                        errorDiv.textContent = message;
                        errorDiv.style.display = 'block';
                        showResult(message, false);
                    }
                    refreshStatus();
                    refreshLogs();
                })
                .catch(e => {
                    const message = 'The request did not finish (' + e.message + '). Check the status again in a moment.';
                    errorDiv.textContent = message;
                    errorDiv.style.display = 'block';
                    showResult(message, false);
                })
                .finally(() => {
                    button.disabled = false;
                });
        }
        
        function switchPort() {
            const infoDiv = document.getElementById('switch-info');
            showActivity('Switching ADB target port...');
            
            fetch('/api/switch', {method: 'POST'})
                .then(r => r.json())
                .then(data => {
                    infoDiv.textContent = data.message;
                    infoDiv.style.display = 'block';
                    if (data.success === false) {
                        showResult(data.message, false);
                    } else {
                        showResult('Port switch initiated successfully!', true);
                    }
                    setTimeout(() => {
                        infoDiv.style.display = 'none';
                        refreshStatus();
                        refreshLogs();
                    }, 5000);
                })
                .catch(e => {
                    showResult('Switch failed: ' + e.message, false);
                });
        }
        
        function runTest() {
            const infoDiv = document.getElementById('test-info');
            showActivity('Running boot configuration test...');
            
            fetch('/api/test', {method: 'POST'})
                .then(r => r.json())
                .then(data => {
                    infoDiv.textContent = data.message;
                    infoDiv.style.display = 'block';
                    showResult('Test sequence started successfully!', true);
                    setTimeout(() => {
                        infoDiv.style.display = 'none';
                        refreshLogs();
                    }, 3000);
                })
                .catch(e => {
                    showResult('Test failed: ' + e.message, false);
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
        
        refreshStatus();
        refreshLogs();
        
        setInterval(refreshStatus, 5000);
        startLogsAutoRefresh();
    