# Printing on Bambu Lab

Ready Bambu Studio projects for the FZ-1 unit and the bridge case. One file holds all the parts of the product, laid out on plates. Colours, layers, walls and infill are set: all that is left is to open the file, slice and print.

![All FZ-1 parts: file `FZ-1_usi-detali_AMS`, without AMS `FZ-1_usi-detali_bez-AMS`](all-FZ-1 =176)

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
- Large parts have a 5–8 mm brim in the files. Break it off after printing. {armr} and {arml}: also cut the brim out of the slots.
- **Shrinkage is already compensated:** the parts in the files are 0.5 % larger in X and Y. Do not change the scale.
- Without AMS, change the spool at the back during the pause and keep the door shut: the thin first layers can come loose.
- Melt the M3 inserts in at 240–260 °C, a little hotter than in PETG.
- Glue stick is optional: it is a tip for the case when corners lift.

0.5 % is a typical value and varies a little from spool to spool. You can check it on the rail test piece from the file `FZ-1_probni-detali`: it must be 113.0 mm wide. If it is not, set the X and Y scale to 100.5 × 113 ÷ the measured width.

## PLA

Keep the printer door open while printing, otherwise the filament softens in the feeder. {band} made of PLA may crack when you put it on.

## Another printer

For other printers the files are for PETG only. To switch your file to ABS or ASA:

1. Choose Generic ABS or Generic ASA for both spools.
2. Select the parts on the plate (Cmd+A, on Windows Ctrl+A). Scale: untick “uniform scale”, set 100.5 % for X and Y, leave Z alone.
3. For the large parts: Others → Brim type: Outer brim only, Brim width: 5 mm. Gears, rings and knobs need no brim.

# 3. What to print first

- **FZ-1:** the file `FZ-1_probni-detali`. Try the pieces on as described in {P}, and only then print the rest.
- **Bridge case:** plate 1, {B3}. Hold it against the cage: the holes must line up. Then plates 2, 3 and 4.
- If the case does not need to swivel, print plate 5, {B7}, instead of plates 3 and 4.

# 4. How to print

1. **Open the file:** File → Open Project. Bambu Studio 2.9.2 or newer is needed.
2. **Check the spools:** 1 is graphite, 2 is orange, both of the plastic the file was made for. Assign the AMS colours before printing. On printers with two nozzles, graphite is the right nozzle and orange the left one.
3. **Choose the plate** by clicking on it. Delete what you do not need: only one of the two encoder knobs is used (plate 6), and rings are needed only for your own lenses (plates 8–10).
4. **Slice and print:** Slice plate, then Print plate.

Only the old rail needs supports: its file has them switched on, clean them out of the slots after printing.

# 5. Two colours without AMS

%swap

1. Load the starting colour and start the print.
2. At the given height the printer pauses by itself.
3. On the printer’s screen unload the filament, load the second one and purge until the colour is clean.
4. Press Resume.

If you do not need the second colour, press Resume at once: the lettering stays as relief.

This is the face of the printed parts:

![{lid}](face-lid =55) ![{mcapf}, {mcapz}](face-covers =55) ![{B1}](face-b1 =55)

# 6. Plates

## `FZ-1_usi-detali`

%plates FZ-1_usi-detali_AMS

## `FZ-1_inshi-kiltsia`

The bore is counted from the ring in the kit. How to measure the lens and choose: {K}. Take both rings of one lens from the same plate.

%rings

## `FZ-1_probni-detali`

%plates FZ-1_probni-detali

## `FZ-1_staryi-variant`

%plates FZ-1_staryi-variant 1

## `Korpus-mosta_usi-detali`

%plates Korpus-mosta_usi-detali_AMS

# 7. Time and filament

Calculated by Bambu Studio 2.9.2 for PETG, time is hours:minutes. Two-colour plates are for AMS and include the prime tower.

%times

## Other plastics on the X1 Carbon

%plastics

# 8. Printers

Each has its own folder:

%printers

For all of them: 0.4 mm nozzle, Textured PEI Plate, Generic PETG profile. The program has no such profile for the P1P, so its files use Bambu PETG Basic.

The folders `X1C/ABS`, `X1C/ASA` and `X1C/PLA` use Generic ABS, Generic ASA and Generic PLA. You can choose the profile of your own spool instead, for example Bambu ABS: the shrinkage allowance is in the parts themselves and stays.

# 9. If something is wrong

| What you see | What to do |
|---|---|
| Not all the parts are visible in the program | They are on the neighbouring plates: zoom out with the mouse wheel |
| The program warns about a “floating cantilever” | {mbody}, its test piece and {band}: this is expected, print without supports |
| A part comes off the plate | Wash the plate with soap. If that does not help, add a 5 mm brim; for ABS and ASA also warm up the chamber longer |
| ABS or ASA: cracks between layers | Shut the door, warm up the chamber longer, reduce the fan speed |
| Strings between the teeth | Dry the filament: PETG 65 °C, 4–6 h; ABS and ASA 80 °C, 8 h |
| The plate is smooth, not textured | Change the Bed type. Tip: PETG bonds hard to smooth PEI, a thin layer of glue stick makes the part easier to remove |
| A ring is too tight or too loose | Print another one from the file `FZ-1_inshi-kiltsia` |

# 10. What has been checked

Every file has been sliced in Bambu Studio 2.9.2 for its printer: no errors, the colours change at the right height, no part leaves the plate, and the ABS and ASA files are larger by exactly 0.5 %. The files have not been printed on a real printer yet.
