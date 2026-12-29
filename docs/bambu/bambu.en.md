# Printing on Bambu Lab

**English** · [Українська](bambu.uk.md)

Ready Bambu Studio projects for the FZ-1 unit, the bridge case and a storage case for all of it. One file holds all the parts of the product, laid out on plates. Layers, walls and infill are set: all that is left is to open the file, slice and print. Every part has one colour, so no AMS is needed.

![All FZ-1 parts: file `FZ-1_usi-detali`](pics/en/all-FZ-1.jpg)

*All FZ-1 parts: file `FZ-1_usi-detali`*

# 1. Which file to take

1. Open the folder of your printer (list in section 7). The printer is also in the file name: `FZ-1_usi-detali_X1C_v8.3mf`.
2. Choose the plastic. PETG is right in the printer’s folder, ABS is in the folder `ABS` inside it; those files have a mark in the name: `…_X1C_ABS_v8.3mf`. The X1C also has `ASA` and `PLA`.
3. Take a file from the table.

| File | What is in it | Issue |
|---|---|---|
| `FZ-1_usi-detali` | all FZ-1 parts: 31 pcs on 11 plates | `v8` |
| `FZ-1_probni-detali` | FZ-1 test pieces: print them first | `v7` |
| `FZ-1_inshi-kiltsia` | 18 rings with another bore, for when the rings from the kit do not fit | `v7` |
| `FZ-1-i-mist_kriplennia` | printed fasteners for the FZ-1 and the bridge case instead of steel ones: 42 pcs on three plates, with spares | `v9` |
| `FZ-1_staryi-variant` | the old version of the rail and brackets. They do not fit the new ones | `v7` |
| `Korpus-mosta_usi-detali` | all parts of the bridge case: 9 pcs on 6 plates | `v8` |
| `Keis_usi-detali` | storage case for the whole set: 12 pcs on 5 plates, with a spare latch and a spare pin | `v1` |

⚠ The issue number is at the end of the file name and must match the table. A file with a lower number is old, do not use it.

⚠ There are several plates in a file. To see all of them, zoom out with the mouse wheel. In the object list every plate has its own line.

# 2. Which colour to load

The colour is at the start of the plate name. The black plates come first, the orange ones last.

| File | Black plates | Orange plates |
|---|---|---|
| `FZ-1_usi-detali` | 1–9 | 10 and 11 |
| `FZ-1_probni-detali` | 1, 3 and 4 | 2 |
| `FZ-1-i-mist_kriplennia` | 1, 2 and 3 | none |
| `Korpus-mosta_usi-detali` | 1, 2 and 3 | 4, 5 and 6 |
| `Keis_usi-detali` | 1–4 | 5 |

The program shows all plates in one colour, because the file has one spool. A part gets the colour that is loaded in the printer.

Do not change the spool during a print: there are no pauses in the files. The orange letters and lines are separate solid parts. They go into the black parts from the inside, and the letters end up level with the face:

![Box lid (2) and Box frame (55); Motor cover F (focus) (13) and Insert F (focus) (58); Body (B1) and Face insert (B20)](pics/letters.jpg)

*Box lid (2) and Box frame (55); Motor cover F (focus) (13) and Insert F (focus) (58); Body (B1) and Face insert (B20)*

| Black part | What goes into it |
|---|---|
| Box lid (2) | Box frame (55) |
| Motor cover Z (zoom) (12) | Insert Z (zoom) (57) |
| Motor cover F (focus) (13) | Insert F (focus) (58) |
| Body (B1) | Face insert (B20) |

No glue is needed: after assembly the neighbouring parts hold the insert in place.

# 3. Which plastic

| Plastic | When to use it | Keeps its shape up to | Folder |
|---|---|---|---|
| **PETG** | the main one: the loads were calculated for it | 70 °C | the printer’s folder |
| **ABS** | heat nearby: spotlights, a car in summer | 87 °C | `ABS` in the printer’s folder |
| **ASA** | the same, and outdoors: it stands the sun | 100 °C | `X1C/ASA` |
| **PLA** | for a trial fit only: it softens near the motors | 57 °C | `X1C/PLA` |

