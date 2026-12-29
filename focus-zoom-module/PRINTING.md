# FZ-1 — printing the parts

**English** · [Українська](%D0%94%D0%A0%D0%A3%D0%9A.md)

How to place them on the bed, settings, inserts and fasteners. As of 29 Dec 2026.

The part numbers and names are the same as in the pictures and tables of the PDF “Assembly drawings and documentation”; they are all together on sheet 3 there.

All the STL files are already turned the way they go on the bed: the first face on the bed is the one in the table. **No part needs supports** (overhangs are 45° slopes). Plastic: PETG or ABS (black and orange), 0.4 mm nozzle. **Every part is one colour.** Any slicer will do (PrusaSlicer, Orca, Cura); ready projects for Bambu Lab printers: “Printing on Bambu Lab” (PDF). Why each part lies the way it does: [LOADS.md](LOADS.md).

The file names here are those of the print kit: the ending says how many to print (`_x2` — two). In the folder of the models, `cad/stl/`, the same parts have no quantity in the name: `box-base.stl`, `motor-body.stl`. One exception: `box-knob-lyska_x1` is `box-knob.stl` there.

## Order

1. **Test pieces** — about 75 g of plastic and 3–4 hours of printing in all (slicer estimate); how to try them on: “Assembly drawings and documentation” (PDF), sheet 12. Until they are checked, do not print the motor pinions, the ring gears, the rail or the motor housings:
   - `test-letters-plate` (black) and `test-letters-insert` (orange) — the lettering test: the insert goes into the plate from inside by hand, the letters end up level with the face. If it does not go in, cut the thread off the edge of the letter; if it is loose, never mind: in the box the inserts are clamped;
   - `test-mesh-kit` — the mesh of the module 0.8 teeth and the fit of the motor pinion on the shaft;
   - `rail-test-flange` — the flange of the rail with a short guide: hold it against the front of the cage bottom. The side blocks must rest on the deeper faces, and the 1/4″ screws with M6 washers and the M4 screws must reach the threads through the slots. An M4 nut (37) must drop into pocket no. 1 by itself and take an M4 × 20 screw (36) from the side;
   - `motor-test-slice` (once you have the motors) — the front 12 mm of the motor housing: the fit of the motor, its ears, the inserts, the shaft passage.
2. **Box lid (2) and control dial (56)** — try them on the OLED module (24): the encoder bushing goes through the dial, the dial buttons (4) move freely, the posts match the holes in the board of the module, the window matches the screen. The module was measured from a photo (±0.3–0.5 mm). If it does not match, correct `enc_c`, `btns`, `mod_holes`, `aa_c` in `cad/control_box.scad` and export the STL again.
3. **One ring gear as a trial** (for example the Nikon zoom) — check how it sits on the rubber (see “Ring gears” below), then the rest. With UNI rings, one band: cut it, fasten it on the lens, turn it (“Assembly drawings and documentation” (PDF), sheet 41).
4. **The rest:** box base and frame, encoder knob, clamp or shoe, rail, brackets, motor housings, covers with their inserts, motor pinions, rings.

## Parts and settings

