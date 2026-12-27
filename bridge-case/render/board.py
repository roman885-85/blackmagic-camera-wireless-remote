#!/usr/bin/env python3
"""Плата моста (LCDwiki E32R28T): один список деталей → рисунок маски, доріжок і шовкографії (tex/*.png) та розстановка корпусів (parts.txt для board.cpp).
   Осі: x = від краю з антеною (0) до краю з USB-C (86), y = від краю P3/P4 (0) до краю microSD (50); вигляд на зворотний бік: x — праворуч, y — угору.
   Місця деталей зняті з креслення та зображення виробника; доріжки — умовні (власний трасувальник), щоб плата мала вигляд справжньої."""
import heapq, math, os, random, sys, time, pathlib
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H + "/../../tools/flash-wizard/test")
random.seed(7); PX = 40; W, L = 50.0, 86.0
at = lambda px, py: ((py - 213) / 16.99, (px - 528) / 16.98)      # з пікселів зображення виробника
parts = []                                                        # (тип, x, y, кут)
def add(k, px, py, r=0): x, y = at(px, py); parts.append((k, x, y, r))
for k, r, l in (("C08", 0, [(760, 364), (880, 1399), (978, 1399), (1216, 1427)]), ("C08", 90, [(1292, 1370)]),
    ("C06", 0, [(726, 370), (820, 987), (847, 987), (875, 987), (672, 1058), (1062, 1076), (1116, 1076), (712, 1185), (824, 1185), (848, 1405), (1010, 1393), (1216, 1493), (848, 1493)]),
    ("C06", 90, [(1017, 840), (861, 1062), (916, 1316), (618, 1394), (1287, 1404)]),
    ("R06", 90, [(1017, 758), (1017, 786), (1017, 813), (1017, 888), (1017, 915), (834, 946), (760, 991), (861, 1034), (861, 1089), (1240, 991), (1240, 1018), (1270, 1506)]),
    ("R06", 0, [(926, 1076), (953, 1076), (980, 1076), (1034, 1076), (1089, 1076), (685, 1185), (1067, 1181), (1067, 1236), (1190, 1163), (1183, 1423), (660, 1493), (746, 1493), (774, 1493), (820, 1493), (878, 1493), (1073, 1618)]),
    ("SOP8", 0, [(761.5, 1057)]), ("SOP16", 90, [(939.5, 1220.5)]), ("SSOP16", 90, [(669.5, 1297)]), ("SOT5", 90, [(930.5, 1394)]), ("SOT5", 180, [(1276.5, 1451.5)]),
    ("SOT3", 90, [(1240, 1160), (1141, 1428), (703, 1493)]), ("SOT3", 0, [(1118, 1180), (1118, 1242)]), ("SOD", 90, [(1015, 1484.5)]), ("LED", 90, [(953.5, 989)]),
    ("TACT", 0, [(755.5, 1618.5)]), ("TACTW", 0, [(1148.5, 1618.5)])):
    for p in l: add(k, *p, r)
fixed = [("ESP32", 13.05, 25.7, 0), ("USBC", 82.6, 25.0, 0), ("SD", 35.75, 39.9, 0), ("J4", 18.25, 2.55, 0), ("J4", 34.48, 2.55, 0), ("J4", 51.25, 47.45, 180), ("J2", 62.28, 44.65, 180), ("V2", 49.65, 2.85, 0)]
pads = []                                                          # (x, y, sx, sy, мережа чи "") — усі площадки
def pad(x, y, sx, sy, n=""): pads.append((x, y, sx, sy, n))
def rot(x, y, a): a = math.radians(a); return x * math.cos(a) - y * math.sin(a), x * math.sin(a) + y * math.cos(a)
def fp(k, x, y, r, l):
    for i, (px, py, sx, sy) in enumerate(l): a, b = rot(px, py, r); s = (sy, sx) if r % 180 == 90 else (sx, sy); pad(x + a, y + b, *s, "%s%d_%d" % (k, len(pads), i))
