# -*- coding: utf-8 -*-
# FZ-1 · рисунки заводських плат для креслень і документа № 8.
# Шари (мідь, маска, написи) — справжні, з kicad-cli (tools/export.py svg); доріжки з назвами кіл — з файлу плати .kicad_pcb;
# кольори кіл, корпуси деталей, виноски й розміри — свої. Усі координати — як у коробці (cad/control_box.scad), вигляд згори.
# Низ показано так, як його видно, коли плату перевернули НА СЕБЕ, через довгий край: лівий кінець (USB) лишається ліворуч.
import math, os, re, sys, zipfile
import xml.etree.ElementTree as ET
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__)); SB = os.path.normpath(os.path.join(HERE, "../../docs/sborka"))
for q in (SB, os.path.normpath(os.path.join(HERE, "../tools"))):
    if q not in sys.path: sys.path.insert(0, q)
import fz1_design as Z, kicad as KC
import fzdoc as F
from fzdoc import text, num, leader, esc, INK, GREY, LINE, OR
BOTH = bool(os.environ.get("FZ_BOTH"))                                             # креслення: обидві мови на одному аркуші
T = lambda uk, en: uk + " / " + en if BOTH else uk if F.LANG == "uk" else en
N = lambda v, k=2: ("%.*f" % (k, v)).rstrip("0").rstrip(".") if BOTH or F.LANG == "en" else ("%.*f" % (k, v)).rstrip("0").rstrip(".").replace(".", ",")
BRD = {n: __import__("board%d" % n).B for n in (1, 2)}; BW, BH = Z.X1 - Z.X0, Z.Y1 - Z.Y0; NAME = {1: "FZ-1-PCB-1-v1", 2: "FZ-1-PCB-2-v1"}

# колір, кола, назва — ті самі кольори, що на аркушах макетної плати (мотори — свої: синій там зайнятий STEP і DIR)
GRP = [("#ff7f0e", "+12V_IN +12V_F", "+12 В від гнізда до D1", "+12 V from the socket to D1"), ("#d62728", "+12V", "+12 В", "+12 V"), ("#e8a317", "+5V", "+5 В", "+5 V"), ("#a06cd5", "+3V3", "3,3 В", "3.3 V"), ("#7f868f", "GND", "мінус (GND)", "minus (GND)"),
       ("#1f6fd1", "STEP_Z DIR_Z STEP_F DIR_F", "STEP і DIR", "STEP and DIR"), ("#8c564b", "EN", "EN", "EN"), ("#139bb0", "UART_TX UART_RX", "UART", "UART"), ("#5b3fc4", "CE CSN SCK MOSI MISO R_CE R_CSN R_SCK R_MOSI", "радіо", "radio"),
       ("#d63384", "ENC_A ENC_B PSH BAK SDA SCL OK", "модуль OLED", "OLED module"), ("#30343a", "VSENSE", "контроль 12 В", "12 V monitor"), ("#17804a", "Z_1A Z_1B Z_2A Z_2B", "мотор ЗУМ", "ZOOM motor"), ("#6aa800", "F_1A F_1B F_2A F_2B", "мотор ФОКУС", "FOCUS motor")]
COL = {n: g[0] for g in GRP for n in g[1].split()}
assert set(COL) == set(Z.NETS), set(COL) ^ set(Z.NETS)


def mix(c, a, to="#ffffff"): p, q = ([int(h[i:i + 2], 16) for i in (1, 3, 5)] for h in (c, to)); return "#%02x%02x%02x" % tuple(round(u + (v - u) * a) for u, v in zip(p, q))
def xy(x, y): return x - Z.X0, Z.Y1 - y                                          # коробка → мм від лівого верхнього кута плати
n3 = lambda v: ("%.3f" % v).rstrip("0").rstrip(".") if "." in "%.3f" % v else "%.3f" % v