| No. | Name | File | Qty | On the bed | Colour | Layer, mm | Walls | Infill | Seam |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| | **Folder `1-control-box`: control box** |  |  |  |  |  |  |  |  |
| 1 | Box base | `box-base_x1` | 1 | bottom down | black | 0.2 | 4 | 40 % gyroid | rear corner |
| 2 | Box lid | `box-lid_x1` | 1 | face down | black | 0.2 | 4 | 100 % | corner |
| 55 | Box frame | `box-frame_x1` | 1 | flat, letters up | orange | 0.16 | 4 | 100 % | corner |
| 56 | Control dial | `box-dial_x1` | 1 | narrow end | black | 0.12 | 4 | 100 % | corner |
| 3 | Encoder knob | `box-knob-nakatka_x1` or `box-knob-lyska_x1` | 1 of 2 | top down | black | 0.12–0.16 | 4 | 40 % | in the groove |
| 4 | Dial button | `box-dial-button_x2` | 2 | flat side | orange | 0.12 | 4 | 100 % | — |
| | **Folder `2-box-mount`: mounting the control box, clamp or shoe** |  |  |  |  |  |  |  |  |
| 5 | Clamp base | `clamp-base_x1` | 1 | flat back down, V-groove up | black | 0.2 | 4 | 40 % | rear corner |
| 6 | Clamp jaw | `clamp-jaw_x1` | 1 | flat back down, V-groove up | black | 0.2 | 4 | 40 % | rear corner |
| 7 | Shoe | `handle-mount_x1` | 1 | **standing** on the end of the pad; 5 mm brim | black | 0.15–0.2 | 4 | 60 % | back of the pad |
| | **Folder `3-rail-and-arms`: rail and brackets** |  |  |  |  |  |  |  |  |
| 8 | Rail | `rail_x1` | 1 | underside down | black | 0.2 | 5 | 40 % | back of the flange, middle |
| 9 | Bracket R | `arm-r_x1` | 1 | plate down, foot up | black | 0.2 | 5 | 50 % | lens cut-out |
| 10 | Bracket L | `arm-l_x1` | 1 | plate down, foot up | black | 0.2 | 5 | 50 % | lens cut-out |
| | **Folder `4-motor-units`: motor units** |  |  |  |  |  |  |  |  |
| 11 | Motor housing | `motor-body_x2` | 2 | face down | black | 0.2 | 4 | 40 % gyroid | rail side |
| 12 | Motor cover Z (zoom) | `motor-cap-zoom_x1` | 1 | outer side down | black | 0.2 | 4 | 100 % | corner |
| 13 | Motor cover F (focus) | `motor-cap-focus_x1` | 1 | outer side down | black | 0.2 | 4 | 100 % | corner |
| 57 | Insert Z (zoom) | `motor-insert-z_x1` | 1 | flat, letter up | orange | 0.16 | 4 | 100 % | corner |
| 58 | Insert F (focus) | `motor-insert-f_x1` | 1 | flat, letter up | orange | 0.16 | 4 | 100 % | corner |
| 14 | Motor pinion | `pinion-28byj48-z18_x2` | 2 | teeth down | orange | 0.12 | — | 100 % | tooth gap |
| | **Folder `5-lens-rings`: ring gears for your lenses** |  |  |  |  |  |  |  |  |
| 15 | Zoom ring gear | `nikon-zoom-…`, `lumix-zoom-…`, `oly-zoom-…` | 1 per lens | flat, lettering up | black | 0.12–0.16 | 4 | 40 % | tooth gap |
| 16 | Focus ring gear | `nikon-focus-…`, `lumix-focus-…`, `oly-focus-…` | 1 per lens | flat, lettering up | black | 0.12–0.16 | 4 | 40 % | tooth gap |
| | **Folder `6-uni-rings`: UNI, instead of the ring gears** |  |  |  |  |  |  |  |  |
| 17 | UNI band | `uni-band_x2` | 2 per lens | flat, numbers up | black | 0.12–0.16 | 4 | 100 % | ends of the band |
| 18 | UNI spacer | `uni-spacer_x1` | 1 per lens | flat, “+4” up | black | 0.12–0.16 | 4 | 100 % | ends |
| | **Folder `7-printed-fasteners` — printed ABS fasteners, instead of steel; instruction 10** |  |  |  |  |  |  |  |  |
| 60 | Bracket stud | `arm-stud_x4` | 4 | flat side | black | 0.12 | 5 | 100 % | — |
| 61 | Stud nut | `arm-nut_x4` | 4 | plain end down | black | 0.12 | 5 | 100 % | — |
| 62 | Lock comb | `arm-lock_x2` | 2 | flat | black | 0.12 | 5 | 100 % | — |
| 63 | Nut key | `arm-key_x1` | 1 | flat, hexagon up | black | 0.12 | 5 | 100 % | — |
| 64 | Printed screw | `printed-screw_x3` | 3 | flat side | black | 0.12 | 5 | 100 % | — |
| 65 | Box nut | `box-nut_x1` | 1 | flat | black | 0.12 | 5 | 100 % | — |
| 66 | Clamp bolt | `clamp-bolt-37_x2`, `clamp-bolt-44_x2` or `clamp-bolt-52_x2` | 2 | flat side | black | 0.12 | 5 | 100 % | — |
| 67 | Clamp nut | `clamp-nut_x2` | 2 | flat | black | 0.12 | 5 | 100 % | — |

**Test pieces** are in the folder `2-test-pieces`; they are not part of the drive, so they have no numbers:

| File | Qty | On the bed | Colour | Layer, mm | Walls | Infill |
|---|---|---|---|---|---|---|
| `test-letters-plate` | 1 | face down | black | 0.2 | 4 | 100 % |
| `test-letters-insert` | 1 | flat, letters up | orange | 0.16 | 4 | 100 % |
| `test-mesh-kit` | 1 | as it is | any | 0.16 | 3 | 100 % |
| `rail-test-flange` | 1 | as it is | any | 0.2 | 4 | 30 % |
| `motor-test-slice` | 1 | face down | any | 0.2 | 4 | 40 % |

