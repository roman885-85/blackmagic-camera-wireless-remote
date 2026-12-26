#!/bin/bash
# Все проверки мастера тремя параллельными частями: all.sh <мастер.html>   (нужны Google Chrome и Python 3.9+; адреса и порты — только 127.0.0.1)
M="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"; cd "$(dirname "$0")" || exit 1; O=$(mktemp -d "${CHROME_TMP:-/tmp}/all-XXXX"); P=()
for k in "блок:" "Wi-Fi,.bin,браузер,вложенные,журнал" "мост, USB:"; do i=${#P[@]}; K=$k; [ "$k" = "мост, USB:" ] && K="USB:"; [ "$k" = "блок:" ] && K="блок: "; python3 -B wizard_test.py "$M" "$K" > "$O/$i.txt" 2>&1 & P+=($!); done
R=0; for p in "${P[@]}"; do wait "$p" || R=1; done; cat "$O"/*.txt; exit $R
