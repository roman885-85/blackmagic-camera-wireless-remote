#!/bin/bash
# 3D-моделі моста, які можна крутити (USDZ): ./usd.sh [потоків] → ../3d. Mac — пробіл у Finder, iPhone — просто відкрити.
# Точні сітки завеликі: спершу полегшені копії (real/lite.cpp), потім usd.py зі сценами цієї теки. Без вікна, лише процесор.
cd "$(dirname "$0")"; D=$PWD; R=$(cd ../../focus-zoom-module/cad/render && pwd); T=${1:-6}; W=$(mktemp -d); mkdir -p "$W/a" "$W/b" ../3d
BL=${BLENDER:-/Applications/Blender.app/Contents/MacOS/Blender}; BG=$(command -v taskpolicy >/dev/null && echo 'taskpolicy -b'); export FZ_THREADS=$T
clang++ -O3 -march=native -std=c++17 "$R/real/lite.cpp" -o "$W/lite" || exit 1
$BG nice -n 19 "$W/lite" 0.03 "$D/mesh" "$W/a" bridge-board bridge-smd bridge-radio bridge-plug usbc usbc-tie && $BG nice -n 19 "$W/lite" 0.03 "$R/mesh" "$W/a" insert_m3 m3x16_csk q20_low washer_m6 && $BG nice -n 19 "$W/lite" 0.3 "$R/mesh" "$W/b" camera cage handle lumix || exit 1
SCENES="$D/scenes.py" TEX="$D/tex" MESH="$W/a:$W/b:$D/mesh:$R/mesh" $BG nice -n 19 "$BL" -b -t "$T" --factory-startup --python "$R/usd.py" -- "$D/../3d" bridge-swivel-operator=bridge-on-cage bridge-case-explode=bridge-case-exploded bridge-nrf=bridge-board-nrf24 2>&1 | grep -E '^USDZ|ОШИБКА|Error'
rm -f "$W"/a/* "$W"/b/* "$W/lite"; rmdir "$W/a" "$W/b" "$W"
