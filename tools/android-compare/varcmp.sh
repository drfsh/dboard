#!/bin/bash
# varcmp.sh <light|dark> kind:iosname ...
export ANDROID_HOME=$HOME/Library/Android/sdk; export PATH=$ANDROID_HOME/platform-tools:$PATH
cd /private/tmp/claude-501/s/735753170196/scratchpad/and
th=$1; shift
for spec in "$@"; do
  kind=${spec%%:*}; ios=${spec##*:}
  ./kind.sh $kind var_${th}_$kind
  r=$(FT=1473 ./cmp.py ../ref/r265/kb_${th}_${ios}.png var_${th}_$kind.png 2>&1 | sed -n 2p)
  cp cmp_diff.png vdiff_${th}_$kind.png
  echo "$th $kind vs $ios : $r"
done
