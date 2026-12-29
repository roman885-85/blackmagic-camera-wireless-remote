# Кейс для зберігання · Storage case

<img src="pics/keis.jpg" width="60%" alt="Кейс зібрано, ручку піднято. The case assembled, handle up">

## Українською

Друкований кейс для всього комплекту: FZ-1 з моторами, кільцями й кабелями та міст BMPCC. Три лотки стають один на одний, кожен стик тримає помаранчева засувка, зверху — кришка з ручкою. 162 × 163 × 211 мм, з піднятою ручкою 261 мм; порожній — близько 0,6 кг з ABS або 0,7 кг із PETG.

> **Кейс ще не друкували:** його перевірено лише на комп'ютерній моделі. Друкуйте його останнім, коли деталі FZ-1 і корпус моста вже приміряно на камері: зміниться деталь — зміниться і її гніздо.

Що де лежить, як скласти, відкрити й закрити — [інструкція 11](../docs/keis/keis.uk.md). Готові файли для принтерів Bambu Lab, `Keis_usi-detali`, — у [`Bambu-Lab-3mf/`](../Bambu-Lab-3mf).

![Лотки зверху вниз: 3, 2, 1](pics/uk/all.jpg)

| Файл у `cad/stl` | Деталь | Скільки |
|---|---|---|
| `K1-motor-tray.stl` | K1 Лоток моторів — чорний | 1 |
| `K2-box-bridge-tray.stl` | K2 Лоток блока й моста — чорний | 1 |
| `K3-ring-tray.stl` | K3 Лоток кілець — чорний | 1 |
| `K4-case-lid.stl` | K4 Кришка кейса — чорна, написом угору | 1 |
| `K5-latch-x3.stl` | K5 Засувка — помаранчева | 3 |
| `K6-carry-handle.stl` | K6 Ручка кейса — помаранчева | 1 |
| `K7-handle-pin-x2.stl` | K7 Вісь ручки — помаранчева | 2 |

Сопло 0,4 мм, шар 0,2 мм, без підтримок і без гвинтів. Спершу K5, K6, K7 і K1: на них видно, чи клацає засувка й чи ходить ручка. Возитимете кейс у спеку — друкуйте з ABS.

Гнізда можна змінити під свої речі: `cad/storage_case.scad`, розміри лотків — на початку файла; `cad/build.sh` — усі STL. Номери й назви деталей — лише в `parts.py`. Знімки — `render/`.

## English

A printed case for the whole kit: FZ-1 with its motors, rings and cables, and the BMPCC bridge. Three trays stack on one another, an orange latch holds every joint, and a lid with a handle goes on top. 162 × 163 × 211 mm, 261 mm with the handle up; empty it weighs about 0.6 kg in ABS or 0.7 kg in PETG.

> **The case has not been printed yet:** it has been checked only on a computer model. Print it last, when the FZ-1 parts and the bridge case have been tried on the camera: if a part changes, so does its place in the tray.

What goes where, how to assemble, open and close it: [guide 11](../docs/keis/keis.en.md). Ready files for Bambu Lab printers, `Keis_usi-detali`, are in [`Bambu-Lab-3mf/`](../Bambu-Lab-3mf/README.en.md).

| File in `cad/stl` | Part | Quantity |
|---|---|---|
| `K1-motor-tray.stl` | K1 Motor tray, black | 1 |
| `K2-box-bridge-tray.stl` | K2 Control box and bridge tray, black | 1 |
| `K3-ring-tray.stl` | K3 Ring tray, black | 1 |
| `K4-case-lid.stl` | K4 Case lid, black, lettering up | 1 |
| `K5-latch-x3.stl` | K5 Latch, orange | 3 |
| `K6-carry-handle.stl` | K6 Carry handle, orange | 1 |
| `K7-handle-pin-x2.stl` | K7 Handle pin, orange | 2 |

0.4 mm nozzle, 0.2 mm layers, no supports, no screws. Print K5, K6, K7 and K1 first: they show whether the latch clicks and the handle moves. For summer heat in a car, print it from ABS.

You can change the places for your own things: `cad/storage_case.scad`, the tray dimensions are at the top; `cad/build.sh` makes all the STL files. Part numbers and names are only in `parts.py`. The pictures are made in `render/`.
