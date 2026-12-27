# -*- coding: utf-8 -*-
# Написи на платі: назва кожної площадки, позначення деталей, підписи модулів. Місце кожному напису добирається автоматично:
# не на площадці, не на отворі, не за краєм, не на іншому написі; з варіантів береться найближчий і найзвичніший.
import math, sys
sys.dont_write_bytecode = True
import pcbnew as pn
from fz1_design import *
import geom
GAP = 0.16                                           # напис — площадка
NAME = {"RST2": "RST", "+": "DC+", "-": "DC−", "IN-": "IN−", "OUT-": "OUT−"}


def zones(b):                                        # де стоятимуть назви виводів модулів: тут не ставити перехідних отворів
    A = {("U1", -15.24): 1, ("U1", 0.0): -1, ("U2", -15.24): 1, ("U2", -2.54): -1, ("U3", 2.54): 1, ("U3", 15.24): -1}; r = []
    for p in b.pads:
        k = A.get((p["ref"], round(p["y"], 2)), -1 if p["ref"] == "X3" else 1 if p["ref"] == "X4" else 0)
        if k: a, c = p["y"] + k * p["h"] / 2, p["y"] + k * (p["h"] / 2 + 2.9); r.append((p["x"] - 0.9, min(a, c), p["x"] + 0.9, max(a, c)))
    return r + [(-42.6, -9.2, -36.6, -6.0), (-35.0, -8.4, -13.0, -4.8), (-12.6, -8.4, -5.4, -4.8)] + [(q["x"] - 1.4, q["y"] + 0.8, q["x"] + 1.4, q["y"] + 2.4) for k, q in b.parts.items() if k in ("R4", "R5")]      # USB, назва плати, Nano, R4, R5