The temperatures come from the Bambu Lab data sheets (HDT, 0.45 MPa). Under a constant load a part creeps at a lower temperature too.

The black and the orange plates can be printed in different plastics, for example black in ABS and orange in PETG. Take each plate from the file for its plastic: the parts will fit each other.

## ABS and ASA

- Closed printer only, with the door and the lid shut. The A1, A1 mini, A2L and P1P are not suitable.
- Ventilate the room: these plastics give off harmful fumes while printing.
- Wash the plate with warm water and soap and do not touch it with your fingers.
- **The chamber warm-up** is already in the files for the X1 Carbon: the printer waits 6 min by itself before the first layer. On the other closed printers warm it up yourself before printing: bed at 100 °C for 10–15 min.
- Take the parts off when the plate has cooled below 40 °C. Keep the door shut until then.
- Large parts have an 8 mm brim, rings have a 5 mm brim inside the bore. Cut it off with a knife after printing.
- **Shrinkage is already compensated:** the parts in the files are 0.5 % larger in X and Y. Do not change the scale.
- Melt the M3 inserts in at 240–260 °C, a little hotter than in PETG.
- Glue stick is optional: it is a tip for the case when corners lift.

The settings for the X1 Carbon were proven by printing on 26 Dec 2026 with SUNLU ABS: the rail, the brackets, a motor housing and a pinion came out without lifting.

0.5 % is a typical value and varies a little from spool to spool. You can check it on the rail test piece from the file `FZ-1_probni-detali`: it must be 113.0 mm wide. If it is not, set the X and Y scale to 100.5 × 113 ÷ the measured width.

## PLA

Keep the printer door open while printing, otherwise the filament softens in the feeder. UNI band (17) made of PLA may crack when you put it on.

## ASA on a printer other than the X1 Carbon

Take the file from the folder `ABS` of your printer and choose Generic ASA for its spool. The shrinkage allowance and the brim are already there, do not change the scale.

# 4. What to print first

- **FZ-1, lettering:** the file `FZ-1_probni-detali`, plates 1 and 2, about half an hour together. Press the orange insert into the black plate from behind with a finger: the letters must go in and end up level with the face. If they do not go in, see section 10.
- **FZ-1, sizes:** plates 3 and 4 of the same file. Try the pieces on as described in “FZ-1 — printing the parts” (instruction 3), and only then print the rest.
- **Bridge case:** plate 1, Template spacer (B3). Hold it against the cage: the holes must line up. Then plates 2–5.
- If the case does not need to swivel, print plate 6, Lid without swivel (B7), instead of plates 3 and 5.
- **Storage case:** last, once the FZ-1 and the bridge case have been tried on the camera. Plates 5 and 1 first: they show whether the latch clicks and the handle moves.
- **Printed fasteners:** one pair first, for example Bracket stud (60) and Stud nut (61) from plate 1. Take the brim off after printing: the nut must run along the whole length by hand.

# 5. How to print

1. **Open the file:** File → Open Project. Bambu Studio 2.9.2 or newer is needed. The ABS and ASA files for the X1 Carbon bring up a notice about modified G-codes: this is the chamber warm-up, confirm it.
2. **Check the spool.** There is one in the Project Filaments list, of the plastic the file was made for. Its colour on the screen does not matter.
3. **Choose the plate** by clicking on it. Delete what you do not need: only one of the two encoder knobs is used (plate 1), and rings are needed only for your own lenses (plates 6–9).
4. **Slice:** Slice plate.
5. **Send to the printer:** Print plate. In the window that opens, match the filament of the file with “Ext”: this is the external spool. With an AMS, choose the slot you need instead.

⚠ The external spool must be set in the printer to the same plastic as in the file: ABS for an ABS file. Change it on the printer’s screen or in the program, on the Device tab.

On printers with two nozzles the spool goes to the right nozzle.

Only the old rail needs supports: its file has them switched on, clean them out of the slots after printing.

# 6. If some parts are already printed

