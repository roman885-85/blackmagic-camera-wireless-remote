# Printing on Bambu Lab

**English** · [Українська](bambu.uk.md)

Ready Bambu Studio projects for the FZ-1 unit and the bridge case. One file holds all the parts of the product, laid out on plates. Colours, layers, walls and infill are set: all that is left is to open the file, slice and print.

![All FZ-1 parts: file `FZ-1_usi-detali_AMS`, without AMS `FZ-1_usi-detali_bez-AMS`](pics/en/all-FZ-1.jpg)

*All FZ-1 parts: file `FZ-1_usi-detali_AMS`, without AMS `FZ-1_usi-detali_bez-AMS`*

# 1. Which file to take

1. Open the folder of your printer (list in section 8). The printer is also at the end of the file name: `FZ-1_usi-detali_AMS_X1C.3mf`. The plastic may follow it: `…_X1C_ABS.3mf`; no mark means PETG.
2. With AMS take the `…_AMS` file, without AMS take `…_bez-AMS`. The parts are the same. Without AMS the printer stops on the two-colour plates and waits until you change the filament.

| File | What is in it |
|---|---|
| `FZ-1_usi-detali_AMS`, `FZ-1_usi-detali_bez-AMS` | all FZ-1 parts: 27 pcs on 11 plates |
| `FZ-1_inshi-kiltsia` | 18 rings with another bore, for when the rings from the kit do not fit |
| `FZ-1_probni-detali` | three FZ-1 test pieces |
| `FZ-1_staryi-variant` | the old version of the rail and brackets. They do not fit the new ones |
| `Korpus-mosta_usi-detali_AMS`, `Korpus-mosta_usi-detali_bez-AMS` | all parts of the bridge case: 8 pcs on 5 plates |

⚠ There are several plates in a file. To see all of them, zoom out with the mouse wheel. In the object list every plate has its own line.

# 2. Which plastic

| Plastic | When to use it | Keeps its shape up to | Files for the X1 Carbon |
|---|---|---|---|
| **PETG** | the main one: the loads were calculated for it | 70 °C | no mark |
| **ABS** | heat nearby: spotlights, a car in summer | 87 °C | `…_X1C_ABS` |
| **ASA** | the same, and outdoors: it stands the sun | 100 °C | `…_X1C_ASA` |
| **PLA** | for a trial fit only: it softens near the motors | 57 °C | `…_X1C_PLA` |

The temperatures come from the Bambu Lab data sheets (HDT, 0.45 MPa). Under a constant load a part creeps at a lower temperature too. Both colours of one part must be the same plastic.

## ABS and ASA

- Closed printer only, with the door and the lid shut. The A1, A1 mini, A2L and P1P are not suitable.
- Ventilate the room: these plastics give off harmful fumes while printing.
- Warm up the chamber first: bed at 100 °C for 10–15 min. Take the part off when the plate has cooled down.
- Large parts have a 5–8 mm brim in the files. Break it off after printing. Bracket R (9) and Bracket L (10): also cut the brim out of the slots.
- **Shrinkage is already compensated:** the parts in the files are 0.5 % larger in X and Y. Do not change the scale.
- Without AMS, change the spool at the back during the pause and keep the door shut: the thin first layers can come loose.
- Melt the M3 inserts in at 240–260 °C, a little hotter than in PETG.
- Glue stick is optional: it is a tip for the case when corners lift.

0.5 % is a typical value and varies a little from spool to spool. You can check it on the rail test piece from the file `FZ-1_probni-detali`: it must be 113.0 mm wide. If it is not, set the X and Y scale to 100.5 × 113 ÷ the measured width.

## PLA

Keep the printer door open while printing, otherwise the filament softens in the feeder. UNI band (17) made of PLA may crack when you put it on.

## Another printer

For other printers the files are for PETG only. To switch your file to ABS or ASA:

1. Choose Generic ABS or Generic ASA for both spools.
2. Select the parts on the plate (Cmd+A, on Windows Ctrl+A). Scale: untick “uniform scale”, set 100.5 % for X and Y, leave Z alone.
3. For the large parts: Others → Brim type: Outer brim only, Brim width: 5 mm. Gears, rings and knobs need no brim.

# 3. What to print first

- **FZ-1:** the file `FZ-1_probni-detali`. Try the pieces on as described in “FZ-1 — printing the parts” (instruction 3), and only then print the rest.
- **Bridge case:** plate 1, Template spacer (B3). Hold it against the cage: the holes must line up. Then plates 2, 3 and 4.
- If the case does not need to swivel, print plate 5, Lid without swivel (B7), instead of plates 3 and 4.