class Side:
    def __init__(s, g, side, caps, prefs, fixed={}):  # caps — великі підписи; prefs — з якого боку ставити назву; fixed — {позначення: [(напис, x, y, кут)]} точно тут
        s.fixed = dict(fixed)
        s.g, s.b, s.side, s.hard, s.soft, s.items, s.fix = g, g.b, side, [], [], [], []; b = s.b; s.miss, s.body, s.near, s.cnt = [], {}, None, 0
        for p in b.pads:
            sh = geom.shape(p["x"], p["y"], p["w"], p["h"], p["r"], p["rot"])
            if p["layer"] in ("*", side): s.hard.append((sh, GAP, p))
            elif p["drill"]: s.hard.append((([(p["x"], p["y"])], p["drill"] / 2), GAP, p))     # одностороння: згори лише отвір
        for r, nm, x, y, d in b.bare: s.hard.append((([(x, y)], d / 2), GAP, None))
        s.hard += [(([(x, y)], R_SCREW if side == "F" else 1.8), 0.05, None) for _, x, y in HOLES]     # згори — під голівкою гвинта напису не видно
        if side == "B": s.hard += [(([POST[:2]], POST[2]), 0.05, None), (([(X0, Y0), (SHELF[2], Y0), (SHELF[2], SHELF[3]), (X0, SHELF[3])], 0), 0.05, None)]
        s.soft += [([(v[1], v[2])], v[3] / 2) for v in b.vias] + [([(x, y)], 0.4) for x, y in g.gv]
        lay = pn.F_SilkS if side == "F" else pn.B_SilkS; U = lambda q: (pn.ToMM(q.x) - KX, KY - pn.ToMM(q.y))
        for f in g.brd.GetFootprints():
            for it in f.GraphicalItems():
                if it.GetLayer() != lay: continue
                w = pn.ToMM(it.GetWidth()) / 2; k = it.GetShape()
                if k == pn.SHAPE_T_SEGMENT: s.hard.append((([U(it.GetStart()), U(it.GetEnd())], w), 0.17, None))
                elif k == pn.SHAPE_T_CIRCLE: s.hard.append((([U(it.GetCenter())], pn.ToMM(it.GetRadius()) + w), 0.17, None))
                elif f.GetReference()[0] == "C": continue      # зафарбований край — усередині кола
                elif k == pn.SHAPE_T_POLY: o = it.GetPolyShape().Outline(0); s.hard.append((([U(o.CPoint(i)) for i in range(o.PointCount())][::2 if o.PointCount() > 8 else 1], w), 0.17, None))
        for ref, pt in b.parts.items():
            k = pt["fp"].split("_")[0].replace("F1812H", "F1812")
            if pt["side"] == side and k in BODY and k != "CP": s.body[ref] = geom.shape(pt["x"], pt["y"], BODY[k][0], BODY[k][1], 0, pt["rot"])
        s.hard = [(geom.box(h[0]),) + h for h in s.hard]; s.softb = [(geom.box(h), h) for h in s.soft]
        s.bodb = {r: (geom.box(v), v) for r, v in s.body.items()}; s.labels(prefs); s.put(); s.solve()
        for c in caps: s.caption(*c)
        print("  написи %s: %d; без місця: %s" % (s.side, s.cnt + len(caps), ", ".join(s.miss) or "немає"))

    def extent(s, t, size, wf, th):
        k = (t, size, wf, th); c = s.g.__dict__.setdefault("_ext", {})
        if k not in c: c[k] = s.g.size(t, size, wf, th)
        return c[k]

    def around(s, x, y, r):                          # перешкоди навколо точки — щоб не перебирати всю плату
        f = lambda b: b[0] < x + r and b[2] > x - r and b[1] < y + r and b[3] > y - r
        s.near = ([h for h in s.hard if f(h[0])], [f_ for f_ in s.fix if f(f_[0])], [v for v in s.softb if f(v[0])], [(r_, v) for r_, v in s.bodb.items() if f(v[0])])

    def put(s):                                       # написи з точним місцем
        for ref, L in s.fixed.items():
            for t, x, y, ang in L:
                size, th = (1.3, 0.2) if t == "+" else (1.0, 0.15); w, h, *_ = s.extent(t, size, 0.88, th); W, H = (h, w) if ang % 180 else (w, h); q = geom.shape(x, y, W, H, 0); s.around(x, y, 9)
                if t != "+" and s.free(q) is None: s.miss.append("%s (точне місце зайняте)" % t); continue
                s.write(t, x, y, ang, size, 0.88, th); s.fix.append((geom.box(q), None)); s.cnt += 1

    def free(s, sh, gap=0.18):                       # None — місце зайняте; інакше — «ціна»: перехідні отвори й корпуси деталей під написом
        b = geom.box(sh)
        if b[0] < X0 + 0.35 or b[2] > X1 - 0.35 or b[1] < Y0 + 0.35 or b[3] > Y1 - 0.35: return None
        for hb, h, clr, p in s.near[0]:
            if hb[0] - b[2] > clr or b[0] - hb[2] > clr or hb[1] - b[3] > clr or b[1] - hb[3] > clr: continue
            if geom.dist(sh, h) < clr - 1e-6: return None
        for fb, f in s.near[1]:
            if fb[0] - b[2] < gap and b[0] - fb[2] < gap and fb[1] - b[3] < gap and b[1] - fb[3] < gap: return None
        return sum(1.0 for vb, v in s.near[2] if vb[0] < b[2] and b[0] < vb[2] and vb[1] < b[3] and b[1] < vb[3]) + sum(5.0 for r, (vb, v) in s.near[3] if geom.dist(sh, v) < 0.1)

    def write(s, t, x, y, ang, size, wf, th):        # x, y — середина справжнього зображення напису
        if s.side == "B": ang = (180 - ang) % 360     # низ читається, коли плату перевернуто на себе, через довгий край (USB лишається ліворуч) — як на аркушах макетної плати
        w, h, cx, cy = s.extent(t, size, wf, th); mx = -cx if s.side == "B" else cx; a = math.radians(ang)
        s.g.text(t, x - (mx * math.cos(a) - cy * math.sin(a)), y - (mx * math.sin(a) + cy * math.cos(a)), s.side, size, wf, th, ang)

    def caption(s, t, x, y, ang=0, sizes=(1.8, 1.5, 1.2, 1.0), rad=1.5, bold=1.0):   # великий підпис: найближче вільне місце біля (x, y), найбільший можливий розмір
        s.around(x, y, rad + 9)
        for size in sizes:
            th = max(0.15, round(size * 0.13 * bold, 3)); w, h, *_ = s.extent(t, size, 0.9, th); best = None; W, H = (h, w) if ang % 180 else (w, h)
            for i in range(int(rad / 0.1) * 2 + 1):
                for j in range(int(rad / 0.1) * 2 + 1):
                    dx, dy = -rad + 0.1 * i, -rad + 0.1 * j; c = math.hypot(dx, dy)
                    if c > rad or best and c >= best[0]: continue
                    q = s.free(geom.shape(x + dx, y + dy, W, H, 0), 0.4 if size > 1.05 else 0.22)
                    if q is not None and (not best or c + q * 0.7 < best[0]): best = (c + q * 0.7, x + dx, y + dy)
            if best:
                s.write(t, best[1], best[2], ang, size, 0.9, th); s.fix.append((geom.box(geom.shape(best[1], best[2], W, H, 0)), None)); return
        s.miss.append(t.replace("\n", " "))

    def labels(s, prefs):
        for p in s.b.pads + [dict(ref=r, num=nm, x=x, y=y, w=s.b.d_mod, h=s.b.d_mod) for r, nm, x, y, d in s.b.bare]:                            # назви площадок модулів і проводів
            ref, num = p["ref"], p["num"]
            if ref[0] in "UX" and ref + "." + num not in s.fixed: s.items.append((NAME.get(num, num), (p["x"], p["y"]), (p["w"] / 2, p["h"] / 2), prefs.get(ref + "." + num, prefs.get((ref, round(p["y"], 2)), prefs.get(ref, "NSEW"))), p, 1))
        if s.side == "B":                             # знизу — ім'я біля кожної площадки перемички
            for p in s.b.pads:
                if p["ref"][0] == "W": s.items.append((p["ref"], (p["x"], p["y"]), (p["w"] / 2, p["h"] / 2), prefs.get("W", "NSEW"), p, 1))
        for ref, pt in s.b.parts.items():             # позначення деталей
            k = pt["fp"].split("_")[0]
            if ref[0] in "UX" or (pt["side"] != s.side and not (k == "CP" and s.side == "B")): continue      # C1, C2 стоять згори, але плюс має бути видно й знизу, де їх паяють
            if s.side != "F" and k == "Jumper": continue
            P = [q for q in s.b.pads if q["ref"] == ref]; bx = [geom.box(geom.shape(q["x"], q["y"], q["w"], q["h"], q["r"], q["rot"])) for q in P]
            x0, y0, x1, y1 = min(t[0] for t in bx), min(t[1] for t in bx), max(t[2] for t in bx), max(t[3] for t in bx)
            if k == "CP": x0, y0, x1, y1 = (pt["x"] - 3.2, pt["y"] - 3.2, pt["x"] + 3.2, pt["y"] + 3.2) if s.side == "F" else (x0, y0, x1, y1)
            if ref not in s.fixed: s.items.append((ref, ((x0 + x1) / 2, (y0 + y1) / 2), ((x1 - x0) / 2, (y1 - y0) / 2), prefs.get(ref, "NSEW"), None, 3))
            if k == "CP" and s.side == "B": q = P[0]; s.items.append(("+", (q["x"], q["y"]), (q["w"] / 2, q["h"] / 2), "NSEW", q, 2))
            elif k == "CP":                           # згори «+» — у самому колі, поруч із площадкою плюса
                q, a = P[0], math.atan2(P[1]["y"] - P[0]["y"], P[1]["x"] - P[0]["x"]); m = q["w"] / 2 + 0.68; s.fixed[ref + "+"] = [("+", q["x"] + m * math.sin(a), q["y"] - m * math.cos(a), 0)]

    def cands(s, it):
        t, (x, y), (hx, hy), pref, own, slide = it; out = []; s.around(x, y, 9); part = own is None; size, th = (1.3, 0.2) if t == "+" else (1.0, 0.15)
        for wf, cw in ((0.88, 0), (0.78, 1.2)):
            w, h, *_ = s.extent(t, size, wf, th)
            for ang in (0, 90):
                W, H = (h, w) if ang else (w, h); vert = 1 if ang else 0
                for k, d in enumerate("NSEW"):
                    base = pref.find(d); c0 = (base if base >= 0 else 5) * 1.0
                    rows = own is not None and own["ref"][0] in "UX" and len(t) > 1
                    if rows: c0 += 0 if (d in "NS") == bool(vert) else 0.8      # у ряду виводів назви стоять уздовж виводу
                    else: c0 += 0.5 * vert
                    for gap in (GAP + 0.01, 0.4, 0.7, 1.1, 1.6):
                        m = hx if d in "NS" else hy; lim = m + (0.9 if slide > 1 else 0.6) + (1.0 if slide == 3 else 0)
                        for j in range(-6, 7):
                            sh = lim * j / 6
                            cx, cy = (x + sh, y + (hy + gap + H / 2) * (1 if d == "N" else -1)) if d in "NS" else (x + (hx + gap + W / 2) * (1 if d == "E" else -1), y + sh)
                            f = s.free(geom.shape(cx, cy, W, H, 0))
                            if f is None: continue
                            c = c0 + cw + 1.6 * (gap - GAP) + 0.9 * abs(sh) / max(lim, 0.1) + 1.2 * f
                            if own is not None:       # не ближче до чужої площадки, ніж до своєї
                                me = geom.dist(([(cx, cy)], 0), geom.shape(x, y, 2 * hx, 2 * hy, 0.1)); box = geom.shape(cx, cy, W, H, 0); mine = geom.dist(box, geom.shape(x, y, 2 * hx, 2 * hy, min(hx, hy)))
                                oth = min((geom.dist(box, hh) for hb, hh, _, q in s.near[0] if q is not None and q is not own and abs(q["x"] - cx) < 5 and abs(q["y"] - cy) < 5), default=9)
                                if oth < mine - 0.02: c += 2.5 + 2 * (mine - oth)
                            else:                     # позначення — не ближче до чужої деталі
                                box = geom.shape(cx, cy, W, H, 0); mine = geom.dist(box, geom.shape(x, y, 2 * hx, 2 * hy, 0))
                                oth = min([geom.dist(box, v) for r, (vb, v) in s.near[3] if r != t] + [geom.dist(box, ([(pt["x"], pt["y"])], 3.15)) for r, pt in s.b.parts.items() if r[0] == "C" and pt["fp"][:2] == "CP" and r != t and s.side == "F"], default=9)
                                if oth < mine + 0.1: c += 2.0 + 2 * (mine - oth)
                            out.append((c, (cx - W / 2, cy - H / 2, cx + W / 2, cy + H / 2), (cx, cy, ang, size, wf, th)))
        if part and t in s.body:                      # «I» або тісне місце: позначення всередині корпусу, між площадками
            w, h, *_ = s.extent(t, size, 0.88, th)
            for ang in (0, 90):
                W, H = (h, w) if ang else (w, h); f = s.free(geom.shape(x, y, W, H, 0))
                if f is not None: out.append(((0.0 if "I" in pref else 6.0) + 0.5 * bool(ang), (x - W / 2, y - H / 2, x + W / 2, y + H / 2), (x, y, ang, size, 0.88, th)))
        return sorted(out, key=lambda q: q[0])[:260]

    def solve(s):
        C = [s.cands(it) for it in s.items]; n = len(C); order = sorted(range(n), key=lambda i: len(C[i])); at = {}; e = 0.18
        hit = lambda a, b: a[0] - b[2] < e and b[0] - a[2] < e and a[1] - b[3] < e and b[1] - a[3] < e
        for rnd in range(60):
            ch = False
            for i in order:
                if not C[i]: continue
                near = [at[j] for j in at if j != i]; best = None; pen = 3.0 + rnd * 0.5
                for c in C[i]:
                    if best and c[0] >= best[0]: break
                    v = c[0] + pen * sum(1 for o in near if hit(c[1], o[1]))
                    if best is None or v < best[0]: best = (v, c)
                if at.get(i) is not best[1]: at[i] = best[1]; ch = True
            if not ch: break
        used = []
        for i in order:
            if i not in at or any(hit(at[i][1], u) for u in used): s.miss.append(s.items[i][0] + ("" if s.items[i][4] is None else "/" + s.items[i][4]["ref"])); continue
            used.append(at[i][1]); cx, cy, ang, size, wf, th = at[i][2]; s.write(s.items[i][0], cx, cy, ang, size, wf, th)
        s.fix += [(u, None) for u in used]; s.cnt += len(used)


