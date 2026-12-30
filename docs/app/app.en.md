# BMPCC Control — user guide

**English** · [Українська](app.uk.md)

An app for Mac, Windows and Android: live video from the camera, its settings, focus, the pan-tilt head, sound and the slate in one window. It drives the camera through the bridge, so set the bridge up first: “BMPCC bridge — user guide” (instruction 6).

![The Shoot tab: the camera picture with the blocks on top](pics/en/shoot.png)

*The Shoot tab: the camera picture with the blocks on top*

# What you need

| What | What for | Required |
|---|---|---|
| A Blackmagic camera with Bluetooth | the camera to control; tested with the Pocket Cinema Camera 4K | yes |
| BMPCC bridge, an ESP32 board with a screen | keeps the Bluetooth link to the camera and passes commands from the network | yes |
| A computer or phone on the same network as the bridge | runs the app | yes |
| A capture card (Blackmagic DeckLink or USB) or an NDI source | the live picture in the window; without it everything works except video, focus by picture and tracking | no |
| A Zifon YT1500Pro pan-tilt head and an nRF24L01+ radio module in the bridge | camera moves, movement programs, tracking | no |
| FZ-1, motors on the lens rings | focus and zoom on lenses without motors of their own | no |
| A PTZ controller (tested with the Fomako KC608 Pro) | stick, zoom and presets on the operator’s desk | no |
| NDI Tools (free, ndi.video) | passing the picture to Wirecast, OBS, vMix | no |

# Installation

The files are on the project’s releases page on GitHub.

## Mac

- macOS 11 or later. `…-mac-universal.dmg` is for Intel and Apple Silicon, `…-mac-x64.dmg` for Intel only.
- Open the image and drag “BMPCC Control” to Applications.
- The app is not signed with an Apple certificate, so macOS stops the first launch. Open System Settings → Privacy & Security and click “Open Anyway”.
- Allow the local network, camera and microphone when asked: the network is for the bridge, the camera and microphone are for the capture card. The app sends nothing to the internet.
- DeckLink cards need Blackmagic Desktop Video.

## Windows

- Windows 10 or 11, 64-bit. Unpack `…-windows-x64.zip` into an ordinary folder and run `BMPCC Control.exe`. Java is included.
- If Windows says the publisher is unknown, click “More info” → “Run anyway”.
- When the firewall asks, allow private networks for the app and for Java.
- `Перевірка відео — Video check.bat` in the same folder checks capture, NDI and the encoder, and writes `report.txt`.

## Android

- Android 8 or later. Copy `…-android-debug.apk` to the phone, open it and allow installation from that source.
- Camera access is needed only for video from the phone’s camera or a USB capture device.

## Without installing

The bridge has a web page of its own: `http://bmpcc.local` in a browser. It has all the camera and head controls, but no live video, focus by picture or tracking.

# First steps

The bridge is the board with a screen next to the camera. It drives the camera over Bluetooth and joins your Wi-Fi; the app controls the camera through the bridge.

1. Turn on the camera and Bluetooth in its menu (Setup → Bluetooth).
2. Turn on the bridge and pick the Wi-Fi network on its screen — the same one your computer or phone uses.
3. First connection: the camera shows a code — enter it on the bridge screen.
4. The app finds the bridge by itself within seconds. If it does not, open Device → Bridge address and search.

The dot next to the camera name: green — the camera is online, yellow — the bridge works but there is no camera, red — no bridge.

Not sure what a button does? Rest the mouse on it for half a second, or hold your finger on it on a phone, and an explanation appears.

![Help: the “?” button at the top right; it holds the same texts as this guide](pics/en/help.png)

*Help: the “?” button at the top right; it holds the same texts as this guide*

# What the signs mean

