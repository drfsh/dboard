#!/bin/bash
# glass-batch.sh <outdir> [extra am args...] — flat backgrounds + stripes + edge for the current night mode; files <theme>_bg_<hex>.png etc.
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
OUT=$1; shift
mkdir -p $OUT
night=$(adb shell cmd uimode night | grep -o "yes\|no\|auto")
theme=light; [ "$night" = "yes" ] && theme=dark
one() {  # name pattern
  adb shell am force-stop com.therafsh.dboard; sleep 0.5
  adb shell ime enable com.therafsh.dboard/.DboardService >/dev/null; adb shell ime set com.therafsh.dboard/.DboardService >/dev/null
  adb shell am start -n com.therafsh.dboard/.MainActivity --es pattern $2 "${@:3}" >/dev/null
  sleep ${WAIT:-5}
  adb exec-out screencap -p > $OUT/${theme}_$1.png
}
for bg in ffffff c0c0c0 808080 404040 000000 ff0000 00ff00 0000ff ffff00 00ffff ff00ff; do one bg_$bg flat:$bg "$@"; done
one stripes stripes "$@"
one edge edge "$@"
echo "$theme done"
