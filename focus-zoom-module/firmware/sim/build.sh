#!/bin/bash
# Стенд: пробні програми (tapp.S) → образи, імітатор + код моста → build/sim_*
set -euo pipefail
cd "$(dirname "$0")/.."
BIN="${AVR_GCC_BIN:-$HOME/Library/Arduino15/packages/arduino/tools/avr-gcc/7.3.0-atmel3.6.1-arduino7/bin}"
SRC="${BRIDGE_SRC:-../../src}"
O=build; mkdir -p "$O"
[ -s "$O/app.elf" ] || ./build.sh
"$BIN/avr-objcopy" -O ihex -R .eeprom "$O/boot.elf" "$O/boot.hex"
# заводський завантажувач плати (Optiboot для LGT8F328P, GPL) — потрібен лише стенду USB; беремо в автора й звіряємо суму
OB="$O/optiboot_lgt8f328p.hex"; SUM=b41a2698040a0496931462500d6f79f81e77b64abb191b61ae0d13a14a5fb4d2
[ -s "$OB" ] || curl -fsSL --proto '=https' -o "$OB" https://raw.githubusercontent.com/dbuezas/lgt8fx/0c8f549bfc27dd0dd292c98ab97480c9bb24c88b/lgt8f/bootloaders/lgt8fx8p/optiboot_lgt8f328p.hex
if command -v shasum >/dev/null; then GOT="$(shasum -a 256 "$OB")"; else GOT="$(sha256sum "$OB")"; fi
[ "${GOT%% *}" = "$SUM" ] || { echo "Optiboot: контрольна сума не збігається / wrong checksum"; exit 1; }
t() { # назва MARK MODE PAD
  "$BIN/avr-gcc" -mmcu=atmega328p -nostdlib -nostartfiles -Wl,-Ttext=0x0C00 -DMARK=$2 -DMODE=$3 -DPAD=$4 sim/tapp.S -o "$O/t_$1.elf"
  "$BIN/avr-objcopy" -O binary "$O/t_$1.elf" "$O/t_$1.bin"
  python3 tools/mkimg.py "$O/boot.hex" "$O/t_$1.bin" "$O/t_$1.hex" "$O/t_$1.fz1"
}
t good 1 0 12000; t next 2 0 12900; t hang 3 1 3000; t ask 4 2 9000; t small 5 0 110
CXX="clang++ -std=c++17 -O2 -Wall -Wextra -Wno-unused-parameter -Isim/host -Isim -I$SRC"
$CXX sim/boot_test.cpp -o "$O/boot_test"
$CXX sim/usb_test.cpp -o "$O/usb_test"
"$BIN/avr-nm" "$O/app.elf" | sed 's/^0*008/00008/' > "$O/app.sym"
$CXX sim/app_test.cpp -o "$O/app_test"
${CXX/ -Isim/ -I../../tools/motion/stub -Isim} -w sim/ptz_test.cpp -o "$O/ptz_test"          # міст цілком: голова + блок в одному радіо
