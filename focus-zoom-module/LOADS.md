# FZ-1 — loads and print orientation

**English** · [Українська](%D0%9D%D0%90%D0%92%D0%90%D0%9D%D0%A2%D0%90%D0%96%D0%95%D0%9D%D0%9D%D0%AF.md)

A printed part is strong along the layers and weak across them: in PETG the bond between layers has 50–80 % of the strength along a layer (along ~40–50 MPa, across ~25–35 MPa; with a cold print and a strong fan, down to 30–40 %). So for every FZ-1 part I first worked out what loads it, and then chose which face lies on the bed (printing starts from it), where the seam goes and where the slopes are. The values are typical figures from the sources below, not measurements on your printer: that is what the test pieces check.

The part numbers and names are the same as in the PDF “Assembly drawings and documentation”, sheet 3.

## The forces

- **Motor.** The upper estimate of the torque of a 28BYJ-48 converted to bipolar at full current is ~80 mN·m (about 30–35 mN·m by the datasheet of the unipolar one). The motor pinion, 18 teeth of module 0.8, has a pitch radius of 7.2 mm: the tangential force is F ≈ 0.080 / 0.0072 ≈ **11 N**, the separating force (20° angle) ≈ 4 N. On the ring this is no more than 0.36–0.49 N·m (gear ratio 4.4–6.2). The firmware sets a lower working current: this is the design limit, not the usual load.
- **Impact.** Assumed: someone catches it with a hand or a cable — 30 N at an arm of 50 mm = **1.5 N·m**. The rail, the brackets, the motor units and the box mount were checked for this case.
- **Weight** is small: a motor unit ~60 g, the control box ~150–200 g with cables (estimates). What matters is impacts, screw tightening and heat.
- **Tightening.** A screw can crush the plastic harder than any working load: the clamp, the nut pockets and the countersunk heads are designed for moderate tightening (details below, part by part). During the first days PETG loses 30–50 % of the tension: retighten after a day or two.
- **Heat.** PETG softens at about 75–80 °C, and under a constant load it creeps already above 50–60 °C: do not leave the rig in a car in the sun. For summer outdoors, use ASA (250–260 °C, closed printer only; for shrinkage and brim see “Printing on Bambu Lab” (PDF)).

## The rules the parts follow

1. **Layers run along the bend.** A part that bends lies so that its stretched side is in the plane of a layer.
2. **Screws run along the Z axis of the part:** tightening squeezes the layers together instead of pulling them apart; there are no ears or lugs that a screw would pull across the layers. Holes along Z are round, and the walls wrap around the screw.
3. **Corners have slopes.** A sharp inner corner raises the stress about 3 times; a radius R ≥ half the wall or a 45° gusset brings that down to ~1.5. In FZ-1, inner corners under load have 45° gussets (`gusset`) and radii of R1.5–3; outer edges have 1 mm chamfers (`ch_o`), edges on the bed 0.6 mm (`ch_b`, against elephant’s foot), the tooth tips of the ring gears 0.4 mm. A 45° slope prints without supports in any position, a radius at the bottom does not, so slopes are used at the bottom. The helper functions are in `cad/lib/style.scad` (`ccube`, `prism_ch`, `ext_ch`, `gusset`, `fillet2d`).
4. **M3 inserts (29)** go into holes along the Z axis: Ø4.0 × 6 mm, with ≥ 1.6–2 mm of wall around; the pull-out force in PETG is usually 200–400 N.
5. **Walls matter more than infill:** 4–5 walls + 30–60 % gyroid; pinions 100 %.
6. **Seam** — in a concave corner or on a compressed or non-working side, not on teeth and not on a stretched face.
7. **Printing for strength:** nozzle 240–250 °C, fan 20–40 %, line width 0.45 mm, walls at 40–50 mm/s, dry filament (65 °C, 4–6 h); otherwise the layer bond gets weaker.

## Part by part

**Motor pinion (14)** (`pinion-28byj48-z18_x2`) — the most heavily loaded part.

