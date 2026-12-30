#!/bin/bash
# Installs the app on the running emulator, runs the tour and collects its pictures and log.
# Everything is copied out as it happens and nothing waits for ever, because the emulator itself sometimes crashes.
mkdir -p shots
adb() { timeout "${T:-60}" "$(which adb)" "$@"; }
# Pop-ups about the emulator's own slow apps would cover this one.
adb shell settings put global hide_error_dialogs 1
# The same screen in fewer pixels, which this machine has to draw without a graphics chip.
adb shell wm size 720x1600; adb shell wm density 280
adb shell 'echo "_ --disable-gpu-rasterization --disable-accelerated-2d-canvas" > /data/local/tmp/webview-command-line'
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
T=1400 adb logcat -v time "*:W" > shots/log.txt &
(while sleep 4; do adb pull /sdcard/Android/data/com.prajwal.skylark/files/shots/. shots/ > /dev/null 2>&1; done) & copying=$!
T=1150 adb shell am instrument -w -e class com.prajwal.skylark.VideoSwipeProbe com.prajwal.skylark.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
sleep 5; kill $copying
adb pull /sdcard/Android/data/com.prajwal.skylark/files/shots/. shots/
cat shots/notes.txt
adb shell true || { echo "The emulator stopped." | tee -a shots/result.txt; exit 1; }

grep -q "^OK (" shots/result.txt
