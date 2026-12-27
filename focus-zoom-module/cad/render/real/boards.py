#!/usr/bin/env python3
"""Рисунки плат модулей FZ-1 для точных моделей (modules.cpp): маска, дорожки, площадки, шелкография → ../tex/<плата>-top|bot.{col,met,hgt}.png,
   и маркировка микросхем → ../tex/m-*.png. Запуск: python3 -B boards.py [начало имени…]. Рисует headless Chrome, сеть не нужна.
   Места деталей — те же, что в modules.cpp; дорожки условные (свой трассировщик), чтобы плата выглядела настоящей. Для грани −z текст зеркальный."""
import heapq, math, os, pathlib, random, sys, time
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H + "/../../../../tools/flash-wizard/test")
two = lambda n, p, o, sx, sy: [((i - (n - 1) / 2) * p, s * o, sx, sy) for s in (-1, 1) for i in range(n)]
def quad4(n, p, o, sx, sy): return [q for r in range(4) for i in range(n) for q in [((i - (n - 1) / 2) * p, -o, sx, sy, 90 * r)]]
FP = {"R06": [(-.85, 0, .95, .92), (.85, 0, .95, .92)], "R04": [(-.52, 0, .62, .60), (.52, 0, .62, .60)], "C12": [(-1.62, 0, 1.45, 1.80), (1.62, 0, 1.45, 1.80)], "SOP8": two(4, 1.27, 2.75, .62, 1.75), "SOP16": two(8, 1.27, 2.75, .62, 1.75),
      "Q32": quad4(8, .8, 4.25, .46, 1.5), "QFN": quad4(7, .5, 2.62, .30, .85), "S89": [(-1.5, -1.8, .8, 1.35), (0, -1.8, .8, 1.35), (1.5, -1.8, .8, 1.35), (0, 1.7, 2.3, 1.8)], "S23": [(-.95, -1.25, .7, 1.0), (.95, -1.25, .7, 1.0), (0, 1.25, .7, 1.0)],
      "SOD": [(-1.7, 0, 1.1, 1.1), (1.7, 0, 1.1, 1.1)], "SMA": [(-2.25, 0, 1.75, 2.0), (2.25, 0, 1.75, 2.0)], "X16": [(a, b, 1.35, 1.15) for a in (-1.15, 1.15) for b in (-.88, .88)], "BTN": [(0, -2.2, 2.3, 1.3), (0, 2.2, 2.3, 1.3)], "KEY": [(-3.45, 0, 1.6, 1.6), (3.45, 0, 1.6, 1.6)],
      "TRIM": [(-2.0, -.95, 1.4, 1.1), (-2.0, .95, 1.4, 1.1), (2.0, 0, 1.4, 1.8)]}