# 4. How to print

1. **Open the file:** File → Open Project. Bambu Studio 2.9.2 or newer is needed.
2. **Check the spools:** 1 is graphite, 2 is orange, both of the plastic the file was made for. Assign the AMS colours before printing. On printers with two nozzles, graphite is the right nozzle and orange the left one.
3. **Choose the plate** by clicking on it. Delete what you do not need: only one of the two encoder knobs is used (plate 6), and rings are needed only for your own lenses (plates 8–10).
4. **Slice and print:** Slice plate, then Print plate.

Only the old rail needs supports: its file has them switched on, clean them out of the slots after printing.

# 5. Two colours without AMS

| Part | Start with | Load at the pause |
|---|---|---|
| **Box lid (2)** | graphite | 0.6 mm → orange |
| **Motor cover ЗУМ (zoom) (12)** | orange | 0.6 mm → graphite |
| **Motor cover ФОКУС (focus) (13)** | orange | 0.6 mm → graphite |
| **Body (B1)** | graphite | 0.6 mm → orange; 1 mm → graphite |

1. Load the starting colour and start the print.
2. At the given height the printer pauses by itself.
3. On the printer’s screen unload the filament, load the second one and purge until the colour is clean.
4. Press Resume.

If you do not need the second colour, press Resume at once: the lettering stays as relief.

This is the face of the printed parts:

| ![Box lid (2)](pics/face-lid.jpg) | ![Motor cover ФОКУС (focus) (13), Motor cover ЗУМ (zoom) (12)](pics/face-covers.jpg) | ![Body (B1)](pics/face-b1.jpg) |
|:---:|:---:|:---:|
| Box lid (2) | Motor cover ФОКУС (focus) (13), Motor cover ЗУМ (zoom) (12) | Body (B1) |

# 6. Plates

## `FZ-1_usi-detali`

| ![Plate 1. Box lid (2 colours)](pics/en/FZ-1_usi-detali_AMS-1.jpg) | ![Plate 2. Motor covers (2 colours)](pics/en/FZ-1_usi-detali_AMS-2.jpg) |
|:---:|:---:|
| Plate 1. Box lid (2 colours) | Plate 2. Motor covers (2 colours) |

| ![Plate 3. Box base and clamp](pics/en/FZ-1_usi-detali_AMS-3.jpg) | ![Plate 4. Rail and brackets](pics/en/FZ-1_usi-detali_AMS-4.jpg) |
|:---:|:---:|
| Plate 3. Box base and clamp | Plate 4. Rail and brackets |

| ![Plate 5. Motor housings](pics/en/FZ-1_usi-detali_AMS-5.jpg) | ![Plate 6. Encoder knob (two to choose from) and shoe](pics/en/FZ-1_usi-detali_AMS-6.jpg) |
|:---:|:---:|
| Plate 5. Motor housings | Plate 6. Encoder knob (two to choose from) and shoe |

| ![Plate 7. Plungers and motor pinions](pics/en/FZ-1_usi-detali_AMS-7.jpg) | ![Plate 8. Rings for Nikon 16-85](pics/en/FZ-1_usi-detali_AMS-8.jpg) |
|:---:|:---:|
| Plate 7. Plungers and motor pinions | Plate 8. Rings for Nikon 16-85 |

| ![Plate 9. Rings for Lumix 35-100](pics/en/FZ-1_usi-detali_AMS-9.jpg) | ![Plate 10. Rings for Olympus 14-45](pics/en/FZ-1_usi-detali_AMS-10.jpg) |
|:---:|:---:|
| Plate 9. Rings for Lumix 35-100 | Plate 10. Rings for Olympus 14-45 |

![Plate 11. UNI rings](pics/en/FZ-1_usi-detali_AMS-11.jpg)

*Plate 11. UNI rings*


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

| ![Plate 1. Tooth test kit](pics/en/FZ-1_probni-detali-1.jpg) | ![Plate 2. Rail and motor housing tests](pics/en/FZ-1_probni-detali-2.jpg) |
|:---:|:---:|
| Plate 1. Tooth test kit | Plate 2. Rail and motor housing tests |


## `FZ-1_staryi-variant`

![Plate 1. Old rail (supports in the slots) and brackets](pics/en/FZ-1_staryi-variant-1.jpg)

*Plate 1. Old rail (supports in the slots) and brackets*


