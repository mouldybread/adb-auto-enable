#!/usr/bin/env bash
# Builds the debug APK, creates a throw-away emulator (AOSP "default" image, which allows adb root),
# boots it headless, runs emulator-api-test.sh against it and removes everything afterwards.
#
#   bash .github/scripts/run-api-tests-locally.sh
#
# Needs the Android command-line tools (sdkmanager, avdmanager) and JDK 21. Hardware acceleration
# (KVM on Linux, Hypervisor.framework on macOS) is strongly recommended; without it the emulator
# is too slow to boot reliably. Port 9093 on this computer must be free.
#
# Environment: ANDROID_SDK_ROOT or ANDROID_HOME, API (default 34), KEEP_EMULATOR=1 to leave the
# emulator running, SKIP_BUILD=1 to reuse the existing debug APK, SKIP_REBOOT / SKIP_UI /
# WITH_EXPIRY are passed on to the test.
set -Eeuo pipefail

API="${API:-34}"
AVD_NAME="${AVD_NAME:-adb-auto-enable-api-test}"
EMU_PORT="${EMU_PORT:-5580}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "${HERE}/../.." && pwd)"
EMU_PID=""

die() { echo "ERROR: $*" >&2; exit 2; }
[[ -n "$SDK" && -d "$SDK" ]] || die "set ANDROID_SDK_ROOT (or ANDROID_HOME) to your Android SDK folder"

SDKMANAGER="$(command -v sdkmanager || true)"
[[ -x "$SDKMANAGER" ]] || SDKMANAGER="$(ls "${SDK}"/cmdline-tools/*/bin/sdkmanager 2> /dev/null | head -n 1 || true)"
AVDMANAGER="$(command -v avdmanager || true)"
[[ -x "$AVDMANAGER" ]] || AVDMANAGER="$(ls "${SDK}"/cmdline-tools/*/bin/avdmanager 2> /dev/null | head -n 1 || true)"
[[ -x "$SDKMANAGER" && -x "$AVDMANAGER" ]] || die "sdkmanager/avdmanager not found. Install the Android command-line tools (Android Studio > SDK Manager > SDK Tools)"
export PATH="${SDK}/platform-tools:${SDK}/emulator:${PATH}"

case "$(uname -m)" in
  arm64 | aarch64) ABI="arm64-v8a" ;;
  *) ABI="x86_64" ;;
esac
IMAGE="system-images;android-${API};default;${ABI}"
SERIAL="emulator-${EMU_PORT}"
export ANDROID_SERIAL="$SERIAL"

if [[ "$(uname -s)" == "Linux" && ! -w /dev/kvm ]]; then
  echo "WARNING: /dev/kvm is not writable; the emulator will be very slow or fail to boot" >&2
fi

cleanup() {
  if [[ "${KEEP_EMULATOR:-0}" != "1" ]]; then
    adb -s "$SERIAL" emu kill > /dev/null 2>&1 || true
    [[ -n "$EMU_PID" ]] && kill "$EMU_PID" > /dev/null 2>&1 || true
    "$AVDMANAGER" delete avd -n "$AVD_NAME" > /dev/null 2>&1 || true
  fi
  adb forward --remove tcp:9093 > /dev/null 2>&1 || true
}
trap cleanup EXIT

echo "=== Install emulator and system image (${IMAGE})"
yes | "$SDKMANAGER" --licenses > /dev/null 2>&1 || true
"$SDKMANAGER" "platform-tools" "emulator" "$IMAGE" > /dev/null
export PATH="${SDK}/platform-tools:${SDK}/emulator:${PATH}"

echo "=== Create the virtual device ${AVD_NAME}"
echo no | "$AVDMANAGER" create avd --force -n "$AVD_NAME" -k "$IMAGE" --device pixel > /dev/null

if [[ "${SKIP_BUILD:-0}" != "1" ]]; then
  echo "=== Build the debug APK"
  (cd "$ROOT" && chmod +x gradlew && ./gradlew --stacktrace :app:assembleDebug)
fi
APK="$(ls "${ROOT}"/app/build/outputs/apk/debug/*.apk | head -n 1)"
[[ -f "$APK" ]] || die "debug APK not found"

echo "=== Boot the emulator headless on ${SERIAL}"
emulator -avd "$AVD_NAME" -port "$EMU_PORT" -no-window -no-audio -no-snapshot -no-boot-anim \
  -gpu swiftshader_indirect -wipe-data > "${ROOT}/emulator.log" 2>&1 &
EMU_PID=$!

echo "=== Run the API test"
cd "$ROOT"
set +e
bash "${HERE}/emulator-api-test.sh" "$APK"
RC=$?
set -e
echo "test exit code: ${RC} (logcat in api-test-logcat.txt, emulator output in emulator.log)"
exit "$RC"
