#!/bin/bash
# Сборка прошивки FZ-1 без Arduino IDE: avr-gcc из пакета Arduino AVR (~/Library/Arduino15) и ядро lgt8fx 3.2.2
# (vendor/; нет его — скачает get-core.sh). Плата: LGT8F328P, внутренние 32 МГц, «EEPROM» 1 КБ — как «LGT8F328 / 328P-LQFP32,
# Internal 32MHz, divider 1, E2PROM 1 KB» в Arduino IDE.  Итог: build/FZ1.hex.   Запуск: ./build.sh
set -euo pipefail
cd "$(dirname "$0")"

BIN="${AVR_GCC_BIN:-$HOME/Library/Arduino15/packages/arduino/tools/avr-gcc/7.3.0-atmel3.6.1-arduino7/bin}"
[ -x "$BIN/avr-gcc" ] || { echo "Немає avr-gcc у $BIN (встановіть «Arduino AVR Boards» в Arduino IDE або вкажіть AVR_GCC_BIN) / no avr-gcc there: install “Arduino AVR Boards” in the Arduino IDE or set AVR_GCC_BIN"; exit 1; }
C=vendor/lgt8fx-3.2.2
[ -d "$C/cores" ] || ./get-core.sh
OUT=build
mkdir -p "$OUT/obj"

DEFS=(-mmcu=atmega328p "-DF_CPU=32000000L" "-DF_OSC=32000000L" -DF_DIV=1 -DCLOCK_SOURCE=1 -DE2PROM_KB=1
      -DSERIAL_RX_BUFFER_SIZE=64 -DSERIAL_TX_BUFFER_SIZE=64 -DARDUINO=10819 -DARDUINO_AVR_LARDU_328E -DARDUINO_ARCH_AVR)
INC=(-I$C/cores/lgt8f -I$C/variants/lgt8fx8p -I$C/libraries/SPI/src -I$C/libraries/Wire -I$C/libraries/Wire/utility
     -I$C/libraries/SoftwareSerial -I$C/libraries/E2PROM -IFZ1)
CF=(-c -g -Os -mcall-prologues -std=gnu11 -ffunction-sections -fdata-sections -flto -fno-fat-lto-objects)
XF=(-c -g -Os -mcall-prologues -std=gnu++11 -fpermissive -fno-exceptions -ffunction-sections -fdata-sections -fno-threadsafe-statics -flto)

OBJS=()
CORE=()
cc() {   # cc <файл> <своё: 1 — с предупреждениями>
  local src=$1 own=$2 o
  o="$OUT/obj/$(echo "$src" | tr '/.' '__').o"
  local warn=(-w); [ "$own" = 1 ] && warn=(-Wall -Wextra -finput-charset=UTF-8 -fexec-charset=CP1251)   # надписи — по байту на букву
  case "$src" in
    *.c) "$BIN/avr-gcc" "${CF[@]}" "${warn[@]}" "${DEFS[@]}" "${INC[@]}" "$src" -o "$o" ;;
    *.S) "$BIN/avr-gcc" -c -g -x assembler-with-cpp -flto "${DEFS[@]}" "${INC[@]}" "$src" -o "$o" ;;
    *.ino) "$BIN/avr-g++" "${XF[@]}" "${warn[@]}" "${DEFS[@]}" "${INC[@]}" -x c++ "$src" -o "$o" ;;
    *) "$BIN/avr-g++" "${XF[@]}" "${warn[@]}" "${DEFS[@]}" "${INC[@]}" "$src" -o "$o" ;;
  esac
  if [ "$own" = 2 ]; then CORE+=("$o"); else OBJS+=("$o"); fi
}

for f in $C/cores/lgt8f/*.c $C/cores/lgt8f/*.cpp $C/cores/lgt8f/*.S; do cc "$f" 2; done   # ядро — в архив
rm -f "$OUT/core.a"
"$BIN/avr-gcc-ar" rcs "$OUT/core.a" "${CORE[@]}"
for f in $C/libraries/SPI/src/SPI.cpp $C/libraries/Wire/Wire.cpp $C/libraries/Wire/utility/twi.c \
         $C/libraries/SoftwareSerial/SoftwareSerial.cpp $C/libraries/E2PROM/EEPROM.cpp; do cc "$f" 0; done
for f in FZ1/*.cpp FZ1/FZ1.ino; do cc "$f" 1; done

"$BIN/avr-gcc" -Os -g -mcall-prologues -flto -fuse-linker-plugin -Wl,--gc-sections -mmcu=atmega328p -o "$OUT/FZ1.elf" "${OBJS[@]}" "$OUT/core.a" -lm
"$BIN/avr-objcopy" -O ihex -R .eeprom "$OUT/FZ1.elf" "$OUT/FZ1.hex"

read -r TEXT DATA BSS <<<"$("$BIN/avr-size" "$OUT/FZ1.elf" | awk 'NR==2{print $1, $2, $3}')"
FLASH=$((TEXT + DATA)); RAM=$((DATA + BSS))
echo "Флеш / flash: $FLASH із / of 29696 ($((FLASH * 100 / 29696)) %), ОЗП / RAM: $RAM із / of 2048"
[ "$FLASH" -le 29696 ] || { echo "НЕ ВМІЩУЄТЬСЯ у флеш / does not fit into flash"; exit 1; }
[ "$RAM" -le 1600 ] || { echo "Мало ОЗП під стек (потрібно ≥ 448 Б) / too little RAM left for the stack (448 bytes needed)"; exit 1; }
echo "Готово / done: $OUT/FZ1.hex"
