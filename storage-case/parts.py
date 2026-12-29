# -*- coding: utf-8 -*-
# Кейс для зберігання · ЄДИНИЙ список деталей: номер і назва — тільки звідси (інструкція, рисунки, файли для друку).
# Нову деталь додавати В КІНЕЦЬ, щоб номери вже надрукованих сторінок не зсунулися.
import os
LANG = os.environ.get("FZ_LANG", "uk"); L_ = 0 if LANG == "uk" else 1
# назва (укр., англ.), файл STL, скільки, колір
P = [
    ("Лоток моторів", "Motor tray", "K1-motor-tray.stl", 1, "black"),
    ("Лоток блока й моста", "Control box and bridge tray", "K2-box-bridge-tray.stl", 1, "black"),
    ("Лоток кілець", "Ring tray", "K3-ring-tray.stl", 1, "black"),
    ("Кришка кейса", "Case lid", "K4-case-lid.stl", 1, "black"),
    ("Засувка", "Latch", "K5-latch-x3.stl", 3, "orange"),
    ("Ручка кейса", "Carry handle", "K6-carry-handle.stl", 1, "orange"),
    ("Вісь ручки", "Handle pin", "K7-handle-pin-x2.stl", 2, "orange"),
]
PART = ["t1", "t2", "t3", "lid", "latch", "handle", "pin"]                                             # part= у cad/storage_case.scad
BED = {"K1": ("дном на стіл", "floor down"), "K2": ("дном на стіл", "floor down"), "K3": ("дном на стіл", "floor down"), "K4": ("дном на стіл, написом угору", "flat side down, lettering up"),
       "K5": ("рівним боком на стіл, зубом угору", "flat side down, tooth up"), "K6": ("плазом", "flat"), "K7": ("зрізаним боком на стіл", "cut side down")}      # як покласти на стіл


class Item:
    def __init__(s, i, uk, en, stl, qty, colour): s.n, s.uk, s.en, s.stl, s.qty, s.colour = "K%d" % i, uk, en, stl, qty, colour; s.name = (uk, en)[L_]


I = {"K%d" % (i + 1): Item(i + 1, *r) for i, r in enumerate(P)}
N = {k: (v.n, v.uk, v.en) for k, v in I.items()}
name = lambda k: I[k].name
if __name__ == "__main__":
    for v in I.values(): print("%-3s %-22s %-28s %d  %-7s %s" % (v.n, v.uk, v.en, v.qty, v.colour, v.stl))
