#!/bin/bash
# Збірка прошивки FZ-1: лише avr-gcc (пакет «Arduino AVR Boards»), без ядра Arduino й бібліотек.
#   build/FZ1.hex  — для першої установки по USB (резидент + програма)
#   build/FZ1.fz1  — програма для оновлення по радіо (через міст, з програми BMPCC Control)
# Запуск: ./build.sh
set -euo pipefail
cd "$(dirname "$0")"
BIN="${AVR_GCC_BIN:-$HOME/Library/Arduino15/packages/arduino/tools/avr-gcc/7.3.0-atmel3.6.1-arduino7/bin}"
[ -x "$BIN/avr-gcc" ] || { echo "Немає avr-gcc у $BIN (встановіть «Arduino AVR Boards» в Arduino IDE або вкажіть AVR_GCC_BIN) / no avr-gcc there: install “Arduino AVR Boards” in the Arduino IDE or set AVR_GCC_BIN"; exit 1; }
O=build; mkdir -p "$O"
MCU=(-mmcu=atmega328p -DF_CPU=32000000UL)
W=(-Wall -Wextra -finput-charset=UTF-8 -fexec-charset=CP1251)
X=(-Os -std=gnu++11 -fno-exceptions -fno-threadsafe-statics -mcall-prologues -mrelax -ffunction-sections -fdata-sections)

# ---- резидент: 0x0000–0x0BFF
"$BIN/avr-gcc" "${MCU[@]}" -c -x assembler-with-cpp boot/boot.S -o "$O/boot_s.o"
"$BIN/avr-g++" "${MCU[@]}" "${W[@]}" "${X[@]}" -c boot/data.cpp -o "$O/boot_c.o"
"$BIN/avr-gcc" "${MCU[@]}" -Os -mrelax -nostartfiles -Wl,--gc-sections,-u,__vectors,-e,__vectors,-Map="$O/boot.map" "$O/boot_s.o" "$O/boot_c.o" -o "$O/boot.elf"
"$BIN/avr-size" "$O/boot.elf"

# ---- програма: 0x0C00–0x73FF; функції резидента — за його таблицею переходів (boot/boot.S)
VER="${FZ_VERSION:-3.0.0}"; DATE="${FZ_DATE:-$(date +%Y%m%d)}"
DEF=(-DFZ_VERSION="\"$VER\"" -DFZ_DATE="\"$DATE\"")
OBJ=(); rm -f "$O"/a_*.o
for f in head step; do
  "$BIN/avr-gcc" "${MCU[@]}" "${DEF[@]}" -c -x assembler-with-cpp "app/$f.S" -o "$O/a_$f.o"; OBJ+=("$O/a_$f.o")
done
for f in main motion radio store tmc ui; do
  "$BIN/avr-g++" "${MCU[@]}" "${W[@]}" "${X[@]}" -Wno-misspelled-isr -c "app/$f.cpp" -o "$O/a_$f.o" & OBJ+=("$O/a_$f.o")
done
wait
for f in main motion radio store tmc ui; do [ -s "$O/a_$f.o" ] || { echo "✗ app/$f.cpp"; exit 1; }; done
LD=(); A=0x80
for f in r_loader r_nrf r_nrf_begin r_oled_begin r_oled_cmd r_oled_row r_oled_bar r_oled_big r_oled_img r_glyph r_ee_read r_ee_write r_crc8 r_cfg_load; do
  LD+=("-Wl,--defsym,$f=$(printf '0x%X' $((A)))"); A=$((A + 4))
done
"$BIN/avr-gcc" "${MCU[@]}" -Os -mrelax -mcall-prologues -nostartfiles -Wl,--gc-sections,-u,__vectors,-u,__init,-e,__vectors,-Ttext=0x0C00,-Map="$O/app.map" "${LD[@]}" "${OBJ[@]}" -o "$O/app.elf"
"$BIN/avr-size" "$O/app.elf" | tail -1
"$BIN/avr-objcopy" -O binary -j .text -j .data "$O/app.elf" "$O/app.bin"
"$BIN/avr-objcopy" -O ihex -j .text -j .data "$O/boot.elf" "$O/boot.hex"
python3 tools/mkimg.py "$O/boot.hex" "$O/app.bin" "$O/FZ1.hex" "$O/FZ1.fz1"
