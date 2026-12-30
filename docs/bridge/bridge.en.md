# BMPCC bridge — user guide

**English** · [Українська](bridge.uk.md)

The bridge is a small board with a touch screen that sits next to a Blackmagic camera and controls it. It talks to the camera over Bluetooth, to the computer and the phone over Wi-Fi, and to the pan-tilt head and the FZ-1 lens drive by radio. It also works without a computer: the main buttons are on its own screen.

![Who talks to whom](pics-en/chain.png)

*Who talks to whom*

# 1. What it is for and what you need

- The Bluetooth of the camera reaches a few metres, and only one device can connect to the camera. The bridge stands next to it and passes the control on into the ordinary Wi-Fi network.
- On the screen of the bridge you can see and change ISO, shutter, white balance, iris and focus, and start and stop recording.
- The BMPCC Control app, the page in the browser, the Fomako KC608 Pro controller, the pan-tilt head and the FZ-1 box all work through the bridge.

| What you need | Which one |
|---|---|
| Board | ESP32-32E with a 2.8″ touch screen (LCDwiki E32R28T), flashed with the bridge firmware |
| Power | 5 V through the USB socket of the board: a charger, a power bank or a USB port |
| Camera | Blackmagic with Bluetooth. Tested with the Pocket Cinema Camera 4K |
| Network | 2.4 GHz Wi-Fi. Without a network the bridge makes its own access point |
| Radio module | nRF24L01+ mini. Only for the pan-tilt head and FZ-1, section 8 |
| Case | Printed, with a mount for the camera cage, section 9 |

According to Blackmagic, the Pocket 6K, 6K G2 and 6K Pro, Cinema Camera 6K, PYXIS, URSA Broadcast G2, URSA Cine, URSA Mini Pro 4.6K G2 and 12K are controlled the same way. The bridge has not been tested with them. Cameras without Bluetooth (Studio, Micro) do not work.

**Where to put it:** 0.5–2 m from the camera, not behind metal. The antenna is at the edge of the board; do not cover it. On a Tilta cage the bridge is held by the case from section 9.

# 2. Power, the LED and the BOOT button

There is no power switch: when there is power, the bridge runs. After switching on you see a splash screen for a few seconds, then the main screen. The bridge connects by itself to the camera and the network it already knows.

| LED on the board | What it means |
|---|---|
| Blinking blue | looking for the camera or connecting to it |
| Blinking yellow | the camera is waiting for the PIN |
| Green | the camera is connected |
| Red | recording |

**The BOOT button** on the board (in the case, through the hole in the lid): hold it for 3 seconds and the bridge forgets the camera it is paired with. The Wi-Fi networks and the calibration stay.

# 3. The first start

1. **Connect the power.** The splash screen appears, then the screen calibration.
2. **Calibrate the screen.** Touch the four crosses one after another, with a stylus or a fingernail, exactly in the centre. If you miss, the bridge asks again.
3. **Connect to Wi-Fi.** “MENU” → “Wi-Fi” → “Networks”, touch your network, type the password, press “Connect”. Only 2.4 GHz networks are listed.
4. **Switch on Bluetooth in the camera:** Setup → Bluetooth → On. If a phone is connected to the camera, disconnect it.
5. **Enter the PIN.** The bridge finds the camera by itself. The camera shows 6 digits: type them on the bridge and press “OK”.
6. **Done.** The bar at the top is green, the LED is green, the screen shows ISO, shutter and the rest.
7. **Check from a computer** in the same network: open http://bmpcc.local in a browser, or the address shown at the top of the bridge screen.

| ![Step 2. Calibration](shots/calib-en.png) | ![Step 3. List of networks](shots/list-en.png) | ![Step 3. Password](shots/password-en.png) | ![Step 5. The PIN of the camera](shots/pin-en.png) |
|:---:|:---:|:---:|:---:|
| Step 2. Calibration | Step 3. List of networks | Step 3. Password | Step 5. The PIN of the camera |

