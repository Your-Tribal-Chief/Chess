#!/usr/bin/env bash
# Installs the app on the running emulator, plays through every game and collects screenshots.
out="$1"; mkdir -p "$out"
adb logcat -c || true
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put secure immersive_mode_confirmations confirmed || true
timeout 1500 adb shell am instrument -w -r com.tribalchief.offlinearena.test/androidx.test.runner.AndroidJUnitRunner | tee "$out/result.txt"
adb pull /sdcard/Android/data/com.tribalchief.offlinearena/files/shots "$out/" || true
adb logcat -d > "$out/logcat.txt" || true
adb shell dumpsys gfxinfo com.tribalchief.offlinearena > "$out/gfx.txt" || true
grep -q "^OK (" "$out/result.txt"