- **The encoder knob (3) depends on the shaft of your OLED module:** small ridges all round (knurled) — `box-knob-nakatka_x1`, one flat side (flatted) — `box-knob-lyska_x1`. Push the knob for the knurled shaft on by hand, without hitting it, and leave ≈ 1 mm to the dial (56): the knob is also pressed. The fit is not verified: if it is tight or loose, correct the Ø over the ribs (`control_box.scad`, `knob()`).
- **Bracket R (9) and bracket L (10)** — one of each is enough for all three lenses (which goes where: [README.md](README.md), “Layout for each lens”). The back must be engraved with “R 9” and “L 10”. Without the engraving they are the old version and do not fit the new rail.
- **UNI rings for one lens** — two UNI bands (17) and one UNI spacer (18). That lens then does not need the ring gears. The folder of the models also has `uni-plate.stl`: a band and a spacer on one bed, the same thing.
- **Mounting the control box:** on a stand leg, the clamp, that is the clamp base and jaw (5, 6); on the cage handle, the shoe (7) or a bought ball head.
- **The printed fasteners** (folder `7-printed-fasteners`) are needed only if you have no steel screws, nuts and washers. ABS only, 100 %, a 4–5 mm brim, X and Y scale 100.5 %. Do not turn them: the bracket stud (60), the printed screw (64) and the clamp bolt (66) are printed lying down, across the layers they would break. Assembly: “Printed fasteners” (PDF).
- **Spares, if you like:** one more dial button (4) and one more motor pinion (14).
- **Seam:** “aligned” or “nearest”, not “random”. On pinions and rings the slicer hides it in a tooth gap: check in the preview that the seam is not on a tip.

**Common for PETG:** nozzle 240–250 °C (better layer bonding), bed 75–85 °C, fan 20–40 % (small parts — dial buttons, letter inserts, pinions, the encoder knob — with a minimum layer time of 8–10 s). Line width 0.45 mm, walls at 40–50 mm/s. Dry the filament for 4–6 h at 65 °C before printing. Elephant’s foot compensation 0.1–0.15 mm: on pinions and rings the teeth are on the bed, on the lid and covers it is the face.

**Other plastics.** PETG is the main one. ABS and ASA stand more heat: ABS up to ~87 °C, ASA up to ~100 °C, and ASA also stands the sun. They need a closed printer with the door shut and a ventilated room; give large parts a 5–8 mm brim. They shrink by about 0.5 %: scale X and Y to 100.5 %, Z stays at 100 %. Melt the M3 inserts in at 240–260 °C. PLA is for a trial fit only: it softens near the motors. Ready projects for ABS, ASA and PLA on the X1 Carbon: “Printing on Bambu Lab” (PDF).

## Shoe (`handle-mount_x1`)

The shoe (7) is printed **standing**: the axis along which it slides into the receiver of the cage handle is vertical; the 26 × 4 mm end of the pad is on the bed. This way the whole T-profile (neck and sole) lies in every layer, and the lips of the sole do not split off along the layers. The part is tall and narrow: **5 mm brim**, PETG, 4 walls, 60 %, layer 0.15–0.2 mm. The 45° nose is at the bottom: it lets the lower end of the sole print without supports.

After printing, remove the brim; if needed, file the sole until it slides easily in the receiver.

## Ring gears (folder `5-lens-rings`)

File name: `lens-ring-id<hole Ø>-z<teeth>`; for example, `nikon-zoom-id72.5-z111_x1` is the zoom ring gear (15) for the Nikon. The kit has 6 ring gears with the calculated hole Ø (calculated from an estimated diameter). The same rings with the hole at −1, +1 and +2 mm are in the folder `3-other-ring-sizes`, in the models `cad/stl/rings/`: 4 variants for each of the six, 24 files in all.

A ring gear is one solid piece: it goes on from the front of the lens and holds on sheet rubber (50) glued inside (self-adhesive rubber 0.5–2 mm or a strip of bicycle inner tube ~0.8–1 mm).

**How to choose a variant:** measure the Ø of the lens ring over its rubber with calipers (in two places, take the smaller). Thickness of the rubber inside = (hole Ø − Ø over the lens rubber) / 2 + 0.2 mm (squeeze). Take the variant that needs the rubber you have (0.5–2 mm). **Both rings of one lens get the same shift** (both −1, both 0, both +1 or both +2): otherwise the motor unit that passes over the neighbouring ring may lose its clearance. If none fits, export your own Ø:

```
openscad --backend=manifold -D 'part="ring"' -D lens_i=0 -D drv=1 -D ring_id=71 -o ring.stl rail.scad
```

