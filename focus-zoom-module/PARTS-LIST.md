# FZ-1 — kit parts list

**English** · [Українська](%D0%A1%D0%9F%D0%98%D0%A1%D0%9E%D0%9A-%D0%94%D0%95%D0%A2%D0%90%D0%9B%D0%95%D0%99.md)

What to print for the assembly, and how many. As of 29 Dec 2026.

The part numbers and names are the same as in the pictures and tables of the PDF “Assembly drawings and documentation”; they are all together on sheet 3 there.

The kit holds **only what the assembly needs**. The number of copies is at the end of the file name (`_x2` — two, `_x1` — one) and in the tables. The files are already turned the way they go on the printer bed; no supports are needed. Plastic: PETG or ABS, 0.4 mm nozzle. Colours: black and orange; every part is printed in **one** colour, with no pauses and no filament changes.

- **Status.** The rail and the brackets have been checked on a computer but not yet tried on the camera. The sizes of the rings, the cage, the TA-QRTH cage handle and the OLED module are estimates from photos and data sheets.

**In total:** the main kit has 24 parts (folders 1, 3, 4, 5), plus the mounting of the control box (folder 2: the clamp — 2 parts, or the shoe — 1) and, if you like, the UNI rings (folder 6: 3 parts) and the printed fasteners (folder 7: 19 parts; the clamp bolts in one length out of three).

## 1-control-box — control box

| No. | Name | File | Qty | On the bed | Colour | Layer, mm | Walls | Infill |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Box base | `box-base_x1` | 1 | bottom down | black | 0.2 | 4 | 40 % gyroid |
| 2 | Box lid | `box-lid_x1` | 1 | face down | black | 0.2 | 4 | 100 % |
| 55 | Box frame | `box-frame_x1` | 1 | flat, letters up | orange | 0.16 | 4 | 100 % |
| 56 | Control dial | `box-dial_x1` | 1 | narrow end | black | 0.12 | 4 | 100 % |
| 3 | Encoder knob | `box-knob-nakatka_x1` or `box-knob-lyska_x1` | 1 of 2 | top down | black | 0.12–0.16 | 4 | 40 % |
| 4 | Dial button | `box-dial-button_x2` | 2 | flat side | orange | 0.12 | 4 | 100 % |

**Print one encoder knob (3) — the one that fits the encoder shaft of your OLED module.** `box-knob-nakatka_x1` is for a knurled shaft (small ridges all round), `box-knob-lyska_x1` for a flatted one (one flat side). In a photo of the same module the shaft looks knurled, but that is from a photo, not a measurement. Push the knob for the knurled shaft on by hand, without hitting it, and leave ≈ 1 mm to the dial (56): the knob is also pressed. The fit is not verified; if it is tight or loose, change the hole in `cad/control_box.scad`, module `knob`.

## 2-box-mount — mounting the control box: clamp or shoe

| No. | Name | File | Qty | On the bed | Colour | Layer, mm | Walls | Infill |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 5 | Clamp base | `clamp-base_x1` | 1 | flat back down, V-groove up | black | 0.2 | 4 | 40 % |
| 6 | Clamp jaw | `clamp-jaw_x1` | 1 | flat back down, V-groove up | black | 0.2 | 4 | 40 % |
| 7 | Shoe | `handle-mount_x1` | 1 | **standing** on the end of the pad; 5 mm brim | black | 0.15–0.2 | 4 | 60 % |

Box on a stand leg: the clamp, that is the clamp base (5) and the clamp jaw (6). Box on the cage handle: the shoe (7). You need both only if you are going to move the box from one to the other.

## 3-rail-and-arms — rail and brackets

| No. | Name | File | Qty | On the bed | Colour | Layer, mm | Walls | Infill |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 8 | Rail | `rail_x1` | 1 | underside down | black | 0.2 | 5 | 40 % |
| 9 | Bracket R | `arm-r_x1` | 1 | plate down, foot up | black | 0.2 | 5 | 50 % |
| 10 | Bracket L | `arm-l_x1` | 1 | plate down, foot up | black | 0.2 | 5 | 50 % |

