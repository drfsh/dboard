"""Measurement helpers for the iOS keyboard reference screenshots.

Everything works on full-resolution simulator PNGs (1206x2622 for an iPhone 17 = 3 px per point).
Edges are located with sub-pixel precision from the anti-aliased coverage of the edge pixels.
"""
import numpy as np
from PIL import Image

SCALE = 3.0  # px per pt on the iPhone 17 reference


def load(path):
    return np.array(Image.open(path).convert("RGB")).astype(np.float32)


def coverage(line, fg, bg):
    """0..1 per pixel: how much of the pixel is `fg` rather than `bg` (projection on the fg-bg axis)."""
    fg = np.asarray(fg, np.float32)
    bg = np.asarray(bg, np.float32)
    d = fg - bg
    return np.clip(((line - bg) @ d) / float(d @ d), 0.0, 1.0)


def runs(cov, thr=0.5, min_len=3):
    """Sub-pixel (left, right) edges of every run where coverage >= thr."""
    inside = cov >= thr
    n = len(cov)
    out = []
    i = 0
    while i < n:
        if inside[i]:
            j = i
            while j + 1 < n and inside[j + 1]:
                j += 1
            left = i - (cov[i - 1] if i > 0 else 0.0)
            right = (j + 1) + (cov[j + 1] if j + 1 < n else 0.0)
            if j - i + 1 >= min_len:
                out.append((float(left), float(right)))
            i = j + 1
        else:
            i += 1
    return out


def hscan(img, y, fg, bg, x0=0, x1=None, thr=0.5, min_len=3):
    x1 = x1 or img.shape[1]
    return [(a + x0, b + x0) for a, b in runs(coverage(img[int(y), x0:x1], fg, bg), thr, min_len)]


def vscan(img, x, fg, bg, y0=0, y1=None, thr=0.5, min_len=3):
    y1 = y1 or img.shape[0]
    return [(a + y0, b + y0) for a, b in runs(coverage(img[y0:y1, int(x)], fg, bg), thr, min_len)]


def pt(v):
    return round(v / SCALE, 3)
