# FZ-1 pictures and 3D models — sources (27 Dec 2026)

The printed parts are taken straight from `../*.scad`. Everything bought — modules, fasteners, connectors, motor, camera, cage, lenses, head, stand — was modelled from photos and datasheets, **for pictures only**.

## What is where

| File | What is in it |
|---|---|
| `printed.scad`, `printed2.scad`, `printed_old.scad` | printed parts in their assembled positions (`_old` is the old version of the rail and brackets), the colour is the material |
| `real/*.cpp` | exact models of what is bought: `modules` is the electronics, `hardware` the connectors, fasteners and motor, `lens` the lenses, then `camera`, `cage`, `handle`, `head`, `stand` |
| `real/*.h` | shared by them: `sdf.h` holds the solids and the mesher, `turn.h` the turned parts, then `tilta.h`, `elec.h`, `radio.h` |
| `real/boards.py`, `real/art.py` | board artwork, labels and lettering → `tex/` |
| `real_parts.scad`, `real_cam.scad` | simple models of the same: cable ties, rubber strips, intersection check |
| `fzbox.py`, `fzrig.py` | what stands where: the control box; the rail, motors and cables on the camera |
| `scenes.py`, `pcb.py` | all shots: name → what to show and from where; `pcb.py` is for the factory boards (`../../pcb/3d`) |
| `fzlib.py` | materials, light, camera, writing the shot |
| `screen.py`, `screens.json` | the screen of the box: shots of the firmware itself in the simulator (`firmware/sim`); Ukrainian, or English with `FZ_LANG=en` |
| `fzrt.cpp` | thin outlines and the points for the part numbers (`name.json`) |
| `usd.py`, `real/lite.cpp` | 3D models for viewing (USDZ) and the lighter meshes for them |
| `check.scad`, `cross.py` | intersection checks: simple models against the printed ones (`-D n=1` … `29`); exact models against each other and the parts |

## How to rebuild

You need OpenSCAD 2026.10, Blender 4.5 LTS, Google Chrome (board artwork) and a C++ compiler. Everything is calculated on the processor.

```
cd cad/render
./build.sh                                             # printed parts and simple models → mesh/ (you can name single ones: ./build.sh lid base)
./real/build.sh                                        # exact models → mesh/*.fzm (single ones: ./real/build.sh nano motor)
clang++ -O3 -mavx2 -mfma -std=c++17 fzrt.cpp -lz -o fzrt
./queue.sh "$PWD/out" 3 5 $(cat names.txt)             # shots: 3 processes with 5 threads each, ≈ 1.5 hours on 18 cores
PY=/Applications/Blender.app/Contents/Resources/4.5/python/bin/python3.11
$PY -I -B finish.py -- "$PWD/out" "$PWD/out/gotovo" floor.txt   # the house orange, a clean floor
```

- If `mesh/name.fzm` exists, the scene uses the exact model, otherwise the simple one. `OFF=1` means simple models everywhere, handy for drafts.
- The board artwork is already in `tex/`. To redraw it: `python3 -B real/boards.py`, `python3 -B real/art.py`.
- A draft of one shot: `OUT=$PWD/out /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python scenes.py -- -q -t 4 name`.
- The factory boards: the same commands with the names `pcb1-top`, `pcb2-top`, `pcb-three` and the others from `pcb.py`.
- Shots with the English screen: the same commands with `FZ_LANG=en` and a folder of their own; the screen is visible in six: `control-box`, `control-box-back`, `control-box-exploded`, `box-top`, `clamp-on-leg`, `overview-operator`.
- A 3D model for viewing: first make the meshes lighter (`real/lite.cpp`, the command is at the top of the file), then `MESH="light:$PWD/mesh" … Blender -b --factory-startup --python usd.py -- folder scene=name`.

The finished shots are in `docs/sborka/snimki/` (JPEG and the points for the numbers), those with the English screen in `docs/sborka/snimki-en/`. The documentation is built from them: `FZ_LANG=uk python3 docs/sborka/build.py result.pdf` (or `FZ_LANG=en`); the numbers and names of the parts are in `docs/sborka/parts.py`; the working files are in `/tmp/fz1-sborka-uk` and `/tmp/fz1-sborka-en`.

The strength of the rail (8) was calculated with `../tools/voxfem.cpp`: it splits the finished STL into small cubes and works out the deflection and stress. How to run it is written at the top of the file.
