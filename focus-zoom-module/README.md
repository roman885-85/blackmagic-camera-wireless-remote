# FZ-1 — device and firmware description

**English** · [Українська](%D0%A7%D0%98%D0%A2%D0%90%D0%99.md)

A home-made focus and zoom drive for the BMPCC 4K: how it is built, how to control it, the menu, the radio, the firmware. As of 28 Dec 2026.

The drive turns both rings of the lens, focus and zoom. You can control it by hand on the control box, from BMPCC Control (the app and the web page of the bridge, over the nRF24 radio) and from the Fomako KC608 Pro controller. All parts are freely available in Ukraine; the housings and the mechanics are 3D-printed, and the models are ready to print. The sizes of the cage, the cage handle, the lens rings and the stand leg are estimates from photos and descriptions: check them by measuring and with the test pieces before printing (the list is in “What to measure before printing”).

The numbers and names of the parts are the same as in the other instructions; all of them together are in “Assembly drawings and documentation” (PDF), sheet 3.

**Where to look:**

- assembly, soldering, wiring diagram, first power-up, troubleshooting — “Assembly drawings and documentation” (PDF), 47 sheets;
- what to print and how many — [PARTS-LIST.md](PARTS-LIST.md);
- how to print — [PRINTING.md](PRINTING.md); why the parts lie on the bed the way they do — [LOADS.md](LOADS.md);
- a factory-made board instead of the perfboard: drawings, order files, assembly — `pcb/README.md`;
- printing on Bambu Lab printers — “Printing on Bambu Lab” (PDF);
- the case of the bridge on the right side of the cage — “BMPCC bridge — user guide” (instruction 6), section “Bridge case”;
- paths such as `cad/…` and `firmware/…` are in the source folder `focus-zoom-module`.

## How it sits on the camera

- The camera is in a Tilta TA-T01-B cage on a Zifon YT-1500 Pro head (FZ-1 is light: the head is already near its limit of 2–2.2 kg).
- **The rail (8)** is fixed by its flange to the front of the cage bottom and runs forward under the lens. The underside of the cage stays free: the plate of the head goes on as before.
- **Two motor units** sit under the lens on either side: seen from behind the camera, ZOOM is at the lower right (−45°), FOCUS at the lower left (−135°). On every lens the motors turn **both** rings: for three lenses that makes 6 ring gears and the same 2 motor units.
- **The control box** is on a stand leg, on the clamp (“Assembly drawings and documentation” (PDF), sheet 5), or on the cage handle, on the shoe (7) (sheet 6).
- The top of the cage (cage handle, SSD holder) is taken, the bridge is on the right, the camera sockets are on the left: FZ-1 uses only the front end of the cage bottom.

![The control box on a stand leg](docs/sborka/snimki-en/overview-operator.jpg)

## Mounting to the cage — the rail (`cad/rail.scad`)

- The 113 × 6 mm flange goes on the front of the cage bottom (“Assembly drawings and documentation” (PDF), sheet 35). The front end of the bottom is a step: the middle stands forward, and the faces with the 1/4″ holes lie 22.7 mm deeper. So the flange has a block on each side that reaches these faces:
  - **two 1/4″ rail screws (40)** (1/4″-20 × 1/2″) **with M6 washers (41)** are the main fastening. Their heads are sunk in the pockets of the blocks, under them is a 5 mm wall, and ≈ 6 mm of thread goes into the cage; slots ±3.2 mm. The head is low (button or flat camera type, Ø11–12); an ordinary cap head fits too;
  - **two M4 × 10 countersunk screws (35)** (DIN 7991) in the middle are the second support; slots ±1.2 mm, heads ≈ 1.2 mm below the face. A gap of 0.6 mm stays here between the flange and the cage: do not close it.
- Order: the 1/4″ screws finger-tight → M4 finger-tight → the guide to the middle of the lens → tighten the 1/4″ screws (≈ 1–1.3 N·m) → M4 until they just touch. If a 1/4″ screw bottoms in its hole and does not clamp, add a second M6 washer.
- First the test piece `rail-test-flange` (the flange of the rail with a short guide): the blocks must rest on the deeper faces and the screws must go into the threads. The sizes of the step and the holes are from photos, ±0.5 mm.
- The guide is 30 × 14 × 104 mm. On its top are the pockets for the M4 nuts (37): nine on each side, every 10 mm, numbered 1–9. Between the nut and the bracket there is a solid 5 mm wall.

## Motor units and brackets (`cad/motor_unit.scad`, `cad/rail.scad`)