FP["C06"] = FP["L06"] = FP["R06"]; FP["C04"] = FP["R04"]; FP["R12"] = FP["C12"]
BOX = {"R06": (2.9, 1.4), "C06": (2.9, 1.4), "L06": (2.9, 1.4), "R04": (1.9, 1.0), "C04": (1.9, 1.0), "C12": (5.1, 2.3), "R12": (5.1, 2.3), "SMA": (6.6, 3.0), "S23": (3.4, 1.6)}
MET = dict(pour="#000", gap="#000", trk="#000", tin="#fff", gold="#fff", silk="#000", via="#000", hole="#000", dark="#000", fr4="#000"); HGT = dict(pour="#8a8a8a", gap="#505050", trk="#8a8a8a", tin="#7a7a7a", gold="#7a7a7a", silk="#a8a8a8", via="#8a8a8a", hole="#303030", dark="#6a6a6a", fr4="#404040")
def rot(x, y, a): a = math.radians(a); return x * math.cos(a) - y * math.sin(a), x * math.sin(a) + y * math.cos(a)
class Board:
    def __init__(s, name, x0, y0, w, h, px, col, seed=5, G=.2): s.name, s.x0, s.y0, s.w, s.h, s.px, s.col, s.G = name, x0, y0, w, h, px, col, G; s.R = random.Random(seed); s.pads = {"top": [], "bot": []}; s.rings = []; s.over = {"top": [], "bot": []}; s.under = {"top": [], "bot": []}; s.keep = {"top": [], "bot": []}; s.tr = {"top": [], "bot": []}; s.via = []; s.k = 0; s.occ = None
    # деталь: площадки по корпусу; низ зеркалится, как put(…, under) в модели
    def part(s, k, x, y, a=0, side="top", net="", frame=False, scale=1):
        s.k += 1; m = 1 if side == "top" else -1
        for i, q in enumerate(FP[k]):
            px, py, sx, sy = q[:4]; b = q[4] if len(q) > 4 else 0; px, py = rot(px, py, b); px, py = rot(px * scale, m * py * scale, a); s.pads[side].append((x + px, y + py, sx * scale, sy * scale, (a + m * b) % 180, net or "%s%d_%d" % (k, s.k, i), "tin"))
        if frame and k in BOX: s.box(side, x, y, *BOX[k], a)
    def pad(s, side, x, y, sx, sy, net="", a=0, key="tin"): s.pads[side].append((x, y, sx, sy, a, net, key))
    def ring(s, x, y, d, D, net="", key="tin"): s.rings.append((x, y, d / 2, D / 2, net, key))
    def L(s, side, pts, w=.13, key="silk"): s.over[side].append(("l", pts, w, key))
    def C(s, side, x, y, r, key="silk", w=0, layer="over"): getattr(s, layer)[side].append(("c", x, y, r, key, w))
    def B(s, side, x, y, sx, sy, key, r=0, a=0, layer="over"): getattr(s, layer)[side].append(("b", x, y, sx, sy, key, r, a))
    def T(s, side, x, y, t, h, a=0, key="silk", anchor="middle", w=700, L=0, fam=None): s.over[side].append(("t", x, y, t, h, a, key, anchor, w, L, fam))
    def box(s, side, x, y, sx, sy, a=0, w=.13, c=.62):
        for i in (-1, 1):
            for j in (-1, 1): p = [rot(i * sx / 2 * (1 - c * .7), j * sy / 2, a), rot(i * sx / 2, j * sy / 2, a), rot(i * sx / 2, j * sy / 2 * (1 - c), a)]; s.L(side, [(x + u, y + v) for u, v in p], w)
    # ---- трассировщик: A* по сетке
    def grid(s, edge=.5, clr=.42):
        s.NX, s.NY = int(s.w / s.G) + 1, int(s.h / s.G) + 1; s.occ = {k: [[None] * s.NX for _ in range(s.NY)] for k in ("top", "bot")}; s.clr = clr
        for k in ("top", "bot"):
            for j in range(s.NY):
                for i in range(s.NX):
                    x, y = i * s.G, j * s.G
                    if x < edge or y < edge or x > s.w - edge or y > s.h - edge: s.occ[k][j][i] = "#"
            for x, y, sx, sy in s.keep[k]: s.block(k, x, y, sx, sy, 0, "#")
            for x, y, sx, sy, a, n, _ in s.pads[k]: s.block(k, x, y, sx + clr, sy + clr, a, n or "GND")
            for x, y, r, R, n, _ in s.rings: s.block(k, x, y, 2 * R + clr, 2 * R + clr, None, n or "GND")
    def block(s, k, x, y, sx, sy, a, n):
        x -= s.x0; y -= s.y0; r = math.hypot(sx, sy) / 2; O = s.occ[k]
        for j in range(max(0, int((y - r) / s.G)), min(s.NY - 1, int((y + r) / s.G) + 1) + 1):
            for i in range(max(0, int((x - r) / s.G)), min(s.NX - 1, int((x + r) / s.G) + 1) + 1):
                u, v = i * s.G - x, j * s.G - y
                if a is None: ins = math.hypot(u, v) <= sx / 2
                else: u, v = rot(u, v, -a); ins = abs(u) <= sx / 2 and abs(v) <= sy / 2
                if ins: O[j][i] = n if O[j][i] in (None, n) else "#"
    def route(s, k, a, b, n, w=.22, limit=30000):
        O, G = s.occ[k], s.G; f = lambda p: (round((p[0] - s.x0) / G), round((p[1] - s.y0) / G)); A, Z = f(a), f(b); D = [(1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1)]; q = [(0, 0, A, -1, None)]; prev = {}; c = 0; ok = (None,) + tuple(n)
        while q:
            _, g, p, d, fr = heapq.heappop(q)
            if (p, d) in prev: continue
            prev[(p, d)] = fr; c += 1
            if p == Z or c > limit: break
            for e, (dx, dy) in enumerate(D):
                if d >= 0 and min((e - d) % 8, (d - e) % 8) > 1: continue
                t = (p[0] + dx, p[1] + dy)
                if not (0 <= t[0] < s.NX and 0 <= t[1] < s.NY) or O[t[1]][t[0]] not in ok or (t, e) in prev: continue
                ng = g + (1.414 if dx and dy else 1) + (0 if e == d or d < 0 else 1.0); u, v = abs(t[0] - Z[0]), abs(t[1] - Z[1]); heapq.heappush(q, (ng + max(u, v) + .414 * min(u, v), ng, t, e, (p, d)))
        if not q or p != Z: return False
        path = []; z = (p, d)
        while z: path.append(z[0]); z = prev[z]
        path = path[::-1]; pts = [path[i] for i in range(1, len(path) - 1) if (path[i][0] - path[i - 1][0], path[i][1] - path[i - 1][1]) != (path[i + 1][0] - path[i][0], path[i + 1][1] - path[i][1])]
        s.tr[k].append(([a] + [(s.x0 + i * G, s.y0 + j * G) for i, j in pts] + [b], w)); R = 1 if w < .3 else 2
        for i, j in path:
            for dx in range(-R, R + 1):
                for dy in range(-R, R + 1):
                    if 0 <= i + dx < s.NX and 0 <= j + dy < s.NY and O[j + dy][i + dx] is None: O[j + dy][i + dx] = n[0]
        return True
    def free(s, x, y, r, sides=("top", "bot")):
        i, j, e = round((x - s.x0) / s.G), round((y - s.y0) / s.G), math.ceil(r / s.G)
        return all(0 <= i + a < s.NX and 0 <= j + b < s.NY and s.occ[k][j + b][i + a] is None for k in sides for a in range(-e, e + 1) for b in range(-e, e + 1) if a * a + b * b <= e * e)
    def drop(s, k, p, n, tries=40, r0=.9, r1=4.5, w=.22):
        """короткая дорожка от площадки к переходному отверстию"""
        for _ in range(tries):
            a = s.R.randrange(8) * 45; r = s.R.uniform(r0, r1); x, y = p[0] + r * math.cos(math.radians(a)), p[1] + r * math.sin(math.radians(a)); x, y = s.x0 + round((x - s.x0) / s.G) * s.G, s.y0 + round((y - s.y0) / s.G) * s.G
            if s.free(x, y, .42) and s.route(k, p, (x, y), (n,), w, 3000):
                s.via.append((x, y)); [s.block(z, x, y, .95, .95, None, n) for z in ("top", "bot")]; return (x, y)
        return None
    def wire(s, a, b, w=.22):
        """соединить две площадки (сторона, x, y, цепь): по своей стороне, иначе через отверстия по другой"""
        for k in ([a[0]] if a[0] == b[0] != "*" else [z for z in ("top", "bot") if a[0] in ("*", z) and b[0] in ("*", z)]):
            if s.route(k, a[1:3], b[1:3], (a[3], b[3]), w): return True
        o = "bot" if "top" in (a[0], b[0]) else "top"; k = "top" if o == "bot" else "bot"; P = a if a[0] == "*" else None; Q = b if b[0] == "*" else None
        p = a[1:3] if P else s.drop(k, a[1:3], a[3], w=w); q = b[1:3] if Q else s.drop(k, b[1:3], b[3], w=w)
        return bool(p and q and s.route(o, p, q, (a[3], b[3]), w))
    def auto(s, side, part=1.0, w=.2):
        """оставшиеся площадки: к соседу или к отверстию"""
        P = [p for p in s.pads[side] if p[5] and p[5] != "GND"]; used = set()
        for p in P:
            if p[5] in used or s.R.random() > part: continue
            for q in sorted((q for q in P if q[5].rsplit("_", 1)[0] != p[5].rsplit("_", 1)[0] and q[5] not in used), key=lambda q: math.hypot(q[0] - p[0], q[1] - p[1]))[:3]:
                if math.hypot(q[0] - p[0], q[1] - p[1]) < 7 and s.route(side, p[:2], q[:2], (p[5], q[5]), w, 2500): used |= {p[5], q[5]}; break
            else: s.drop(side, p[:2], p[5], 14, w=w); used.add(p[5])
    def stitch(s, n, r=.62, gap=1.5):
        for _ in range(n * 9):
            if n <= 0: break
            x, y = s.x0 + s.R.uniform(.8, s.w - .8), s.y0 + s.R.uniform(.8, s.h - .8)
            if s.free(x, y, r) and all(math.hypot(x - a, y - b) > gap for a, b in s.via): s.via.append((x, y)); n -= 1
    # ---- рисунок
    def svg(s, side, kind):
        c = dict(s.col) if kind == "col" else MET if kind == "met" else HGT; X = lambda x: x - s.x0; Y = lambda y: s.h - (y - s.y0); F = ' font-family="Arial, Helvetica, sans-serif"'
        o = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %g %g" width="%d" height="%d"%s><rect width="100%%" height="100%%" fill="%s"/>' % (s.w, s.h, round(s.w * s.px), round(s.h * s.px), F, c["pour"])]
        line = lambda p, w, k: '<polyline points="%s" fill="none" stroke="%s" stroke-width="%g" stroke-linecap="round" stroke-linejoin="round"/>' % (" ".join("%.3f,%.3f" % (X(x), Y(y)) for x, y in p), c[k], w)
        rect = lambda x, y, sx, sy, a, k, r=.06: '<rect x="%.3f" y="%.3f" width="%.3f" height="%.3f" rx="%g" fill="%s"%s/>' % (X(x) - sx / 2, Y(y) - sy / 2, sx, sy, r, c[k], ' transform="rotate(%g %.3f %.3f)"' % (-a, X(x), Y(y)) if a else "")
        circ = lambda x, y, r, k: '<circle cx="%.3f" cy="%.3f" r="%g" fill="%s"/>' % (X(x), Y(y), r, c[k])
        def item(q):
            if q[0] == "l": return line(q[1], q[2], q[3])
            if q[0] == "c": return circ(*q[1:5]) if not q[5] else '<circle cx="%.3f" cy="%.3f" r="%g" fill="none" stroke="%s" stroke-width="%g"/>' % (X(q[1]), Y(q[2]), q[3], c[q[4]], q[5])
            if q[0] == "b": return rect(q[1], q[2], q[3], q[4], q[7], q[5], q[6])
            _, x, y, t, h, a, k, an, w, L, fam = q; m = "" if side == "top" else " scale(-1 1)"; return '<text transform="translate(%.3f %.3f) rotate(%g)%s" y="%g" font-size="%g" font-weight="%d" text-anchor="%s" fill="%s"%s%s>%s</text>' % (X(x), Y(y), -a, m, h * .36, h, w, an, c[k], ' textLength="%g" lengthAdjust="spacingAndGlyphs"' % L if L else "", ' font-family="%s"' % fam if fam else "", t)
        o += [item(q) for q in s.under[side]]
        for p, w in s.tr[side]: o.append(line(p, w + .34, "gap"))
        for x, y in s.via: o.append(circ(x, y, .40, "gap" if (int(x * 31 + y * 17) & 1) else "pour"))
        for x, y, r, R, n, k in s.rings: o.append(circ(x, y, R + .22, "gap"))
        for x, y, sx, sy, a, n, k in s.pads[side]: o.append(rect(x, y, sx + .36, sy + .36, a, "gap", .1))
        for p, w in s.tr[side]: o.append(line(p, w, "trk"))
        for x, y in s.via: o += [circ(x, y, .28, "via"), circ(x, y, .12, "hole")]
        for x, y, r, R, n, k in s.rings: o += [circ(x, y, R, k), circ(x, y, r, "hole")]
        for x, y, sx, sy, a, n, k in s.pads[side]: o.append(rect(x, y, sx, sy, a, k))
        o += [item(q) for q in s.over[side]]
        return "".join(o) + "</svg>"
