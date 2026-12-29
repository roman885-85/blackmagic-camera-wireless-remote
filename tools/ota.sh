#!/usr/bin/env bash
# Обновить по Wi-Fi: мост — собрать и отправить на http://<адрес>/update; блок FZ-1 — отдать мосту файл .fz1, дальше он сам
# перешлёт его по радио (nRF24). То же делает программа «BMPCC Control» (раздел «Оновлення») — без команд и сборки.
#   tools/ota.sh [адрес=bmpcc.local] [ключ=пароль из src/config.h] — мост
#   tools/ota.sh --fz файл.fz1 [адрес=bmpcc.local] [ключ=…]          — блок FZ-1
# Ключ — пароль собственной точки доступа моста. FORCE=1 — обновить мост, даже если камера пишет или голова едет.
set -euo pipefail
cd "$(dirname "$0")/.."
FZ=""; if [[ "${1:-}" == --fz ]]; then FZ="$2"; shift 2; fi
HOST="${1:-bmpcc.local}"; KEY="${2:-$(sed -n 's/^#define AP_PASSWORD[^"]*"\([^"]*\)".*/\1/p' src/config.h)}"
post() {   # файл, путь
  local out code
  out=$(curl -sS -m 120 -w $'\n%{http_code}' -F "firmware=@$1" "http://$HOST$2") || { echo "Мост $HOST не ответил." >&2; exit 1; }
  code=${out##*$'\n'}; echo "${out%$'\n'*}"
  [[ $code == 200 ]] && return 0
  case "$out" in
    *'"key"'*) echo "Ключ не подошёл: нужен пароль собственной точки доступа моста." >&2 ;;
    *recording*) echo "Камера пишет — сначала остановите запись (или FORCE=1)." >&2 ;;
    *moving*) echo "Голова или кольца движутся — дождитесь остановки (или FORCE=1)." >&2 ;;
    *busy*) echo "Идёт обновление FZ-1 — дождитесь конца." >&2 ;;
    *no_unit*) echo "Блок FZ-1 не на связи: проверьте питание блока и канал радио." >&2 ;;
    *old_fw*) echo "Прошивка блока старше 3.0.0 — первый раз её ставят по USB (мастер прошивки)." >&2 ;;
    *) echo "Мост ответил $code." >&2 ;;
  esac
  exit 1
}
if [[ -n $FZ ]]; then
  post "$FZ" "/api/fz/update?key=$KEY"
  echo "Файл принят, мост передаёт его блоку."
  for _ in $(seq 1 90); do
    sleep 1; st=$(curl -sS -m 5 "http://$HOST/api/fz" || true)
    up=$(sed -n 's/.*"upd":{\([^}]*\)}.*/\1/p' <<<"$st"); [[ -n $up ]] && echo "$up"
    case "$up" in *'"done"'*) echo "Готово."; exit 0 ;; *'"fail"'*) echo "Не получилось — мост может повторить: блок ждёт прошивку." >&2; exit 1 ;; esac
  done
  exit 1
fi
~/.platformio/penv/bin/pio run
post .pio/build/esp32-32e/firmware.bin "/update?key=$KEY${FORCE:+&force=1}"
echo "Мост перезагружается с новой прошивкой."
