#!/bin/bash
# Installs the app on the running emulator, runs the tour and collects its pictures and log.
mkdir -p shots
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w com.prajwal.skylark.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
adb logcat -d -v brief "*:W" | tail -n 3000 > shots/log.txt
adb pull /sdcard/Android/data/com.prajwal.skylark/files/shots/. shots/
adb exec-out screencap -p > shots/last.png

# Then the shrunk release build, which is what a phone gets, in dark mode.
adb shell cmd uimode night yes
adb install -r app/build/outputs/apk/release/app-release.apk
adb logcat -c
adb shell am start -W -n com.prajwal.skylark/.MainActivity
sleep 40
adb exec-out screencap -p > shots/9-release.png
# Close and reopen: the posts just looked at should be gone from the top.
adb shell am force-stop com.prajwal.skylark
adb shell am start -W -n com.prajwal.skylark/.MainActivity
sleep 30
adb exec-out screencap -p > shots/9-reopened.png
adb logcat -d -v brief "*:E" | tail -n 500 > shots/release-log.txt
adb shell pidof com.prajwal.skylark || exit 1
! grep -q "FATAL EXCEPTION" shots/release-log.txt || exit 1
grep -q "^OK (" shots/result.txt