two = lambda n, p, o, sx, sy: [((i - (n - 1) / 2) * p, -o, sx, sy) for i in range(n)] + [(-(i - (n - 1) / 2) * p, o, sx, sy) for i in range(n)]
FP = {"R06": [(-.85, 0, .95, .95), (.85, 0, .95, .95)], "C06": [(-.85, 0, .95, .95), (.85, 0, .95, .95)], "C08": [(-1.05, 0, 1.15, 1.4), (1.05, 0, 1.15, 1.4)], "SOP8": two(4, 1.27, 2.75, .62, 1.75), "SOP16": two(8, 1.27, 2.75, .62, 1.75), "SSOP16": two(8, .65, 2.95, .42, 1.55),
      "SOT5": [(-.95, -1.25, .6, 1.0), (0, -1.25, .6, 1.0), (.95, -1.25, .6, 1.0), (.95, 1.25, .6, 1.0), (-.95, 1.25, .6, 1.0)], "SOT3": [(-.95, -1.1, .8, .9), (.95, -1.1, .8, .9), (0, 1.1, .8, .9)], "SOD": [(-1.7, 0, 1.0, 1.0), (1.7, 0, 1.0, 1.0)],
      "LED": [(a, b, 1.0, 1.6) for a, b in ((-1.65, -2.45), (0, -2.45), (1.65, -2.45), (1.65, 2.45), (0, 2.45), (-1.65, 2.45))], "TACT": [(a, b, .75, 1.5) for a in (-1.1, 1.1) for b in (-2.4, 2.4)]}; FP["TACTW"] = FP["TACT"]
for k, x, y, r in parts: fp(k, x, y, r, FP[k])
E0 = len(pads)
for i in range(14): pad(7.83 + 1.27 * i, 16.45, .9, 1.5, "EL%d" % i); pad(7.83 + 1.27 * i, 34.95, .9, 1.5, "ER%d" % i)
for i in range(10): pad(26.15, 19.97 + 1.27 * i, 1.5, .9, "EB%d" % i)
for n, cx in (("P4", 18.25), ("P3", 34.48)):
    for i in range(4): pad(cx - 1.875 + 1.25 * i, 5.45, .7, 1.6, "%s_%d" % (n, i + 1))
    for s in (-1, 1): pad(cx + s * 5.15, 2.55, 1.35, 3.1)
for i in range(4): pad(51.25 - 1.875 + 1.25 * i, 44.55, .7, 1.6, "UART_%d" % (i + 1))
for s in (-1, 1): pad(51.25 + s * 5.0, 47.4, 1.35, 3.1)
for i in range(2): pad(62.28 - .625 + 1.25 * i, 47.8, .7, 1.7, "BAT_%d" % (i + 1)); pad(49.65 - .625 + 1.25 * i, 4.9, .7, 1.5, "SPK_%d" % (i + 1))
for s in (-1, 1): pad(62.28 + s * 3.75, 44.3, 1.3, 3.0); pad(49.65 + s * 3.55, 2.4, 1.3, 3.0)
for i in range(9): pad(33.6 + 1.1 * i, 32.55, .7, 1.3, "SD_%d" % i)
for x, y in ((28.6, 33.4), (28.2, 43.0), (43.8, 33.4), (43.8, 43.0)): pad(x, y, 1.3, 1.6)
for i in range(12): pad(78.75, 25 + (i - 5.5) * .5, 1.3, .3, "USB_%d" % i)
for y in (20.65, 29.35): pad(79.6, y, 2.1, 1.05); pad(83.8, y, 1.8, 1.05)
holes = [(4, 4), (4, 46), (82, 4), (82, 46)]
# ---- трасувальник: A* на сітці 0,25 мм
G = .25; NX, NY = int(L / G) + 1, int(W / G) + 1; occ = [[None] * NX for _ in range(NY)]
def block(x, y, sx, sy, n):
    for j in range(max(0, math.ceil((y - sy / 2) / G)), min(NY - 1, math.floor((y + sy / 2) / G)) + 1):
        for i in range(max(0, math.ceil((x - sx / 2) / G)), min(NX - 1, math.floor((x + sx / 2) / G)) + 1): occ[j][i] = n if occ[j][i] in (None, n) else "#"