- Load: 11 N on a tooth of module 0.8, 6 mm wide: bending at the root ≈ 7.5 MPa (Lewis formula), a margin of ≥ 5 along the layer; in practice wear matters more.
- Teeth on the bed (the profile in the plane of the layer is more accurate and stronger), hub up; 0.12 mm, 100 %; seam in a tooth gap.
- The blind hole with flats runs along the Z axis; push it on until the shaft reaches the bottom. Fit A/B/C according to the test piece. If you have nylon (PA), it wears better than PETG.

**Zoom ring gears (15) and focus ring gears (16)** (folder `5-lens-rings`)

- Load: the same 11 N on a tooth (≈ 5 MPa at the root) and the torque of the lens ring (≤ 0.5 N·m), which the sheet rubber (50) inside holds.
- Flat, lettering up: the teeth and the rim lie in the layer. 0.12–0.16 mm, 4 walls (the 3 mm rim comes out almost solid), 40 %; seam in a tooth gap. Chamfers: tooth tips 0.4 mm at both ends, hole 0.6 mm.
- If the ring slips on the rubber, use rubber 0.2–0.3 mm thicker, not glue.

**UNI rings: UNI band (17) and UNI spacer (18)** (`uni-band_x2`, `uni-spacer_x1`)

- Tooth: the same 11 N, ≈ 5 MPa at the root.
- The torque reaches the lens through the friction of the band on the rubber: its limit is ≈ μ · 2π · T · R, where T is the band tension. With μ ≈ 0.5 and R 29–41 mm, T ≈ 4–6 N is enough for the limit of 0.5 N·m. A band closed by hand gives roughly 10–30 N (an estimate): a margin of ≥ 2. In the thick ring the band lies on the spacer, PETG on PETG (μ ≈ 0.3): at T = 10 N it holds ~0.6–0.8 N·m.
- The tension is held by 3 lock teeth, 0.9 × 1.3 mm. Bending at the root of a tooth ≈ 0.6 · F MPa (F is the force per tooth, N). At small Ø the pitch of the teeth and the slots differs by ~0.05 mm per step, and at first one tooth takes the load: at T = 30 N this is ~18 MPa, a margin of ~2.5. At Ø ~69 the load is shared by three teeth: ~6 MPa. At 60 N one tooth would work at ~35 MPa, and under a constant load PETG creeps. So **do not overtighten**: close it by hand, without tools.
- The tongue 0.8 × 6 mm at 30 N: ~6 MPa; the back of the band 1.2 × 6: ~4 MPa. Bending around the lens: the band has a strain of ≤ 0.8 % (at Ø 54), the spacer ≤ 0.85 % (at Ø 45). The elastic limit of PETG is ~2.5 %.
- Flat on the bed: the bending of the band, the teeth, the pads, the lock teeth and the tongue are all loaded in the plane of the layer. Nothing is loaded across the layers: the band does not bend across its width.
- Weak spots: the root of the tongue has a 0.8 mm gusset; the roots of the lock teeth have 0.2 slopes and their tips 0.25 chamfers; the bottom of the slots is half-round; the corners of the pads have a radius of R0.3; the edges on the bed have a 0.2 chamfer, those on top 0.4. The tongue has no chamfers and is full width right from the bed: with a chamfer its first layer was narrower than a print line, and the tongue started in mid-air.
- The tension presses the tail to the tongue, but only as far as the last tooth. Beyond it the end of the tail carries no tension and moves slightly away from the tongue: the band tries to straighten to its printed radius. With the end of the tail in the middle of the smooth part this is ~0.1 mm at Ø 74 and ~0.3 mm at Ø 57.5; above the lock of the thin ring the clearance to the neighbouring motor unit is 0.7–0.9 mm, so ~0.6–0.8 mm remains. The longer the free end, the further it moves away; the table of numbers (“Assembly drawings and documentation” (PDF), sheet 41) keeps it in the middle.

**Motor housing (11)** (`motor-body_x2`)

