import sys
from PIL import Image
import numpy as np
S=3
def comps(m):
    # simple 8-connected labelling via BFS on a coarse bool array
    h,w=m.shape; lab=np.zeros((h,w),int); n=0; out=[]
    ys,xs=np.nonzero(m)
    for y,x in zip(ys,xs):
        if lab[y,x]: continue
        n+=1; st=[(y,x)]; lab[y,x]=n; pts=[]
        while st:
            cy,cx=st.pop(); pts.append((cy,cx))
            for dy in (-1,0,1):
                for dx in (-1,0,1):
                    ny,nx=cy+dy,cx+dx
                    if 0<=ny<h and 0<=nx<w and m[ny,nx] and not lab[ny,nx]:
                        lab[ny,nx]=n; st.append((ny,nx))
        py=[p[0] for p in pts]; px=[p[1] for p in pts]
        if len(pts)>=20: out.append((min(px),max(px)+1,min(py),max(py)+1,len(pts)))
    return out
def glyphs(path,row,x0pt=29,x1pt=229,r0=-64,r1=-8,thr=150):
    a=np.asarray(Image.open(path).convert("RGB")).astype(int)
    y0=row+int(r0*S); y1=row+int(r1*S); x0=int(x0pt*S); x1=int(x1pt*S)
    sub=a[y0:y1,x0:x1]
    m=(sub.min(axis=2)>thr)
    res=comps(m)
    return [(x0+c[0],x0+c[1],y0+c[2],y0+c[3],c[4]) for c in res]
if __name__=="__main__":
    ios,irow,our,orow=sys.argv[1],int(sys.argv[2]),sys.argv[3],int(sys.argv[4])
    kw={}
    if len(sys.argv)>5: kw=dict(x0pt=float(sys.argv[5]),x1pt=float(sys.argv[6]))
    gi=sorted(glyphs(ios,irow,**kw)); go=sorted(glyphs(our,orow,**kw))
    print(len(gi),len(go))
    for a,b in zip(gi,go):
        print("iOS x %.1f-%.1f (w %.1f) y %.1f-%.1f (h %.1f) | ours x %.1f-%.1f (w %.1f) y %.1f-%.1f (h %.1f) | d cx %.2f cy %.2f h %.2f"%(a[0]/S,a[1]/S,(a[1]-a[0])/S,(a[2]-irow)/S,(a[3]-irow)/S,(a[3]-a[2])/S, b[0]/S,b[1]/S,(b[1]-b[0])/S,(b[2]-orow)/S,(b[3]-orow)/S,(b[3]-b[2])/S, ((b[0]+b[1])-(a[0]+a[1]))/2/S, ((b[2]+b[3])-(a[2]+a[3]))/2/S-(orow-irow)*0, ((b[3]-b[2])-(a[3]-a[2]))/S))
