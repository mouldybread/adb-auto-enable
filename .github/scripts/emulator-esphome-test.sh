#!/usr/bin/env bash
# Home Assistant (ESPHome) check for the debug build on an emulator.
#
# Needs: a running userdebug emulator (API 34+, target "default"), adb, curl, python3, a free
# port 9093 on this computer, and the pinned aioesphomeapi client in the Python named by
# ESPHOME_INTEROP_PYTHON (python3 when it is not set). Run it from the repository root:
#   bash .github/scripts/emulator-esphome-test.sh [path/to/app-debug.apk]
#
# What it checks:
#   1. With the feature off (the default) nothing listens on 6053 to 6072.
#   2. Turning it on opens one port in that range, and the status says which.
#   3. The real aioesphomeapi client connects over the encrypted connection with the key from
#      GET /api/esphome/key, lists the 16 entities and reads their states. This is the first run
#      of the X25519 and ChaCha20-Poly1305 code on Android.
#   4. A wrong key is refused, and the right key still works afterwards.
#   5. The key is in no status answer and not in the logcat.
#   6. Turning the feature off closes the port again.
#
# The script changes the app's settings. Use it on an emulator only.
set -uo pipefail

APK="${1:-$(ls app/build/outputs/apk/debug/*.apk 2> /dev/null | head -n 1)}"
PKG="com.tpn.adbautoenable.debug"
MAIN="${PKG}/com.tpn.adbautoenable.MainActivity"
WEB_PORT=9093
BASE="https://127.0.0.1:${WEB_PORT}"
PYTHON="${ESPHOME_INTEROP_PYTHON:-python3}"
CLIENT="app/src/test/python/esphome_client.py"
LOG="esphome-test-logcat.txt"
WORK="$(mktemp -d)"
PASS=0
FAIL=0
STATUS=""
CODE=""
ES_PORT=""

save_log() { adb logcat -d > "$LOG" 2>&1 || true; }
trap 'save_log; rm -rf "$WORK"' EXIT

section() { echo; echo "=== $*"; }
pass() { PASS=$((PASS + 1)); echo "  ok   $*"; }
fail() { FAIL=$((FAIL + 1)); echo "  FAIL $*"; }
die() { echo "SETUP ERROR: $*" >&2; exit 2; }

# http METHOD PATH [curl args...]  sets STATUS and the body file $WORK/b
http() {
  local method="$1" path="$2"
  shift 2
  rm -f "$WORK/b"
  STATUS="$(curl -ksS -m 15 -X "$method" -H "X-Access-Code: ${CODE}" -o "$WORK/b" -w '%{http_code}' "$@" "${BASE}${path}" 2> /dev/null)" || true
  [[ -f "$WORK/b" ]] || : > "$WORK/b"
}

# jget FILE dotted.key  prints __missing__ when the key is absent
jget() {
  python3 -c 'import json, sys
try:
    v = json.load(open(sys.argv[1]))
    for k in sys.argv[2].split("."):
        v = v[k]
    print(v if isinstance(v, str) else json.dumps(v))
except Exception:
    print("__missing__")' "$1" "$2"
}

expect_status() { # description expected
  if [[ "$STATUS" == "$2" ]]; then pass "$1 -> $2"; else fail "$1: expected $2, got ${STATUS} ($(head -c 160 "$WORK/b" | tr '\r\n' '  '))"; fi
}

