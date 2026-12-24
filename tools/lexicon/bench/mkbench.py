"""mkbench.py — builds the Persian suggestion benchmark from the held-out last 20k sentences of the corpus.
writes bench_cases.tsv:  id \t kind \t before \t expected [\t original]   (kind: next | comp | typo | oov)"""
import re, io, os, random, collections, sys
ZW="\u200c"
LETTERS="آابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهیءأإؤئة"
SPLIT=re.compile("[^"+LETTERS+ZW+"]+")
def norm(w):
    w=w.replace("ي","ی").replace("ك","ک").replace("ى","ی").replace("ە","ه")
    return re.sub("[ً-ٰٟـ]","",w)
ROWS=["ضصثقفغعهخحج","شسیبلاتنمکگ","ظطژزرذدپوچ"]
POS={}
for r,row in enumerate(ROWS):
    for c,ch in enumerate(row): POS[ch]=(c,r)
def neigh(ch):
    if ch not in POS: return []
    c,r=POS[ch]; out=[]
    for dc in (-1,0,1):
        for dr in (-1,0,1):
            if dc==0 and dr==0: continue
            for k,(pc,pr) in POS.items():
                if (pc,pr)==(c+dc,r+dr):
                    w=3 if dr==0 else (2 if dc==0 else 1)
                    out.append((k,w))
    return out
HOMO=[set("زذضظ"),set("سصث"),set("تط"),set("قغ"),set("حه")]
def homophone(ch):
    for g in HOMO:
        if ch in g: return random.choice([x for x in g if x!=ch])
    return None
words=set()
for ln in io.open(os.path.join(os.path.dirname(os.path.abspath(__file__)),"../../../app/src/main/assets/words_fa.txt"),encoding="utf-8"):
    words.add(ln.split(" ")[0])
sent=[]
with io.open("/private/tmp/claude-501/s/735753170196/scratchpad/dl_opus_fa/fa_sent.txt",encoding="utf-8",errors="ignore") as f:
    lines=f.readlines()[-20000:]
for ln in lines:
    toks=[t.strip(ZW).replace(ZW,"") for t in SPLIT.split(norm(ln)) if t]
    toks=[t for t in toks if t]
    if len(toks)>=3: sent.append(toks)
print("held-out sentences:",len(sent))
random.seed(11)
def ctx(toks,i): return " ".join(toks[max(0,i-5):i])
def mutate(w):
    kinds=["sub"]*45+["del"]*20+["ins"]*15+["swap"]*10+["homo"]*10
    for _ in range(20):
        k=random.choice(kinds); i=random.randrange(len(w))
        if k=="sub":
            n=neigh(w[i])
            if not n: continue
            ch=random.choices([a for a,_ in n],[b for _,b in n])[0]; m=w[:i]+ch+w[i+1:]
        elif k=="del": m=w[:i]+w[i+1:]
        elif k=="ins":
            if random.random()<0.5: m=w[:i]+w[i]+w[i:]
            else:
                n=neigh(w[i]); 
                if not n: continue
                ch=random.choices([a for a,_ in n],[b for _,b in n])[0]; m=w[:i]+ch+w[i:]
        elif k=="swap":
            if i==len(w)-1 or w[i]==w[i+1]: continue
            m=w[:i]+w[i+1]+w[i]+w[i+2:]
        else:
            h=homophone(w[i])
            if h is None: continue
            m=w[:i]+h+w[i+1:]
        if m!=w and len(m)>=2 and m not in words: return k,m
    return None
cases=[]; cid=0
N=3000
pos=[(s,i) for s in sent for i in range(1,len(s))]
random.shuffle(pos)
# next-word
n=0
for s,i in pos:
    if n>=N: break
    if len(s[i])<2: continue
    cases.append((cid,"next",ctx(s,i)+" ",s[i],"")); cid+=1; n+=1
# completion
n=0; random.shuffle(pos)
for s,i in pos:
    if n>=N: break
    w=s[i]
    if len(w)<4: continue
    k=random.choices([1,2,3],[40,40,20])[0]
    if len(w)<k+2: continue
    cases.append((cid,"comp",ctx(s,i)+" "+w[:k],w,"")); cid+=1; n+=1
# typos of in-vocabulary words (frequency-weighted by sampling tokens)
n=0; random.shuffle(pos); kindcount=collections.Counter()
for s,i in pos:
    if n>=N: break
    w=s[i]
    if len(w)<4 or w not in words: continue
    m=mutate(w)
    if not m: continue
    kindcount[m[0]]+=1
    cases.append((cid,"typo-"+m[0],ctx(s,i)+" "+m[1],w,"")); cid+=1; n+=1
print("typo kinds:",dict(kindcount))
# valid words the list does not know (names, formal words, rare forms)
n=0; random.shuffle(pos)
for s,i in pos:
    if n>=N: break
    w=s[i]
    if len(w)<4 or w in words: continue
    cases.append((cid,"oov",ctx(s,i)+" "+w,w,"")); cid+=1; n+=1
print("cases:",collections.Counter(c[1].split("-")[0] for c in cases))
with io.open("bench_cases.tsv","w",encoding="utf-8") as f:
    for c in cases: f.write("\t".join(str(x) for x in c[:4])+"\n")
