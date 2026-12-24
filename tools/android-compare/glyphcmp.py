#!/usr/bin/env python3
"""glyphcmp.py ios.png ours.png dark|light  — per-key glyph bbox comparison on the numbers page (3 px/pt, frame top at 0)."""
import sys, numpy as np
from PIL import Image
ios=np.asarray(Image.open(sys.argv[1]).convert("L")).astype(int); our=np.asarray(Image.open(sys.argv[2]).convert("L")).astype(int)
dark=sys.argv[3]=="dark"
M=6.5;G=6;kw=(402-2*M-9*G)/10;pitch=kw+G
rows=[("1234567890",52,"num"),("-/:;()$&@\"",106,"num"),(".,?!'",160,"punct")]
def bbox(a,x0,y0,x1,y1):
    sub=a[y0:y1,x0:x1]
    m=(sub>140) if dark else (sub<110)
    ys,xs=np.nonzero(m)
    if len(xs)==0: return None
    return (xs.min()+x0,ys.min()+y0,xs.max()+x0+1,ys.max()+y0+1)
def key(ch,x,y,w,h=43):
    x0=int((x+2)*3);x1=int((x+w-2)*3);y0=int((y+2)*3);y1=int((y+h-2)*3)
    bi=bbox(ios,x0,y0,x1,y1); bo=bbox(our,x0,y0,x1,y1)
    if bi is None or bo is None: print(ch,"missing",bi,bo); return
    d=[bo[i]-bi[i] for i in range(4)]
    flag="" if max(abs(v) for v in d)<=2 else "  <--"
    print(f"{ch!s:5s} iOS {bi} ours {bo} d(l,t,r,b)={d}{flag}")
for chars,y,kind in rows:
    if kind=="num":
        for i,ch in enumerate(chars): key(ch,M+i*pitch,y,kw)
    else:
        blockW=7*kw+6*G; left=(402-blockW)/2; n=len(chars); w=(blockW-(n-1)*G)/n
        for i,ch in enumerate(chars): key(ch,left+i*(w+G),y,w)
key("#+=",M,160,kw+12); key("ABC",M,214,0.23844*(402-2*M))
