#!/usr/bin/env python3
"""fatap.py "text" [delay_s] — taps the Persian letters page (iPhone-17 geometry at 3 px/pt, frame top FT px).
' ' = space, '<' = delete, '|' = pause 0.5 s, '1' = the "۱۲۳" key, 'A' = the "ابج" key."""
import subprocess, sys, os, time
FT = int(os.environ.get("FT", "1473"))
S = 3.0
M, G = 7.5, 6.0
kw = (402 - 2 * M - 10 * G) / 11.0
pitch = kw + G
ROWS = ["ضصثقفغعهخحج", "شسیبلاتنمکگ", "ظطژزرذدپوچ"]   # dboard's arrangement (Gboard-style); iOS has ضصقفغعهخحجچ / … / ظطژزرذدپوث
TOPS = [52, 106, 160]
def pos(ch):
    for r, row in enumerate(ROWS):
        if ch in row:
            i = row.index(ch)
            return (M + i * pitch + kw / 2) * S, FT + (TOPS[r] + 20.67) * S
    if ch == " ": return (105 + 71.5) * S, FT + (214 + 20.67) * S
    if ch == "<": return (M + 10 * pitch + kw / 2) * S, FT + (160 + 20.67) * S
    if ch == "1": return (M + 21.3) * S, FT + (214 + 20.67) * S
    if ch == "A": return (M + 21.3) * S, FT + (214 + 20.67) * S
    return None
text = sys.argv[1]; delay = float(sys.argv[2]) if len(sys.argv) > 2 else 0.18
for ch in text:
    if ch == "|":
        time.sleep(0.5); continue
    p = pos(ch)
    if p is None:
        print("no key for", ch); continue
    subprocess.run(["adb", "shell", "input", "tap", str(round(p[0])), str(round(p[1]))], check=True)
    time.sleep(delay)