| Product | Plates to print | What is on them |
|---|---|---|
| **FZ-1** | 1, 2 and 10 | the new unit housing and the motor covers with their inserts |
| **Bridge case** | 2 and 4 | Body (B1) and Face insert (B20) |

All other parts fit, except these:

- Rail (8), if printed before 27 Dec 2026: plate 4. Brackets engraved “R 9” and “L 10” fit: delete them from this plate.
- UNI band (17), if printed before 27 Dec 2026: plate 9.
- Clamp base (5) and Clamp jaw (6), if the clamp is 50 mm wide and the stand leg is thicker than 31 mm: plate 3. The new clamp is 54 mm wide.

The old parts of the unit (1–4) do not go together with the new ones.

# 7. Printers

Each has its own folder:

`X1C` (X1 Carbon) · `X1` · `X1E` · `X2D` · `P1S` · `P2S` · `P3C` · `A1` · `A1-mini` (A1 mini) · `A2L` · `P1P`

For all of them: 0.4 mm nozzle, Textured PEI Plate, Generic PETG profile. The program has no such profile for the P1P, so its files use Bambu PETG Basic.

The folders `X1C/ABS` and `X1C/ASA` use a printer profile with the chamber warm-up; the spool is SUNLU ABS (nozzle 260 °C, bed 105 °C) or Generic ASA. The folder `X1C/PLA` uses Generic PLA. For the other closed printers the folder `ABS` uses Generic ABS and the standard printer profile.

If there is a profile for exactly your spool, for example SUNLU PETG, it is better to choose that one. The shrinkage allowance is in the parts themselves and stays.

# 8. Plates

## `FZ-1_usi-detali`

| ![Plate 1. Black — box lid, dial, knobs (two to choose from), motor covers](pics/en/FZ-1_usi-detali-1.jpg) | ![Plate 2. Black — box base](pics/en/FZ-1_usi-detali-2.jpg) |
|:---:|:---:|
| Plate 1. Black — box lid, dial, knobs (two to choose from), motor covers | Plate 2. Black — box base |

| ![Plate 3. Black — clamp and shoe](pics/en/FZ-1_usi-detali-3.jpg) | ![Plate 4. Black — rail and brackets](pics/en/FZ-1_usi-detali-4.jpg) |
|:---:|:---:|
| Plate 3. Black — clamp and shoe | Plate 4. Black — rail and brackets |

| ![Plate 5. Black — motor housings](pics/en/FZ-1_usi-detali-5.jpg) | ![Plate 6. Black — rings for Nikon 16-85](pics/en/FZ-1_usi-detali-6.jpg) |
|:---:|:---:|
| Plate 5. Black — motor housings | Plate 6. Black — rings for Nikon 16-85 |

| ![Plate 7. Black — rings for Lumix 35-100](pics/en/FZ-1_usi-detali-7.jpg) | ![Plate 8. Black — rings for Olympus 14-45](pics/en/FZ-1_usi-detali-8.jpg) |
|:---:|:---:|
| Plate 7. Black — rings for Lumix 35-100 | Plate 8. Black — rings for Olympus 14-45 |

| ![Plate 9. Black — UNI rings](pics/en/FZ-1_usi-detali-9.jpg) | ![Plate 10. ORANGE — box frame, dial buttons, cover inserts](pics/en/FZ-1_usi-detali-10.jpg) |
|:---:|:---:|
| Plate 9. Black — UNI rings | Plate 10. ORANGE — box frame, dial buttons, cover inserts |

![Plate 11. ORANGE — motor pinions](pics/en/FZ-1_usi-detali-11.jpg)

*Plate 11. ORANGE — motor pinions*


## `FZ-1_inshi-kiltsia`

The bore is counted from the ring in the kit. How to measure the lens and choose: “FZ-1 — kit parts list” (instruction 2). Take both rings of one lens from the same plate.