def draw(g):
    A, D, z0, z1, f0, f1 = -15.24, 0.0, -15.24, -2.54, 2.54, 15.24
    row = {("U1", A): "NS", ("U1", D): "SN", ("U2", z0): "NS", ("U2", z1): "SN", ("U3", f0): "NS", ("U3", f1): "SN", "X3": "SN", "X5": "EW", "X6": "EW", "X1": "WE", "X2": "WENS", "W": "WSNE"}
    S1, S2, S3, S4 = (1.2, 1.1, 1.0), (1.8, 1.5, 1.2, 1.0), (1.0,), (1.3, 1.2, 1.1, 1.0)
    nm = [("FZ-1 PCB-%d v1" % g.num, -24.0, -6.6), ("Nano", -9.0, -6.6)]; f = [("ФОКУС", 19.4, 10.1, 0, S4, 2.0), ("FOCUS", 19.4, 8.2, 0, S4, 2.0)]; z = [("ЗУМ  ZOOM", 16.0, -8.2, 0, S4, 3.0)]
    mp = [("MP1584", 7.0, 7.2, 0, S3, 2.0), ("MP1584", 14.0, -10.8, 0, S3, 2.5)]; usb = [("USB", -39.4, -7.6, 0, S2)]
    if g.num == 2:
        row.update({"X4": "NS", "C6": "S", "F1": "I"})
        Side(g, "F", nm + usb + f + z + mp + [("ЗУМ ZOOM", 25.3, -7.2, 90, S1, 1.2), ("ФОКУС", 24.8, 10.2, 90, S1, 1.2), ("nRF24", -37.0, 8.9, 0, S1), ("OLED", 0.6, 14.4, 0, S1, 2.0), ("12 V", -27.6, 5.4, 0, S1)], row,
             {"C1": [("C1", 1.9, 7.9, 0)], "C2": [("C2", -6.55, 4.3, 0)]})
        Side(g, "B", nm + f + z, row)
    else:
        X6 = {p["num"]: p["x"] for p in g.b.pads if p["ref"] == "X6"}; row["X4"] = "NSEW"; row.update({"X4." + k: "E" for k in ("BAK", "SDA", "SCL")}); row["X4.CON"] = "WE"; z = [("ЗУМ", 18.6, -8.9, 0, S4, 2.0), ("ZOOM", 18.6, -10.8, 0, S4, 2.0)]
        Side(g, "F", nm + usb + f + z + mp[:1] + [("ЗУМ ZOOM", 27.6, -6.0, 90, S1, 1.2), ("ФОКУС", 6.2, 0.0, 0, S1, 1.2), ("nRF24", -36.6, 10.8, 0, S1), ("OLED", -19.6, 2.6, 0, S3, 1.0), ("12 V", -20.0, 8.9, 0, S1, 1.0),
                      ("W1–W5: дріт 0,6 мм", -31.6, 7.0, 0, S3, 0.8), ("в ізоляції", -31.6, 5.2, 0, S3, 0.8), ("insulated wire 0.6 mm", -31.6, 3.4, 0, S3, 0.8)], row,
             {"W4": [("W4", 2.0, -15.45, 0)], "F1": [("F1", -19.6, 5.55, 0)], "U2.1B": [("1B", 9.67, -13.72, 90)], **{"X6." + k: [(k, x, 0.76, 0)] for k, x in X6.items()}})
        row.update({"X4.BAK": "WE", "X4.SDA": "WE", "F1": "I", "C3": "E", "U2.VM": "E"}); row.update({"X6." + k: "N" for k in X6})
        Side(g, "B", [("FZ-1 PCB-1 v1", -31.0, -6.0, 0, S2, 3.0), ("Nano", -10.0, -6.0, 0, S2, 3.0)] + f + z, row)