| Sign | What it means |
|---|---|
| f/4.4 | Iris: the opening of the lens. A smaller number is brighter with a softer background; a larger one is darker with more of the scene sharp. |
| ISO | Sensitivity of the camera. Higher is brighter but noisier (grain). |
| 1/50, 180° | Shutter: how long each frame is exposed, as a fraction of a second or as an angle (180° is half of the frame time). Longer is brighter but motion blurs. |
| 5600K | White balance. A smaller number is colder (bluer), a larger one is warmer (yellower). The tint next to it shifts towards green or magenta. |
| 30p | Frames per second. |
| BRAW 5:1, ProRes | Recording format on the card. The second number is compression: 12:1 takes less space, 3:1 gives the best quality. It does not affect the air picture. |
| 4K DCI, Ultra HD | Frame size of the camera. 4K DCI is wider than the screen, so thin black bars show at the top and bottom on air. Ultra HD fills the whole screen. |
| Video / Film | Dynamic range. Video is a finished picture; Film is grey and flat, to be graded later. |
| LUT | A ready-made colour table the camera applies to the picture. |
| dB | Loudness. 0 is the limit; beyond it the sound distorts. Keep voices around −12. |
| AF | The camera’s own autofocus, once per press. |
| A, B, C | Focus memory: hold to store, press to return smoothly. |
| W and T | Zoom: W is wider, T is closer. |
| ▶ 3, ⌖, ↻ | Head programs: ▶ is a recorded movement with the number of points; ⌖ is a single place; no mark means empty. ↻ repeats in a loop. Hold a number to open or delete it. |
| NDI | Video over the network: several apps and computers can take one picture. |
| PTZ | Pan, tilt and zoom: driving the head and the lens from a controller. |
| — | The camera has not reported this value yet. |
| Yellow number | A value from the last connection that the camera has not confirmed yet. |

# The Shoot tab

Tap a value — ISO, iris, shutter, white balance, frame rate — and a dial opens: drag it or press the arrows. Tap “BRAW…” or the resolution below them to open the recording format.

“Over video” fills the tab with the picture and puts semi-transparent blocks on top. “Separate” gives the picture its own block next to the others.

“Blocks” chooses which of them to show. Tap “Locked” to free the blocks: move them by the title and resize them by the bottom right corner. The app remembers the layout of each view; “Reset layout” restores the initial one.

## Where the picture comes from

The computer itself receives the picture: the camera is connected to it with an HDMI or SDI cable through a capture device. The bridge takes no part in this. The device is chosen in the list at the top of the Shoot tab.

Mac — Blackmagic DeckLink cards, USB capture, cameras and NDI sources on the network. Windows — the same (NDI needs NDI Tools). Android — the phone’s camera, USB capture and webcams over OTG.

No picture? Set “Mode: auto”, check the cable and that the camera sends video to its output. “Device busy” means another app holds it: release it there or take that app’s picture as an NDI source.

To give the device to another app, choose “Off” in the list. The first time, the system asks for camera access — allow it.

![The Video button on the Shoot tab: source, splitter, noise reduction, focus and tracking](pics/en/video.png)

*The Video button on the Shoot tab: source, splitter, noise reduction, focus and tracking*

## Colour and noise

The picture in the window, on air (NDI) and on the controller’s screen is the same one. The graphics card processes it.

Color, brightness, gamma, contrast, sharpness and the wheels on the Look tab are done by the camera, so they are in the recording too. “Vibrance” and “Noise reduction” are added by the app: they are in the window and on air, but not in the camera’s recording.

“Noise reduction” (the Video button on the Shoot tab) removes grain in a dark hall. “The window shows: as from camera” is only for comparison; the air picture does not change.

If colours on air are too strong or too pale, tap the number next to “Vibrance” to set it to zero.

## Hints for the operator

These are hints for the operator. On a computer they are seen only in the app’s window and never go on air or to the controller’s screen.

Zebra puts stripes where the picture is too bright: lower the ISO or close the iris until they leave the faces.

Focus assist highlights sharp edges: whatever glows is in focus.

False colour shows brightness as colours: purple and blue are dark, green is the middle, pink is light skin, yellow is almost white, red is overexposed; the rest is grey.

