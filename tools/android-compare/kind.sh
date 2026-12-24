#!/bin/bash
# kind.sh <kind> <outname>  — open the scratch field with a given keyboard kind and capture the keyboard region
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
SC=/private/tmp/claude-501/s/735753170196/scratchpad/and
adb shell am start -S -n com.therafsh.dboard/.MainActivity --es kind "$1" >/dev/null
sleep 2.5
adb shell ime set com.therafsh.dboard/.DboardService >/dev/null
sleep 0.5
adb shell input tap 600 1265
sleep 3
adb exec-out screencap -p > $SC/$2.png
