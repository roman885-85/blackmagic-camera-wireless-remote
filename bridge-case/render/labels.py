#!/usr/bin/env python3
"""Підписи поверх знімків моста (укр. / англ.): точки задано в міліметрах моделі, місце на кадрі — з камери знімка (<ім’я>.json).
   Номери й назви деталей — лише з ../parts.py. bridge-swivel-angles складається з чотирьох знімків (0, 45, 90, 120°).
   python3 -B labels.py <тека знімків> <тека виводу> <uk|en> [імена…]        малює headless Chrome (tools/flash-wizard/test/chrome.py)"""
import json, math, os, pathlib, sys, time
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H + "/../../tools/flash-wizard/test", H + "/.."]
import parts as BP
C = {"mosi": "#2b5fd0", "miso": "#7a45c4", "sck": "#d99a00", "csn": "#1f8f48", "v33": "#d8231f", "ce": "#d8231f", "gnd": "#17181a", "irq": "#8b9096"}
PADS = ["v33", "gnd", "ce", "csn", "sck", "mosi", "miso", "irq"]; NAME = dict(v33="+3.3V", gnd="GND", ce="CE", csn="CSN", sck="SCK", mosi="MOSI", miso="MISO", irq="IRQ")
P4X = {"v33": 16.36, "irq": 17.61, "gnd": 20.11}; P3X = {"mosi": 32.59, "miso": 33.84, "sck": 35.09, "csn": 36.34}; RX, RY = 20.6, -31.0        # ті самі числа, що в scenes.py
W = dict(uk=dict(t="Радіомодуль nRF24L01+ до плати моста", a="Плата моста", b="Модуль", c="Провід", red="червоний", blk="чорний", grn="зелений", yel="жовтий", blu="синій", vio="фіолетовий", gry="сірий, можна не ставити",
                 cap="Конденсатор 10–47 мкФ на самому модулі: «+» — до +3.3V, бік зі смугою (мінус) — до GND.", jmp="Перемичка на модулі: CE з’єднано з +3.3V.", v5="Живлення лише 3,3 В. Від 5 В модуль згорить.", sd="Картку microSD у плату не вставляти: у неї ті самі лінії.",
                 ant="антена модуля", eant=("антена", "ESP32"), ce="CE — перемичка", cp="конденсатор", st="смуга — мінус", p4="P4", p3="P3"),
         en=dict(t="nRF24L01+ radio module to the bridge board", a="Bridge board", b="Module", c="Wire", red="red", blk="black", grn="green", yel="yellow", blu="blue", vio="violet", gry="grey, optional",
                 cap="Capacitor 10–47 µF on the module itself: “+” to +3.3V, the striped side (minus) to GND.", jmp="Jumper on the module: CE is tied to +3.3V.", v5="3.3 V supply only. 5 V destroys the module.", sd="Keep the board’s microSD slot empty: the card uses the same lines.",
                 ant="module antenna", eant=("ESP32", "antenna"), ce="CE, jumper", cp="capacitor", st="stripe is minus", p4="P4", p3="P3"))
F = 'font-family="PT Sans, sans-serif"'


class Cam:
    def __init__(s, p, dx=0): s.j = json.load(open(p)); s.w, s.h = s.j["w"], s.j["h"]; s.k = s.h / 2 / math.tan(math.radians(s.j["cam"]) / 2); s.dx = dx        # dx — поле ліворуч від знімка
    def __call__(s, *p): d = [a - b for a, b in zip(p, s.j["eye"])]; q = [sum(a * b for a, b in zip(d, s.j[c])) for c in "ruf"]; return s.dx + s.w / 2 + s.k * q[0] / q[2], s.h / 2 - s.k * q[1] / q[2]


def img(src, n): return next(p for p in (src / (n + e) for e in (".png", ".jpg")) if p.exists())
def text(x, y, s, t, a="start", w=400, c="#22272b", halo=True): return '<text x="%.1f" y="%.1f" font-size="%g" font-weight="%d" text-anchor="%s" fill="%s"%s>%s</text>' % (x, y, s, w, a, c, ' stroke="#fff" stroke-width="7" stroke-linejoin="round" paint-order="stroke"' if halo else "", t)
def lead(x0, y0, x1, y1, c="#22272b"): return '<path d="M%.1f %.1fL%.1f %.1f" stroke="#fff" stroke-width="7" stroke-linecap="round"/><path d="M%.1f %.1fL%.1f %.1f" stroke="%s" stroke-width="2.6" stroke-linecap="round"/><circle cx="%.1f" cy="%.1f" r="5" fill="%s" stroke="#fff" stroke-width="2"/>' % (x0, y0, x1, y1, x0, y0, x1, y1, c, x0, y0, c)
def wrap(t, n):
    o, l = [], ""
    for w in t.split(" "):
        if len(l) + len(w) + 1 > n: o.append(l); l = w
        else: l = (l + " " + w).strip()
    return o + [l]