for j in range(NY):
    for i in range(NX):
        x, y = i * G, j * G
        if x < .7 or y < .7 or x > L - .7 or y > W - .7 or (x < 7.3 and 14.6 < y < 35.8) or any(math.hypot(x - a, y - b) < 3.0 for a, b in holes): occ[j][i] = "#"
for x, y, sx, sy, n in pads: block(x, y, sx + .45, sy + .45, n or "GND")
tracks, vias = [], []
def route(a, b, n, limit=60000):
    s = (round(a[0] / G), round(a[1] / G)); t = (round(b[0] / G), round(b[1] / G)); D = [(1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1)]; best = {}; q = [(0, 0, s, -1, None)]; prev = {}; c = 0
    ok = lambda i, j: 0 <= i < NX and 0 <= j < NY and occ[j][i] in (None,) + tuple(n)
    while q:
        f, g, p, d, fr = heapq.heappop(q)
        if (p, d) in prev: continue
        prev[(p, d)] = fr; c += 1
        if p == t or c > limit: break
        for k, (dx, dy) in enumerate(D):
            if d >= 0 and min((k - d) % 8, (d - k) % 8) > 1: continue
            w = (p[0] + dx, p[1] + dy)
            if not ok(*w) or (w, k) in prev: continue
            ng = g + (1.414 if dx and dy else 1) + (0 if k == d or d < 0 else 1.2); h = max(abs(w[0] - t[0]), abs(w[1] - t[1])) + .414 * min(abs(w[0] - t[0]), abs(w[1] - t[1])); heapq.heappush(q, (ng + h, ng, w, k, (p, d)))
    if p != t: return False
    path = []; k = (p, d)
    while k: path.append(k[0]); k = prev[k]
    path = path[::-1]; pts = [path[0]] + [path[i] for i in range(1, len(path) - 1) if (path[i][0] - path[i - 1][0], path[i][1] - path[i - 1][1]) != (path[i + 1][0] - path[i][0], path[i + 1][1] - path[i][1])] + [path[-1]]
    tracks.append(([a] + [(i * G, j * G) for i, j in pts[1:-1]] + [b], .25))
    for i, j in path:
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                if 0 <= i + dx < NX and 0 <= j + dy < NY and occ[j + dy][i + dx] is None: occ[j + dy][i + dx] = n[0]
    return True
P = {p[4]: (p[0], p[1]) for p in pads if p[4]}
want = [("P4_1", "EL2"), ("P4_2", "EL5"), ("P3_1", "EL12"), ("P3_2", "EL11"), ("P3_3", "EL10"), ("P3_4", "EL9")] + [("SD_%d" % i, "ER%d" % (13 - i)) for i in range(5)] + [("UART_1", "EB9"), ("UART_2", "EB8")]
names = list(P); sm = [n for n in names if n[0] in "RCSTL" and "_" in n]
for a, b in want: route(P[a], P[b], (a, b))
def near(n, k): x, y = P[n]; return sorted((m for m in sm if m.rsplit("_", 1)[0] != n.rsplit("_", 1)[0]), key=lambda m: math.hypot(P[m][0] - x, P[m][1] - y))[:k]
done = set()
for n in names:                                                    # решта: до найближчих сусідів або до перехідного отвору
    if n in done or n.startswith("E") and random.random() < .25: continue
    hit = False
    for m in near(n, 3):
        if m not in done and route(P[n], P[m], (n, m), 4000): done |= {n, m}; hit = True; break
    if hit and random.random() < .5: continue
    x, y = P[n]
    for _ in range(14):
        a = random.randrange(8) * 45; r = random.uniform(1.6, 6.5); vx, vy = round((x + r * math.cos(math.radians(a))) / G) * G, round((y + r * math.sin(math.radians(a))) / G) * G; i, j = int(vx / G), int(vy / G)
        if 1.5 < vx < L - 1.5 and 1.5 < vy < W - 1.5 and all(occ[min(NY - 1, j + dy)][min(NX - 1, i + dx)] is None for dx in range(-2, 3) for dy in range(-2, 3)) and route((x, y), (vx, vy), (n,), 3000): vias.append((vx, vy)); block(vx, vy, 1.0, 1.0, n); done.add(n); break
