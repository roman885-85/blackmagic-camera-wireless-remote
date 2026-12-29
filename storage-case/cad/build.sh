#!/bin/sh
# STL деталей кейса з storage_case.scad: sh build.sh  (OpenSCAD — OPENSCAD=…/OpenSCAD, типово з /Applications)
cd "$(dirname "$0")" && mkdir -p stl; O="${OPENSCAD:-/Applications/OpenSCAD.app/Contents/MacOS/OpenSCAD}"
for q in t1:K1-motor-tray t2:K2-box-bridge-tray t3:K3-ring-tray lid:K4-case-lid latch:K5-latch-x3 handle:K6-carry-handle pin:K7-handle-pin-x2; do
  "$O" --backend=Manifold --export-format binstl -D "part=\"${q%%:*}\"" -o "stl/${q##*:}.stl" storage_case.scad 2>/dev/null && echo "${q##*:}.stl" || echo "ПОМИЛКА: ${q##*:}" &
done; wait
