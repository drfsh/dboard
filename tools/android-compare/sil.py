#!/usr/bin/env python3
"""sil.py ios.png ios_frame_top_px android.png android_frame_top_px cx_pt rowidx — compare callout silhouettes (dark)."""
import sys, numpy as np
from PIL import Image
ios=np.asarray(Image.open(sys.argv[1]).convert("RGB")).astype(int); ift=int(sys.argv[2])
an=np.asarray(Image.open(sys.argv[3]).convert("RGB")).astype(int); aft=int(sys.argv[4])
cx=float(sys.argv[5]); rowtop=[52,106,160,214][int(sys.argv[6])]
def prof(a,ft,rel):
    y=int(round(ft+(rowtop+rel)*3)); g=a[y].sum(axis=1)/3
    lo=int(round((cx-31)*3)); hi=int(round((cx+31)*3))
    m=((g>=64)&(g<100))|(g>=200)
    xs=np.nonzero(m[lo:hi])[0]
    if len(xs)==0: return None
    return (xs.min()+lo)/3-cx,(xs.max()+lo+1)/3-cx
print("rel y | iOS left right | AND left right")
for rel in list(range(-66,-48,2))+list(range(-48,-14,6))+list(range(-14,8,2))+[10,20,30,36,38,40,41,42]:
    p=prof(ios,ift,rel); q=prof(an,aft,rel)
    f=lambda v:"   --   " if v is None else "%6.2f %6.2f"%v
    print("%5d | %s | %s"%(rel,f(p),f(q)))