for _ in range(900):                                               # зшивка полігона землі
    x, y = random.uniform(1.4, L - 1.4), random.uniform(1.4, W - 1.4); i, j = int(x / G), int(y / G)
    if len(vias) < 190 and all(occ[min(NY - 1, max(0, j + dy))][min(NX - 1, max(0, i + dx))] is None for dx in range(-4, 5) for dy in range(-4, 5)) and all(math.hypot(x - a, y - b) > 2.4 for a, b in vias): vias.append((x, y))
print("деталей %d, площадок %d, доріжок %d, перехідних %d" % (len(parts) + len(fixed), len(pads), len(tracks), len(vias)))
open(H + "/parts.txt", "w").write("".join("%s %.3f %.3f %g\n" % p for p in parts + fixed))
# ---- рисунок
Y = lambda y: W - y
def art(kind):
    c = dict(col=dict(pour="#f59c0f", gap="#d47c00", trk="#f59c0f", tin="#c9cccd", silk="#f1f3ee", via="#e58d06", hole="#a85f00", mark="#f59c0f"), met=dict(pour="#000", gap="#000", trk="#000", tin="#fff", silk="#000", via="#000", hole="#000", mark="#000"), hgt=dict(pour="#8a8a8a", gap="#505050", trk="#8a8a8a", tin="#7a7a7a", silk="#a8a8a8", via="#8a8a8a", hole="#303030", mark="#8a8a8a"))[kind]
    o = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %g %g" width="%d" height="%d" font-family="Arial, Helvetica, sans-serif"><rect width="100%%" height="100%%" fill="%s"/>' % (L, W, L * PX, W * PX, c["pour"])]
    line = lambda p, w, col: '<polyline points="%s" fill="none" stroke="%s" stroke-width="%g" stroke-linecap="round" stroke-linejoin="round"/>' % (" ".join("%.3f,%.3f" % (x, Y(y)) for x, y in p), col, w)
    rect = lambda x, y, sx, sy, col, r=0.0: '<rect x="%.3f" y="%.3f" width="%.3f" height="%.3f" rx="%g" fill="%s"/>' % (x - sx / 2, Y(y) - sy / 2, sx, sy, r, col)
    o.append(rect(3.4, 25.2, 8.4, 21.6, c["gap"]))
    for p, w in tracks: o.append(line(p, w + .42, c["gap"]))
    for x, y in vias: o.append('<circle cx="%.3f" cy="%.3f" r=".46" fill="%s"/>' % (x, Y(y), c["gap"] if random.random() < .5 else c["pour"]))
    for x, y, sx, sy, n in pads: o.append(rect(x, y, sx + .5, sy + .5, c["gap"], .1))
    for p, w in tracks: o.append(line(p, w, c["trk"]))
    for x, y in vias: o.append('<circle cx="%.3f" cy="%.3f" r=".31" fill="%s"/><circle cx="%.3f" cy="%.3f" r=".13" fill="%s"/>' % (x, Y(y), c["via"], x, Y(y), c["hole"]))
    for x, y in holes: o.append('<circle cx="%g" cy="%g" r="2.7" fill="%s"/><circle cx="%g" cy="%g" r="2.42" fill="%s"/>' % (x, Y(y), c["gap"], x, Y(y), c["tin"]))
    for x, y, sx, sy, n in pads: o.append(rect(x, y, sx, sy, c["tin"], .06))
    s = c["silk"]; ln = lambda x0, y0, x1, y1, w=.13: '<path d="M%.3f %.3f L%.3f %.3f" stroke="%s" stroke-width="%g" stroke-linecap="round"/>' % (x0, Y(y0), x1, Y(y1), s, w)
    def tx(x, y, t, h, a, anchor="start", w=400, col=None, fam=None): return '<text transform="translate(%.3f %.3f) rotate(%g)" font-size="%g" font-weight="%d" text-anchor="%s" fill="%s"%s>%s</text>' % (x, Y(y), a, h, w, anchor, col or s, ' font-family="%s"' % fam if fam else "", t)
    def frame(x, y, sx, sy, g=.0):
        a, b = sx / 2, sy / 2; return "".join(ln(x + i * a, y + j * b, x + i * (a - min(a * .55, .8)), y + j * b) + ln(x + i * a, y + j * b, x + i * a, y + j * (b - min(b * .62, .8))) for i in (-1, 1) for j in (-1, 1))
    for k, x, y, r in parts:
        a, b = {"R06": (2.95, 1.45), "C06": (2.95, 1.45), "C08": (4.2, 2.0), "SOD": (0, 0)}.get(k, (0, 0))
        if a: o.append(frame(x, y, *((b, a) if r % 180 == 90 else (a, b))))
    m = "Menlo, monospace"
    for cx, l in ((18.25, ["3.3V", "IO35", "", "GND"]), (34.48, ["IO23(MOSI)", "IO19(MISO)", "IO18(SCK)", "IO27(CS)"])):
        for i, t in enumerate(l): o.append(tx(cx - 1.875 + 1.25 * i + .36, 6.75, t, 1.12, -90, fam=m))
        o.append(frame(cx, 2.75, 10.1, 5.2)); o.append('<path d="M%.2f %.2f l.35 -.6 h-.7 z" fill="%s"/>' % (cx - 2.95, Y(5.6), s))
    for i, t in enumerate(["RXD", "TXD", "GND", "5V"]): o.append(tx(51.25 - 1.875 + 1.25 * i + .36, 43.3, t, 1.12, -90, "end", fam=m))
    o.append(frame(51.25, 47.2, 10.1, 5.0)); o.append(frame(62.28, 45.0, 8.0, 5.2)); o.append(frame(49.65, 2.6, 8.2, 4.2))
    def tag(x, y, t, a, w): return '<rect x="%.3f" y="%.3f" width="%g" height="1.75" fill="%s" transform="rotate(%g %.3f %.3f)"/>' % (x - w / 2, Y(y) - .875, w, s, a, x, Y(y)) + tx(x + (-.52 if a == -90 else 0) * -1, y - (.52 if a == 0 else -.52 if a == 180 else 0), t, 1.45, a, "middle", 700, c["mark"])
    o += [tag(29.2, 6.6, "SPI", 0, 2.9), tag(49.65, 6.6, "SPEAKER", 0, 7.2), tag(51.25, 39.4, "UART", 180, 4.1), tag(62.28, 40.6, "BAT", 0, 4.0), tag(79.4, 13.4, "RESET", -90, 5.0), tag(79.4, 36.55, "BOOT", -90, 5.0)]
    o += [tx(25.9, 39.4, '2.8" LCD Display', 2.75, 180, "start", 700), tx(25.9, 42.3, "ESP32-32E 240x320", 2.1, 180, "start", 700), tx(25.9, 44.35, "Resistance Touch", 1.65, 180, "start", 700), tx(60.0, 48.9, "+", 1.9, -90, "middle"), tx(64.6, 48.9, "−", 1.9, -90, "middle")]
    for x, y in ((56.9, 18.6), (66.6, 5.6), (52.6, 16.6), (72.1, 21.9), (74.6, 45.4)): o.append('<circle cx="%g" cy="%g" r=".3" fill="%s"/>' % (x, Y(y), s))
    for k in range(3): o.append(rect(74.7, 22.0 + k * 1.02, 1.3, .8, c["tin"]))
    for x in (8.9, 77.1):
        for y in (.35, 49.65): o.append('<circle cx="%g" cy="%g" r=".72" fill="%s"/>' % (x, Y(y), c["tin"]))
    return "".join(o) + "</svg>"
