#!/usr/bin/env bash
# Boot-path smoke test. Runs inside reactivecircus/android-emulator-runner.
# Simulates BOOT_COMPLETED for the debug build, then checks the service and the web
# server on 9093. It does not do a real reboot.
# The adb_wifi_enabled checks are diagnostic only for now: the app logs success even if
# Settings.Global.putInt returns false, so the log line is a weak signal.
set -Eeuo pipefail

APK="${1:-$(ls app/build/outputs/apk/debug/*.apk | head -n 1)}"
PKG="com.tpn.adbautoenable.debug"
SERVICE="com.tpn.adbautoenable.AdbConfigService"
RECEIVER="${PKG}/com.tpn.adbautoenable.BootReceiver"
MAIN="${PKG}/com.tpn.adbautoenable.MainActivity"
PORT=9093
LOG="smoke-logcat.txt"
TRACE="/data/local/tmp/wifi-trace"

step() { echo; echo "=== $*"; }

dump_logs() {
  adb logcat -d > "$LOG" 2>&1 || true
  echo "--- ADBAutoEnable / AndroidRuntime logcat (last 80 lines) ---"
  grep -E 'ADBAutoEnable|AndroidRuntime' "$LOG" | tail -n 80 || true
}

fail() {
  echo "SMOKE TEST FAILED: $*" >&2
  dump_logs >&2
  exit 1
}

# Any unexpected command failure must be loud, not silent.
trap 'rc=$?; echo "SMOKE TEST ERROR: line ${LINENO} exited with status ${rc}" >&2; dump_logs >&2' ERR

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
adb_wifi_is_0() { [[ "$(adb_wifi_value)" == "0" ]]; }

service_running() {
  local out
  out="$(adb shell dumpsys activity services "$PKG")"
  grep -q "$SERVICE" <<< "$out"
}
service_stopped() { ! service_running; }

web_up() {
  local out
  out="$(curl -fsS --max-time 3 "http://127.0.0.1:${PORT}/api/status")"
  grep -q '"lastStatus"' <<< "$out"
}
web_down() { ! web_up; }

boot_logged() {
  local out
  out="$(adb logcat -d -s ADBAutoEnable:I)"
  grep -q 'Boot event detected' <<< "$out"
}

wifi_write_logged() {
  local out
  out="$(adb logcat -d -s ADBAutoEnable:I)"
  grep -q 'Wireless debugging and key revocation settings successfully updated early' <<< "$out"
}

wifi_write_denied() {
  local out
  out="$(adb logcat -d -s ADBAutoEnable:I)"
  grep -q 'permission WRITE_SECURE_SETTINGS missing' <<< "$out"
}

trace_done() { adb shell test -f "${TRACE}.done"; }

start_device_trace() {
  local sh_file
  sh_file="$(mktemp)"
  cat > "$sh_file" <<'EOF'
#!/system/bin/sh
i=0
while [ "$i" -lt 150 ]; do
  echo "$(date +%s.%N) $(cmd settings get global adb_wifi_enabled)" >> /data/local/tmp/wifi-trace
  i=$((i + 1))
done
touch /data/local/tmp/wifi-trace.done
EOF
  adb shell "rm -f ${TRACE} ${TRACE}.done"
  adb push "$sh_file" /data/local/tmp/wifi-trace.sh > /dev/null
  adb shell "chmod 755 /data/local/tmp/wifi-trace.sh; nohup /data/local/tmp/wifi-trace.sh < /dev/null > /dev/null 2>&1 &"
}

step "Emulator info"
adb wait-for-device
SDK="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
BUILD_TYPE="$(adb shell getprop ro.build.type | tr -d '\r')"
echo "API level: $SDK, build type: $BUILD_TYPE"
[[ "$SDK" -ge 34 ]] || fail "need API 34+, got $SDK"

