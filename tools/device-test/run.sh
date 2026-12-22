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

asapp() { adb shell "run-as $PKG $*"; }

adb wait-for-device
adb logcat -c || true
trap 'adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true' EXIT

echo "== Installing $APK"
adb install -r "$APK" || exit 1

echo "== Opening the app"
adb shell am start -W -n "$PKG/.MainActivity" || exit 1
for _ in $(seq 1 60); do
  asapp test -x files/usr/bin/pkg && break
  sleep 1
done
sleep 3 # let the first session's shell start

echo "== Copying a local test menu (hello-neko)"
MENU_TMP="$(mktemp -d)"
mkdir -p "$MENU_TMP/packages"
cp -r "$ROOT/tools/neko-repo/packages/hello-neko" "$MENU_TMP/packages/"
bash "$ROOT/tools/neko-repo/build.sh" "$MENU_TMP/packages" "$MENU_TMP/dist" "Device test menu" > /dev/null
tar -cf "$MENU_TMP/menu.tar" -C "$MENU_TMP/dist" .
adb exec-in "run-as $PKG sh -c 'rm -rf files/devmenu && mkdir -p files/devmenu && cd files/devmenu && tar -xf -'" < "$MENU_TMP/menu.tar"
rm -rf "$MENU_TMP"

echo "== Running the tests"
adb exec-in "run-as $PKG sh -c 'cat > files/devtest.sh'" < "$HERE/device-tests.sh"
adb shell "run-as $PKG sh files/devtest.sh $REQUIRE_NODE" 2>&1 | tr -d '\r' | tee "$OUT/device-tests.txt"
status=${PIPESTATUS[0]}

adb exec-out screencap -p > "$OUT/screen.png" 2>/dev/null || true
exit "$status"