(`lens_i`: 0 Nikon, 1 Lumix, 2 Olympus; `drv`: 0 zoom, 1 focus). The teeth and the lettering are recalculated automatically; then run the checks `part="check"`, `chk` 3 and 4 with this Ø in `lenses[]`.

Print it flat: the tooth profile lies in the plane of the layer, which makes it more accurate and stronger. The tooth tips have a 0.4 mm chamfer at both ends and the hole has 0.6 mm chamfers, so elephant’s foot affects neither the mesh nor the fit.

## UNI rings (folder `6-uni-rings`)

Print them flat, as an open arc. The UNI band (17) is printed with a radius larger than in use: on the lens it only bends a little further (strain ≤ 0.8 %), and the teeth, the pads and the lock teeth lie in the layer. Neither supports nor a brim are needed (if the ends lift, add a 3 mm brim and then remove it carefully from the teeth). The walls are thin: with 100 % and 4 walls the parts come out solid.

- The slots between the pads (1.3 mm in the band, 0.8 mm in the UNI spacer (18)) must stay open on the first layer: elephant’s foot compensation 0.1–0.15 mm. If they fuse, cut them open with a knife.
- Seam: on the ends of the band (tongue or tail), not on the tooth tips.
- The numbers on the band are engraved 0.4 mm deep on top; to make them readable, rub in white paint, as with the labels on the control box.
- Cut the band with side cutters at a slot (only the 1.2 mm back is left there) and file the cut.

## Two colours without changing the filament

No part is printed with two filaments: no pauses, no filament changes, no AMS.

- **The orange parts are separate and solid:** the box frame (55), the dial buttons (4), the motor cover inserts (57, 58), the motor pinions (14). Print them together from one orange spool.
- **The letters on the inserts are raised** and go into openings right through the black parts: what you see is solid orange plastic 3–4 mm thick, not one thin layer over black.
- **Orange parts: 100 % infill, 0.16 mm layers (buttons and pinions 0.12):** otherwise the black shows through the colour.
- No glue is needed: in the assembled unit the frame and the inserts are clamped. If a letter does not go into its opening, cut the thread off its edge and do not force it.
- The labels on the end of the box base (1) (“9–12 V”, “USB”) are engraved: you can rub in white acrylic paint or a paint marker and wipe off the excess with alcohol.

## Inserts and fasteners

**M3 inserts (29) — brass, heat-set, 15 pcs.** The hole for them is Ø4.0 × 6 mm: it suits inserts with an outer Ø of 4.6–5.0 and a length of up to 5.7 mm. If yours are different, change `ins_d` and `ins_depth` in `cad/lib/style.scad` and export the STL again. Melt them in with a soldering iron at 220–240 °C, straight, without force; all insert holes run along the Z axis of the part.

- box base (1) — 5: 3 in the board posts (from above), 2 in the bottom (from below);
- box lid (2) — 2: in the bosses on the right, from inside;
- each motor housing (11) — 4: 2 in the front wall from inside (for the motor ears), 2 in the ends of the rear posts.

**All the fasteners** (the same table as in “Assembly drawings and documentation” (PDF), sheet 15):

| No. | What | Qty | Where | Key, mm |
| --- | --- | --- | --- | --- |
| 29 | **M3 insert**, brass, Ø4.6–5.0 × up to 5.7 | 15 | box 7, motor housings 4 each | soldering iron |
| 30 | **M3 × 6 button-head screw**, ISO 7380 | 3 | board → posts of the box base | 2 |
| 31 | **M3 × 6 cap screw**, DIN 912 | 8 | OLED module: 4 (into plastic), motor ears: 2 each | 2.5 |
| 32 | **M3 × 8 countersunk screw**, DIN 7991 | (2) | only for the shoe: shoe → bottom of the box | 2 |
| 33 | **M3 × 8 cap screw**, DIN 912, head up to Ø6 | 5 | motor covers: 2 each (temporary), clamp: 1 | 2.5 |
| 34 | **M3 × 16 countersunk screw**, DIN 7991 | 4 | bracket + motor cover → motor housing | 2 |
| 35 | **M4 × 10 countersunk screw**, DIN 7991 | 2 | rail → cage, in the middle | 2.5 |
| 36 | **M4 × 20 screw**, DIN 912 | 4 | brackets → nuts in the pockets of the rail | 3, L-shaped |
| 37 | **M4 nut**, DIN 934 | 4 | in the pockets of the rail, 2 per side | — |
| 38 | **M5 screw**, DIN 912, length to suit the leg | 2 | clamp: leg Ø16–19 → 30 mm · 20–23 → 35 · 24–27 → 40 · 28–32 → 45 · 33–35 → 50 | 4 |
| 39 | **M5 nut**, DIN 934 | 2 | in the side slots of the clamp base | 8 |
| 40 | **1/4″ rail screw**, 1/4″-20 × 1/2″, low head Ø11–12 | 2 | rail → cage, at the sides | to suit the screw |
| 41 | **M6 washer** | 2 | under the 1/4″ rail screws | — |
| 42 | **1/4″ clamp screw**, 1/4″-20 × 1/2″, head up to Ø15 | 1 | clamp base → box bottom | to suit the screw |
| 43 | **1/4″ nut**, 1/4″-20 | 1 | in the bottom of the box base, from inside | 11 |
| 52 | **M4 washer**, DIN 125, Ø9 × 0.8 | 4 | under the heads of the M4 × 20 screws | — |
| 59 | **M3 × 25 countersunk screw**, DIN 7991 | 2 | base → box lid, from below | 2 |

