#!/bin/bash
# ./queue.sh папка процессов потоков имена… — общая очередь: каждый процесс Blender берёт следующую сцену (nice 19)
cd "$(dirname "$0")"; export OUT=$1 TH=$3; P=$2; shift 3; mkdir -p "$OUT"
one() { nice -n 19 /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python scenes.py -- -t $TH $1 2>&1 | grep -E --line-buffered 'СНИМОК|ОШИБКА|Error|error|line [0-9]'; rm -f "$OUT/$1.fzb" "$OUT/$1.raw.png" "$OUT/$1.lines.png" "$OUT/$1.txt"; }
export -f one; printf '%s\n' "$@" | xargs -P "$P" -I{} bash -c 'one {}'
