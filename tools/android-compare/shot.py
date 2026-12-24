#!/usr/bin/env python3
"""shot.py name [kbtop] — screenshot to name.png and compose name_v.png = text field + keyboard (scaled 0.6)."""
import subprocess, sys, os
from PIL import Image
SC = "/private/tmp/claude-501/s/735753170196/scratchpad/and"
name = sys.argv[1]
kt = int(sys.argv[2]) if len(sys.argv) > 2 else 1395
png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, check=True).stdout
open(f"{SC}/{name}.png", "wb").write(png)
im = Image.open(f"{SC}/{name}.png").convert("RGB")
field = im.crop((0, 1090, 1206, 1390))
kb = im.crop((0, kt, 1206, 2622))
w = 1206
out = Image.new("RGB", (w, field.height + kb.height), (255, 0, 255))
out.paste(field, (0, 0)); out.paste(kb, (0, field.height))
out = out.resize((int(w * 0.62), int(out.height * 0.62)), Image.LANCZOS)
out.save(f"{SC}/{name}_v.png")
print(name, out.size)
