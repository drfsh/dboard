#!/bin/bash
# glass-start.sh <out-name> <am-extras...> — fresh start of the pattern page with dboard selected; screenshot after the keyboard settled
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
SC=${SC:-/tmp/dboard-shots}; mkdir -p $SC
OUT=$1; shift
adb shell am force-stop com.therafsh.dboard; sleep 0.6
adb shell ime enable com.therafsh.dboard/.DboardService >/dev/null; adb shell ime set com.therafsh.dboard/.DboardService >/dev/null
adb logcat -c
adb shell am start -n com.therafsh.dboard/.MainActivity "$@" >/dev/null
sleep ${WAIT:-5}
adb exec-out screencap -p > $SC/$OUT.png
adb logcat -d | grep -E "dboard-glass|FATAL EXCEPTION|BadToken" | head -8