- **Bracket R (9) and bracket L (10):** the foot, 49 mm long, rests against the side of the rail, and its lip lies on the top. **Two M4 × 20 screws (36) with M4 washers (52) clamp the foot to the wall of the rail**; the M4 nuts (37) sit in two pockets with one empty pocket between them. The slots of the foot allow 10 mm of travel along the rail. The back is engraved with “R 9” or “L 10” and a scale: the distance from the lens axis to the motor axis. Pockets and distance for each lens: “Assembly drawings and documentation” (PDF), sheet 36.
- **The motor unit** sits on the plate of the bracket: **two M3 × 16 countersunk screws (34) go through the long slots of the bracket and the motor cover into the M3 inserts (29) in the rear posts of the motor housing (11)**. Fit it on the table, by the scale: on the camera a key cannot reach the screws of the FOCUS unit on the Nikon and of the ZOOM unit on the Olympus. If the mesh clearance is wrong, take the bracket off, move the unit by 0.2–0.5 mm and put it back.
- A motor unit stands **pinion forward** (the bracket behind it) or **pinion towards the camera** (the bracket in front of it). In the second case the brackets change sides: R stands on the left, L on the right.
- **Layout rule:** a motor housing may pass over the other ring only if it sits higher than the teeth of that ring (clearance ≥ 1.5 mm), so the ring gears have different walls (3 or 7–7.5 mm).
- **You need two brackets, one R and one L:** every lens uses both, and they are enough for all three lenses (a spare is optional).
- The slots of the brackets allow a distance from the lens axis to the motor axis of 38–53 mm, but the corner of the motor housing clears the foot only up to ~52.8 mm.

## Layout for each lens (`cad/rail.scad`, table `lenses[]`)

| Lens | Rings, from the camera forward | Motor pinions face | On the right, ZOOM | On the left, FOCUS | Passes over the other ring | Sheet |
|---|---|---|---|---|---|---|
| Nikon AF-S DX 16-85 VR (with an F → MFT adapter) | focus (59.8) → zoom (96.3) | forward | bracket R (9) | bracket L (10) | the ZOOM motor unit — over the focus ring | 37 |
| Lumix G Vario 35-100 | zoom (27.5) → focus (41.5) | the camera | bracket L (10) | bracket R (9) | the ZOOM motor unit — over the focus ring | 38 |
| Olympus ZD 14-45 (with a 4/3 → MFT adapter) | zoom (52.6) → focus (81.4) | forward | bracket R (9), right against the flange of the rail | bracket L (10) | the FOCUS motor unit — over the zoom ring | 39 |

In brackets: the distance from the front face of the cage bottom to the middle of the ring, mm (an estimate — measure it). Right and left are as seen from behind the camera. The last column gives the sheets of “Assembly drawings and documentation” (PDF).

- **Nikon:** set the focus (M/A–M) and VR switches BEFORE you install the FOCUS motor unit: you cannot reach them afterwards.
- **Lumix:** the motor units extend past the front of the lens but do not enter the picture (check 5); do not use the lens hood. Beyond the 35 mm mark the zoom ring goes on for another ~40° into its parking range (the lens collapses), so in the menu set the zoom limit at the 35 mm mark and not at the very end of the travel.
- **Olympus (14 mm is a wide angle):** nothing is in front of the lens.
- **Changing the lens:** take off the brackets and the ring gears; move the M4 nuts (37) to the other pockets; on the table, set the motor units by the scale and turn them round where needed; put on the ring gears of the other lens, fit the brackets, set the limits again.
- **Checks in the model** (`rail.scad`, `part="check"`, `lens_i` 0–2, `chk` 1–7: the rail; the brackets; the motor units with the lens, the rings and the cage with an estimated camera grip; one motor unit against the other; the field of view from the front element at the widest angle; the screws, washers and nuts; the access of the key to the M4 × 20 screws): all 21 are empty, nothing intersects. A separate check shows that a nut cannot come out sideways or turn, and that the bracket cannot shift while the screws are in.

## Ring gears

| No. | Lens | Ring | Ø over the lens rubber (estimate), mm | Hole Ø, mm | Wall, mm | Teeth | Ratio | Rubber*, mm | All hole Ø in `stl/rings/` (teeth) |
|---|---|---|---|---|---|---|---|---|---|
| 15 | Nikon 16-85 | zoom | 72 | 72.5 | 7 | 111 | 6.17 | 0.45 | 71.5 / 72.5 / 73.5 / 74.5 (109 / 111 / 112 / 113) |
| 16 | Nikon 16-85 | focus | 72 | 72.5 | 3 | 101 | 5.61 | 0.45 | 71.5 / 72.5 / 73.5 / 74.5 (99 / 101 / 102 / 103) |
| 15 | Lumix 35-100 | zoom | 55.5 | 56 | 7 | 90 | 5.00 | 0.45 | 55 / 56 / 57 / 58 (89 / 90 / 91 / 93) |
| 16 | Lumix 35-100 | focus | 55.5 | 56 | 3 | 80 | 4.44 | 0.45 | 55 / 56 / 57 / 58 (79 / 80 / 81 / 83) |
| 15 | Olympus 14-45 | zoom | 71.2 | 72 | 3 | 100 | 5.56 | 0.6 | 71 / 72 / 73 / 74 (99 / 100 / 101 / 103) |
| 16 | Olympus 14-45 | focus | 70.8 | 71.5 | 7.5 | 111 | 6.17 | 0.55 | 70.5 / 71.5 / 72.5 / 73.5 (109 / 111 / 112 / 113) |

\* Thickness of the sheet rubber (50) inside the ring gear, mm = (hole Ø − Ø over the lens rubber) / 2 + 0.2 (squeeze). The ring gears are 6 mm wide.