ALL = {}
def board(f): ALL[f.__name__] = f; return f
# ---------------------------------------------------------------- Nano LGT8F328P, 43,2 × 17,8
@board
def nano():
    b = Board("nano", 0, 0, 43.2, 17.8, 60, dict(pour="#4b2090", gap="#33126a", trk="#5a2aa6", tin="#cfd2d3", gold="#d8a848", silk="#efeef2", via="#4a2090", hole="#160730", dark="#2a0f58", fr4="#8f7f55"), 11)
    A = "D13 3V3 REF A0 A1 A2 A3 A4 A5 A6 A7 5V RST GND VIN".split(); D = "D12 D11 D10 D9 D8 D7 D6 D5 D4 D3 D2 GND RST RX0 TX1".split()
    for i in range(15):
        x = 3.81 + 2.54 * i
        for y, n, t in ((1.28, A[i], 2.72), (16.52, D[i], 15.08)): b.ring(x, y, 1.0, 1.75, n + ("a" if y < 9 else "d"), "gold"); b.T("top", x, t, n, .98, L=0 if len(n) < 3 else 1.75)
    for x in (1.27, 41.91):
        for y in (1.28, 16.52): b.ring(x, y, 1.5, 2.15, "#", "gold")
    for i, n in enumerate("MISO VCC SCK MOSI RST".split()): b.ring(41.91, 8.9 + (i - 2) * 2.54, 1.0, 1.7, n + "i", "gold")
    P = b.part; P("SOP16", 12.5, 8.6, 180); P("Q32", 23.8, 8.9, 135); P("S89", 38.2, 9.0); P("BTN", 34.2, 8.75); P("X16", 30.75, 12.9); P("L06", 38.6, 13.25); P("R06", 38.6, 12.1); P("L06", 12.4, 4.1); P("R06", 9.7, 4.1)
    for x in (39.9, 38.3): P("C06", x, 4.55, 90)
    for x in (36.75, 35.6): P("R04", x, 4.6, 90)
    for y in (10.75, 9.65, 8.55, 7.45): P("R06", 31.25, y)
    for q in ((33.2, 12.9, 90), (28.3, 12.9, 90), (18.7, 4.5, 90), (13.9, 12.7)): P("C06", *q)
    for y in (4.25, 3.55): P("C04", 16.4, y)
    P("SOD", 9.7, 13.1)
    for i in range(12): b.pad("top", 6.87, 8.9 + (i - 5.5) * .5, 1.35, .3, "USB_%d" % i)
    for y in (4.48, 13.32):
        for x, w in ((5.57, 2.1), (1.27, 1.8)): b.pad("top", x, y, w, 1.1, "SH", key="tin"); b.pad("bot", x, y, w, 1.1, "SH")
    b.keep["top"] += [(3.2, 8.9, 6.0, 9.4)]; b.grid(); q32 = [p for p in b.pads["top"] if p[5].startswith("Q32")]; hdr = [r for r in b.rings if r[4] != "#" and not r[4].endswith("i")]
    ang = lambda p: math.atan2(p[1] - 8.9, p[0] - 23.8); hs = sorted(hdr, key=ang); qs = sorted(q32, key=ang)
    for k, r in enumerate(hs):
        q = qs[round(k * 32 / 30) % 32]; b.wire(("*", r[0], r[1], r[4]), ("top", q[0], q[1], q[5]))
    for i, r in enumerate(r for r in b.rings if r[4].endswith("i")): b.wire(("*", r[0], r[1], r[4]), ("*", hdr[(3 + i * 5) % 30][0], hdr[(3 + i * 5) % 30][1], hdr[(3 + i * 5) % 30][4]))
    b.auto("top"); b.stitch(70)
    b.T("top", 36.2, 13.55, "PWR", .95); b.T("top", 14.4, 4.1, "L", 1.05); b.T("top", 34.2, 12.1, "RST", .95); b.C("top", 7.0, 3.4, .16)
    for y in (6.35, 11.6): b.L("top", [(28.0, y), (29.0, y)], .12)
    b.T("bot", 24.0, 9.2, "LGT8F328P", 2.1, L=13); b.T("bot", 24.0, 6.5, "NANO · USB-C · 5 V", 1.15); [b.T("bot", 3.81 + 2.54 * i, y, n[i], .98, L=0 if len(n[i]) < 3 else 1.75) for i in range(15) for n, y in ((A, 2.72), (D, 15.08))]
    return b
