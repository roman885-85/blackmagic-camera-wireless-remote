#!/bin/bash
# зібрати й запустити один файл стенда: one.sh файл.cpp [аргументи]
set -euo pipefail
cd "$(dirname "$0")/.."
n=$(basename "$1" .cpp); shift
clang++ -std=c++17 -O2 -w -Isim/host -Isim -I"${BRIDGE_SRC:-../../src}" "sim/$n.cpp" -o "build/$n"
exec perl -e 'alarm 60; exec @ARGV' "./build/$n" "$@"
