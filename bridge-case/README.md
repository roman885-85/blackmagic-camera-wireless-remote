# Корпус моста · Bridge case

![Міст у корпусі на клітці камери. The bridge in its case on the camera cage](pics/uk/bridge-swivel-operator.jpg)

## Українською

Друкований корпус для плати моста й радіомодуля nRF24. Кріпиться двома гвинтами 1/4″ до правої стійки клітки Tilta TA-T01-B, з боку рукоятки. Екран повертається до оператора, праворуч або в будь-яке положення між ними і нахиляється до 40° в обидва боки. Якщо поворот не потрібен, є простіша кришка.

> **На клітці корпус ще не приміряли:** його перевірено лише на комп'ютерній моделі. Отвори клітки взято з фотографій, похибка до 0,5 мм. Тому першою друкується деталь B3: її прикладають до клітки.

Друк, складання, під'єднання nRF24 і кріплення — [інструкція моста](../docs/bridge/bridge.uk.md), розділи 8 і 9.

| Файл у `cad/stl` | Деталь | Скільки |
|---|---|---|
| `B1-bridge-body.stl` | B1 Корпус — чорний | 1 |
| `B2-bridge-lid.stl` | B2 Кришка з шийкою | 1 |
| `B3-cage-template-spacer.stl` | B3 Шаблон-прокладка — друкувати першою | 1 |
| `B4-cage-bracket.stl` | B4 Кронштейн на клітку | 1 |
| `B5-clamp-x2.stl` | B5 Затискач | 2 |
| `B6-knob.stl` | B6 Ручка | 1 |
| `B7-lid-no-swivel.stl` | B7 Кришка без повороту — замість B2, B4, B5 і B6 | 1 |
| `B20-face-insert.stl` | B20 Вставка лиця — помаранчева, вставляють у B1 зсередини | 1 |
| `B21-printed-screw-x2.stl` | B21 Гвинт друкований — замість гвинтів 1/4″ B10 | 2 |
| `B22-printed-bolt.stl` | B22 Болт друкований — замість болта M6 B12 | 1 |
| `B23-printed-nut.stl` | B23 Гайка друкована — замість гайки M6 B13 | 1 |
| `B24-printed-washer.stl` | B24 Шайба друкована — замість шайби M6 B11 | 1 |

PETG, сопло 0,4 мм, шар 0,2 мм (B20 — 0,16 мм, 100 %), без підтримок. Кожна деталь — одного кольору. B21–B24 потрібні, лише якщо немає сталевого кріплення; друкувати їх з ABS: шар 0,12 мм, 5 стінок, 100 %, кайма 5 мм. Файли для принтерів Bambu Lab — у теці [`Bambu-Lab-3mf/`](../Bambu-Lab-3mf) і [випуску з файлами для друку](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/print-2026-12-28), як їх друкувати — [«Друк на Bambu Lab»](../docs/bambu/bambu.uk.md).

Три 3D-моделі, які можна крутити, — міст на клітці, корпус рознесено, плата з радіомодулем — у `bridge-case-3d.zip` у [випуску моста](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/bridge-v2.2.20).

![Міст і привід FZ-1 на одній камері, вигляд від оператора](pics/uk/bridge-with-fz1-operator.jpg)

![Деталі корпуса](pics/uk/bridge-case-parts.jpg)

![Радіомодуль nRF24: куди який провід](pics/uk/bridge-nrf-wiring.jpg)

### Змінити й зібрати наново

- `parts.py` — єдиний список деталей: номери й назви беруться лише звідси.
- `cad/bridge_case.scad` — модель, розміри вгорі файла; `cad/abs_fasteners.scad` — друковане кріплення B21–B24, гвинт 1/4″ — у `cad/abs_screw.scad`. `cad/build.sh` — усі STL, `cad/build.sh check` — 107 перевірок перетинів, з поворотом і нахилом.
- `render/fit.py` — зазори до камери, клітки, ручки й FZ-1 на всіх кутах. Найближче клітка: 12 мм; до FZ-1 — понад 25 мм.
- `render/` — знімки. Потрібні Blender 4.5 LTS, clang++ і Google Chrome. Спершу зберіть камеру, клітку й програму контурів у [`focus-zoom-module/cad/render`](../focus-zoom-module/cad/render/ЧИТАЙ.md). Потім:

