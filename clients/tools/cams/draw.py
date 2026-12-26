#!/usr/bin/env python3
"""Малюнки камер для шапки й картки «Камера»: власні, умовні (не фотографії виробника).
   python3 draw.py            → ../../web/cams/<id>.png (200 px) і ../../app/shared/res/cams/<id>.png (320 px)
   id — з бази моделей моста (src/camera_models.cpp). Хочете бачити свою камеру — покладіть туди своє фото з тим самим іменем.
   Растр робить Chrome без вікна (змінна CHROME — шлях до нього)."""
import math, os, subprocess, tempfile
from concurrent.futures import ThreadPoolExecutor
H = os.path.dirname(os.path.abspath(__file__)); C = os.path.normpath(os.path.join(H, "..", ".."))
CHROME = os.environ.get("CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
F, SD, T, LN = "#343941", "#23272d", "#4a505a", "#15181c"          # перед, бік, верх, контур
W = 320

def poly(p, fill, st=LN, w=1.6, x=""): return '<polygon points="%s" fill="%s" stroke="%s" stroke-width="%s" stroke-linejoin="round"%s/>' % (" ".join("%.1f,%.1f" % q for q in p), fill, st, w, x)
def rr(x, y, w, h, r, fill, st="none", sw=1): return '<rect x="%s" y="%s" width="%s" height="%s" rx="%s" fill="%s" stroke="%s" stroke-width="%s"/>' % (x, y, w, h, r, fill, st, sw)
def ci(x, y, r, fill, st="none", sw=1): return '<circle cx="%s" cy="%s" r="%s" fill="%s" stroke="%s" stroke-width="%s"/>' % (x, y, r, fill, st, sw)
def label(t, x, y, s=15, a="middle"): return '<text x="%s" y="%s" font-family="Helvetica,Arial,sans-serif" font-weight="700" font-size="%s" fill="#e9ecef" text-anchor="%s">%s</text>' % (x, y, s, a, t)
DEFS = ('<defs><linearGradient id="b" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#4b515b"/><stop offset="1" stop-color="#23272d"/></linearGradient>'
        '<linearGradient id="m" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#f3f5f7"/><stop offset="1" stop-color="#9aa1aa"/></linearGradient>'
        '<radialGradient id="g" cx=".4" cy=".35" r=".8"><stop offset="0" stop-color="#3f7f8c"/><stop offset=".55" stop-color="#1b2f38"/><stop offset="1" stop-color="#0c1114"/></radialGradient></defs>')

# ---- камера з руків’ям, вигляд спереду
def pocket(name, ring, hump, sensor):
    h = 214; o = []
    o.append('<path d="M34 46 Q36 %d 70 %d L%d %d Q160 %d %d %d L262 %d Q296 %d 298 58 L300 158 Q300 186 270 188 L104 190 Q98 204 74 206 L42 206 Q22 204 22 182 Z" fill="url(#b)" stroke="%s" stroke-width="2"/>'
             % (28, 26, 118, 26, 26 - 2 * hump, 206, 26, 26, 28, LN))
    o.append('<path d="M34 78 Q60 70 84 80 L92 184 Q88 198 72 198 L44 198 Q30 196 30 180 Z" fill="#1b1e23" opacity=".75"/>')
    for i in range(3): o.append(ci(52 + 17 * i, 50 - 3 * i, 5.2, "#15181c", "#6b727c", 1))
    o.append(ci(108, 58, 6.2, "#e5484d", LN)); o.append(rr(232, 40, 44, 7, 3, "#15181c")); o.append(rr(262, 58, 20, 6, 2, "#e5484d"))
    cx, cy = 180, 118
    o.append(ci(cx, cy, ring + 13, "#1a1d22", LN, 2)); o.append(ci(cx, cy, ring, "url(#m)", LN, 1.5)); o.append(ci(cx, cy, ring - 11, "#101316"))
    if sensor: o.append(rr(cx - 27, cy - 18, 54, 36, 3, "url(#g)", "#566069", 1))
    else: o.append(ci(cx, cy, ring - 17, "url(#g)", "#39424a", 1.5)); o.append('<ellipse cx="%s" cy="%s" rx="9" ry="5" fill="#cfeef2" opacity=".55" transform="rotate(-35 %s %s)"/>' % (cx - 11, cy - 13, cx - 11, cy - 13))
    for a in (45, 135, 225, 315): o.append(ci(round(cx + (ring - 5.5) * math.cos(math.radians(a)), 1), round(cy + (ring - 5.5) * math.sin(math.radians(a)), 1), 2, "#5b636d"))
    o.append(rr(258, 150, 32, 21, 3, "none", "#c9ced6", 1.4)); o.append(label(name, 274, 166))
    return o, h

# ---- корпус у проєкції: x — уздовж боку (від переду назад), y — угору, z — ширина переду
class Box:
    def __init__(s, k, ox, oy): s.k, s.ox, s.oy = k, ox, oy
    def p(s, x, y, z): return (s.ox + s.k * (x * .80 - z * .66), s.oy - s.k * (y + x * .20 + z * .24))
    def face(s, pts, fill, w=1.6): return poly([s.p(*q) for q in pts], fill, w=w)
    def side(s, x0, y0, x1, y1, fill, st=LN, w=1): return poly([s.p(x, y, 0) for x, y in ((x0, y0), (x1, y0), (x1, y1), (x0, y1))], fill, st, w)
    def front(s, zc, yc, r, fill, x=0, st=LN, w=1.4): return poly([s.p(x, yc + r * math.sin(t * math.pi / 24), zc + r * math.cos(t * math.pi / 24)) for t in range(48)], fill, st, w)
    def tube(s, zc, yc, r, x0, x1, body, cap):                       # циліндр уперед від переду
        o = [s.front(zc, yc, r, body, x0 + (x1 - x0) * i / 12, body, 1) for i in range(13)]
        return o + [s.front(zc, yc, r, cap, x1)]
def body(b, L, HH, Z, ch=6):
    """корпус L × HH × Z зі скошеними ребрами: бік, верх, перед"""
    return [b.face([(0, 0, 0), (L, 0, 0), (L, HH - ch, 0), (L - ch, HH, 0), (ch, HH, 0), (0, HH - ch, 0)], SD),
            b.face([(ch, HH, 0), (L - ch, HH, 0), (L - ch, HH, Z), (ch, HH, Z)], T),
            b.face([(0, 0, 0), (0, HH - ch, 0), (ch, HH, 0), (ch, HH, Z), (0, HH - ch, Z), (0, ch, Z), (0, 0, Z - ch)], F)]
def mount(b, z, y, r, big=0):
    o = [b.front(z, y, r + 7, "#1a1d22")]; o += b.tube(z, y, r, 0, -4 - big, "#7d858f", "url(#m)")
    return o + [b.front(z, y, r - 7, "#101316", -4 - big), b.front(z, y, r - 12, "url(#g)", -4 - big, "#39424a")]

def cube(name):
    b = Box(1.5, 146, 226); o = body(b, 104, 100, 92)
    o += [b.side(26, 42, 94, 84, "#0d2430", "#5b636d"), b.side(31, 68, 58, 79, "#2ec4b6", "none"), b.side(62, 68, 89, 79, "#3a5663", "none"), b.side(31, 48, 58, 62, "#3a5663", "none"), b.side(62, 48, 89, 62, "#3a5663", "none")]
    for i in range(5): o.append(b.side(36 + 11 * i, 22, 44 + 11 * i, 30, "#11151a", "#5b636d"))
    o.append(b.side(10, 14, 22, 26, "#e5484d")); o += mount(b, 46, 52, 36)
    x, y = b.p(82, 6, 0); o.append(label(name, round(x), round(y - 2), 15))
    for i in range(3): o.append(b.face([(20 + 26 * i, 100, 30), (32 + 26 * i, 100, 30), (32 + 26 * i, 100, 62), (20 + 26 * i, 100, 62)], "#2b3037", 1))
    return o, 240

def big(name, handle=False, lens=False, ant=False):
    b = Box(1.26, 138 if lens else 122, 262 if handle else 262 if ant else 204); L, HH, Z = 156, 98, 84; o = body(b, L, HH, Z, 10)
    o += [b.side(74, 40, 128, 78, "#dfe4e8", "#5b636d"), b.side(79, 60, 100, 73, "#8d96a0", "none"), b.side(79, 46, 122, 55, "#8d96a0", "none"), b.side(16, 52, 58, 84, "#1a1d22", "#5b636d"), b.side(24, 60, 38, 76, "#4a505a"), b.side(16, 20, 58, 34, "#1a1d22", "#5b636d"), b.side(44, 22, 56, 32, "#e5484d")]
    for i in range(4): o.append(b.side(74 + 14 * i, 20, 84 + 14 * i, 29, "#11151a", "#5b636d"))
    o.append(b.face([(30, HH, 26), (126, HH, 26), (126, HH, 58), (30, HH, 58)], "#9aa1aa", 1))
    if handle:
        a = [(28, HH, 42), (28, HH + 40, 42), (44, HH + 52, 42), (112, HH + 52, 42), (128, HH + 40, 42), (128, HH, 42)]
        for w, c in ((15, LN), (11, "#4a505a")): o.append('<polyline points="%s" fill="none" stroke="%s" stroke-width="%s" stroke-linejoin="round" stroke-linecap="butt"/>' % (" ".join("%.1f,%.1f" % b.p(*q) for q in a), c, w))
    if ant:
        for x in (112, 140):
            p, q = b.p(x, HH, 40), b.p(x, HH + 62, 40); o.append('<line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="%s" stroke-width="7" stroke-linecap="round"/>' % (*p, *q, "#2b3037"))
    if lens: o += b.tube(42, 50, 33, 0, -40, "#2f343b", "#4a505a") + b.tube(42, 50, 37, -40, -46, "#7d858f", "url(#m)") + [b.front(42, 50, 30, "#101316", -46), b.front(42, 50, 24, "url(#g)", -46, "#39424a")]
    else: o += mount(b, 42, 50, 36, 4)
    if name: x, y = b.p(150, 8, 0); o.append(label(name, round(x), round(y), 13, "end"))
    return o, 276 if handle or ant else 218

CAMS = {"p4k": lambda: pocket("4K", 44, 12, False), "p6k": lambda: pocket("6K", 52, 24, False), "cc6k": lambda: pocket("6K", 54, 8, True), "pyxis6k": lambda: cube("6K"), "pyxis12k": lambda: cube("12K"),
        "ump12k": lambda: big("12K"), "ump46g2": lambda: big("4.6K"), "ubg2": lambda: big("", handle=True, lens=True), "ucine": lambda: big("", ant=True)}
def shot(job):
    cid, w, h, svg, tmp = job; out = os.path.join(C, *(("app", "shared", "res", "cams") if w == W else ("web", "cams")), cid + ".png"); page = os.path.join(tmp, "%s-%d.html" % (cid, w))
    open(page, "w", encoding="utf-8").write('<!doctype html><meta charset="utf-8"><style>html,body{margin:0;background:#fff;overflow:hidden}svg{display:block}</style><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d">%s%s</svg>' % (W, h, w, round(h * w / W), DEFS, svg))
    subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1", "--user-data-dir=" + page + ".p", "--window-size=%d,%d" % (w, round(h * w / W)), "--screenshot=" + out, "file://" + page], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=60)
    return "%-9s %d px  %d Б" % (cid, w, os.path.getsize(out))
def main():
    with tempfile.TemporaryDirectory() as tmp, ThreadPoolExecutor(4) as ex:
        jobs = [(cid, w, h, "".join(o), tmp) for cid, (o, h) in ((k, f()) for k, f in CAMS.items()) for w in (320, 200)]
        for r in ex.map(shot, jobs): print(r)
if __name__ == "__main__": main()
