# -*- coding: utf-8 -*-
# FZ-1 · рисунки й таблиці, спільні для креслень (draw.py, обидві мови на одному аркуші) і документа № 8 (doc8.py, одна мова):
# креслення контуру зі свердловкою, розріз плати, корпуси деталей із позначеннями, місця проводів, таблиця деталей.
import math, re
import fig as G, fzdoc as F, fz1_design as Z, parts as K
from fzdoc import text, num, leader, esc, table, INK, GREY, LINE, OR
from fig import T, N, Plate, BRD

# 53 і 54: якщо їх ще не дописано до docs/sborka/parts.py — додаємо лише в пам'яті цієї збірки, з тими самими номерами й назвами
for _n, _k, _uk, _en in ((53, "pcb2", "Плата заводська двостороння", "Factory board, two-layer"), (54, "pcb1", "Плата заводська одностороння", "Factory board, single-sided")):
    if _n not in K.BYN: K.BYN[_n] = K.Item(_n, _k, "e", _uk, _en, "", dict(box=1)); print("parts.py: номера %d ще немає — узято з tools/docs" % _n)
    elif (K.BYN[_n].uk, K.BYN[_n].en) != (_uk, _en): print("УВАГА: у parts.py №%d — «%s / %s»" % (_n, K.BYN[_n].uk, K.BYN[_n].en))
    K.I[_k] = K.BYN[_n]; K.STEM[_k] = ("плат", "board")
PCB = {1: "pcb1", 2: "pcb2"}; SHORT = {1: "PCB-1", 2: "PCB-2"}
def nm(k): return T(K.I[k].uk, K.I[k].en) if k in K.I else T(*K.Q[k])
def C(key, t, side, q="", cap=None): return (key, t, side, q, cap or nm(key))      # виноска: номер і назва лише з parts.py
SMD = ("R1206", "C1206", "SMA", "F1812", "F1812H")
N1 = lambda v: ("%.1f" % v).replace(".", ",") if F.LANG == "uk" and not G.BOTH else "%.1f" % v
def refs(n, *kinds): return [r for r, p in BRD[n].parts.items() if p["fp"].split("_")[0] in kinds]

# ------------------------------------------------------------------ свердловка
SYM = ["plus", "x", "tri", "sq", "ring", "dia", "cross"]
def sym(kind, x, y, r=1.0, w=.2, c=INK):
    P = dict(plus="M%g 0H%gM0 %gV%g" % (-r, r, -r, r), x="M%g %gL%g %gM%g %gL%g %g" % (-r * .75, -r * .75, r * .75, r * .75, -r * .75, r * .75, r * .75, -r * .75), tri="M0 %gL%g %gH%gz" % (-r * 1.1, r, r * .7, -r), sq="M%g %gH%gV%gH%gz" % (-r * .85, -r * .85, r * .85, r * .85, -r * .85),
             ring="M%g 0a%g %g 0 1 0 %g 0a%g %g 0 1 0 %g 0z" % (-r * .8, r * .8, r * .8, r * 1.6, r * .8, r * .8, -r * 1.6), dia="M0 %gL%g 0L0 %gL%g 0z" % (-r * 1.15, r * 1.15, r * 1.15, -r * 1.15), cross="M%g 0H%gM0 %gV%g" % (-r * 1.6, r * 1.6, -r * 1.6, r * 1.6))
    return '<path transform="translate(%.2f %.2f)" d="%s" fill="none" stroke="%s" stroke-width="%g"/>' % (x, y, P[kind], c, w)


USE = {"U1": ("Nano", "Nano"), "U2": ("драйвери", "drivers"), "U3": ("драйвери", "drivers"), "X1": ("живлення 12 В", "12 V input"), "X2": ("MP1584", "MP1584"), "X3": ("радіомодуль", "radio module"), "X4": ("модуль OLED", "OLED module"), "X5": ("GX12", "GX12"), "X6": ("GX12", "GX12")}
def span(L):                                                                      # W1, W2, W3 → W1–W3
    o = []
    for r in L:
        a = o[-1] if o else None
        if a and re.match(r"[A-Z]\d+$", r) and a[-1][0] == r[0] and a[-1][1:].isdigit() and int(a[-1][1:]) + 1 == int(r[1:]): a.append(r)
        else: o.append([r])
    return [x for a in o for x in (["%s–%s" % (a[0], a[-1])] if len(a) > 2 else a)]
