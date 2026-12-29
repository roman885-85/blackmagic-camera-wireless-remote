#!/bin/bash
# Проверка движения FZ-1 на компьютере (без платы): ./test/run.sh
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p ../build
c++ -std=c++11 -O1 -Wall -Ishim -I../FZ1 motion_test.cpp ../FZ1/motion.cpp -o ../build/motion_test
../build/motion_test