step "Restart adbd as root (needed to send the protected BOOT_COMPLETED broadcast)"
adb root || true
adb wait-for-device
sleep 3
WHOAMI="$(adb shell id)"
[[ "$WHOAMI" == *uid=0* ]] || fail "adb root unavailable (got: $WHOAMI); use a userdebug image"

step "Install debug APK: $APK"
adb install -r -t "$APK"

step "Grant WRITE_SECURE_SETTINGS"
adb shell pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS
PERMS="$(adb shell dumpsys package "$PKG")"
grep -q 'android.permission.WRITE_SECURE_SETTINGS: granted=true' <<< "$PERMS" || fail "WRITE_SECURE_SETTINGS was not granted"
adb forward "tcp:${PORT}" "tcp:${PORT}" > /dev/null

step "Take the app out of the stopped state, then stop its service"
# A fresh install is in the stopped state and gets no broadcasts until opened once (see README).
# MainActivity starts the service, so stop it again to get a clean starting point.
adb shell am start -W -n "$MAIN" > /dev/null
wait_for "service started by MainActivity" 15 service_running || fail "MainActivity did not start the service"
adb shell input keyevent KEYCODE_HOME
# am stopservice exits non-zero (255) even when it reports "Service stopped"; verify via wait_for instead.
adb shell am stopservice -n "${PKG}/${SERVICE}" || true
wait_for "service stopped" 15 service_stopped || fail "could not stop the service before the test"
wait_for "web server down" 15 web_down || fail "web server still answering before the broadcast"
adb shell settings put global adb_wifi_enabled 0
adb_wifi_is_0 || fail "could not reset adb_wifi_enabled to 0"

step "Send BOOT_COMPLETED to the receiver"
adb logcat -c
start_device_trace
# The 'Broadcast completed' text is the assertion; the exit status of am is not reliable.
OUT="$(adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -n "$RECEIVER" 2>&1)" || true
echo "$OUT"
grep -q 'Broadcast completed' <<< "$OUT" || fail "broadcast was not delivered"

step "Assert results"
wait_for "BootReceiver logged the boot event" 15 boot_logged || fail "BootReceiver never logged a boot event"
wait_for "AdbConfigService running" 30 service_running || fail "service is not running after the broadcast"
wait_for "web server answering on ${PORT}" 30 web_up || fail "web server is not answering on ${PORT}"
wait_for "app logged the adb_wifi_enabled write" 15 wifi_write_logged || fail "app never logged the adb_wifi_enabled write"
if wifi_write_denied; then
  fail "app could not write secure settings (WRITE_SECURE_SETTINGS missing)"
fi

step "Diagnostics: what happens to adb_wifi_enabled (informational)"
wait_for "device trace finished" 30 trace_done || echo "warn: device trace did not finish"
TRACE_OUT="$(adb shell cat "$TRACE" | tr -d '\r')" || true
echo "samples: $(wc -l <<< "$TRACE_OUT")"
echo "--- value changes (epoch seconds, value) ---"
awk '{ if ($2 != prev) { print $1, $2; prev = $2 } }' <<< "$TRACE_OUT"
if awk '$2 == "1" { found = 1 } END { exit !found }' <<< "$TRACE_OUT"; then
  echo "info: adb_wifi_enabled was observed as 1 after the broadcast"
else
  echo "info: adb_wifi_enabled was never observed as 1 after the broadcast"
fi
echo "--- control: write 1 from the adb shell ---"
adb shell settings put global adb_wifi_enabled 1
sleep 3
echo "control: value 3s after 'settings put global adb_wifi_enabled 1' from the shell: $(adb_wifi_value)"
adb shell settings put global adb_wifi_enabled 0 || true
echo "--- system log lines about wireless debugging ---"
adb logcat -d | grep -iE 'AdbDebuggingManager|AdbService|adb_wifi|wireless debugging|WifiDebug' | tail -n 60 || true

dump_logs > /dev/null
echo
echo "SMOKE TEST PASSED"
