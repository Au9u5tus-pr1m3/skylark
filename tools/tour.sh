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
grep -q "^OK (" shots/result.txt