def tag(x, y, t): return '<rect x="%.0f" y="%.0f" width="66" height="44" rx="8" fill="#22272b"/>' % (x - 33, y - 22) + text(x, y + 11, 32, t, "middle", 700, "#fff", False)


def nrf(P, L, w, h):
    o = ""; pad = {k: P(RX + 1.555 + 1.27 * i, RY - .85, 1.6) for i, k in enumerate(PADS)}
    # роз’єми плати: лінія закінчується на корпусі вилки
    for k, q, dx, dy in (("p4", (15.2, 3.2, 5.0), -120, -8), ("p3", (37.6, 3.2, 5.0), 118, 40)): x, y = P(*q); o += lead(x, y, x + dx, y + dy) + tag(x + dx, y + dy, L[k])
    # антени, конденсатор
    x, y = P(RX + 6, RY - 15.5, 0); o += lead(x, y, x + 190, y + 22) + text(x + 202, y + 32, 30, L["ant"], "start", 700)
    x, y = P(2.0, 27, 1); o += lead(x, y, x - 96, y - 36) + text(x - 104, y - 50, 30, L["eant"][0], "end", 700) + text(x - 104, y - 16, 30, L["eant"][1], "end", 700)
    x, y = P(RX + 1.555 - 14.2, RY - 4.4, 6.4); o += lead(x, y, x - 4, y - 56) + text(x - 124, y - 98, 30, L["cp"], "start", 700) + text(x - 124, y - 66, 27, L["st"], "start", 400, "#4a5259")
    # три контакти, підписи яких закрито проводами
    x0, y0 = P(RX, RY - 9.5, 1)
    for i, k in enumerate(("v33", "gnd", "ce")): x, y = pad[k]; ty = y0 + 26 + 42 * i; o += lead(x, y, x0 - 34, ty - 10, C[k]) + text(x0 - 42, ty, 30, L["ce"] if k == "ce" else NAME[k], "end", 700, C[k])
    # таблиця праворуч унизу
    X, Y, R = 1010, h - 680, 54; rows = [("v33", "P4", "3.3V", "+3.3V + CE", L["red"]), ("gnd", "P4", "GND", "GND", L["blk"]), ("csn", "P3", "IO27 (CS)", "CSN", L["grn"]), ("sck", "P3", "IO18 (SCK)", "SCK", L["yel"]), ("mosi", "P3", "IO23 (MOSI)", "MOSI", L["blu"]), ("miso", "P3", "IO19 (MISO)", "MISO", L["vio"]), ("irq", "P4", "IO35", "IRQ", L["gry"])]
    o += text(X, Y - 64, 37, L["t"], w=700) + "".join(text(X + d, Y - 14, 26, t, w=700, c="#6b737b") for d, t in ((0, L["a"]), (330, L["b"]), (540, L["c"])))
    for i, (k, p, n, m, c) in enumerate(rows):
        y = Y + i * R; o += '<path d="M%d %d H%d" stroke="#c9ced3" stroke-width="1.6"/>' % (X, y, w - 30) + text(X, y + 38, 30, '<tspan font-weight="700">%s</tspan>  %s' % (p, n)) + text(X + 330, y + 38, 30, m, w=700) + '<path d="M%d %dh58" stroke="%s" stroke-width="14" stroke-linecap="round"/>' % (X + 548, y + 27, C[k]) + text(X + 630, y + 37, 28, c)
    y = Y + len(rows) * R; o += '<path d="M%d %d H%d" stroke="#c9ced3" stroke-width="1.6"/>' % (X, y, w - 30); y += 44
    for t, b in ((L["jmp"], 0), (L["cap"], 0), (L["v5"], 1), (L["sd"], 0)):
        for l in wrap(t, 64): o += text(X, y, 28, l, w=700 if b else 400, c="#b3160f" if b else "#22272b"); y += 34
        y += 10
    return o
def call(o, x, y, tx, ty, key, lang, side=1, n="", k=1.0):
    """виноска: кружок із номером і назва; side 1 — текст праворуч від кружка, −1 — ліворуч, 0 — під ним; k — розмір напису"""
    it = BP.I[key]; t = (it.uk if lang == "uk" else it.en) + ("\u00a0(%s)" % n if n else "")
    if k != 1: return big(o, x, y, tx, ty, it.n, t, side, k)
    r = 31; d = math.hypot(tx - x, ty - y) or 1; ex, ey = tx - (tx - x) * r / d, ty - (ty - y) * r / d
    o.append(lead(x, y, ex, ey) + '<circle cx="%.1f" cy="%.1f" r="%d" fill="#22272b" stroke="#fff" stroke-width="3"/>' % (tx, ty, r) + text(tx, ty + 10, 28 if len(it.n) < 3 else 25, it.n, "middle", 700, "#fff", False))
    o.append(text(tx + side * (r + 14), ty + 11, 32, t, "start" if side > 0 else "end", 700) if side else text(tx, ty + r + 36, 32, t, "middle", 700))