The zebra level and focus-assist strength are set with − and + on the picture itself. The same hints on the camera’s own screen are under the Screen button.

# Focus

Hold your finger or the mouse button on the part of the picture that must be sharp. The app turns the focus ring by itself and stops where it is sharpest. The picture goes soft for a few seconds — on air too.

What to focus on is chosen in the Focus block or with the Video button: “Point” is a small detail; “Object” is a thing the app outlines by itself; “Face” makes the app find faces and mark them with thin frames; “Zone” is your own rectangle, drawn with the mouse. Change the size with the mouse wheel or “−/+”.

“Hold” keeps the chosen thing in focus from then on. While it is sharp the ring stands still. If the person comes closer or goes away, the app corrects it. It works on any tab: a badge appears at the top, and the “×” on it turns this off. When the head follows somebody (“Head tracking”), the focus stays on them by itself — nothing to press.

The frame: yellow — searching, green — done, turquoise — holding, red — lost or failed.

At the longest zoom the ring cannot keep up with someone walking without a stop; focus returns when they stand. A plain wall or the sky has nothing to focus on. If you turn the ring yourself, the automatics let go at once.

# The Look tab

At the top are the simple sliders: color, brightness, gamma, contrast, sharpness. Below them are the camera’s dynamic range and LUT, and four wheels for fine correction: shadows, midtones, highlights and the whole picture. These are settings of the camera itself, so they are in the recording too. Vibrance is added by the app: it is in the window and on air, but not in the camera’s recording.

The Pocket 4K obeys these commands but does not report its colour correction, so the app shows the last values set from here.

![The Look tab](pics/en/look.png)

*The Look tab*

# The Audio tab

The top of the Audio tab shows the level of the sound that goes on air. Voices should reach yellow (−12 dB) but not red.

“Take from” is the camera’s own sound inside the video signal or a separate input of the computer. The signal may carry several channels: tap the pair that should go on air.

“No camera sound in the signal” means the camera hears the sound but it does not reach the capture card. Most often an HDMI → SDI converter loses it: on a Blackmagic Mini Converter set the tiny switch no. 7 to OFF, on others turn on HDMI audio, or connect the camera straight to an HDMI input.

“Sound controls in the camera” are the levels inside the camera. It obeys the commands but reports nothing back, so you see the last values set from here.

![The Audio tab](pics/en/audio.png)

*The Audio tab*

# Splitter: the picture for other apps

Only one app can use the input of a DeckLink card. The splitter passes the picture and sound on to any number of apps over NDI.

1. Remove the card from the other app.
2. Choose the card here on the Shoot tab and press “Splitter”.
3. In Wirecast add an NDI source — its exact name is shown next to the button. On the right you see how many apps are receiving.

The air picture lasts as long as BMPCC Control runs, whichever tab is open. If someone is receiving, the app asks before quitting.

NDI delays the picture slightly — check that the sound matches. NDI Tools are required. NDI® is a trademark of Vizrt NDI AB.

# The pan-tilt head

The joystick, the sliders next to it or the arrow keys turn the head. “Smooth” starts and stops without jerks; “Max speed” is the limit for the joystick. If the link breaks, the head stops by itself.

A program is a movement the head repeats at one press:

1. Press “Program” and choose an empty number.
2. Aim the head at the first shot — “+ Start here”.
3. Aim at the next one — “+ Point here”, and so on.
4. “▶ Run”: the head goes to the start and passes all points.

Each point has a speed, a travel time and a pause — the pencil ✎ on the right. A program with one point is simply a place: press it and the head returns there.

To delete a program, open it and press “Delete program” at the bottom of the panel. The same in the “Programs” row: hold a number or right-click it. Deleted the wrong one? “Bring back the deleted program” is in the same place until something new is recorded under that number.

The head does not report where it stands. So the app checks itself against the camera picture: turn it on in the Shoot tab and record the points with it. Without the picture the head moves by calculation and may drift by a degree or two after several moves.