# ---------------------------------------------------------------- TMC2209 V985, 20,32 × 15,24: сверху — площадка теплоотвода с отверстиями
@board
def tmc():
    b = Board("tmc", -10.16, -7.62, 20.32, 15.24, 110, dict(pour="#141518", gap="#0a0b0c", trk="#1b1c20", tin="#cdd0d2", gold="#dcae55", silk="#efefec", via="#1a1b1e", hole="#060607", dark="#0b0c0e", fr4="#8f7f55"), 4, .16)
    up, dn = "DIR STEP CLK TX RX MS2 MS1 EN".split(), "GND VIO M1B M1A M2A M2B GND VM".split()
    for i in range(8):
        for y, n in ((6.35, up[i] + "u"), (-6.35, dn[i] + "d")): b.ring((i - 3.5) * 2.54, y, 1.0, 1.75, n, "gold")
    for x, y in ((9.1, 4.1), (6.65, 2.65), (9.1, 1.43)): b.ring(x, y, 1.05, 1.62, "ref%g" % y, "gold")
    b.B("top", -.5, -.2, 9.44, 8.49, "gold", .1, layer="under"); b.keep["top"].append((-.5, -.2, 9.9, 9.0))
    for i in range(5):
        for j in range(5): b.C("top", -.3 + (i - 2) * .6, -.1 + (j - 2) * .6, .15, "hole")
    for x in (-4.3, -3.4, 2.7, 3.6):
        for y in (-2.0, -.9, .2, 1.3, 2.4): b.C("top", x, y, .21, "tin"); b.C("top", x, y, .10, "hole")
    for x, y in ((-2.27, -3.5), (1.7, -3.3)):
        for d in (-.62, 0, .62): b.C("top", x + d, y, .30, "dark"); b.C("top", x + d, y, .17, "tin"); b.C("top", x + d, y, .09, "hole")
    b.T("top", -7.4, -.55, "V985", 1.62, -90, "gold", w=700, L=4.6); b.T("top", -9.3, -.2, "TMC2209", 1.45, -90, "gold", w=700, L=5.5); b.T("top", -9.05, 4.3, "DIR", 1.15, -90); b.T("top", -9.05, -4.35, "GND", 1.0, -90); b.T("top", 7.6, 4.8, "EN", 1.15, -90)
    b.part("TRIM", 7.6, -2.7, 0, scale=.86); P = lambda *q, **k: b.part(*q, side="bot", frame=True, **k); P("QFN", -.5, .1); P("R12", -5.6, -3.75); P("R12", 4.6, -3.75)
    for y in (-2.4, -1.2, 0): P("C06", 7.9, y)
    for y in (3.4, 2.1, .8): P("C06", -5.6, y)
    for x in (-2.6, .9): P("R06", x, 4.2)
    P("C06", 4.25, 3.4); P("R06", 4.25, 1.9); P("R06", -8.3, -.6, 90); P("C06", -8.3, 2.6, 90); b.B("bot", -.5, .1, 3.3, 3.3, "tin", .1, layer="under"); b.grid(.4, .34)
    ang = lambda p: math.atan2(p[1] - .1, p[0] + .5); qs = sorted((p for p in b.pads["bot"] if p[5].startswith("QFN")), key=ang); hs = sorted(b.rings, key=ang)
    for k, r in enumerate(hs): q = qs[round(k * 28 / len(hs)) % 28]; b.wire(("*", r[0], r[1], r[4]), ("bot", q[0], q[1], q[5]), .2)
    b.auto("bot"); b.auto("top"); b.stitch(26, .5, 1.2)
    for i, n in enumerate(up): b.T("bot", (i - 3.5) * 2.54, 5.05, n, .8)
    for i, n in enumerate(dn): b.T("bot", (i - 3.5) * 2.54, -5.05, n, .8)
    return b
