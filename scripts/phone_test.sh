#!/usr/bin/env bash
# Swipes words on the real keyboard, on the phone or emulator that adb sees. Pictures and the log go to phone-test/.
#
#   ./gradlew assembleOscarDebug && ./gradlew -p tools/phone-test assembleDebug assembleDebugAndroidTest
#   scripts/phone_test.sh        in the phone's language: Hindi words on a phone in Hindi, else English ones
#   scripts/phone_test.sh hi-IN  sets that language first, only on an emulator
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -n "${1:-}" ]; then
    adb root > /dev/null
    adb wait-for-device
    adb shell "setprop persist.sys.locale $1; setprop sys.boot_completed 0; setprop ctl.restart zygote"
    until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done
    until adb shell pm path android > /dev/null 2>&1; do sleep 2; done
    adb shell input keyevent 82
fi
adb install -r -g app/build/outputs/apk/oscar/debug/*.apk
adb install -r tools/phone-test/app/build/outputs/apk/debug/app-debug.apk
adb install -r tools/phone-test/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
mkdir -p phone-test

# Oscar's screens. Only an emulator lets us open those that other apps may not.
if [ -n "${1:-}" ]; then
    for screen in org.oscar.kb.latin.setup.{SetupActivity,SetupStepsActivity,HomeActivity,PromptHistoryActivity} \
            org.oscar.kb.account.OnlineSettingsActivity helium314.keyboard.settings.SettingsActivity; do
        # until the keyboard is chosen, the settings only show how to choose it
        if [ "${screen##*.}" = SettingsActivity ]; then
            adb shell "ime enable com.oscar.aikeyboard/org.oscar.kb.latin.LatinIME; ime set com.oscar.aikeyboard/org.oscar.kb.latin.LatinIME"
            sleep 2
        fi
        timeout 60 adb shell am start -n "com.oscar.aikeyboard/$screen" > /dev/null
        sleep 4
        adb exec-out screencap -p > "phone-test/${screen##*.}.png"
    done
    adb logcat -d > phone-test/screens.txt
    if grep -A8 -E "FATAL EXCEPTION|Could not instantiate" phone-test/screens.txt; then echo "A screen or library does not start"; broken=1; fi
    adb shell input keyevent HOME
    adb logcat -c
fi

adb shell am instrument -w org.oscar.phonetest.test/androidx.test.runner.AndroidJUnitRunner | tee phone-test/result.txt
adb logcat -d > phone-test/log.txt
for picture in keyboard word; do adb pull "/sdcard/Download/$picture.png" phone-test/ || true; done
grep -E "PHONETEST *: (PHONE|TAPS|SWIPE|MEMORY|RESULT)" phone-test/log.txt | sed 's/.*PHONETEST *: //' || true
grep -q "^OK (" phone-test/result.txt && [ -z "${broken:-}" ]