| Plate | Lens | Bore | Zoom ring gear (15) | Focus ring gear (16) |
|---|---|---|---|---|
| 1 | Nikon 16-85 | −1 mm | Ø71.5, 109 teeth | Ø71.5, 99 teeth |
| 2 | Nikon 16-85 | +1 mm | Ø73.5, 112 teeth | Ø73.5, 102 teeth |
| 3 | Nikon 16-85 | +2 mm | Ø74.5, 113 teeth | Ø74.5, 103 teeth |
| 4 | Lumix 35-100 | −1 mm | Ø55, 89 teeth | Ø55, 79 teeth |
| 5 | Lumix 35-100 | +1 mm | Ø57, 91 teeth | Ø57, 81 teeth |
| 6 | Lumix 35-100 | +2 mm | Ø58, 93 teeth | Ø58, 83 teeth |
| 7 | Olympus 14-45 | −1 mm | Ø71, 99 teeth | Ø70.5, 109 teeth |
| 8 | Olympus 14-45 | +1 mm | Ø73, 101 teeth | Ø72.5, 112 teeth |
| 9 | Olympus 14-45 | +2 mm | Ø74, 103 teeth | Ø73.5, 113 teeth |

## `FZ-1_probni-detali`

| ![Plate 1. Black — lettering test (plate)](pics/en/FZ-1_probni-detali-1.jpg) | ![Plate 2. ORANGE — lettering test (insert)](pics/en/FZ-1_probni-detali-2.jpg) |
|:---:|:---:|
| Plate 1. Black — lettering test (plate) | Plate 2. ORANGE — lettering test (insert) |

| ![Plate 3. Black — tooth test kit](pics/en/FZ-1_probni-detali-3.jpg) | ![Plate 4. Black — rail and motor housing tests](pics/en/FZ-1_probni-detali-4.jpg) |
|:---:|:---:|
| Plate 3. Black — tooth test kit | Plate 4. Black — rail and motor housing tests |


## `FZ-1-i-mist_kriplennia`

For real use print it from ABS, from another plastic only to try the fit. Delete the plates and parts you do not need.

| Plate | What it holds | How many you need |
|---|---|---|
| 1 | the FZ-1 brackets on the rail | Bracket stud (60): 4; Stud nut (61): 4; Lock comb (62): 2; Nut key (63): 1 |
| 2 | the FZ-1 rail, clamp and box | Printed screw (64): 3; Box nut (65): 1; Clamp bolt (66): 2 of one length, 37, 44 or 52 mm; Clamp nut (67): 2 |
| 3 | the bracket of the bridge | Printed screw (B21): 2; Printed bolt (B22): 1; Printed nut (B23): 1; Printed washer (B24): 1 |

The rest are spares. Assembly of the FZ-1: “FZ-1 — printed fasteners” (instruction 10), of the bridge: “BMPCC bridge — user guide” (instruction 6).

| ![Plate 1. Black — FZ-1 brackets. Studs, nuts, lock combs, keys (with spares)](pics/en/FZ-1-i-mist_kriplennia-1.jpg) | ![Plate 2. Black — FZ-1 rail, clamp and box. Screws, bolts in three lengths, nuts](pics/en/FZ-1-i-mist_kriplennia-2.jpg) |
|:---:|:---:|
| Plate 1. Black — FZ-1 brackets. Studs, nuts, lock combs, keys (with spares) | Plate 2. Black — FZ-1 rail, clamp and box. Screws, bolts in three lengths, nuts |

![Plate 3. Black — bridge case bracket. Screws, bolts, nuts, washers (with spares)](pics/en/FZ-1-i-mist_kriplennia-3.jpg)

*Plate 3. Black — bridge case bracket. Screws, bolts, nuts, washers (with spares)*


## `FZ-1_staryi-variant`

![Plate 1. Black — old rail (supports in the slots) and brackets](pics/en/FZ-1_staryi-variant-1.jpg)

*Plate 1. Black — old rail (supports in the slots) and brackets*


## `Korpus-mosta_usi-detali`

| ![Plate 1. Black — template spacer (print first)](pics/en/Korpus-mosta_usi-detali-1.jpg) | ![Plate 2. Black — body](pics/en/Korpus-mosta_usi-detali-2.jpg) |
|:---:|:---:|
| Plate 1. Black — template spacer (print first) | Plate 2. Black — body |

