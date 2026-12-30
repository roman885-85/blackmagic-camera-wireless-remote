# Wireless remote for Blackmagic cameras (BMPCC Control)

**English** · [Українська](README.uk.md) · [☕ Buy me a coffee](https://ko-fi.com/romanbarakov)

A home-made system that turns the **Blackmagic Pocket Cinema Camera 4K** into a remotely controlled camera. The camera stands wherever it has to; recording, exposure, focus, zoom and movement are
run by a person at a desk, from a computer, a phone, a browser or an ordinary PTZ controller.

Next to the camera stands the **bridge**, a small ESP32 board with a touch screen. It talks to the camera over Bluetooth, to the network over Wi-Fi, and to a pan-tilt head and a lens drive over radio.

![Everything on one camera: the bridge in its case on the right, FZ-1 turning the lens rings](bridge-case/pics/uk/bridge-with-fz1-front.jpg)

*The picture is a 3D render.*

> **Print files in the Bambu Lab format (`.3mf`), updated on 29 Dec 2026: the folder [`Bambu-Lab-3mf`](Bambu-Lab-3mf/README.en.md).** All FZ-1 parts, the bridge case, the printed fasteners, the storage case, the test pieces; a picture of every plate.
>
> Your printer: [X1C](Bambu-Lab-3mf/X1C) · [X1](Bambu-Lab-3mf/X1) · [X1E](Bambu-Lab-3mf/X1E) · [X2D](Bambu-Lab-3mf/X2D) · [P1S](Bambu-Lab-3mf/P1S) · [P1P](Bambu-Lab-3mf/P1P) · [P2S](Bambu-Lab-3mf/P2S) · [P3C](Bambu-Lab-3mf/P3C) · [A1](Bambu-Lab-3mf/A1) · [A1 mini](Bambu-Lab-3mf/A1-mini) · [A2L](Bambu-Lab-3mf/A2L). Or [as one archive](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/print-2026-12-28). [Description of every model, PDF](Bambu-Lab-3mf/models-description.en.pdf).
>
> <a href="Bambu-Lab-3mf"><img src="docs/bambu/pics/en/all-FZ-1.jpg" width="49%" alt="All FZ-1 parts on 11 plates"></a> <a href="Bambu-Lab-3mf"><img src="docs/bambu/pics/en/all-Korpus-mosta.jpg" width="49%" alt="All parts of the bridge case on 6 plates"></a>

![Who talks to whom](docs/bridge/pics-en/chain.png)

## What it is for

The camera can be controlled over Bluetooth, but that reaches a few metres, accepts one device at a time and lives in a phone that has to stay close. The bridge removes these limits: it stays next to
the camera and opens it to the whole network.

| Where to use it | What you get |
|---|---|
| Live production from a stage or a hall | The camera is by the stage or on a balcony, the operator is at the director's desk. The picture and all the controls are in one window |
| One person instead of several | The head follows a person by itself, the app keeps them in focus; repeated moves are recorded in advance |
| A cinema camera instead of a PTZ camera | A PTZ controller sees it as a regular camera: joystick, zoom, focus, presets |
| Studio, interviews | Several scenes with camera settings, smooth focus pulls between points A, B and C |
| A crane, a high or a tight place | Nobody has to walk up to the camera: power for the bridge and Wi-Fi are enough |

## What it is made of

| Part | What it is | Sources | Ready to use |
|---|---|---|---|
| **Bridge** | firmware for the ESP32-32E board with a 2.8″ screen | [`src/`](src) | [bridge release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/bridge-v2.2.20) |
| **Bridge web page** | control from a browser, nothing to install | [`clients/web/`](clients/web) | already inside the bridge firmware |
| **BMPCC Control** | app for Mac, Windows and Android: live video, focus by the picture, tracking, PTZ controller | [`clients/app/`](clients/app) | [app release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/app-v2.2.20) |
| **FZ-1** | motor drive for the focus and zoom rings: printed parts, board (perfboard or factory-made), firmware | [`focus-zoom-module/`](focus-zoom-module) | [FZ-1 release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/fz1-2026-12-30-v8.2) |
| **Bridge case** | a printed case for the bridge board and the radio module: sits on the camera cage, the screen swivels | [`bridge-case/`](bridge-case) | in the bridge release |
| **Storage case** | a printed case for the whole kit: three trays, latches, a lid with a handle | [`storage-case/`](storage-case) | in the FZ-1 release |
| **Files for Bambu Lab** | ready projects for the X1 Carbon, printers like it and the A series: all parts of FZ-1, the bridge case and the storage case, and the printed fasteners, one spool per plate, no AMS needed. PETG and ABS, for the X1 Carbon also ASA and PLA | [`tools/bambu/`](tools/bambu) | [`Bambu-Lab-3mf/`](Bambu-Lab-3mf/README.en.md), [print files release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/print-2026-12-28) |
| **Flashing wizard** | one page for Chrome or Edge that writes the firmware on Windows, Mac and Linux | [`tools/flash-wizard/`](tools/flash-wizard) | in the bridge and FZ-1 releases |

Only the bridge is required. The app, the case, the head, FZ-1 and the controller are optional, in any combination.

![BMPCC Control: the camera picture with the control blocks over it](docs/app/pics/en/shoot.png)

## Quick start

**1. Flash the bridge.** You need an ESP32-32E 2.8″ board (LCDwiki E32R28T) and a USB cable that carries data.

- Download `flashing-wizard.html` from the [bridge release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/bridge-v2.2.20) and open it in Chrome or Edge.
- “BMPCC bridge” → “By USB cable” → “Choose the port” → “Write”. Details: [flashing](focus-zoom-module/FLASHING.md).

**2. Connect the camera.** On the bridge screen: touch the four crosses, choose your Wi-Fi network (“MENU” → “Wi-Fi” → “Networks”). Turn Bluetooth on in the camera and type on the bridge the 6 digits
that the camera shows. Details: [bridge guide](docs/bridge/bridge.en.md).

**3. Control it.** Open `http://bmpcc.local` in a browser: everything works already.

**4. Install the app** if you need live video, focus by the picture, tracking or a PTZ controller: [app release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/app-v2.2.20), then the
[user guide](docs/app/app.en.md). It finds the bridge by itself.

**5. Add a head or FZ-1.** An nRF24L01+ radio module is connected to the bridge: [eight wires](docs/bridge/bridge.en.md), section “Connecting the radio module”. One module serves both the head and FZ-1 at the same time. The board and the module fit into a [printed case](bridge-case).

**6. Later updates come from the app.** “Device” → “Updates”: the bridge is updated over Wi-Fi, FZ-1 by radio through the bridge. The bridge goes first, then FZ-1; “Update all” does it in this order. The app asks once for the bridge key, which is the password of its access point.

## What it can do

| Feature | Details |
|---|---|
| Camera | Recording, ISO, shutter speed or angle, white balance, iris, focus, ND, format and codec, colour correction, sound, slate: all 88 parameters of the Blackmagic protocol |
| Limits of the settings | The bridge knows the camera model (from the Blackmagic manuals) and measures the iris range of the lens by itself |
| Live video | Blackmagic DeckLink cards, USB capture cards, webcams, NDI sources; zebra, focus assist, false colour, sound levels, noise reduction |
| Focus by the picture | A long press on a point, a zone, an object or a face; after that the app can hold the focus by itself (Mac and Windows) |
| Focus points and scenes | A, B, C with a smooth pull of 0.2–10 s; 10 sets of camera settings |
| Pan-tilt head | Joystick, arrow keys, smooth start and stop; 10 programs of 16 points are run by the bridge itself, even if Wi-Fi is gone |
| Tracking | The head follows the chosen person or object, the focus stays on the target (Mac and Windows) |
| PTZ controller | The app presents itself as a PTZ camera: VISCA over the network, ONVIF, Pelco-D, NDI; the picture for the controller's screen goes by RTSP |
| Sharing the picture | One capture card for the app and for Wirecast, OBS or vMix: the app gives the picture to the network as an NDI source (Mac and Windows, needs the free NDI Tools) |
| FZ-1 | Motors turn the focus and zoom rings: from the knob on the box, from the app, from the bridge page, from the controller. Speed, smoothness and acceleration are set for each ring and stored in the box; the head, zoom and focus move at the same time |
| Updates | The app updates the bridge and FZ-1 without cables; the bridge can also be updated from its web page. The bridge rejects firmware that does not start, and an interrupted FZ-1 update starts again |
| Without a computer | The main buttons are on the bridge screen |
| Your own programs | HTTP and UDP: [the commands](docs/how-it-works.en.md) |
| Languages | App and web page: Ukrainian, English, Russian; bridge and FZ-1 screens: Ukrainian, English |

## Compatibility

✅ — tested on real hardware · 🧪 — tested only with a simulator or a test program · ❔ — should work, not tested · ❌ — does not work

### Cameras

| Camera | State | Note |
|---|---|---|
| Blackmagic Pocket Cinema Camera 4K | ✅ | everything was developed on it |
| Pocket 6K, 6K G2, 6K Pro; Cinema Camera 6K; PYXIS 6K, 12K | ❔ | controlled the same way according to the Blackmagic manuals; the limits of these models are already in the bridge |
| URSA Mini Pro 4.6K G2, 12K; URSA Broadcast G2; URSA Cine | ❔ | the same |
| Blackmagic Studio, Micro | ❌ | no Bluetooth control |
| Cameras of other makers | ❌ | a different protocol |

The camera does not send video over Bluetooth: for a picture in the app you need an HDMI or SDI cable and a capture card. The Pocket 4K does not report its focus position and colour correction, so the bridge and
the app show what they set last.

### Hardware

| What | State | Note |
|---|---|---|
| ESP32-32E 2.8″ board (ILI9341V, XPT2046 touch) | ✅ | other ESP32 boards need changes in `src/config.h` and `platformio.ini` |
| nRF24L01+ mini radio module (Si24R1 chip) | ✅ | 3.3 V supply, a 10–47 µF capacitor at the module; the antenna must not be above the board or near metal |
| Zifon YT1500Pro pan-tilt head | ✅ | remote control channel 00 |
| Other pan-tilt heads | ❌ | a protocol can be added in `src/ptz_protocol.cpp` |
| Fomako KC608 Pro controller | ✅ | VISCA over the network and the RTSP picture; ONVIF search is 🧪 |
| Other VISCA, ONVIF, Pelco-D, NDI controllers | 🧪 | tested with test commands |
| FZ-1 | ❔ | not assembled yet; the models and the joints are checked on a computer only; firmware 3.1.2 runs on a Nano board with the screen and the radio module, the motors are not connected yet |
| FZ-1 factory boards | ❔ | the schematic, the layout and the factory files are checked in KiCad; no board has been made yet |
| Bridge case for the Tilta TA-T01-B cage | ❔ | not tried on the cage yet; the cage holes come from photographs, with an error of up to 0.5 mm |
| Storage case | ❔ | checked on a model and in Bambu Studio; not printed yet |

### Where the app runs

| System | State | Note |
|---|---|---|
| macOS 11+, Intel | ✅ | DeckLink, a USB card, NDI into Wirecast; build 2.2.15 is in use; 2.2.20 differs only in the firmware inside |
| macOS 11+, Apple Silicon | ❔ | the universal build is ready, it has never been started on such a Mac |
| Windows 10, 11 (64-bit) | ❔ | the package is ready, this version has not been started on Windows yet; run `Перевірка відео — Video check.bat` first |
| Android 8+ | ❔ | the early version 2.0 worked in an emulator with the real bridge; 2.2.20 has only been built |
| Bridge web page, Chrome | ✅ | other browsers are ❔ |

### Ready firmware

- **Bridge 2.2.20 (30 Dec 2026) and FZ-1 3.1.2 (29 Dec 2026)** are the latest. Both run in real boards: the bridge with the camera, the head and the controller, the box with its screen and radio module. The motion of the FZ-1 motors was tested only with a simulator.
- **Update in this order:** the app, the bridge, FZ-1. A bridge older than 2.2.13 does not see a box with firmware 3. Firmware 3 is written over USB the first time, then by radio.
- If new firmware fails, the bridge rejects it and goes back to the previous one by itself.

## How it works

1. The bridge finds the camera over Bluetooth, asks for the PIN once and then connects by itself. Every setting is a packet of the Blackmagic protocol; the bridge remembers everything the camera reports.
2. The app talks to the bridge through its own UDP channel: it gets the changes 10 times a second and sends head movements every 40 ms. A lost packet breaks nothing. The web page works over HTTP.
3. Video does not go through the bridge. The app takes it from a capture card or NDI on its own computer, and uses it to focus and to steer the head.
4. The head and FZ-1 listen to the bridge over nRF24 radio (2.4 GHz). If the link is lost, the movement stops by itself within 0.3–1 s.
5. Head programs are stored and run by the bridge, so they do not depend on the network.

In detail, with all commands and packets: [how it works](docs/how-it-works.en.md).

## Instructions

| No. | Instruction | In the repository | PDF |
|---|---|---|---|
| 1 | FZ-1 — assembly drawings and documentation, 47 sheets | [sources](focus-zoom-module/docs/sborka) | in the FZ-1 release |
| 2 | FZ-1 — kit parts list | [PARTS-LIST.md](focus-zoom-module/PARTS-LIST.md) | in the FZ-1 release |
| 3 | FZ-1 — printing the parts | [PRINTING.md](focus-zoom-module/PRINTING.md) | in the FZ-1 release |
| 4 | FZ-1 — device and firmware description | [README.md](focus-zoom-module/README.md) | in the FZ-1 release |
| 5 | FZ-1 and the bridge — flashing | [FLASHING.md](focus-zoom-module/FLASHING.md) | in the FZ-1 and bridge releases |
| 6 | BMPCC bridge — user guide, with the case | [bridge.en.md](docs/bridge/bridge.en.md) | in the bridge release |
| 7 | BMPCC Control — user guide | [app.en.md](docs/app/app.en.md) | in the app release |
| 8 | FZ-1 — factory board, 27 sheets | [sources](focus-zoom-module/pcb) | in the FZ-1 release |
| 9 | Printing on Bambu Lab | [bambu.en.md](docs/bambu/bambu.en.md) | in the FZ-1 release |
| 10 | FZ-1 — printed fasteners, 4 sheets | [sources](focus-zoom-module/docs/sborka/a9_abs.py) | in the FZ-1 release |
| 11 | Storage case | [keis.en.md](docs/keis/keis.en.md) | in the FZ-1 release |

All of them are in Ukrainian and English. For developers: [how it works](docs/how-it-works.en.md), [building and tests](docs/build.en.md).

## The FZ-1 drive

![FZ-1 on the camera: two motors on the lens rings](focus-zoom-module/docs/sborka/snimki/overview-front.jpg)

FZ-1 is for lenses whose zoom or focus the camera cannot turn by itself. Two 28BYJ-48 motors sit under the lens, the control box with a screen and a dial sits on a stand leg. Every part is one colour: the orange letters and lines are separate parts that go into the black ones. The housings, the rail, the brackets and the
gears are 3D-printed, the rest are ordinary parts from a shop. The models fit the Tilta TA-T01-B cage and three lenses: Nikon 16-85, Lumix 35-100 and Olympus 14-45. For others there is a universal toothed band. The rail with its brackets comes in two versions: the new one and the [old one](focus-zoom-module/cad/old-rail).

No steel screws and nuts at hand? Most of them can be printed from ABS: the studs and nuts of the brackets, the 1/4″ screws, the box nut, the bolts and nuts of the clamp. The M3 screws, the M3 inserts and the M4 × 10 screws of the rail stay steel. Steel fasteners are stronger; what replaces what and how to tighten it is in instruction 10.

The board of the control box is either soldered by hand on a 73 × 34 mm perfboard or ordered from a factory: there is a [two-layer and a single-sided one](focus-zoom-module/pcb), with gerber files, parts lists, a schematic and a guide.

## Bridge case

![The bridge in its case on the camera cage, screen facing the operator](bridge-case/pics/uk/bridge-swivel-operator.jpg)

The case covers the board and the radio module; the orange frame of the screen is a separate part. It holds the bridge on the right-hand bar of the Tilta TA-T01-B cage. The screen swivels from “to the right” to “back, to the operator” and tilts. The files and the steps are in [`bridge-case/`](bridge-case).

## Storage case

<img src="storage-case/pics/keis.jpg" width="60%" alt="The case for FZ-1 and the bridge, handle up">

The whole kit lies in a printed case of 162 × 163 × 211 mm: the rail with the motors, the control box, the bridge, rings, cables, keys and power supplies. Latches hold the three trays together, and for a short shoot you can take only the trays you need. Files and instructions are in [`storage-case/`](storage-case).

## Safety

- **Change the password of the access point.** The ready firmware has the password `bmpcc-bridge`, the same for everybody. It is also the key for writing new firmware into the bridge. You can change it in the app or on the bridge page; it stays after updates.
- **Do not open the bridge or the app to the internet.** They work over HTTP and UDP without encryption and without a login: whoever is in your network can control the camera. For access from outside use a VPN.
- While “PTZ controller” is on, the app accepts VISCA, ONVIF and Pelco-D commands from anybody in the network.
- Neither the bridge nor the app sends anything to the internet.
- Flash only when you are not live and not recording: the bridge restarts, and there is no control for about a minute.

## Building

```
(cd tools/web-bundle && npm install)           # once: the web page of the bridge as a single file
pio run                                        # bridge firmware (PlatformIO)
clients/build.sh test                          # tests of the protocol and the web page (Node.js 18+)
clients/build.sh mac                           # the app for Mac; also windows, android, all
focus-zoom-module/firmware/build.sh            # FZ-1 firmware (avr-gcc from the Arduino IDE)
python3 tools/flash-wizard/src/build.py tools/flash-wizard/wizard.json flashing-wizard.html
```

Everything you need for that, the simulators and the tests: [building](docs/build.en.md).

| Folder | What is in it |
|---|---|
| `src/`, `platformio.ini` | bridge firmware: camera Bluetooth, Wi-Fi, screen, web server, head and FZ-1 |
| `clients/web/` | the bridge web page, the parameter table and the protocol codec |
| `clients/app/` | the app in Kotlin and Compose: shared part, Mac and Windows, Android |
| `clients/tools/` | bridge simulator, camera drawings, release key for Android |
| `focus-zoom-module/` | FZ-1: OpenSCAD models, STL files, firmware, factory boards (`pcb/`), instructions 1–5, 8 and 10 |
| `bridge-case/` | the bridge case: OpenSCAD model, STL files, pictures |
| `storage-case/` | the storage case: OpenSCAD model, STL, pictures |
| `docs/` | guides of the bridge, the app and printing on Bambu Lab, how it works, building |
| `tools/` | flashing wizard, files for Bambu Lab, simulators of the screen, the head and the web server, nRF24 radio analysis |

Comments in the code are in Ukrainian and Russian.

## Support the project

The project is free. If it is useful to you, you can [buy me a coffee on Ko-fi](https://ko-fi.com/romanbarakov) ☕. It is voluntary and unlocks nothing: everything stays open to everyone.

## License

© 2026 Roman Barakov ([roman885-85](https://github.com/roman885-85/)). Free to use, change, build and sell, also commercially; keep the author's name and the license text.

| Part | License |
|---|---|
| Programs and firmware | [MIT](LICENSE) |
| Factory boards of FZ-1 | [CERN-OHL-P-2.0](LICENSES/CERN-OHL-P-2.0.txt) |
| 3D models, print files, guides, pictures | [CC BY 4.0](LICENSES/CC-BY-4.0.txt) |

Which file has which license and how to name the author: [LICENSES](LICENSES/README.md). Third-party code and its licenses: [NOTICE.md](NOTICE.md). Changes by version: [CHANGELOG.md](CHANGELOG.md) (in Ukrainian).

The project is not affiliated with Blackmagic Design, Zifon, Fomako, Tilta or other makers; the names of their products are trademarks of their owners and are used only to describe compatibility.