def front(kind):                                                    # лицьовий бік: видно лише краї — маска, кріпильні отвори, ніжки USB
    c = dict(col=("#f59c0f", "#c9cccd", "#d47c00", "#8b5a10"), met=("#000", "#fff", "#000", "#000"), hgt=("#8a8a8a", "#7a7a7a", "#505050", "#303030"))[kind]
    o = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %g %g" width="%d" height="%d"><rect width="100%%" height="100%%" fill="%s"/>' % (L, W, L * PX, W * PX, c[0])
    for x, y in holes: o += '<circle cx="%g" cy="%g" r="2.7" fill="%s"/><circle cx="%g" cy="%g" r="2.42" fill="%s"/>' % (x, Y(y), c[2], x, Y(y), c[1])
    for y in (20.65, 29.35):
        for x, h in ((79.6, 2.1), (83.8, 1.6)): o += '<rect x="%g" y="%g" width="%g" height="1.1" rx=".55" fill="%s"/>' % (x - h / 2, Y(y) - .55, h, c[1])
    return o + "</svg>"
# ---- радіомодуль nRF24L01+ mini 12 × 18: осі як у моделі — контакти внизу (y = 0), антена вгорі
def radio(kind, back=False):
    c = dict(col=dict(m="#111214", t="#1d1f22", tin="#d9b25a", silk="#e9ebe8", v="#2a2c30"), met=dict(m="#000", t="#000", tin="#fff", silk="#000", v="#000"), hgt=dict(m="#707070", t="#8a8a8a", tin="#7c7c7c", silk="#a0a0a0", v="#606060"))[kind]
    o = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 12 18" width="1200" height="1800" font-family="Arial, Helvetica, sans-serif"><rect width="100%" height="100%" fill="' + c["m"] + '"/>'; X = lambda i: 1.555 + 1.27 * i; Q = lambda y: 18 - y
    pl = lambda pts, w, col: '<polyline points="%s" fill="none" stroke="%s" stroke-width="%g" stroke-linecap="round" stroke-linejoin="round"/>' % (" ".join("%g,%g" % (x, Q(y)) for x, y in pts), col, w)
    if not back:
        for p in ([(X(0), .8), (X(0), 3.2), (1.2, 4.0)], [(X(1), .8), (X(1), 2.0)], [(X(2), .8), (X(2), 1.6), (5.0, 2.6), (5.0, 4.0)], [(X(3), .8), (X(3), 2.2), (5.5, 2.4), (5.5, 4.0)], [(X(4), .8), (X(4), 2.0), (6.0, 2.8), (6.0, 4.0)], [(X(5), .8), (X(5), 1.8), (6.5, 3.0), (6.5, 4.0)], [(X(6), .8), (X(6), 3.4), (8.0, 5.0), (8.0, 5.0)], [(X(7), .8), (X(7), 2.2), (10.9, 3.4), (10.9, 5.2), (8.2, 5.5)], [(8.2, 6.4), (9.3, 5.7)], [(8.2, 7.0), (9.0, 8.3), (9.3, 8.3)], [(5.0, 8.0), (5.0, 9.4)], [(5.5, 8.0), (5.5, 9.0), (6.6, 9.6)], [(6.0, 8.0), (6.2, 9.2), (7.0, 9.6)], [(3.8, 5.0), (1.2, 5.0)], [(3.8, 6.5), (1.4, 6.4)], [(3.8, 7.0), (1.4, 8.2)], [(3.4, 10.0), (3.4, 12.2)]): o += pl(p, .22, c["t"])
        an = [(.72, 12.0), (.72, 17.3), (3.68, 17.3), (3.68, 14.6)]; x = 3.68
        for k in range(3): an += [(x + 1.15, 14.6), (x + 1.15, 17.3), (x + 2.3, 17.3), (x + 2.3, 14.6)]; x += 2.3
        o += pl(an + [(x + .85, 14.6), (x + .85, 17.3)], .55, c["tin"]).replace("round", "miter", 0) + pl([(3.68, 14.8), (3.68, 12.0)], .55, c["tin"])
        for px, py, r in ((7.1, 9.6, 0), (5.2, 9.7, 0), (3.2, 9.8, 0), (1.2, 8.4, 90), (1.2, 6.4, 90), (1.2, 4.4, 90), (7.0, 3.0, 90), (4.6, 2.6, 0), (2.6, 2.6, 0), (9.3, 4.2, 0), (9.2, 10.2, 0)):
            for s_ in (-.48, .48): a, b = (s_, 0) if not r else (0, s_); w, h = (.5, .62) if not r else (.62, .5); o += '<rect x="%g" y="%g" width="%g" height="%g" fill="%s"/>' % (px + a - w / 2, Q(py + b) - h / 2, w, h, c["tin"])
    else:
        for i, t in enumerate(["+3.3V", "GND", "CE", "CSN", "SCK", "MOSI", "MISO", "IRQ"]): o += '<text transform="translate(%g %g) rotate(-90) scale(1 -1)" font-size="1.15" font-weight="700" fill="%s">%s</text>' % (X(i) - .4, Q(1.9), c["silk"], t)
        o += '<text transform="translate(6 %g) scale(-1 1)" font-size="1.5" font-weight="700" text-anchor="middle" fill="%s">nRF24L01+</text>' % (Q(8.4), c["silk"])
    for x, y in ((2.4, 11.2), (6.4, 11.4), (10.9, 11.6), (10.9, 8.6), (.9, 10.6), (8.6, 2.0), (3.6, 3.4), (11.2, 6.6), (8.0, 11.4)): o += '<circle cx="%g" cy="%g" r=".28" fill="%s"/>' % (x, Q(y), c["v"])
    for i in range(8): o += '<rect x="%g" y="%g" width=".94" height="1.25" fill="%s"/><circle cx="%g" cy="%g" r=".52" fill="%s"/>' % (X(i) - .47, Q(1.15), c["tin"], X(i), Q(.9), c["tin"])
    return o + "</svg>"