![The Control tab: head, camera settings, focus, programs](pics/en/head.png)

*The Control tab: head, camera settings, focus, programs*

![Recording a movement program: points, travel times, pauses](pics/en/program.png)

*Recording a movement program: points, travel times, pauses*

## Head tracking

The head turns by itself after a person or an object.

1. The Shoot tab must show the picture of the camera that stands on this head.
2. Press “Head tracking” — in the corner of the picture or in the head block.
3. Press the person or the object. Faces that were found have frames around them, but you can press the clothes too. You can draw a frame around anything — a lectern, an instrument, a person with their back turned — and the head follows exactly that.

The label by the frame says what the head is doing; it also has “another” (choose somebody else), the settings and “✕”. The ring with a cross is the place where the head keeps the object: drag it and the shot changes. You can correct the shot at any time with the stick, the arrow keys or the controller: after that the head keeps the person where you left them.

The focus goes with the head: the app keeps it on the same person or object when they come closer, step away or the zoom changes. The second line of the label says how the focus is doing: “in focus”, “focusing…”; press it and the app focuses once more. “Holding the focus” means the person turned away or is hidden and there is nothing to check the sharpness on: the ring stands still until they are seen again. Turn the focus yourself and it steps back: leave the person sharp and it keeps them so, focus on something else and it waits until you press. The lens must be one whose focus the camera itself can turn.

If the person disappears, the head stops and waits; when they are back, tracking goes on. The same if the head itself stops answering: the label says “no link to the head”, and as soon as it answers, tracking goes on. After half a minute tracking turns off. To turn it off yourself use the same button, “Stop”, Space or Esc. A head program or a controller preset turns tracking off too.

The head does not repeat small movements: first the person moves away a little, then the head smoothly catches up. The settings — the icon next to “Head tracking” (and ⚙ on the Shoot tab) — act at once:

- Whom to follow — what you press, people only, or an object without looking for faces.
- Place in the frame — where the object is now, in the centre, or where you show.
- Free zone — how far the object may move while the head stands still.
- Manner — calm, normal, quick.
- Directions — all, sideways only, up and down only.
- Turn limits — the head goes no further from the start.
- When it is lost — wait here or go back to the start.
- Focus — hold it on the one the head follows, or leave it alone.

With a long lens people should move more slowly: the shot is narrow and the head has only eight speeds. Only a few tens of centimetres are sharp there too: whoever walks quickly straight towards the camera goes soft for a moment.

Works on a computer, not on a phone or in the web page.

# Zoom and focus: camera or FZ-1

The lens can be turned in two ways.

“Camera” uses the motors of the lens itself: focus if the lens has electronics, zoom only on power zoom lenses.

“FZ-1” is a unit with external motors on the lens rings.

When there is a choice, a switch appears next to focus and zoom; the same is in Device → Lens: zoom and focus. The choice applies everywhere: buttons, wheel, keyboard, PTZ controller. The A/B/C memory, tracking and focus by picture work when the camera drives the focus.

![Device: choosing what turns zoom and focus](pics/en/lens.png)

*Device: choosing what turns zoom and focus*

## The FZ-1 unit

FZ-1 is a unit with two motors that turn the zoom and focus rings. Switch it on and the bridge finds it in a second or two: “FZ-1” and its mode appear under the camera name, and the app says the unit is connected. When the unit goes off, the app says so too.

Settings: Device → FZ-1 unit, or the button with sliders next to the zoom and focus rockers.

Mode is what the unit turns: focus and zoom, focus only or zoom only. Both rings can move at the same time, together with the head.

Speed is how many seconds the ring needs for its full travel with the rocker pushed to the end. Push it less and the ring goes slower, down to a barely visible movement.

Smoothness is how softly a move starts and stops: from instant to 4 seconds. Acceleration is the limit for the motors: if a motor rattles and loses steps, lower it.

