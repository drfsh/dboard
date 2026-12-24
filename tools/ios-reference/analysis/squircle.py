"""Corner models: circular arc and Figma-style 'continuous' corner (corner smoothing), used to fit measured profiles."""
import math
import numpy as np


def _bez(p0, p1, p2, p3, n=60):
    t = np.linspace(0, 1, n)[:, None]
    return ((1 - t) ** 3) * p0 + 3 * ((1 - t) ** 2) * t * p1 + 3 * (1 - t) * (t ** 2) * p2 + (t ** 3) * p3


def corner_points(r, s, n=60):
    """Top-left corner outline, origin at the corner of the bounding box, +x right, +y down.
    Starts on the top edge at x=p and ends on the left edge at y=p. s = corner smoothing (0 = circle, 0.6 = iOS-ish)."""
    if s <= 1e-6:
        th = np.linspace(math.pi * 1.5, math.pi, n * 2)  # from top (x=r,y=0) to left (x=0,y=r)
        return np.stack([r + r * np.cos(th), r + r * np.sin(th)], axis=1)
    p = r * (1 + s)
    arc_measure = 90 * (1 - s)
    arc_len = math.sin(math.radians(arc_measure / 2)) * r * math.sqrt(2)
    alpha = (90 - arc_measure) / 2
    p3p4 = r * math.tan(math.radians(alpha / 2))
    beta = 45 * s
    c = p3p4 * math.cos(math.radians(beta))
    d = c * math.tan(math.radians(beta))
    b = (p - arc_len - c - d) / 3
    a = 2 * b
    # Work on the top-right corner in figma-squircle convention, then mirror to top-left.
    # top-right corner, origin top-right of bbox; path goes from (-p, 0) clockwise to (0, p)
    P0 = np.array([-p, 0.0])
    P1 = np.array([-p + a, 0.0])
    P2 = np.array([-p + a + b, 0.0])
    P3 = np.array([-p + a + b + c, d])
    seg1 = _bez(P0, P1, P2, P3, n)
    # arc
    cx, cy = -r, r  # arc center (top-right corner with radius r)
    ang0 = math.radians(-90 + (90 - arc_measure) / 2)
    ang1 = math.radians(0 - (90 - arc_measure) / 2)
    th = np.linspace(ang0, ang1, n)
    seg2 = np.stack([cx + r * np.cos(th), cy + r * np.sin(th)], axis=1)
    Q3 = np.array([0.0, p])
    Q2 = np.array([0.0, p - a])
    Q1 = np.array([0.0, p - a - b])
    Q0 = np.array([-d, p - a - b - c])
    seg3 = _bez(Q0, Q1, Q2, Q3, n)
    pts = np.concatenate([seg1, seg2, seg3])
    # mirror x so it becomes the top-left corner: x' = -x
    pts[:, 0] = -pts[:, 0]
    return pts  # runs from top edge (x=p,y=0) to left edge (x=0,y=p)


def x_at_dy(pts, dy):
    """x offset of the outline at depth dy below the top edge (interpolated; pts ordered by increasing y after the first segment)."""
    ys = pts[:, 1]
    xs = pts[:, 0]
    # outline y is non-decreasing along the path
    return float(np.interp(dy, ys, xs, left=xs[0], right=0.0))