# ---- модуль ESP32-WROOM-32E 25,5 × 18: x — від антени, y — упоперек; антена під чорною маскою
def esp(kind, back=False):
    c = dict(col=dict(m="#0e0f11", t="#17181b", a="#4b3d27", tin="#c9ccce", silk="#d9dad8"), met=dict(m="#000", t="#000", a="#000", tin="#fff", silk="#000"), hgt=dict(m="#707070", t="#8c8c8c", a="#a8a8a8", tin="#7a7a7a", silk="#a6a6a6"))[kind]
    o = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 25.5 18" width="2040" height="1440" font-family="Arial, Helvetica, sans-serif"><rect width="100%" height="100%" fill="' + c["m"] + '"/>'; Q = lambda y: 18 - y
    an = [(6.3, 2.0), (.95, 2.0), (.95, 6.1), (3.4, 6.1), (3.4, 7.8), (.95, 7.8), (.95, 9.5), (3.4, 9.5), (3.4, 11.2), (.95, 11.2), (.95, 12.9), (3.4, 12.9), (3.4, 14.6), (.95, 14.6), (.95, 16.3), (5.6, 16.3)]
    for p in (an, [(.95, 4.4), (6.3, 4.4)]): o += '<polyline points="%s" fill="none" stroke="%s" stroke-width=".5" stroke-linejoin="miter" stroke-linecap="square"%s/>' % (" ".join("%g,%g" % (x, Q(y)) for x, y in p), c["a"], ' opacity=".55"' if back else "")
    for i in range(14):
        for y in (.55, 17.45): o += '<rect x="%g" y="%g" width=".9" height="1.1" fill="%s"/>' % (15.785 + (i - 6.5) * 1.27 - .45, Q(y) - .55, c["tin"])
    for i in range(10): o += '<rect x="24.4" y="%g" width="1.1" height=".9" fill="%s"/>' % (Q(8.985 + (i - 4.5) * 1.27) - .45, c["tin"])
    return o + "</svg>"
