#!/usr/bin/env bash
# Opens the app on a running emulator or phone, lets Android's monkey tap around, and fails if the app does not open,
# crashes or freezes. Needs no test code. First written for raga-clock.
# Usage: scripts/device_smoke.sh <apk> <package> [events]     The apk must be signed.
# oscar-release.yml runs it on the release build when Firebase Test Lab can't (scripts/oscar_test_lab.sh); phone-test.yml runs
# it on request. It works the same against an emulator on a laptop or a phone on USB.
set -euo pipefail
apk="$1"; pkg="$2"; events="${3:-400}"
out="${SMOKE_OUT:-smoke}"; mkdir -p "$out"

adb wait-for-device
adb install -r -g "$apk"
adb logcat -c
# Without the flag, monkey gives up on an emulator that has no hardware buttons.
adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER --pct-syskeys 0 1 >/dev/null
# Wait for the app's own first screen, up to a minute on a slow emulator.
opened=0
for _ in $(seq 1 30); do
  sleep 2
  if adb logcat -d | grep "Displayed $pkg/" >/dev/null; then opened=1; break; fi
  if adb logcat -d | grep "Process: $pkg" >/dev/null; then break; fi
done
sleep 3
adb exec-out screencap -p > "$out/first-screen.png" || true

# Random taps, swipes and back presses; no home or power keys, so the app stays in front.
if [ "$opened" = 1 ]; then
  adb shell monkey -p "$pkg" -s 42 --throttle 150 --pct-syskeys 0 --pct-appswitch 0 \
    --ignore-security-exceptions -v "$events" > "$out/monkey.txt" 2>&1 || true
else
  : > "$out/monkey.txt"
fi
adb logcat -d > "$out/logcat.txt"

summary() { echo "$1" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"; }
summary "### Emulator check"
if grep -qE "^// (CRASH|NOT RESPONDING): $pkg" "$out/monkey.txt" ||
  grep -qE "Process: $pkg(,| |$)|ANR in $pkg( |$)" "$out/logcat.txt"; then
  echo "::error::$pkg crashed or froze on the emulator. First lines of the crash:"
  grep -hA25 -E "FATAL EXCEPTION|ANR in $pkg|^// (CRASH|NOT RESPONDING)" "$out/logcat.txt" "$out/monkey.txt" | head -60 || true
  summary "Failed: the app crashed or froze."
  exit 1
fi
if [ "$opened" = 0 ]; then
  echo "::error::$pkg did not show its first screen within a minute on the emulator."
  summary "Failed: the app did not open."
  exit 1
fi
if ! grep -q "Events injected: $events" "$out/monkey.txt"; then
  echo "::error::The emulator check stopped early, so it proves nothing. Last lines:"
  tail -5 "$out/monkey.txt"
  summary "Failed: the check stopped early."
  exit 1
fi
echo "Emulator check passed: $pkg opened and survived $events random taps and swipes."
summary "Passed: the app opened and survived $events random taps and swipes."