The PIN is entered once: after that the camera and the bridge recognise each other.

# 4. The main screen

| ![The camera is connected](shots/main-en.png) | ![Recording](shots/main-rec-en.png) | ![No camera, the bridge is searching](shots/main-search-en.png) |
|:---:|:---:|:---:|
| The camera is connected | Recording | No camera, the bridge is searching |

| Button or row | What it does |
|---|---|
| REC / STOP | Starts and stops recording. The camera does not report over Bluetooth that the recording has ended, so the button shows the last command |
| AF | Autofocus, once |
| A-IRIS | Auto iris, once |
| MENU | The other screens, section 5 |
| ISO, SHUTTER, WHITE BAL, IRIS | “−” and “+” change by one step; hold to go fast. If the camera is set to shutter angle, the row is called ANGLE |

- A yellow flash of a number means the value has just changed, on the bridge or in the camera itself.
- Colour of the bar at the top: green — the camera is connected, blue — connecting, orange — waiting for the PIN, grey — searching.
- On the right of the bar the name of the bridge and its address take turns; the address can be typed into a browser.
- Focus, iris and zoom only work with lenses that have electronics. A manual lens is turned by the FZ-1 box.

# 5. The menu and the other screens

Back: the arrow at the top left, or swipe to the right. An ordinary button acts when the finger is lifted; “−” and “+”, the focus steps, W/T and the sliders act at once. A label that does not fit moves slowly: wait and you see all of it.

| ![Menu](shots/menu-en.png) | ![Focus & zoom](shots/lens-en.png) |
|:---:|:---:|
| Menu | Focus & zoom |

**Focus & zoom.** The focus slider; “<<” and “>>” are large steps, “<” and “>” small ones; AF. Hold “W wide” or “T tele” until the framing is right. TINT is the tint of the white balance. “Zebra”, “Focus assist” and “False color” are shown only on the camera’s own screen; they do not get into the HDMI signal.

| ![Settings](shots/settings-en.png) | ![Info](shots/info-fz-en.png) |
|:---:|:---:|
| Settings | Info |

**Settings.** Brightness; auto-dim without touches (not while recording); turning the screen by 180°; inverted colours; splash screen; touch calibration; language, Ukrainian or English.

**Info.** The name of the bridge (touch it to change it; takes effect after a restart), address, network and signal, MAC, camera, firmware version, the radio module of the head, the FZ-1 box: its version, mode and supply. At the bottom there are “Forget camera” and “Reboot”; both ask before acting.

| ![Wi-Fi: connected](shots/wifi-en.png) | ![Wi-Fi: wrong password](shots/wifi-bad-en.png) | ![Wi-Fi: own access point](shots/wifi-ap-en.png) |
|:---:|:---:|:---:|
| Wi-Fi: connected | Wi-Fi: wrong password | Wi-Fi: own access point |

**Wi-Fi.** “Networks” lists the networks nearby: “*” means a password is needed, the bars show the signal, green is the saved one. “Scan” refreshes the list, “Other (hidden)” lets you type a name yourself. After “Forget network” the bridge no longer connects to it. If several access points share one name, the bridge moves to the strongest one by itself, but not while the head or the lens is being controlled.

**Help** is a short guide on the screen of the bridge. Its “Wi-Fi” part also shows the password of the bridge’s own access point.

## If there is no Wi-Fi network

When the network is not found, after about 20 seconds the bridge switches on **its own access point**.

1. On the phone or computer choose the network `BMPCC-Bridge`. The password is on the bridge screen: “MENU” → “Help”, part “Wi-Fi”.
2. Open http://192.168.4.1 in a browser.

The bridge keeps looking for its network, every 15 seconds. When the network is back and nobody is using the access point, the access point switches off.

# 6. Computer and phone

**The BMPCC Control app** is for Mac, Windows and Android. It finds the bridge by itself if the computer or the phone is in the same network. If it does not, type in the address from the bridge screen.

