#!/usr/bin/env python3
"""cmp.py ios_ref.png [ours.png|-]  — capture (or load) our screen, align by the Q key, report differences vs the iOS still."""
import subprocess, sys, numpy as np
from PIL import Image
SC="/private/tmp/claude-501/s/735753170196/scratchpad/and"
ref=sys.argv[1]
if len(sys.argv)>2 and sys.argv[2]!="-":
    full=Image.open(sys.argv[2]).convert("RGB")
else:
    png=subprocess.run(["adb","exec-out","screencap","-p"],capture_output=True,check=True).stdout
    open(f"{SC}/cmp_full.png","wb").write(png)
    full=Image.open(f"{SC}/cmp_full.png").convert("RGB")
ios_img=Image.open(ref).convert("RGB")
ios=np.asarray(ios_img).astype(int)
fa=np.asarray(full).astype(int)
def firstwhite(col, start, a):
    for y in range(start, a.shape[0]):
        if (a[y,col]>=250).all(): return y
    return None
# align on the top of the first-row 'Q' key (x=60 px): iOS has it at y=156 in the 984-px frame
import os
if os.environ.get("FT"):
    yi=yo=0; FT=int(os.environ["FT"])
else:
    yi=firstwhite(60,100,ios); yo=firstwhite(60,1400,fa)
    FT=yo-yi
import os
if os.environ.get("FT"): FT=int(os.environ["FT"])
print("frame top in screenshot:",FT, "(iOS key top",yi,", ours abs",yo,")")
ours_img=full.crop((0,FT,1206,FT+ios.shape[0])); ours_img.save(f"{SC}/cmp_ours.png")
ours=np.asarray(ours_img).astype(int)
diff=np.abs(ours-ios).sum(axis=2)
print("mean abs diff per px: %.2f ; px with diff>60: %d (%.2f%%)"%(diff.mean()/3,(diff>60).sum(),100*(diff>60).mean()))
Image.fromarray(np.clip(diff,0,255).astype(np.uint8)).save(f"{SC}/cmp_diff.png")
w=1206
side=Image.new("RGB",(w*2+10,ios.shape[0]),(255,0,255)); side.paste(ios_img,(0,0)); side.paste(ours_img,(w+10,0))
side.resize((side.width//2,side.height//2),Image.LANCZOS).save(f"{SC}/cmp_side.png")
# edge profile + separators
print("top profile x=450 ios:",[int(ios[y,450].sum()/3) for y in range(0,18,2)]," ours:",[int(ours[y,450].sum()/3) for y in range(0,18,2)])
print("separators at y=60: ios",[ (x,int(ios[60,x].sum()/3)) for x in range(398,405)]," ours",[(x,int(ours[60,x].sum()/3)) for x in range(398,405)])
print("            x2: ios",[ (x,int(ios[60,x].sum()/3)) for x in range(800,807)]," ours",[(x,int(ours[60,x].sum()/3)) for x in range(800,807)])
