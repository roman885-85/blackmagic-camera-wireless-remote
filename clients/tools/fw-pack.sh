#!/bin/bash
# fw-pack.sh — прошивки, які їдуть усередині програми («Пристрій» → «Оновлення»): clients/app/shared/res/fw/
#   • міст — ЗАГАЛЬНИЙ образ: замість вашого AP_PASSWORD — стандартний ключ (свій ключ міст пам’ятає сам, програма повертає його після оновлення);
#   • блок FZ-1 — останній випуск focus-zoom-module/firmware/release/FZ1-fw*.fz1 (інший файл — FZ_IMAGE=…).
# Поруч — manifest.json: версія, файл, SHA-256. Тим самим складом — updates.json для сховища проєкту (оновлення з мережі).
set -e
cd "$(dirname "$0")/../.."; ROOT=$PWD
export PATH="$HOME/.local/node/bin:$HOME/.platformio/penv/bin:$PATH"
KEY=bmpcc-bridge; OUT=$ROOT/clients/app/shared/res/fw; FZ=${FZ_IMAGE:-$(ls "$ROOT"/focus-zoom-module/firmware/release/FZ1-fw*.fz1 | tail -1)}
export PLATFORMIO_BUILD_DIR=$ROOT/.pio/build-public PLATFORMIO_BUILD_FLAGS="-DAP_PASSWORD=\\\"$KEY\\\""
LOG=$(mktemp); nice -n 15 pio run -e esp32-32e > "$LOG" 2>&1 || { tail -30 "$LOG"; exit 1; }
node "$ROOT/clients/tools/fw-pack.mjs" "$ROOT/.pio/build-public/esp32-32e/firmware.bin" "$FZ" "$OUT" "$ROOT/src/config.h"