- The ring gears are solid, without a split or screws: they go on from the front of the lens (hole Ø = the largest lens Ø in front of the ring + 0.5) and hold on sheet rubber glued inside (self-adhesive rubber or bicycle inner tube). The teeth have no joint and nothing sticks out, so the ring turns without limits. Engraved on the end face: lens · ЗУМ/ФОКУС (zoom/focus) · hole Ø · number of teeth.
- **Variant rule:** both ring gears of one lens get **the same shift** from the calculated hole Ø (both −1, both 0, both +1 or both +2): the motor unit that passes over the other ring then moves away together with it and the clearance stays. If you need different ones, change the Ø in `lenses[]` and run checks 3 and 4. How to choose a variant and export your own Ø: [PRINTING.md](PRINTING.md), “Ring gears”.
- **Nikon focus** is a mechanical ring with ~114° of travel and no stops: find zero by running past ∞. The ring has some play: approach a point from the same side; at the end of its travel the ring slips (the AF-S clutch).
- **Lumix and Olympus focus is by wire:** the ring has no stops, and the lens moves its focus according to the signal of the ring (camera in MF). The response depends on the turning speed, so for repeatable points use a low constant speed.
- **Zoom** rings are mechanical, with stops. Set the travel limits once in the menu of the control box, again for each lens.

## Universal UNI rings (`cad/uni_ring.scad`)

They follow the PDMOVIE Universal Lens Follow Focus Gear Ring (a flexible toothed band with a lock without screws) but the design is FZ-1’s own: module 0.8, 6 mm wide, a motor pinion with 18 teeth. Pictures: “Assembly drawings and documentation” (PDF), sheet 41.

- **UNI band (17)** (`uni-band_x2`): teeth outside, pads with slots inside, which let the band bend. The band starts with a thin **tongue with three lock teeth** and ends with a **tail**. The tail goes round the lens and lies **on the tongue**, and the lock teeth enter the slots of the tail. The tension of the band itself presses the tail to the tongue; the walls of the lock teeth are radial, so no force pushes them apart. On the end face of the band: the numbers 56…80 and “UNI”.
- **UNI spacer (18)** (`uni-spacer_x1`, marked “+4”): a comb 4 mm thick, smooth outside. It goes under the band.
- **Thin ring** — the band on rubber (3 mm wall), for lens rings of Ø 52…81 mm. **Thick ring** — the band on the spacer (7 mm wall), for Ø 44…72 mm. As with the ring gears, the motor unit of the thick ring passes over the thin one (clearance above the teeth ≥ 1.5 mm).
- **A set for one lens:** 2 bands and 1 spacer (~6 g each). Which ring is thick is the same as with the ring gears: Nikon and Lumix — zoom thick, focus thin; Olympus — focus thick, zoom thin.

**Where to cut.** Ø under the band = Ø of the lens ring + 2 mm (1 mm rubber) + another 8 mm if the band is on the spacer. Cut **at the slot right after the number** (on the side of the tail end), so that the number stays on the band.

| Ø under the band, mm | Cut at number |
|---|---|
| 54.0–57.7 | 56 |
| 57.8–60.8 | 59 |
| 60.9–63.4 | 62 |
| 63.5–66.1 | 65 |
| 66.2–69.2 | 68 |
| 69.3–72.3 | 71 |
| 72.4–75.3 | 74 |
| 75.4–78.4 | 77 |
| 78.5–81.5 | 80 |
| 81.6–83.0 | do not cut |

Each number also works ~1 mm beyond the ends of its row, so a small measuring error does no harm. Do not go above 83 mm: the distance between the axes would exceed ~52.8 mm and the corner of the motor housing would touch the foot of the bracket.

**Your lenses** (the ring diameters are still estimates; measure them first):

| Lens | Ring | UNI ring | Ø under the band | Cut at |
|---|---|---|---|---|
| Nikon 16-85 | zoom | thick | 82 | do not cut |
| Nikon 16-85 | focus | thin | 74 | 74 |
| Lumix 35-100 | zoom | thick | 65.5 | 65 |
| Lumix 35-100 | focus | thin | 57.5 | 56 |
| Olympus 14-45 | zoom | thin | 73.2 | 74 |
| Olympus 14-45 | focus | thick | 80.8 | 80 |

A thin band cut “at 74” fits both the Nikon focus and the Olympus zoom.

**How to put it on:**

1. Measure the Ø of the lens ring over the rubber with calipers (or wrap a strip of paper around it: length / 3.14) and choose the number from the table.
2. **1 mm rubber** — a strip ~7 mm wide around the lens ring, ends butted together, no glue: the tension of the band holds it. Soft foam rubber is better (neoprene, EVA): the band is easier to close. Do not use anything thicker than 1.5 mm: with the Nikon the ZOOM motor unit is already near the end of the slots.
3. **Thick ring:** wrap the UNI spacer over the rubber (smooth side out) and cut off the rest at one of its slots so that the ends meet (a gap of up to 1–2 mm). Put the joint where the lock of the band will be: the pinion never gets there.
4. **UNI band:** cut it with side cutters at the slot right after the number you need, and file the cut.
5. Lay the tongue on the lens (on the rubber or the spacer), lock teeth outwards. Wrap the band round with its teeth outwards, pull the tail over the tongue with your fingers and lower it: the lock teeth enter the slots of the tail, and the end of the tail lies on the smooth part of the tongue.
6. **Only a little tension is needed.** Check: turn the lens ring by the band up to its stop and slightly further: the band must not slip. If the band is loose on one slot and cannot be closed on the next, wind 1–2 layers of electrical tape under the band and close it on the first one. No tool is needed to close it; if you cannot do without one, it is too tight ([LOADS.md](LOADS.md)).
7. Turn the ring so that **the lock is on the side opposite the motor**. Slide the motor unit along the slots of the bracket until it meshes with a little play, as with the ring gears.

