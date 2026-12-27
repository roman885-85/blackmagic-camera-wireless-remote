# -*- coding: utf-8 -*-
# Об'ємні моделі для KiCad: Nano і драйвер — з власних моделей проєкту (cad/render/real_parts.scad), перемички W1–W5 — тут.
# OpenSCAD → OFF з кольорами → VRML (kicad/lib/FZ1.3dshapes/*.wrl) — для знімків; ті самі деталі простими тілами → STEP (*.step) — для креслярських програм.
#   python3 gen_3d.py [РОБОЧА_ПАПКА]
import collections, math, os, sys
sys.dont_write_bytecode = True
from fz1_design import *
import kicad as K, step
HERE = os.path.dirname(os.path.abspath(__file__)); OUT = os.path.join(HERE, "..", "kicad", "lib", "FZ1.3dshapes"); SCAD = os.path.join(HERE, "..", "..", "cad", "render", "real_parts.scad")
METAL = {(207, 210, 212), (224, 176, 80), (180, 183, 188), (208, 210, 214), (201, 162, 75), (184, 115, 51)}      # метал блищить, решта — матова
WIRE = {"UART_RX": "#139bb0", "EN": "#1f6fd1", "+5V": "#e8a317", "VSENSE": "#6c757d"}


def read_off(path):                                   # сітка OpenSCAD: вершини, {колір: [трикутники]}
    t = open(path).read().split("\n"); h = 0
    while t[h].strip() in ("", "OFF"): h += 1
    nv, nf = map(int, t[h].split()[:2]); V = [tuple(map(float, l.split()[:3])) for l in t[h + 1:h + 1 + nv]]; F = collections.OrderedDict()
    for l in t[h + 1 + nv:h + 1 + nv + nf]:
        q = l.split(); k = int(q[0]); c = tuple(int(x) for x in q[k + 1:k + 4]) or (160, 160, 160); F.setdefault(c, []).append(tuple(map(int, q[1:k + 1])))
    return V, F


def wrl(path, V, F):                                  # одиниця VRML у KiCad — 0,1 дюйма
    o = ["#VRML V2.0 utf8"]
    for c, T in F.items():
        ix, P = {}, []
        for f in T:
            for i in f:
                if i not in ix: ix[i] = len(P); P.append(V[i])
        m = c in METAL; d = " ".join("%.3f" % (x / 255.0) for x in c); sp = "0.75 0.75 0.75" if m else "0.12 0.12 0.12"
        o.append("Shape { appearance Appearance { material Material { diffuseColor %s specularColor %s ambientIntensity 0.3 shininess %s } }\ngeometry IndexedFaceSet { creaseAngle 0.5 coord Coordinate { point [\n%s\n] } coordIndex [\n%s\n] } }" % (
            d, sp, "0.6" if m else "0.15", ",\n".join("%.4f %.4f %.4f" % tuple(x / 2.54 for x in p) for p in P), ",\n".join(",".join(str(ix[i]) for i in f) + ",-1" for f in T)))
    open(path, "w").write("\n".join(o) + "\n")


def tube(path, r, n=16):                              # круглий дріт уздовж ламаної
    V, F = [], []; sub = lambda a, b: tuple(x - y for x, y in zip(a, b)); un = lambda a: tuple(x / (math.sqrt(sum(y * y for y in a)) or 1) for x in a); cr = lambda a, b: (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    side = un(cr(un(sub(path[-1], path[0])), (0, 0, 1)))          # дріт лежить в одній вертикальній площині
    for i, p in enumerate(path):
        t = un(sub(path[min(i + 1, len(path) - 1)], path[max(i - 1, 0)])); u = un(cr(side, t))
        for k in range(n): a = 2 * math.pi * k / n; V.append(tuple(p[j] + r * (math.cos(a) * side[j] + math.sin(a) * u[j]) for j in range(3)))
    for i in range(len(path) - 1):
        for k in range(n): a, b, c, d = i * n + k, i * n + (k + 1) % n, (i + 1) * n + (k + 1) % n, (i + 1) * n + k; F += [(a, b, c), (a, c, d)]
    F += [(0, k + 1, k) for k in range(1, n - 1)] + [((len(path) - 1) * n,) + ((len(path) - 1) * n + k, (len(path) - 1) * n + k + 1) for k in range(1, n - 1)]
    return V, F


def jumper_path(q, z=0.62, r=0.9, lo=-2.6):           # від отвору вгору, поворот, уздовж плати, поворот, униз
    L = math.hypot(*q); u = (q[0] / L, q[1] / L); at = lambda d, h: (u[0] * d, u[1] * d, h); P = [at(0, lo), at(0, z - r)]
    for i in range(1, 7): a = math.pi / 2 * i / 6; P.append(at(r - r * math.cos(a), z - r + r * math.sin(a)))
    for i in range(0, 7): a = math.pi / 2 * i / 6; P.append(at(L - r + r * math.sin(a), z - r + r * math.cos(a)))
    return P + [at(L, lo)], L, u


def jumper(q, net):                                   # перемичка: дріт і ізоляція → вершини, {колір: грані}
    P, L, u = jumper_path(q); V, F = tube(P, 0.3); c = WIRE[net]; c = tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)); V2, F2 = tube([(u[0] * d, u[1] * d, 0.62) for d in (0.95, L - 0.95)], 0.56); k = len(V)
    return V + V2, collections.OrderedDict([((207, 210, 212), F), (c, [tuple(i + k for i in f) for f in F2])])