**A browser** needs nothing installed: open http://bmpcc.local. On some Android phones this name does not open; then type the address from the bridge screen.

| ![The bridge page in a browser, the “Control” tab](web/ctl-en.png) | ![On a phone](web/phone-en.png) |
|:---:|:---:|
| The bridge page in a browser, the “Control” tab | On a phone |

You can work from several places: a value changed in the camera, on the bridge or in the app shows up everywhere.

⚠ The bridge is meant for your own network, protected by a password. Anyone in the network can control the camera. Do not open the bridge to the internet and do not use it in somebody else’s or a guest network.

# 7. Flashing

⚠ Flash only when nothing is on air or recording: for about a minute there is no control of the camera and the head. Do not switch off the power.

**From the BMPCC Control app, the usual way.** The app already contains the bridge firmware; no internet is needed.

1. “Device” → **“Updates”**. You see which version the bridge has and which one the app carries.
2. “Update” next to the bridge, or “Update all”: the bridge, then the FZ-1 box.
3. The first time the app asks for the **bridge key**: the password of the bridge’s own Wi-Fi access point. You find it on the bridge: “MENU” → “Help”, part “Wi-Fi”.

The same in a browser: “System” → “Updates” → type the key → “From a file…”, a `.bin` file.

| ![While the bridge is being updated](shots/ota-en.png) | ![Updates on the bridge page](web/sys-en.png) |
|:---:|:---:|
| While the bridge is being updated | Updates on the bridge page |

After writing, the bridge restarts and checks itself for up to 20 seconds. If the new firmware does not work, the bridge returns to the previous one by itself.

**Over USB, for a new board or if the bridge does not start.** You need a USB cable that carries data and the page **`flashing-wizard.html`** from the releases page of the project on GitHub: it works on Windows, Mac and Linux, in Chrome or Edge, without internet.

1. Connect the board to the computer, in the wizard choose “BMPCC bridge” → “By USB cable”.
2. “Choose the port”, in the browser window the row with “USB Serial” or “CH340”, “Connect”.
3. The wizard reads what board it is and shows its address. Check it and press “Write”. Writing takes 2–3 minutes.

The camera pairing, the Wi-Fi networks, the calibration and the head programs are kept.

All the details, errors and older firmware are in “FZ-1 and the bridge — flashing” (instruction 5).

# 8. Pan-tilt head, FZ-1 and controller

The head and FZ-1 need one radio module on the bridge: **nRF24L01+ mini** (Si24R1 chip). The head and FZ-1 work at the same time, each on its own channel; a second module is not needed. The KC608 Pro controller does not need it either.

## Connecting the radio module

**What to buy: Plug with wires (B18), 2 pieces: MX1.25, 4-pin, female, 10–20 cm long.** One for P3, the other for P4.

| Header on the board | Plug for the cable |
|---|---|
| **P3**, marked “SPI”, 4 pins | MX1.25 4-pin female, 1.25 mm pitch (Molex PicoBlade): housing 51021-0400 |
| **P4**, marked “Expand Pin”, 4 pins | the same |

- Ready cables are sold as “MX1.25 4 pin” or “JST 1.25 4 pin”. To crimp them yourself: Molex housing 51021-0400 and contacts 50079 (26–28 AWG wire) or 50058 (28–32 AWG).
- These look alike but do not fit: JST GH 1.25, SH 1.0, ZH 1.5, PH 2.0, XH 2.54.
- Where they are: lay the board with the components towards you and USB-C on the left. P3 and P4 are on the top edge, to the right of SPEAKER. Pin 1 is marked with a triangle and is the rightmost one.

⚠ On the bottom edge of the board there is an identical header, **UART (P2), and it carries 5 V**. Do not plug the radio module in there: it will burn.

⚠ Switch off the power of the bridge first. The module runs on 3.3 V: 5 V will burn it.

![Headers P3 and P4 of the bridge board and the radio module](pics/wiring.png)

*Headers P3 and P4 of the bridge board and the radio module*