**Rubber, tape, connectors and cables:**

| No. | What | Qty | Where |
|---|---|---|---|
| 51 | **Rubber washer** Ø24 × 1 mm, required | 1 | between the control box and the clamp: without it the 1/4″ screw reaches the board |
| 50 | **Sheet rubber** self-adhesive, 1–2 mm | strips | in the V-grooves of the clamp; inside the ring gears — thickness by the calculation above |
| 50 | **Rubber 1 mm** without glue, preferably cellular (neoprene, EVA), a strip ~7 mm wide | to suit the UNI ring | under the UNI band or spacer |
| — | Electrical tape | as needed | under the UNI band, if it is loose on one slot and does not close on the next |
| 49 | **Foam tape** double-sided, 1 mm | 22 × 17 mm | the MP1584 module on the bottom of the control box |
| 26, 27 | **GX12-4 socket and GX12-4 plug** | 2 pairs | sockets ЗУМ (zoom) and ФОКУС (focus): right end of the control box; plugs: on the motor cables |
| 25 | **Power socket** 5.5 × 2.1, DC-099, M8 thread (if M11: `dc_d = 11.2` in `control_box.scad`) | 1 | left end of the control box: 9–12 V, centre positive |
| 44, 45 | **ZOOM cable and FOCUS cable** 4 × 0.2 mm² | 2 × ~1.5 m (box on the cage handle: ZOOM ~0.8 m, FOCUS ~0.6 m) | from the motor units to the control box |
| 47 | **Cable tie 2.5 mm** | 2 + ~10 | 2 on the cables inside the motor housings; the rest for the cables along the rig and the stand leg |

**Tightening:** screws into inserts — to the stop plus ~¼ turn; screws straight into plastic (the OLED module) — by hand until they just seat. PETG settles during the first days (it loses 30–50 % of the tension): retighten the clamp, the rail flange and the brackets after a day or two.

**Step-by-step assembly with pictures** — “Assembly drawings and documentation” (PDF): order of work — sheet 10, board — 16–21, control box — 22–29, motor units — 30–33, rail and rings — 34–41, clamp and shoe — 42–43.

## Old version of the rail and brackets

The rail and brackets of issue 2 are kept separately, in the folder `4-old-rail-and-brackets`, in the models `cad/old-rail/stl/`: `old-rail_x1`, `old-arm-r_x1`, `old-arm-l_x1`. They take the places of rail (8) and brackets (9, 10), but **only all together**: an old bracket does not fit the new rail, nor the other way round. Since 27 Dec 2026 the old rail has the same flange as the new one, so the test piece is shared: `rail-test-flange`.

![Old version: a steel strip with two M4 threads in one long slot](docs/sborka/snimki/old-rail-exploded.jpg) ![New version: every nut in its own pocket](docs/sborka/snimki/rail-exploded.jpg)

**How it differs.** The old rail has one long slot on each side, so a bracket can stand anywhere along it. The old brackets have neither the “R 9” or “L 10” engraving nor the scale.

**Why it was replaced.** The brackets came off. The lips of the slot are printed in mid-air and sag, and two M4 nuts (37) do not fit side by side: the screws are 6 mm apart and a nut is 7 mm wide.

**If you use the old version:**

- the print settings are the same as for the new ones, but print the rail with supports in both slots, then clean them out;
- for each bracket use a 7 × 3 × 20 mm steel strip with two M4 threads 6 mm apart instead of the two nuts; slide it into the slot from the front end of the rail. The M4 × 20 screws (36) go without washers;
- fasten the motors with M3 × 16 cap screws (DIN 912), not countersunk ones;
- the Olympus 14-45 lens does not work with it: the head of an M3 screw runs into the flange of the rail.

In the model the strip fits the slot. The joint has not been tried on a camera.
