# -*- coding: utf-8 -*-
# Перевірки плат у коробці: спільний об'єм плати з кожною сусідньою деталлю (OpenSCAD, cad/pcb_check.scad).   python3 check_cad.py [1|2] [--selftest]
import math, os, sys
sys.dont_write_bytecode = True
import kicad as K, gen_cad
from fz1_design import *
SC = os.path.join(K.PCB, "cad", "pcb_check.scad")
NM = {1: "основа (стінки, стовпчики, полиця, бобишки, ребра радіо, вікно USB)", 2: "кришка, кнопки, ручка", 3: "модуль OLED і зона його виводів", 4: "гнізда GX12 і живлення з гайками", 5: "MP1584, гайка 1/4″, вставки M3, гвинти", 6: "радіомодуль", 7: "опускання плати згори ∩ основа", 8: "шестигранник Ø5 до гвинтів плати", 9: "перемички й деталі ∩ планки та плати модулів", 10: "головки гвинтів і стовпчики ∩ пайка"}


def volume(path):                                     # об'єм і габарит тіла з файлу OFF
    if not os.path.exists(path): return 0.0, None
    t = open(path).read().split("\n"); h = 0
    while t[h].strip() in ("", "OFF"): h += 1
    a, b = map(int, t[h].split()[:2]); V = [tuple(map(float, l.split()[:3])) for l in t[h + 1:h + 1 + a]]; s = 0.0
    for l in t[h + 1 + a:h + 1 + a + b]:
        q = [int(x) for x in l.split()[1:int(l.split()[0]) + 1]]
        for i in range(1, len(q) - 1): p, r, w = V[q[0]], V[q[i]], V[q[i + 1]]; s += (p[0] * (r[1] * w[2] - r[2] * w[1]) - p[1] * (r[0] * w[2] - r[2] * w[0]) + p[2] * (r[0] * w[1] - r[1] * w[0])) / 6
    return abs(s), [(min(v[k] for v in V), max(v[k] for v in V)) for k in range(3)] if V else None


def one(n, c, **d):
    f = os.path.join(K.WORK, "chk.off")
    if os.path.exists(f): os.remove(f)
    a = ["-D", "n=%d" % n, "-D", "chk=%d" % c] + [x for k, v in d.items() for x in ("-D", "%s=%s" % (k, v))]; out = K.scad(*a, "-o", f, SC, ok=(0, 1))
    if not os.path.exists(f) and "empty" not in out: sys.exit("OpenSCAD: " + out[-600:])
    w = [l for l in out.split("\n") if "WARNING" in l and "empty" not in l]; return volume(f) + (w,)


def clearances(n):                                    # плоскі відстані: край кожної пайки знизу до стовпчиків, полиці, старого стовпчика
    import geom; B = __import__("board%d" % n).B; r = []; a, c, b, e = SHELF
    for p in B.pads:
        if p["layer"] == "F": continue
        s = geom.shape(p["x"], p["y"], p["w"], p["h"], p["r"], p["rot"]); nm = "%s.%s" % (p["ref"], p["num"])
        for h, x, y in HOLES: r.append((geom.dist(s, ([(x, y)], 3.25)), nm, "стовпчик " + h))
        r.append((geom.dist(s, ([(a, c), (b, c), (b, e), (a, e)], 0)), nm, "полиця"))
        if nm == "U1.D13": x = p["x"]; r += [(min(math.hypot(x - 0.62 * math.cos(t / 50.0) - POST[0], p["y"] + 0.62 * math.sin(t / 50.0) - POST[1]) for t in range(-78, 79)) - POST[2], nm + " (край вікна маски)", "старий круглий стовпчик")]
        else: r.append((geom.dist(s, ([POST[:2]], POST[2])), nm, "старий круглий стовпчик"))
    best = {}
    for d, nm, k in r:
        if d < best.get(k, (9,))[0]: best[k] = (d, nm)
    return best


WRONG = {1: ("плата на 1 мм нижче", dict(ez=-1)), 2: ("плата на 12 мм вище", dict(ez=12)), 3: ("плата на 6 мм вище", dict(ez=6)), 4: ("плата на 6 мм вище", dict(ez=6)), 5: ("плата на 2 мм нижче", dict(ez=-2)), 6: ("плата на 4 мм далі від вас і на 1 мм вище", dict(dy=4, ez=1)), 7: ("плата на 1 мм лівіше", dict(dx=-1)), 8: ("плата на 5 мм правіше", dict(dx=5))}


def selftest():                                       # чи вміють перевірки знаходити зіткнення: навмисно зсунута плата має дати об'єм
    bad = 0
    for n in (2, 1):
        for c, (t, d) in WRONG.items(): v, bb, _ = one(n, c, **d); bad += v < 0.01; print("   PCB-%d, %s, %s: %.2f мм³ — %s" % (n, NM[c].split(" (")[0], t, v, "знайдено" if v >= 0.01 else "НЕ ЗНАЙДЕНО"))
    print("САМОПЕРЕВІРКА: %s" % ("усі навмисні зіткнення знайдено" if not bad else "пропущено %d" % bad)); sys.exit(1 if bad else 0)


if __name__ == "__main__":
    if "--selftest" in sys.argv: gen_cad.main(); selftest()
    gen_cad.main(); src = open(os.path.join(K.MOD, "cad", "control_box.scad"), encoding="utf-8").read(); print("коробка: %s" % ("полиця під кутом плати" if "pcb_sup = [-41.5, -14.8]" not in src else "круглий стовпчик під кутом плати (стара)")); bad = 0
    for n in ([int(a) for a in sys.argv[1:] if a in "12"] or [2, 1]):
        print("FZ-1 PCB-%d v1" % n)
        for c in NM:
            v, bb, w = one(n, c); bad += v > 0.001; print("   %-72s %8.3f мм³%s" % (NM[c], v, "" if v <= 0.001 else "  ← " + " ".join("%.2f…%.2f" % q for q in bb)))
            for x in w[:2]: print("      ", x)
        for dx, dy in ((0.2, 0), (-0.2, 0), (0, 0.2), (0, -0.2)):
            v = [one(n, c, dx=dx, dy=dy)[0] for c in (1, 3, 4, 6)]; print("   зсув плати на (%.1f, %.1f): основа %.3f, OLED %.3f, гнізда %.3f, радіо %.3f мм³" % (dx, dy, *v)); bad += max(v) > 0.001
        if n == 1:
            for a in (0, 15, 30, 40): v = [one(1, c, gy=1, tilt=a)[0] for c in (2, 3, 4, 6, 9)]; print("   вивідний F1, нахил %d°: кришка %.3f, OLED %.3f, гнізда %.3f, радіо %.3f, модулі на платі %.3f мм³%s" % (a, *v, "  (межа: дозволено до 30°)" if a > 30 else "")); bad += a <= 30 and max(v) > 0.001
        for k, (d, nm) in sorted(clearances(n).items()): print("   найближча пайка до «%s»: %s, %.2f мм" % (k, nm, d))
    print("ПЕРЕВІРКИ В КОРОБЦІ: %s" % ("спільних об'ємів немає" if not bad else "ЗАУВАЖЕНЬ %d" % bad)); sys.exit(1 if bad else 0)
