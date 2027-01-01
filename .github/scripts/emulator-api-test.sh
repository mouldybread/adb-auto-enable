#!/usr/bin/env bash
# API, access code and request-guard test for the debug build on an emulator.
#
# Needs: a running userdebug emulator (API 34+, target "default"), adb, curl, python3, and a free
# port 9093 on this computer (the script reaches the server through an adb forward on port 9093).
# Run through .github/scripts/run-api-tests-locally.sh to get a throw-away emulator, or call it
# directly when an emulator is already running:
#   bash .github/scripts/emulator-api-test.sh [path/to/app-debug.apk]
#
# Environment switches (all default to 0):
#   SKIP_REBOOT=1   skip the real emulator reboot (about 2 minutes)
#   SKIP_UI=1       skip the "Generate new code" button test (uses uiautomator taps)
#   WITH_EXPIRY=1   also wait for a 60 second lockout to expire (adds about 70 seconds)
#
# The script changes the app's settings and pairing state. Use it on an emulator only.
set -uo pipefail

APK="${1:-$(ls app/build/outputs/apk/debug/*.apk 2> /dev/null | head -n 1)}"
PKG="com.tpn.adbautoenable.debug"
MAIN="${PKG}/com.tpn.adbautoenable.MainActivity"
PORT=9093
BASE="https://127.0.0.1:${PORT}"
SKIP_REBOOT="${SKIP_REBOOT:-0}"
SKIP_UI="${SKIP_UI:-0}"
WITH_EXPIRY="${WITH_EXPIRY:-0}"
LOG="api-test-logcat.txt"
PAIR_CODE="246813"
WORK="$(mktemp -d)"
UI_DUMP="${WORK}/ui.xml"
PASS=0
FAIL=0
WARN=0
FAILED=()
TOKENS=()
CODES=()
STATUS=""
TOKEN=""
trap 'rm -rf "$WORK"' EXIT

# --- helpers begin
section() { echo; echo "=== $*"; }
pass() { PASS=$((PASS + 1)); echo "  ok   $*"; }
fail() { FAIL=$((FAIL + 1)); FAILED+=("$*"); echo "  FAIL $*"; }
warn() { WARN=$((WARN + 1)); echo "  warn $*"; echo "::warning::$*"; }
die() { echo "SETUP ERROR: $*" >&2; exit 2; }

# http METHOD PATH [curl args...]  sets STATUS and the files $WORK/h (headers) and $WORK/b (body)
http() {
  local method="$1" path="$2"
  shift 2
  rm -f "$WORK/h" "$WORK/b"
  STATUS="$(curl -ksS -m 15 -X "$method" -D "$WORK/h" -o "$WORK/b" -w '%{http_code}' "$@" "${BASE}${path}" 2> "$WORK/curl.err")" || true
  [[ -f "$WORK/h" ]] || : > "$WORK/h"
  [[ -f "$WORK/b" ]] || : > "$WORK/b"
}

snippet() { head -c 160 "$WORK/b" 2> /dev/null | tr '\r\n' '  '; }

expect_status() { # description expected
  if [[ "$STATUS" == "$2" ]]; then pass "$1 -> $2"; else fail "$1: expected $2, got ${STATUS} ($(snippet) $(head -c 100 "$WORK/curl.err" 2> /dev/null))"; fi
}
expect_hdr() { # description header pattern
  if grep -i "^$2:" "$WORK/h" | grep -qiF -- "$3"; then pass "$1: $2 contains '$3'"; else fail "$1: header $2 does not contain '$3'"; fi
}
expect_no_hdr() { # description header
  if grep -qi "^$2:" "$WORK/h"; then fail "$1: unexpected header $2"; else pass "$1: no $2 header"; fi
}
expect_body() { # description fixed-string
  if grep -qF -- "$2" "$WORK/b"; then pass "$1: body has '$2'"; else fail "$1: body lacks '$2' ($(snippet))"; fi
}
expect_no_body() { # description fixed-string
  if grep -qF -- "$2" "$WORK/b"; then fail "$1: body must not contain '$2'"; else pass "$1: body has no '$2'"; fi
}
jget() { # dotted.key of the last JSON body; prints __missing__ when absent
  python3 -c 'import json, sys
try:
    v = json.load(open(sys.argv[1]))
    for k in sys.argv[2].split("."):
        v = v[k]
    print(v if isinstance(v, str) else json.dumps(v))
except Exception:
    print("__missing__")' "$WORK/b" "$1"
}
expect_json() { # description key expected
  local got
  got="$(jget "$2")"
  if [[ "$got" == "$3" ]]; then pass "$1: $2 = $3"; else fail "$1: $2 expected $3, got $got"; fi
}
check_sec() { # description: the security headers every response must carry
  local missing="" spec name pat
  for spec in "X-Frame-Options|DENY" "Content-Security-Policy|frame-ancestors 'none'" "X-Content-Type-Options|nosniff" \
    "Referrer-Policy|no-referrer" "Cache-Control|no-store" "Cross-Origin-Resource-Policy|same-origin"; do
    name="${spec%%|*}"
    pat="${spec#*|}"
    grep -i "^${name}:" "$WORK/h" | grep -qiF -- "$pat" || missing="${missing} ${name}"
  done
  grep -qi '^access-control-' "$WORK/h" && missing="${missing} (unexpected Access-Control-* header)"
  if [[ -z "$missing" ]]; then pass "$1: security headers present, no CORS"; else fail "$1: missing/unexpected:${missing}"; fi
}
wait_for() { # description tries command...
  local desc="$1" tries="$2" i
  shift 2
  for ((i = 1; i <= tries; i++)); do
    if "$@" > /dev/null 2>&1; then echo "  ok   ${desc} (attempt ${i})"; return 0; fi
    sleep 2
  done
  return 1
}
# --- helpers end

