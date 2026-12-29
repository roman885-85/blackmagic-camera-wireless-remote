# -*- coding: utf-8 -*-
# Корпус моста · ЄДИНИЙ список деталей: номер і назва — тільки звідси (інструкція, рисунки, файли для друку).
# Нову деталь додавати В КІНЕЦЬ, щоб номери вже надрукованих сторінок не зсунулися.
import os
LANG = os.environ.get("FZ_LANG", "uk"); L_ = 0 if LANG == "uk" else 1
GROUPS = {"p": ("Друковані деталі", "Printed parts"), "f": ("Кріплення", "Fasteners"), "e": ("Електроніка й кабелі", "Electronics and cables"), "o": ("Друковане кріплення — замість сталевого", "Printed fasteners — instead of steel")}
# група, назва (укр., англ.), файл STL або стандарт (укр., англ.), скільки: з поворотом / без повороту
P = [
    ("p", "Корпус", "Body", "B1-bridge-body.stl", "", 1, 1),
    ("p", "Кришка з шийкою", "Lid with neck", "B2-bridge-lid.stl", "", 1, 0),
    ("p", "Шаблон-прокладка", "Template spacer", "B3-cage-template-spacer.stl", "", 1, 1),
    ("p", "Кронштейн на клітку", "Cage bracket", "B4-cage-bracket.stl", "", 1, 0),
    ("p", "Затискач", "Clamp", "B5-clamp-x2.stl", "", 2, 0),
    ("p", "Ручка", "Knob", "B6-knob.stl", "", 1, 0),
    ("p", "Кришка без повороту", "Lid without swivel", "B7-lid-no-swivel.stl", "", 0, 1),
    ("f", "Гвинт M3 × 16 потайний", "M3 × 16 countersunk screw", "DIN 7991 (ISO 10642)", "DIN 7991 (ISO 10642)", 4, 4),
    ("f", "Вставка M3", "M3 insert", "впаювана, довжина до 5 мм", "heat-set, up to 5 mm long", 4, 4),
    ("f", "Гвинт 1/4″", "1/4″ screw", "1/4″-20 × 1/2″, низька напівкругла головка", "1/4″-20 × 1/2″, low button head", 2, 2),
    ("f", "Шайба M6", "M6 washer", "DIN 125, Ø12 × 1,6", "DIN 125, Ø12 × 1.6", 3, 2),
    ("f", "Болт M6 × 45", "M6 × 45 bolt", "DIN 933, шестигранна головка", "DIN 933, hex head", 1, 0),
    ("f", "Гайка M6", "M6 nut", "DIN 934", "DIN 934", 1, 0),
    ("f", "Стяжка 2,5 мм", "Cable tie 2.5 mm", "", "", 1, 1),
    ("e", "Плата моста", "Bridge board", "LCDwiki E32R28T, ESP32-32E, 2,8″", "LCDwiki E32R28T, ESP32-32E, 2.8″", 1, 1),
    ("e", "Радіомодуль nRF24", "nRF24 radio module", "nRF24L01+ mini, 12 × 18 мм", "nRF24L01+ mini, 12 × 18 mm", 1, 1),
    ("e", "Конденсатор", "Capacitor", "10–47 мкФ, від 6,3 В", "10–47 µF, 6.3 V or more", 1, 1),
    ("e", "Штекер із проводами", "Plug with wires", "MX1.25, 4 контакти, «мама» (до P3 і P4)", "MX1.25, 4-pin, female (for P3 and P4)", 2, 2),
    ("e", "Кабель USB-C", "USB-C cable", "живлення 5 В", "5 V power", 1, 1),
    # додано 27.12.2026, випуск 7: помаранчева рамка вікна з літерами — окрема суцільна деталь
    ("p", "Вставка лиця", "Face insert", "B20-face-insert.stl", "", 1, 1),
    # додано 28.12.2026: друковане кріплення кронштейна (cad/abs_fasteners.scad) — на вибір, замість сталевих B10–B13
    ("o", "Гвинт друкований", "Printed screw", "B21-printed-screw-x2.stl", "", 2, 2),
    ("o", "Болт друкований", "Printed bolt", "B22-printed-bolt.stl", "", 1, 0),
    ("o", "Гайка друкована", "Printed nut", "B23-printed-nut.stl", "", 1, 0),
    ("o", "Шайба друкована", "Printed washer", "B24-printed-washer.stl", "", 1, 0),
]
INSTEAD = {"B21": ("B10", "B11"), "B22": ("B12",), "B23": ("B13",), "B24": ("B11",)}                    # друкована деталь → що вона замінює

BED = {"B1": ("екраном на стіл", "screen side down"), "B20": ("рівним боком на стіл, літерами вгору", "flat side down, letters up"), "B2": ("зовнішнім боком на стіл", "outer side down"), "B3": ("як є", "as it is"), "B4": ("спинкою на стіл", "back down"), "B5": ("плоским боком на стіл", "flat side down"), "B6": ("дном на стіл", "bottom down"), "B7": ("зовнішнім боком на стіл", "outer side down"),
       "B21": ("зрізаним боком на стіл", "cut side down"), "B22": ("зрізаним боком на стіл", "cut side down"), "B23": ("торцем на стіл", "end face down"), "B24": ("плазом", "flat")}        # як друкувати; без підтримок


class Item:
    def __init__(s, i, g, uk, en, a, b, sw, fx):
        s.n, s.g, s.uk, s.en, s.swivel, s.fixed = "B%d" % i, g, uk, en, sw, fx; s.name = (uk, en)[L_]
        s.a, s.b = a, b; s.stl = a if g in "po" else ""; s.std = "" if g in "po" else (a, b)[L_]


I = {"B%d" % (i + 1): Item(i + 1, *r) for i, r in enumerate(P)}
N = {k: (v.n, v.uk, v.en) for k, v in I.items()}
name = lambda k: I[k].name
if __name__ == "__main__":
    for v in I.values(): print("%-4s %-26s %-28s %d / %d  %s" % (v.n, v.uk, v.en, v.swivel, v.fixed, v.stl or v.std))