- Load: the separating and tangential mesh forces (4 and 11 N) through the motor flange onto the 7 mm front wall; the reaction to the motor torque on the 2 ear screws (±17.5 mm) — ~2.3 N per screw; an impact of 1.5 N·m on the unit — on the 2 inserts of the rear posts (±20 mm): ~40 N per insert, a pull-out margin of ≥ 5.
- Face down on the bed: the layers run across the motor axis, so the mesh forces lie in the layer; all inserts and screws (ears, posts) run along the Z axis. 4 walls, 40 % gyroid; seam on the side facing the rail. Outer edges have 1.0–1.2 chamfers. Do not print it on its side.
- The cable enters from the side near the cover, with a cable tie inside tight against the wall: a tug on the cable is taken by the tie and the wall, not by the solder joints.

**Motor covers Z (zoom) (12) and F (focus) (13), with their inserts (57, 58)** (`motor-cap-zoom_x1`, `motor-cap-focus_x1`, `motor-insert-z_x1`, `motor-insert-f_x1`)

- They are squeezed between the bracket and the rear posts of the housing (M3 × 16 countersunk screws (34)): they work in compression across their thickness, along the Z axis, so the layers are pressed together.
- The cover (2.8 mm) and the insert (1.2 mm) together make the same 4 mm as before: the screw length has not changed. The insert is clamped between the cover and the housing.
- The cover goes outer side down on the bed, the insert flat with the letter up; both 4 walls, 100 %: there is no soft infill under the screws, so the joint does not loosen.

**Bracket R (9) and bracket L (10)** (`arm-r_x1`, `arm-l_x1`)

- Load: the motor unit hangs on the plate (bending in its plane), the mesh pushes the unit away from the ring, an impact of 1.5 N·m.
- Plate down on the bed, foot up: the plate bends along the layers. Only the root of the foot is loaded across the layers (the layer at a height of 6 mm), so the foot takes the full width of the plate, 14 × 14 mm, with a 1.2 mm slope from the foot to the plate and R1.5 inner corners: up to ~4 MPa across the layers in an impact, a margin of ~7. A larger slope does not fit: the corner of the motor unit passes over it. With the 1.2 mm slope the unit clears it up to a centre distance of ~52.8 mm.
- 5 walls, 50 %; seam in the lens cut-out. Tighten the M4 × 20 screws (36) with two fingers on the long arm of an L-shaped key: ~0.5 N·m, ~600 N per screw. The plastic under the M4 washer (52) and under the nut is pressed at ~25 MPa; without the washer it would be almost three times that and the PETG would be crushed, so the washer is required.
- Will it hold? The two screws press the foot to the wall of the rail: friction ~300 N, and ~150 N once the PETG has settled. Prying the foot off takes ~9 N·m, or ~4 N·m after settling. An impact is 1.5 N·m, a stalled motor gives up to 0.5 N·m.

**Printed bracket fasteners: bracket stud (60), stud nut (61), lock comb (62), nut key (63)** (`arm-stud_x4`, `arm-nut_x4`, `arm-lock_x2`, `arm-key_x1`)

- Load: the stud is stretched by the nut, ~100 N after tightening by 30°; the key takes a torque of up to ~0.5 N·m.
- A finite-element calculation, ABS: at 107 N the highest stress in the stud is ~36 MPa, in the root of the thread. It breaks at about 270 N, so do not tighten by more than 45°.
- The stud lies on its flat side on the bed: the pull goes along the layers. The nut stands, the lock lies on its back, the key lies flat. 5 walls and 100 % everywhere.
- The friction here is several times lower than with steel screws, so a hard impact can shift the bracket. It cannot come off: the studs stay in the pockets as long as the lock is in place. ABS settles under load, so tighten the nuts again after a day and after a week.

**The printed screw (64), box nut (65), clamp bolt (66) and clamp nut (67)** (`printed-screw_x3`, `box-nut_x1`, `clamp-bolt-37_x2`, `clamp-bolt-44_x2`, `clamp-bolt-52_x2`, `clamp-nut_x2`)

