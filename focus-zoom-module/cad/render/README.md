# FZ-1 pictures and 3D models — sources (25 Dec 2026)

Detailed models for the pictures: electronics, fasteners, connectors, motor, camera, cage, handle, lenses, head, stand. They were made from photos and datasheets — **for pictures only**. The printed parts are taken straight from `../*.scad`.

| File | What is in it |
|---|---|
| `real_parts.scad` | electronics, connectors, fasteners, motor, cable ties |
| `real_cam.scad` | camera, cage, handle, three lenses, head, stand |
| `printed.scad`, `printed2.scad` | printed parts in their assembled positions, the colour is the material |
| `fzbox.py`, `fzrig.py` | what stands where: the control box; the rail, motors and cables on the camera |
| `scenes.py` | all shots: name → what to show and from where |
| `fzlib.py` | materials, light, camera, writing the shot |
| `screen.py` | the screen of the box, drawn with the font and the lines from `firmware/FZ1/`; Ukrainian, or English with `FZ_LANG=en` |
| `fzrt.cpp` | thin outlines and the points for the part numbers (`name.json`) |
| `check.scad` | intersection check of the detailed models against the printed ones (`-D n=1` … `29`) |

## How to rebuild

You need OpenSCAD 2026.10 and Blender 4.5 LTS. Everything is calculated on the processor.

```
cd cad/render
./build.sh                                             # part meshes → mesh/ (you can name single ones: ./build.sh nano lid)
clang++ -O3 -mavx2 -mfma -std=c++17 fzrt.cpp -lz -o fzrt
./queue.sh "$PWD/out" 5 3 $(cat names.txt)             # shots: 5 processes with 3 threads each, ≈ 1 hour on 18 cores
PY=/Applications/Blender.app/Contents/Resources/4.5/python/bin/python3.11
$PY -I -B finish.py -- "$PWD/out" "$PWD/out/gotovo" floor.txt   # the house orange, a clean floor
```

- A draft of one shot: `OUT=$PWD/out /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python scenes.py -- -q -t 4 name`.
- Shots with the English screen: the same commands with `FZ_LANG=en` and a folder of their own; the screen is visible in six: `control-box`, `control-box-back`, `control-box-exploded`, `box-top`, `clamp-on-leg`, `overview-operator`.
- A 3D model for viewing (USDZ): `… Blender -b --factory-startup --python usd.py -- folder scene=name`.

The finished shots are in `docs/sborka/snimki/` (JPEG and the points for the numbers), those with the English screen in `docs/sborka/snimki-en/`. The documentation is built from them: `FZ_LANG=uk python3 docs/sborka/build.py result.pdf` (or `FZ_LANG=en`); the numbers and names of the parts are in `docs/sborka/parts.py`; the working files are in `/tmp/fz1-sborka-uk` and `/tmp/fz1-sborka-en`.