# The ports from 6053 to 6072 that have a listener on the device, one per line.
listening_ports() {
  adb shell cat /proc/net/tcp /proc/net/tcp6 2> /dev/null | tr -d '\r' | python3 -c '
import sys
for line in sys.stdin:
    f = line.split()
    if len(f) > 3 and f[3] == "0A":
        try:
            port = int(f[1].rsplit(":", 1)[1], 16)
        except ValueError:
            continue
        if 6053 <= port <= 6072:
            print(port)' | sort -un
}
no_listener() { [[ -z "$(listening_ports)" ]]; }
web_up() { [[ "$(curl -ks -m 3 -o /dev/null -w '%{http_code}' "${BASE}/api/status")" == "401" ]]; }
wait_for() { # description tries command...
  local desc="$1" tries="$2" i
  shift 2
  for ((i = 1; i <= tries; i++)); do
    if "$@" > /dev/null 2>&1; then echo "  ok   ${desc} (attempt ${i})"; return 0; fi
    sleep 2
  done
  return 1
}
wait_boot() {
  local i
  adb wait-for-device
  for ((i = 0; i < 150; i++)); do
    [[ "$(adb shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" == "1" ]] && return 0
    sleep 2
  done
  return 1
}
root_adb() {
  adb root > /dev/null 2>&1 || true
  adb wait-for-device
  sleep 3
  [[ "$(adb shell id | tr -d '\r')" == *uid=0* ]] || die "adb root is not available; use a userdebug image (target 'default')"
}
prefs_xml() {
  local f
  for f in "/data/user_de/0/${PKG}/shared_prefs/ADBAutoEnablePrefs.xml" "/data/data/${PKG}/shared_prefs/ADBAutoEnablePrefs.xml"; do
    if [[ "$(adb shell "[ -f ${f} ] && echo y" 2> /dev/null | tr -d '\r')" == "y" ]]; then
      adb shell "cat ${f}" 2> /dev/null | tr -d '\r'
      return 0
    fi
  done
  return 1
}
read_access_code() { prefs_xml | grep -o 'name="access_code">[0-9]*' | grep -o '[0-9]*$' | head -n 1; }
have_access_code() { [[ -n "$(read_access_code)" ]]; }

run_client() { # mode key: the real aioesphomeapi client, output in $WORK/client.json
  timeout 90 "$PYTHON" "$CLIENT" 127.0.0.1 "$ES_PORT" "$1" "$2" > "$WORK/client.json" 2> "$WORK/client.err"
}

# ---------------------------------------------------------------------------------------------
section "0. Set up"
for tool in adb curl python3 timeout; do command -v "$tool" > /dev/null || die "$tool not found"; done
[[ -n "$APK" && -f "$APK" ]] || die "debug APK not found (build it with ./gradlew :app:assembleDebug or pass its path)"
[[ -f "$CLIENT" ]] || die "the client script is missing: ${CLIENT} (run from the repository root)"
"$PYTHON" -c 'import aioesphomeapi' 2> /dev/null || die "aioesphomeapi is not installed for ${PYTHON}"
curl -ks -m 2 -o /dev/null "${BASE}/" && die "something already answers on 127.0.0.1:${WEB_PORT}; free the port and run again"
wait_boot || die "emulator did not finish booting"
root_adb
adb install -r -t "$APK" > /dev/null || die "APK install failed"
adb forward "tcp:${WEB_PORT}" "tcp:${WEB_PORT}" > /dev/null
adb logcat -c
adb shell am start -W -n "$MAIN" > /dev/null
wait_for "web server answering with 401" 30 web_up || die "web server did not come up"
wait_for "access code stored on the device" 15 have_access_code || die "no access code found in the app's preferences"
CODE="$(read_access_code)"
[[ "$CODE" =~ ^[0-9]{6}$ ]] || die "the access code is not six digits"

# ---------------------------------------------------------------------------------------------
section "1. The feature is off by default"
http GET /api/esphome/status
expect_status "GET /api/esphome/status" 200
[[ "$(jget "$WORK/b" enabled)" == "false" ]] && pass "the feature is off" || fail "enabled is not false at the start"
[[ "$(jget "$WORK/b" running)" == "false" ]] && pass "the server is not running" || fail "running is not false at the start"
[[ "$(jget "$WORK/b" port)" == "6053" ]] && pass "the status shows 6053, the preferred port" || fail "port is not 6053 while the server is not running"
if no_listener; then pass "nothing listens on 6053 to 6072"; else fail "a listener is open on: $(listening_ports | tr '\n' ' ')"; fi

# ---------------------------------------------------------------------------------------------
section "2. Turn it on"
http POST /api/esphome/settings -d "enabled=true"
expect_status "POST /api/esphome/settings enabled=true" 200
for ((i = 1; i <= 30; i++)); do
  http GET /api/esphome/status
  if [[ "$(jget "$WORK/b" running)" == "true" ]]; then ES_PORT="$(jget "$WORK/b" port)"; break; fi
  sleep 2