**Limitations:**

- The lock takes ~27 mm of the circle and the motor pinion cannot pass it, so the ring can travel no more than ~300°. For the zooms and the Nikon focus (less than half a turn) this is more than enough.
- The focus of the Lumix and the Olympus is by wire, without stops: the ring gears suit it better. With UNI the travel limits must stay within ~300°, and at low speed this may not cover the whole focus range.
- Nikon, zoom: the distance between the axes is 52.2 mm with a limit of ~52.8.
- Checks in the model: the lock, 9 out of 9 empty (Ø 54 / 69 / 85; the tail end at the beginning, in the middle and at the end of the smooth part of the tongue; `part="check"`); the assembly with UNI (`rail.scad`, `uni = true`), all 21 empty. Not printed and not tried on.

## Control box (`cad/control_box.scad`)

- **97.8 × 54.4 × 31 mm** (47.6 mm high with the encoder knob; 104 mm long with the GX12 sockets). The box is boat-shaped, with fine ribs along the sides; from above it is black with a single orange line. Its parts: the box base (1); the box lid (2), a thin black 2 mm plate; the box frame (55), the orange line under the lid together with the letters “FZ-1”, F, Z and two signs; the control dial (56) around the knob; the two dial buttons (4): the arrow is BACK, the dot is OK; the encoder knob (3), Ø16, for a knurled or a flatted shaft.
- **Every part is one colour.** The orange letters are raised on the frame and go into openings right through the lid: the colour runs through the full thickness and does not wear off.
- **The lid is held** by three hooks (two on the sides, one on the left) and two M3 × 25 countersunk screws (59) from below. There are no screws on the face.
- **Inside, everything is soldered:**
  - the board (19) — a 6 × 8 cm perfboard cut to **73.3 × 34 mm** (28 × 13 holes), on 3 posts with M3 inserts (three M3 × 6 button-head screws (30)). Soldered to it: the Nano (20) (LGT8F328P) on its own pins (USB-C in the window of the left end), two TMC2209 drivers (21) (V985; pins along the board; both turned the same way), capacitors C1, C2 100 µF, resistors R1–R5 lying flat. A factory board can be ordered instead of the perfboard, two-layer (53) or single-sided (54): `pcb/README.md`;
  - under the board: a resettable fuse F1 0.5 A and the diode D1 (SS34);
  - the MP1584 module (22) (9–12 → 5 V) on the bottom, on foam tape (49), under the end of the board;
  - the nRF24 radio module (23) (mini, SMD) standing in the grooves of two ribs at the rear wall, 7 wires soldered to the board;
  - the OLED module (24) (1.3″ screen, EC11 encoder, buttons BACK and CONFIRM) on 4 posts of the box lid (four M3 × 6 cap screws (31), straight into the plastic), 9 wires of ~70 mm soldered to its pins (the lid can be laid next to the base).
- **Connectors:** right end — the GX12-4 motor sockets (26): zoom under the letter Z on the lid, focus under F; left end — the power socket (25) 5.5 × 2.1 “9–12 V” (centre positive) and the USB-C of the Nano.
- **Mounting from below:** a 1/4″ nut (43) in a pocket of the bottom (for the clamp or a ball head) and 2 M3 inserts on the axis at y = ±13 mm (for the anti-rotation screw of the clamp, for the shoe).
- **Assembly:** 7 steps, “Assembly drawings and documentation” (PDF), sheets 27–29; the order matters (a screwdriver must reach every screw, and the board is lowered into the base from above). The board is assembled OUTSIDE the box, following sheets 16–21.
- **Checks** (`part="check"`, `chk` 1–12: case and electronics; OLED module and electronics; frame, dial, buttons and knob; key access to the screws; the board can be lowered from above; the lid goes down and slides into place): all empty except 9, which shows that the hooks really hold.

**Board** (“Assembly drawings and documentation” (PDF), sheets 16–21):

- Power: 9–12 V → F1 → D1 → C1, C2 → VM of the drivers. MP1584 module → +5 V: Nano, drivers (VDD), OLED module. 3V3 of the Nano → nRF24 (C3 10 µF and C4 100 nF at its pins; SCK/MOSI/CSN/CE through 1 kΩ at the module, R6–R9). **Set the MP1584 to 5.0 V before connecting it to the board.**
- Nano: D2/D3 — encoder A/B, A0 — encoder button, A3 — BACK, A7 — OK (+10 kΩ R4 to +5 V), A4/A5 — SDA/SCL; D6/D7 — STEP/DIR of zoom, D4/D5 — STEP/DIR of focus, D8 — EN of both (+10 kΩ R3 to +5 V: without firmware the drivers are off); A1 — UART through 1 kΩ (R5), A2 — UART directly (PDN_UART of both drivers together); D9 CE, D10 CSN, D11 MOSI, D12 MISO, D13 SCK; A6 — supply voltage through the divider R1 47 kΩ / R2 10 kΩ.
- UART addresses: ZOOM — MS1 → +5 V, MS2 → minus (address 1); FOCUS — both → minus (address 0).
- GX12, contacts 1–4: 1A (orange), 1B (pink), 2A (yellow), 2B (blue): the wires of the 28BYJ-48 motor (28) after the conversion.
- ⚠ The pin order of the modules on the sheet is the typical one: before soldering, compare it with the markings on your boards (Nano LGT8F328P, TMC2209 V985 — where PDN and UART are, nRF24 mini, OLED module: every wire goes to the pin with the same name).