| ![Plate 3. Black — clamps](pics/en/Korpus-mosta_usi-detali-3.jpg) | ![Plate 4. ORANGE — face insert](pics/en/Korpus-mosta_usi-detali-4.jpg) |
|:---:|:---:|
| Plate 3. Black — clamps | Plate 4. ORANGE — face insert |

| ![Plate 5. ORANGE — lid with neck, bracket, knob](pics/en/Korpus-mosta_usi-detali-5.jpg) | ![Plate 6. ORANGE — lid without swivel (instead of B2, B4, B5, B6)](pics/en/Korpus-mosta_usi-detali-6.jpg) |
|:---:|:---:|
| Plate 5. ORANGE — lid with neck, bracket, knob | Plate 6. ORANGE — lid without swivel (instead of B2, B4, B5, B6) |


## `Keis_usi-detali`

What goes where, how to assemble and open it: “Storage case” (instruction 11).

| ![Plate 1. Black — case lid](pics/en/Keis_usi-detali-1.jpg) | ![Plate 2. Black — ring tray](pics/en/Keis_usi-detali-2.jpg) |
|:---:|:---:|
| Plate 1. Black — case lid | Plate 2. Black — ring tray |

| ![Plate 3. Black — control box and bridge tray](pics/en/Keis_usi-detali-3.jpg) | ![Plate 4. Black — motor tray](pics/en/Keis_usi-detali-4.jpg) |
|:---:|:---:|
| Plate 3. Black — control box and bridge tray | Plate 4. Black — motor tray |

![Plate 5. ORANGE — carry handle, pins, latches (one spare latch and one spare pin)](pics/en/Keis_usi-detali-5.jpg)

*Plate 5. ORANGE — carry handle, pins, latches (one spare latch and one spare pin)*


# 9. Time and filament

Calculated by Bambu Studio 2.9.2 for PETG. Time is hours:minutes.

