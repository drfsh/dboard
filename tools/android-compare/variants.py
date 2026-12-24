#!/usr/bin/env python3
"""variants.py kind:iosname [...]  — capture each kind from the emulator and put it next to the iOS still."""
import subprocess, sys, numpy as np
from PIL import Image, ImageDraw
SC="/private/tmp/claude-501/s/735753170196/scratchpad/and"
REF="/private/tmp/claude-501/s/735753170196/scratchpad/ref/batch"
theme=sys.argv[1]
pairs=[a.split(":") for a in sys.argv[2:]]
tiles=[]
for kind,ios in pairs:
    subprocess.run([f"{SC}/kind.sh",kind,f"v_{kind}"],check=True)
    full=Image.open(f"{SC}/v_{kind}.png").convert("RGB")
    ref=Image.open(f"{REF}/{theme}_{ios}.png").convert("RGB")
    pad = kind in ("number","decimal","phone")
    h = 908 if pad else 984
    ft_ref = 2622-h
    ours_top = 2478-h
    a=ref.crop((0,ft_ref-20,1206,2622)); b=full.crop((0,ours_top-20,1206,ours_top-20+a.height))
    t=Image.new("RGB",(1206*2+10,a.height),(255,0,255)); t.paste(a,(0,0)); t.paste(b,(1216,0))
    t=t.resize((t.width//2,t.height//2),Image.LANCZOS)
    d=ImageDraw.Draw(t); d.text((4,2),kind,fill=(255,0,0))
    tiles.append(t)
H=sum(t.height+6 for t in tiles); W=tiles[0].width
out=Image.new("RGB",(W,H),(255,0,255)); y=0
for t in tiles: out.paste(t,(0,y)); y+=t.height+6
out.save(f"{SC}/variants_out.png"); print(out.size)
