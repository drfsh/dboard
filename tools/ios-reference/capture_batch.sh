#!/bin/bash
# Captures the static keyboard variants (no touch input needed) in light + dark.
# usage: tools/ios-reference/capture_batch.sh <outdir>
# The first launch after an install sometimes shows no keyboard, so every shot is verified and retried.
set -uo pipefail
cd "$(dirname "$0")"
OUT="$1"; mkdir -p "$OUT"

shot() {  # name, launch args...
  local name="$1"; shift
  for try in 1 2 3; do
    WAIT=4.5 ./launch.sh "$OUT/$name.png" "$@" >/dev/null 2>&1
    if python3 - "$OUT/$name.png" <<'EOF'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB")
p = im.getpixel((600, 2575))
sys.exit(0 if p not in ((255, 255, 255), (0, 0, 0)) else 1)
EOF
    then echo "ok   $name"; return 0; fi
  done
  echo "FAIL $name"
}

for theme in light dark; do
  shot ${theme}_lower        -style $theme -autocap none
  shot ${theme}_numbers      -style $theme -kbtype numbers
  shot ${theme}_email        -style $theme -kbtype email -autocap none
  shot ${theme}_url          -style $theme -kbtype url
  shot ${theme}_numberpad    -style $theme -kbtype number
  shot ${theme}_phone        -style $theme -kbtype phone
  shot ${theme}_namephone    -style $theme -kbtype namephone
  shot ${theme}_decimal      -style $theme -kbtype decimal
  shot ${theme}_twitter      -style $theme -kbtype twitter -autocap none
  shot ${theme}_websearch    -style $theme -kbtype websearch -autocap none
  for ret in go search send done next join route google yahoo emergency continue; do
    shot ${theme}_ret_$ret   -style $theme -ret $ret -autocap none
  done
done
