"""Detect every key rectangle in a keyboard screenshot and print it in points.

usage: python3 keys.py shot.png light|dark
"""
import sys
import numpy as np
from meas import load, hscan, vscan, pt, SCALE

KB_TOP = 546 * 3  # keyboard frame (0, 546, 402, 328) pt => px
THEMES = {
    "light": dict(bg=(226, 227, 232), key=(255, 255, 255)),
    "dark": dict(bg=(32, 32, 32), key=(67, 67, 67)),
}


def detect(img, theme, kb_top=KB_TOP, key=None, bg=None):
    """Returns a list of rows; each row is a list of dicts with px edges (l, t, r, b)."""
    KEY = key or THEMES[theme]["key"]
    BG = bg or THEMES[theme]["bg"]
    region = img[kb_top:, :, :]
    d = np.abs(region - np.array(KEY, np.float32)).sum(axis=2)
    mask = d < 12
    frac = mask.sum(axis=1) / mask.shape[1]
    bands, inb = [], False
    for y, f in enumerate(frac):
        if f > 0.25 and not inb:
            inb, start = True, y
        elif f <= 0.25 and inb:
            inb = False
            bands.append((start, y))
    rows = []
    for (b0, b1) in bands:
        ytop = kb_top + b0
        ys = ytop + int((b1 - b0) * 0.22)
        xs = hscan(img, ys, KEY, BG, min_len=12)
        row = []
        for (l, r) in xs:
            row.append(dict(l=l, r=r, t=float(kb_top + b0), b=float(kb_top + b1)))
        rows.append(row)
    return rows


if __name__ == "__main__":
    img = load(sys.argv[1])
    rows = detect(img, sys.argv[2])
    for i, row in enumerate(rows):
        print(f"--- row {i + 1}")
        for k in row:
            print(f"  x {k['l'] / SCALE:8.3f}..{k['r'] / SCALE:8.3f} (w {(k['r'] - k['l']) / SCALE:7.3f})  "
                  f"y(rel kb) {(k['t'] - KB_TOP) / SCALE:7.3f}..{(k['b'] - KB_TOP) / SCALE:7.3f} (h {(k['b'] - k['t']) / SCALE:6.3f})")