web_up() { [[ "$(curl -ks -m 3 -o /dev/null -w '%{http_code}' "${BASE}/api/status")" == "401" ]]; }
web_down() { ! web_up; }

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
  [[ "$(adb shell id | tr -d '\r')" == *uid=0* ]] || die "adb root is not available; use a userdebug image (sdkmanager target 'default')"
}
prefs_file() {
  local f
  for f in "/data/user_de/0/${PKG}/shared_prefs/ADBAutoEnablePrefs.xml" "/data/data/${PKG}/shared_prefs/ADBAutoEnablePrefs.xml"; do
    if [[ "$(adb shell "[ -f ${f} ] && echo y" 2> /dev/null | tr -d '\r')" == "y" ]]; then echo "$f"; return 0; fi
  done
  return 1
}
prefs_xml() { local f; f="$(prefs_file)" || return 1; adb shell "cat ${f}" 2> /dev/null | tr -d '\r'; }
read_access_code() { prefs_xml | grep -o 'name="access_code">[0-9]*' | grep -o '[0-9]*$' | head -n 1; }
have_access_code() { [[ -n "$(read_access_code)" ]]; }

dump_ui() {
  adb shell rm -f /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 1
  adb pull /sdcard/ui.xml "$UI_DUMP" > /dev/null 2>&1 || return 1
}
ui_tap_text() { # exact visible text, case-insensitive
  local xy
  dump_ui || return 1
  xy="$(python3 - "$UI_DUMP" "$1" << 'PY'
import re, sys
import xml.etree.ElementTree as ET
want = sys.argv[2].strip().lower()
for node in ET.parse(sys.argv[1]).getroot().iter("node"):
    if (node.get("text") or "").strip().lower() == want:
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

AUTH=()
set_code() { ACCESS_CODE="$1"; CODES+=("$1"); AUTH=(-H "X-Access-Code: ${ACCESS_CODE}"); }
wrong_code() { if [[ "$ACCESS_CODE" == "111111" ]]; then echo 222222; else echo 111111; fi; }
login() { # code [extra curl args]; sets TOKEN
  local code="$1"
  shift
  http POST /api/login --data-urlencode "code=${code}" "$@"
  TOKEN="$(grep -i '^set-cookie:' "$WORK/h" | sed -nE 's/.*adb_session=([0-9a-f]+).*/\1/p' | head -n 1)"
  [[ -n "$TOKEN" ]] && TOKENS+=("$TOKEN")
  return 0
}
status_field() { http GET /api/status "${AUTH[@]}"; jget "$1"; }

# ---------------------------------------------------------------------------------------------
section "0. Set up"
for tool in adb curl python3; do command -v "$tool" > /dev/null || die "$tool not found"; done
[[ -n "$APK" && -f "$APK" ]] || die "debug APK not found (build it with ./gradlew :app:assembleDebug or pass its path)"
curl -ks -m 2 -o /dev/null "${BASE}/" && die "something already answers on 127.0.0.1:${PORT}; free the port and run again"
wait_boot || die "emulator did not finish booting"
root_adb
echo "device: API $(adb shell getprop ro.build.version.sdk | tr -d '\r'), build type $(adb shell getprop ro.build.type | tr -d '\r')"
adb install -r -t "$APK" > /dev/null || die "APK install failed"
adb shell pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS || die "could not grant WRITE_SECURE_SETTINGS"
adb forward "tcp:${PORT}" "tcp:${PORT}" > /dev/null
adb logcat -c
adb shell am start -W -n "$MAIN" > /dev/null
wait_for "web server answering with 401" 30 web_up || die "web server did not come up"
wait_for "access code stored on the device" 15 have_access_code || die "no access code found in the app's preferences"
set_code "$(read_access_code)"
echo "  access code length: ${#ACCESS_CODE}"
[[ "$ACCESS_CODE" =~ ^[0-9]{6}$ ]] && pass "access code is six digits" || fail "access code is not six digits"
WRONG="$(wrong_code)"
TP="$(status_field targetPort)"
[[ "$TP" =~ ^[0-9]+$ ]] || die "could not read targetPort from /api/status (got ${TP})"

# ---------------------------------------------------------------------------------------------
section "1. Request guards: Host, Origin, Referer, OPTIONS, body size"
for tc in "127.0.0.1:${PORT}|200" "localhost:${PORT}|200" "[::1]:${PORT}|200" "127.0.0.1|200" "127.0.0.1:9094|200" \
  "evil.example:${PORT}|200" "127.0.0.1.evil.example:${PORT}|200" "localhost.evil.example:${PORT}|200"; do
  h="${tc%%|*}"
  want="${tc##*|}"
  http GET /api/status "${AUTH[@]}" -H "Host: ${h}"
  expect_status "Host '${h}' with a valid code" "$want"
done
http GET /api/status -H "Host: evil.example:${PORT}"
expect_status "foreign Host without a code reaches the code check" 401
expect_body "foreign Host message" "Access code required"
check_sec "401 response, foreign Host"

found=0
for ip in $(adb shell ip -o -4 addr show 2> /dev/null | tr -d '\r' | awk '{print $4}' | cut -d/ -f1 | grep -v '^127\.'); do
  http GET /api/status "${AUTH[@]}" -H "Host: ${ip}:${PORT}"
  [[ "$STATUS" == "200" ]] && found=1 && echo "  device IP ${ip} accepted as Host"
done
[[ "$found" == "1" ]] && pass "the device's own IP is accepted as Host" || warn "no device IP was accepted as Host (could not read the IP, or the app uses another address)"

for tc in "https://127.0.0.1:${PORT}|200" "https://evil.example|403" "null|403" "https://127.0.0.1:${PORT}.evil.example|403" "http://127.0.0.1:${PORT}|403"; do
  o="${tc%%|*}"
  want="${tc##*|}"
  port_value="$TP"
  [[ "$want" == "403" ]] && port_value=6001
  http POST /api/port "${AUTH[@]}" -H "Origin: ${o}" -d "port=${port_value}"
  expect_status "POST with Origin '${o}'" "$want"
done
for tc in "https://127.0.0.1:${PORT}/|200" "https://127.0.0.1:${PORT}/some/page|200" "https://evil.example/|403" "https://127.0.0.1:${PORT}.evil.example/|403"; do
  r="${tc%%|*}"
  want="${tc##*|}"
  port_value="$TP"
  [[ "$want" == "403" ]] && port_value=6001
  http POST /api/port "${AUTH[@]}" -H "Referer: ${r}" -d "port=${port_value}"
  expect_status "POST with Referer '${r}' and no Origin" "$want"
done
http POST /api/port "${AUTH[@]}" -H "Host: localhost:${PORT}" -H "Origin: https://localhost:${PORT}" -d "port=${TP}"
expect_status "POST via localhost with a matching Origin" 200
http POST /api/switchport "${AUTH[@]}" -H "Origin: https://evil.example" -d "enabled=false"
expect_status "cross-origin POST to /api/switchport" 403
[[ "$(status_field targetPort)" == "$TP" ]] && pass "refused cross-origin requests did not change the target port" || fail "target port changed by a refused request"
[[ "$(status_field switchPortEnabled)" == "true" ]] && pass "refused cross-origin request did not change port switching" || fail "port switching changed by a refused request"

http OPTIONS /api/status -H "Origin: https://evil.example" -H "Access-Control-Request-Method: POST"
expect_status "OPTIONS preflight (no code)" 405
expect_hdr "OPTIONS" "Allow" "POST"
check_sec "OPTIONS response"
http GET /api/status "${AUTH[@]}" -H "Origin: https://evil.example"
expect_status "cross-origin GET with a code (readable only with CORS, which is never sent)" 200
check_sec "GET with a foreign Origin"

printf 'port=%s&pad=' "$TP" > "$WORK/body-prefix"
python3 -c 'import sys; p = open(sys.argv[1]).read(); n = int(sys.argv[2]); sys.stdout.write(p + "a" * (n - len(p)))' "$WORK/body-prefix" 1023 > "$WORK/body-1023"
python3 -c 'import sys; p = open(sys.argv[1]).read(); n = int(sys.argv[2]); sys.stdout.write(p + "a" * (n - len(p)))' "$WORK/body-prefix" 1024 > "$WORK/body-1024"
python3 -c 'import sys; p = open(sys.argv[1]).read(); n = int(sys.argv[2]); sys.stdout.write(p + "a" * (n - len(p)))' "$WORK/body-prefix" 5000 > "$WORK/body-5000"
http POST /api/port "${AUTH[@]}" -H "Content-Type: application/x-www-form-urlencoded" --data-binary "@${WORK}/body-1023"
expect_status "1023-byte body is accepted" 200
http POST /api/port "${AUTH[@]}" -H "Content-Type: application/x-www-form-urlencoded" --data-binary "@${WORK}/body-1024"
expect_status "1024-byte body is refused" 413
check_sec "413 response"
http POST /api/port "${AUTH[@]}" -H "Content-Type: application/x-www-form-urlencoded" --data-binary "@${WORK}/body-5000"
if [[ "$STATUS" == "413" ]]; then pass "5000-byte body is refused -> 413"; else warn "5000-byte body: expected 413, got ${STATUS} (curl may lose the response when the server closes early)"; fi
wait_for "server still up after the oversized requests" 5 web_up || fail "web server stopped answering after oversized requests"

# ---------------------------------------------------------------------------------------------
section "2. Access code, login, cookie and sessions"
for spec in "GET /api/status" "GET /api/logs" "POST /api/pair" "POST /api/reset" "POST /api/port" "POST /api/switchport" \
  "POST /api/switch" "POST /api/test" "POST /api/webserver" "POST /api/logout" "GET /app.js" "GET /api/does-not-exist" "GET /api/switch"; do
  http "${spec%% *}" "${spec#* }"
  expect_status "no code: ${spec}" 401
done
expect_body "401 message" "Access code required"
check_sec "401 response"
[[ "$(status_field isPaired)" == "false" ]] && pass "unauthenticated requests changed nothing" || warn "isPaired is not false at the start of the run"

http GET / ; expect_status "GET / without a session" 200
grep -qF "app.js" "$WORK/b" && warn "GET / without a session returned the main page instead of the login page" || pass "GET / without a session does not load app.js"
grep -qF "login.js" "$WORK/b" && pass "GET / without a session loads login.js" || warn "login page does not reference login.js (check the page by hand)"
for f in /style.css /login.js /session.js; do http GET "$f"; expect_status "static file ${f} without a code" 200; done

http GET /api/status -H "X-Access-Code: ${WRONG}"
expect_status "wrong code in the header" 401
expect_body "wrong code message" "Wrong access code"
login "$WRONG"
expect_status "login with a wrong code" 401
[[ -z "$TOKEN" ]] && pass "no cookie is set for a wrong code" || fail "a cookie was set for a wrong code"

login "$ACCESS_CODE"
expect_status "login with the right code" 200
expect_json "login" success true
SETCOOKIE="$(grep -i '^set-cookie:' "$WORK/h" | head -n 1)"
[[ "$TOKEN" =~ ^[0-9a-f]{64}$ ]] && pass "session token is 64 hex characters" || fail "unexpected session token format: '${TOKEN}'"
for flag in "Max-Age=31536000" "Path=/" "HttpOnly" "SameSite=Strict" "Secure"; do
  grep -qF "$flag" <<< "$SETCOOKIE" && pass "cookie flag ${flag}" || fail "cookie lacks ${flag} (${SETCOOKIE})"
done
check_sec "login response"
TOKEN1="$TOKEN"

http GET /api/status -H "Cookie: adb_session=${TOKEN1}"
expect_status "cookie only" 200
http GET /api/status -H "Cookie: adb_session=${TOKEN1}" -H "X-Access-Code: ${WRONG}"
expect_status "valid cookie wins over a wrong header" 200
http GET /api/status -H "Cookie: adb_session=${TOKEN1}x"
expect_status "tampered cookie" 401
http GET /api/status -H "Cookie: adb_session=$(printf 'a%.0s' $(seq 1 200))"
expect_status "oversized cookie value" 401
http POST /api/login -c "$WORK/jar" -d "code=${ACCESS_CODE}"
expect_status "login that saves a cookie jar" 200
http GET /api/status -b "$WORK/jar"
expect_status "second curl process reuses the cookie jar" 200
login "${ACCESS_CODE:0:3} ${ACCESS_CODE:3}"
expect_status "login with a space in the code, as shown in the app" 200
TOKEN2="$TOKEN"
[[ "$TOKEN1" != "$TOKEN2" && -n "$TOKEN2" ]] && pass "each login gets its own token" || fail "tokens are not unique"
http GET /api/status -H "X-Access-Code: ${ACCESS_CODE:0:3} ${ACCESS_CODE:3}"
expect_status "header code with a space" 200

sleep 1
PREFS="$(prefs_xml)"
grep -q 'name="access_sessions"' <<< "$PREFS" && pass "sessions are stored on the device" || fail "no access_sessions entry in the preferences"
grep -qF "$TOKEN1" <<< "$PREFS" && fail "the raw session token is stored on the device" || pass "the raw session token is not stored"
HASH1="$(python3 -c 'import hashlib, sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "$TOKEN1")"
grep -qF "$HASH1" <<< "$PREFS" && pass "the SHA-256 hash of the token is stored" || fail "the token hash is not in the preferences"

http POST /api/logout -H "Cookie: adb_session=${TOKEN2}"
expect_status "logout" 200
grep -i '^set-cookie:' "$WORK/h" | grep -qF "Max-Age=0" && pass "logout clears the cookie" || fail "logout did not send Max-Age=0"
http GET /api/status -H "Cookie: adb_session=${TOKEN2}"
expect_status "token after logout" 401
http GET /api/status -H "Cookie: adb_session=${TOKEN1}"
expect_status "other session after logout of the first" 200
TOKEN_KEEP="$TOKEN1"

# ---------------------------------------------------------------------------------------------
section "2b. API token"
FAKE_TOKEN="$(printf 'f%.0s' $(seq 1 64))"
http GET /api/token "${AUTH[@]}"
expect_status "token status" 200
expect_json "token status on a fresh install" exists false
http GET /api/status -H "Authorization: Bearer ${FAKE_TOKEN}"
expect_status "a bearer token before one exists" 401
expect_body "wrong token message" "Wrong API token"
http POST /api/token/regenerate "${AUTH[@]}"
expect_status "make a token" 200
API_TOKEN="$(jget token)"
[[ "$API_TOKEN" =~ ^[0-9a-f]{64}$ ]] && pass "the API token is 64 hex characters" || fail "unexpected API token format"
TOKENS+=("$API_TOKEN")
BEARER=(-H "Authorization: Bearer ${API_TOKEN}")
http GET /api/status "${BEARER[@]}"
expect_status "the API token alone" 200
http GET /api/token "${BEARER[@]}"
expect_json "token status with a token" exists true
grep -qF "$API_TOKEN" "$WORK/b" && fail "the token status returns the token" || pass "the token status never returns the token"
http GET /api/status -H "Authorization: Bearer ${FAKE_TOKEN}" "${AUTH[@]}"
expect_status "a wrong token does not fall back to the right code" 401
http GET /api/status -H "Authorization: Basic dXNlcjpwYXNz" "${AUTH[@]}"
expect_status "another Authorization scheme falls through to the code" 200
sleep 1
grep -qF "$API_TOKEN" <<< "$(prefs_xml)" && fail "the raw API token is stored on the device" || pass "the raw API token is not stored"

# ---------------------------------------------------------------------------------------------
section "3. Every endpoint behaves as documented"
http GET /api/status "${AUTH[@]}"
expect_status "GET /api/status" 200
python3 - "$WORK/b" << 'PY' && pass "status has the documented fields and types" || fail "status fields differ from API.md ($(snippet))"
import json, sys
d = json.load(open(sys.argv[1]))
want = {"lastStatus": str, "currentPort": int, "isPaired": bool, "adb5555Available": bool,
        "targetPort": int, "webServerEnabled": bool, "switchPortEnabled": bool,
        "portState": str, "lastKnownPort": int}
assert all(isinstance(d.get(k), t) and not (t is int and isinstance(d[k], bool)) for k, t in want.items()), d
assert d["portState"] in ("unknown", "discovering", "discovered", "switched", "failed"), d
assert d["lastKnownPort"] == -1 or 1 <= d["lastKnownPort"] <= 65535, d
PY

for spec in "GET /api/switch" "GET /api/test" "GET /api/reset" "GET /api/port" "GET /api/pair" "GET /api/switchport" "GET /api/webserver" \
  "GET /api/logout" "GET /api/login" "PUT /api/port" "DELETE /api/reset"; do
  http "${spec%% *}" "${spec#* }" "${AUTH[@]}"
  expect_status "${spec}" 405
  expect_hdr "${spec}" "Allow" "POST"
done
for spec in "POST /api/status" "POST /api/logs"; do
  http "${spec%% *}" "${spec#* }" "${AUTH[@]}"
  expect_status "${spec}" 405
  expect_hdr "${spec}" "Allow" "GET"
done
http POST / "${AUTH[@]}"
expect_status "POST /" 405
http GET /api/does-not-exist "${AUTH[@]}"
expect_status "unknown API path" 404
expect_json "unknown API path" error "Unknown endpoint: /api/does-not-exist"
check_sec "404 response"
[[ "$(status_field isPaired)" == "false" ]] && pass "wrong-method requests changed nothing" || fail "state changed by wrong-method requests"

http POST /api/port "${AUTH[@]}"
expect_status "port without a value" 400
for v in abc 0 65536 -1 12.5; do http POST /api/port "${AUTH[@]}" -d "port=${v}"; expect_status "port=${v}" 400; done
http POST /api/port "${AUTH[@]}" -d "port=6000"
expect_status "port=6000" 200
expect_json "port=6000" success true
[[ "$(status_field targetPort)" == "6000" ]] && pass "status shows targetPort 6000" || fail "targetPort did not change to 6000"
http POST /api/port "${AUTH[@]}" -d "port=${TP}"
expect_status "restore the target port" 200

http POST /api/switchport "${AUTH[@]}"
expect_status "switchport without a value" 400
http POST /api/switchport "${AUTH[@]}" -d "enabled=maybe"
expect_status "switchport enabled=maybe" 400
http POST /api/switchport "${AUTH[@]}" -d "enabled=FALSE"
expect_status "switchport enabled=FALSE (case-insensitive)" 200
expect_json "switchport" switchPortEnabled false
[[ "$(status_field switchPortEnabled)" == "false" ]] && pass "status shows switchPortEnabled false" || fail "switchPortEnabled did not change"
http POST /api/switch "${AUTH[@]}"
expect_status "switch while port switching is off" 200
expect_json "switch while off" success false
http POST /api/switchport "${AUTH[@]}" -d "enabled=true"
expect_status "switchport enabled=true" 200
[[ "$(status_field switchPortEnabled)" == "true" ]] && pass "status shows switchPortEnabled true" || fail "switchPortEnabled did not change back"
http POST /api/switch "${AUTH[@]}"
expect_status "switch while port switching is on" 200
expect_json "switch while on" success true

http POST /api/webserver "${AUTH[@]}"
expect_status "webserver without a value" 400
http POST /api/webserver "${AUTH[@]}" -d "enabled=maybe"
expect_status "webserver enabled=maybe" 400
http POST /api/webserver "${AUTH[@]}" -d "enabled=true"
expect_status "webserver enabled=true" 200

http POST /api/pair "${AUTH[@]}"
expect_status "pair without fields" 400
http POST /api/pair "${AUTH[@]}" -d "port=37000&code=12345"
expect_status "pair with a 5-digit code" 400
http POST /api/pair "${AUTH[@]}" -d "port=37000&code=abcdef"
expect_status "pair with a non-numeric code" 400
http POST /api/pair "${AUTH[@]}" -d "port=0&code=${PAIR_CODE}"
expect_status "pair with port 0" 400
http POST /api/pair "${AUTH[@]}" -d "port=abc&code=${PAIR_CODE}"
expect_status "pair with a non-numeric port" 400
http POST /api/pair "${AUTH[@]}" -d "port=1&code=${PAIR_CODE}"
expect_status "pair with valid input but nothing to pair with" 500
expect_no_body "pair failure" "Exception"
http POST /api/pair "${AUTH[@]}" -d "port=1&code=${PAIR_CODE}"
expect_status "second pair attempt within 3 seconds" 429
expect_hdr "pair cooldown" "Retry-After" "3"

http POST /api/reset "${AUTH[@]}"
expect_status "reset" 200
expect_json "reset" success true
[[ "$(status_field isPaired)" == "false" ]] && pass "status shows isPaired false after reset" || fail "isPaired not false after reset"

http GET /api/logs "${AUTH[@]}"
expect_status "logs" 200
[[ "$(jget logs)" != "__missing__" ]] && pass "logs has a 'logs' string" || fail "logs response has no 'logs' field"

http POST /api/test "${AUTH[@]}"
expect_status "test (boot sequence)" 200
expect_json "test" success true
wait_for "web server still up after /api/test" 20 web_up || fail "web server is down after /api/test"

# ---------------------------------------------------------------------------------------------
section "4. Regenerate the code from the app's screen"
if [[ "$SKIP_UI" == "1" ]]; then
  warn "SKIP_UI=1: the Generate new code button was not tested"
else
  OLD_CODE="$ACCESS_CODE"
  adb shell input keyevent KEYCODE_WAKEUP > /dev/null 2>&1 || true
  adb shell wm dismiss-keyguard > /dev/null 2>&1 || true
  adb shell am start -W -n "$MAIN" > /dev/null
  sleep 2
  if wait_for "tapped 'Generate new code'" 5 ui_tap_text "Generate new code" && sleep 1 && wait_for "tapped 'Generate' in the dialog" 5 ui_tap_text "Generate"; then
    sleep 2
    NEW_CODE="$(read_access_code)"
    if [[ -n "$NEW_CODE" && "$NEW_CODE" != "$OLD_CODE" ]]; then
      pass "the stored code changed"
      set_code "$NEW_CODE"
      http GET /api/status -H "X-Access-Code: ${OLD_CODE}"
      expect_status "old code after regeneration" 401
      http GET /api/status -H "Cookie: adb_session=${TOKEN_KEEP}"
      expect_status "old session after regeneration" 401
      http GET /api/status "${BEARER[@]}"
      expect_status "old API token after regeneration" 401
      http GET /api/status "${AUTH[@]}"
      expect_status "new code" 200
      login "$NEW_CODE"
      expect_status "login with the new code" 200
      TOKEN_KEEP="$TOKEN"
      http GET /api/status -H "Cookie: adb_session=${TOKEN_KEEP}"
      expect_status "new session" 200
      http POST /api/token/regenerate "${AUTH[@]}"
      expect_status "make a token with the new code" 200
      API_TOKEN="$(jget token)"
      TOKENS+=("$API_TOKEN")
      BEARER=(-H "Authorization: Bearer ${API_TOKEN}")
    else
      fail "the code did not change after tapping Generate (old ${OLD_CODE}, now ${NEW_CODE:-none})"
    fi
  else
    warn "could not tap through the Generate new code dialog (UI changed?); test this step by hand"
  fi
fi

# ---------------------------------------------------------------------------------------------
section "5. Web server switch: off stops the server, sessions survive a restart of the app"
http POST /api/webserver "${AUTH[@]}" -d "enabled=false"
expect_status "webserver enabled=false" 200
wait_for "web server stopped" 15 web_down && pass "the web server stopped" || fail "the web server kept answering after enabled=false"
adb shell am force-stop "$PKG"
PF="$(prefs_file)"
adb shell "sed -i 's/name=\"web_server_enabled\" value=\"false\"/name=\"web_server_enabled\" value=\"true\"/' ${PF}"
grep -q 'name="web_server_enabled" value="true"' <<< "$(prefs_xml)" && pass "web_server_enabled restored in the preferences" || fail "could not restore web_server_enabled"
adb shell am start -W -n "$MAIN" > /dev/null
wait_for "web server back after restarting the app" 30 web_up || fail "web server did not come back"
http GET /api/status -H "Cookie: adb_session=${TOKEN_KEEP}"
expect_status "session after the app was force-stopped and restarted" 200
[[ "$(jget webServerEnabled)" == "true" ]] && pass "status shows webServerEnabled true" || fail "webServerEnabled is not true"

# ---------------------------------------------------------------------------------------------
section "6. Lockout"
for i in 1 2 3 4 5; do
  http GET /api/status -H "X-Access-Code: ${WRONG}"
  expect_status "wrong code ${i}" 401
done
http GET /api/status -H "X-Access-Code: ${WRONG}"
expect_status "sixth attempt is locked out" 429
expect_body "lockout message" "Too many attempts"
RA="$(grep -i '^retry-after:' "$WORK/h" | tr -dc '0-9')"
[[ "$RA" =~ ^[0-9]+$ && "$RA" -ge 1 && "$RA" -le 60 ]] && pass "Retry-After is ${RA} seconds (1-60)" || fail "Retry-After is '${RA}', expected 1-60"
check_sec "429 response"
http GET /api/status "${AUTH[@]}"
expect_status "the right code is refused while locked out" 429
login "$ACCESS_CODE"
expect_status "login while locked out" 429
http GET /api/status -H "Cookie: adb_session=${TOKEN_KEEP}"
expect_status "an existing session still works while the address is locked out" 200
http GET /api/status "${BEARER[@]}"
expect_status "the API token still works while the address is locked out" 200
http POST /api/token/revoke "${BEARER[@]}"
expect_status "remove the API token" 200
http GET /api/status "${BEARER[@]}"
expect_status "a removed API token" 401
http GET /api/status
expect_status "no code at all while locked out" 401

# ---------------------------------------------------------------------------------------------
section "7. Secrets in the logs"
adb logcat -d > "${LOG%.txt}-before-reboot.txt" 2>&1 || true
adb logcat -d -s 'ADBAutoEnable:*' > "$WORK/app-log.txt" 2>&1 || true
http GET /api/logs -H "Cookie: adb_session=${TOKEN_KEEP}"
cp "$WORK/b" "$WORK/api-logs.json"
secret_in() { # file secret label
  if grep -qEw -- "$2" "$1"; then fail "$3 appears in $(basename "$1"): $(grep -Ew -- "$2" "$1" | head -n 2 | tr '\n' ' ')"; else pass "$3 is not in $(basename "$1")"; fi
}
for f in "$WORK/app-log.txt" "$WORK/api-logs.json"; do
  secret_in "$f" "$PAIR_CODE" "the pairing code"
  for c in "${CODES[@]}"; do secret_in "$f" "$c" "access code ${c}"; done
  for t in "${TOKENS[@]}"; do secret_in "$f" "$t" "a session token"; done
done
grep -q 'Login succeeded' "$WORK/app-log.txt" && pass "login outcomes are logged (without secrets)" || warn "no 'Login succeeded' line in the app log"

# ---------------------------------------------------------------------------------------------
section "8. Real reboot"
if [[ "$SKIP_REBOOT" == "1" ]]; then
  warn "SKIP_REBOOT=1: code, session and lockout persistence across a reboot were not tested"
else
  BEFORE_CODE="$ACCESS_CODE"
  adb reboot
  sleep 15
  wait_boot || die "emulator did not come back after the reboot"
  root_adb
  adb forward "tcp:${PORT}" "tcp:${PORT}" > /dev/null
  wait_for "web server started by the boot broadcast" 60 web_up && pass "the web server starts after a reboot without opening the app" || fail "the web server did not start after the reboot"
  [[ "$(read_access_code)" == "$BEFORE_CODE" ]] && pass "the access code survived the reboot" || fail "the access code changed across the reboot"
  http GET /api/status -H "Cookie: adb_session=${TOKEN_KEEP}"
  expect_status "session cookie after the reboot" 200
  http GET /api/status "${AUTH[@]}"
  expect_status "access code after the reboot (lockout counters are in memory and reset)" 200
fi

# ---------------------------------------------------------------------------------------------
if [[ "$WITH_EXPIRY" == "1" ]]; then
  section "9. Lockout expiry"
  for i in 1 2 3 4 5; do http GET /api/status -H "X-Access-Code: ${WRONG}"; done
  http GET /api/status "${AUTH[@]}"
  expect_status "locked" 429
  RA="$(grep -i '^retry-after:' "$WORK/h" | tr -dc '0-9')"
  echo "  waiting $((RA + 2)) seconds"
  sleep $((RA + 2))
  http GET /api/status "${AUTH[@]}"
  expect_status "the lockout expired" 200
fi

adb logcat -d > "$LOG" 2>&1 || true
section "Result"
echo "passed: ${PASS}, failed: ${FAIL}, warnings: ${WARN}"
if ((FAIL > 0)); then
  printf 'FAILED: %s\n' "${FAILED[@]}"
  exit 1
fi
echo "API TEST PASSED"