| Header of the board | Pin of the module |
|---|---|
| P3-1 — MOSI, IO23 | MOSI |
| P3-2 — MISO, IO19 | MISO |
| P3-3 — SCK, IO18 | SCK |
| P3-4 — CS, IO27 | CSN |
| P4-1 — 3.3 V | +3.3V and CE, both |
| P4-4 — GND | GND |
| P4-2 — IO35 | IRQ, may be left open |

1. Connect by the labels on the boards, not by the colour of the wires or the order of the pins: the order differs between modules.
2. A 10–47 µF capacitor goes right on the module, between +3.3V and GND.
3. Check with a multimeter before the module is connected: P4-4 has continuity with GND of the board, P4-1 has exactly 3.3 V. With the module: no short between +3.3V and GND.
4. There must be no microSD card in the slot of the board: it uses the same lines.
5. A module with an amplifier and a separate antenna (PA+LNA) draws more current: it needs its own 3.3 V regulator.
6. Switch the bridge on. “MENU” → “Info”, row “PTZ head”: if it says that nRF24 is found, the module works.

![The finished connection](../../bridge-case/pics/en/bridge-nrf-wiring.jpg)

*The finished connection*

⚠ **Do not glue the module onto the bridge board.** Its antenna is the zigzag at the edge of the module, and above copper it goes deaf. On a real bridge with the module glued between connectors P3 and P4, only one attempt in three reached the FZ-1 box and came back at 2402 MHz, and none at the lowest power. With the antenna end moved past the edge of the board, all of them get through, and 97 % at the lowest power (measured on 29 and 30 Dec 2026). Stand the module on its edge beside the board, as in the case from section 9. No case yet: let the antenna end stick out past the edge of the board by the full length of the zigzag, away from the screen, screws, wires and the cage.

## Pan-tilt head

The tested head is the **Zifon YT1500Pro**, with its remote on channel 00.

1. In the browser: “Control” → “Radio…” → “Protocol” → Zifon YT1500Pro. In the app it is the same “Radio…” button in the head block. The bridge remembers the choice.
2. The joystick on the screen turns the head: the further from the centre, the faster.
3. Set the 2.4 GHz channel of the router away from 1: the radio of the head works right next to it. Do not keep the head’s own remote near the bridge.

**Programs.** The bridge stores 10 programs with up to 16 points each. Set the head, record a point, turn it, record the next one; then “start”, and the bridge moves the head by itself, even with the computer switched off.

If the commands stop coming (Wi-Fi is gone, the app is closed), the head stops by itself within a second. The head does not report where it is looking: the bridge calculates the position. If somebody turned the head by hand, record the point again.

## The FZ-1 box

| ![The bridge and FZ-1 on one camera](../../bridge-case/pics/uk/bridge-with-fz1-front.jpg) | ![The same from the operator’s side](../../bridge-case/pics/uk/bridge-with-fz1-operator.jpg) |
|:---:|:---:|
| The bridge and FZ-1 on one camera | The same from the operator’s side |

There is nothing to set up: the bridge looks for the box by itself through the same radio module.

| ![The box has just been switched on](shots/main-fz-found-en.png) | ![The box is connected](shots/main-fz-en.png) | ![The box is being updated](shots/fz-update-en.png) |
|:---:|:---:|:---:|
| The box has just been switched on | The box is connected | The box is being updated |

- **Switch the box on**, and within a second the bridge shows “FZ-1 connected” and the mode: “focus and zoom”, “focus only” or “zoom only”. The **FZ-1** mark appears at the top. The app and the bridge page show the same.
- **Control** from the app, the bridge page or the controller: zoom and focus move together and do not disturb the head. While the lever is held the ring moves without pauses; let go and it stops smoothly.
- **Mode, speed, smoothness, acceleration and reverse** are in the app: “Device” → “FZ-1 unit”, on the page: “System” → “FZ-1 unit · zoom and focus”, or in the menu of the box. They are the same settings; the box stores them.
- **The limits of the rings** are set on the box itself.
- **The firmware of the box** is updated over the radio through the bridge: “Updates” → “Update”. The bridge and the box show a progress bar.