# ------------------------------------------------------------------ шари з KiCad
_L = {}
def layer(n, name):
    """→ (заливки [d], лінії {ширина: d}) у мм плати"""
    if (n, name) in _L: return _L[n, name]
    fill, line = [], {}
    def go(e, st):
        t = e.tag.split("}")[1]; st = e.get("style", st); tr = e.get("transform")
        if t in ("title", "desc", "text"): return
        if tr and not tr.startswith("translate(0 0) scale(1 1)"): assert all(q.tag.endswith("}text") for q in e), (name, tr); return
        if t in ("svg", "g"):
            for q in e: go(q, st)
            return
        if t == "path": d = re.sub(r"-?\d+\.\d+", lambda m: n3(float(m.group(0))), " ".join(e.get("d").split()))
        elif t == "circle": x, y, r = (float(e.get(k)) for k in ("cx", "cy", "r")); d = "M%s %sa%s %s 0 1 0 %s 0a%s %s 0 1 0 -%s 0z" % tuple(n3(v) for v in (x - r, y, r, r, 2 * r, r, r, 2 * r))
        else: raise ValueError("%s: %s" % (name, t))
        if "stroke:none" in st: fill.append(d); return
        assert "fill:none" in st, st; w = float(re.search(r"stroke-width:([\d.]+)", st).group(1)); m = re.match(r"M([\d.-]+) ([\d.-]+) (L.*)$", d); q = line.setdefault(w, [])
        if m and q and q[-1].endswith(" " + m.group(2)) and q[-1].rsplit("L", 1)[-1].strip() == m.group(1) + " " + m.group(2): q[-1] += m.group(3)      # відрізки одного штриха — однією лінією
        else: q.append(d)
    r = ET.parse(os.path.join(KC.WORK, "svg", "%d-%s.svg" % (n, name))).getroot(); go(r, ""); _L[n, name] = fill, {w: "".join(q) for w, q in line.items()}; return _L[n, name]


def draw(n, name, col, plus=0.0, op=1):                                           # шар одним кольором; plus — розширити лінії (біла облямівка)
    f, l = layer(n, name); o = "".join('<path d="%s"/>' % d for d in f); s = "".join('<path d="%s" stroke-width="%s"/>' % (d, n3(w + plus)) for w, d in sorted(l.items()))
    return '<g opacity="%g"><g fill="%s"%s>%s</g><g fill="none" stroke="%s" stroke-linecap="round" stroke-linejoin="round">%s</g></g>' % (op, col, ' stroke="%s" stroke-width="%s"' % (col, n3(plus)) if plus else "", o, col, s)


# ------------------------------------------------------------------ доріжки й перехідні отвори — з файлу плати
_B = {}
def routed(n):
    if n in _B: return _B[n]
    t = open(os.path.join(KC.KI, "fz1-pcb%d" % n, "fz1-pcb%d.kicad_pcb" % n), encoding="utf-8").read(); f = r"\s*\(%s ([-\d.]+) ([-\d.]+)\)"; b = lambda x, y: (float(x) - Z.KX, Z.KY - float(y))
    S = [(b(*q[:2]), b(*q[2:4]), float(q[4]), q[5][0], q[6].lstrip("/")) for q in re.findall(r"\(segment" + f % "start" + f % "end" + r'\s*\(width ([\d.]+)\)\s*\(layer "([FB])\.Cu"\)\s*\(net "([^"]*)"\)', t)]
    V = [(b(*q[:2]), float(q[2]), float(q[3]), q[4].lstrip("/")) for q in re.findall(r"\(via" + f % "at" + r'\s*\(size ([\d.]+)\)\s*\(drill ([\d.]+)\)\s*\(layers "F.Cu" "B.Cu"\)\s*\(net "([^"]*)"\)', t)]
    assert len(S) == len(re.findall(r"\(segment\b", t)) and len(V) == len(re.findall(r"\(via\b", t)), "доріжки: розібрано не все"; _B[n] = S, V; return _B[n]


def tracks(n, lay, a=.42):                                                        # доріжки кольорами кіл; GND лишається сірою, як і заливка
    o = {}
    for p, q, w, l, net in routed(n)[0]:
        if l == lay and net != "GND": u, v = xy(*p), xy(*q); o.setdefault((COL[net], w), []).append("M%s %sL%s %s" % tuple(n3(c) for c in u + v))
    return '<g fill="none" stroke-linecap="round" stroke-linejoin="round">' + "".join('<path d="%s" stroke="%s" stroke-width="%s"/>' % ("".join(d), mix(c, a), n3(w)) for (c, w), d in sorted(o.items())) + "</g>"