def holes(n):
    """[(символ, діаметр, скільки, металізовані, для чого, [точки в координатах коробки])] — з файлу свердловки, який іде на фабрику"""
    o = []; D = G.drills(n); ds = sorted({d for _, _, d, _ in D}); S = dict(zip(ds, [q for q in SYM if n == 2 or q not in ("plus", "x")][:len(ds) - 1] + ["cross"]))
    if n == 1: S = dict(zip(ds, ["tri", "ring", "dia", "cross"]))
    for f, pl, d, pts in D:
        Q = [(Z.X0 + x, Z.Y0 + y) for x, y in pts]; near = lambda x, y: any(math.hypot(x - a, y - b) < .02 for a, b in Q)
        rs = sorted([a["ref"] for a in BRD[n].pads if a["drill"] == d and near(a["x"], a["y"])] + [b[0] for b in BRD[n].bare if near(b[2], b[3])], key=lambda r: ("UXCFW".index(r[0]), int(r[1:]))); via = [v for v in (G.routed(n)[1] if n == 2 else []) if v[2] == d and near(*v[0])]; h = [q for q in Z.HOLES if near(q[1], q[2])]
        assert len(rs) + len(via) + len(h) == len(pts), (n, d, len(rs), len(via), len(h), len(pts)); w = []
        for r in rs:
            t = T(*USE[r]).split(" / ") if r in USE else [r]
            if t not in w: w.append(t)
        k = lambda i: ", ".join(span(dict.fromkeys(q[min(i, len(q) - 1)] for q in w))); what = (k(0) + (" / " + k(1) if G.BOTH and k(1) != k(0) else "")) if w else T("перехідні отвори", "vias") if via else T("кріплення плати, H1–H3", "board mounting, H1–H3"); o.append((S[d], d, len(pts), pl, what, Q))
    return sorted(o, key=lambda h: h[1])


def drill_table(n, w=None):
    H = holes(n); r = [('<svg width="4mm" height="4mm" viewBox="-2 -2 4 4">%s</svg>' % sym(s, 0, 0, 1.15 if s != "cross" else .95, .22), "Ø" + N1(d), str(c), T("так", "yes") if pl else T("ні", "no"), what) for s, d, c, pl, what, _ in H]
    return table(["", T("Діаметр", "Diameter") + ", " + T("мм", "mm"), T("К-сть", "Qty"), T("Металізація", "Plated"), T("Для чого", "Used for")], r + [("", "**%s**" % T("Разом", "Total"), "**%d**" % sum(h[2] for h in H), "", "")], w, "sm")