## The control box on a stand leg or on the cage handle (`cad/leg_clamp.scad`, `cad/handle_mount.scad`)

- **On a stand leg of Ø16–35 mm — the clamp:** the clamp base (5) and the clamp jaw (6) with 120° V-grooves (sheet rubber (50) in the grooves), two M5 screws (38) through the jaw into M5 nuts (39) in the side slots of the base. The control box goes on the clamp base with the 1/4″ clamp screw (42) into the nut in its bottom (with the rubber washer (51) between the box and the clamp, **required**: without it the screw reaches the board) and **the M3 × 8 cap screw (33) into the bottom insert, against rotation**; both are inserted from the V-groove side before the clamp goes on the leg. The long side of the box runs across the leg: the box stays level at any tilt of the leg, and the screen faces the operator and slightly up. Length of the M5 screws: leg Ø16–19 — 30 mm, 20–23 — 35, 24–27 — 40, 28–32 — 45, 33–35 — 50.
- **On the TA-QRTH cage handle** (it has a cold-shoe receiver at its end), three ways:
  1. best: **a bought mini ball head with a cold shoe**: its 1/4″ screw goes into the nut in the bottom, and the screen tilts towards the operator;
  2. nothing to buy: **the printed shoe (7)** (`handle-mount_x1`): two M3 × 8 countersunk screws (32) from below into the bottom inserts; nose first into the receiver as far as it goes; if there is play, a strip of electrical tape on the sole. Compare the 2.0 mm neck with the lips of the receiver;
  3. if the cage handle has a free 1/4″ thread: **a 1/4″ male-to-male stud**, and the control box goes on it with the nut in its bottom.

## Manual control on the control box

A 128×64 screen, the encoder knob (3), the dial buttons OK (at the dot) and BACK (at the arrow). This describes firmware version 2: the menu is in Ukrainian and English, and the language is chosen in the menu item “МОВА / LANGUAGE”. Firmware version 1 (of 8 Dec 2026) has the same functions, with the menu in Russian.

- Main screen: “RADIO” (highlighted: the bridge was in contact during the last second) or “NO RADIO”, the supply voltage of the motors (or “USB”); the lines FOCUS and ZOOM show the position in % between the limits and a bar (without limits: steps and “LIMITS NOT SET”); ► marks the ring that the encoder knob turns, • a moving ring; the status line shows: no motor power, no contact with a driver, “CHECK POSITION”, bridge commands switched off, or the knob step.
- The encoder knob turns the selected ring: 40 / 160 / 640 microsteps per click (≈ 0.16° / 0.6° / 2.6° of the ring at 1:5.5), quick clicks ×2 and ×4; a press switches focus ↔ zoom; holding it (0.7 s) changes the knob step (fine / medium / coarse).
- OK opens the menu; BACK stops both motors; **holding BACK switches the bridge commands off / on** (app, web page, controller).
- The encoder knob has priority over the bridge: for 1 s after the last click the bridge does not move that ring.

**Menu** (turn the encoder knob to choose; OK or a press on it to enter / change; BACK to go back; changes are saved on exit):

- FOCUS LIMITS / ZOOM LIMITS — “1. ONE END”: bring the ring to its end with the encoder knob (just before the stop), OK; “2. OTHER END” — the same (“TOO CLOSE” means less than 200 microsteps from the first). The box itself keeps the limits: it brakes before a limit and does not overshoot.
- FOCUS / ZOOM DIRECTION — **set it so that “Focus farther” in the app goes towards infinity and “Zoom T · closer” zooms in.**
- FOCUS / ZOOM SPEED — 100–1500 steps/s (default 500); FOCUS / ZOOM CURRENT — 0–15 (3 ≈ 120 mA, half of it at rest); ACCELERATION — 200–5000 steps/s² (1500); KNOB STEP; KNOB DIRECTION.
- RADIO CHANNEL (10), RADIO RATE (1M / 2M / 250K; default 250K, the same as for the head in the bridge); BRIGHTNESS; SCREEN ROTATION.
- МОВА / LANGUAGE — УКР (Ukrainian) or ENG (default УКР; resetting the settings does not change the language).
- POSITION IS CORRECT — confirm the position of the rings after “CHECK POSITION”; INFO; RESET SETTINGS; EXIT.

**Position and power.** The settings and the position are kept in EEPROM in two copies (written in turn; the newest intact one is read). If the motor supply drops below 6.8 V, the motors stop at once and the position is saved. If the box was switched off in the middle of a move without saving, the screen shows “CHECK POSITION” (and the app shows a warning): check the rings and confirm “POSITION IS CORRECT”, or set the limits again. The watchdog timer is 1 s; the drivers are checked over UART every 2 s and after the power comes back.

## What to control it with

