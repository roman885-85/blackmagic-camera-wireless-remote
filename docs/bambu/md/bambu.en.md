# Printing on Bambu Lab

Ready Bambu Studio projects for the FZ-1 unit and the bridge case. One file holds all the parts of the product, laid out on plates. Layers, walls and infill are set: all that is left is to open the file, slice and print. No AMS is needed.

![All FZ-1 parts: file `FZ-1_usi-detali_bez-AMS`](all-FZ-1 =176)

# 1. Which file to take

1. Open the folder of your printer (list in section 6). The printer is also in the file name: `FZ-1_usi-detali_bez-AMS_X1C.3mf`.
2. Choose the plastic. PETG is right in the printer’s folder, the others are in the folders `ABS`, `ASA` and `PLA`; those files have a mark in the name: `…_X1C_ABS.3mf`.
3. Take a file from the table. All of them are for one spool and one colour, with no pauses (`bez-AMS` means “without AMS”).

| File | What is in it |
|---|---|
| `FZ-1_usi-detali_bez-AMS` | all FZ-1 parts: 27 pcs on 11 plates |
| `FZ-1_probni-detali` | three FZ-1 test pieces: print them first |
| `FZ-1_inshi-kiltsia` | 18 rings with another bore, for when the rings from the kit do not fit |
| `FZ-1_staryi-variant` | the old version of the rail and brackets. They do not fit the new ones |
| `Korpus-mosta_usi-detali_bez-AMS` | all parts of the bridge case: 8 pcs on 5 plates |

The lettering on the covers and the case can be printed in another colour. The files for that are kept separately, in the folder `2-kolory`, with or without an AMS (section 5).

⚠ There are several plates in a file. To see all of them, zoom out with the mouse wheel. In the object list every plate has its own line.

# 2. Which plastic

| Plastic | When to use it | Keeps its shape up to | Folder for the X1 Carbon |
|---|---|---|---|
| **PETG** | the main one: the loads were calculated for it | 70 °C | `X1C` |
| **ABS** | heat nearby: spotlights, a car in summer | 87 °C | `X1C/ABS` |
| **ASA** | the same, and outdoors: it stands the sun | 100 °C | `X1C/ASA` |
| **PLA** | for a trial fit only: it softens near the motors | 57 °C | `X1C/PLA` |

The temperatures come from the Bambu Lab data sheets (HDT, 0.45 MPa). Under a constant load a part creeps at a lower temperature too.

⚠ Do not combine different plastics in one part: ABS and PETG do not stick to each other.

## ABS and ASA

- Closed printer only, with the door and the lid shut. The A1, A1 mini, A2L and P1P are not suitable.
- Ventilate the room: these plastics give off harmful fumes while printing.
- Wash the plate with warm water and soap and do not touch it with your fingers.
- **The chamber warm-up** is already in the files for the X1 Carbon: the printer waits 6 min by itself before the first layer.
- Take the parts off when the plate has cooled below 40 °C. Keep the door shut until then.
- Large parts have an 8 mm brim, rings have a 5 mm brim inside the bore. Cut it off with a knife after printing.
- **Shrinkage is already compensated:** the parts in the files are 0.5 % larger in X and Y. Do not change the scale.
- Melt the M3 inserts in at 240–260 °C, a little hotter than in PETG.
- Glue stick is optional: it is a tip for the case when corners lift.

The settings for the X1 Carbon were proven by printing on 26 Dec 2026 with SUNLU ABS: the rail, the brackets, a motor housing and a pinion came out without lifting.

0.5 % is a typical value and varies a little from spool to spool. You can check it on the rail test piece from the file `FZ-1_probni-detali`: it must be 113.0 mm wide. If it is not, set the X and Y scale to 100.5 × 113 ÷ the measured width.

## PLA

Keep the printer door open while printing, otherwise the filament softens in the feeder. {band} made of PLA may crack when you put it on.

## Another printer

For other printers the files are for PETG only. To switch your file to ABS or ASA:

1. Choose Generic ABS or Generic ASA for the spool.
2. Select the parts on the plate (Cmd+A, on Windows Ctrl+A). Scale: untick “uniform scale”, set 100.5 % for X and Y, leave Z alone.
3. For the large parts: Others → Brim type: Outer brim only, Brim width: 8 mm. Gears, rings and knobs need no brim.
4. Warm up the chamber before printing: bed at 100 °C for 10–15 min.

# 3. What to print first

- **FZ-1:** the file `FZ-1_probni-detali`. Try the pieces on as described in {P}, and only then print the rest.
- **Bridge case:** plate 1, {B3}. Hold it against the cage: the holes must line up. Then plates 2, 3 and 4.
- If the case does not need to swivel, print plate 5, {B7}, instead of plates 3 and 4.

# 4. How to print

1. **Open the file:** File → Open Project. Bambu Studio 2.9.2 or newer is needed. The ABS and ASA files for the X1 Carbon bring up a notice about modified G-codes: this is the chamber warm-up, confirm it.
2. **Check the spool.** There is one in the Project Filaments list, of the plastic the file was made for. The colour does not matter.
3. **Choose the plate** by clicking on it. Delete what you do not need: only one of the two encoder knobs is used (plate 6), and rings are needed only for your own lenses (plates 8–10).
4. **Slice:** Slice plate.
5. **Send to the printer:** Print plate. In the window that opens, match the filament of the file with “Ext”: this is the external spool. With an AMS, choose the slot you need instead.

⚠ The external spool must be set in the printer to the same plastic as in the file: ABS for an ABS file. Change it on the printer’s screen or in the program, on the Device tab.