def fab(n, k=2.2, pad=(15, 13, 16, 14)):
    """контур, отвори кріплення, розміри й символи всіх отворів; вигляд згори"""
    s = Plate(n, "top", k, pad, "bare"); H = dict((h[0], (h[1], h[2])) for h in Z.HOLES)
    for sy, d, c, pl, what, Q in holes(n):
        for q in Q:
            x, y = s.at(q)
            if d < 3: s.add('<circle cx="%.2f" cy="%.2f" r="%.2f" fill="#e9ecf0" stroke="%s" stroke-width=".1"/>' % (x, y, d / 2 * k, GREY))
            s.add(sym(sy, x, y, .85 if d < .7 else 1.25 if d < 3 else 2.9, .16))
    y0, y1, x1 = s.pad[1] - 7, s.H - 5.5, s.W - s.pad[2] + 6.5
    s.dim((Z.X0, Z.Y1), H["H1"], y0, N(H["H1"][0] - Z.X0)); s.dim(H["H1"], H["H2"], y0, N(H["H2"][0] - H["H1"][0])); s.dim(H["H2"], (Z.X1, Z.Y1), y0, N(Z.X1 - H["H2"][0]))
    s.dim((Z.X0, Z.Y0), (Z.X1, Z.Y0), y1, N(G.BW)); s.dim((Z.X0, Z.Y0), (Z.X0, Z.Y1), 6, N(G.BH), "v")
    s.dim((Z.X1, Z.Y1), H["H2"], x1, N(Z.Y1 - H["H2"][1]), "v", side="r"); s.dim(H["H2"], H["H3"], x1, N(H["H2"][1] - H["H3"][1]), "v"); s.dim(H["H3"], (Z.X1, Z.Y0), x1, N(H["H3"][1] - Z.Y0), "v", side="r")
    for h, (a, b) in H.items(): x, y = s.at((a, b)); u = 1 if h == "H1" else -1; s.add(text(x + u * 5.2, y + (1 if h != "H3" else 1), h, 2.7, "start" if u > 0 else "end", 700, halo=.8))
    x, y = s.at((Z.X0, Z.Y0)); s.add(leader(x - 3.4, y + 4.2, x + .3 * k, y - .3 * k, False)); s.add(text(x - 4, y + 6.6, "R1 (×4)", 2.7, "middle")); return s


# ------------------------------------------------------------------ розріз: чим відрізняється отвір із металізацією
def section(n, w=88, lab=True):
    """умовний розріз через отвір із виводом; товщина міді й маски перебільшена"""
    B, H = 58.0, 34.0; t0, t1 = 11.5, 21.5; cu, mk, sk = 1.1, .8, .55; hx, hr, lr = 29.0, 4.2, 2.7; po = 9.2; COP, MSK, FR, SOL, LEAD = "#d98a3d", "#3f8f5a", "#e8dcae", "#b9c0c9", "#e2c15a"; o = []; R = lambda x, y, ww, h, c: o.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" fill="%s"/>' % (x, y, ww, h, c))
    for a, b in ((0, hx - hr), (hx + hr, B)): R(a, t0, b - a, t1 - t0, FR)
    def side(y, d, copper):                                                        # y — поверхня основи, d = −1 згори, +1 знизу
        q = lambda h0, h: (y + h0 if d > 0 else y - h0 - h)
        if copper:
            for a, b in ((0, 14), (hx - po, hx - hr), (hx + hr, hx + po), (46, B)): R(a, q(0, cu), b - a, cu, COP)
        for a, b in ((0, hx - po - 1), (hx + po + 1, B)):
            if copper: R(a, q(0, cu + mk), b - a, cu + mk, MSK)
        if copper:
            for a, b in ((0, 14), (46, B)): R(a, q(0, cu), b - a, cu, COP)
        R(3, q((cu + mk) if copper else 0, sk), 8, sk, INK if not copper else "#fff"); o.append('<rect x="3" y="%.2f" width="8" height="%.2f" fill="none" stroke="%s" stroke-width=".12"/>' % (q((cu + mk) if copper else 0, sk), sk, INK))
    side(t0, -1, n == 2); side(t1, 1, True)
    if n == 2: R(hx - hr, t0 - cu, .9, t1 - t0 + 2 * cu, COP); R(hx + hr - .9, t0 - cu, .9, t1 - t0 + 2 * cu, COP); R(hx - hr + .9, t0 - cu, 2 * hr - 1.8, t1 - t0 + 2 * cu, SOL)
    f = lambda y, d: o.append('<path d="M%.2f %.2fQ%.2f %.2f %.2f %.2fL%.2f %.2fQ%.2f %.2f %.2f %.2fz" fill="%s"/>' % (hx - po, y, hx - lr - .6, y + d * .6, hx - lr, y + d * 5, hx + lr, y + d * 5, hx + lr + .6, y + d * .6, hx + po, y, SOL))
    f(t1 + cu, 1)
    if n == 2: f(t0 - cu, -1)
    R(hx - lr, 1.0, 2 * lr, t1 + cu + 6.2 - 1, LEAD); L = []
    if lab:
        X = B + 2.5; L = [(t0 - (cu + mk if n == 2 else 0) - .3, 7.5, 5.5, T("написи", "marking")), ((t0 + t1) / 2, 40, 16.8, T("FR-4, 1,6 мм", "FR-4, 1.6 mm")), (t1 + cu / 2, 51, 23.6, T("мідь, 35 мкм", "copper, 35 µm")), (t1 + cu + mk / 2, 43, 28.2, T("маска", "solder mask"))]
        if n == 2: L.append((t0 - cu / 2, 51, 10.4, T("мідь, 35 мкм", "copper, 35 µm")))
        for y, x, ty, s in L: o.append('<path d="M%.2f %.2fL%.2f %.2fH%.2f" stroke="%s" stroke-width=".18" fill="none"/><circle cx="%.2f" cy="%.2f" r=".5" fill="%s"/>' % (x, y, B - .5 if x < B - 4 else B, ty, X - .4, INK, x, y, INK)); o.append(text(X, ty + .95, s, 2.8))
    W = B + (34 if lab else 0); return '<svg class="fig" width="%.1fmm" height="%.1fmm" viewBox="0 0 %.1f %.1f">%s</svg>' % (w, w * H / W, W, H, "".join(o))


