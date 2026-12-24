#!/usr/bin/env python3
"""score.py bench_cases.tsv bench_out.tsv — scores what the bar showed against the expected words.
next: is the expected word one of the 3 slots (top-1 = first slot)?   comp: is it among the two completions / the pill?
typo-*: does the autocorrection equal the original (right), another word (wrong) or nothing?
oov:   how often a word the list does not know is replaced by something else (harm)."""
import sys, io, collections
import os
targets=set()
wf=os.path.join(os.path.dirname(os.path.abspath(__file__)),"../../../app/src/main/assets/words_fa.txt")
for ln in io.open(wf,encoding="utf-8"):
    w,_,v=ln.rstrip("\n").partition(" ")
    if v and int(v)>0: targets.add(w)
cases={}
for ln in io.open(sys.argv[1],encoding="utf-8"):
    p=ln.rstrip("\n").split("\t")
    cases[p[0]]=p
res=collections.defaultdict(collections.Counter)
samples=collections.defaultdict(list)
for ln in io.open(sys.argv[2],encoding="utf-8"):
    p=ln.rstrip("\n").split("\t")
    if len(p)<6: p+=[""]*(6-len(p))
    cid,kind,t0,t1,t2,auto=p[0],p[1],p[2],p[3],p[4],p[5]
    c=cases.get(cid)
    if not c: continue
    exp=c[3]; r=res[kind.split("-")[0] if kind.startswith("typo") else kind]
    def norm(x): return x.replace("\u200c","")
    slots=[norm(t0),norm(t1),norm(t2)]
    if kind=="next":
        r["n"]+=1
        if norm(exp) in slots: r["top3"]+=1
        if norm(exp)==slots[0]: r["top1"]+=1
    elif kind=="comp":
        r["n"]+=1
        comps=[norm(t1),norm(t2)]+([norm(auto)] if auto else [])
        if norm(exp) in comps: r["in_slots"]+=1
        if norm(exp)==norm(t1): r["first_completion"]+=1
        if len(samples["comp"])<0: pass
    elif kind.startswith("typo"):
        k=kind.split("-")[1]
        for rr in (res["typo"],res["typo-"+k]):
            rr["n"]+=1
            if auto and norm(auto)==norm(exp): rr["autocorrect_right"]+=1
            elif auto: rr["autocorrect_wrong"]+=1
            else: rr["none"]+=1
            if norm(exp) in (norm(t1),norm(t2)) or (auto and norm(auto)==norm(exp)): rr["offered"]+=1
            if exp not in targets: rr["expected_not_a_target"]+=1
    elif kind=="oov":
        r["n"]+=1
        if auto:
            r["auto_replaced"]+=1
            if len(samples["oov"])<40: samples["oov"].append((c[3],auto))
for kind in ("next","comp","typo","typo-sub","typo-del","typo-ins","typo-swap","typo-homo","oov"):
    r=res.get(kind)
    if not r: continue
    n=r["n"]
    print("%-10s n=%d  "%(kind,n)+"  ".join("%s=%.1f%%"%(k,100.0*v/n) for k,v in r.items() if k!="n"))
if samples["oov"]:
    print("sample of unknown words replaced:", "  ".join("%s→%s"%a for a in samples["oov"][:30]))