def rrect(a, grow=0, **k):                                                        # площадка: прямокутник із заокругленням і поворотом
    x, y = xy(a["x"], a["y"]); w, h = a["w"] + 2 * grow, a["h"] + 2 * grow; r = a["r"] + grow if a["r"] else 0; e = "".join(' %s="%s"' % (q.replace("_", "-"), v) for q, v in k.items())
    return '<rect x="%s" y="%s" width="%s" height="%s" rx="%s"%s%s/>' % (n3(x - w / 2), n3(y - h / 2), n3(w), n3(h), n3(min(r, w / 2, h / 2)), ' transform="rotate(%g %s %s)"' % (-a["rot"], n3(x), n3(y)) if a["rot"] % 180 else "", e)


def on(a, side): return a["layer"] == "*" or a["layer"] == ("F" if side == "top" else "B")
def dot(x, y, r, c, st=None, w=.08): x, y = xy(x, y); return '<circle cx="%s" cy="%s" r="%s" fill="%s"%s/>' % (n3(x), n3(y), n3(r), c, ' stroke="%s" stroke-width="%s"' % (st, n3(w)) if st else "")


def pads(n, side, by="net", col="#b9bec6", holes=True, only=None):                # площадки: кольором кола або одним кольором; отвори — білі
    o, h = [], []
    for a in BRD[n].pads:
        if only and a["ref"] not in only: continue
        if on(a, side): c = (COL[a["net"]] if a["net"] else "#ffffff") if by == "net" else col; o.append(rrect(a, fill=c, stroke=mix(c, .3, "#000000") if a["net"] or by != "net" else "#9aa0a8", stroke_width=".08"))
        if a["drill"] and holes: h.append(dot(a["x"], a["y"], a["drill"] / 2, "#fff", mix(COL[a["net"]], .3, "#000000") if a["net"] and by == "net" and on(a, side) else "#8a9099"))
    if n == 2 and not only:
        for (x, y), d, r, net in routed(2)[1]: c = COL[net]; o.append(dot(x, y, d / 2, mix(c, .15) if net != "GND" and by == "net" else "#a9afb7")); h.append(dot(x, y, r / 2, "#fff"))
    if holes and not only: h += [dot(x, y, r / 2, "#fff", "#8a9099") for _, _, x, y, r in BRD[n].bare]
    return "".join(o) + "".join(h)


def edge(fill="none", stroke=INK, w=.14):                                          # контур плати з трьома отворами
    r = 1.0; d = "M%g 0H%gA%g %g 0 0 1 %g %gV%gA%g %g 0 0 1 %g %gH%gA%g %g 0 0 1 0 %gV%gA%g %g 0 0 1 %g 0z" % (r, BW - r, r, r, BW, r, BH - r, r, r, BW - r, BH, r, r, r, BH - r, r, r, r, r)
    for _, x, y in Z.HOLES: x, y = xy(x, y); d += "M%g %ga1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0z" % (x - 1.6, y)
    return '<path d="%s" fill="%s" fill-rule="evenodd" stroke="%s" stroke-width="%s"/>' % (d, fill, stroke, n3(w))


def silk(n, side, col=INK, halo=.34):                                              # написи плати з білою облямівкою
    l = "F.SilkS" if side == "top" else "B.SilkS"; return (draw(n, l, "#ffffff", halo) if halo else "") + draw(n, l, col)