# ------------------------------------------------------------------ аркуш «Креслення для виготовлення» — один на креслення і документ № 8
MODEL = ("Перевірено лише на моделі: жодної плати ще не виготовлено.", "Checked in the model only: no board has been made yet.")
def fab_body(n):
    mt = {1: (.5, .33), 2: (.3, .25)}[n]
    R = [(T("Матеріал", "Material"), "FR-4"), (T("Товщина плати", "Board thickness"), T("1,6 мм", "1.6 mm")), (T("Шарів міді", "Copper layers"), {2: "2", 1: T("1 (знизу)", "1 (bottom)")}[n]), (T("Товщина міді", "Copper weight"), T("35 мкм", "35 µm (1 oz)")), (T("Маска", "Solder mask"), {2: T("зелена, з обох боків", "green, both sides"), 1: T("зелена, лише знизу", "green, bottom only")}[n]), (T("Написи", "Silkscreen"), T("білі, з обох боків", "white, both sides")),
         (T("Покриття площадок", "Surface finish"), T("HASL без свинцю", "lead-free HASL")), (T("Перехідні отвори", "Vias"), T("закриті маскою", "tented")) if n == 2 else (T("Металізація отворів", "Plated holes"), T("немає", "none")), (T("Контур", "Outline"), T("фрезерування, ±0,2 мм, кути R1", "routed, ±0.2 mm, corners R1")), (T("Найвужча доріжка / проміжок", "Narrowest track / gap"), "%s / %s %s" % (N(mt[0]), N(mt[1]), T("мм", "mm")))]
    b = table(None, [("**%s**" % a, v) for a, v in R], ["50%", "50%"], "sm") + '<div style="margin-top:4mm">%s</div>' % section(n, 75) + F.cap(T("розріз, товщина міді й маски перебільшена", "section, copper and mask thickness exaggerated"))
    return F.cols("192.3mm 1fr", str(fab(n)) + F.cap("**%s**, %s. %s" % (T("2,2:1", "2.2:1") if not G.BOTH else "2,2:1", T("вигляд згори", "seen from above"), T("Розміри в міліметрах", "Dimensions in millimetres"))) + drill_table(n, [8, 34, 20, 34, 96] if G.BOTH else [8, 26, 18, 30, 110]), b + F.warn(T("Фабриці надсилають архів `%s-gerber.zip`; це креслення — для перевірки." % G.NAME[n], "The factory works from the archive `%s-gerber.zip`; this drawing is for checking." % G.NAME[n])) + F.p(T(*MODEL)), gap=5)


