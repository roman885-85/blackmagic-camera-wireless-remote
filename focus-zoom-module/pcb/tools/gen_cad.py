# -*- coding: utf-8 -*-
# Дані плат для перевірок у OpenSCAD: площадки, деталі, перемички → cad/boards.scad (не правити рукою).   python3 gen_cad.py
import os, sys
sys.dont_write_bytecode = True
from fz1_design import *
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "cad", "boards.scad")


def main():
    o = ["// Зроблено tools/gen_cad.py з board1.py і board2.py — не правити рукою. Координати — як у ../../cad/control_box.scad, мм, вигляд згори.", "holes = [%s];" % ", ".join("[%g, %g]" % (x, y) for _, x, y in HOLES)]
    for n in (1, 2):
        B = __import__("board%d" % n).B; v = lambda t: "[%s]" % ", ".join('"%s"' % x if isinstance(x, str) else "%g" % x for x in t); L = lambda nm, r: o.append("%s%d = [\n  %s\n];" % (nm, n, ",\n  ".join(v(x) for x in r)))
        L("thru", [(p["x"], p["y"], p["w"], p["h"], p["drill"], "%s.%s" % (p["ref"], p["num"])) for p in B.pads if p["drill"] and p["ref"] != "F1"])      # x, y, ширина, висота, отвір
        L("chip", [(p["x"], p["y"], p["rot"]) + BODY[p["fp"].split("_")[0].replace("F1812H", "F1812")] + (1 if p["side"] == "F" else -1, r) for r, p in B.parts.items() if p["fp"].split("_")[0].replace("F1812H", "F1812") in BODY and p["fp"][:2] != "CP"])      # x, y, поворот, довжина, ширина, висота, бік
        L("smd", [(p["x"], p["y"], p["w"], p["h"], p["rot"], 1 if p["layer"] == "F" else -1) for p in B.pads if not p["drill"] or p["ref"] == "F1"])
        L("cap", [(p["x"], p["y"], r) for r, p in B.parts.items() if p["fp"][:2] == "CP"])
        o.append("jump%d = [%s];" % (n, ", ".join(v((p["x"], p["y"]) + tuple(p["to"]) + (r,)) for r, p in B.parts.items() if "to" in p)))
    open(OUT, "w", encoding="utf-8").write("\n".join(o) + "\n"); print("cad/boards.scad: площадок %s" % ", ".join("%d" % sum(1 for p in __import__("board%d" % n).B.pads if p["drill"]) for n in (1, 2)))


if __name__ == "__main__": main()