- Load: the pull from tightening, ~100 N per screw, and the torque of the key, up to ~0.2 N·m for the screw and ~0.15 N·m for the bolt. That is two fingers on the short end of the key.
- A finite-element calculation, ABS: a pull of 100 N gives ~15 MPa along the layers and 6–8 MPa across them; the key in its worst position gives up to ~31 MPa along and ~21 MPa across. The limits of ABS are 35–40 and 20–25 MPa, so do not tighten harder.
- The screw and the bolt lie on their flat side on the bed: the pull goes along the layers. The key socket is shifted by 1.2 mm away from that side so that the wall of the head does not crack. This is why the key moves in a small circle while turning; that is how it should be.
- The rail: two printed screws alone resist turning only up to ~0.7 N·m, while an impact is 1.5 N·m. So they work only together with the two steel M4 × 10 screws (35).
- The clamp: two bolts at 100 N each keep the box from turning on the leg up to ~3.9 N·m, and up to ~1.9 N·m after the ABS has settled; an impact is 1.5 N·m.

**Rail (8)** (`rail_x1`)

- Load: a cantilever of 104 mm forward from the flange with the motor units on it; an impact of 1.5 N·m at the root gives ~2 MPa along the layers, with the nut pockets taken into account. The flange is held by two 1/4″ screws (40) in the side blocks, 22.7 mm behind the middle; the M4 × 10 screws (35) in the middle are the second support.
- The most loaded place is the 5 mm wall under the 1/4″ screw, and it is loaded across the layers. A finite-element calculation (`cad/tools/voxfem.cpp`; solid plastic, held by the 1/4″ screws only): a motor at its limit, 11 N: ~3 MPa; an impact of 1.5 N·m: ~3.5 MPa, a margin of ~7; 30 N at the very end of the rail: ~9 MPa, a margin of ~3, and the end gives by ~4 mm. With the M4 screws it is less.
- Underside down on the bed, the flange stands: the long guide bends along the layers. It must not be printed on the flange: then the cantilever would bend across the layers. The underside of the blocks and the lower corners of the flange are 45° slopes from the bed (no supports), the upper corners of the flange R3, the blocks run into the flange over 45° slopes, the top of the guide a 3 mm gusset to the flange (the M4 heads are next to it), edges 1 mm chamfers.
- 5 walls, 40 %; seam on the back of the flange, in the middle: there is a 0.6 mm gap to the cage there; not on the faces of the blocks that rest on the cage. Tightening the screws squeezes the walls across their thickness: this is within the layer, nothing is pulled apart. Do not close the gap in the middle: tighten the M4 screws only until they touch. The nut pockets are open at the top, so nothing hangs in the air while printing; the nut presses on a solid 5 mm wall.

**Box base (1)** (`box-base_x1`)

- Load: the weight of the box with the cables, the tightening of the screw in the 1/4″ nut (43) (it presses on the bottom: compression), 2 M3 inserts in the bottom: on the cage handle the box hangs on them; in an impact of 1.5 N·m ~60 N per insert against 200–400 N of pull-out force.
- Bottom down on the bed: all the posts, inserts and the nut pocket run along the Z axis. Walls 2.4 mm with fine ribs along the sides; towards the bottom the sides curve in, with a 45° slope at the bed, so no supports are needed. 4 walls, 40 % gyroid; seam in a rear corner.
- The two columns on the right are for the M3 × 25 countersunk screws (59): each is joined to the side by a rib, and the seat for the head is a 45° cone right in the bottom, with nothing overhanging.
- The ends with the connectors bend across the layers if a cable is jerked: tie the motor cables to the rig or the leg next to the box.

**Box lid (2) and frame (55)** (`box-lid_x1`, `box-frame_x1`)

- Load: fingers on the encoder knob and the buttons (5–10 N); the OLED module hangs on 4 posts (M3 × 6 screws (31) straight into plastic).
- The plate is thin, 2 mm, so it is printed solid: face down on the bed, 4 walls, 100 %. A normal press (3–6 N) bends it by 0.1–0.2 mm, 20 N in the middle by about 0.6 mm.
- The lid is held by three hooks and two screws from below. An upward jerk of 20 N on one hook gives ≈ 7 MPa at its root; the strength between layers is 25 MPa or more. The two M3 × 25 screws (59) hold the right side and keep the lid from sliding off the hooks.
- The frame goes flat, letters up, 100 %. It is clamped between the lid and the edge of the base and carries no load itself.
- Tighten the module screws by hand until they just seat: the thread in plastic posts strips easily.
- These figures are a hand calculation, not a test.