# ------------------------------------------------------------------ корпуси деталей
def bodies(n, side, refs, op=1.0, hot=()):
    """деталі refs з боку side; hot — обвести помаранчевим (ставляться зараз)"""
    o, B = [], BRD[n]
    for r in refs:
        p = B.parts[r]; k = p["fp"].split("_")[0]; x, y = xy(p["x"], p["y"]); h = r in hot; mk = lambda g, s: '<g opacity="%g">%s%s</g>' % (1 if h else op, g, s if h else "")
        if "to" in p:
            u, v = xy(*p["to"]); c = COL[B.net[(r, "1")]]; ln = '<path d="M%s %sL%s %s" stroke="%%s" stroke-width="%%s" stroke-linecap="round"/>' % tuple(n3(q) for q in (x, y, u, v)); L = math.hypot(u - x, v - y); a = [(x + (u - x) * t, y + (v - y) * t) for t in (1.0 / L, 1 - 1.0 / L)]
            o.append(mk(ln % ("#c9ccd1", ".6") + '<path d="M%s %sL%s %s" stroke="%s" stroke-width="1.12"/>' % (n3(a[0][0]), n3(a[0][1]), n3(a[1][0]), n3(a[1][1]), c), "")); continue
        if r in ("U1", "U2", "U3"):
            nano = r == "U1"; w, q = (43.2, 17.8) if nano else (20.32, 15.24); x0, y0 = x - (3.81 if nano else 1.27), y + (1.28 if nano else 1.27) - q; c = "#5a41b8" if nano else "#2c2f34"; pins = [a for a in B.pads if a["ref"] == r]
            g = '<rect x="%s" y="%s" width="%s" height="%s" rx=".5" fill="%s"/>' % (n3(x0), n3(y0), w, q, c)
            if nano: g += '<rect x="%s" y="%s" width="7.4" height="9" rx=".9" fill="#c9ccd1" stroke="#8a9099" stroke-width=".12"/><rect x="%s" y="%s" width="7" height="7" rx=".3" fill="#17181b" transform="rotate(45 %s %s)"/>' % (n3(x0 - .9), n3(y0 + 4.4), n3(x0 + 24), n3(y0 + 5.4), n3(x0 + 27.5), n3(y0 + 8.9))
            else: g += '<rect x="%s" y="%s" width="8.6" height="5.4" rx=".4" fill="#b8892b"/><circle cx="%s" cy="%s" r="1.3" fill="#c9ccd1"/>' % (n3(x0 + 5.6), n3(y0 + 4.9), n3(x0 + 17.6), n3(y0 + 11))
            g += "".join(dot(a["x"], a["y"], .62, "#e2c15a", "#6b5413", .1) for a in pins) + ("".join(dot(a[2], a[3], .62, "#e2c15a", "#6b5413", .1) for a in B.bare) if nano else ""); o.append(mk(g, '<rect x="%s" y="%s" width="%s" height="%s" rx=".9" fill="none" stroke="%s" stroke-width=".5"/>' % (n3(x0 - .5), n3(y0 - .5), n3(w + 1), n3(q + 1), OR))); continue
        L, W, H = Z.BODY["F1812" if k == "F1812H" else k]
        if k == "CP":
            a = math.radians(p["rot"]); mx, my = x + math.cos(a) * 3.15, y - math.sin(a) * 3.15; t = math.atan2(my - y, mx - x); e = [(x + 3.15 * math.cos(t + d), y + 3.15 * math.sin(t + d)) for d in (-.75, .75)]
            g = '<circle cx="%s" cy="%s" r="3.15" fill="#26407a"/><path d="M%s %sA3.15 3.15 0 0 1 %s %sz" fill="#dfe3ea"/>' % (n3(x), n3(y), n3(e[0][0]), n3(e[0][1]), n3(e[1][0]), n3(e[1][1])); o.append(mk(g, '<circle cx="%s" cy="%s" r="3.75" fill="none" stroke="%s" stroke-width=".5"/>' % (n3(x), n3(y), OR))); continue
        c = {"R1206": "#33363b", "C1206": "#b08a5e", "SMA": "#26282c", "F1812": "#5d7f3a", "F1812H": "#5d7f3a"}[k]; m = .55 if L < 4 else .9; r0 = lambda x0, w, f: '<rect x="%s" y="%s" width="%s" height="%s" fill="%s"/>' % (n3(x0), n3(y - W / 2), n3(w), n3(W), f)
        g = r0(x - L / 2, L, c) + (r0(x - L / 2, m, "#cfd2d7") + r0(x + L / 2 - m, m, "#cfd2d7") if k != "SMA" else r0(x - L / 2 + .45, .7, "#dfe3ea"))      # у діода — смужка катода (площадка 1)
        o.append(mk('<g transform="rotate(%g %s %s)">%s</g>' % (-p["rot"], n3(x), n3(y), g), '<rect x="%s" y="%s" width="%s" height="%s" rx=".5" fill="none" stroke="%s" stroke-width=".5" transform="rotate(%g %s %s)"/>' % (n3(x - L / 2 - .55), n3(y - W / 2 - .55), n3(L + 1.1), n3(W + 1.1), OR, -p["rot"], n3(x), n3(y))))
    return "".join(o)