The bridge also finds a box with older firmware (1 or 2) and turns its rings, but without smoothness, modes and updates over the radio.

⚠ The bridge and the FZ-1 box have only been checked together on a computer, with a simulator. Not yet with the real box and motors.

## The Fomako KC608 Pro controller

The controller does not talk to the bridge directly but through the BMPCC Control app on the computer. In the app: “Device” → “PTZ controller”, there are step-by-step instructions. In short: switch on “The controller finds this app (ONVIF)”, on the controller SEARCH → ONVIF → “BMPCC Control”. The stick turns the head, zoom and focus drive the lens, preset 1–10 is the head program with the same number.

# 9. Bridge case

The printed case protects the board and the radio module and holds the bridge on the right-hand bar of the Tilta TA-T01-B cage, on the grip side. The screen can face the operator, face right or stay anywhere in between, and it also tilts. If you do not need the swivel, there is a simpler lid.

![The bridge on the cage, screen facing the operator](../../bridge-case/pics/en/bridge-swivel-operator.jpg)

*The bridge on the cage, screen facing the operator*

![Swivel angle, seen from above](../../bridge-case/pics/en/bridge-swivel-angles.jpg)

*Swivel angle, seen from above*

⚠ The case has been checked only on the computer model; it has not been tried on the cage yet. The positions of the cage holes were taken from photographs, with an error of up to 0.5 mm. So print the Template spacer (B3) first and try it on the cage.

## What to print

| No. | Part | Qty | Colour | Walls | Infill | On the bed |
|---|---|---|---|---|---|---|
| B1 | Body | 1 | black | 4 | 40% | screen side down |
| B2 | Lid with neck | 1 | orange | 5 | 50% | outer side down |
| B3 | Template spacer | 1 | black | 4 | 100% | as it is |
| B4 | Cage bracket | 1 | orange | 5 | 60% | back down |
| B5 | Clamp | 2 | black | 5 | 60% | flat side down |
| B6 | Knob | 1 | orange | 4 | 40% | bottom down |
| B7 | Lid without swivel | 1 | orange | 5 | 40% | outer side down |
| B20 | Face insert | 1 | orange | 4 | 100% | flat side down, letters up |

PETG or ABS, 0.4 mm nozzle, 0.2 mm layers (0.16 mm for the insert B20), no supports. If you do not need the swivel, one part replaces B2, B4, B5 and B6: Lid without swivel (B7).

Every part is one colour, so there is no filament change while printing. The lettering and the frame of the screen are a separate solid part, the Face insert (B20): orange, 100 % infill. Its letters go right through the black body B1, so the colour is dense. Ready files for Bambu Lab printers: “Printing on Bambu Lab” (instruction 9).


## What else you need

| No. | Item | Which one | With swivel | Without swivel |
|---|---|---|---|---|
| §Fasteners | | | | |
| B8 | M3 × 16 countersunk screw | DIN 7991 (ISO 10642) | 4 | 4 |
| B9 | M3 insert | heat-set, up to 5 mm long | 4 | 4 |
| B10 | 1/4″ screw | 1/4″-20 × 1/2″, low button head | 2 | 2 |
| B11 | M6 washer | DIN 125, Ø12 × 1.6 | 3 | 2 |
| B12 | M6 × 45 bolt | DIN 933, hex head | 1 | — |
| B13 | M6 nut | DIN 934 | 1 | — |
| B14 | Cable tie 2.5 mm |  | 1 | 1 |
| §Electronics and cables | | | | |
| B15 | Bridge board | LCDwiki E32R28T, ESP32-32E, 2.8″ | 1 | 1 |
| B16 | nRF24 radio module | nRF24L01+ mini, 12 × 18 mm | 1 | 1 |
| B17 | Capacitor | 10–47 µF, 6.3 V or more | 1 | 1 |
| B18 | Plug with wires | MX1.25, 4-pin, female (for P3 and P4) | 2 | 2 |
| B19 | USB-C cable | 5 V power | 1 | 1 |

