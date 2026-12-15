#!/usr/bin/env bash
# Network reconcile test. Runs inside reactivecircus/android-emulator-runner (API 34, userdebug).
# It checks the behaviour that does not depend on a real access point:
#   1. Port switching on (the default): Wi-Fi bounces and a cleared adb_wifi_enabled start no reconcile.
#   2. Port switching off: switching the preference on the live app starts one run, a refused
#      write ends it, and the run is not repeated (the "never loop on a refused write" rule).
#   3. After the user approves the network, a service start (am start-foreground-service) puts adb_wifi_enabled back to 1 and it stays 1.
#   4. Network events start a reconcile while switching is off (warning only, see below).
#   5. Turning switching back on removes the triggers again.
# Finding the real wireless debugging port needs adbd's TLS listener and mDNS, which the emulator does
# not provide, so that part is only reported as a warning when it does not happen.
set -Eeuo pipefail

APK="${1:-$(ls app/build/outputs/apk/debug/*.apk | head -n 1)}"
PKG="com.tpn.adbautoenable.debug"
SERVICE="com.tpn.adbautoenable.AdbConfigService"
MAIN="${PKG}/com.tpn.adbautoenable.MainActivity"
PORT=9093
LOG="reconcile-logcat.txt"
UI_DUMP="ui.xml"
ACCESS_CODE=""

step() { echo; echo "=== $*"; }

# The log is cleared at the start of each phase, so what came before is kept in $LOG first.
clear_log() {
  adb logcat -d >> "$LOG" 2>&1 || true
  adb logcat -c
}

dump_logs() {
  adb logcat -d >> "$LOG" 2>&1 || true
  echo "--- ADBAutoEnable / AndroidRuntime logcat (last 150 lines) ---"
  grep -E 'ADBAutoEnable|AndroidRuntime' "$LOG" | tail -n 150 || true
}

fail() {
  echo "RECONCILE TEST FAILED: $*" >&2
  dump_logs >&2
  exit 1
}

trap 'rc=$?; echo "RECONCILE TEST ERROR: line ${LINENO} exited with status ${rc}" >&2; dump_logs >&2' ERR

wait_for() {
  local desc="$1" tries="$2" i
  shift 2
  for ((i = 1; i <= tries; i++)); do
    if "$@" > /dev/null 2>&1; then
      echo "ok: $desc (attempt $i)"
      return 0
    fi
    sleep 2
  done
  return 1
}

adb_wifi_value() { adb shell settings get global adb_wifi_enabled | tr -d '\r'; }
adb_wifi_is_1() { [[ "$(adb_wifi_value)" == "1" ]]; }

service_running() {
  local out
  out="$(adb shell dumpsys activity services "$PKG")"
  grep -q "$SERVICE" <<< "$out"
}

web_up() {
  local out
  out="$(curl -ksS --max-time 3 "https://127.0.0.1:${PORT}/api/status")"
  grep -q 'Access code required' <<< "$out"
}

read_access_code() {
  local f out
  for f in "/data/user_de/0/${PKG}/shared_prefs/ADBAutoEnablePrefs.xml" "/data/data/${PKG}/shared_prefs/ADBAutoEnablePrefs.xml"; do
    out="$(adb shell "cat ${f}" 2> /dev/null | tr -d '\r' | grep -o 'name="access_code">[0-9]*' | grep -o '[0-9]*$' | head -n 1)" || true
    if [[ -n "$out" ]]; then
      echo "$out"
      return 0
    fi
  done
  return 1
}

app_log() { adb logcat -d -s ADBAutoEnable:I; }
count_log() { app_log | grep -c "$1" || true; }
service_start_logged() { app_log | grep -q 'Started foreground service with notification'; }
reconcile_started() { app_log | grep -q 'Reconcile starting'; }
reconcile_finished() { app_log | grep -q 'Reconcile finished'; }
network_trigger_logged() { app_log | grep -q 'Reconcile trigger: network'; }
prompt_launched() { adb logcat -d | grep -qE 'START u0 .*WifiDebuggingActivity'; }

dump_ui() {
  adb shell rm -f /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 1
  adb pull /sdcard/ui.xml "$UI_DUMP" > /dev/null 2>&1 || return 1
}

tap_allow() {
  local xy
  dump_ui || return 1
  xy="$(python3 - "$UI_DUMP" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for node in root.iter("node"):
    if node.get("package") != "com.android.systemui":
        continue
    text = (node.get("text") or "").strip().lower()
    if node.get("resource-id") == "android:id/button1" or text == "allow":
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds") or "")
        if m:
            x1, y1, x2, y2 = (int(v) for v in m.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)
PY
)" || return 1
  # shellcheck disable=SC2086
  adb shell input tap $xy
}

get_status() { curl -ksS --max-time 5 -H "X-Access-Code: ${ACCESS_CODE}" "https://127.0.0.1:${PORT}/api/status"; }

switching_is() {
  get_status | grep -qE "\"switchPortEnabled\"[[:space:]]*:[[:space:]]*$1"
}