On printers with two nozzles the spool goes to the right nozzle.

Only the old rail needs supports: its file has them switched on, clean them out of the slots after printing.

# 5. Two colours

There are four two-colour parts: {lid}, {mcapf}, {mcapz} and {B1}. The files are in the folder `2-kolory` (“two colours”), and each of them also holds all the parts of the product. Both spools must be of the same plastic.

| File | When to take it |
|---|---|
| `…_bez-AMS_2-kolory` | no AMS: the printer pauses by itself and you change the spool |
| `…_AMS` | with AMS: the colours change by themselves |

⚠ Without an AMS do not take the file `…_AMS`: the printer either refuses it or prints everything in one colour without stopping.

## Without AMS, with a pause

%swap

1. Open the file `…_bez-AMS_2-kolory`: File → Open Project. If the program asks, choose “Open as project”, otherwise the pause is lost. The file has one spool: do not add a second one.
2. Slice the plate. A pause mark appears on the layer slider on the right. If it is not there, another file is open.
3. Load the starting colour and send the plate to the printer as in section 4. The order of colours is also in the name of the plate.
4. At the given height the printer pauses by itself. On its screen: Filament → external spool (Ext) → Unload. Insert the second colour → Load, and wait until the colour is clean. With ABS and ASA keep the door shut and change the spool at the back: the thin first layers can come loose.
5. Press Resume.

To add a pause to a part of your own: slice it, move the layer slider to the first layer of the new colour, right-click the slider → “Add Pause”, and slice again.

## With AMS

Spool 1 is graphite, 2 is orange. Assign the AMS colours before printing. On printers with two nozzles, graphite is the right nozzle and orange the left one.

This is the face of the printed parts:

![{lid}](face-lid =55) ![{mcapf}, {mcapz}](face-covers =55) ![{B1}](face-b1 =55)

# 6. Printers

Each has its own folder:

%printers

For all of them: 0.4 mm nozzle, Textured PEI Plate, Generic PETG profile. The program has no such profile for the P1P, so its files use Bambu PETG Basic.

The folders `X1C/ABS` and `X1C/ASA` use a printer profile with the chamber warm-up; the spool is SUNLU ABS (nozzle 260 °C, bed 105 °C) or Generic ASA. The folder `X1C/PLA` uses Generic PLA.

If there is a profile for exactly your spool, for example SUNLU PETG, it is better to choose that one. The shrinkage allowance is in the parts themselves and stays.

# 7. Plates

## `FZ-1_usi-detali`

%plates FZ-1_usi-detali_bez-AMS

## `FZ-1_inshi-kiltsia`

The bore is counted from the ring in the kit. How to measure the lens and choose: {K}. Take both rings of one lens from the same plate.

%rings

## `FZ-1_probni-detali`

%plates FZ-1_probni-detali

## `FZ-1_staryi-variant`

%plates FZ-1_staryi-variant 1

## `Korpus-mosta_usi-detali`

%plates Korpus-mosta_usi-detali_bez-AMS

# 8. Time and filament

Calculated by Bambu Studio 2.9.2 for PETG, one spool. Time is hours:minutes.

%times

## Other plastics on the X1 Carbon

%plastics

# 9. If something is wrong

| What you see | What to do |
|---|---|
| While sending: “Not all filaments used in slicing are mapped” or “More than one filament types have been mapped to the same external spool” | A file for two spools, `…_AMS`, is open. Take `…_bez-AMS` right from the printer’s folder |
| “The filament type setting of external spool is different from the filament in the slicing file” | Set the external spool in the printer to the plastic of the file (section 4) |
| The part should be in two colours, but the printer goes on in one colour without stopping | A file without a pause or `…_AMS` is open. Take `…_bez-AMS_2-kolory` from the folder `2-kolory` (section 5) |
| Bambu Studio closed by itself while slicing | Open the file and slice again. This is a random fault of the program, the file is fine |
| “Floating cantilever” | A file of an older issue is open. Issue 3 gives no such warnings |
| Not all the parts are visible in the program | They are on the neighbouring plates: zoom out with the mouse wheel |
| A part comes off the plate | Wash the plate with soap. If that does not help, add a 5 mm brim; for ABS and ASA also warm up the chamber longer |
| ABS or ASA: cracks between layers | Shut the door, warm up the chamber longer, reduce the fan speed |
| Strings between the teeth | Dry the filament: PETG 65 °C, 4–6 h; ABS and ASA 80 °C, 8 h |
| The plate is smooth, not textured | Change the Bed type. Tip: PETG bonds hard to smooth PEI, a thin layer of glue stick makes the part easier to remove |
| A ring is too tight or too loose | Print another one from the file `FZ-1_inshi-kiltsia` |

# 10. What changed in issue 3

- **The `bez-AMS` files are now for one spool.** In issue 2 they listed two, and a printer without an AMS did not accept such a file.
- **ABS and ASA on the X1 Carbon** use settings proven by printing.
- **Parts with places that printed in mid-air have been corrected:** {band}, {mbody} and its test piece, {mcapz}, {mcapf}, {shoe}, {armr}, {arml}, {B2}, {B4}, {B7}. They fit the parts already printed.
- **What to print again:** {band}, because the thin tongue of its lock started in mid-air. The other parts printed earlier are usable: cut off hanging strings with a knife, if there are any.

# 11. What has been checked

Every file has been sliced in Bambu Studio 2.9.2 for its printer: no errors and no warnings, no line starts in mid-air, the colours change at the right height, no part leaves the plate, and the ABS and ASA files are larger by exactly 0.5 %. The files of issue 3 themselves have not been printed yet.
