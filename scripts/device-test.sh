#!/usr/bin/env bash
# Installs the app on the running emulator, plays through every game and collects screenshots.
out="$1"; mkdir -p "$out"
timeout 60 adb logcat -c || true
timeout 180 adb install -r -g app/build/outputs/apk/debug/app-debug.apk
timeout 180 adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put secure immersive_mode_confirmations confirmed || true
adb shell settings put global hide_error_dialogs 1 || true
timeout 780 adb shell am instrument -w -r com.tribalchief.offlinearena.test/androidx.test.runner.AndroidJUnitRunner > "$out/result.txt"
code=$?
if [ "$code" = 124 ]; then
  echo "Timed out. Main thread:"
  adb root > /dev/null 2>&1; sleep 4
  pid=$(adb shell pidof com.tribalchief.offlinearena | tr -d '\r')
  adb shell debuggerd -b "$pid" 2>/dev/null | head -60
fi
timeout 120 adb pull /sdcard/Android/data/com.tribalchief.offlinearena/files/shots "$out/" || true
timeout 60 adb logcat -d > "$out/logcat.txt" || true
grep -E "INSTRUMENTATION_STATUS: (test|stack)=|^\s+at com.tribal|^OK|FAILURES|Tests run|^Time" "$out/result.txt" | uniq
grep -E "FATAL|AndroidRuntime|ANR in|Process com.tribalchief.*died" "$out/logcat.txt" | head -40
grep -q "^OK (" "$out/result.txt"
