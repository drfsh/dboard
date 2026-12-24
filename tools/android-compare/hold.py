#!/usr/bin/env python3
"""hold.py name x_pt y_pt hold_s shot_delay_s — press and hold a key (design-pt coords, frame top FT px), screenshot while held."""
import subprocess, sys, os, time
FT = int(os.environ.get("FT", "1473"))
name, xp, yp, hold, delay = sys.argv[1], float(sys.argv[2]), float(sys.argv[3]), float(sys.argv[4]), float(sys.argv[5])
x = round(xp * 3); y = round(FT + yp * 3)
p = subprocess.Popen(["adb", "shell", "input", "swipe", str(x), str(y), str(x), str(y), str(int(hold * 1000))])
time.sleep(delay)
png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, check=True).stdout
open(f"/private/tmp/claude-501/s/735753170196/scratchpad/and/{name}.png", "wb").write(png)
p.wait()
print("saved", name)