One bracket R (9) and one bracket L (10) are enough for all three lenses: for another lens the nuts go into other pockets of the rail (8). The brackets are engraved with “R 9” and “L 10”. Which pockets for which lens: “Assembly drawings and documentation” (PDF), sheet 36.

## 4-motor-units — ZOOM and FOCUS motor units

| No. | Name | File | Qty | On the bed | Colour | Layer, mm | Walls | Infill |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 11 | Motor housing | `motor-body_x2` | 2 | face down | black | 0.2 | 4 | 40 % gyroid |
| 12 | Motor cover Z (zoom) | `motor-cap-zoom_x1` | 1 | outer side down | black | 0.2 | 4 | 100 % |
| 13 | Motor cover F (focus) | `motor-cap-focus_x1` | 1 | outer side down | black | 0.2 | 4 | 100 % |
| 57 | Insert Z (zoom) | `motor-insert-z_x1` | 1 | flat, letter up | orange | 0.16 | 4 | 100 % |
| 58 | Insert F (focus) | `motor-insert-f_x1` | 1 | flat, letter up | orange | 0.16 | 4 | 100 % |
| 14 | Motor pinion | `pinion-28byj48-z18_x2` | 2 | teeth down | orange | 0.12 | — | 100 % |

The shaft hole of the motor pinion (14) is variant B (5.15 × 3.1 mm); the fit on your motor is not verified.

## 5-lens-rings — ring gears for the lenses: 6 pieces, one of each

Black, flat, lettering up, layer 0.12–0.16 mm, 4 walls, 40 %. In the file name: `id` — hole Ø, mm; `z` — number of teeth.

| No. | File | Lens | Ring | Ø over the lens rubber (estimate), mm | Hole Ø, mm | Teeth | Rubber inside, mm |
|---|---|---|---|---|---|---|---|
| 15 | `nikon-zoom-id72.5-z111_x1` | Nikon 16-85 | zoom | 72 | 72.5 | 111 | 0.45 |
| 16 | `nikon-focus-id72.5-z101_x1` | Nikon 16-85 | focus | 72 | 72.5 | 101 | 0.45 |
| 15 | `lumix-zoom-id56-z90_x1` | Lumix 35-100 | zoom | 55.5 | 56 | 90 | 0.45 |
| 16 | `lumix-focus-id56-z80_x1` | Lumix 35-100 | focus | 55.5 | 56 | 80 | 0.45 |
| 15 | `oly-zoom-id72-z100_x1` | Olympus 14-45 | zoom | 71.2 | 72 | 100 | 0.6 |
| 16 | `oly-focus-id71.5-z111_x1` | Olympus 14-45 | focus | 70.8 | 71.5 | 111 | 0.55 |

- The ring gear goes on from the front of the lens and holds on sheet rubber (50) glued inside (self-adhesive rubber 0.5–2 mm or a piece of bicycle inner tube). Rubber thickness = (hole Ø − Ø over the lens rubber) / 2 + 0.2 mm; the table shows the calculated value.
- The diameters are calculated from estimates. Measure the Ø of the lens ring over its rubber with calipers (in two places, take the smaller). If it differs from the table by more than 0.5 mm, you need another hole Ø: the files at −1, +1 and +2 mm are in the folder `3-other-ring-sizes`. Both rings of one lens must have the same shift.

## 6-uni-rings — UNI rings instead of the ring gears (optional)

| No. | Name | File | Qty | On the bed | Colour | Layer, mm | Walls | Infill |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 17 | UNI band | `uni-band_x2` | 2 per lens | flat, numbers up | black | 0.12–0.16 | 4 | 100 % |
| 18 | UNI spacer | `uni-spacer_x1` | 1 per lens | flat, “+4” up | black | 0.12–0.16 | 4 | 100 % |

- Thin ring: the UNI band (17) on rubber; thick ring: the band on the UNI spacer (18). They fasten without screws and are cut at a number on the band (Ø under the band, mm), so the rings hardly need exact measuring. A lens with UNI rings does not need the ring gears from folder 5.
- A UNI ring can turn by ~300° at most. For focus by wire on the Lumix and the Olympus (the ring turns without stops) the ring gears are better.
- Under the band and under the spacer: 1 mm rubber without glue. A second lens needs one more such set.