# ------------------------------------------------------------------ складання: корпуси деталей і місця проводів
def parts_fig(n, side, k, hot=(), op=1.0, only=None, pad=(0, 0, 0, 0), mods=()):
    """корпуси з позначеннями; hot — те, що ставиться на цьому кроці; решта only — вже стоїть (блідо)"""
    s = Plate(n, side, k, pad, "asm"); f = "F" if side == "top" else "B"; R = [r for r in (only if only is not None else refs(n, *SMD, "CP", "Jumper")) if BRD[n].parts[r]["side"] == f]
    R = [r for r in R if r not in mods] + [m for m in ("U1", "U2", "U3") if m in mods]; s.put(G.bodies(n, side, R, op, hot)); s.refs([r for r in R if r[0] != "U" and (op == 1 or r in hot)], 2.3 if k >= 2.4 else 1.9); return s


# групи площадок для проводів: (деталь, позначення на схемі, площадки, сторона виноски, підпис після назви)
FOC, ZOM, IN_, OUT = ("ФОКУС, контакти 1–4", "FOCUS, contacts 1–4"), ("ЗУМ, контакти 1–4", "ZOOM, contacts 1–4"), ("вхід IN+, IN−", "input IN+, IN−"), ("вихід OUT+, OUT−", "output OUT+, OUT−")
GRPS = {2: [("dc", "X1", None, "l", ("DC+, DC−",) * 2), ("nrf", "X3", None, "t", ("7 проводів", "7 wires")), ("oled", "X4", None, "t", ("9 проводів", "9 wires")), ("mp", "X2", ("IN+", "IN-"), "t", IN_), ("mp", "X2", ("OUT+", "OUT-"), "b", OUT), ("gx", "X6", None, "r", FOC), ("gx", "X5", None, "r", ZOM)],
        1: [("dc", "X1", None, "l", ("DC+, DC−",) * 2), ("nrf", "X3", None, "t", ("7 проводів", "7 wires")), ("oled", "X4", ("PSH",), "l", ("PSH", "PSH")), ("oled", "X4", ("TRB", "TRA", "GND"), "t", ("TRB, TRA, GND",) * 2), ("oled", "X4", ("VCC",), "t", ("VCC", "VCC")), ("oled", "X4", ("CON", "SCL", "SDA", "BAK"), "b", ("CON, SCL, SDA, BAK",) * 2), ("mp", "X2", ("IN+", "IN-"), "t", IN_), ("mp", "X2", ("OUT+", "OUT-"), "b", OUT), ("gx", "X6", None, "t", FOC), ("gx", "X5", None, "r", ZOM)]}
def wires_fig(n, k=2.5, pad=(38, 17, 38, 17), fs=2.6):
    """модулі на своїх місцях (блідо) і рамки навколо площадок для проводів"""
    s = Plate(n, "top", k, pad, "asm"); s.put(G.bodies(n, "top", ["C1", "C2", "U1", "U2", "U3"], .28)); L = []
    for key, ref, nums, sd, t in GRPS[n]:
        g, c, b = G.group(n, ref, nums); s.put(g); L.append(C(key, {"t": (c[0], b[3]), "b": (c[0], b[1]), "l": (b[0], c[1]), "r": (b[2], c[1])}[sd], sd, "", "%s: %s" % (nm(key).split(" / ")[0], t[0]) + (" / %s: %s" % (K.I[key].en, t[1]) if G.BOTH else "") if G.BOTH or F.LANG == "uk" else "%s: %s" % (nm(key), t[1])))
    p = BRD[n].parts; L += [C("nano", (p["U1"]["x"] - 1, p["U1"]["y"] + 7.6), "l"), C("tmc", (p["U2"]["x"] + 15, p["U2"]["y"] + 3.4), "b", "", T("Драйвер TMC2209: ЗУМ", "TMC2209 driver: ZOOM")), C("tmc", (p["U3"]["x"] + 15, p["U3"]["y"] + 9.4), "t", "", T("Драйвер TMC2209: ФОКУС", "TMC2209 driver: FOCUS"))]
    s.calls(L, fs, wt=36); return s