- **BMPCC Control** (Mac, Windows, Android): the “Control” tab and the “Head” block on the “Shoot” tab have the buttons **“Zoom W · wider”, “Zoom T · closer”, “Focus nearer”, “Focus farther”** (hold to move) and the line “FZ-1 · zoom % · focus %” or a warning; “Radio…” shows “FZ-1 unit found…”. The speed is the “Max speed” share of the ring speed set in the menu of the box.
- **Web page of the bridge:** the same buttons and line on the “Control” page.
- **KC608 Pro controller** (through the app, “Device” → “PTZ controller”): zoom moves the zoom ring; focus far / near moves the focus ring if the box is found (without the box, the camera focus); “focus to position” (VISCA 04 48) moves to a point between the limits; zoom and focus inquiries return the ring positions of the box. The “Control” tab does not have to be open for this.
- The app has a switch **“FZ-1 / Camera”** (for lenses with electronics; also in “Device” → “Lens”): the buttons, the focus wheel, the slider, the arrow keys and the controller move whichever is selected. Points A/B/C and focusing by the picture work only with “Camera”. Controller presets start head programs; they do not move the FZ-1 rings.

## Firmware (`firmware/`)

**Building and flashing (Mac):**

- The easiest way is the flashing wizard for Windows, Mac and Linux: see instruction 5. Next to it are the ready files `FZ1-fw2-2026-12-25.hex` (version 2, Ukrainian + English) and `FZ1-fw1-2026-12-08.hex` (version 1).
- `firmware/build.sh` builds it without the Arduino IDE (avr-gcc from “Arduino AVR Boards”; the lgt8fx 3.2.2 core is in `vendor/`; if it is not there, the script downloads it and checks the checksum). The result is `build/FZ1.hex`; version 2 takes 28,490 of 29,696 bytes of flash (96 %) and 1,072 of 2,048 bytes of RAM.
- `firmware/upload.sh /dev/cu.<Nano port>` flashes it through the bootloader (avrdude: 57,600, then 115,200). To find the port, connect the Nano over USB-C and look at `ls /dev/cu.*`: a new `cu.usbserial-…` or `cu.wchusbserial-…` appears. ⚠ Do not confuse it with the bridge (ESP32, CH340): opening its port restarts the bridge.
- Arduino IDE: package lgt8fx, board LGT8F328, 328P-LQFP32, Internal 32 MHz, divider 1, E2PROM 1 KB; the sketch is the folder `firmware/FZ1/`. The screen texts are stored in the CP1251 encoding, so the compiler needs the option `-fexec-charset=CP1251`; without it the build stops with an explanation. `build.sh` is simpler.
- Without a board: `firmware/test/run.sh` simulates the movement on the computer (20 kHz ticks, 1 kHz loop): going to a point, limits, the dead-man stop, the knob against the bridge, commands switched off, setting the limits, reversed direction, power loss, EC11 decoding. `firmware/test/ui.sh` draws every menu screen in both languages and checks that all characters exist and that no labels touch.

**Console** (USB, 115,200, a line + Enter): `?` — status; `z N` / `f N` — zoom / focus speed −100…100 %; `gz N` / `gf N` — go to position 0…10000 (limits required); `x` — stop; `lz A B` / `lf A B` — limits in microsteps; `r1 HEX` / `r2 HEX` — feed in a v1 / v2 radio packet as if from the bridge; `nrf`, `tmc` — registers of the radio and the drivers; `addr HEX10`, `ch N` — address and channel; `save`; `dry` — count steps without motor power (a bench test).

**Link to the bridge** (the radio is set as for the Zifon head in the bridge: channel 10, 250 kbit/s, 2-byte CRC, auto-acknowledge):

- v1 is the zoom module protocol: address 42 5A 4F 4F 4D, 5 bytes `[B2, command, speed, counter, XOR]`; zoom only.
- v2 has the same address with the last byte ^ 0x7F (42 5A 4F 4F 32), a variable length, and the reply of the box in the ACK: `[B3, number, command, arguments…, XOR]`: MOVE (1) — zoom and focus speeds + axis mask; STOP (2) — mask; GOTO (3) — axis, position 0…10000, speed %; POLL (4). The reply has 11 bytes: `[B4, number, flags, zoom u16, focus u16, supply ×10, version, flags2, XOR]`.
- The bridge sends commands every 20 ms; without commands for 300 ms the ring stops. The bridge finds the box by itself (it looks every 2 s; once found, it polls 4 times a second): `/api/ptz` → `fz` (positions, supply, drivers, whether commands are switched off); speeds: `/api/ptz/move?…&zoom=&focus=` and BMPCC Link 'M' (focus is an i16 at offset 14); to a position: `/api/ptz/lens?axis=zoom|focus&pos=0..1&speed=%`; stop: `/api/ptz/lens?stop=1`.

## Decisions

