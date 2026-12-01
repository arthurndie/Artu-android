#!/usr/bin/env bash
# Starts Artu on the CI emulator and checks it opens without crashing. Screenshots + log go to ./shots.
set -u
mkdir -p shots
APK=$(ls apk/*.apk | head -1)
adb install -r -g "$APK"
adb logcat -c
adb shell am start -W -n com.hfatech.artu/.MainActivity
sleep 15
adb exec-out screencap -p > shots/1-start.png
# Try the next screen of the welcome steps, then Artu's Settings/chat if reachable (taps on the lower part of the screen)
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am start -W -n com.hfatech.artu/.MainActivity; sleep 5
adb exec-out screencap -p > shots/2-again.png
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "Hello Artu" -n com.hfatech.artu/.MainActivity; sleep 6
adb exec-out screencap -p > shots/3-share.png
PID=$(adb shell pidof com.hfatech.artu | tr -d '\r' || true)
adb logcat -d -b crash > shots/crash.txt 2>/dev/null || true
adb logcat -d | grep -E "AndroidRuntime|FATAL|hfatech|Artu" | tail -300 > shots/logcat.txt || true
cat shots/crash.txt
if [ -z "$PID" ] || grep -q "FATAL EXCEPTION" shots/crash.txt; then
  echo "::error::Artu crashed or is not running after start"
  exit 1
fi
echo "Artu is running (pid $PID)"