# ---------------------------------------------------------------- MP1584, 22 × 17: вход слева, выход справа
@board
def mp():
    b = Board("mp", 0, 0, 22, 17, 90, dict(pour="#1f7a3d", gap="#0f5527", trk="#23874a", tin="#cfd2d3", gold="#d8a848", silk="#eef1ea", via="#1c7038", hole="#07260f", dark="#0f4d24", fr4="#8f7f55"), 8)
    for x, n in ((1.5, "I"), (20.5, "O")):
        for y, m in ((1.5, "-"), (4.05, "-"), (12.95, "+"), (15.5, "+")): b.ring(x, y, 1.0, 1.7, n + m, "tin"); [b.pad(k, x, y, 2.15, 2.15, n + m) for k in ("top", "bot")]
        for y in (2.78, 14.22): b.L("top", [(x - 1.32, y - 2.58), (x + 1.32, y - 2.58), (x + 1.32, y + 2.58), (x - 1.32, y + 2.58), (x - 1.32, y - 2.58)], .14)
    P = lambda *q: b.part(*q, frame=True); P("SOP8", 8.2, 9.9, 180); P("SMA", 8.1, 3.4); P("C12", 20.7, 8.5, 90); P("C12", 2.9, 8.5, 90); P("R06", 12.3, 15.0, 90); P("R06", 10.9, 15.0, 90); P("C06", 9.4, 15.0, 90); P("C06", 7.9, 15.0, 90); P("C06", 5.3, 15.0, 90); P("R06", 4.4, 5.4, 90)
    b.part("TRIM", 16.2, 14.35, 90, scale=.86); [b.pad("top", 15.7, 7.7 + s * 3.45, 3.1, 1.5, "L%d" % s) for s in (-1, 1)]; b.grid()
    g = {}; [g.setdefault(p[5], p) for p in b.pads["top"]]; T = lambda n: ("top", g[n][0], g[n][1], n); R = lambda x, y, n: ("*", x, y, n)
    for a, c, w in ((R(1.5, 12.95, "I+"), T("C124_1"), .9), (R(1.5, 4.05, "I-"), T("C124_0"), .9), (T("L-1"), T("SMA2_1"), .9), (T("L1"), R(20.5, 12.95, "O+"), .9), (R(20.5, 4.05, "O-"), T("C123_0"), .9)):
        b.wire(a, c, w) or b.wire(a, c, .4)
    b.auto("top"); b.stitch(46, .5, 1.1); b.T("top", 4.0, 1.75, "IN−", 1.25, anchor="start"); b.T("top", 3.0, 16.15, "IN+", .92, anchor="start"); b.T("top", 18.4, 1.75, "OUT−", 1.25, anchor="end"); b.T("top", 19.15, 16.2, "OUT+", .8, anchor="end", L=1.85); b.T("top", 13.2, 1.2, "MH", 1.2)
    for x, y, t in ((.72, 6.2, "−"), (.72, 10.8, "+"), (18.5, 3.55, "−"), (18.75, 12.4, "+")): b.C("top", x, y, .52, "silk", .12); b.T("top", x, y, t, .98)
    b.T("bot", 11, 11.5, "MP1584EN", 1.7); b.T("bot", 11, 8.6, "IN 4.5–28 V   OUT 0.8–20 V", .95); b.T("bot", 11, 6.4, "3 A MAX", 1.1); [b.T("bot", x, y, t, 1.2) for x, y, t in ((4.6, 1.8, "IN−"), (4.6, 15.2, "IN+"), (17.2, 1.8, "OUT−"), (17.2, 15.2, "OUT+"))]; return b
