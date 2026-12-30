#!/bin/bash
# Installs the app on the running emulator, runs the tour and collects its pictures and log.
mkdir -p shots
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
timeout 1000 adb shell am instrument -w com.prajwal.skylark.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
adb logcat -d -v brief "*:W" | tail -n 3000 > shots/log.txt
adb pull /sdcard/Android/data/com.prajwal.skylark/files/shots/. shots/
cat shots/notes.txt

# Then the shrunk release build, which is what a phone gets, in dark mode and with YouTube's real player.
tap() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null
  set -- $(adb exec-out cat /sdcard/ui.xml | tr '>' '\n' | grep -F "$1" | head -1 | grep -o 'bounds="[^"]*"' | tr -c '0-9\n' ' ')
  [ -n "$4" ] && adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
adb shell cmd uimode night yes
adb install -r app/build/outputs/apk/release/app-release.apk
adb logcat -c
adb shell am start -W -n com.prajwal.skylark/.MainActivity
sleep 40
adb exec-out screencap -p > shots/30-release.png
adb shell input swipe 500 1700 500 700 120; sleep 5
adb exec-out screencap -p > shots/31-release-next.png
tap 'Topics. Showing'; sleep 2
adb exec-out screencap -p > shots/32-release-topics.png
tap 'text="Learn"'; sleep 14
adb exec-out screencap -p > shots/33-release-youtube.png
# Close and reopen: the posts just looked at should be gone from the top.
adb shell am force-stop com.prajwal.skylark
adb shell am start -W -n com.prajwal.skylark/.MainActivity
sleep 30
adb exec-out screencap -p > shots/34-reopened.png
adb logcat -d -v brief "*:W" | grep -v "^W/System\b" | tail -n 1500 > shots/release-log.txt
adb shell pidof com.prajwal.skylark || exit 1
! grep -q "FATAL EXCEPTION" shots/release-log.txt || exit 1
grep -q "^OK (" shots/result.txt
