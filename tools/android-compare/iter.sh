#!/bin/bash
# build → install → select dboard → open the scratch field → screenshot ($1 = output name)
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
SC=/private/tmp/claude-501/s/735753170196/scratchpad/and
cd "$(dirname "$0")/../.." || exit 1
out=$(./gradlew assembleDebug --console=plain 2>&1)
if echo "$out" | grep -qE "^e:|FAILED"; then echo "$out" | grep -E "^e:|error:|What went wrong" -A2 | head -30; exit 1; fi
adb install -r app/build/outputs/apk/debug/app-debug.apk >/dev/null || exit 1
adb shell ime enable com.therafsh.dboard/.DboardService >/dev/null
adb shell ime set com.therafsh.dboard/.DboardService >/dev/null
adb logcat -c
adb shell am start -n com.therafsh.dboard/.MainActivity >/dev/null
sleep 3
adb shell input tap 600 1265
sleep 2.5
adb exec-out screencap -p > $SC/${1:-shot}.png
adb logcat -d | grep -E "dboard|FATAL" | grep -v -E "AppsFilter|Carrier|Ims|AiAi" | tail -8
