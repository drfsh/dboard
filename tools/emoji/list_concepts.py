import json, re, sys
from names_extra import EXTRA
d = json.load(open('ios-26.5-order.json'))
names = {}
for line in open('emoji-test-15.0.txt', encoding='utf-8'):
    m = re.match(r'^([0-9A-F ]+?)\s*;\s*([a-z-]+)\s*#\s*(\S+)\s+E[\d.]+\s+(.*)$', line.rstrip('\n'))
    if not m: continue
    cps, status, ch, name = m.groups()
    key = ''.join(chr(int(x, 16)) for x in cps.split()).replace('️', '')
    if key not in names or status == 'fully-qualified':
        names[key] = name
for k, v in EXTRA.items():
    names[k.replace('️', '')] = v

def name_of(e):
    k = e.replace('️', '')
    if k in names: return names[k]
    # "... facing right" sequences added after Unicode 15
    if k.endswith('‍➡'):
        base = k[:-2]
        if base in names: return names[base] + ' facing right'
    raise KeyError(e)

def concept(n):
    n = n.replace(' facing right', '')
    m = re.match(r'^(man|woman|person)(?::? )(.*)$', n)
    if m: return m.group(2)
    return n

if __name__ == '__main__':
    out = []
    seen = set()
    for c in d:
        if c['type'] in (0, 7, 9): continue
        for e, v in c['emoji']:
            k = concept(name_of(e))
            if k not in seen:
                seen.add(k); out.append(k)
    print(len(out))
    print('; '.join(out))
