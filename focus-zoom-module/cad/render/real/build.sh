#!/bin/bash
# Точные модели (C++ → двоичная сетка с нормалями): ./real/build.sh [имена…] → mesh/<имя>.fzm. Без имён — всё (модули и крепёж ≈3 мин на 6 потоках, камера, клетка, объективы, голова и стойка — ещё дольше).
# FZ_THREADS — потоки (по умолчанию 6), COARSE — крупнее ячейка. Рисунки плат, этикетки и надписи: python3 -B real/boards.py, python3 -B real/art.py → tex/
cd "$(dirname "$0")"; T=$(mktemp -d); OUT=${OUT:-../mesh}; mkdir -p "$OUT"; ONLY=" $* "; BG=$(command -v taskpolicy >/dev/null && echo 'taskpolicy -b'); export FZ_THREADS=${FZ_THREADS:-6}
want() { [ "$ONLY" = "  " ] || [[ "$ONLY" == *" $1 "* ]]; }
cc() { [ -x "$T/$1" ] || clang++ -O3 -march=native -ffast-math -std=c++17 -I . "$2" -o "$T/$1" || exit 1; }
gen() { local bin=$1 src=$2 name=$3; shift 3; want "$name" || return 0; cc "$bin" "$src"; $BG nice -n 15 "$T/$bin" "$@" "$OUT/$name.fzm" >"$T/log" 2>&1 && echo "$name $(stat -f %z "$OUT/$name.fzm" 2>/dev/null || stat -c %s "$OUT/$name.fzm") Б" || { echo "ОШИБКА $name"; tail -3 "$T/log"; }; }
for n in nano tmc mp1584 oled nrf24 perfboard r47k r10k r1k ecap ptc ss34 c1206 r1206 c0805 f1812; do gen modules modules.cpp $n $n; done
for n in gx12_socket gx12_nut gx12_plug dc_jack dc_nut dc_plug motor splice tape m3x6_btn m3x8_csk m3x6_cap m3x8_cap m3x16_csk m3x25_csk m3x16_cap m4x10_csk m4x20_cap m5x45_cap q20_low q20_cap nut_m4 nut_m5 nut_q washer_m6 washer_m4 washer_rub insert_m3 strip_m4; do gen hardware hardware.cpp $n $n; done
for n in nikon lumix olympus; do gen lens lens.cpp $n $n; done
for n in camera cage handle head stand; do gen $n $n.cpp $n; done
rm -f "$T"/*; rmdir "$T"