# ---- написи на корпусах: прозорий фон
marks = {"m-esp": (11.0, 10.6, '<g fill="#5b5751"><text x="0" y="2.0" font-size="1.22" font-weight="700">ESP32-WROOM-32E</text><text x="0" y="4.0" font-size="1.05">Wi-Fi + Bluetooth  4 MB</text><text x="0" y="5.6" font-size=".95">FCC ID · IC · CMIIT ID</text><text x="0" y="7.0" font-size=".95">2.4 GHz  802.11 b/g/n</text><text x="0" y="9.4" font-size="1.9" font-weight="700">CE</text><text x="4.2" y="9.3" font-size="1.05">M4N4XX</text></g>'),
    "m-ch340": (8.4, 2.6, '<g fill="#8f9294" text-anchor="middle"><text x="4.2" y="1.05" font-size="1.2" font-weight="700">CH340C</text><text x="4.2" y="2.3" font-size=".95">52A4 B317</text></g>'), "m-xpt": (4.4, 2.6, '<g fill="#8f9294" text-anchor="middle"><text x="2.2" y="1.05" font-size=".98" font-weight="700">XPT2046</text><text x="2.2" y="2.2" font-size=".78">2431A</text></g>'),
    "m-8002": (4.2, 2.6, '<g fill="#8f9294" text-anchor="middle"><text x="2.1" y="1.1" font-size="1.0" font-weight="700">FM8002E</text><text x="2.1" y="2.25" font-size=".8">2428</text></g>'), "m-s1": (2.2, .9, '<text x="1.1" y=".72" font-size=".8" text-anchor="middle" fill="#85888a">54H33</text>'), "m-s2": (2.2, .9, '<text x="1.1" y=".72" font-size=".8" text-anchor="middle" fill="#85888a">57b8</text>'), "m-s3": (2.2, .9, '<text x="1.1" y=".72" font-size=".8" text-anchor="middle" fill="#85888a">J1Y</text>'),
    "m-si24": (3.0, 2.6, '<g fill="#8d9092" text-anchor="middle"><text x="1.5" y=".95" font-size=".8" font-weight="700">Si24R1</text><text x="1.5" y="1.95" font-size=".66">2417E</text></g>'), "m-xtal": (2.2, .8, '<text x="1.1" y=".62" font-size=".66" text-anchor="middle" fill="#6d6f70">16.000</text>'),
    "m-usd": (6.4, 1.4, '<text x="3.2" y="1.1" font-size="1.2" text-anchor="middle" fill="#9a9c9d" font-weight="700">microSD</text>')}
