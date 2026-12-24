#!/bin/bash
# sweep.sh "cfg1" "cfg2" … — runs the Persian benchmark for each tuning string and prints one summary line each
cd "$(dirname "$0")"
for t in "$@"; do
  out=$(./run.sh fa "$t" 2>&1)
  echo "$t | $(echo "$out" | python3 -c "
import sys,re
d={}
for ln in sys.stdin:
    m=re.match(r'^(typo|oov|next|comp)\s+n=\d+\s+(.*)',ln)
    if m:
        for kv in m.group(2).split('  '):
            k,_,v=kv.partition('=')
            d[m.group(1)+'.'+k.strip()]=float(v.strip('%')) if v else 0
r=d.get('typo.autocorrect_right',0); w=d.get('typo.autocorrect_wrong',0); h=d.get('oov.auto_replaced',0)
print('right %.1f wrong %.1f none %.1f offered %.1f | oov harm %.1f | J=%.1f | next3 %.1f comp1 %.1f'%(r,w,d.get('typo.none',0),d.get('typo.offered',0),h,r-2*w-0.5*h,d.get('next.top3',0),d.get('comp.first_completion',0)))
")"
done
