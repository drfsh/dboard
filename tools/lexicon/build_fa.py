#!/usr/bin/env python3
"""Builds app/src/main/assets/words_fa.txt and ngrams_fa.bin (Persian) from
  * a "word count" frequency list (hermitdave/FrequencyWords fa_50k, CC-BY-SA-4.0): the word list and its frequencies, and
  * a sentence-per-line Persian text (OPUS OpenSubtitles fa mono corpus) used ONLY to count which words follow which one
    or two words (the corpus text itself is not shipped, only quantised counts of the most likely followers).
The last HELD_OUT lines of the sentence file are never counted: tools/lexicon/bench scores the engine on them.
usage: build_fa.py fa_50k.txt sentences.txt out_dir

ngrams_fa.bin (big-endian), word ids are line numbers of words_fa.txt, id V is the sentence start:
  "NG01" u32 V  u32 nBigramContexts  u32 nTrigramContexts
  bigram contexts : u16 a, u32 total, u8 k, k x (u16 word, u8 q)
  trigram contexts: u16 a, u16 b, u32 total, u8 k, k x (u16 word, u8 q)
  q = 1 + round(8 ln count): the count of the follower; total = how often the context was followed by anything.
  The followers of a context are sorted by word id.
"""
import re, sys, math, struct, collections
import numpy as np

FREQ, SENT, OUT = sys.argv[1:4]
HELD_OUT = 20000
ZW = "‌"
LETTERS = "آابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهیءأإؤئة"
OK = re.compile("^[" + LETTERS + ZW + "]+$")
SPLIT = re.compile("[^" + LETTERS + ZW + "]+")
YEH = re.compile("[ً-ٰٟـ]")

def norm(w):
    w = w.replace("ي", "ی").replace("ك", "ک").replace("ى", "ی").replace("ە", "ه")
    return YEH.sub("", w)

counts = collections.Counter()
for ln in open(FREQ, encoding="utf-8"):
    p = ln.strip().split(" ")
    if len(p) != 2 or not p[1].isdigit(): continue
    w = norm(p[0])
    if not OK.match(w): continue
    w = w.strip(ZW)
    if w: counts[w] += int(p[1])

MIN_COUNT, TARGET_COUNT, OFFSET = 40, 150, 8.5   # OFFSET puts ln(count) on the scale the English thresholds were tuned for
order = []
with open(OUT + "/words_fa.txt", "w", encoding="utf-8") as f:
    for w, n in counts.most_common():
        if n < MIN_COUNT: break
        v = round((math.log(n) + OFFSET) * 64)
        if len(w) < 2 or n < TARGET_COUNT: v = -v          # valid word, but never an autocorrect target
        f.write("%s %d\n" % (w, v))
        order.append(w)
V = len(order)
ids = {w: i for i, w in enumerate(order)}
print("words:", V)
assert V < 65000
START, END, UNK = V, 65534, 65535

# ---- tokenise the training part of the corpus into one flat id stream: START t1 … tn END per sentence ----------------------
lines = open(SENT, encoding="utf-8", errors="ignore").read().split("\n")
lines = lines[:-HELD_OUT]
stream = []
starts = collections.Counter()
for ln in lines:
    toks = [t.replace(ZW, "") for t in SPLIT.split(norm(ln)) if t]
    toks = [t for t in toks if t]
    if len(toks) < 2: continue
    stream.append(START)
    stream.extend(ids.get(t, UNK) for t in toks)
    stream.append(END)
del lines
s = np.array(stream, dtype=np.int64)
del stream
print("stream tokens:", len(s))

def top_followers(keys_ctx, follower, cnt, k_of_total, min_count):
    """groups (context, follower, count) rows by context -> {context: (total, [(follower, count) best first])}"""
    order = np.lexsort((-cnt, keys_ctx))
    keys_ctx, follower, cnt = keys_ctx[order], follower[order], cnt[order]
    bounds = np.flatnonzero(np.diff(keys_ctx)) + 1
    starts_ = np.concatenate(([0], bounds))
    ends_ = np.concatenate((bounds, [len(keys_ctx)]))
    out = []
    for a, b in zip(starts_, ends_):
        total = int(cnt[a:b].sum())
        k = k_of_total(total)
        if k <= 0: continue
        ws = follower[a:b]; cs = cnt[a:b]
        keep = [(int(w), int(c)) for w, c in zip(ws[:k * 2], cs[:k * 2]) if c >= min_count and w < V][:k]
        keep.sort()                                   # by word id: the app looks followers up by binary search
        if keep: out.append((int(keys_ctx[a]), total, keep))
    return out

# ---- bigrams: pairs inside a sentence (never from END to the next START) ---------------------------------------------------
a, b = s[:-1], s[1:]
m = (a != END) & (a != UNK) & (b != START)
a, b = a[m], b[m]
b = np.where(b == END, UNK, b)                      # "the sentence ends" is an unpredictable follower, it only counts in the total
keys = a * 65536 + b
uk, uc = np.unique(keys, return_counts=True)
ctx, fol = uk // 65536, uk % 65536
import os
BI_SCALE = float(os.environ.get("BI_SCALE", "2"))        # how many followers a bigram context keeps (1 = 30 / 20 / 10 / 6)
TRI_MIN = int(os.environ.get("TRI_MIN", "10"))           # how often a two-word context must occur to be kept
TRI_K = int(os.environ.get("TRI_K", "8"))                # how many followers it keeps
bi_k = lambda t: round(BI_SCALE * (30 if t >= 5000 else 20 if t >= 800 else 10 if t >= 100 else 6 if t >= 30 else 0))
bigram_ctx = top_followers(ctx, fol, uc, bi_k, 2)
print("bigram contexts:", len(bigram_ctx), "entries:", sum(len(x[2]) for x in bigram_ctx))
del a, b, keys, uk, uc, ctx, fol

# ---- trigrams -------------------------------------------------------------------------------------------------------------
x, y, z = s[:-2], s[1:-1], s[2:]
m = (x != END) & (y != END) & (x != UNK) & (y != UNK) & (y != START) & (z != START)
x, y, z = x[m], y[m], z[m]
z = np.where(z == END, UNK, z)
keys = (x << 32) | (y << 16) | z
uk, uc = np.unique(keys, return_counts=True)
ctx, fol = uk >> 16, uk & 0xFFFF
tri_k = lambda t: TRI_K if t >= TRI_MIN else 0
trigram_ctx = top_followers(ctx, fol, uc, tri_k, 2)
print("trigram contexts:", len(trigram_ctx), "entries:", sum(len(x_[2]) for x_ in trigram_ctx))
del x, y, z, keys, uk, uc, ctx, fol

q = lambda c: min(255, 1 + round(8 * math.log(c)))
with open(OUT + "/ngrams_fa.bin", "wb") as f:
    f.write(b"NG01" + struct.pack(">III", V, len(bigram_ctx), len(trigram_ctx)))
    for c, total, keep in sorted(bigram_ctx):
        f.write(struct.pack(">HIB", c, total, len(keep)))
        for w, n in keep: f.write(struct.pack(">HB", w, q(n)))
    for c, total, keep in sorted(trigram_ctx):
        f.write(struct.pack(">HHIB", c >> 16, c & 0xFFFF, total, len(keep)))
        for w, n in keep: f.write(struct.pack(">HB", w, q(n)))
print("ngrams_fa.bin: %.2f MB" % (os.path.getsize(OUT + "/ngrams_fa.bin") / 1e6))
print("top words:", order[:8])