def big(o, x, y, tx, ty, num, t, side, k):
    """те саме більшим кеглем; довгу назву — у два рядки"""
    r = 31 * k; d = math.hypot(tx - x, ty - y) or 1; ex, ey = tx - (tx - x) * r / d, ty - (ty - y) * r / d; q = wrap(t, 21); f = 32 * k
    o.append(lead(x, y, ex, ey) + '<circle cx="%.1f" cy="%.1f" r="%.1f" fill="#22272b" stroke="#fff" stroke-width="3"/>' % (tx, ty, r) + text(tx, ty + 9.5 * k, (28 if len(num) < 3 else 25) * k, num, "middle", 700, "#fff", False))
    for i, l in enumerate(q): o.append(text(tx + side * (r + 14 * k), ty + 11 * k + (i - (len(q) - 1) / 2) * f * 1.12, f, l, "start" if side > 0 else "end", 700))


def spot(P, *names):
    """центр видимої частини деталі на знімку"""
    q = [p for p in P.j["parts"] if p["n"] and any(p["name"] == n or p["name"].startswith(n + ".") for n in names)]; n = sum(p["n"] for p in q); assert n, names
    return P.dx + sum(p["x"] * p["n"] for p in q) / n, sum(p["y"] * p["n"] for p in q) / n


def explode(P, lang, w, h):
    """поворотний вузол: зверху вниз — так, як деталі надягають на болт"""
    o = []; X = 800; k = 1.6
    def c(x, y, tx, ty, key, n=""): call(o, x, y, tx, ty, key, lang, 1, n, k)
    for names, dx, dy, key in ((("гайка",), 40, 0, "B13"), (("ручка.b",), 120, 0, "B6"), (("шайба.b",), 45, 0, "B11")): x, y = spot(P, *names); c(x + dx, y + dy, X, y + dy - 20, key)
    x, y = spot(P, "зажим.1"); u, v = spot(P, "зажим.0"); m = (y + v) / 2 - 22; o.append(lead(u - 118, v - 88, 400, m + 50)); c(x - 90, y + 85, 400, m, "B5", "2")
    x, y = spot(P, "болт"); c(x + 40, y + 10, X, y + 10, "B12")
    x, y = spot(P, "кронштейн"); c(x + 375, y + 70, X, y + 128, "B4")
    x, y = spot(P, "крышка"); c(x - 60, y - 40, x + 292, y - 540, "B2")
    x, y = spot(P, "корпус"); c(x - 60, y + 420, x - 170, y + 790, "B1")
    return "".join(o)


def printed(P, lang, w, h):
    """поворотний вузол на друкованому кріпленні B21–B24: порядок той самий, що й зі сталевим"""
    o = []; D = P.dx; X = D + P.w + 50; k = 1.6
    def c(x, y, tx, ty, key, side=1, n=""): call(o, x, y, tx, ty, key, lang, side, n, k)
    for names, dx, key in ((("гайка",), 40, "B23"), (("ручка.b",), 120, "B6"), (("шайба.b",), 45, "B24")): x, y = spot(P, *names); c(x + dx, y, X, y - 10, key)
    x, y = spot(P, "зажим.1"); u, v = spot(P, "зажим.0"); m = (y + v) / 2 + 10; o.append(lead(u + 108, v + 10, X, m)); c(x + 125, y + 50, X, m, "B5", 1, "2")
    x, y = spot(P, "винтQ.0"); u, v = spot(P, "винтQ.1"); m = (y + v) / 2; o.append(lead(u - 40, v, D - 70, m)); c(x - 40, y, D - 70, m, "B21", -1, "2")
    x, y = spot(P, "прокладка"); c(D + 560, 1050, D + 330, 975, "B3", -1)
    x, y = spot(P, "кронштейн"); c(D + 690, 1640, X, 1650, "B4"); x, y = spot(P, "болт"); c(x + 18, y + 24, X, y + 50, "B22")
    return "".join(o)


MARGIN = {"bridge-swivel-printed": (720, 740), "bridge-case-explode": (640, 760), "bridge-fixed-explode": (640, 0)}        # поля ліворуч і праворуч від знімка — під назви


