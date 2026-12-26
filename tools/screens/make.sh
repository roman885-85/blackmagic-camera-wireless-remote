#!/bin/bash
# Екрани моста без плати: справжній код src/ui_engine.cpp і src/display_ui.cpp малює кадри на комп’ютері.
#   ./make.sh [куди PNG] [збільшення]      типово — docs/bridge/shots, ×3.  Потрібні clang++ (або CXX=g++) і Python 3.
set -e
H="$(cd "$(dirname "$0")" && pwd)"; O="${1:-$H/../../docs/bridge/shots}"; W="$(mktemp -d "${TMPDIR:-/tmp}/bmpcc-screens.XXXXXX")"
"${CXX:-clang++}" -std=c++17 -O1 -w -I "$H/stub" -I "$H/../../src" -o "$W/screens" "$H/screens.cpp"
mkdir "$W/raw"; "$W/screens" "$W/raw"; python3 -B "$H/topng.py" "$W/raw" "$O" "${2:-3}"