# ---------------------------------------------------------------- Estardyn 1,3″ OLED + энкодер, 64,5 × 34,5: центр 0,0
@board
def oled():
    b = Board("oled", -32.25, -17.25, 64.5, 34.5, 40, dict(pour="#0d4a80", gap="#083358", trk="#11558f", tin="#cfd2d3", gold="#d8a848", silk="#e9eef1", via="#0d487a", hole="#04182b", dark="#07294a", fr4="#8f7f55"), 6)
    nm = "CON SDA SCL PSH TRA TRB BAK GND VCC".split()
    for i, n in enumerate(nm): b.ring(-19.9 + 2.54 * i, 15.45, .92, 1.75, n, "gold"); b.T("top", -19.9 + 2.54 * i, 13.68, n, .98, L=1.85)
    b.L("top", [(-21.45, 14.15), (1.97, 14.15), (1.97, 16.75), (-21.45, 16.75), (-21.45, 14.15)], .13); gx, gy = -10.9, -.6
    for x in (-29.5, 29.5):
        for y in (-14.5, 14.5): b.ring(x, y, 3.2, 5.6, "#", "tin")
    b.L("top", [(gx - 17.6, gy - 11.9), (gx + 17.6, gy - 11.9), (gx + 17.6, gy + 11.9), (gx - 17.6, gy + 11.9), (gx - 17.6, gy - 11.9)], .2); P = lambda *q: b.part(*q, frame=True)
    for i in range(14): P("R06" if i % 3 == 1 else "C06", 8.5, 10.6 - i * 1.57)
    for i in range(5): P("R06" if i & 1 else "C06", -29.6, 4.4 - i * 1.6)
    P("S23", 11.9, 14.0)
    for x in (6.9, 8.6, 14.9, 16.5): P("C06", x, 14.5, 90)
    for x, y in ((13.4, 10.8), (13.4, 9.2), (13.4, -10.6), (13.4, -12.3)): P("R06", x, y)
    P("KEY", 21.2, 12.2); P("KEY", 21.2, -11.9); ex = 21.3
    for s in (-1, 1): [b.pad("top", ex + s * 8.0, t * 5.3, 3.3, 3.0, "EG") for t in (-1, 1)]; b.pad("top", ex, s * 7.9, 3.5, 2.1, "EG")
    for x, y in ((-8.2, 2.6), (-8.2, -2.2), (8.2, 2.8), (8.2, .4), (8.2, -2.0)): b.pad("top", ex + x, y, 1.8, 1.15, "E%g%g" % (x, y))
    for i in range(30): b.pad("bot", gx + (i - 14.5) * .7, -11.0, .35, 2.2, "FX_%d" % i)
    b.keep["top"] += [(gx, gy, 34.4, 23.0), (ex, 0, 12.6, 12.6), (-10.2, -16.4, 21.5, 3.4)]; b.keep["bot"] += [(-10.2, -16.4, 21.5, 3.4)]; b.grid(); g = {}; [g.setdefault(p[5], p) for p in b.pads["top"]]; T = lambda n: ("top", g[n][0], g[n][1], n); R = lambda i: ("*", -19.9 + 2.54 * i, 15.45, nm[i])
    keys = [k for k in g if k.startswith("KEY")]
    for a, c in ((R(0), T(keys[2])), (R(6), T(keys[0])), (R(3), T("E8.22.8")), (R(4), T("E-8.22.6")), (R(5), T("E-8.2-2.2"))): b.wire(a, c, .3)
    for i in range(14): n = [k for k in g if k.split("_")[0] in ("R06%d" % (i + 1), "C06%d" % (i + 1))]; b.wire(T(n[0]), ("bot", gx + (i * 2 - 13.5) * .7, -11.0, "FX_%d" % (i * 2 + 1)), .22)
    b.auto("top"); b.stitch(150, .8, 2.0); b.T("top", 21.0, 15.55, "BACK", 2.35, w=600, L=7.6); b.T("top", 20.9, -15.0, "CONFIRM", 2.2, w=600, L=11.6)
    b.T("bot", 12, 2, "1.3″ OLED  128 × 64", 2.2); b.T("bot", 12, -1.6, "SH1106 · I²C · EC11", 1.6); [b.T("bot", -19.9 + 2.54 * i, 13.3, n, .98, L=1.85) for i, n in enumerate(nm)]; return b