Without the pan-tilt head and the FZ-1 you do not need B16, B17 and B18. The printed parts B21–B24 can replace B10–B13: see “Printed fasteners instead of steel”. Tools: soldering iron, 2 mm and 4 mm hex keys.

## Assemble the case

![Parts of the case](../../bridge-case/pics/en/bridge-case-parts.jpg)

*Parts of the case*

1. **Try the template B3** on the right-hand bar of the cage: the round hole goes to the top hole of the bar, the slot to the fifth. If they do not line up, do not print the rest; correct `q0` in `bridge_case.scad` first.
2. **Push the face insert B20** into the body B1 from inside, letters towards the face: press all round the window until the letters are level with the face. No glue is needed: ribs hold the insert at first, and the board with the screen keeps it in place once the case is assembled. If a letter does not go in, cut the thread off its edge.
3. **Melt the inserts B9** into the four posts of the body B1: soldering iron at 220–240 °C, no pressure, flush.
4. **Solder the radio module B16** as in the table in section 8. Wires from P4: 60 mm, from P3: 45 mm. The capacitor B17 sits on the module itself.
5. **Lay in the board B15** screen down, USB-C socket at the cut-out. Push the plugs B18 into P3 and P4.
6. **Insert the radio module** into the grooves by the long wall, antenna towards USB-C. Lay the wires alongside the board.
7. **Test it while it is open.** Switch on the power: “MENU” → “Info”, the row “PTZ head” says that nRF24 is found. Switch off.
8. **Close the lid B2** and drive in the four screws B8 with a 2 mm hex key. Do not overtighten.

| ![Board, wires and radio module in place](../../bridge-case/pics/uk/bridge-case-open.jpg) | ![The radio module stands in the grooves, antenna by the USB-C](../../bridge-case/pics/uk/bridge-case-radio.jpg) |
|:---:|:---:|
| Board, wires and radio module in place | The radio module stands in the grooves, antenna by the USB-C |

Press BOOT and RESET with a paper clip through the holes in the lid. The lid covers the LED on the board: the screen shows the state.

## Mount it on the cage

![Parts of the swivel mount](../../bridge-case/pics/en/bridge-swivel-parts.jpg)

*Parts of the swivel mount*

1. Put the bolt B12 into the bracket B4 from below: the hex head sits in its pocket.
2. Hold the spacer B3 against the bar and the bracket B4 on top of it. Fasten them with the two screws B10 and washers B11 in the top hole and the fifth hole. Tighten with a 4 mm hex key. Do not leave the spacer out and do not use longer screws: they would press on the camera grip.
3. Put the first clamp B5 on the bolt, flat side down. Lay the neck of the lid B2 into it: the rib of the clamp goes into the groove of the neck.
4. Add the second clamp B5, flat side up, then a washer B11.
5. Put the nut B13 into the knob B6 from above and screw the knob onto the bolt.
6. Set the screen and tighten the knob by hand.
7. Connect the USB-C cable and tie it to the tongue of the lid with B14. Leave a loop so that the cable is not pulled when the case turns.
8. Check that the memory card door opens fully.

## Printed fasteners instead of steel

![The same joint with printed fasteners](../../bridge-case/pics/en/bridge-swivel-printed-parts.jpg)

*The same joint with printed fasteners*

If you have no steel screws, bolt and nut, you can print them from ABS. Such fasteners hold in normal use and when you touch the screen, but not against a blow: the steel ones (B10–B13) are stronger.

| No. | Part | With swivel | Without swivel | Replaces | On the bed |
|---|---|---|---|---|---|
| B21 | Printed screw | 2 | 2 | 1/4″ screw (B10), M6 washer (B11) | cut side down |
| B22 | Printed bolt | 1 | — | M6 × 45 bolt (B12) | cut side down |
| B23 | Printed nut | 1 | — | M6 nut (B13) | end face down |
| B24 | Printed washer | 1 | — | M6 washer (B11) | flat |

