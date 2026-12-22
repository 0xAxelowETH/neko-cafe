#!/usr/bin/env bash
# Takes the screenshots in docs/screenshots: installs Neko Cafe on an emulator (adb), types
# commands into its terminal like a user would, and captures the screen after each scene.
#
# Usage: tools/device-test/screenshots.sh <app-debug.apk> [output folder]
set -uo pipefail

APK="${1:?path to the debug APK}"
OUT="${2:-screenshots}"
PKG=com.nekocafe.terminal
mkdir -p "$OUT"

asapp() { adb shell "run-as $PKG sh -c '$1'"; }

# Types text into the focused terminal (no single quotes in the text), then Enter.
type_line() {
  local text="${1// /%s}"
  adb shell "input text '$text'"
  adb shell input keyevent 66
}

# Waits until a file exists in the app's folder (an install finished), up to $2 seconds.
wait_for() {
  for _ in $(seq 1 "${2:-300}"); do
    asapp "test -e files/$1" && return 0
    sleep 1
  done
  echo "timed out waiting for $1" >&2
  return 1
}

shot() {
  sleep "${2:-2}"
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "captured $1"
}

adb wait-for-device
adb install -r "$APK" || exit 1
adb shell settings put system screen_off_timeout 1800000
adb shell am start -W -n "$PKG/.MainActivity" || exit 1
wait_for usr/bin/pkg 60 || exit 1
shot 01-welcome 6

type_line "clear"
type_line "neko"
shot 02-neko 3

type_line "clear"
type_line "pkg update && pkg install -y python git"
wait_for usr/bin/git 600 || exit 1
sleep 3
type_line "python3 --version && git --version"
shot 03-pkg-install 4

type_line "clear"
type_line "pkg install -y htop vim"
wait_for usr/bin/vim 600 || exit 1
sleep 2
type_line "htop"
shot 04-htop 4
adb shell input text q

type_line "clear"
type_line "neko agent"
shot 05-agents 6
