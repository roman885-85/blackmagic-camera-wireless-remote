# FZ-1 and the bridge — flashing

**English** · [Українська](%D0%9F%D0%A0%D0%9E%D0%A8%D0%98%D0%92%D0%90%D0%9D%D0%9D%D0%AF.md)

The bridge and the FZ-1 control box are updated from the BMPCC Control app without cables: the bridge over Wi-Fi, the box over the radio through the bridge. A USB cable and the flashing wizard are needed only to write the box for the first time, for a new bridge board and for recovery.

| Device | The first time | After that |
|---|---|---|
| BMPCC bridge | an existing bridge: from the app over Wi-Fi; a new board: by USB cable, with the wizard | from the app or the bridge’s web page, over Wi-Fi |
| FZ-1 control box | by USB cable, with the wizard (firmware 3) | from the app or the bridge’s web page, over the radio |
| BMPCC Control app | install the new release | “Updates” tells that there is a newer one and opens the download page |

## Updating from the app

1. Switch on the bridge and the FZ-1 box. The box runs from 9–12 V or from USB, close to the bridge. The camera is not recording, the head stands still.
2. BMPCC Control → **“Device”** → **“Updates”**. The card shows which version the bridge and the box have and which one the app carries.
3. The first time the app asks for the **bridge key**: the password of the bridge’s own Wi-Fi access point (BMPCC-Bridge). It remembers it afterwards.
4. **“Update all”**: the bridge first, then the box; or “Update” next to one device. Do not switch off the power.
5. The bridge restarts and checks the new firmware for up to 20 seconds; if it does not work, the bridge returns to the previous one by itself. Sending to the box takes from a few seconds to a minute; the box shows “DO NOT POWER OFF”, a bar, then “DONE”.

⚠ **The order matters: the bridge first, then the box.** A box with firmware 3 talks on its own radio channel (82), and a bridge with firmware older than 2.2.13 does not see it.

- The power went off during the transfer? No harm done: when switched on, the box waits for the bridge (“WAITING FOR BRIDGE”) and takes the firmware again.
- **From a file:** “From a file…”, the firmware of the bridge (`.bin`) or of the box (`.fz1`); the app works out by itself which one it is. The bridge’s web page has the same: “System” → “Updates”.
- “Check online” looks for newer versions in the project’s GitHub repository. While the repository is private the app says so; updating from a file and from the firmware built into the app works without the internet.

## The flashing wizard

The wizard is one page that opens in a browser on Windows, Mac and Linux. No internet and nothing to install: the firmware is already inside.

⚠ The wizard was checked on a computer, with simulators of both boards. It has not been run on the real box and the real bridge yet. It sends the Nano the same commands that wrote firmware 1 (8 Dec 2026) and 3.1.0 (29 Dec 2026) into real boards.

### What you need

- A computer with Windows, macOS or Linux and **Google Chrome** or **Microsoft Edge**. Safari and Firefox cannot work with USB: they can only flash the bridge over Wi-Fi.
- The file **`flashing-wizard.html`** from the releases page of the project on GitHub. The firmware is already in it.
- For the box: a USB-C cable that carries data, not a charge-only one. The 9–12 V supply and the motors are not needed.
- For the bridge: the same Wi-Fi network the bridge works in. A USB cable only for a new board or if the bridge does not start.

### The firmware files

| Device | Board | File | What it is |
|---|---|---|---|
| FZ-1 control box | Nano (20) (LGT8F328P) | `FZ1-fw3.1.2-2026-12-29.hex` | firmware 3.1.2 for writing over USB: menu in Ukrainian and English, motor reverse, then updates over the radio |
| FZ-1 control box | Nano (20) (LGT8F328P) | `FZ1-fw3.1.2-2026-12-29.fz1` | the same firmware 3.1.2 for updating over the radio, “From a file…” |
| FZ-1 control box | Nano (20) (LGT8F328P) | `FZ1-fw2-2026-12-25.hex` | firmware 2, the previous one |
| FZ-1 control box | Nano (20) (LGT8F328P) | `FZ1-fw1-2026-12-08.hex` | firmware 1: menu in Russian |
| BMPCC bridge | ESP32-32E | `bmpcc-bridge-2.2.20.bin` | the latest; access point password `bmpcc-bridge` |

Firmware 1 and 3.1.2 have run in a real Nano, firmware 2 was only checked on a computer. Bridge 2.2.20 runs in a real board, but with its own password: this very file, with the common password, has not been run on a board yet.

### Opening the wizard

1. Double-click the wizard file. If it opens in a browser other than Chrome or Edge, right-click it → “Open with” → Chrome or Edge.
2. Choose the language, Ukrainian or English, at the top of the page.
3. Nothing is written until **“Write”** is pressed.

![The first page of the wizard](docs/instruktsii/pics-en/wiz-start.png)

## Flashing the FZ-1 box by USB cable

![The USB-C socket is on the left end of the box](docs/sborka/snimki/box-end-left.jpg)

