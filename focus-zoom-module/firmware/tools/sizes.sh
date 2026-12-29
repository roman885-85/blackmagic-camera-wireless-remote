#!/bin/bash
# байти по функціях: ./tools/sizes.sh build/FZ1.elf [скільки]
BIN="${AVR_GCC_BIN:-$HOME/Library/Arduino15/packages/arduino/tools/avr-gcc/7.3.0-atmel3.6.1-arduino7/bin}"
"$BIN/avr-nm" --size-sort -S -C -r "$1" | awk '{printf "%s %s ", $2, $3; for(i=4;i<=NF;i++) printf "%s ", $i; print ""}' | head -"${2:-40}" | python3 -c '
import sys
for l in sys.stdin:
    p=l.split(None,2); print(int(p[0],16),p[1],p[2].strip())'
