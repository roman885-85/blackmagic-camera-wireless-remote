#!/bin/bash
# ./shoot.sh папка процессов потоков [-q] имена… — каждый снимок в своём процессе Blender (nice 19); готовые PNG — в папке
cd "$(dirname "$0")"; export OUT=$1 TH=$3; P=$2; shift 3; export Q=""; [ "$1" = "-q" ] && { Q=-q; shift; }; mkdir -p "$OUT"
one() { taskpolicy -b nice -n 19 /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python scenes.py -- $Q -t $TH $1 2>&1 | grep -E --line-buffered 'СНИМОК|ОШИБКА|Error|error|line [0-9]'; rm -f "$OUT/$1.fzb" "$OUT/$1.raw.png" "$OUT/$1.lines.png" "$OUT/$1.txt"; }
export -f one; printf '%s\n' "$@" | xargs -P "$P" -I{} bash -c 'one {}'
