"""Contact sheet of keyboard crops: python3 montage.py out.png scale cols in1.png in2.png ... (crop = keyboard area only)"""
import sys
from PIL import Image, ImageDraw
out, scale, cols = sys.argv[1], float(sys.argv[2]), int(sys.argv[3])
files = sys.argv[4:]
tiles = []
for f in files:
    im = Image.open(f).convert("RGB").crop((0, 1630, 1206, 2622))
    w, h = int(im.width * scale), int(im.height * scale)
    tiles.append((f, im.resize((w, h), Image.LANCZOS)))
rows = (len(tiles) + cols - 1) // cols
tw, th = tiles[0][1].size
sheet = Image.new("RGB", (cols * (tw + 8) + 8, rows * (th + 26) + 8), (90, 90, 90))
d = ImageDraw.Draw(sheet)
for i, (f, t) in enumerate(tiles):
    x, y = 8 + (i % cols) * (tw + 8), 8 + (i // cols) * (th + 26)
    d.text((x, y), f.split("/")[-1], fill=(255, 255, 255))
    sheet.paste(t, (x, y + 16))
sheet.save(out)
print(out, sheet.size)
