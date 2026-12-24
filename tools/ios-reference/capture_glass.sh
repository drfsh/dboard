#!/bin/bash
# Captures the keyboard over flat / striped / edge app backgrounds (translucency study) in light + dark.
# usage: tools/ios-reference/capture_glass.sh <outdir>   (the single iPhone 17 / iOS 26.5 simulator must be booted)
set -uo pipefail
cd "$(dirname "$0")"
OUT="$1"; mkdir -p "$OUT"

shot() {  # name, bg-hex-or-"" , launch args...
  local name="$1" bg="$2"; shift 2
  for try in 1 2 3 4; do
    WAIT=4.5 ./launch.sh "$OUT/$name.png" "$@" >/dev/null 2>&1
    # the keyboard is there when the dock pixel differs from the flat background (stripe / edge shots: from pure black / white)
    if python3 - "$OUT/$name.png" "$bg" <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB")
p = im.getpixel((600, 2575))
bg = sys.argv[2]
if bg:
    ref = tuple(int(bg[i:i+2], 16) for i in (0, 2, 4))
    sys.exit(0 if max(abs(p[i] - ref[i]) for i in range(3)) > 6 else 1)
sys.exit(0 if p not in ((255, 255, 255), (0, 0, 0)) else 1)
PY
    then echo "ok   $name"; return 0; fi
  done
  echo "FAIL $name"
}

for theme in light dark; do
  for bg in ffffff c0c0c0 808080 404040 000000 ff0000 00ff00 0000ff ffff00 00ffff ff00ff; do
    shot ${theme}_bg_$bg $bg -style $theme -bg $bg -autocap none
  done
  shot ${theme}_stripes "" -style $theme -stripes 1 -autocap none
  shot ${theme}_edge "" -style $theme -edge 1 -autocap none
done