## `Korpus-mosta_usi-detali`

| ![Plate 1. Template spacer — print first](pics/en/Korpus-mosta_usi-detali_AMS-1.jpg) | ![Plate 2. Body (2 colours)](pics/en/Korpus-mosta_usi-detali_AMS-2.jpg) |
|:---:|:---:|
| Plate 1. Template spacer — print first | Plate 2. Body (2 colours) |

| ![Plate 3. Lid with neck, bracket, knob](pics/en/Korpus-mosta_usi-detali_AMS-3.jpg) | ![Plate 4. Clamps](pics/en/Korpus-mosta_usi-detali_AMS-4.jpg) |
|:---:|:---:|
| Plate 3. Lid with neck, bracket, knob | Plate 4. Clamps |

![Plate 5. Lid without swivel — instead of B2, B4, B5, B6](pics/en/Korpus-mosta_usi-detali_AMS-5.jpg)

*Plate 5. Lid without swivel — instead of B2, B4, B5, B6*


# 7. Time and filament

Calculated by Bambu Studio 2.9.2 for PETG, time is hours:minutes. Two-colour plates are for AMS and include the prime tower.

| Plate | Graphite, g | Orange, g | A1 mini | A1 | P1S | P2S | X1C | H2S | H2D |
|---|---|---|---|---|---|---|---|---|---|
| §`FZ-1_usi-detali_AMS` | | | | | | | | | |
| 1. Box lid (2 colours) | 3.4 | 11.0 | 0:47 | 0:47 | 0:40 | 0:41 | 0:41 | 0:39 | 0:39 |
| 2. Motor covers (2 colours) | 10.9 | 2.7 | 0:41 | 0:41 | 0:35 | 0:36 | 0:36 | 0:35 | 0:34 |
| 3. Box base and clamp | 80.8 | — | 3:48 | 3:52 | 3:03 | 3:27 | 3:04 | 3:26 | 3:36 |
| 4. Rail and brackets | 101.5 | — | 5:03 | 5:08 | 4:05 | 4:27 | 4:07 | 4:29 | 4:40 |
| 5. Motor housings | 46.9 | — | 2:24 | 2:27 | 1:55 | 2:10 | 1:56 | 2:10 | 2:13 |
| 6. Encoder knob (two to choose from) and shoe | 9.9 | — | 1:10 | 1:11 | 1:04 | 1:06 | 1:05 | 1:06 | 1:06 |
| 7. Plungers and motor pinions | — | 3.5 | 0:35 | 0:36 | 0:33 | 0:34 | 0:34 | 0:33 | 0:33 |
| 8. Rings for Nikon 16-85 | 18.9 | — | 1:21 | 1:22 | 1:11 | 1:15 | 1:12 | 1:15 | 1:18 |
| 9. Rings for Lumix 35-100 | 14.9 | — | 1:18 | 1:19 | 1:10 | 1:14 | 1:12 | 1:15 | 1:16 |
| 10. Rings for Olympus 14-45 | 19.2 | — | 1:36 | 1:37 | 1:27 | 1:33 | 1:28 | 1:34 | 1:37 |
| 11. UNI rings | 17.1 | — | 2:23 | 2:25 | 2:20 | 2:29 | 2:21 | 2:37 | 2:31 |
| §`FZ-1_inshi-kiltsia` | | | | | | | | | |
| 1. Rings for Nikon 16-85, bore −1 mm | 17.7 | — | 1:15 | 1:16 | 1:06 | 1:10 | 1:07 | 1:10 | 1:12 |
| 2. Rings for Nikon 16-85, bore +1 mm | 19.1 | — | 1:38 | 1:39 | 1:29 | 1:34 | 1:30 | 1:36 | 1:37 |
| 3. Rings for Nikon 16-85, bore +2 mm | 18.9 | — | 1:36 | 1:37 | 1:27 | 1:33 | 1:28 | 1:34 | 1:35 |
| 4. Rings for Lumix 35-100, bore −1 mm | 14.9 | — | 1:17 | 1:18 | 1:10 | 1:15 | 1:11 | 1:15 | 1:17 |
| 5. Rings for Lumix 35-100, bore +1 mm | 14.8 | — | 1:17 | 1:18 | 1:09 | 1:14 | 1:11 | 1:15 | 1:16 |
| 6. Rings for Lumix 35-100, bore +2 mm | 15.7 | — | 1:07 | 1:08 | 0:59 | 1:02 | 1:00 | 1:02 | 1:04 |
| 7. Rings for Olympus 14-45, bore −1 mm | 18.9 | — | 1:35 | 1:36 | 1:26 | 1:32 | 1:27 | 1:33 | 1:35 |
| 8. Rings for Olympus 14-45, bore +1 mm | 19.1 | — | 1:36 | 1:37 | 1:26 | 1:33 | 1:27 | 1:34 | 1:36 |
| 9. Rings for Olympus 14-45, bore +2 mm | 19.7 | — | 1:24 | 1:25 | 1:13 | 1:17 | 1:15 | 1:17 | 1:21 |
| §`FZ-1_probni-detali` | | | | | | | | | |
| 1. Tooth test kit | 24.8 | — | 1:30 | 1:31 | 1:15 | 1:17 | 1:16 | 1:16 | 1:18 |
| 2. Rail and motor housing tests | 48.0 | — | 2:17 | 2:20 | 1:48 | 2:00 | 1:49 | 1:59 | 2:05 |
| §`FZ-1_staryi-variant` | | | | | | | | | |
| 1. Old rail (supports in the slots) and brackets | 89.4 | — | 4:05 | 4:09 | 3:14 | 3:37 | 3:15 | 3:36 | 3:47 |
| §`Korpus-mosta_usi-detali_AMS` | | | | | | | | | |
| 1. Template spacer — print first | 2.9 | — | 0:13 | 0:13 | 0:11 | 0:12 | 0:12 | 0:11 | 0:10 |
| 2. Body (2 colours) | 17.9 | 2.2 | 1:01 | 1:02 | 0:50 | 0:51 | 0:51 | 0:50 | 0:50 |
| 3. Lid with neck, bracket, knob | — | 42.0 | 2:12 | 2:14 | 1:49 | 1:58 | 1:50 | 1:58 | 2:02 |
| 4. Clamps | 12.4 | — | 0:48 | 0:50 | 0:40 | 0:43 | 0:41 | 0:42 | 0:44 |
| 5. Lid without swivel — instead of B2, B4, B5, B6 | — | 24.5 | 1:09 | 1:10 | 0:57 | 1:05 | 0:58 | 1:04 | 1:07 |