| Plate | Filament, g | A1 mini | A1 | P1S | P2S | X1C | X2D |
|---|---|---|---|---|---|---|---|
| §`FZ-1_usi-detali` | | | | | | | |
| 1. Black — box lid, dial, knobs (two to choose from), motor covers | 27.5 | 1:41 | 1:43 | 1:25 | 1:28 | 1:26 | 1:29 |
| 2. Black — box base | 30.9 | 2:20 | 2:23 | 2:03 | 2:10 | 2:04 | 2:08 |
| 3. Black — clamp and shoe | 49.9 | 2:59 | 3:02 | 2:31 | 2:54 | 2:32 | 2:54 |
| 4. Black — rail and brackets | 101.5 | 5:03 | 5:08 | 4:06 | 4:28 | 4:07 | 4:28 |
| 5. Black — motor housings | 47.4 | 2:24 | 2:28 | 1:55 | 2:10 | 1:57 | 2:09 |
| 6. Black — rings for Nikon 16-85 | 18.9 | 1:21 | 1:22 | 1:11 | 1:15 | 1:12 | 1:15 |
| 7. Black — rings for Lumix 35-100 | 14.9 | 1:18 | 1:19 | 1:10 | 1:14 | 1:12 | 1:13 |
| 8. Black — rings for Olympus 14-45 | 19.2 | 1:36 | 1:37 | 1:27 | 1:33 | 1:28 | 1:34 |
| 9. Black — UNI rings | 17.1 | 2:23 | 2:25 | 2:20 | 2:29 | 2:21 | 2:27 |
| 10. ORANGE — box frame, dial buttons, cover inserts | 7.1 | 0:37 | 0:38 | 0:33 | 0:34 | 0:34 | 0:33 |
| 11. ORANGE — motor pinions | 3.3 | 0:33 | 0:34 | 0:32 | 0:34 | 0:33 | 0:32 |
| §`FZ-1_inshi-kiltsia` | | | | | | | |
| 1. Black — rings for Nikon 16-85, bore −1 mm | 17.7 | 1:15 | 1:16 | 1:06 | 1:10 | 1:07 | 1:09 |
| 2. Black — rings for Nikon 16-85, bore +1 mm | 19.1 | 1:38 | 1:39 | 1:29 | 1:34 | 1:30 | 1:33 |
| 3. Black — rings for Nikon 16-85, bore +2 mm | 18.9 | 1:36 | 1:37 | 1:27 | 1:33 | 1:28 | 1:32 |
| 4. Black — rings for Lumix 35-100, bore −1 mm | 14.9 | 1:17 | 1:18 | 1:10 | 1:15 | 1:11 | 1:14 |
| 5. Black — rings for Lumix 35-100, bore +1 mm | 14.8 | 1:17 | 1:18 | 1:09 | 1:14 | 1:11 | 1:13 |
| 6. Black — rings for Lumix 35-100, bore +2 mm | 15.7 | 1:07 | 1:08 | 0:59 | 1:02 | 1:00 | 1:02 |
| 7. Black — rings for Olympus 14-45, bore −1 mm | 18.9 | 1:35 | 1:37 | 1:26 | 1:32 | 1:27 | 1:31 |
| 8. Black — rings for Olympus 14-45, bore +1 mm | 19.1 | 1:36 | 1:37 | 1:26 | 1:33 | 1:27 | 1:32 |
| 9. Black — rings for Olympus 14-45, bore +2 mm | 19.7 | 1:24 | 1:25 | 1:13 | 1:17 | 1:15 | 1:17 |
| §`FZ-1_probni-detali` | | | | | | | |
| 1. Black — lettering test (plate) | 1.1 | 0:10 | 0:10 | 0:10 | 0:10 | 0:11 | 0:08 |
| 2. ORANGE — lettering test (insert) | 0.9 | 0:10 | 0:10 | 0:09 | 0:10 | 0:10 | 0:08 |
| 3. Black — tooth test kit | 24.8 | 1:30 | 1:31 | 1:15 | 1:17 | 1:16 | 1:15 |
| 4. Black — rail and motor housing tests | 48.2 | 2:17 | 2:20 | 1:48 | 2:00 | 1:49 | 2:00 |
| §`FZ-1_staryi-variant` | | | | | | | |
| 1. Black — old rail (supports in the slots) and brackets | 89.3 | 4:05 | 4:09 | 3:14 | 3:37 | 3:15 | 3:37 |
| §`Korpus-mosta_usi-detali` | | | | | | | |
| 1. Black — template spacer (print first) | 2.9 | 0:13 | 0:13 | 0:11 | 0:12 | 0:12 | 0:10 |
| 2. Black — body | 16.3 | 0:50 | 0:52 | 0:41 | 0:44 | 0:43 | 0:42 |
| 3. Black — clamps | 12.4 | 0:48 | 0:50 | 0:40 | 0:42 | 0:41 | 0:42 |
| 4. ORANGE — face insert | 1.9 | 0:13 | 0:13 | 0:12 | 0:12 | 0:13 | 0:11 |
| 5. ORANGE — lid with neck, bracket, knob | 42.1 | 2:12 | 2:14 | 1:49 | 1:58 | 1:50 | 1:57 |
| 6. ORANGE — lid without swivel (instead of B2, B4, B5, B6) | 24.5 | 1:09 | 1:10 | 0:57 | 1:05 | 0:58 | 1:05 |
| §`FZ-1-i-mist_kriplennia` | | | | | | | |
| 1. Black — FZ-1 brackets. Studs, nuts, lock combs, keys (with spares) | 8.2 | 0:57 | 0:59 | 0:52 | 0:56 | 0:53 | 0:54 |
| 2. Black — FZ-1 rail, clamp and box. Screws, bolts in three lengths, nuts | 12.7 | 1:18 | 1:20 | 1:10 | 1:12 | 1:11 | 1:11 |
| 3. Black — bridge case bracket. Screws, bolts, nuts, washers (with spares) | 8.6 | 0:56 | 0:57 | 0:50 | 0:52 | 0:51 | 0:51 |
| §`Keis_usi-detali` | | | | | | | |
| 1. Black — case lid | 140.0 | 5:39 | 5:41 | 4:32 | 5:18 | 4:33 | 5:16 |
| 2. Black — ring tray | 170.8 | 6:07 | 6:13 | 4:33 | 4:49 | 4:34 | 4:52 |
| 3. Black — control box and bridge tray | 184.8 | 6:45 | 6:52 | 5:04 | 5:30 | 5:05 | 5:31 |
| 4. Black — motor tray | 168.5 | 6:18 | 6:26 | 4:50 | 5:27 | 4:52 | 5:31 |
| 5. ORANGE — carry handle, pins, latches (one spare latch and one spare pin) | 28.6 | 1:32 | 1:34 | 1:16 | 1:24 | 1:17 | 1:25 |