for t in ("103", "472", "102", "510", "000", "101"): marks["r-" + t] = (1.0, .56, '<text x=".5" y=".47" font-size=".52" text-anchor="middle" fill="#e6e6e2">%s</text>' % t)
if __name__ == "__main__":
    from chrome import *
    ch = Chrome(); pg = Page(ch, w=int(L * PX), h=int(W * PX)); st = random.getstate()
    for n, fn in (("back", art), ("front", front)):
        for k in ("col", "met", "hgt"):
            random.setstate(st); f = pathlib.Path(ch.dir) / "a.html"; f.write_text('<!doctype html><meta charset=utf-8><style>body{margin:0}svg{display:block}</style>' + fn(k), encoding="utf-8"); pg.go("file://%s" % f); time.sleep(.3); pg.shot("%s/tex/board-%s.%s.png" % (H, n, k))
    pg.close(); pg = Page(ch, w=1200, h=1800)
    for n, bk in (("front", False), ("back", True)):
        for k in ("col", "met", "hgt"): f = pathlib.Path(ch.dir) / "a.html"; f.write_text('<!doctype html><meta charset=utf-8><style>body{margin:0}svg{display:block}</style>' + radio(k, bk), encoding="utf-8"); pg.go("file://%s" % f); time.sleep(.1); pg.shot("%s/tex/radio-%s.%s.png" % (H, n, k))
    pg.close(); pg = Page(ch, w=2040, h=1440)
    for n, bk in (("front", False), ("back", True)):
        for k in ("col", "met", "hgt"): f = pathlib.Path(ch.dir) / "a.html"; f.write_text('<!doctype html><meta charset=utf-8><style>body{margin:0}svg{display:block}</style>' + esp(k, bk), encoding="utf-8"); pg.go("file://%s" % f); time.sleep(.1); pg.shot("%s/tex/esp-%s.%s.png" % (H, n, k))
    pg.close(); pg = Page(ch, w=1100, h=800); pg.call("Emulation.setDefaultBackgroundColorOverride", color=dict(r=0, g=0, b=0, a=0))
    for n, (w, h, x) in marks.items(): z = 100 if w > 5 else 220; f = pathlib.Path(ch.dir) / "a.html"; f.write_text('<!doctype html><meta charset=utf-8><style>html,body{margin:0;background:transparent}svg{display:block}</style><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %g %g" width="%d" height="%d" font-family="Arial, Helvetica, sans-serif">%s</svg>' % (w, h, w * z, h * z, x), encoding="utf-8"); pg.call("Emulation.setDeviceMetricsOverride", width=int(w * z), height=int(h * z), deviceScaleFactor=1, mobile=False); pg.go("file://%s" % f); time.sleep(.05); pg.shot("%s/tex/%s.png" % (H, n))
    ch.close()
