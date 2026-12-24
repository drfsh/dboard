#!/bin/bash
# run.sh [fa|en] — pushes bench_cases.tsv to the emulator, runs the benchmark in the app and scores bench_out.tsv
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
cd "$(dirname "$0")"
D=/sdcard/Android/data/com.therafsh.dboard/files
adb shell am force-stop com.therafsh.dboard
adb shell mkdir -p $D >/dev/null 2>&1
adb push bench_cases.tsv $D/bench_cases.tsv >/dev/null
adb shell rm -f $D/bench_out.tsv; adb logcat -c
adb shell am start -n com.therafsh.dboard/.MainActivity --es bench ${1:-fa} ${2:+--es tune "$2"} >/dev/null
for i in $(seq 1 60); do adb logcat -d -s dboard-bench:I | grep -q "done" && break; sleep 2; done
adb logcat -d -s dboard-bench:I | tail -2
adb pull $D/bench_out.tsv bench_out.tsv >/dev/null && python3 score.py bench_cases.tsv bench_out.tsv
