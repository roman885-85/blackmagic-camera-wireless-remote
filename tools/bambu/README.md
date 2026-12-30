# Файли для Bambu Lab · Files for Bambu Lab

![Усі деталі FZ-1 на 11 столах. All FZ-1 parts on 11 plates](../../docs/bambu/pics/uk/all-FZ-1.jpg)

## Українською

Скрипти, які складають проєкти Bambu Studio (`.3mf`) з готових STL приводу FZ-1 і корпуса моста. Готові файли: X1 Carbon, схожі на нього й серія A — у теці [`Bambu-Lab-3mf/`](../../Bambu-Lab-3mf), архівами — у [випуску з файлами для друку](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/print-2026-12-28), серія H — у [випуску FZ-1](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/fz1-2026-12-30-v8.2). Який узяти і як друкувати — [«Друк на Bambu Lab»](../../docs/bambu/bambu.uk.md).

Для кожного принтера — шість файлів на одну котушку, AMS не потрібна: усі деталі FZ-1, усі деталі корпуса моста, друковане кріплення до них, кільця під інші діаметри, пробні деталі та старий варіант планки. Кожен стіл — одного кольору: спершу чорні, потім помаранчеві, колір — на початку назви стола. Помаранчеві літери й лінії — окремі деталі, які вставляють у чорні. Пластик — PETG; для X1 Carbon є ще набори під ABS, ASA і PLA (папки `X1C/ABS`, `X1C/ASA`, `X1C/PLA`). Налаштування ABS для X1 Carbon перевірено друком 26.12.2026. Самі файли нарізано й перевірено в Bambu Studio 2.9.2, на принтері їх ще не друкували.

| Файл | Що робить |
|---|---|
| `plan.py` | які деталі на якому столі, кольори, стінки, шари, заповнення; `PLASTIC` — усадка й кайма для кожного пластику |
| `presets.py` | 16 принтерів і їхні налаштування — з установленої Bambu Studio |
| `own/X1C-ABS.json` | профіль ABS для X1 Carbon, перевірений друком |
| `make.py` | складає `.3mf` |
| `check.py`, `air.cpp` | Bambu Studio нарізає кожен стіл; скрипт читає її G-код: один колір на стіл, без пауз, межі, попередження, чи є опора під кожною лінією; а ще — назви столів і деталей |
| `times.py`, `times.json` | час і грами кожного стола — для інструкції |
| `pics.py`, `thumbs.py`, `pics/` | зображення столів (Blender) |
| `pack.py`, `readme.txt` | архіви для завантаження |

```
cd tools/bambu
python3 -B make.py out                    # усі принтери; один: make.py out P1S
python3 -B make.py out P1S --plastic ABS  # під інший пластик: ABS, ASA, PLA
python3 -B check.py out/P1S work          # нарізати й перевірити
```

Потрібні macOS і Bambu Studio 2.9.2 у `/Applications` або за шляхом у `BAMBU_STUDIO`. Новий принтер — рядок у `PRINTERS` файла `presets.py`. Номери й назви деталей беруться з [`parts.py` FZ-1](../../focus-zoom-module/docs/sborka/parts.py) і [`parts.py` корпуса](../../bridge-case/parts.py).

## English

Scripts that build Bambu Studio projects (`.3mf`) from the ready STL files of the FZ-1 drive and the bridge case. Ready files: the X1 Carbon, printers like it and the A series are in [`Bambu-Lab-3mf/`](../../Bambu-Lab-3mf/README.en.md) and, as archives, in the [print files release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/print-2026-12-28), the H series is in the [FZ-1 release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/fz1-2026-12-30-v8.2). Which one to take and how to print: [“Printing on Bambu Lab”](../../docs/bambu/bambu.en.md).

There are six one-spool files for each printer, no AMS needed: all FZ-1 parts, all parts of the bridge case, the printed fasteners for them, rings for other diameters, the test pieces and the old version of the rail. Every plate is one colour: black plates first, then orange, with the colour at the start of the plate name. The orange letters and lines are separate parts that go into the black ones. The plastic is PETG; for the X1 Carbon there are also sets for ABS, ASA and PLA (folders `X1C/ABS`, `X1C/ASA`, `X1C/PLA`). The ABS settings for the X1 Carbon were proven by printing on 26 Dec 2026. The files themselves have been sliced and checked in Bambu Studio 2.9.2 but not printed yet.

| File | What it does |
|---|---|
| `plan.py` | which parts go on which plate, colours, walls, layers, infill; `PLASTIC` holds the shrinkage and the brim for each plastic |
| `presets.py` | 16 printers and their settings, taken from the installed Bambu Studio |
| `own/X1C-ABS.json` | the ABS profile for the X1 Carbon, proven by printing |
| `make.py` | builds the `.3mf` files |
| `check.py`, `air.cpp` | Bambu Studio slices every plate; the script reads its G-code: one colour per plate, no pauses, limits, warnings, whether every line has something to rest on; it also checks the names of plates and parts |
| `times.py`, `times.json` | time and grams of every plate, for the guide |
| `pics.py`, `thumbs.py`, `pics/` | pictures of the plates (Blender) |
| `pack.py`, `readme.txt` | the archives for download |

The commands are above. You need macOS and Bambu Studio 2.9.2 in `/Applications` or at the path in `BAMBU_STUDIO`. A new printer is one line in `PRINTERS` in `presets.py`. Part numbers and names come from the two `parts.py` files.