## Other plastics on the X1 Carbon

| | PETG | ABS | ASA | PLA |
|---|---|---|---|---|
| FZ-1, plates 1–11 | 18:16, 341 g | 16:54, 284 g | 17:45, 284 g | 17:41, 343 g |
| Bridge case, plates 1–4 | 3:34, 77 g | 3:20, 65 g | 3:30, 65 g | 3:27, 78 g |

# 8. Printers

Each has its own folder:

`A1-mini` (A1 mini) · `A1` · `P1S` · `P2S` · `X1C` (X1 Carbon) · `H2S` · `H2D` · `H2D-Pro` (H2D Pro) · `H2C` · `H3C` · `A2L` · `X2D` · `P3C` · `P1P` · `X1` · `X1E`

For all of them: 0.4 mm nozzle, Textured PEI Plate, Generic PETG profile. The program has no such profile for the P1P, so its files use Bambu PETG Basic.

The folders `X1C/ABS`, `X1C/ASA` and `X1C/PLA` use Generic ABS, Generic ASA and Generic PLA. You can choose the profile of your own spool instead, for example Bambu ABS: the shrinkage allowance is in the parts themselves and stays.

# 9. If something is wrong

| What you see | What to do |
|---|---|
| Not all the parts are visible in the program | They are on the neighbouring plates: zoom out with the mouse wheel |
| The program warns about a “floating cantilever” | Motor housing (11), its test piece and UNI band (17): this is expected, print without supports |
| A part comes off the plate | Wash the plate with soap. If that does not help, add a 5 mm brim; for ABS and ASA also warm up the chamber longer |
| ABS or ASA: cracks between layers | Shut the door, warm up the chamber longer, reduce the fan speed |
| Strings between the teeth | Dry the filament: PETG 65 °C, 4–6 h; ABS and ASA 80 °C, 8 h |
| The plate is smooth, not textured | Change the Bed type. Tip: PETG bonds hard to smooth PEI, a thin layer of glue stick makes the part easier to remove |
| A ring is too tight or too loose | Print another one from the file `FZ-1_inshi-kiltsia` |

# 10. What has been checked

Every file has been sliced in Bambu Studio 2.9.2 for its printer: no errors, the colours change at the right height, no part leaves the plate, and the ABS and ASA files are larger by exactly 0.5 %. The files have not been printed on a real printer yet.
