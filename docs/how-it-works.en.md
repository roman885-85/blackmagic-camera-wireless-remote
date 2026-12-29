# How it works

[Українська](how-it-works.uk.md) · **English**

The design of the system, its protocols and all the commands, for those who want to connect their own program, add another pan-tilt head or change the code. To simply use it, the [bridge guide](bridge/bridge.en.md)
and the [app guide](app/app.en.md) are enough.

![Who talks to whom](bridge/pics-en/chain.png)

## Contents

- [The path of one command](#the-path-of-one-command)
- [Bridge and camera: Bluetooth](#bridge-and-camera-bluetooth)
- [The app's channel: BMPCC Link (UDP 5006)](#the-apps-channel-bmpcc-link-udp-5006)
- [HTTP: commands for your own programs](#http-commands-for-your-own-programs)
- [Pan-tilt head: nRF24 radio](#pan-tilt-head-nrf24-radio)
- [The FZ-1 drive](#the-fz-1-drive)
- [The app: video, focus, tracking](#the-app-video-focus-tracking)
- [PTZ controller](#ptz-controller)
- [Network ports](#network-ports)
- [What is where in the code](#what-is-where-in-the-code)

## The path of one command

The operator presses “ISO +” in the app:

1. The app takes the current value of the camera, finds the next one in the list for this model and builds a packet of the Blackmagic protocol.
2. The packet goes to the bridge over UDP with a number. If no confirmation comes within about 0.1 s, the app repeats it, then less and less often, for up to 2.5–4 s. The bridge remembers the last numbers and never does the same thing twice.
3. The bridge puts the packet into the queue for the camera. If an older value of the same parameter is still waiting there, the new one replaces it.
4. The packet goes to the camera over Bluetooth. The camera changes the ISO and reports the new value.
5. The bridge remembers the answer and within 0.1 s gives it to all apps and open pages.

Until the camera answers, the app shows the value that was set, not the old one: that is why the numbers do not jump back.

## Bridge and camera: Bluetooth

The bridge is an ordinary Bluetooth LE client based on the NimBLE library. The code is in [`src/camera_ble.cpp`](../src/camera_ble.cpp), the packets are built in [`src/bmd_protocol.h`](../src/bmd_protocol.h).

| Characteristic | UUID | What for |
|---|---|---|
| Blackmagic Camera service | `291D567A-6D75-11E6-8B77-86F30CA893D3` | the bridge finds the camera by it |
| Outgoing Camera Control | `5DD3465F-1AEE-4299-8493-D2ECA2F8E1BB` | write: commands to the camera |
| Incoming Camera Control | `B864E140-76A0-416A-BF30-5876504537D9` | notifications: what has changed in the camera |
| Timecode | `6D8F2110-86F1-41BF-9AFB-451D87E976C8` | notifications: timecode |
| Camera Status | `7FE8691D-95DC-4FC5-8ABD-CA74339B51B9` | state, power on or off |
| Device Name | `FFAC0C52-C9FB-41A0-B063-CC76282EB89C` | the name of the bridge shown in the camera |
| Protocol Version | `8F1FD018-B508-456F-8F82-3D392BEE2706` | protocol version |

**Pairing.** The camera shows 6 digits; they are typed once on the bridge screen (or sent with `/api/cmd?a=pin&v=123456`). The key is stored in the memory of the board.

**A camera packet** is the same as in SDI Camera Control:

```
[255] [length] [0] [0] [category] [parameter] [type] [operation] [data…]   padded with zeros to a multiple of 4
```

The length is 4 + the number of data bytes. Type: 0 — no data or boolean, 1 — int8, 2 — int16, 3 — int32, 4 — int64, 5 — string, 128 — 5.11 fixed point (the number × 2048). Operation: 0 — assign, 1 — add.
Numbers are little-endian. Example, start recording: `ff 09 00 00 0a 01 01 00 02 00 00 00 00 00 00 00`. All 88 parameters with their types and limits are in [`clients/web/protocol.js`](../clients/web/protocol.js); the table for
the app is generated from it.

**What turned out on the Pocket 4K** (this is not in the documentation):

- After connecting, the camera does not send all values. If anything is written to Camera Status, it sends all of them again. The bridge does this by itself 4 s after connecting; by hand it is `/api/resync`.
- The camera does not always report the start of a recording and never reports the end. The bridge keeps the recording state from its own commands.
- The camera does not report the focus position and the colour correction. The bridge and the app remember what they set.
- The iris obeys only the normalised value (0 — open, 1 — closed) and does not move if the step is smaller than 0.06–0.08.
- Bluetooth and Wi-Fi share one radio in the ESP32. A continuous search for the camera slows the network down, so the bridge searches in short intervals, and after pairing only for its own camera.
- “Connected” does not yet mean that the camera talks. After 6 seconds of silence the bridge subscribes to its data again and asks for everything; if there is no answer, it drops the connection and connects anew. If several attempts do not help, it restarts once, but not while recording, moving the head or updating. The counters are in `/api/diag`, part `camera`, the reason of a restart is `lastRestart`.

**Limits.** The bridge recognises the model and takes the allowed ISO, gain, white balance, shutter angles and frame rates from [`src/camera_models.cpp`](../src/camera_models.cpp), which follows the Blackmagic manuals. Every lens has its own
iris limits: the bridge opens and closes the iris once, reads the f-number and remembers it by the name of the lens.

## The app's channel: BMPCC Link (UDP 5006)

The app talks to the bridge through its own protocol over UDP: [`src/link.cpp`](../src/link.cpp) and
[`Link.kt`](../clients/app/shared/src/ua/bmpcc/control/core/Link.kt). With HTTP on poor Wi-Fi the requests queued up, and the “stop” for the head could arrive too late. Link has no connection: every packet stands on its own, and a lost one delays nothing.
If Link does not answer, the app falls back to HTTP.

A packet is `'B' 'L' 1 <type>` and fields; numbers are little-endian.

| Type | Direction | Fields | What it does |
|---|---|---|---|
| `H` | app → bridge | u32 client, u32 epoch, u32 since | “I am here and have everything up to since”, 10 times a second; the answer is `S` |
| `M` | app → bridge | u32 client, u32 number, i16 pan, tilt, zoom [, focus] × 1000 [, i16 zoom, focus × 10,000] [, u8 whose command] | speeds −1…1 every 40 ms while the stick is held; 0.8 s of silence means stop. Whose command: 1 for the head, 2 for zoom and focus, 3 or nothing for everything |
| `X` | app → bridge | u32 client, u32 number [, u8 whose command] | stop, several times in a row |
| `E` | app → bridge | u32 client, u32 number, i32 pan, i32 tilt × 1000°, u16 age, ms | where the head really is, according to the camera picture |
| `C` | app → bridge | u32 client, u32 number, u16 n, n bytes | camera packets; repeated until `A` |
| `K` | app → bridge | u32 client, u32 number, u8 action […] | 1 — ask for all values, 2 — camera off, 3 — camera on, 4 — start a head program (u8 bank, u8 step, u8 flags, u32 movement number), 5 — a stop that must arrive (u32 movement number [, u8 whose command]); repeated until `A` |
| `S` | bridge → app | u32 epoch, u32 seq, u8 part, u8 last, strings, state, records | the state and everything that has changed after since |
| `A` | bridge → app | u32 number, i16 result | confirmation: greater than zero means done |

`seq` grows with every change, `epoch` changes with every connection of the camera: so the app receives only what is new. After every start of the bridge both numbers begin at a new place, so answers from before and after a restart cannot be mixed up. A different `epoch` means: take everything again, `since=0`; a smaller `seq` in the same `epoch` is a late answer and is dropped.

## HTTP: commands for your own programs

The address is `http://bmpcc.local` or the one on the bridge screen. Answers are JSON, access from other pages (CORS) is open. There is no login: the bridge obeys everyone in the network.

```
curl "http://bmpcc.local/api/status"                         # state of the camera
curl "http://bmpcc.local/api/cmd?a=record&v=1"               # start recording
curl "http://bmpcc.local/api/cmd?a=iso&v=800"
curl "http://bmpcc.local/api/cmd?a=wb&v=5600&t=10"           # white balance 5600 K, tint 10
curl "http://bmpcc.local/api/ptz/run?bank=0"                 # start head program 1
```

An error is `{"ok":false,"error":"…"}` with a code: 400 — a wrong request, 409 — not possible now (the camera is not connected, the value is not known, there is no radio module), 423 — the settings are locked while recording,
503 — the bridge is busy, repeat.

### Camera

| Request | What it does |
|---|---|
| `GET /api/status` | in short: `ble`, `recording`, `iso`, `shutterAngle`, `shutterSpeed`, `wbKelvin`, `wbTint`, `fNumber`, `irisNorm`, `focus`, `gainDb`, `camera`, `error`, `ip` |
| `GET /api/state?since=&epoch=` | all parameters that have changed: `items` are `[category, parameter, type, "hex", 1 if received in this session]` |
| `/api/cmd?a=…&v=…` | one action, the list is below |
| `POST /api/raw` | ready camera packets as hexadecimal text (`Content-Type: text/plain`), up to 512 bytes |
| `/api/resync` | ask the camera to send all values |
| `/api/power?on=1` or `0` | camera on or off; the Pocket 4K does not carry out “off” |
| `GET /api/limits` | the limits of this camera and lens; `?probe=1` measures the iris range again |

Actions of `/api/cmd`:

| `a` | `v` |
|---|---|
| `record`, `record_toggle` | 1 — start, 0 — stop |
| `iso`, `iso_step` | a number; steps, for example `-1` |
| `shutter`, `shutter_speed`, `shutter_step` | an angle in degrees; 50 = 1/50 s; steps |
| `wb`, `wb_step`, `tint_step`, `awb` | kelvins (`t` is the tint, −50…50); steps; automatic white balance |
| `iris`, `fstop`, `iris_step`, `airis` | 0…1; an f-number; steps; automatic iris |
| `focus`, `focus_step`, `af` | 0…1; an offset, for example `0.02`; the camera's autofocus |
| `gain` | dB, for cameras with gain |
| `pin`, `forget` | 6 digits from the camera screen; forget the pairing |

### Focus points, scenes, lock

`GET /api/camx` is the state. Actions: `?focus=set&v=0..1` — set; `?focus=store&slot=0..2` — remember A, B, C; `?focus=go&slot=` — go there smoothly; `?focus=t&v=0.2..10` — time of the pull, s; `?focus=clear&slot=`.
`?scene=save&i=0..9&groups=1..127` — save a scene (groups: 1 — exposure, 2 — white balance, 4 — ND, 8 — format, 16 — picture, 32 — sound, 64 — screen), `?scene=load&i=`, `?scene=clear&i=`.
`?lock=1` — do not change the settings while recording.

### Pan-tilt head

| Request | What it does |
|---|---|
| `GET /api/ptz` | radio module, head, position, the running program, the FZ-1 box |
| `/api/ptz/move?pan=&tilt=&zoom=&focus=&seq=&who=` | speeds −1…1; repeat several times a second: after 1 s of silence the movement stops. `who=head` is only the head, `who=lens` only zoom and focus: neither stops the other |
| `/api/ptz/stop?seq=&who=` | stop; without `who`, everything |
| `/api/ptz/lens?axis=zoom&pos=0..1&speed=0.01..100&smooth=0..10` | FZ-1: turn a ring to a position (`axis=focus` for focus), speed in % of its own, smoothness optional; `?axis=zoom&stop=1` stops one ring smoothly, `?stop=1` stops both. Refusals with code 409: `no_module`, `no_unit`, `no_limits`, `axis_off` |
| `/api/ptz/bank?bank=0..9` | the points of a program: `[pan, tilt, speed, acceleration, smoothness, pause, time]` |
| `/api/ptz/point?bank=&op=…&i=` | `add` — add the current place, `here` — overwrite the place, `set` — change (`pan`, `tilt`, `speed` 10…100, `accel` s, `smooth` 0…100, `hold` s, `time` s), `del`, `up`, `down`, `clear`. `id` is your own number of the request: repeated after a lost connection, it does not add the point twice |
| `/api/ptz/run?bank=&step=&only=1&eye=1&seq=` | start; `step` — from which point, `only` — only to it, `eye` — the app will send the position seen in the picture |
| `/api/ptz/loop?on=1` | repeat in a loop |
| `/api/ptz/zero`, `/api/ptz/pos?pan=&tilt=` | “zero is here”; “the head is standing exactly here” |
| `/api/ptz/cal?…` | speeds of the head; `idle=1` — no jerk on diagonals |
| `/api/ptz/config?…` | protocol, channel, rate, power and address of the radio; `fzch`, `fzrate` — channel and rate of FZ-1; `save=0` — only until the restart |
| `GET /api/fz` | the FZ-1 box: whether it is connected, firmware, mode, positions, speed, smoothness, acceleration, supply |
| `/api/fz?…` | change and store in the box: `mode` (0 — zoom and focus, 1 — focus only, 2 — zoom only), `smoothZoom`, `smoothFocus` 0…10, `speedZoom`, `speedFocus`, `accel`, `lang` |
| `/api/ptz/raw`, `listen`, `rx`, `scan` | raw packets, reception, a scanner of the air: to work out the protocol of another head |

`seq` is a growing number (for example the time in milliseconds): the bridge rejects a late movement that arrives after a “stop”.

### Network, diagnostics, firmware

| Request | What it does |
|---|---|
| `/wifi`, `/api/wifi`, `/api/wifi/scan`, `/api/wifi/save?ssid=&pass=`, `/api/wifi/forget` | a spare way to set up the network; normally it is done on the bridge screen |
| `GET /api/diag` | uptime, reason of the last restart, memory, stack reserves, counters of losses |
| `GET /api/screen` | a snapshot of the bridge screen, BMP 320 × 240 |
| `GET /api/version` | the bridge version, whether the key is the default one, whether new firmware is still on trial, the FZ-1 version |
| `POST /update?key=<bridge key>` | write bridge firmware: the file as the whole body or in the field `firmware`. Refusals: 403 — wrong key, 409 — recording, movement or a box update is going on (`&force=1` — write anyway) |
| `POST /api/fz/update?key=<bridge key>` | store FZ-1 firmware (`.fz1`) in the bridge and write it to the box by radio; progress is in `GET /api/fz`, field `upd` |
| `POST /api/key` | change the bridge key: form `old`, `new`. The key is also the password of its access point |

The bridge is small: four connections at a time and about 60 KB of free memory. Your program should keep one connection open (keep-alive) and ask `/api/state` a few times a second, not more often.

## Pan-tilt head: nRF24 radio

The Zifon YT1500Pro head and its remote control talk through an Si24R1 (compatible with the nRF24L01+). The bridge takes the place of the remote control. The parameters, found by receiving and recording the air:

| Parameter | Value (remote control on channel 00) |
|---|---|
| Frequency, rate | channel 10 (2410 MHz), 250 kbit/s |
| Address | `00 15 A1 70 90` |
| Packet | 5 bytes, 2-byte CRC, with acknowledgement |

| Data | Meaning |
|---|---|
| `00 00 08 08 A1` | stop |
| `00 3F H V A1` | movement. H: `3n` — left, `5n` — right; V: `Bn` — up, `9n` — down; n is the speed 1…8; `00` — the axis stands still |
| `00 43 08 08 A1`, `00 45 08 08 A1` | buttons A and B of the remote control |

While the head is moving, the packets go every 3 ms: with longer pauses it jerks. “Stop” is repeated until the head has acknowledged it three times (1.5 s at most).

**Position.** The head does not report where it is. The bridge calculates it from the commands the head has acknowledged and from the measured speeds of the eight steps ([`src/motion.cpp`](../src/motion.cpp)). When the app sees the camera picture, it sends the
real position to the bridge several times a second, and the movement ends more precisely.

**Another head with nRF24.** Add an entry to [`src/ptz_protocol.cpp`](../src/ptz_protocol.cpp): the radio parameters and a function that builds a packet from three speeds. `/api/ptz/scan`, `/api/ptz/listen` and the programs `tools/ptz-*.py` help to work out an unknown protocol.

## The FZ-1 drive

FZ-1 is a separate box with the same radio module. It has a channel of its own: **82 (2482 MHz), 1 Mbit/s**, address `42 5A 4F 4F 4D`. The code of the box is in [`focus-zoom-module/firmware`](../focus-zoom-module/firmware), that of the bridge in [`src/fz.cpp`](../src/fz.cpp).

**One radio module serves both the head and FZ-1.** The head expects a packet every 3 ms. The bridge sends it, goes to the FZ-1 channel for a moment, gives the speeds of zoom and focus and is back before the next packet for the head. So everything moves at the same time, and a second radio module is not needed.

| Packet | Bytes |
|---|---|
| Command | `B3`, number, command, data…, XOR of all the previous ones |
| 5 — speed | zoom i16, focus i16 in 0.01 %, axis mask |
| 2 — stop | axis mask |
| 6 — to a position | axis (0 — zoom, 1 — focus), u16 0…10000, speed u16 in 0.01 %, smoothness 0…10 or 255 for its own |
| 7 — a setting | which one, value u16; 7 and 8 are the reverse of the zoom and focus motor, 0 or 1 |
| 4 — ask for the state, 8 — ask for the settings | — |
| 9 — go to the update | `FZU` |
| Answer (in the acknowledgement) | `B4`, number, flags, zoom u16, focus u16, supply × 0.1 V, firmware, flags 2, XOR |
| Settings | `B8`, 32 bytes: versions, mode, speeds, smoothness, acceleration, current, travel of the rings, reverse |

The bridge finds the box by itself, within a second after it is switched on. While a lever is held, the speed is sent every 20 ms without a break. After 0.4 s of silence the box stops the motors smoothly by itself. Commands 1 and 3 (whole percent) remain for box firmware 1 and 2: the bridge finds such a box on the channel of the head. A simple packet for zoom only, `B2`, 1, speed, number, XOR, is there for home-made modules that cannot answer.

**Update by radio.** The first 3 KB of the box memory hold a loader written in assembly language: radio, screen, writing to memory. The app writes the firmware to the bridge; the bridge checks it and passes it to the box in 1 KB parts, each with a checksum. If the power goes halfway, the loader stays intact and the update starts again by itself. The formats are in [`boot/boot.S`](../focus-zoom-module/firmware/boot/boot.S) and [`common/fz1.h`](../focus-zoom-module/firmware/common/fz1.h).

⚠ A bridge older than 2.2.13 does not see a box with firmware 3: update the bridge first.

## The app: video, focus, tracking

The app is written in Kotlin and Compose, with a part shared by all three systems ([`clients/app/shared`](../clients/app/shared)). Video is received by a separate helper process, so that a driver failure does not close the app:

| System | Helper | Where the picture comes from |
|---|---|---|
| Mac | `bmpcc-capture` (Objective-C++) | DeckLink SDK, AVFoundation, NDI |
| Windows | the same protocol, in Kotlin | DirectShow, NDI |
| Android | inside the app | Camera2, USB cameras (UVC) |

The helper gives the frames to the app, to other programs over NDI, and to the screen of a PTZ controller over RTSP. Noise reduction and “vibrance” are calculated by the graphics card; they do not get into the file on the camera's card.

**Focus by the picture.** The app measures the contrast of the chosen area, moves the ring in small steps and looks for the sharpest place. Faces are found by Apple Vision on a Mac and by the YuNet model on Windows; the app does not determine who it is and stores nothing.
**Tracking with the head** is the same area plus a calculation of the speed needed to keep the person in their place in the frame. While the head is following, the app also keeps the focus on that person: it judges the distance by the size of the face and
corrects the ring.

## PTZ controller

The app presents itself as a PTZ camera: the controller finds it in the network, and the app translates its commands for the bridge.

| Protocol | What works |
|---|---|
| VISCA over IP (Sony), plain VISCA over UDP and TCP | movement; zoom and focus with a speed (8 steps and the high resolution of Sony), to a position, to a position in a given time; autofocus, iris, ISO, shutter, white balance, presets, answers to inquiries |
| ONVIF | search in the network, movement, presets, the address of the picture |
| Pelco-D | movement, zoom, focus, presets |
| NDI PTZ | movement, zoom, focus, exposure, white balance, presets, if the controller receives NDI |
| RTSP | the picture for the controller's screen: H.264, 1280 × 720 |

Preset N on the controller is head program N.

While the stick is held still, some controllers send no new movement commands and only ask for the state. So a pause in the commands does not stop the head. Complete silence does: if a controller that kept asking falls silent for 3 s, the app sends “stop”.

## Network ports

| Port | Who listens | What for |
|---|---|---|
| TCP 80 | bridge | web page, HTTP, firmware over Wi-Fi |
| UDP 5006 | bridge | the app's channel |
| UDP 5353 | bridge | the name `bmpcc.local`, the service `_bmpcc._tcp` |
| UDP 52381, 1259, 5678; TCP 5678, 1259 | app | VISCA and Pelco-D, when reception is on |
| TCP 8899, 80; UDP 3702 | app | ONVIF |
| TCP 8554 | app | RTSP: `rtsp://<address of the computer>:8554/live` |
| NDI ports | app | sharing the picture, when the splitter is on |

## What is where in the code

| Files | What is in them |
|---|---|
| `src/main.cpp`, `config.h` | start, LED, BOOT button, pins of the board, password of the access point |
| `src/camera_ble.*`, `bmd_protocol.h`, `camera_store.*` | Bluetooth of the camera, packets, the last values of all parameters |
| `src/camera_control.*`, `camera_models.*`, `camera_extras.*` | actions and steps, limits of models and lenses, focus points and scenes |
| `src/web_ui.*`, `http_server.*`, `link.*` | HTTP commands, web server, the app's channel |
| `src/wifi_manager.*`, `net_watch.*`, `mem.h` | network, connection watchdog, memory accounting |
| `src/nrf24.*`, `ptz.*`, `ptz_protocol.*`, `motion.*` | radio module, head, the engine of head programs |
| `src/fz.*`, `fz_store.*` | FZ-1: connection, settings, box firmware and writing it by radio |
| `src/display_ui.*`, `ui_engine.*`, `ui_fonts.h`, `ui_help.h` | the bridge screen |
| `clients/web/protocol.js`, `camera.js`, `layout.js`, `ui.js`, `i18n.js`, `ru.js` | web page: protocol, connection, layout, screens, languages |
| `clients/app/shared/src/…/core` | connection to the bridge, autofocus, tracking, VISCA, ONVIF, NDI PTZ |
| `clients/app/shared/src/…/ui` | screens of the app, strings in three languages |
| `clients/app/desktop`, `clients/app/android` | the window, capture helpers, everything that depends on the system |

Comments in the code are in Ukrainian and Russian.
