# BMPCC Control — user guide

An app for Mac, Windows and Android: live video from the camera, its settings, focus, the pan-tilt head, sound and the slate in one window. It drives the camera through the bridge, so set the bridge up first: {B}.

![The Shoot tab: the camera picture with the blocks on top](shoot =150)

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

%help start

![Help: the “?” button at the top right; it holds the same texts as this guide](help =84)

# What the signs mean

%signs

# The Shoot tab

%help shoot

## Where the picture comes from

%help video

![The Video button on the Shoot tab: source, splitter, noise reduction, focus and tracking](video =104)

## Colour and noise

%help color

## Hints for the operator

%help tools

# Focus

%help focus

# The Look tab

At the top are the simple sliders: color, brightness, gamma, contrast, sharpness. Below them are the camera’s dynamic range and LUT, and four wheels for fine correction: shadows, midtones, highlights and the whole picture. These are settings of the camera itself, so they are in the recording too. Vibrance is added by the app: it is in the window and on air, but not in the camera’s recording.

The Pocket 4K obeys these commands but does not report its colour correction, so the app shows the last values set from here.

![The Look tab](look =100)

# The Audio tab

%help sound

![The Audio tab](audio =112)

# Splitter: the picture for other apps

%help split

# The pan-tilt head

%help head

![The Control tab: head, camera settings, focus, programs](head =116)

![Recording a movement program: points, travel times, pauses](program =116)

## Head tracking

%help follow

# Zoom and focus: camera or FZ-1

%help lens

![Device: choosing what turns zoom and focus](lens =96)

## The FZ-1 unit

%help fz

![Device: the FZ-1 unit — mode, speed, smoothness, reverse](fz =96)

# PTZ controller

%help ptz

![Device: the controller card](ptz =96)

# Recording, slate, presets

%help rec

![The Slate tab](slate =104)

# Updates

%help upd

![Device → Updates: the app, the bridge and the FZ-1 unit](upd =96)

# On a phone

The phone has the same tabs at the bottom of the screen. Video there comes from the phone’s camera or a USB capture device over OTG. Head tracking, the splitter, face detection and the picture for the controller work only on a computer.

![Shoot in a narrow window](phone-shoot =52) ![Control in a narrow window](phone-head =52)

# Keyboard

%help keys

# If something is wrong

%help fix

![The nRF24L01+ mini radio module and the bridge board](wiring =150)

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