set_switching() {
  local code
  code="$(curl -ksS --max-time 5 -o /dev/null -w '%{http_code}' -X POST \
    -H "X-Access-Code: ${ACCESS_CODE}" -d "enabled=$1" "https://127.0.0.1:${PORT}/api/switchport")"
  [[ "$code" == "200" ]] || fail "POST /api/switchport enabled=$1 returned ${code}"
  wait_for "switchPortEnabled is $1" 10 switching_is "$1" || fail "/api/status does not show switchPortEnabled=$1"
}

wifi_bounce() {
  adb shell svc wifi disable || true
  sleep 4
  adb shell svc wifi enable || true
  sleep 4
}

step "Emulator info"
adb wait-for-device
SDK="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
echo "API level: $SDK"
[[ "$SDK" -ge 34 ]] || fail "need API 34+, got $SDK"

step "Restart adbd as root"
adb root || true
adb wait-for-device
sleep 3
WHOAMI="$(adb shell id)"
[[ "$WHOAMI" == *uid=0* ]] || fail "adb root unavailable (got: $WHOAMI); use a userdebug image"

step "Install debug APK: $APK, grant WRITE_SECURE_SETTINGS, start the service"
adb install -r -t "$APK"
adb shell pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS
adb forward "tcp:${PORT}" "tcp:${PORT}" > /dev/null
adb shell am start -W -n "$MAIN" > /dev/null
wait_for "service started by MainActivity" 15 service_running || fail "MainActivity did not start the service"
adb shell input keyevent KEYCODE_HOME
wait_for "web server answering" 30 web_up || fail "web server is not answering on ${PORT}"
ACCESS_CODE="$(read_access_code)" || fail "could not read the access code from the device"
switching_is true || fail "port switching is not on by default"

step "Phase 1: port switching on, nothing may start a reconcile"
clear_log
adb shell settings put global adb_wifi_enabled 0
wifi_bounce
sleep 20
N="$(count_log 'Reconcile')"
[[ "$N" == "0" ]] || fail "port switching is on but ${N} reconcile log line(s) appeared"
echo "ok: no reconcile activity with port switching on"

step "Phase 2: port switching off, the run starts once and a refused write is not repeated"
clear_log
set_switching false
wait_for "a run started after the preference changed" 20 reconcile_started || fail "no reconcile run started after port switching was turned off"
wait_for "the run finished" 60 reconcile_finished || fail "the reconcile run did not finish within 120 s"
echo "Run result: $(app_log | grep 'Reconcile finished' | tail -n 1)"
STARTS_AFTER_RUN="$(count_log 'Reconcile starting')"
sleep 45
STARTS_LATER="$(count_log 'Reconcile starting')"
[[ "$STARTS_LATER" == "$STARTS_AFTER_RUN" ]] || fail "the reconcile ran again without a network event or service start (${STARTS_AFTER_RUN} -> ${STARTS_LATER})"
echo "ok: one run, not repeated"

step "Phase 3: after the network is approved, a service start restores adb_wifi_enabled"
if prompt_launched; then
  wait_for "approved the pending prompt" 10 tap_allow || echo "::warning::Could not tap Allow on the pending prompt"
fi
adb shell settings put global adb_wifi_enabled 0
clear_log
# Starting MainActivity again would only bring the existing activity forward, so start the service itself.
adb shell am start-foreground-service -n "${PKG}/${SERVICE}"
wait_for "the service handled the start command" 15 service_start_logged || fail "the service did not handle the start command"
wait_for "a run started after the service start" 20 reconcile_started || fail "no reconcile run started after the service start"
for _ in 1 2 3 4 5 6 7 8; do
  if prompt_launched && tap_allow; then
    echo "ok: approved the prompt raised by the reconcile write"
    break
  fi
  sleep 2
done
wait_for "the run finished" 60 reconcile_finished || fail "the reconcile run did not finish within 120 s"
echo "Run result: $(app_log | grep 'Reconcile finished' | tail -n 1)"
wait_for "adb_wifi_enabled is 1" 15 adb_wifi_is_1 || fail "adb_wifi_enabled is '$(adb_wifi_value)', expected 1"
sleep 5
adb_wifi_is_1 || fail "adb_wifi_enabled did not stay 1 (now '$(adb_wifi_value)')"
echo "ok: adb_wifi_enabled is 1 and stayed 1"
if app_log | grep -q 'found the wireless debugging port'; then
  echo "ok: the reconcile found the wireless debugging port"
else
  echo "::warning::The wireless debugging port was not found; the emulator has no adbd TLS listener, so port rediscovery was not exercised"
fi

step "Phase 4: a network event starts a reconcile while port switching is off"
clear_log
wifi_bounce
if wait_for "a network event started the reconcile" 15 network_trigger_logged; then
  :
else
  echo "::warning::No network trigger was logged after the Wi-Fi bounce; the emulator may not report the change"
fi

step "Phase 5: turning port switching on removes the triggers"
set_switching true
sleep 5
clear_log
adb shell settings put global adb_wifi_enabled 0
wifi_bounce
sleep 15
N="$(count_log 'Reconcile')"
[[ "$N" == "0" ]] || fail "port switching is on again but ${N} reconcile log line(s) appeared"
echo "ok: no reconcile activity after port switching was turned back on"

dump_logs > /dev/null
echo
echo "RECONCILE TEST PASSED"
