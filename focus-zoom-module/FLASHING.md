# FZ-1 and the bridge — flashing

**English** · [Українська](%D0%9F%D0%A0%D0%9E%D0%A8%D0%98%D0%92%D0%90%D0%9D%D0%9D%D0%AF.md)

How to write firmware into the FZ-1 control box and into the BMPCC bridge. A wizard does it all: one page that opens in a browser on Windows, Mac and Linux. No internet and nothing to install: the firmware is already inside.

⚠ The wizard was checked on a computer, with simulators of both boards. It has not been run on the real box and the real bridge yet. It sends the Nano the same commands that wrote firmware 1 on 8 Dec 2026.

## What you need

- A computer with Windows, macOS or Linux and **Google Chrome** or **Microsoft Edge**. Safari and Firefox cannot work with USB: they can only flash the bridge over Wi-Fi.
- The file **`flashing-wizard.html`** from the releases page of the project on GitHub. The firmware is already in it.
- For the box: a USB-C cable that carries data, not a charge-only one. The 9–12 V supply and the motors are not needed.
- For the bridge: the same Wi-Fi network the bridge works in. A USB cable only for a new board or if the bridge does not start.

## The firmware files

| Device | Board | File | What it is |
|---|---|---|---|
| FZ-1 control box | Nano (20) (LGT8F328P) | `FZ1-fw2-2026-12-25.hex` | firmware 2: menu in Ukrainian and English |
| FZ-1 control box | Nano (20) (LGT8F328P) | `FZ1-fw1-2026-12-08.hex` | firmware 1: menu in Russian |
| BMPCC bridge | ESP32-32E | `bmpcc-bridge-2.2.12.bin` | the latest; access point password `bmpcc-bridge` |

Firmware 1 has been written into a real Nano. Firmware 2 and this build of the bridge firmware were only checked on a computer.

## Opening the wizard

1. Double-click the wizard file. If it opens in a browser other than Chrome or Edge, right-click it → “Open with” → Chrome or Edge.
2. Choose the language, Ukrainian or English, at the top of the page.
3. Nothing is written until **“Write”** is pressed.

![The first page of the wizard](docs/instruktsii/pics-en/wiz-start.png)

## Flashing the FZ-1 box

![The USB-C socket is on the left end of the box](docs/sborka/snimki/box-end-left.jpg)

1. If the BMPCC bridge is plugged into this computer by cable, unplug it: it has the same USB chip. Close the Arduino IDE.
2. Connect the box with the USB-C cable.
3. In the wizard: **“FZ-1 box”** → “Write firmware 2” → “Next” → **“Choose the port”**.
4. The browser shows a window with a list of ports. Choose the row that says **USB Serial** or **CH340** and press “Connect”.
5. The wizard asks the board what it is. If it is not a Nano, the wizard stops and writes nothing.
6. Press **“Write”**. Writing and verifying take about half a minute; do not unplug the cable or close the page.
7. The wizard reads the answer of the box and shows the firmware number, the radio module and the screen.

![Step 3. Choose the port](docs/instruktsii/pics-en/wiz-port.png) ![Step 7. Done](docs/instruktsii/pics-en/wiz-done.png)

If the Nano is still on its own, without the board, the radio module and the screen are “not found”: that is expected.

## After flashing

- When the box is switched on, the screen shows “FIRMWARE 2”; menu → “INFO” shows the same number.
- Screen language: menu → **МОВА / LANGUAGE**, УКР or ENG.
- The settings, the limits and the ring positions are kept.
- Has the box never been switched on? Next is the first switch-on: instruction 1, sheet 44.

**Going back to firmware 1** (menu in Russian): the same steps, in step 3 choose “Go back to firmware 1”. **Just looking** which firmware the box holds: “Only see what the box holds”; nothing is written.

## Flashing the BMPCC bridge

A new board needs a USB cable. After that, new firmware is written over Wi-Fi.

⚠ Only when nothing is on air or recording: for about a minute there is no control of the camera and the head. While the camera is recording the wizard does not flash the bridge.

**Over Wi-Fi, the usual way**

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
| “Written, but the box did not answer” | Look at the screen of the box. If it does not work, go back to firmware 1 |
| “No ESP32 board answers” | Hold BOOT on the bridge board, press “Try again” and keep holding until an answer appears |
| “The bridge does not answer” | Check the address and the network. A Mac may ask whether the browser may look for devices in the network: allow it |
| “The bridge did not accept the password” | The firmware in the bridge has another password of the Wi-Fi access point: flash it by USB cable |

There is a “Log” at the bottom of the page: every step is written there and it can be copied.

## Without a browser


For the box on any system, with a command (avrdude comes with the Arduino IDE; `COM5` is your port; if it fails, the same at 115200):

```
avrdude -C avrdude.conf -p m328p -c arduino -P COM5 -b 57600 -D -U flash:w:FZ1-fw2-2026-12-25.hex:i
```