# ------------------------------------------------------------------ рисунок на аркуші
class Plate(F.Fig):
    """плата на аркуші: k — масштаб (мм аркуша на мм плати); цілі виносок і розмірів — точки (x, y) у координатах коробки"""
    def __init__(s, n, side="top", k=3.0, pad=(0, 0, 0, 0), look="nets", under="", name=None):
        s.n, s.side, s.k, s.pad, s.name, s.crop, s.o, s.cam = n, side, k, pad, name or "плата %d, %s" % (n, side), (0, 0, 1, 1), [], None; s.iw, s.ih = BW * k, BH * k; s.W, s.H = s.iw + pad[0] + pad[2], s.ih + pad[1] + pad[3]; s.u = [under] if under else []
        cu = "F" if side == "top" else "B"; has = n == 2 or side == "bottom"
        if look == "nets": s.u += [edge("#ffffff" if has else "#f6f2e4", "none")] + ([draw(n, cu + ".Cu", "#d5d9df"), tracks(n, cu)] if has else []) + [pads(n, side), silk(n, side), edge()]
        elif look == "copper": s.u += [edge("#ffffff", "none"), draw(n, cu + ".Cu", "#e9a96b"), pads(n, side, "one", "#c9772a"), edge()]
        elif look == "silk": s.u += [edge("#ffffff" if has else "#f6f2e4", "none"), pads(n, side, "one", "#d5d9df"), silk(n, side, halo=0), edge()]
        elif look == "asm": s.u += [edge("#eef3ee" if has else "#f6f2e4", "none"), pads(n, side, "one", "#d0d4da"), silk(n, side, "#8b9199", 0), edge()]
        elif look == "bare": s.u += [edge("#ffffff", "none"), edge()]
    mm = property(lambda s: s.k)
    def at(s, t): return s.pad[0] + (t[0] - Z.X0) * s.k, s.pad[1] + ((Z.Y1 - t[1]) if s.side == "top" else (t[1] - Z.Y0)) * s.k
    def put(s, g): s.u.append(g); return s                                        # щось у координатах плати, під виносками
    def refs(s, L, fs=2.3, c="#fff", halo=0):                                     # позначення деталей — на їхніх корпусах
        for r in L: p = BRD[s.n].parts[r]; q = (p["x"], p["y"]) if "to" not in p else ((p["x"] + p["to"][0]) / 2, (p["y"] + p["to"][1]) / 2); x, y = s.at(q); v = p["rot"] % 180 == 90 and r[0] != "C" or "to" in p and abs(p["to"][0] - p["x"]) < .1; s.add(text(x + (fs * .35 if v else 0), y + (0 if v else fs * .35), r, fs, "middle", 700, c, halo=halo, rot=-90 if v else 0))
        return s
    def svg(s, cls="fig", style=""):
        f = "" if s.side == "top" else " translate(0 %g) scale(1 -1)" % BH; return '<svg class="%s" style="%s" width="%.2fmm" height="%.2fmm" viewBox="0 0 %.2f %.2f"><g transform="translate(%.3f %.3f) scale(%g)%s">%s</g>%s</svg>' % (cls, style, s.W, s.H, s.W, s.H, s.pad[0], s.pad[1], s.k, f, "".join(s.u), "".join(s.o))
    __str__ = svg


