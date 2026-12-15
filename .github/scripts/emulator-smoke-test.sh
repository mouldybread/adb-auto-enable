#!/usr/bin/env bash
# Boot-path smoke test. Runs inside reactivecircus/android-emulator-runner (API 34, userdebug).
# Simulates BOOT_COMPLETED for the debug build, then checks that the receiver fires, the service
# and web server (9093) come up, and that wireless debugging ends up enabled.
# The web server requires an access code: the test checks that an unauthenticated request gets 401,
# and, when it can read the code from the device (adb root), that the code opens /api/status.
# On an untrusted network Android sets adb_wifi_enabled back to 0 and shows the "allow wireless
# debugging on this network" prompt (SystemUI WifiDebuggingActivity). The script asserts that the
# prompt appears, taps Allow, then asserts adb_wifi_enabled is 1 and stays 1.
# If the tap cannot be performed (UI changed), the run warns and only the prompt is asserted.
# It does not do a real reboot.
set -Eeuo pipefail

APK="${1:-$(ls app/build/outputs/apk/debug/*.apk | head -n 1)}"
PKG="com.tpn.adbautoenable.debug"
SERVICE="com.tpn.adbautoenable.AdbConfigService"
RECEIVER="${PKG}/com.tpn.adbautoenable.BootReceiver"
MAIN="${PKG}/com.tpn.adbautoenable.MainActivity"
PORT=9093
LOG="smoke-logcat.txt"
UI_DUMP="ui.xml"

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
adb_wifi_is_1() { [[ "$(adb_wifi_value)" == "1" ]]; }

service_running() {
  local out
  out="$(adb shell dumpsys activity services "$PKG")"
  grep -q "$SERVICE" <<< "$out"
}
service_stopped() { ! service_running; }

# The web server requires the access code. An unauthenticated request answering 401 with the
# "Access code required" message shows that the server is up and the access check is in place.
web_up() {
  local out
  out="$(curl -ksS --max-time 3 "https://127.0.0.1:${PORT}/api/status")"
  grep -q 'Access code required' <<< "$out"
}
web_down() { ! web_up; }

# Reads the access code from the app's preferences. Needs adb root, which this test already uses.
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

prompt_launched() {
  local out
  out="$(adb logcat -d)"
  grep -qE 'START u0 .*WifiDebuggingActivity' <<< "$out"
}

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
# The 'Broadcast completed' text is the assertion; the exit status of am is not reliable.
OUT="$(adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -n "$RECEIVER" 2>&1)" || true
echo "$OUT"
grep -q 'Broadcast completed' <<< "$OUT" || fail "broadcast was not delivered"

step "Assert boot path"
wait_for "BootReceiver logged the boot event" 15 boot_logged || fail "BootReceiver never logged a boot event"
wait_for "AdbConfigService running" 30 service_running || fail "service is not running after the broadcast"
wait_for "web server answering on ${PORT}" 30 web_up || fail "web server is not answering on ${PORT}"
wait_for "app logged the adb_wifi_enabled write" 15 wifi_write_logged || fail "app never logged the adb_wifi_enabled write"
if wifi_write_denied; then
  fail "app could not write secure settings (WRITE_SECURE_SETTINGS missing)"
fi

step "Check the access code"
HTTP_NO_CODE="$(curl -ksS --max-time 3 -o /dev/null -w '%{http_code}' "https://127.0.0.1:${PORT}/api/status")"
[[ "$HTTP_NO_CODE" == "401" ]] || fail "/api/status without a code returned ${HTTP_NO_CODE}, expected 401"
HTTP_BAD_CODE="$(curl -ksS --max-time 3 -o /dev/null -w '%{http_code}' -H 'X-Access-Code: abcdef' "https://127.0.0.1:${PORT}/api/status")"
[[ "$HTTP_BAD_CODE" == "401" ]] || fail "/api/status with a wrong code returned ${HTTP_BAD_CODE}, expected 401"
echo "ok: requests without the right code are refused"
if ACCESS_CODE="$(read_access_code)"; then
  AUTH_OUT="$(curl -ksS --max-time 3 -H "X-Access-Code: ${ACCESS_CODE}" "https://127.0.0.1:${PORT}/api/status")"
  grep -q '"lastStatus"' <<< "$AUTH_OUT" || fail "/api/status with the right code did not return the status (got: ${AUTH_OUT})"
  echo "ok: the access code opens /api/status"
else
  echo "::warning::Could not read the access code from the device; only the refusal of requests without it was asserted"
fi

step "Approve the wireless debugging prompt, then check adb_wifi_enabled"
wait_for "system showed the wireless debugging prompt" 10 prompt_launched || fail "the app's adb_wifi_enabled write never reached the system (no WifiDebuggingActivity launch)"
if wait_for "tapped Allow in the prompt" 10 tap_allow; then
  wait_for "adb_wifi_enabled is 1" 15 adb_wifi_is_1 || fail "adb_wifi_enabled is '$(adb_wifi_value)' after approving the prompt, expected 1"
  sleep 5
  adb_wifi_is_1 || fail "adb_wifi_enabled did not stay 1 (now '$(adb_wifi_value)')"
  echo "ok: adb_wifi_enabled stayed 1 after the prompt was approved"
else
  echo "::warning::Could not tap Allow in the wireless debugging prompt; only the prompt launch was asserted"
  echo "--- SystemUI nodes in the last UI dump ---"
  if [[ -f "$UI_DUMP" ]]; then
    grep -o '<node[^>]*package="com.android.systemui"[^>]*>' "$UI_DUMP" | head -n 40 || true
  else
    echo "(no UI dump available)"
  fi
fi

dump_logs > /dev/null
echo
echo "SMOKE TEST PASSED"