- **Motors:** two 28BYJ-48 motors (28) (5 V) converted to bipolar: under the blue cap of the motor, cut the track that joins the centre taps of the windings (the red wire is no longer needed); the coils are orange–pink and yellow–blue. They are driven by the TMC2209 drivers (21) in the control box: the quiet StealthChop mode, the current set by the firmware over UART (do not turn the VREF trimmer), no heatsinks needed (0.12–0.3 A). If a ring turns out to be too stiff, the fallback is a NEMA 17 17HS4023 with the same drivers (it needs another motor housing). The PM15S-020 (NMB) was rejected: its torque is ~2.5 mN·m at most.
- **Gearing:** module 0.8 (the follow-focus standard). The motor pinion (14) has 18 teeth, the ring gears have 80–111, ratio 4.4–6.2.
- **nRF24 radio module (23)** (nRF24L01+ mini, SMD): 3.3 V from the 3V3 pin of the Nano. If there is no 3V3 or it sags, use a mini AMS1117-3.3 module from +5 V (not included in the model; there is ~6 mm of height under the board).
- **OLED module — Estardyn / РКС 210991** (SH1106, I2C, EC11, buttons BACK and CONFIRM). Pins on the back (from the seller’s photo): CONFIRM, OLED_SDA, OLED_SCL, ENCODER_PUSH, ENCODER_TRA, ENCODER_TRB, BAK, GND, 3V3-5V. The “3V3-5V” supply pin has its own regulator: feed it from +5 V. Dimensions taken from a photo (±0.3–0.5 mm): holes ±29.5 / ±14.5 from the centre of the 64.5 × 34.5 board; encoder axis (21.3; 0); BACK (21.2; 12.2); CONFIRM (21.2; −11.9); visible area 31.4 × 16.7 centred at (−11.0; 1.5). The screen works in text mode (a 1 KB buffer would not fit into 2 KB of RAM).
- **Motor unit:** the motor goes in from behind until its ears rest on the front wall of the motor housing (11) (two M3 × 6 cap screws (31) into the inserts), the motor cover ((12) or (13)) with its orange insert ((57) or (58)) is held by two screws in the rear posts; the cable enters FROM THE SIDE near the cover (straight away from the lens and the camera) and is held by a cable tie (47) inside: if the cable is pulled, the tie and the wall take the load and not the solder joints. The motor pinion is pushed onto the shaft to the bottom of its hole.
- **Cables:** 4 × 0.2 mm² from each motor unit to a GX12-4 plug (27) at the control box. With the control box on a stand leg, ~1.5 m: up the leg to the head (cable ties every 15–20 cm), with a loop of slack at the head for ±180° of rotation (do not turn the head more than one turn in one direction); the 9–12 V supply runs down the leg. With the control box on the cage handle: ZOOM ~0.8 m, FOCUS ~0.6 m, in front of the box to the left side of the cage, down the front left post, then under the cage to the motors; no loop is needed (the box turns together with the camera); power comes from a battery on the rig or a power bank with a PD 9/12 V trigger board.
- **Look:** black + orange. The orange parts are separate: the box frame (55), the dial buttons (4), the motor cover inserts (57, 58), the motor pinions (14). No part needs a filament change. The labels “USB” and “9–12 V” on the end are engraved.

## Parts

The full list with numbers, quantities and what is already there is in “Assembly drawings and documentation” (PDF), sheet 14 (electronics, cables, materials) and sheet 15 (fasteners); what to print is in [PARTS-LIST.md](PARTS-LIST.md). Here is only what those tables do not say:

- 28BYJ-48 motors (28) are sold together with a ULN2003 board (not needed): РКС Компоненти (RCS Components), ~95–100 UAH;
- for the TMC2209 drivers (21), buy pin headers if they are not included;
- a 1 A glass fuse and a 5 × 7 cm perfboard will not do: the fuse holder does not fit, and the perfboard is too short (70 < 73.3 mm); the Yelangu L40T slider is not needed: ≈ 0.7 kg, and the head is already near its limit;
- optional: a mini ball head with a cold shoe (control box on the cage handle), a 1/4″ male-to-male stud, a USB-C PD 9/12 V trigger board (power from a power bank).

## What to measure before printing

The same with pictures is in “Assembly drawings and documentation” (PDF), sheet 11; here the names of the parameters in the models are added.

1. **Lens rings** (all 6): Ø over the rubber with calipers (in two places), the width of the ribbed part, the distance from the front face of the cage bottom to the middle of the ring; whether the ring moves along the axis when zooming or focusing; the “bag test”: the weight of a bag on a thread wound around the ring at which the ring starts to move.
2. **Cage, front end of the bottom:** how much deeper than the middle the faces with the 1/4″ holes lie (22.7 mm in the model); the distance between these holes (85.9 mm), their height and thread depth; whether there are M4 threads in the middle, how deep they are and how far apart (27.3 mm); the height of the lens axis above the underside of the cage (`h_ax`); how far the camera grip sticks out on the right. The easiest way is to print `rail-test-flange` and hold it in place, plus photos of the front end with a ruler, from the front and from below.
3. **TA-QRTH cage handle:** the thickness of the lips of its receiver (the neck of the shoe is 2.0 mm), whether there is a stop pin; whether there is a free 1/4″ thread (for the stud).
4. **Stand leg:** its Ø where the control box will be (→ the length of the M5 screws (38)).
5. **OLED module** (its layout was taken from a photo): the height of the encoder body above the board (`enc_h`, 6.5 mm in the model) and of the buttons (`sw_h`, 2.5 mm); the encoder shaft: its length and type, flatted or knurled (one of the two encoder knob files fits it); 15 mm is fine, 20 mm must be shortened by 4–5 mm. The easiest way is to print the box lid `box-lid_x1` and hold it in place.
6. **Photos of the pin markings** of the Nano LGT8F328P, TMC2209 V985, nRF24 mini and OLED module, to compare with the board sheets.
7. The printer: model, nozzle, which plastics you have.
8. Small things: the M3 inserts (outer Ø and length), which 5.5 × 2.1 power socket (M8 or M11 thread).

## Files

