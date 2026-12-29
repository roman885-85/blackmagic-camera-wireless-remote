#!/bin/bash
# Экраны блока текстом, на компьютере (без платы): ./test/ui.sh
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p ../build
{ sed -n '/^static const uint8_t CYR/,/};$/p' ../FZ1/oled.cpp; sed -n '/^uint8_t glyphOf/,/^}/p' ../FZ1/oled.cpp; } > ../build/glyphs.inc
iconv -c -f UTF-8 -t CP1251 ../FZ1/ui.cpp > ../build/ui_1251.cpp || true          # надписи в прошивке — в CP1251
c++ -std=c++11 -O1 -w -Ishim -I../build -I../FZ1 ui_dump.cpp -o ../build/ui_dump
../build/ui_dump