def case(P, lang, w, h):
    """корпус розібрано: зверху вниз — так, як його складають; точки — у міліметрах моделі (зсуви деталей — як у scenes.py: вставка +20, плата +44, кришка +76)"""
    o = []; L, R = 560, P.dx + P.w + 40; k = 1.42
    def c(x, y, tx, ty, key, side, n=""): call(o, x, y, tx, ty, key, lang, side, n, k)
    def most(n): return max((p for p in P.j["parts"] if p["name"].startswith(n + ".")), key=lambda p: p["n"])["name"]
    x, y = spot(P, "винт16.2"); c(x + 14, y - 20, R, 150, "B8", 1, "4"); x, y = P(84, 14, 17.4 + 76); c(x, y, R, 470, "B2", 1); x, y = P(85.5, 20, 44 + 7); c(x, y, R, 800, "B15", 1)
    x, y = spot(P, "радио"); c(x + 40, y + 6, R, 1010, "B16", 1)
    x, y = spot(P, "конденсатор"); c(x + 26, y + 22, R, 1230, "B17", 1); x, y = spot(P, most("вставка")); c(x, y, R, 1480, "B9", 1, "4")
    x, y = spot(P, "вилка.P4"); c(x - 26, y + 6, L, 1010, "B18", -1, "2"); x, y = P(12, 46, 21); c(x, y, L, 1290, "B20", -1); x, y = P(.5, 14, 6); c(x, y, L, 1560, "B1", -1)
    return "".join(o)


def fixed(P, lang, w, h):
    """кріплення без повороту"""
    o = []; L = 560; k = 1.35
    def c(x, y, key, ty, n=""): call(o, x, y, L, ty, key, lang, -1, n, k)
    x, y = spot(P, "прокладка"); c(x, y - 60, "B3", 760); c(P.dx + 320, 1100, "B7", 980); x, y = spot(P, "шайба.0"); c(x - 18, y - 8, "B11", 1190, "2"); x, y = spot(P, "винтQ.0"); c(x - 42, y + 8, "B10", 1400, "2"); c(P.dx + 420, 1700, "B1", 1780)
    return "".join(o)


ANG = dict(uk=((0, "екран праворуч"), (45, "проміжне положення"), (90, "екран до оператора"), (120, "крайнє положення")), en=((0, "screen to the right"), (45, "in between"), (90, "screen to the operator"), (120, "end position")))
def angles(src, lang):
    """чотири знімки згори в ряд, під кожним кут"""
    W_, H_ = 2560, 980; cw = W_ / 4; o = ""
    for i, (a, t) in enumerate(ANG[lang]):
        o += '<svg x="%d" y="0" width="%d" height="825" viewBox="50 60 900 1160" preserveAspectRatio="xMidYMid slice"><image href="file://%s" width="1000" height="1240"/></svg>' % (i * cw, cw, img(src, "bridge-swivel-%d" % a))
        o += text(i * cw + cw / 2, 896, 74, "%d°" % a, "middle", 700, halo=False) + text(i * cw + cw / 2, 958, 46, t, "middle", 400, "#4a5259", False)
        if i: o += '<path d="M%d 60V930" stroke="#dfe3e6" stroke-width="2"/>' % (i * cw)
    return o, W_, H_
OUT = {"bridge-swivel-printed": "bridge-swivel-printed-parts", "bridge-nrf": "bridge-nrf-wiring", "bridge-swivel-explode": "bridge-swivel-parts", "bridge-case-explode": "bridge-case-parts", "bridge-fixed-explode": "bridge-fixed-parts"}        # знімок → ім’я підписаної картинки
PIC = {"bridge-nrf": lambda P, lang, w, h: nrf(P, W[lang], w, h), "bridge-swivel-explode": explode, "bridge-swivel-angles": None, "bridge-swivel-printed": printed, "bridge-case-explode": case, "bridge-fixed-explode": fixed}


if __name__ == "__main__":
    from chrome import *
    src, dst, lang = pathlib.Path(sys.argv[1]).resolve(), pathlib.Path(sys.argv[2]).resolve(), sys.argv[3]; dst.mkdir(parents=True, exist_ok=True); ch = Chrome(); pg = Page(ch, w=800, h=600)
    for n in sys.argv[4:] or PIC:
        f = pathlib.Path(ch.dir) / "l.html"
        if n == "bridge-swivel-angles": body, w, h = angles(src, lang)
        else: l, r = MARGIN.get(n, (0, 0)); P = Cam(src / (n + ".json"), l); w, h = l + P.w + r, P.h; body = '<image href="file://%s" x="%d" width="%d" height="%d"/>%s' % (img(src, n), l, P.w, h, PIC[n](P, lang, w, h))
        f.write_text('<!doctype html><meta charset=utf-8><style>body{margin:0;background:#fff}svg{display:block}</style><svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d" fill="none" %s>%s</svg>' % (w, h, w, h, F, body), encoding="utf-8")
        pg.call("Emulation.setDeviceMetricsOverride", width=w, height=h, deviceScaleFactor=1, mobile=False); pg.go("file://%s" % f); time.sleep(.8); pg.shot(str(dst / (OUT.get(n, n) + ".png"))); print("підписано:", n, lang)
    pg.close(); ch.close()
