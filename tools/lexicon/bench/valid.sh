#!/bin/bash
# valid.sh — types a list of valid words the lists may lack (names, formal and technical words) and shows which get "corrected"
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
cd "$(dirname "$0")"
D=/sdcard/Android/data/com.therafsh.dboard/files
adb shell am force-stop com.therafsh.dboard
adb push valid_cases.tsv $D/bench_cases.tsv >/dev/null; adb shell rm -f $D/bench_out.tsv; adb logcat -c
adb shell am start -n com.therafsh.dboard/.MainActivity --es bench fa >/dev/null
for i in $(seq 1 30); do adb logcat -d -s dboard-bench:I | grep -q "done" && break; sleep 1; done
adb pull $D/bench_out.tsv valid_out.tsv >/dev/null
python3 - <<'PY'
import io
n=0; hit=0
for ln in io.open("valid_out.tsv",encoding="utf-8"):
    p=ln.rstrip("\n").split("\t")
    p+=[""]*(6-len(p)); n+=1
    if p[5]: hit+=1; print("  replaced:", p[2].strip("«»"), "→", p[5])
print("%d of %d valid words would be replaced on a space"%(hit,n))
PY