# ---------------------------------------------------------------- макетка 28 × 13, вырезанная из платы 6 × 8 см: лужёные площадки с двух сторон
@board
def perf():
    b = Board("perf", -43.3, -17, 73.3, 34, 40, dict(pour="#1c7a3c", gap="#1c7a3c", trk="#1c7a3c", tin="#cfd2d0", gold="#d9b35c", silk="#eef1ea", via="#1c7a3c", hole="#5c5234", dark="#14602e", fr4="#8f7f55")); scr = [(0, 12), (26, 12), (26, 0)]
    for j in range(-1, 27):
        for k in range(13):
            if all(max(abs(j - a), abs(k - c)) > 0 for a, c in scr): b.ring(-38.59 + 2.54 * j, -15.24 + 2.54 * k, 1.0, 1.95, "p", "tin")
    b.grid(); return b
# ---------------------------------------------------------------- маркировка корпусов: прозрачный фон, лазер по чёрному — серый
Q = "#8f9294"; t = lambda x, y, s, x_, w=600, c=Q, a="middle", e="": '<text x="%g" y="%g" font-size="%g" font-weight="%d" text-anchor="%s" fill="%s"%s>%s</text>' % (x, y, s, w, a, c, e, x_)
def ecap():
    # развёртка рукава 19,8 × 9,43: полоса минуса, крупный номинал, 105 °C; x — по окружности от вывода «+» (угол 0 — минус)
    w, h = 19.8, 9.43; o = '<rect width="%g" height="%g" fill="#141d3f"/>' % (w, h); st = "".join('<rect x="%g" y="0" width="1.35" height="%g" fill="#c4cad6"/>' % (x - .675, h) + "".join('<rect x="%g" y="%g" width=".62" height="1.05" rx=".28" fill="#141d3f"/>' % (x - .31, .9 + 2.05 * k) for k in range(5)) for x in (0, w))
    V = lambda x, y, s, tx, ww=700, L=0: '<text transform="translate(%g %g) rotate(-90)" font-size="%g" font-weight="%d" fill="#d3d8e2" text-anchor="middle"%s>%s</text>' % (x, y, s, ww, ' textLength="%g" lengthAdjust="spacingAndGlyphs"' % L if L else "", tx)
    return w, h, o + st + V(5.3, 4.7, 1.9, "100µF 25V", L=7.6) + V(7.4, 4.7, 1.15, "105°C  LOW ESR", 500) + V(12.6, 4.7, 1.9, "100µF 25V", L=7.6) + V(14.7, 4.7, 1.15, "105°C  LOW ESR", 500)
