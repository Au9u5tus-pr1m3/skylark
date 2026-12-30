#!/bin/bash
# Installs the app on the running emulator, runs one part of the tour (tour or shorts) and collects its pictures and log.
# Everything is copied out as it happens and nothing waits for ever, because the emulator itself sometimes crashes.
mkdir -p shots
case $1 in shorts) tests=com.prajwal.skylark.TourTest#shorts;; *) tests=com.prajwal.skylark.TourTest#tour,com.prajwal.skylark.SiteVideoTest;; esac
adb() { timeout "${T:-60}" "$(which adb)" "$@"; }
# Pop-ups about the emulator's own slow apps would cover this one.
adb shell settings put global hide_error_dialogs 1
# Android explains full screen the first time any app uses it, over the top of everything.
adb shell settings put secure immersive_mode_confirmations confirmed
# The same screen in fewer pixels, which this machine has to draw without a graphics chip.
adb shell wm size 720x1600; adb shell wm density 280
adb shell 'echo "_ --disable-gpu-rasterization --disable-accelerated-2d-canvas" > /data/local/tmp/webview-command-line'
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
T=1900 adb logcat -v time "*:W" > shots/log.txt &
(while sleep 4; do adb pull /sdcard/Android/data/com.prajwal.skylark/files/shots/. shots/ > /dev/null 2>&1; done) & copying=$!
T=1650 adb shell am instrument -w -e class $tests com.prajwal.skylark.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
sleep 5; kill $copying
adb pull /sdcard/Android/data/com.prajwal.skylark/files/shots/. shots/
cat shots/notes.txt
[ "$1" = shorts ] && { grep -q "^OK (" shots/result.txt; exit; }
adb shell true || { echo "The emulator stopped." | tee -a shots/result.txt; exit 1; }

# Then the shrunk release build, which is what a phone gets, in dark mode and with YouTube's real player.
tap() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null
  set -- $(adb exec-out cat /sdcard/ui.xml | tr '>' '\n' | grep -F "$1" | head -1 | grep -o 'bounds="[^"]*"' | tr -c '0-9\n' ' ')
  [ -n "$4" ] && adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
picture() { adb exec-out screencap -p > "shots/$1.png"; }
adb shell cmd uimode night yes
adb install -r app/build/outputs/apk/release/app-release.apk
T=400 adb logcat -v time "*:W" > shots/release-log.txt &
adb shell am start -W -n com.prajwal.skylark/.MainActivity
sleep 40; tap 'text="Close app"'; sleep 2; picture 30-release
adb shell input swipe 300 1130 320 460 400; sleep 6; picture 31-release-next
tap 'Topics. Showing'; sleep 2; picture 32-release-topics
tap 'text="Learn"'; sleep 14; picture 33-release-youtube
tap 'Topics. Showing'; sleep 2; tap 'text="Shorts"'; sleep 14; picture 34-release-short
adb shell input swipe 300 900 320 260 250; sleep 7; picture 35-release-short-next
tap 'text="Games"'; sleep 12; picture 36-release-games
# Close and reopen: the posts just looked at should be gone from the top.
adb shell am force-stop com.prajwal.skylark
adb shell am start -W -n com.prajwal.skylark/.MainActivity
sleep 30; picture 37-reopened
adb shell pidof com.prajwal.skylark || exit 1
! grep "ANR in com.prajwal" shots/log.txt shots/release-log.txt || exit 1
! grep -q "FATAL EXCEPTION" shots/release-log.txt || exit 1
grep -q "^OK (" shots/result.txt
