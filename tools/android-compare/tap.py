#!/usr/bin/env python3
"""tap.py "text"  — taps the dboard keys for each character (iPhone-17 geometry at 3 px/pt, frame top FT px)."""
import subprocess, sys, os
FT = int(os.environ.get("FT", "1495"))
S = 3.0
def pos(ch):
    r1, r2, r3 = "qwertyuiop", "asdfghjkl", "zxcvbnm"
    c = ch.lower()
    if c in r1: return 23.25 + 39.5 * r1.index(c), 73.5
    if c in r2: return 43.0 + 39.5 * r2.index(c), 127.5
    if c in r3: return 82.5 + 39.5 * r3.index(c), 181.5
    if c == " ": return 201.0, 235.5
    if c == "\n": return 349.0, 235.5
    if c == "<": return 372.75, 181.5   # delete
    if c == "^": return 29.25, 181.5    # shift
    if c == "#": return 52.9, 235.5     # 123 / ABC
    raise SystemExit("no key for %r" % ch)
cmds = []
for ch in sys.argv[1]:
    x, y = pos(ch)
    cmds.append("input tap %d %d" % (round(x * S), round(FT + y * S)))
    if len(sys.argv) > 2: cmds.append("sleep %s" % sys.argv[2])
subprocess.run(["adb", "shell", "; ".join(cmds)], check=True)
