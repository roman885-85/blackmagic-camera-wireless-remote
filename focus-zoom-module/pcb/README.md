# FZ-1 — factory board instead of the perfboard

![Perfboard, PCB-2 and PCB-1](docs/img/pcb-three.png)

Two boards to choose from. Either one takes the place of the perfboard (19) in the same control box: the same modules, screws, box and firmware. The perfboard variant stays.

| | PCB-2 — factory board, two-layer (53) | PCB-1 — factory board, single-sided (54) |
|---|---|---|
| Copper | on both sides, plated holes | bottom only, holes not plated |
| Wire links | none | 5, on the top |
| Small parts fitted by the factory | possible | no |
| Can be made at home | no | yes, with the 1:1 template |
| Best for | **anyone ordering from a factory** | those who make the board themselves or cannot order a two-layer one |

**Status on 28.12.2026: checked in the model only.** No board has been made, soldered or powered yet.

## Where to start

Document no. 8: `8-FZ-1-factory-board-en.pdf` in the [FZ-1 release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/fz1-2026-12-30-v8.2), 27 sheets. It covers everything step by step: choosing the board, ordering, parts, soldering, wires, fitting into the box, first switch-on, faults.

## How to order

1. Upload one archive to the factory’s site without unpacking it. For PCBWay: `fab/FZ-1-PCB-2-v1-PCBWay.zip` or `fab/FZ-1-PCB-1-v1-PCBWay.zip`. For JLCPCB and other factories: `fab/FZ-1-PCB-2-v1-gerber.zip` or `fab/FZ-1-PCB-1-v1-gerber.zip`. The board in both is the same; only the file names and the way the pad shapes are written differ, so that the preview on the PCBWay site is complete.
2. Parameters: FR-4, 1.6 mm thick, 35 µm copper (1 oz), 73.3 × 34 mm, green mask, white silkscreen, lead-free HASL. Layers: 2 for PCB-2, 1 for PCB-1.
3. To have the factory fit the small parts of PCB-2, add its two files. PCBWay: `fab/FZ-1-PCB-2-v1-BOM-PCBWay.csv` and `fab/FZ-1-PCB-2-v1-Centroid-PCBWay.csv`. JLCPCB: `fab/FZ-1-PCB-2-v1-BOM-JLCPCB.csv` and `fab/FZ-1-PCB-2-v1-CPL-JLCPCB.csv`.

The PCBWay and JLCPCB forms, field by field, are in document no. 8, sheets 11–14.

## What is in the folder

| Folder | Contents |
|---|---|
| `fab/` | gerber archives with drill files, parts lists (BOM), SMD placement (CPL, Centroid), IPC-356 netlist (`.d356`) for the factory’s electrical test |
| `drawings/` | PDF: A3 schematic, layout 2:1 and layers 1:1, fabrication drawing with the drill table, assembly drawings, 1:1 template for making PCB-1 at home |
| `docs/` | the scripts and pictures document no. 8 is built from; the build puts it in `docs/uk` and `docs/en` |
| `3d/` | GLB models of the empty boards; the STEP models and the boards with their parts are in the [release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/fz1-2026-12-30-v8.2); `placement.json` gives the positions of parts, pads and links in the box coordinates |
| `kicad/` | KiCad 10 projects and the shared library `lib` |
| `cad/` | OpenSCAD check: the board with its parts inside the box |
| `tools/` | the scripts that build all of the above |

## Rebuilding

- `./build.sh` builds everything: boards, checks, factory files, 3D, drawings, document no. 8. It takes about 12 minutes; if there are no pictures in `docs/img`, the build makes simple ones of its own, 9 minutes more. It stops at the first error.
- `./build.sh doc` builds document no. 8 only, up to a minute. Use it after replacing the pictures in `docs/img` (keep the names). The build never changes pictures that are already there.

Needed: macOS, KiCad 10, OpenSCAD, Google Chrome, Python 3 and a Python with numpy (the one inside Blender will do). If a program is somewhere else, give its path in `KICAD_APP`, `OPENSCAD` or `NUMPY_PYTHON`.

## If you change the board

- Edit `tools/fz1_design.py`, `tools/board1.py`, `tools/board2.py`. The build overwrites the files in `kicad/`, so changes made in KiCad itself are lost.
- The connections are compared with the perfboard (`../docs/sborka/board_net.py`) and the firmware (`../firmware/common/fz1.h`), the fit with the box (`../cad/control_box.scad`).
- **Do not export PCB-1 for a factory straight from KiCad:** it treats the holes as plated and adds copper on the top. `tools/export.py` makes the correct files.
