# Printing on Bambu Lab

Ready Bambu Studio projects for the FZ-1 unit, the bridge case and a storage case for all of it. One file holds all the parts of the product, laid out on plates. Layers, walls and infill are set: all that is left is to open the file, slice and print. Every part has one colour, so no AMS is needed.

![All FZ-1 parts: file `FZ-1_usi-detali`](all-FZ-1 =176)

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

![{lid} and {frame}; {mcapf} and {insf}; {B1} and {B20}](letters =176)

| Black part | What goes into it |
|---|---|
| {lid} | {frame} |
| {mcapz} | {insz} |
| {mcapf} | {insf} |
| {B1} | {B20} |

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

Keep the printer door open while printing, otherwise the filament softens in the feeder. {band} made of PLA may crack when you put it on.

## ASA on a printer other than the X1 Carbon

Take the file from the folder `ABS` of your printer and choose Generic ASA for its spool. The shrinkage allowance and the brim are already there, do not change the scale.

# 4. What to print first

- **FZ-1, lettering:** the file `FZ-1_probni-detali`, plates 1 and 2, about half an hour together. Press the orange insert into the black plate from behind with a finger: the letters must go in and end up level with the face. If they do not go in, see section 10.
- **FZ-1, sizes:** plates 3 and 4 of the same file. Try the pieces on as described in {P}, and only then print the rest.
- **Bridge case:** plate 1, {B3}. Hold it against the cage: the holes must line up. Then plates 2–5.
- If the case does not need to swivel, print plate 6, {B7}, instead of plates 3 and 5.
- **Storage case:** last, once the FZ-1 and the bridge case have been tried on the camera. Plates 5 and 1 first: they show whether the latch clicks and the handle moves.
- **Printed fasteners:** one pair first, for example {astud} and {anut} from plate 1. Take the brim off after printing: the nut must run along the whole length by hand.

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
| **Bridge case** | 2 and 4 | {B1} and {B20} |

All other parts fit, except these:

- {rail}, if printed before 27 Dec 2026: plate 4. Brackets engraved “R 9” and “L 10” fit: delete them from this plate.
- {band}, if printed before 27 Dec 2026: plate 9.
- {cbase} and {cjaw}, if the clamp is 50 mm wide and the stand leg is thicker than 31 mm: plate 3. The new clamp is 54 mm wide.

The old parts of the unit (1–4) do not go together with the new ones.

# 7. Printers

Each has its own folder:

%printers

For all of them: 0.4 mm nozzle, Textured PEI Plate, Generic PETG profile. The program has no such profile for the P1P, so its files use Bambu PETG Basic.

The folders `X1C/ABS` and `X1C/ASA` use a printer profile with the chamber warm-up; the spool is SUNLU ABS (nozzle 260 °C, bed 105 °C) or Generic ASA. The folder `X1C/PLA` uses Generic PLA. For the other closed printers the folder `ABS` uses Generic ABS and the standard printer profile.

If there is a profile for exactly your spool, for example SUNLU PETG, it is better to choose that one. The shrinkage allowance is in the parts themselves and stays.

# 8. Plates

## `FZ-1_usi-detali`

%plates FZ-1_usi-detali

## `FZ-1_inshi-kiltsia`

The bore is counted from the ring in the kit. How to measure the lens and choose: {K}. Take both rings of one lens from the same plate.

%rings

## `FZ-1_probni-detali`

%plates FZ-1_probni-detali

## `FZ-1-i-mist_kriplennia`

For real use print it from ABS, from another plastic only to try the fit. Delete the plates and parts you do not need.

| Plate | What it holds | How many you need |
|---|---|---|
| 1 | the FZ-1 brackets on the rail | {astud}: 4; {anut}: 4; {acomb}: 2; {akey}: 1 |
| 2 | the FZ-1 rail, clamp and box | {pscr}: 3; {pnut}: 1; {pbolt}: 2 of one length, 37, 44 or 52 mm; {pcnut}: 2 |
| 3 | the bracket of the bridge | {B21}: 2; {B22}: 1; {B23}: 1; {B24}: 1 |

The rest are spares. Assembly of the FZ-1: {J}, of the bridge: {B}.

%plates FZ-1-i-mist_kriplennia

## `FZ-1_staryi-variant`

%plates FZ-1_staryi-variant 1

## `Korpus-mosta_usi-detali`

%plates Korpus-mosta_usi-detali

## `Keis_usi-detali`

What goes where, how to assemble and open it: {E}.

%plates Keis_usi-detali

# 9. Time and filament

Calculated by Bambu Studio 2.9.2 for PETG. Time is hours:minutes.

%times

## Other plastics on the X1 Carbon

%plastics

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
- `FZ-1_usi-detali`, `v8`: a wider clamp, {cbase} and {cjaw}, for legs of Ø16–35 mm. The other parts are the same.
- `FZ-1-i-mist_kriplennia`, `v9`: all printed fasteners are in one file.

# 12. What has been checked

Every file has been sliced in Bambu Studio 2.9.2 for its printer: no errors and no warnings, no line starts in mid-air, no part leaves the plate, and the ABS and ASA files are larger by exactly 0.5 %. The assembly has been checked on the models. The new box housing, the orange inserts and the storage case have not been printed yet, so start with the lettering test.
