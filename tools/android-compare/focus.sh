#!/bin/bash
# bring the dboard scratch field up with the keyboard showing (night mode state is kept)
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
adb shell am start -n com.therafsh.dboard/.MainActivity ${1:+--es kind $1} >/dev/null
sleep 2.2
adb shell input tap 600 1265
sleep 2