## Other plastics on the X1 Carbon

| | PETG | ABS | ASA | PLA |
|---|---|---|---|---|
| FZ-1, plates 1–11 | 19:26, 338 g | 23:02, 288 g | 22:43, 288 g | 18:42, 340 g |
| Bridge case, plates 1–5 | 3:39, 76 g | 4:29, 65 g | 4:29, 65 g | 3:31, 76 g |
| Printed fasteners, plates 1–3 | 2:55, 30 g | 4:12, 27 g | 4:10, 27 g | 2:52, 30 g |
| Storage case, plates 1–5 | 20:21, 693 g | 28:58, 596 g | — | — |

# 10. If something is wrong

| What you see | What to do |
|---|---|
| The orange letters do not go into the openings | Cut off the flattened edge of the first layer with a knife. If that does not help, set Quality → X-Y contour compensation to −0.05 mm for the orange plate |
| The letters are clearly below the face | The insert is not pressed in fully: remove plastic strings under it and press again |
| “The filament type setting of external spool is different from the filament in the slicing file” | Set the external spool in the printer to the plastic of the file (section 5) |
| Bambu Studio closed by itself while slicing | Open the file and slice again. This is a random fault of the program, the file is fine |
| “Floating cantilever” | An old file is open. The files with the numbers from section 1 give no such warnings |
| Not all the parts are visible in the program | They are on the neighbouring plates: zoom out with the mouse wheel |
| A part comes off the plate | Wash the plate with soap. If that does not help, add a 5 mm brim; for ABS and ASA also warm up the chamber longer |
| ABS or ASA: cracks between layers | Shut the door, warm up the chamber longer, reduce the fan speed |
| Strings between the teeth | Dry the filament: PETG 65 °C, 4–6 h; ABS and ASA 80 °C, 8 h |
| The plate is smooth, not textured | Change the Bed type. Tip: PETG bonds hard to smooth PEI, a thin layer of glue stick makes the part easier to remove |
| A ring is too tight or too loose | Print another one from the file `FZ-1_inshi-kiltsia` |

# 11. What has changed

## Issue 8

- **Storage case:** a new file, `Keis_usi-detali`.
- **ABS for all closed printers:** X1C, X1, X1E, X2D, P1S, P2S, P3C.
- The files are made for the X1 Carbon, printers like it and the A series.
- The other files are the same as in issue 7: parts printed from them fit.

## Files newer than `v7`

- `Korpus-mosta_usi-detali`, `v8`: the letters on B1 and B20 are solid and can be read from a distance. Print these two parts from the same file.
- `FZ-1_usi-detali`, `v8`: a wider clamp, Clamp base (5) and Clamp jaw (6), for legs of Ø16–35 mm. The other parts are the same.
- `FZ-1-i-mist_kriplennia`, `v9`: all printed fasteners are in one file.

# 12. What has been checked

Every file has been sliced in Bambu Studio 2.9.2 for its printer: no errors and no warnings, no line starts in mid-air, no part leaves the plate, and the ABS and ASA files are larger by exactly 0.5 %. The assembly has been checked on the models. The new box housing, the orange inserts and the storage case have not been printed yet, so start with the lettering test.
