#!/usr/bin/env bash
# Installs Neko Cafe on a connected device or emulator (adb), opens it, and runs
# device-tests.sh inside the app's sandbox. Needs a debug APK (run-as only works with those).
#
# Usage: tools/device-test/run.sh <app-debug.apk> [require-node: 0|1]
# Output (logcat, test log) goes to $OUT (default: device-test-out).
set -uo pipefail

APK="${1:?path to the debug APK}"
REQUIRE_NODE="${2:-0}"
PKG=com.nekocafe.terminal
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="${OUT:-device-test-out}"
mkdir -p "$OUT"

# Runs a command line as the app. Always through sh: Android 10's run-as may not exec other
# programs (such as toybox's test) directly. The command must not contain single quotes.
asapp() { adb shell "run-as $PKG sh -c '$1'"; }

adb wait-for-device
adb logcat -c || true
trap 'adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true' EXIT

echo "== Installing $APK"
adb install -r "$APK" || exit 1

echo "== Opening the app"
# What a user allows on the screen, granted up front (neko setup-storage is tested).
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE 2>/dev/null || true
adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE 2>/dev/null || true
adb shell appops set --uid "$PKG" MANAGE_EXTERNAL_STORAGE allow 2>/dev/null || true
adb shell am start -W -n "$PKG/.MainActivity" || exit 1
for _ in $(seq 1 60); do
  asapp "test -x files/usr/bin/pkg" && break
  sleep 1
done
sleep 3 # let the first session's shell start

echo "== Copying a local test menu (hello-neko)"
MENU_TMP="$(mktemp -d)"
mkdir -p "$MENU_TMP/packages"
cp -r "$ROOT/tools/neko-repo/packages/hello-neko" "$MENU_TMP/packages/"
bash "$ROOT/tools/neko-repo/build.sh" "$MENU_TMP/packages" "$MENU_TMP/dist" "Device test menu" > /dev/null
# Files go through /data/local/tmp, which the app can read under run-as (as Android Studio does).
DEV_TMP=/data/local/tmp/neko-devtest
adb shell "rm -rf $DEV_TMP && mkdir -p $DEV_TMP/devmenu" || exit 1
adb push "$MENU_TMP/dist/." "$DEV_TMP/devmenu/" > /dev/null || exit 1
adb push "$HERE/device-tests.sh" "$DEV_TMP/devtest.sh" > /dev/null || exit 1
adb shell "chmod -R a+rX $DEV_TMP"
rm -rf "$MENU_TMP"
asapp "rm -rf files/devmenu && mkdir -p files/devmenu && cp $DEV_TMP/devmenu/* files/devmenu/ && cp $DEV_TMP/devtest.sh files/devtest.sh" || exit 1
asapp "test -s files/devtest.sh" || { echo "could not copy the test script into the app" >&2; exit 1; }
asapp "test -s files/devmenu/index.json" || { echo "could not copy the test menu into the app" >&2; exit 1; }

echo "== Running the tests"
adb shell "run-as $PKG sh files/devtest.sh $REQUIRE_NODE" 2>&1 | tr -d '\r' | tee "$OUT/device-tests.txt"
status=${PIPESTATUS[0]}
# A run that printed no summary did not test anything; never count it as a pass.
grep -q '^Result: ' "$OUT/device-tests.txt" || { echo "The tests did not run to the end." >&2; status=1; }

adb exec-out screencap -p > "$OUT/screen.png" 2>/dev/null || true

echo "== App screens and Share" | tee -a "$OUT/device-tests.txt"
ui_ok=0 ui_bad=0
ui_result() { # ui_result <name> <0|1> [details]
  if [ "$2" -eq 0 ]; then ui_ok=$((ui_ok + 1)); echo "PASS  $1"; else ui_bad=$((ui_bad + 1)); echo "FAIL  $1"; [ -n "${3:-}" ] && echo "        $3"; fi
}
crashed() { adb logcat -d -b crash 2>/dev/null | grep -q "Process: $PKG"; }
adb logcat -b crash -c 2>/dev/null || true
{
  # Each screen opens (started as the app itself: they are not exported) and does not crash.
  for screen in SettingsActivity AgentsActivity PackagesActivity AboutActivity ScriptsActivity; do
    out=$(adb shell "run-as $PKG am start -W -n $PKG/.$screen" 2>&1)
    sleep 2
    adb exec-out screencap -p > "$OUT/$screen.png" 2>/dev/null || true
    if crashed; then
      ui_result "$screen opens" 1 "$(adb logcat -d -b crash | tail -n 20 | tr '\n' ' ')"
    else
      case "$out" in
        *Error*|*Exception*|*"Permission Denial"*) ui_result "$screen opens" 1 "$out" ;;
        *) ui_result "$screen opens" 0 ;;
      esac
    fi
    adb shell input keyevent 4 # back
    sleep 1
  done

  # Share -> Neko Cafe saves text in ~/downloads.
  adb shell am start -W -n "$PKG/.ReceiveActivity" -a android.intent.action.SEND -t text/plain \
    --es android.intent.extra.TEXT "shared-from-another-app" > /dev/null 2>&1
  sleep 3
  if asapp "cat files/home/downloads/shared-*.txt" 2>/dev/null | grep -q "shared-from-another-app"; then
    ui_result "Share text into ~/downloads" 0
  else
    ui_result "Share text into ~/downloads" 1 "$(asapp "ls -la files/home/downloads" 2>&1)"
  fi
  crashed && ui_result "no crashes" 1 "$(adb logcat -d -b crash | tail -n 30 | tr '\n' ' ')" || ui_result "no crashes" 0
  echo "Screens: $ui_ok passed, $ui_bad failed"
} 2>&1 | tr -d '\r' | tee -a "$OUT/device-tests.txt"
grep -q '^Screens: [0-9]* passed, 0 failed' "$OUT/device-tests.txt" || status=1
exit "$status"