1. If the BMPCC bridge is plugged into this computer by cable, unplug it: it has the same USB chip. Close the Arduino IDE.
2. Connect the box with the USB-C cable.
3. In the wizard: **“FZ-1 box”** → “Write firmware 3” → “Next” → **“Choose the port”**.
4. The browser shows a window with a list of ports. Choose the row that says **USB Serial** or **CH340** and press “Connect”.
5. The wizard asks the board what it is. If it is not a Nano, the wizard stops and writes nothing.
6. Press **“Write”**. Writing and verifying take about half a minute; do not unplug the cable or close the page.
7. The wizard reads the answer of the box and shows the firmware number, the radio module and the screen.

![Step 3. Choose the port](docs/instruktsii/pics-en/wiz-port.png) ![Step 7. Done](docs/instruktsii/pics-en/wiz-done.png)

If the Nano is still on its own, without the board, the radio module and the screen are “not found”: that is expected.

## After flashing

- When the box is switched on, it shows a splash screen with a gear ring and “V3.1.2”; menu → “INFO” shows the same version.
- At the bottom of the splash screen the box says what it has found: motors, radio, bridge. “BRIDGE OK” means there is a link; “RADIO OK” without the bridge means that the bridge is off or its firmware is older than 2.2.13.
- Later updates come from the app, the cable is no longer needed.
- Screen language: menu → **МОВА / LANGUAGE**, УКР or ENG.
- The settings, the limits and the ring positions are kept.
- Has the box never been switched on? Next is the first switch-on: instruction 1, sheet 44.

**Going back to a previous firmware**: the same steps, choose it in step 3. Firmware 1 and 2 work on the head’s channel, bridge 2.2.13 finds them by itself. **Just looking** which firmware the box holds: “Only see what the box holds”; nothing is written.

## Flashing the BMPCC bridge

A new board needs a USB cable. After that the bridge is updated from the app over Wi-Fi, see above.

⚠ Only when nothing is on air or recording: for about a minute there is no control of the camera and the head. While the camera is recording the wizard does not flash the bridge.

**With the wizard over Wi-Fi**

1. The computer must be in the same network as the bridge.
2. **“BMPCC bridge”** → “Over Wi-Fi”, choose the firmware, “Next”.
3. Type the address of the bridge, it is at the top right of its screen, and the password of its access point, then press **“Check the link”**. In the ready firmware the password is `bmpcc-bridge`; set your own in `src/config.h` before building.
4. **“Write”**, then wait for “Done: the bridge is back”. The bridge screen shows all the time how much is written.

**By USB cable, for a new board or if the bridge does not start**

1. Unplug the FZ-1 box from the computer, connect the bridge with a USB cable that carries data.
2. **“BMPCC bridge”** → “By USB cable”, choose the firmware, “Next” → “Choose the port”, as for the box.
3. The wizard shows which board is connected. What the board holds now will be erased.
4. **“Write”**, 2–3 minutes.

The camera pairing, the Wi-Fi networks, the calibration and the head programs are kept. A new board asks for the first setup after flashing: instruction 6, “BMPCC bridge”, section 3.

## The port is not in the list

- Take another USB cable: many only charge. Try another socket of the computer.
- **Windows.** Wait a minute: the system installs the CH340 driver itself. If it does not, take the file CH341SER from the site of the chip maker, wch-ic.com, and connect the board again.
- **Mac.** No driver is needed.
- **Linux.** Give yourself access to the port, then log out and in again:

```
sudo usermod -aG dialout $USER
```

On Ubuntu the program brltty may take the port: `sudo apt remove brltty`.

## If it does not work

| What you see | What to do |
|---|---|
| “This browser cannot use USB” | Open the same file in Chrome or Edge |
| “The port is busy” | Close the Arduino IDE and the other tabs with this wizard |
| “The board does not answer” | Press RESET on the Nano and at once “Try again”; check that the port of the box is chosen |
| “The verification failed”, “The link to the board was lost” | Write again: writing can be repeated as often as you like |
| “Written, but the box did not answer” | Look at the screen of the box. If it does not work, go back to the previous firmware |
| “No ESP32 board answers” | Hold BOOT on the bridge board, press “Try again” and keep holding until an answer appears |
| “The bridge does not answer” | Check the address and the network. A Mac may ask whether the browser may look for devices in the network: allow it |
| “The bridge did not accept the password”, “The bridge key is wrong” | The bridge has another password of its Wi-Fi access point: type that one or flash the bridge by USB cable |
| The box shows “WAITING FOR BRIDGE”, the update does not go on | Switch on the bridge and bring it closer to the box. The bridge must have firmware 2.2.13 or newer |
| The box shows “UPDATE FROM THE APP” | The box has no working program: “Device” → “Updates” → “Update” |
| The box shows “NO RADIO - USE USB” | The box does not see its radio module: check the module (23) or flash the box by USB cable |
| After an update of the box the bridge does not see it | The bridge still has the old firmware: update the bridge |

There is a “Log” at the bottom of the page: every step is written there and it can be copied.

## Without a browser


For the box on any system, with a command (avrdude comes with the Arduino IDE; `COM5` is your port; if it fails, the same at 115200):

```
avrdude -C avrdude.conf -p m328p -c arduino -P COM5 -b 57600 -D -U flash:w:FZ1-fw3.1.2-2026-12-29.hex:i
```


