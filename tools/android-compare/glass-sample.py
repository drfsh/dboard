#!/usr/bin/env python3
"""glass-sample.py <dir> <theme> [frame-top-pt] — colours of the keyboard elements over the flat backgrounds captured by
tools/ios-reference/capture_glass.sh (iOS, frame top 539 pt) or glass-batch.sh (Android, frame top 491 pt).
Point list in pt (x, y) on the 402x874 screen (3 px per pt); element -> (x, y)."""
import sys, numpy as np
from PIL import Image
D = sys.argv[1]; theme = sys.argv[2]
FT = float(sys.argv[3]) if len(sys.argv) > 3 else 539.0   # keyboard frame top in pt
PTS = {
 "bar":      (40, FT + 6),
 "rowgap":   (200, FT + 101),
 "dock":     (200, FT + 267),
 "key q":    (20, FT + 52 + 4),
 "key g":    (172, FT + 106 + 4),
 "shift":    (12, FT + 160 + 8),
 "delete":   (392, FT + 160 + 8),
 "123":      (10, FT + 214 + 8),
 "space":    (150, FT + 214 + 8),
 "return":   (385, FT + 214 + 8),
}
BGS = ["ffffff","c0c0c0","808080","404040","000000","ff0000","00ff00","0000ff","ffff00","00ffff","ff00ff"]
def px(im, x, y, r=3):
    a = np.asarray(im).astype(float)
    X = int(round(x*3)); Y = int(round(y*3))
    w = a[Y-r:Y+r+1, X-r:X+r+1].reshape(-1, 3)
    return w.mean(axis=0)
res = {}
for bg in BGS:
    im = Image.open(f"{D}/{theme}_bg_{bg}.png").convert("RGB")
    res[bg] = {k: px(im, *v) for k, v in PTS.items()}
if __name__ == "__main__":
    for k in PTS:
        print(f"--- {theme} {k}")
        for bg in BGS:
            c = res[bg][k]
            print(f"  bg {bg}: {c[0]:6.1f} {c[1]:6.1f} {c[2]:6.1f}")
