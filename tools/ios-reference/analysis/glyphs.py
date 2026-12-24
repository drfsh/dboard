"""Glyph bounding boxes inside each key (light theme: dark glyph on white key; dark theme: light glyph on grey key).

usage: python3 glyphs.py shot.png light|dark
"""
import sys
import numpy as np
from meas import load, SCALE, runs
from keys import detect, KB_TOP, THEMES

LABELS = [list("QWERTYUIOP"), list("ASDFGHJKL"), ["shift"] + list("ZXCVBNM") + ["del"], ["123", "space", "return"]]


def bbox(crop, fg, bg, thr=0.5):
    """Sub-pixel bbox of the pixels closer to fg than bg. crop: HxWx3."""
    fg = np.asarray(fg, np.float32)
    bg = np.asarray(bg, np.float32)
    d = fg - bg
    cov = np.clip(((crop - bg) @ d) / float(d @ d), 0, 1)
    rows = cov.max(axis=1)
    cols = cov.max(axis=0)

    def span(profile):
        idx = np.where(profile >= thr)[0]
        if len(idx) == 0:
            return None
        i, j = idx[0], idx[-1]
        left = i - (profile[i - 1] if i > 0 else 0)
        right = (j + 1) + (profile[j + 1] if j + 1 < len(profile) else 0)
        return float(left), float(right)

    return span(cols), span(rows), cov


if __name__ == "__main__":
    img = load(sys.argv[1])
    theme = sys.argv[2]
    T = THEMES[theme]
    glyph = (0, 0, 0) if theme == "light" else (255, 255, 255)
    rows = detect(img, theme)
    for ri, row in enumerate(rows):
        for ki, k in enumerate(row):
            label = LABELS[ri][ki] if ri < len(LABELS) and ki < len(LABELS[ri]) else "?"
            l, r, t, b = int(round(k["l"])), int(round(k["r"])), int(round(k["t"])), int(round(k["b"]))
            # shrink to avoid the rounded corners / edges
            pad = 14
            crop = img[t + pad:b - pad, l + pad:r - pad]
            xs, ys, _ = bbox(crop, glyph, T["key"])
            if xs is None:
                print(f"{label:6s} (no glyph)")
                continue
            gx0, gx1 = xs[0] + l + pad, xs[1] + l + pad
            gy0, gy1 = ys[0] + t + pad, ys[1] + t + pad
            kw, kh = (r - l), (b - t)
            print(f"{label:6s} glyph x[{(gx0 - l) / SCALE:6.2f},{(gx1 - l) / SCALE:6.2f}] w={(gx1 - gx0) / SCALE:5.2f}  "
                  f"y[{(gy0 - t) / SCALE:6.2f},{(gy1 - t) / SCALE:6.2f}] h={(gy1 - gy0) / SCALE:5.2f} "
                  f"| key w={kw / SCALE:6.2f} h={kh / SCALE:5.2f} | center dx={((gx0 + gx1) / 2 - (l + r) / 2) / SCALE:+5.2f} "
                  f"baseline(bottom)-from-key-top={(gy1 - t) / SCALE:5.2f}")