**`cad/`** — OpenSCAD models (OpenSCAD 2026.10.11):

- `rail.scad` — the rail, brackets, ring gears, the assembly at the lens and the checks. `part`: rail | test_flange | arm_r | arm_l | ring | ring_set | assembly | check | plate | echo (table of rings); `lens_i` 0 Nikon / 1 Lumix / 2 Olympus; `drv` 0 zoom / 1 focus; `ring_id` — your own hole Ø; `chk` 1–7; `uni = true` — UNI rings instead of the ring gears (`uni_detail = true` — in detail, for pictures).
- `abs_fasteners.scad` — the printed ABS bracket fasteners. `ap`: stud | nut | comb (the lock) | key; it takes the sizes of the pockets and slots from `rail.scad`.
- `abs_screws.scad` — the printed screw, box nut, clamp bolt and clamp nut. `ap`: screw | qnut | bolt | cnut; `bl` — bolt length 37 | 44 | 52. The threads and the 1/4″ screw itself are in `lib/abs_screw.scad`; the models of the bridge case have the same file.
- `old-rail/` — the old version of the rail and brackets (issue 2, with the new flange of 27 Dec 2026): `rail_old.scad` and `stl/`; parts of the two versions do not fit each other.
- `uni_ring.scad` — UNI rings. `part`: band | spacer | plate (printing) | wrap | pair | joint (pictures) | echo (numbers, pitch, strain, which number for which Ø) | check (the lock; `D_use`, `tail_x`).
- `motor_unit.scad` — the motor unit (motor housing, motor covers Z (zoom) and F (focus), their inserts, test piece); assembly notes in the header.
- `control_box.scad` — the control box: base | lid | frame | turret (the dial) | button | knob; assembly notes in the header; checks `chk` 1–12.
- `leg_clamp.scad` — the clamp for a stand leg: base | jaw | assembly | with_box | exploded | plate.
- `handle_mount.scad` — the shoe for the cage handle: print | assembly | with_box | check.
- `render/` — exact models of the bought parts, the camera, the cage, the lenses, the head and the stand (`real/`), and the Blender scenes for all pictures; the printed parts are taken straight from the models in this folder.
- `tools/voxfem.cpp` — a strength calculation of a printed part straight from its STL (finite elements).
- `pinion_28byj48.scad` — the motor pinion (18 teeth); `test_mesh.scad` — the test piece for the mesh and the shaft fit (distances between the axes 39.05 / 39.2 / 39.35 mm, holes A/B/C 5.05 × 3.0 / 5.15 × 3.1 / 5.25 × 3.2); `lib/` — gears, style (chamfers, gussets, inserts) and stencil letters (`glyphs.scad`).
- `stl/` — everything to print, `stl/rings/` — 24 ring gears (6 rings × 4 hole Ø).
- Export: `openscad --backend=manifold --export-format binstl -D 'part="…"' -o stl/….stl file.scad`.

**`pcb/`** — the factory board of the control box, two-layer and single-sided: KiCad projects, order files (`fab/`), drawings (`drawings/`), instruction 8 (`docs/`), and the programs that made and checked all this (`tools/`).

**`firmware/`** — the firmware of the control box: `FZ1/` (the sketch: `FZ1.ino`, movement `motion.*`, screen and menu `ui.*`, `oled.*`, radio `radio.*`, drivers `tmc.*`, settings `store.*`, pins `config.h`), `build.sh`, `upload.sh`, `test/` (movement simulation and screen check), `vendor/lgt8fx-3.2.2/` (the board core; `get-core.sh` downloads it).

**`docs/`** — `arkushi/` — the documentation sheets as pictures; `sborka/` — the sources of instruction 1 in Ukrainian and English (`build.py`, sheets `a*.py`, numbers and names of the parts `parts.py`, English texts `en.txt`, board connections `board_net.py`, pictures `snimki/`, with the English screen `snimki-en/`); `instruktsii/` — the texts of instructions 2–5 and the program that turns them into PDF (`mdpdf.py`: it takes the numbers, names, sheets and tables from `sborka/`).

## Status

- Checked in the models: nothing intersects (rail: 21 checks with the ring gears and the same 21 with UNI; control box 12; motor unit; shoe; UNI lock 9; the exact models of the camera, the cage and the bought parts against the printed ones); the mesh of the 18/80 pair over the whole pitch (`test_mesh.scad`).
- The board connections were compared by a script with the pins in the firmware (`firmware/FZ1/config.h`): 21 out of 21 match.
- The firmware was checked with the movement simulation and the screen check; the chain “KC608 controller → app → bridge” with the box was checked against a bridge simulator. Firmware version 1 was written into a real Nano on 8 Dec 2026.
- ⏳ Not verified on hardware: the rail (8) and the brackets (9, 10) in their present form have not been tried on a camera yet; the factory boards have not been made or switched on. The sizes of the rings, the cage, the cage handle and the camera grip are estimates; the pin layout of the modules is the typical one; the radio, the screen, the buttons, the 12 V supply, and the speed and current of the 28BYJ-48 on a real ring have not been tried; firmware version 2 has not been run on the board.
- ⏳ To find out from the test pieces: on which axle the pair turns easily and almost without play; which hole, A, B or C, fits the shaft tightly; whether the blocks of the rail flange rest on the cage and the screws go into the threads; whether the box lid fits the OLED module.