All these parts lie on plate 3 of the file `FZ-1-i-mist_kriplennia`: 0.12 mm layers, 5 walls, 100 % infill, black, no supports. The screws and the bolt are printed lying down, which makes them strong in tension; do not print them upright. The lid screws B8 stay steel: an M3 thread made of plastic strips.

1. **Try the thread by hand.** The nut B23 must run along the whole thread of the bolt B22 with your fingers. If it is tight, screw it on and off a few times and cut the strings off the thread.
2. **Fasten the bracket B4** (or the lid B7) with the spacer B3 using the two screws B21, without washers. Screw them in with your fingers, then use a 4 mm hex key: long end in the screw, turn the short end with two fingers until it stops, and no further.
3. **Assemble the swivel** just as with the steel fasteners: the bolt B22 into the bracket B4 from below, the washer B24 under the knob, the nut B23 in the knob B6.
4. **Tighten the knob B6** with two fingers until it stops, then no more than another 1/8 of a turn. The case must not turn when you touch the screen.
5. **Tighten again after a day and after a week:** ABS settles a little under load.

The thread pitch of the bolt B22 is 2 mm, twice that of M6. To turn the screen, loosen the knob B6 by a quarter of a turn, not by half; to take the bridge off, unscrew it by one and a half turns, not by three.

⚠ Do not print longer screws instead of B21: the camera grip is right behind the bar of the cage. If a head cracks or a thread is crushed, replace the part; do not glue it.

## Turn the screen or take the bridge off

- **Turn:** loosen the knob B6 by half a turn, set the screen, tighten. It swivels from 0° (screen facing right) to 110° and tilts up to 40° both ways. Between 110° and 120° tilt it less: the card door and the right-hand FZ-1 motor are there.
- **Take off:** unscrew the knob by three turns, lift the upper clamp and take the case out. It cannot fall out earlier: the ribs of the clamps hold the neck.

## Without the swivel

| ![The lid B7 sits directly on the bar](../../bridge-case/pics/en/bridge-fixed-parts.jpg) | ![The bridge without the swivel](../../bridge-case/pics/en/bridge-fixed-front.jpg) |
|:---:|:---:|
| The lid B7 sits directly on the bar | The bridge without the swivel |

Assemble the case in the same way, but with the lid B7. Hold the spacer B3 against the bar, the lid on top of it, and fasten them with the two screws B10 and washers B11.

# 10. If something is wrong

| What you see | What to do |
|---|---|
| The colours of the screen are inverted | “MENU” → “Settings” → “Invert colors” |
| Touches land in the wrong place | “MENU” → “Settings” → “Touch calibration” |
| “Searching camera...” and nothing else | Switch on Bluetooth in the camera; disconnect the phone from it; move the bridge closer |
| “Pairing failed (wrong PIN?)” | The camera shows a new PIN; type it in |
| “Camera refused the saved key” | Delete the old pairing in the camera, on the bridge “Info” → “Forget camera”, pair again |
| “Link lost, retrying” | The bridge reconnects by itself. If it happens often, move it closer, away from metal |
| “Camera sends no data, reconnecting” | The camera is connected but has gone silent. The bridge reconnects by itself, there is no need to switch it off. If several attempts do not help, it restarts once, but not while recording, moving the head or updating |
| The app says there is no camera, the bridge says it is connected | This happened after a bridge restart in versions before 2.2.15. Close the app and open it again, then update both the app and the bridge |
| The camera is connected, but some values are missing: the lens, ISO, white balance | This happened after switching the bridge on in versions before 2.2.16: update the bridge. Until then, use “Refresh values” in the app |
| Your network is not in the list | It is a 5 GHz network: switch on 2.4 GHz in the router |
| “wrong password” | “Networks” → the same network → type the password again; “Show” lets you see what you typed |
| http://bmpcc.local does not open | Type the address from the bridge screen; check that the computer is in the same network |
| Focus or iris does not react | The lens is manual, without electronics |
| “Locked while recording” | The camera does not let you change this while recording: stop first |
| “nRF24 not connected (P3/P4)” | Switch off the power, check the wires with the table in section 8 |
| The head jerks or does not obey | Update the bridge: before version 2.2.20 the commands to the head came with pauses. Take its own remote away from the bridge; choose channel 6 or 11 in the router |
| The bridge is frozen | Switch the power off and on: everything saved stays |
| The screen is dark after flashing | Flash it again over a USB cable, section 7 |
| “The bridge key is wrong” | Type the password of the bridge’s own access point: “MENU” → “Help”, part “Wi-Fi” |
| No FZ-1 mark at the top | The box is off or too far; in “Info” the row “PTZ head” must say that nRF24 is found; a box with firmware 3 is seen only by bridge 2.2.13 or newer |
| The link with FZ-1 or the head drops out, depends on where the head points | The antenna of the radio module is above the board, near the screen or metal: place the module as in section 8. The capacitor goes on the module itself |

