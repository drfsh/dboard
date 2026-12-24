#!/bin/bash
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
cd /private/tmp/claude-501/s/735753170196/scratchpad/and
while read -r name x y; do
  [ -z "$name" ] && continue
  ./hold.py acc_$name $x $y 2.6 1.5 >/dev/null </dev/null; sleep 0.8
done
