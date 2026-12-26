#!/usr/bin/env bash
# Обновить прошивку моста по Wi-Fi: собрать и отправить на http://<адрес>/update
#   tools/ota.sh [адрес=bmpcc.local] [ключ=bmpcc-bridge]
set -euo pipefail
cd "$(dirname "$0")/.."
HOST="${1:-bmpcc.local}"; KEY="${2:-bmpcc-bridge}"
~/.platformio/penv/bin/pio run
curl --fail -sS -m 120 -F "firmware=@.pio/build/esp32-32e/firmware.bin" "http://$HOST/update?key=$KEY"; echo
echo "Мост перезагружается с новой прошивкой."