Reverse is for a motor that had to be mounted turned around (on a short lens it does not fit otherwise): that motor runs the other way. It is switched separately for zoom and for focus, here, in the web page or in the unit’s menu. The ring does not move when you switch it; if it is moving, it first stops softly. After re-mounting a motor, set the ring limits again.

While the rocker is held, commands go without a break; let go and the ring stops smoothly. The unit itself stores every change: the same numbers are in its menu, in the web page and here, and they stay after power-off.

Units with firmware 1 and 2 do not accept these settings from here — update the firmware (see “Updates”).

![Device: the FZ-1 unit — mode, speed, smoothness, reverse](pics/en/fz.png)

*Device: the FZ-1 unit — mode, speed, smoothness, reverse*

# PTZ controller

A controller (for example Fomako KC608 Pro) sees the app as a PTZ camera: the stick turns the head, zoom and focus drive the lens, presets run the head programs, and the controller’s screen shows the camera picture. The computer and the controller must be on the same network.

To connect, open Device → PTZ controller with step-by-step instructions. In short: turn on “The controller finds this app (ONVIF)”, press SEARCH → ONVIF on the controller, choose “BMPCC Control”; any name and password will do. If it is not found, add it by hand using the addresses from the card.

Works: stick, zoom, focus, AUTO FOCUS (once per press), iris, gain (ISO), shutter, red and blue (white balance), AWB, presets.

Zoom and focus through FZ-1: the controller sends the speed in steps 0–7. You set what each step means in the card, under “Zoom and focus from the controller: step speeds”: slowest, standard and fastest, separately for zoom and focus. Both rings and the head can move at the same time. Commands to a position work once the ring limits are set on the unit.

Preset N is head program N. On the Fomako KC608 Pro: CALL and a number runs it, STORE and a number records where the head stands, CLEAR and a number deletes it. A separate switch lets the controller store and delete. The controller drives only the camera selected on it: if the app does not react, check that this camera is selected.

Not available: Home and the camera menu — the camera and the head cannot do this.

If the head goes the wrong way, reverse the direction in “Other ways and fine settings”. Everything the controller sends is shown in “What the controller sends” and written to a file: Mac — ~/Library/Logs/BMPCC Control/ptz.log, Windows — %LOCALAPPDATA%\BMPCC Control\ptz.log.

![Device: the controller card](pics/en/ptz.png)

*Device: the controller card*

# Recording, slate, presets

The record button controls recording to the card or drive in the camera itself. It does not affect the air picture. The Pocket 4K does not always report recording, so you see the last “start” or “stop” command — from the app, the web page or the bridge screen.

The Slate holds the project name, scene, take and more: the camera adds them to the clip so it is easy to find later. Click a text or a number, type your own and press Enter; an empty text clears the field. After the scene changes, the camera starts the takes from 1.

Camera presets on the Control tab are saved sets of its settings. Empty number: tap to save the current ones. Saved: tap to restore, hold to overwrite or erase.

![The Slate tab](pics/en/slate.png)

*The Slate tab*

# Updates

Everything is updated from here: Device → Updates. Fresh firmware for the bridge and the FZ-1 unit is already inside the app: no internet and no cables are needed. What is out of date is marked yellow — press Update, or Update all when both are.

The bridge is updated over Wi-Fi (about half a minute) and restarts by itself. FZ-1 is updated by radio through the bridge: the file first goes to the bridge, then the bridge passes it to the unit.

The order matters: the bridge first, then FZ-1. The new bridge firmware sees both old and new units, while the old one does not hear a new unit. “Update all” keeps this order.

The bridge key is the password of the bridge’s own Wi-Fi access point (BMPCC-Bridge). It is asked once.

A unit with firmware 1 or 2 has to be flashed over USB the first time; after that, always from here.

Do not switch the power off during an update. If it does go off: the bridge returns to its previous firmware, and FZ-1 waits for a new one — press Update again.

