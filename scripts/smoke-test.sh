#!/usr/bin/env bash
# Installs the app on an emulator, tries the offline Spanish download, taps START,
# and saves the log so problems are easy to find.
set -x
APK=app/build/outputs/apk/debug/app-debug.apk
adb install -r "$APK"
adb shell pm grant app.habla android.permission.RECORD_AUDIO
adb logcat -c
adb shell am start -n app.habla/.MainActivity
sleep 8

tap() { # tap the on-screen element whose text is $1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml ui.xml >/dev/null
  read X1 Y1 X2 Y2 <<<"$(grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" ui.xml | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')"
  adb shell input tap $(( (X1+X2)/2 )) $(( (Y1+Y2)/2 ))
}
screen() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml "$1" >/dev/null
  echo "===== screen: $1 ====="
  grep -o 'text="[^"]\+"' "$1"
}

tap "Download offline Spanish"
sleep 20; screen ui-download-20s.xml
sleep 70; screen ui-download-90s.xml
tap "START"
sleep 40; screen ui-after-start.xml

adb logcat -d > logcat.txt
echo "===== crashes ====="
grep -A40 'FATAL EXCEPTION' logcat.txt | head -120
echo "===== app log ====="
grep -E 'AndroidSpeechSource|OfflineSpeechPack|SodaSpeech|ModelDownload' logcat.txt | head -80
if grep -q 'FATAL EXCEPTION' logcat.txt; then exit 1; fi