MARKS = {"m-16m": (2.4, 1.5, t(1.2, 1.02, .78, "16.000", c="#5d6063")), "m-ch340": (8, 2.9, t(4, 1.25, 1.35, "CH340C") + t(4, 2.55, 1.0, "2518 C4A7", 500)), "m-lgt": (5.4, 4, t(2.7, 1.2, .98, "LGT8F328P") + t(2.7, 2.35, .86, "LQFP32", 500) + t(2.7, 3.45, .86, "2517 A9", 500)), "m-reg": (3.4, 1.6, t(1.7, 1.12, .95, "78L05")),
         "m-tmc": (4.2, 3.4, t(2.1, 1.05, .74, "TMC2209-LA") + t(2.1, 2.05, .66, "2616 A3880", 500) + t(2.1, 2.95, .66, "GERMANY", 500)), "m-mp1584": (4.2, 2.6, t(2.1, 1.1, .86, "MP1584EN", e=' textLength="3.7" lengthAdjust="spacingAndGlyphs"') + t(2.1, 2.3, .82, "2431 LF", 500)), "m-ss34": (2.6, 1.3, t(1.3, 1.0, 1.02, "SS34")), "m-4r7": (4.8, 2.4, t(2.4, 1.95, 2.2, "4R7", 700, "#9b9da0")),
         "m-r050": (4.6, 1.8, t(2.3, 1.4, 1.5, "R050", 700, "#3a3420")), "m-ecap": ecap(),
         "m-motor": (25.6, 25.6, '<circle cx="12.8" cy="12.8" r="12.75" fill="#e4e5e1"/>' + "".join(t(12.8, y, z, x, w, c) for y, z, x, w, c in ((6.7, 2.1, "STEP MOTOR", 700, "#1c6f39"), (11.3, 3.3, "28BYJ-48", 700, "#1c6f39"), (15.6, 2.7, "5V DC", 700, "#1c6f39"), (19.2, 1.7, "2604 1218", 400, "#33363a"), (22.3, 1.8, "RoHS", 700, "#b3261c"))))}
if __name__ == "__main__":
    from chrome import *
    pat = sys.argv[1:]; ch = Chrome(); pg = Page(ch, w=800, h=600); f = pathlib.Path(ch.dir) / "a.html"; out = H + "/../tex/"; os.makedirs(out, exist_ok=True)
    def shot(svg, w, h, path, clear=False): f.write_text('<!doctype html><meta charset=utf-8><style>html,body{margin:0%s}svg{display:block}</style>%s' % (";background:transparent" if clear else "", svg), encoding="utf-8"); pg.call("Emulation.setDeviceMetricsOverride", width=w, height=h, deviceScaleFactor=1, mobile=False); pg.go("file://%s" % f); time.sleep(.12); pg.shot(path)
    for n, fn in ALL.items():
        if pat and not any(n.startswith(p) for p in pat): continue
        t0 = time.time(); b = fn(); print("%-6s площадок %d + %d, дорожек %d + %d, отверстий %d, %.1f с" % (n, len(b.pads["top"]), len(b.pads["bot"]), len(b.tr["top"]), len(b.tr["bot"]), len(b.via), time.time() - t0), flush=True)
        for s in ("top", "bot"):
            for k in ("col", "met", "hgt"): shot(b.svg(s, k), round(b.w * b.px), round(b.h * b.px), "%s%s-%s.%s.png" % (out, n, s, k))
    pg.call("Emulation.setDefaultBackgroundColorOverride", color=dict(r=0, g=0, b=0, a=0))
    for n, (w, h, x) in MARKS.items():
        if pat and not any(n.startswith(p) for p in pat): continue
        z = 60 if w > 15 else 130; shot('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %g %g" width="%d" height="%d" font-family="Arial, Helvetica, sans-serif">%s</svg>' % (w, h, round(w * z), round(h * z), x), round(w * z), round(h * z), out + n + ".png", True)
    ch.close()