While the camera is recording or the head is moving, the bridge does not accept an update. “From a file…” installs firmware from a file (.bin for the bridge, .fz1 for the unit), “Check online” looks for a newer release.

![Device → Updates: the app, the bridge and the FZ-1 unit](pics/en/upd.png)

*Device → Updates: the app, the bridge and the FZ-1 unit*

# On a phone

The phone has the same tabs at the bottom of the screen. Video there comes from the phone’s camera or a USB capture device over OTG. Head tracking, the splitter, face detection and the picture for the controller work only on a computer.

| ![Shoot in a narrow window](pics/en/phone-shoot.png) | ![Control in a narrow window](pics/en/phone-head.png) |
|:---:|:---:|
| Shoot in a narrow window | Control in a narrow window |

# Keyboard

Click a block — a frame appears around it and the keys act on it. Tab goes to the next block.

Head: arrows, two at once are allowed. Focus: ↑ and ↓ finely, with Shift coarsely. Settings: ↑ and ↓ choose, ← and → change. Recording a head program: Enter is “Point here”.

Space or Esc stops. F — autofocus, W — white balance, I — auto iris.

# If something is wrong

Red dot, “Bridge does not respond” — check that the bridge is powered and on the same Wi-Fi network as the computer.

Yellow dot — turn on the camera and Bluetooth in its menu; the camera should be within a few metres of the bridge. The bridge then connects by itself. If the camera falls silent, the bridge notices and reconnects: no restart is needed (bridge firmware 2.2.15 or newer).

No picture — see “Where the picture comes from”. No sound — see “Sound”.

Black bars at the top and bottom — the camera shoots 4K DCI. On the Shoot tab tap the resolution below the values and choose Ultra HD.

The head does not move — read the line at the bottom of the Control tab: “The head does not answer” — switch it on; “The radio module is not connected” — check the wires against the diagram below.

FZ-1 does not appear — check its power; the unit’s screen should say “BRIDGE OK”. If it says “NO BRIDGE”, update the bridge: new units talk on their own radio channel, which the old bridge firmware does not hear.

Values on the screen differ from the camera — Device → Refresh values.

“Not supported” next to a parameter means the camera does not report it: most often it lacks the function. “Other form” means the same value written differently (for example, angle instead of shutter speed).

![The nRF24L01+ mini radio module and the bridge board](../bridge/pics/wiring.png)

*The nRF24L01+ mini radio module and the bridge board*

The app’s logs, if you need to dig deeper: Mac — `~/Library/Logs/BMPCC Control/`, Windows — `%LOCALAPPDATA%\BMPCC Control\`.

# What has been tested

| What | State |
|---|---|
| Intel Mac, Pocket Cinema Camera 4K, DeckLink, Zifon YT1500Pro head, Fomako KC608 Pro controller | works on real hardware |
| Focus on whoever the head follows (since 2.2.12) | on a model only, not on a live person |
| New in 2.2.13: updating the bridge and the FZ-1 unit from the app, FZ-1 settings, continuous zoom and focus commands, full VISCA support | on a computer only: with a simulated bridge and a model of the unit |
| New in 2.2.19: after a bridge restart the camera and all its values come back by themselves | with the real bridge and camera, 29 Dec 2026 |
| New in 2.2.19: reverse for the FZ-1 motors | on a computer only: with a simulated bridge and a model of the unit |
| New in 2.2.20: the head moves without pauses between commands (bridge firmware) | with the real bridge, head and KC608 controller, 30 Dec 2026 |
| Mac with Apple Silicon | built, never run on such a Mac |
| Windows | built and checked in parts on a Mac; 2.2.x has never been run on Windows |
| Android | earlier versions ran in an emulator; versions from 2.2.12 have only been built |
| Other Blackmagic cameras with Bluetooth | same protocol, setting limits taken from Blackmagic’s manuals; not tried on the cameras |
| The FZ-1 unit | the screen, the radio link and updating over the radio: on a real board, 29 Dec 2026; the motion: on a computer only, the motors are not connected yet |
