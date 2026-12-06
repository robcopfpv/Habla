#!/usr/bin/env bash
# Installs the app on an emulator, taps START, and saves the log so crashes are easy to find.
set -x
APK=app/build/outputs/apk/debug/app-debug.apk
adb install -r "$APK"
adb shell pm grant app.habla android.permission.RECORD_AUDIO
adb logcat -c
adb shell am start -n app.habla/.MainActivity
sleep 8
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
adb pull /sdcard/ui.xml ui.xml
BOUNDS=$(grep -o 'text="START"[^>]*bounds="[^"]*"' ui.xml | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
read X1 Y1 X2 Y2 <<<"$BOUNDS"
adb shell input tap $(( (X1+X2)/2 )) $(( (Y1+Y2)/2 ))
sleep 45
adb shell uiautomator dump /sdcard/ui2.xml >/dev/null
adb pull /sdcard/ui2.xml ui-after-start.xml
adb logcat -d > logcat.txt
echo "===== crashes ====="
grep -A40 -E 'FATAL EXCEPTION|AndroidRuntime' logcat.txt | head -120
echo "===== app log ====="
grep -iE 'habla|AndroidSpeechSource|mlkit|SpeechRecognizer' logcat.txt | tail -60
echo "===== screen text ====="
grep -o 'text="[^"]\+"' ui-after-start.xml
if grep -q 'FATAL EXCEPTION' logcat.txt; then exit 1; fi