# куди йде кожен провід: (ключ деталі, гніздо на схемі, площадки, куди, провід, довжина)
THICK, THIN = ("0,35–0,5 мм²", "0.35–0.5 mm²"), ("МГТФ 0,12 мм²", "0.12 mm² (MGTF)")
def wires(n):
    same = ("площадки з такими самими написами", "pads with the same names"); pins = ("виводи з такими самими написами", "pins with the same names")
    con = lambda uk, en: ("контакти 1, 2, 3, 4 гнізда «%s»" % uk, "contacts 1, 2, 3, 4 of the %s socket" % en); order = {1: (" (на платі порядок 2, 1, 3, 4)", " (on the board the order is 2, 1, 3, 4)"), 2: ("", "")}[n]
    return [("dc", "X1", "DC+", ("центральний контакт (плюс)", "centre contact (plus)"), THICK, ("5 см", "5 cm")), ("dc", "X1", "DC−", ("зовнішній контакт (мінус)", "outer contact (minus)"), THICK, ("5 см", "5 cm")),
            ("mp", "X2", "IN+, IN−, OUT+, OUT−", (same[0] + "; ці проводи йдуть униз", same[1] + "; these wires go down"), THICK, ("4 × 6 см", "4 × 6 cm")),
            ("nrf", "X3", "3V3, GND, SCK, MISO, MOSI, CSN, CE", (pins[0] + "; IRQ — вільний", pins[1] + "; IRQ stays free"), THIN, ("7 × 5 см", "7 × 5 cm")),
            ("oled", "X4", "CON, SDA, SCL, PSH, TRA, TRB, BAK, GND, VCC", pins, THIN, {2: ("9 × 7 см", "9 × 7 cm"), 1: ("9 × 10 см", "9 × 10 cm")}[n]),
            ("gx", "X5", "ЗУМ ZOOM: 1, 2, 3, 4", tuple(a + b for a, b in zip(con("ЗУМ", "ZOOM"), order)), THIN, ("4 × 4 см", "4 × 4 cm")), ("gx", "X6", "ФОКУС FOCUS: 1, 2, 3, 4", tuple(a + b for a, b in zip(con("ФОКУС", "FOCUS"), order)), THIN, {2: ("4 × 4 см", "4 × 4 cm"), 1: ("4 × 5 см", "4 × 5 cm")}[n])]
def wire_table(n, w=None, cls="sm"):
    return table([T("Деталь", "Part"), T("Площадки на платі", "Pads on the board"), T("Куди припаяти другий кінець", "Where the other end goes"), T("Провід", "Wire"), T("Довжина", "Length")],
                 [(nm(k) + " {#%s}" % k, "**%s**" % p, T(*d), T(*c), T(*l)) for k, x, p, d, c, l in wires(n)], w, cls)


# ------------------------------------------------------------------ таблиця деталей плати
VAL = {"47k": ("47 кОм", "47 kΩ"), "10k": ("10 кОм", "10 kΩ"), "1k": ("1 кОм", "1 kΩ"), "0R": ("0 Ом (перемичка)", "0 Ω (link)"), "100uF 25V": ("100 мкФ, 25 В", "100 µF, 25 V"), "10uF": ("10 мкФ", "10 µF"), "100nF": ("100 нФ", "100 nF"), "SS34": ("SS34", "SS34"), "0.5A PTC": ("0,5 А", "0.5 A")}
def grouped(n):
    """[(позначення, к-сть, значення, що це, виробник + код, LCSC)] — однакові разом, у порядку R, C, D, F"""
    g = {}
    for r in sorted((q for q in BRD[n].parts if q in Z.PARTS), key=lambda q: ("RCDF".index(q[0]), int(q[1:]))): g.setdefault(Z.PARTS[r], []).append(r)
    return [(", ".join(v) if len(v) < 4 else "%s–%s" % (v[0], v[-1]) if [int(q[1:]) for q in v] == list(range(int(v[0][1:]), int(v[-1][1:]) + 1)) else ", ".join(v), len(v), T(*VAL[p[0]]), T(p[2], p[3]), "%s %s" % (p[4], p[5]), p[6]) for p, v in g.items()]