```
cd bridge-case
cad/build.sh                                             # STL і сітки друкованих деталей
render/build.sh                                          # точна модель плати, модуля, штекерів, болта
render/shoot.sh "$PWD/render/out" 2 6 bridge-case-open   # знімок: тека, процесів, потоків, назви (вони — у render/scenes.py)
```

Підписи на рисунки ставить `render/labels.py`, 3D-моделі для перегляду (USDZ) робить `render/usd.sh`.

## English

A printed case for the bridge board and the nRF24 radio module. Two 1/4″ screws hold it on the right-hand bar of the Tilta TA-T01-B cage, on the grip side. The screen can face the operator, face right or stay anywhere in between, and it tilts up to 40° both ways. If you do not need the swivel, there is a simpler lid.

> **The case has not been tried on the cage yet:** it has been checked on a computer model only. The cage holes come from photographs, with an error of up to 0.5 mm. So part B3 is printed first and held against the cage.

Printing, assembly, nRF24 wiring and mounting: [bridge guide](../docs/bridge/bridge.en.md), sections 8 and 9.

| File in `cad/stl` | Part | Quantity |
|---|---|---|
| `B1-bridge-body.stl` | B1 Body, black | 1 |
| `B2-bridge-lid.stl` | B2 Lid with neck | 1 |
| `B3-cage-template-spacer.stl` | B3 Template spacer, print it first | 1 |
| `B4-cage-bracket.stl` | B4 Cage bracket | 1 |
| `B5-clamp-x2.stl` | B5 Clamp | 2 |
| `B6-knob.stl` | B6 Knob | 1 |
| `B7-lid-no-swivel.stl` | B7 Lid without swivel, instead of B2, B4, B5 and B6 | 1 |
| `B20-face-insert.stl` | B20 Face insert, orange, goes into B1 from the inside | 1 |
| `B21-printed-screw-x2.stl` | B21 Printed screw, instead of the 1/4″ screws B10 | 2 |
| `B22-printed-bolt.stl` | B22 Printed bolt, instead of the M6 bolt B12 | 1 |
| `B23-printed-nut.stl` | B23 Printed nut, instead of the M6 nut B13 | 1 |
| `B24-printed-washer.stl` | B24 Printed washer, instead of the M6 washer B11 | 1 |

PETG, 0.4 mm nozzle, 0.2 mm layers (B20: 0.16 mm, 100 %), no supports. Every part is one colour. B21–B24 are only needed if you have no steel fasteners; print them from ABS: 0.12 mm layers, 5 walls, 100 %, a 5 mm brim. Files for Bambu Lab printers are in [`Bambu-Lab-3mf/`](../Bambu-Lab-3mf/README.en.md) and the [print files release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/print-2026-12-28); how to print them: [“Printing on Bambu Lab”](../docs/bambu/bambu.en.md).

Three 3D models you can turn around (the bridge on the cage, the case taken apart, the board with the radio module) are in `bridge-case-3d.zip` in the [bridge release](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases/tag/bridge-v2.2.20).

![The bridge and the FZ-1 drive on one camera, operator's view](pics/uk/bridge-with-fz1-operator.jpg)

![Parts of the case](pics/en/bridge-case-parts.jpg)

![nRF24 radio module: which wire goes where](pics/en/bridge-nrf-wiring.jpg)

### Changing and rebuilding

- `parts.py` is the only list of parts: numbers and names come from here.
- `cad/bridge_case.scad` is the model, with the sizes at the top of the file; `cad/abs_fasteners.scad` holds the printed fasteners B21–B24, with the 1/4″ screw in `cad/abs_screw.scad`. `cad/build.sh` makes all the STL files, `cad/build.sh check` runs 107 collision checks, turning and tilting the case.
- `render/fit.py` measures the clearance to the camera, cage, handle and FZ-1 at all angles. The cage is the closest at 12 mm; FZ-1 is more than 25 mm away.
- `render/` makes the pictures. You need Blender 4.5 LTS, clang++ and Google Chrome. First build the camera, the cage and the outline program in [`focus-zoom-module/cad/render`](../focus-zoom-module/cad/render/README.md), then run the commands shown above in the Ukrainian part.
- `render/labels.py` puts the labels on the pictures, `render/usd.sh` makes the 3D models for viewing (USDZ).
