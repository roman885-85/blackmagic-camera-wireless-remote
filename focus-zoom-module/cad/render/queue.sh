#!/bin/bash
# ./queue.sh папка процессов потоков имена… — общая очередь: каждый процесс Blender берёт следующую сцену (фоновий пріоритет: на macOS лише nice пріоритету не знижує — потрібен taskpolicy -b)
cd "$(dirname "$0")"; export OUT=$1 TH=$3; P=$2; shift 3; mkdir -p "$OUT"
BG=$(command -v taskpolicy >/dev/null && echo 'taskpolicy -b'); export BG
one() { case $1 in pcb*) py=pcb.py;; *) py=scenes.py;; esac      # заводские платы — в pcb.py
  $BG nice -n 19 /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python $py -- -t $TH $1 2>&1 | grep -E --line-buffered 'СНИМОК|ОШИБКА|Error|error|line [0-9]'; rm -f "$OUT/$1.fzb" "$OUT/$1.raw.png" "$OUT/$1.lines.png" "$OUT/$1.txt"; }
export -f one; printf '%s\n' "$@" | xargs -P "$P" -I{} bash -c 'one {}'
