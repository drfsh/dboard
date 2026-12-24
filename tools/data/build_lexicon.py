#!/usr/bin/env python3
"""Builds app/src/main/assets/{words,bigrams}.txt from SymSpell's en-80k.txt and Peter Norvig's count_2w.txt.

usage: build_lexicon.py <dir containing en-80k.txt and count_2w.txt> <assets dir>
Sources (see NOTICE): SymSpell frequency_dictionary (MIT), Norvig big.txt n-gram counts (MIT).
"""
import math, re, sys, collections

src, out = sys.argv[1], sys.argv[2]
OK2 = set("ab ad ah am an as at be by do eh go ha he hi if in is it me my no of oh ok on or so to up us we ye".split())
BLOCK = set("fuck fucking fucked shit bitch bitches cunt dick dicks pussy porn porno nigger nigga whore slut sex sexy".split())

words, seen = [], set()
for line in open(f"{src}/en-80k.txt", encoding="utf8"):
    p = line.split()
    if len(p) != 2:
        continue
    w, c = p[0].lower(), int(p[1])
    if not re.fullmatch(r"[a-z]+", w) or w in seen:
        continue
    if len(w) == 1 and w not in ("a", "i"):
        continue
    if len(w) == 2 and w not in OK2:
        continue
    seen.add(w)
    words.append((w, c))
words = words[:50000]
vocab = {w: c for w, c in words}
top = {w for w, _ in words[:30000]}

# Tokens that are real things people type (url, dvd, xii, ...) but must never be what a typo is "corrected" to.
# They get a negative score: valid word, not an autocorrect target. (The short-word check uses macOS's
# /usr/share/dict/web2 when it exists; without it only the vowel / roman-numeral rules apply.)
try:
    web2 = {l.strip().lower() for l in open("/usr/share/dict/web2", encoding="latin-1")}
except OSError:
    web2 = None
VOWELS = set("aeiouy")
ROMAN = re.compile(r"^m{0,3}(cm|cd|d?c{0,3})(xc|xl|l?x{0,3})(ix|iv|v?i{0,3})$")
KEEP_NO_VOWEL = {"hmm", "shh", "mrs", "nth"}
SHORT_OK = set("has box mom fax app ups ads bro eco bio mic yup yum nah zap ooh ufo usb suv faq ceo atm".split())


def target_ok(w):
    if len(w) >= 2 and not (set(w) & VOWELS) and w not in KEEP_NO_VOWEL:
        return False
    if len(w) >= 2 and ROMAN.match(w) and w != "mix":
        return False
    if web2 is not None and len(w) <= 3 and w not in web2 and w not in SHORT_OK and w not in OK2 | {"a", "i"}:
        return False
    return True


nontargets = 0
with open(f"{out}/words.txt", "w", encoding="utf8") as f:
    for w, c in words:
        sc = int(round(math.log(c) * 64))
        if not target_ok(w):
            sc, nontargets = -sc, nontargets + 1
        f.write(f"{w} {sc}\n")
print("non-target tokens", nontargets)

foll = collections.defaultdict(list)
for line in open(f"{src}/count_2w.txt", encoding="utf8"):
    try:
        pair, cnt = line.rstrip("\n").split("\t")
        a, b = pair.split(" ")
        cnt = int(cnt)
    except ValueError:
        continue
    if a in top and b in top and b not in BLOCK and cnt >= 8000 and a not in BLOCK:
        foll[a].append((cnt, b))
n = 0
with open(f"{out}/bigrams.txt", "w", encoding="utf8") as f:
    for a, lst in foll.items():
        lst.sort(reverse=True)
        f.write(a + " " + " ".join(b for _, b in lst[:4]) + "\n")
        n += 1
print("words", len(words), "bigram heads", n)