def legend(skip=(), wrap="1fr 1fr", fs=2.75):                                      # колір → назва кола
    return '<div style="display:grid;grid-template-columns:%s;gap:.7mm 4mm;font-size:%gmm">%s</div>' % (wrap, fs, "".join('<div style="display:grid;grid-template-columns:8mm 1fr;align-items:center"><span style="display:block;width:6.4mm;height:1.6mm;border-radius:1mm;background:%s"></span><span>%s</span></div>' % (c, esc(T(uk, en))) for c, ns, uk, en in GRP if not set(ns.split()) & set(skip)))


def group(n, ref, nums=None, m=.55):                                                # рамка навколо групи площадок → (рисунок, середина)
    q = [a for a in BRD[n].pads if a["ref"] == ref and (not nums or a["num"] in nums)]; assert q and (not nums or {a["num"] for a in q} == set(nums)), (ref, nums)
    x0, x1 = min(a["x"] - a["w"] / 2 for a in q) - m, max(a["x"] + a["w"] / 2 for a in q) + m; y0, y1 = min(a["y"] - a["h"] / 2 for a in q) - m, max(a["y"] + a["h"] / 2 for a in q) + m; x, y = xy(x0, y1)
    return '<rect x="%s" y="%s" width="%s" height="%s" rx="1" fill="%s" fill-opacity=".12" stroke="%s" stroke-width=".32"/>' % (n3(x), n3(y), n3(x1 - x0), n3(y1 - y0), OR, OR), ((x0 + x1) / 2, (y0 + y1) / 2), (x0, y0, x1, y1)
def pad(n, ref, name): return next((a["x"], a["y"]) for a in BRD[n].pads if a["ref"] == ref and a["num"] == name)


# ------------------------------------------------------------------ отвори — з файлу для фабрики
def drills(n):
    """[(файл, металізований, діаметр, [(x, y)…])] — читаємо саме той архів, який піде на фабрику; координати від лівого нижнього кута плати"""
    z = zipfile.ZipFile(os.path.join(KC.PCB, "fab", NAME[n] + "-gerber.zip")); o = []
    for f in sorted(z.namelist()):
        if not f.endswith(".drl"): continue
        t = z.read(f).decode(); D = {int(a): float(b) for a, b in re.findall(r"^T(\d+)C([\d.]+)", t, re.M)}; cur = None; H = {}; assert "METRIC" in t
        for l in t.split("%")[-1].split("\n") if "%" in t else []:
            m = re.match(r"T(\d+)$", l.strip()); q = re.match(r"X(-?[\d.]+)Y(-?[\d.]+)$", l.strip())
            if m: cur = int(m.group(1))
            elif q: H.setdefault(cur, []).append((float(q.group(1)), float(q.group(2))))
            elif l.strip() and not re.match(r"(G90|G05|M30|M95|FMAT.*)$", l.strip()): raise ValueError("%s: %s" % (f, l))
        o += [(f, "NPTH" not in f, D[k], v) for k, v in sorted(H.items(), key=lambda q: D[q[0]])]
    return o


# ------------------------------------------------------------------ аркуш схеми
def schematic(n, w, crop=None):
    """схема з KiCad, вписана в ширину w мм; crop = (x, y, ширина, висота) у мм аркуша A3"""
    t = open(os.path.join(KC.WORK, "svg", "fz1-pcb%d.svg" % n), encoding="utf-8").read(); vb = [float(v) for v in re.search(r'viewBox="([^"]+)"', t).group(1).split()]; c = crop or vb; b = t[t.index(">", t.index("<svg")) + 1:t.rindex("</svg>")]
    b = re.sub(r"<title>.*?</title>|<desc>.*?</desc>", "", b, flags=re.S); b = re.sub(r"<text\b.*?</text>", "", b, flags=re.S); b = re.sub(r"-?\d+\.\d{3,}", lambda m: n3(float(m.group(0))), re.sub(r"\s+", " ", b)).replace("> <", "><")
    return '<svg class="fig" width="%.2fmm" height="%.2fmm" viewBox="%g %g %g %g">%s</svg>' % (w, w * c[3] / c[2], *c, b)