done
if [[ ! "$ES_PORT" =~ ^[0-9]+$ ]]; then
  fail "the server did not start within a minute"
else
  pass "the server is running on port ${ES_PORT}"
  if [[ "$ES_PORT" -ge 6053 && "$ES_PORT" -le 6072 ]]; then pass "the port is in 6053 to 6072"; else fail "port ${ES_PORT} is outside 6053 to 6072"; fi
  listening_ports | grep -qx "$ES_PORT" && pass "the device has a listener on ${ES_PORT}" || fail "no listener on ${ES_PORT}"
  [[ "$(listening_ports | wc -l | tr -d ' ')" == "1" ]] && pass "it is the only listener in the range" || fail "more than one listener: $(listening_ports | tr '\n' ' ')"

  section "3. The key"
  http GET /api/esphome/key
  expect_status "GET /api/esphome/key" 200
  KEY="$(jget "$WORK/b" key)"
  if python3 -c 'import base64, sys
raw = base64.b64decode(sys.argv[1], validate=True)
assert len(raw) == 32' "$KEY" 2> /dev/null; then pass "the key is 32 bytes of base64"; else fail "the key is not 32 bytes of base64"; fi
  http GET /api/esphome/status
  if grep -qF -- "$KEY" "$WORK/b"; then fail "the status answer contains the key"; else pass "the status answer does not contain the key"; fi

  section "4. The real client over the encrypted connection"
  adb forward "tcp:${ES_PORT}" "tcp:${ES_PORT}" > /dev/null
  if run_client entities "$KEY"; then
    R="$WORK/client.json"
    [[ "$(jget "$R" encrypted)" == "true" ]] && pass "the client talked encrypted" || fail "the connection was not encrypted"
    [[ "$(jget "$R" api_encryption_supported)" == "true" ]] && pass "the device info says encryption is supported" || fail "api_encryption_supported is not true"
    if python3 - "$R" << 'PY'; then pass "16 entities listed, 15 states read, the button was pressed"; else fail "the entity check failed: $(head -c 300 "$R")"; fi
import json, sys
d = json.load(open(sys.argv[1]))
assert "error" not in d, d
assert len(d["entities"]) == 16, len(d["entities"])
assert len(d["states"]) == 15, len(d["states"])
assert "wireless_debugging" in d["states"] and "boot_runs" in d["states"], sorted(d["states"])
assert d["button_pressed"] is True
PY
  else
    fail "the client failed: $(head -c 400 "$WORK/client.err")"
  fi

  WRONG="$(python3 -c 'import base64; print(base64.b64encode(bytes([99]) * 32).decode())')"
  if run_client info "$WRONG"; then
    [[ "$(jget "$WORK/client.json" error)" == "InvalidEncryptionKeyAPIError" ]] && pass "a wrong key is refused as an invalid key" || fail "a wrong key was not refused: $(head -c 200 "$WORK/client.json")"
  else
    fail "the client crashed with a wrong key: $(head -c 300 "$WORK/client.err")"
  fi
  if run_client info "$KEY"; then
    [[ "$(jget "$WORK/client.json" error)" == "__missing__" ]] && pass "the right key still works after a wrong one" || fail "the right key failed after a wrong one: $(head -c 200 "$WORK/client.json")"
  else
    fail "the client failed with the right key after a wrong one: $(head -c 300 "$WORK/client.err")"
  fi

  section "5. The key is not in the logcat"
  save_log
  if grep -qF -- "$KEY" "$LOG"; then fail "the key appears in the logcat"; else pass "the key is not in the logcat"; fi
fi

# ---------------------------------------------------------------------------------------------
section "6. Turn it off"
http POST /api/esphome/settings -d "enabled=false"
expect_status "POST /api/esphome/settings enabled=false" 200
if wait_for "no listener on 6053 to 6072" 15 no_listener; then pass "the port is closed again"; else fail "a listener is still open on: $(listening_ports | tr '\n' ' ')"; fi
http GET /api/esphome/status
[[ "$(jget "$WORK/b" running)" == "false" ]] && pass "the status shows the server stopped" || fail "running is not false after turning the feature off"

section "Result"
echo "passed: ${PASS}, failed: ${FAIL}"
[[ "$FAIL" -eq 0 ]]
