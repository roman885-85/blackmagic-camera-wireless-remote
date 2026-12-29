#!/bin/bash
# швидка збірка програми й стенда: one_app.sh [сценарій зерно v]
cd "$(dirname "$0")/.."
bash build.sh 2>&1 | grep -v "^ *\^\|^ *text\|boot.elf" ; bash sim/build.sh 2>&1 | grep -i "error" ; [ $# -gt 0 ] && ./build/app_test "$@"