## 7-printed-fasteners — printed fasteners (optional)

| No. | Name | File | Qty | On the bed | Colour | Layer, mm | Walls | Infill |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 60 | Bracket stud | `arm-stud_x4` | 4 | flat side | black | 0.12 | 5 | 100 % |
| 61 | Stud nut | `arm-nut_x4` | 4 | plain end down | black | 0.12 | 5 | 100 % |
| 62 | Lock comb | `arm-lock_x2` | 2 | flat | black | 0.12 | 5 | 100 % |
| 63 | Nut key | `arm-key_x1` | 1 | flat, hexagon up | black | 0.12 | 5 | 100 % |
| 64 | Printed screw | `printed-screw_x3` | 3 | flat side | black | 0.12 | 5 | 100 % |
| 65 | Box nut | `box-nut_x1` | 1 | flat | black | 0.12 | 5 | 100 % |
| 66 | Clamp bolt | `clamp-bolt-37_x2`, `clamp-bolt-44_x2` or `clamp-bolt-52_x2` | 2 | flat side | black | 0.12 | 5 | 100 % |
| 67 | Clamp nut | `clamp-nut_x2` | 2 | flat | black | 0.12 | 5 | 100 % |

- **Brackets to the rail.** The bracket stud (60), the stud nut (61) and the lock comb (62) replace the M4 × 20 screws (36), M4 nuts (37) and M4 washers (52). The quantity is for both brackets. They fit only the rail with the numbers 1–9 on top, not the old version.
- **Rail to the cage.** Two printed screws (64) replace the 1/4″ rail screws (40) with M6 washers (41), and only together with the two steel M4 × 10 screws (35).
- **Clamp and control box.** The third printed screw (64) replaces the 1/4″ clamp screw (42), the box nut (65) replaces the 1/4″ nut (43), the clamp bolt (66) and the clamp nut (67) replace the M5 screws (38) and M5 nuts (39). Take bolts of one length out of three, to suit the stand leg.
- The M3 screws, the M3 inserts and the M4 × 10 screws stay steel.
- Print them from ABS. Steel fasteners are stronger: if you have them, use them.
- How to assemble them, which pockets to use and how to tighten: “Printed fasteners” (PDF).

## Left out of the kit on purpose

- the test pieces `test-letters-plate`, `test-letters-insert`, `test-mesh-kit`, `rail-test-flange`, `motor-test-slice`: not parts of the assembly but a check of the letters, the gear mesh, the rail flange and the motor housing before the main print; they are in a separate folder, `2-test-pieces`;
- ring gears with other hole Ø (−1, +1 and +2 mm from the calculated one): in the folder `3-other-ring-sizes`, 24 files together with the calculated ones;
- the old version of the rail and brackets, `old-rail_x1`, `old-arm-r_x1`, `old-arm-l_x1`: a separate folder; how it differs: [PRINTING.md](PRINTING.md), “Old version of the rail and brackets”;
- `uni-plate`: the UNI band and spacer on one bed, the same as `uni-band` and `uni-spacer`;
- ready projects for Bambu Lab printers: the same parts, already placed on the plates (black and orange ones apart), with the settings: “Printing on Bambu Lab” (PDF).

A factory-made board can be ordered instead of the perfboard (`pcb/README.md`): the printed parts are the same.

Spares, if you like: one more dial button (4) and one more motor pinion (14).

## Common for PETG

For PETG: nozzle 240–250 °C, bed 75–85 °C, fan 20–40 % (small parts — dial buttons, letter inserts, pinions, the encoder knob — with a minimum layer time of 8–10 s), dry the filament for 4–6 h at 65 °C, elephant’s foot compensation 0.1–0.15 mm. Seam: “aligned” or “nearest”, not “random”; on pinions and rings, in a tooth gap, not on a tip.

## Inserts and fasteners

M3 inserts (29) — 15 pcs: 5 in the box base (1), 2 in the bosses of the box lid (2), 4 in each motor housing (11); hole Ø4.0 × 6 mm. All the fasteners: “Assembly drawings and documentation” (PDF), sheet 15; electronics and connectors: sheet 14; what goes where and how it is fixed: sheets 22–43.
