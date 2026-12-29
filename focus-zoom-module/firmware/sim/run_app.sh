#!/bin/bash
# кілька сценаріїв одночасно: run_app.sh "goto 1" "ramp 4" … → build/log/*.txt, підсумок
cd "$(dirname "$0")/.."; mkdir -p build/log; LIM="${LIM:-100}"
for t in "$@"; do f="build/log/$(echo "$t" | tr ' ' '_').txt"; ( nice -n 15 perl -e 'alarm shift; exec @ARGV' "$LIM" ./build/app_test $t > "$f" 2>&1; echo "код $?" >> "$f" ) & done; wait
ok=0; no=0
for t in "$@"; do f="build/log/$(echo "$t" | tr ' ' '_').txt"; if tail -1 "$f" | grep -q "^код 0"; then ok=$((ok+1)); else no=$((no+1)); echo "== $t: $(tail -1 "$f")"; grep "✗" "$f" | head -${L:-8} | cut -c1-200; fi; done
echo "разом: пройшло $ok, ні $no"
