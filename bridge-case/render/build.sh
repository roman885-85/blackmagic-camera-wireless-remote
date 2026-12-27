#!/bin/bash
# Точні моделі для знімків моста: ./build.sh [імена…] → mesh/. Без імен — усі: board smd radio plug (real/bridge.cpp), usbc usbc-tie (real/usbc.cpp), ecap5 m6x45 nut_m6 (parts.scad).
# Друковані деталі збирає ../cad/build.sh, малюнки плат і написів — python3 -B board.py → tex/ (потрібен Google Chrome), контури — fzrt із ../../focus-zoom-module/cad/render.
# FZ_THREADS — потоки (типово 6), OUT — інша тека, COARSE — грубіша сітка
cd "$(dirname "$0")"; FZ=../../focus-zoom-module/cad/render; T=$(mktemp -d); OUT=${OUT:-mesh}; mkdir -p "$OUT"; ONLY=" $* "; BG=$(command -v taskpolicy >/dev/null && echo 'taskpolicy -b'); export FZ_THREADS=${FZ_THREADS:-6}
want() { [ "$ONLY" = "  " ] || [[ "$ONLY" == *" $1 "* ]]; }
size() { stat -f %z "$1" 2>/dev/null || stat -c %s "$1"; }
cc() { [ -x "$T/$1" ] || clang++ -O3 -march=native -ffast-math -std=c++17 -I "$FZ/real" "real/$1.cpp" -o "$T/$1" || exit 1; }
gen() { want "$1" || return 0; cc "$2"; $BG nice -n 15 "$T/$2" "$3" "$OUT/$4.fzm" >"$T/log" 2>&1 && echo "$1: $(size "$OUT/$4.fzm") Б" || { echo "ПОМИЛКА $1"; tail -3 "$T/log"; }; }
for n in board smd radio plug; do gen $n bridge $n bridge-$n; done
gen usbc usbc plug usbc; gen usbc-tie usbc tie usbc-tie
for n in ecap5 m6x45 nut_m6; do want $n || continue; $BG nice -n 15 openscad --backend=manifold -q -D "part=\"$n\"" -o "$OUT/$n.off" parts.scad >"$T/log" 2>&1 && echo "$n: $(size "$OUT/$n.off") Б" || { echo "ПОМИЛКА $n"; tail -3 "$T/log"; }; done
rm -f "$T"/*; rmdir "$T"
