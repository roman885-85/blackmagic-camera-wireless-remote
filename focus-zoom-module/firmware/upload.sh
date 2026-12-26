#!/bin/bash
# Прошивка FZ-1 по USB через загрузчик платы (программатор не нужен):  ./upload.sh /dev/cu.usbserial-XXXX
# Порт — тот, что появился при подключении блока (ls /dev/cu.*). ⚠ Мост BMPCC — тоже CH340 (/dev/cu.usbserial-…):
# открытие ЕГО порта перезагружает мост. Порт моста не указывать.
# Скорость загрузчика: у ядра lgt8fx — 57600, у части заводских плат — 115200; пробуются обе (BAUD="…" — свои).
set -euo pipefail
cd "$(dirname "$0")"
PORT="${1:-}"
[ -n "$PORT" ] || { echo "Вкажіть порт блока / give the port of the box: ./upload.sh /dev/cu.…   Зараз є / now available:"; ls /dev/cu.* 2>/dev/null; exit 1; }
AD="${AVRDUDE_DIR:-$HOME/Library/Arduino15/packages/arduino/tools/avrdude/6.3.0-arduino17}"
[ -f build/FZ1.hex ] || ./build.sh
for B in ${BAUD:-57600 115200}; do
  if "$AD/bin/avrdude" -C "$AD/etc/avrdude.conf" -patmega328p -carduino -P "$PORT" -b "$B" -D \
       -Uflash:w:build/FZ1.hex:i; then
    echo "Прошито / flashed ($B). Консоль / console: 115200, «?» — стан / status."
    exit 0
  fi
  echo "— на $B не вийшло / failed at $B"
done
exit 1