# 11. For programmers

The bridge answers over HTTP on port 80. The app and the page use the same.

| Address | What it does |
|---|---|
| `GET /api/status` | Camera, network, recording, main values |
| `GET /api/cmd?a=…&v=…` | One command: `record`, `iso`, `iso_step`, `shutter_step`, `wb`, `fstop`, `focus`, `af`, `awb`, `pin`… |
| `GET /api/state?since=…&epoch=…` | All camera parameters, only what has changed. A new `epoch` means that the bridge restarted or the camera reconnected: take everything again, `since=0` |
| `POST /api/raw` | A packet of the Blackmagic Camera Control protocol as it is |
| `GET /api/screen` | A picture of the bridge screen, BMP |
| `GET /api/ptz`, `/api/ptz/move`, `/stop`, `/point`, `/run` | The head, its points and programs. `who=head` or `who=lens`: only the head or only the rings; without it, everything |
| `GET /api/ptz/lens?axis=…&pos=0…1` | An FZ-1 ring to a position: 0 is zoom, 1 is focus; `speed` 0.01–100 %, `smooth` 0–10; `axis=…&stop=1` stops one ring smoothly |
| `GET /api/fz`, `POST /api/fz` | The FZ-1 box: state; `mode`, `speedZoom`, `speedFocus`, `smoothZoom`, `smoothFocus`, `accel`, `reverseZoom`, `reverseFocus` (0 or 1), `lang` |
| `GET /api/version` | Versions of the bridge and the FZ-1 box |
| `GET /api/wifi`, `/scan`, `POST /save`, `/forget` | Wi-Fi networks; `roam` counts the moves to a stronger access point |
| `GET /api/diag` | Memory, running time, errors, the camera link (`camera`), the reason of the last restart (`lastRestart`); `ptz` is the pauses between commands to the head: how many, the longest, how many over 8 ms |
| `POST /update?key=…` | Bridge firmware; the key is the password of its own access point |
| `POST /api/fz/update?key=…` | FZ-1 firmware (`.fz1`): stored, then sent over the radio |
| `GET /api/ptz/air` | Radio check, stores nothing. `beacon=own` or `beacon=unit`, `pwr=0…4`, `ms=…`: signal strength of the bridge’s or the box’s module, dBm; `points=82.0.4.4;…` (channel, rate, bridge power, box power), `n=…`: how many attempts succeeded each way; without parameters, the result. `tools/radio-check.py` is easier |

- The apps send head and ring movement over UDP 5006 without a break; if that does not get through, over HTTP.
- Network name: `bmpcc.local`; mDNS: `_http._tcp`, `_bmpcc._tcp`; Bluetooth name: `ESP32 Bridge`.
- USB console, 115,200 baud: a status line every 10 seconds; `s` scans the networks, `p` shows the head.
- Spare network page: `/wifi`. First access-point password and name: `src/config.h`; build with PlatformIO.
