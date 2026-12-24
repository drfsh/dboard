#!/usr/bin/env python3
"""facmp.py ios.png ios_row1_top_px ours.png light|dark out.png [letters|numbers|symbols]
Compares a page of the Persian keyboard: aligns the two screenshots on the top edge of the first key row, prints per-key
glyph bounding-box differences (pt, ours minus iOS) and writes a side-by-side image (iOS | ours | amplified difference)."""
import sys, numpy as np
from PIL import Image
ios = Image.open(sys.argv[1]).convert("RGB"); ift = int(sys.argv[2])
ours = Image.open(sys.argv[3]).convert("RGB")
dark = len(sys.argv) > 4 and sys.argv[4] == "dark"
out = sys.argv[5] if len(sys.argv) > 5 else None
page = sys.argv[6] if len(sys.argv) > 6 else "letters"
S = 3.0
ROWS = [52, 106, 160, 214]
KH = 41.33
M, G = 7.5, 6
W = 402.0

def find_row1_top(im):
    a = np.asarray(im.convert("L")).astype(int)
    x = int(round((M + 29.7 / 2) * S))
    col = a[:, x]
    key = 61 if dark else 255
    for y in range(1300, a.shape[0] - 60):
        if abs(col[y] - key) <= 2 and abs(col[y + 20] - key) <= 12 and abs(col[y - 4] - key) > 6:
            return y
    return None

keys = []   # (label, x, y_rel_row1, w)
if page == "letters":
    kw = (W - 2 * M - 10 * G) / 11.0; pitch = kw + G
    # the iOS arrangement (dboard moved ث to row 1 and چ to row 3 on request: compare those two keys by hand)
    for r, row in enumerate(["ضصقفغعهخحجچ", "شسیبلاتنمکگ", "ظطژزرذدپوث"]):
        for i, ch in enumerate(row):
            keys.append((ch, M + i * pitch, ROWS[r] - ROWS[0], kw))
    keys.append(("del", M + 10 * pitch, ROWS[2] - ROWS[0], kw))
else:
    kw = (W - 2 * M - 9 * G) / 10.0; pitch = kw + G
    r1 = "۱۲۳۴۵۶۷۸۹۰" if page == "numbers" else "[]{}#٪^*+="
    r2 = ["-", "/", ":", "؛", "(", ")", "$", "@", "«", "»"] if page == "numbers" else ["_", "\\", "|", "~", "<", ">", "&", "•", "'", '"']
    for i, ch in enumerate(r1):
        keys.append((ch, M + i * pitch, 0, kw))
    for i, ch in enumerate(r2):
        keys.append((ch, M + i * pitch, ROWS[1] - ROWS[0], kw))
    side = 44.33; b0 = M + side + 14.33; pw = ((W - 2 * b0) - 4 * G) / 5
    for i, ch in enumerate([".", "،", "؟", "!", "٫"]):
        keys.append((ch, b0 + i * (pw + G), ROWS[2] - ROWS[0], pw))
    keys.append(("side1", M, ROWS[2] - ROWS[0], side)); keys.append(("del", W - M - side, ROWS[2] - ROWS[0], side))
# bottom row (all pages)
keys.append(("mode", M, ROWS[3] - ROWS[0], 42.67)); keys.append(("emoji", 56.17, ROWS[3] - ROWS[0], 43.33))
keys.append(("mark", 253.83, ROWS[3] - ROWS[0], 42.67)); keys.append(("return", 302.5, ROWS[3] - ROWS[0], 92.0))

oft = find_row1_top(ours)
print("iOS row1 top", ift, "ours", oft)
A = np.asarray(ios.convert("L")).astype(int)
B = np.asarray(ours.convert("L")).astype(int)

def bbox(a, top, x0, y0, x1, y1):
    sub = a[top + int(round(y0 * S)): top + int(round(y1 * S)), int(round(x0 * S)): int(round(x1 * S))]
    m = (sub > 150) if dark else (sub < 110)
    ys, xs = np.nonzero(m)
    if len(xs) == 0:
        return None
    return (xs.min() / S + x0, ys.min() / S + y0, (xs.max() + 1) / S + x0, (ys.max() + 1) / S + y0)

print("%-6s %7s %7s %7s %7s   (ours - iOS, pt; glyph bbox inside each key, relative values)" % ("key", "dL", "dT", "dR", "dB"))
tot = []
for ch, x, y, w in keys:
    x0 = x + 1.5; x1 = x + w - 1.5; y0 = y + 1.5; y1 = y + KH - 1.5
    b1 = bbox(A, ift, x0, y0, x1, y1); b2 = bbox(B, oft, x0, y0, x1, y1)
    if b1 is None or b2 is None:
        print("%-6s missing iOS=%s ours=%s" % (ch, b1 is not None, b2 is not None)); continue
    d = [b2[k] - b1[k] for k in range(4)]
    tot.append(d)
    flag = "  <<<" if max(abs(v) for v in d) > 1.6 else ""
    print("%-6s %7.2f %7.2f %7.2f %7.2f   iOS w=%.1f h=%.1f ours w=%.1f h=%.1f%s" % (
        ch, d[0], d[1], d[2], d[3], b1[2] - b1[0], b1[3] - b1[1], b2[2] - b2[0], b2[3] - b2[1], flag))
t = np.array(tot)
print("mean d (L,T,R,B):", np.round(t.mean(axis=0), 2), " mean |d|:", np.round(np.abs(t).mean(axis=0), 2))

h = int((ROWS[3] + KH + 8 - ROWS[0] + 8) * S)
y0i = ift - int(8 * S); y0o = oft - int(8 * S)
ci = ios.crop((0, y0i, 1206, y0i + h)); co = ours.crop((0, y0o, 1206, y0o + h))
diff = Image.fromarray(np.clip(128 + (np.asarray(co.convert("L")).astype(int) - np.asarray(ci.convert("L")).astype(int)) * 2, 0, 255).astype("uint8")).convert("RGB")
sheet = Image.new("RGB", (1206 * 3 + 20, h), (255, 0, 255))
sheet.paste(ci, (0, 0)); sheet.paste(co, (1216, 0)); sheet.paste(diff, (2432, 0))
if out:
    sheet.save(out); print("wrote", out, sheet.size)
