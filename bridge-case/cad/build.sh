#!/bin/bash
# STL для друку (./build.sh) → stl/; кольорові сітки для знімків → ../render/mesh; ./build.sh check — перевірки перетинів (має бути порожньо)
cd "$(dirname "$0")"; mkdir -p stl ../render/mesh; J=${JOBS:-3}
scad() { nice -n 19 openscad --backend=manifold -q "$@" bridge_case.scad; }; export -f scad
if [ "$1" = check ]; then   # номер:поворот:нахил
  export T=$(mktemp -d)
  one() { IFS=: read k y n <<< "$1"; f="$T/$k-$y-$n.stl"; scad -D 'part="check"' -D chk=$k -D yaw=$y -D tilt=$n -o "$f" 2>/dev/null; if [ -s "$f" ]; then echo "$k $y $n є спільні точки → $f"; else echo "$k $y $n порожньо"; fi; }; export -f one
  { for k in 1 2 3 5 6 8 9 13 15 16 17; do echo $k:0:0; done; for k in 4 7 10 11 12 14; do for a in 0:0 0:-40 0:40 -10:0 -10:-40 -10:35 45:-40 45:40 90:-40 90:0 90:40 105:0 110:-40 120:-20 120:0 120:40; do echo $k:$a; done; done; } | xargs -P $J -n 1 bash -c 'one "$0"' | sort -n -k1 -k2 -k3; exit
fi
make() { local x=(); [[ $2 == *.stl ]] && x=(--export-format binstl); scad "${x[@]}" -D "part=\"$1\"" -o "$2"; }; export -f make
xargs -P $J -n 2 bash -c 'make "$0" "$1"' <<LIST
body stl/B1-bridge-body.stl
accent stl/B20-face-insert.stl
lid stl/B2-bridge-lid.stl
test stl/B3-cage-template-spacer.stl
bracket stl/B4-cage-bracket.stl
clamp stl/B5-clamp-x2.stl
knob stl/B6-knob.stl
lid_fixed stl/B7-lid-no-swivel.stl
body_ ../render/mesh/case-body.off
accent_ ../render/mesh/case-accent.off
lid_ ../render/mesh/case-lid.off
test ../render/mesh/case-test.off
bracket_ ../render/mesh/case-bracket.off
clamp_ ../render/mesh/case-clamp.off
knob_ ../render/mesh/case-knob.off
lid_fixed_ ../render/mesh/case-lid-fixed.off
LIST
for a in screw:B21-printed-screw-x2 bolt:B22-printed-bolt nut:B23-printed-nut washer:B24-printed-washer; do   # друковане кріплення кронштейна — abs_fasteners.scad
  nice -n 19 openscad --backend=manifold -q --export-format binstl -D "ap=\"${a%%:*}\"" -o "stl/${a#*:}.stl" abs_fasteners.scad
  nice -n 19 openscad --backend=manifold -q -D "ap=\"${a%%:*}_\"" -o "../render/mesh/abs-${a%%:*}.off" abs_fasteners.scad
done
ls -la stl