def bodies():                                         # Nano і драйвер простими тілами: розміри — з real_parts.scad, z = 0 — низ плати модуля
    BL, GO, TI, CH, WH = (30, 31, 33), (224, 176, 80), (207, 210, 212), (23, 24, 26), (238, 238, 234)

    def row(s, n, x0, y):                             # штирова планка: пластик, штирі крізь плату, пайка зверху
        s.box(x0 - 1.27, y - 1.25, -2.5, x0 + 2.54 * n - 1.27, y + 1.25, 0, BL)
        for i in range(n): s.box(x0 + 2.54 * i - 0.31, y - 0.31, -5.1, x0 + 2.54 * i + 0.31, y + 0.31, -2.5, GO); s.box(x0 + 2.54 * i - 0.31, y - 0.31, 1.6, x0 + 2.54 * i + 0.31, y + 0.31, 2.85, TI)
    s = step.Step("Nano"); s.box(0, 0, 0, 43.2, 17.8, 1.6, (74, 31, 134)); row(s, 15, 3.81, 1.28); row(s, 15, 3.81, 16.52); q = 7 / math.sqrt(2)
    s.prism([(4.47, -0.9), (4.47, 0.9), (3.4, 1.63), (-3.4, 1.63), (-4.47, 0.9), (-4.47, -0.9), (-3.4, -1.63), (3.4, -1.63)], (-0.9, 8.9, 3.23), (1, 0, 0), 7.35, (208, 210, 214), (0, 1, 0))       # USB-C
    s.box(8.35, 6.95, 1.7, 18.25, 10.85, 3.2, CH); s.prism([(q, 0), (0, q), (-q, 0), (0, -q)], (25.2, 8.9, 1.7), (0, 0, 1), 1.4, CH); s.box(32.8, 9.3, 1.6, 36.4, 12.3, 2.8, (208, 210, 214)); s.rod((34.6, 10.8, 2.8), (0, 0, 1), 0.5, 1.7, (217, 205, 164), 12)
    s.box(38.9, 8.25, 1.6, 39.7, 11.95, 2.2, WH); s.save(os.path.join(OUT, "Nano.step"))
    s = step.Step("TMC2209"); s.box(-10.16, -7.62, 0, 10.16, 7.62, 1.6, (18, 19, 21)); row(s, 8, -8.89, -6.35); row(s, 8, -8.89, 6.35)
    s.box(-5.3, -3.8, 1.6, 4.1, 4.6, 1.64, GO); s.box(-3.1, -2.1, -0.9, 1.9, 2.9, 0, CH); s.box(6.4, -4.5, 1.6, 9.6, -1.3, 2.7, (208, 210, 214)); s.rod((8.0, -2.9, 2.7), (0, 0, 1), 0.35, 2.2, WH, 12); s.save(os.path.join(OUT, "TMC2209.step"))


    s = step.Step("PTC_1812"); B = [((-2.25, -1.6, 0.08, 2.25, 1.6, 1.1), (40, 120, 66)), ((-2.32, -1.6, 0, -1.7, 1.6, 1.15), TI), ((1.7, -1.6, 0, 2.32, 1.6, 1.15), TI)]; V, F = [], collections.OrderedDict()      # F1: у бібліотеці KiCad корпусу 1812 немає
    for (x0, y0, z0, x1, y1, z1), c in B:
        s.box(x0, y0, z0, x1, y1, z1, c); k = len(V); V += [(x, y, z) for z in (z0, z1) for x, y in ((x0, y0), (x1, y0), (x1, y1), (x0, y1))]; F.setdefault(c, []).extend(tuple(i + k for i in f) for f in ((0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)))
    s.save(os.path.join(OUT, "PTC_1812.step")); wrl(os.path.join(OUT, "PTC_1812.wrl"), V, F)


def main(work):
    os.makedirs(OUT, exist_ok=True); os.makedirs(work, exist_ok=True)
    for part, name in (("nano", "Nano"), ("tmc", "TMC2209")):
        off = os.path.join(work, part + ".off"); K.scad("-D", 'part="%s"' % part, "-o", off, SCAD)
        wrl(os.path.join(OUT, name + ".wrl"), *read_off(off))
    bodies()
    from board1 import B
    for ref, pt in B.parts.items():
        if "to" not in pt: continue
        q = (pt["to"][0] - pt["x"], pt["to"][1] - pt["y"]); V, F = jumper(q, B.net[(ref, "1")]); wrl(os.path.join(OUT, "Jumper_%s.wrl" % ref), V, F); L = math.hypot(*q); u = (q[0] / L, q[1] / L); c = list(F)[1]
        s = step.Step("Jumper_" + ref); w = (u[0], u[1], 0.0)
        for d in (0, L): s.rod((u[0] * d, u[1] * d, -2.6), (0, 0, 1), 3.52, 0.6, (207, 210, 212))
        s.rod((-0.3 * u[0], -0.3 * u[1], 0.62), w, L + 0.6, 0.6, (207, 210, 212)); s.rod((0.95 * u[0], 0.95 * u[1], 0.62), w, L - 1.9, 1.12, c, 12); s.save(os.path.join(OUT, "Jumper_%s.step" % ref))
    print("моделі: " + ", ".join("%s %d КБ" % (f, os.path.getsize(os.path.join(OUT, f)) // 1024) for f in sorted(os.listdir(OUT))))


if __name__ == "__main__": main(sys.argv[1] if len(sys.argv) > 1 else K.WORK)