**Encoder knob (3), control dial (56) and dial buttons (4)** (`box-knob-nakatka_x1` or `box-knob-lyska_x1`, `box-dial_x1`, `box-dial-button_x2`)

- Encoder knob: the torque of the fingers goes to the EC11 shaft; top down on the bed, the shaft hole along the Z axis; 4 walls, 40 %. If it is tight, open it up with a 6 mm drill; if loose, a drop of glue.
- Dial: narrow end down on the bed, 100 %, layer 0.12. A rim under the lid keeps it from coming out, the OLED module keeps it from going in.
- Dial buttons: flat side down on the bed, 100 %, layer 0.12; the clearance in the openings of the dial is 0.2 mm. Print slowly.

**Stand-leg clamp: clamp base (5) and clamp jaw (6)** (`clamp-base_x1`, `clamp-jaw_x1`)

- Load: the tightening of the M5 screws (38). To keep the box from turning on the leg on rubber, ~100–200 N per screw is enough; the jaw (8 mm under the groove, 41 mm span) then bends at ~5–10 MPa. It is easy to overtighten: at ~1 kN per screw it is ~45 MPa, the limit of PETG. Tighten both evenly, with a hex key and no extra leverage.
- Flat back down on the bed, V-groove up: the M5 screws run along the Z axis (tightening squeezes the layers), and the jaws bend along the layers. The M5 nut (39) in the side slot of the base presses on 5 mm of plastic above it: compression and bending within the layer. The bottom of the V-groove is cut off by 0.8 mm (no sharp notch), the profile of the jaws has R2. 4 walls, 40 %; seam on a rear corner.
- The M3 × 8 screw (33) in the insert in the box bottom keeps the box from turning around the 1/4″ screw (42).

**Shoe (7) for the cage handle** (`handle-mount_x1`)

- Load: the box presses down and tilts in an impact: the lips of the sole (1.9 mm, 3 mm overhang) push against the lips of the receiver: ~13 MPa at 1.5 N·m, in the plane of the layer.
- Standing with the end of the pad on the bed, the sliding axis vertical: the T-profile (neck and sole) lies in every layer, so the lips do not split off along the layers (if printed lying down, the sole would hang on the neck across a layer boundary and would be pulled off with every tilt). The 45° nose at the bottom lets the lower end print without supports, and the sole also widens from the neck at 45°: no edge starts in mid-air; the edges of the pad have 0.8 chamfers.
- The part is tall and narrow: 5 mm brim; 4 walls, 60 %; seam on the back of the pad. The holes for the M3 × 8 countersunk screws (32) are horizontal when printed and may come out slightly oval: if a head does not sit flush, go over the countersink with a 6–7 mm drill.

**Test pieces** follow the same rules: `test-mesh-kit` is printed as it is (100 %), `rail-test-flange` like the rail, `motor-test-slice` face down like the motor housing.

## Sources

- CNC Kitchen (Stefan Hermann) — strength along and across the layers, inserts, walls and infill: https://www.cnckitchen.com/blog
- Prusa — material guide (PETG, ASA: temperatures, drying, heat resistance): https://help.prusa3d.com/filament-material-guide; Prusament PETG datasheet: https://prusament.com/materials/prusament-petg/; design advice: https://blog.prusa3d.com
- Hubs — design rules for FDM (holes, walls, slopes and radii): https://www.hubs.com/knowledge-base/
- Ahn S.-H. et al., “Anisotropic material properties of fused deposition modeling ABS”, Rapid Prototyping J. 8(4), 2002.
- Datasheet of the 28BYJ-48 5V (РКС Компоненти / RCS Components): https://www.rcscomponents.kiev.ua/datasheets/28byj-48-5v.pdf
- Tooth bending — Lewis formula (σ = F / (b · m · Y), Y ≈ 0.31 for 18 teeth and ≈ 0.45 for ~100 teeth, 20° angle).
