# -*- coding: utf-8 -*-
# FZ-1 · схема соединений (снимки модулей, провода — к настоящим выводам), разъёмы, кабель, переделка мотора
from fzdoc import *
PART = "Плата і схема"
RED, YEL, VIO, BLK = "#d62728", "#d99a00", "#8a5cc0", "#26282b"
STP, ENC, SPI, UART, UI, SNS = "#1f6fd1", "#8c564b", "#7b4bd1", "#139bb0", "#d63384", "#6c757d"
MW = [("1", "1A", "помаранчевий", "#ee7a10"), ("2", "1B", "рожевий", "#ee86ad"), ("3", "2A", "жовтий", "#dcb400"), ("4", "2B", "синій", "#2f74c8")]
W, H = 272, 158
S = []                                                                          # провода, потом флажки и подписи — поверх


class Pl:
    """снимок, поставленный на лист в точку X, Y"""
    def __init__(s, name, x, y, w, h=999, **k): s.f = Fig(name, w, h, **k); s.x, s.y = x, y; s.w, s.h = s.f.W, s.f.H
    def p(s, *q): a = s.f.at(tuple(q)); return a[0] + s.x, a[1] + s.y
    def svg(s): return '<g transform="translate(%.2f %.2f)">%s</g>' % (s.x, s.y, re.sub(r'(width|height)="([\d.]+)mm"', r'\1="\2"', s.f.svg()))


def wire(P, col, w=.55, dash=False):
    d = "M" + "L".join("%.2f %.2f" % q for q in P); S.append('<path d="%s" fill="none" stroke="#fff" stroke-width="%.2f" stroke-linejoin="round" opacity=".9"/><path d="%s" fill="none" stroke="%s" stroke-width="%.2f" stroke-linejoin="round" stroke-linecap="round"%s/>' % (d, w + .7, d, col, w, ' stroke-dasharray="1.6 1"' if dash else ""))
T = []
def dot(x, y, col, r=.95): T.append('<circle cx="%.2f" cy="%.2f" r="%.2f" fill="%s" stroke="#fff" stroke-width=".35"/>' % (x, y, r, col))
def flag(x, y, s, col, dx=0, dy=-5, w=None):
    w = w or (3.2 + len(s) * 1.35); X, Y = x + dx, y + dy; S.append('<path d="M%.2f %.2fL%.2f %.2f" stroke="%s" stroke-width=".55" fill="none"/>' % (x, y, X, Y, col)); T.append('<rect x="%.2f" y="%.2f" width="%.2f" height="3.7" rx=".8" fill="%s"/>' % (X - w / 2, Y - 1.85, w, col) + text(X, Y + .92, s, 2.6, "middle", 700, "#fff")); dot(x, y, col)
def lab(x, y, s, fs=2.4, a="middle", c=INK, w=700): T.append(text(x, y, s, fs, a, w, c, halo=.9))
def tag(k, x, y, s): T.append(num(x + 2.55, y - 1, I[k].n) + text(x + 6.2, y, s, 2.9, "start", 700, halo=.9))
def pin(x, y, s, a="start", bg="#232427", c="#fff", fs=2.15): T.append('<text x="%.2f" y="%.2f" font-size="%g" font-weight="700" fill="%s" text-anchor="%s" transform="rotate(-90 %.2f %.2f)" paint-order="stroke" stroke="%s" stroke-width="1.5" stroke-linejoin="round">%s</text>' % (x, y, fs, c, a, x, y, bg, s))
def res(x, y, s, vert=False, side=1):
    T.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" fill="#fff" stroke="%s" stroke-width=".4"/>' % ((x - 1, y - 2.6, 2, 5.2, INK) if vert else (x - 2.6, y - 1, 5.2, 2, INK))); T.append(text(x + 2 * side, y + .9, s, 2.4, "start" if side > 0 else "end", 700, halo=.9) if vert else text(x, y - 1.7, s, 2.4, "middle", 700, halo=.9))


nano = Pl("mod-nano", 66, 60, 90); PN = lambda j, k: nano.p(3.81 + 2.54 * j, 1.28 if k == 0 else 16.52, 1.6)
nrf = Pl("mod-nrf24", 66, 3, 22); PR = lambda i: nrf.p(1.555 + 1.27 * i, .5, 1)
olm = Pl("mod-oled", 74, 116, 78); PO = lambda i: olm.p(-19.9 + 2.54 * i, 15.45, 0)
tz = Pl("mod-tmc", 184, 24, 38); tf = Pl("mod-tmc", 184, 95, 38); PT = lambda m, i, top: m.p((i - 3.5) * 2.54, 6.35 if top else -6.35, 1.6)
mp = Pl("mod-mp1584", 7, 62, 36); PM = lambda a, b: mp.p(1.5 if a == "IN" else 20.5, 15.5 if b == "+" else 1.5, 1.6)
dc = Pl("mod-dc", 5, 9, 15)
mz, mf = Pl("motor-28byj", 246, 30, 25), Pl("motor-28byj", 246, 101, 25)
MODS = [nano, nrf, olm, tz, tf, mp, dc, mz, mf]
A = {s: (j, 0) for j, s in enumerate("D13 3V3 REF A0 A1 A2 A3 A4 A5 A6 A7 5V RST GND VIN".split())}; A.update({s: (j, 6) for j, s in enumerate("D12 D11 D10 D9 D8 D7 D6 D5 D4 D3 D2 GND2 RST2 RX0 TX1".split())}); P = lambda s: PN(*A[s])

# питание: гнездо → F1 → D1 → +12 В
x0, y0 = 12.5, 16.5; wire([(x0 + 7.5, y0), (30, y0)], RED, .8); wire([(38, y0), (45, y0)], RED, .8); wire([(50, y0), (57, y0)], RED, .8)
T += ['<rect x="30" y="%.2f" width="8" height="3.6" rx="1.8" fill="#e8b41c" stroke="%s" stroke-width=".35"/>' % (y0 - 1.8, INK), text(34, y0 + .85, "F1", 2.5, "middle", 700), text(34, y0 - 3, "0,5 А", 2.4, "middle", c=GREY)]
T += ['<path d="M45 %.2fv4.4l4.4 -2.2z" fill="%s"/><path d="M49.7 %.2fv4.4" stroke="%s" stroke-width=".8"/>' % (y0 - 2.2, INK, y0 - 2.2, INK), text(47.3, y0 - 3.4, "D1 SS34", 2.4, "middle", 700)]
flag(57, y0, "+12 В", RED, 0, -6); wire([(57, y0), (57, 22)], RED); T.append('<path d="M54.6 22.2h4.8M54.6 23.6h4.8" stroke="%s" stroke-width=".7"/>' % INK); wire([(57, 23.8), (57, 26)], BLK); flag(57, 25.5, "−", BLK, 0, 4, 5); T.append(text(53.6, 22.4, "C1, C2", 2.5, "end", 700) + text(53.6, 25.4, "2 × 100 мкФ", 2.4, "end", c=GREY)); wire([(12.5, 24), (12.5, 29)], BLK, .8); flag(12.5, 26, "−", BLK, 0, 5.5, 6); tag("dc", 5, 5.2, "Гніздо живлення"); lab(35, 5.2, "9–12 В, від 1 А", 2.4, "start", GREY, 400); lab(23.5, 14.6, "+", 3, c=RED)
flag(*PM("IN", "+"), "+12 В", RED, 0, -7.5); flag(*PM("IN", "−"), "−", BLK, 0, 7, 6); flag(*PM("OUT", "+"), "+5 В", YEL, 0, -7.5); flag(*PM("OUT", "−"), "−", BLK, 0, 7, 6); tag("mp", 7, 103.5, "Модуль MP1584"); lab(7, 108, "виставити 5,0 В до під’єднання до плати", 2.4, "start", GREY, 400)

# радио
for i, (d, lv) in {2: ("D9", 0), 3: ("D10", 1), 6: ("D12", 3), 5: ("D11", 2)}.items():
    a, b = PR(i), P(d); y = 47.5 + lv * 2.6; wire([a, (a[0], y), (b[0], y), b], SPI); dot(*a, SPI); dot(*b, SPI)
a, b = PR(4), P("D13"); wire([a, (a[0], 45), (58.5, 45), (58.5, 103), (b[0], 103), b], SPI); dot(*a, SPI); dot(*b, SPI)
flag(*PR(0), "3,3 В", VIO, -9.4, 2.4); flag(*PR(1), "−", BLK, -6.8, 6.7, 5); flag(*P("3V3"), "3,3 В", VIO, 0, 6)
for i, s in enumerate(["3V3", "GND", "CE", "CSN", "SCK", "MOSI", "MISO"]): x, y = PR(i); pin(x + .75, y - 2.4, s, fs=2)
tag("nrf", 93, 14, "Радіомодуль nRF24"); lab(93, 18.2, "R6–R9 по 1 кОм — у проводах CE, CSN,", 2.4, "start", GREY, 400); lab(93, 21.4, "SCK, MOSI, біля самого модуля", 2.4, "start", GREY, 400); lab(93, 24.6, "C3, C4: 10 мкФ і 100 нФ — між 3V3 і GND", 2.4, "start", GREY, 400); lab(93, 27.8, "IRQ не під’єднувати", 2.4, "start", GREY, 400)

# экран
for i, (d, lv) in {0: ("A7", 5), 1: ("A4", 3), 2: ("A5", 4), 3: ("A0", 1), 6: ("A3", 2)}.items():
    a, b = PO(i), P(d); y = 100.2 + lv * 2.3; wire([b, (b[0], y), (a[0], y), a], UI); dot(*a, UI); dot(*b, UI)
for i, d, lv, cx in ((4, "D2", 0, 158.4), (5, "D3", 1, 160.7)):
    a, b = PO(i), P(d); y = 100.2 + 6 * 2.3 + lv * 2.3 - 1.2; u = 58.8 - lv * 2.3; wire([b, (b[0], u), (cx, u), (cx, y), (a[0], y), a], UI); dot(*a, UI); dot(*b, UI)
flag(*PO(7), "−", BLK, 6.5, -4.4, 5); flag(*PO(8), "+5 В", YEL, 10.5, 0); x0_, y0_ = PO(0); x1_, _y = PO(8); T.append('<rect x="%.2f" y="%.2f" width="%.2f" height="7.4" fill="#1d4a86"/>' % (x0_ - 1.9, y0_ + 1.5, x1_ - x0_ + 3.8)); [pin(PO(i)[0] + .75, PO(i)[1] + 2, s, "end", "#1d4a86", fs=2.05) for i, s in enumerate("CON SDA SCL PSH TRA TRB BAK GND VCC".split())]; tag("oled", 154.5, 143, "Модуль OLED"); T.append(text(154.5, 148.2, "екран, енкодер\nі дві кнопки", 2.4, "start", c=GREY)); a = PO(0); y = 100.2 + 5 * 2.3; wire([(a[0], y), (74.6, y)], UI); res(72, y, "R4 10 кОм"); flag(69.4, y, "+5 В", YEL, -8, 0, 7.6)

# питание Nano и контроль напряжения
flag(*P("5V"), "+5 В", YEL, 0, 5.5); flag(*P("GND"), "−", BLK, 0, 5.5, 5); a = P("A6"); y1_, y2_ = 105.4, 110.5; wire([a, (a[0], y1_), (134, y1_)], SNS); wire([(131, y1_), (131, y2_), (134, y2_)], SNS); dot(*a, SNS); dot(131, y1_, SNS, .7); wire([(139.2, y1_), (142, y1_)], RED); wire([(139.2, y2_), (142, y2_)], BLK); res(136.6, y1_, "R1 47 кОм"); res(136.6, y2_, "R2 10 кОм"); flag(142, y1_, "+12 В", RED, 6.4, 0, 8.6); flag(142, y2_, "−", BLK, 4.6, 0, 5)

# драйвери: заводські написи модуля закрито — свої підписи стоять біля кожного виводу
S[:0] = ['<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" fill="#2e2e31"/>' % (m.x + a, m.y + b, w, h) for m in (tz, tf) for a, b, w, h in ((.7, 3.9, 8.2, 20.6), (27, 21.9, 3.4, 2.7), (32, 3.9, 3.2, 2.9))]

# драйверы: шаги, включение, UART
def drv(m, sd, name, y1, cx, cy):
    top = [PT(m, i, True) for i in range(8)]; bot = [PT(m, i, False) for i in range(8)]
    for n, (i, d) in enumerate(((1, sd[0]), (0, sd[1]))):
        a, b = P(d), top[i]; u = cy[n]; wire([a, (a[0], u), (cx[n], u), (cx[n], y1 - 2.3 * n), (b[0], y1 - 2.3 * n), b], STP); dot(*a, STP); dot(*b, STP)
    for i, s in enumerate(["DIR", "STEP", "CLK", "UART", "PDN", "MS2", "MS1", "EN"]): x, y = top[i]; pin(x + .8, y + 2.2, s, "end", c="#fff" if s not in ("CLK", "UART") else "#9aa0a7")
    for i, s in enumerate(["GND", "VDD", "1B", "1A", "2A", "2B", "GND", "VM"]): x, y = bot[i]; pin(x + .8, y - 2.2, s)
    flag(*bot[0], "−", BLK, 0, 5.2, 4.6); flag(*bot[1], "+5 В", YEL, 0, 10.2, 7.6); flag(*bot[6], "−", BLK, 0, 5.5, 5); x, y = bot[7]; flag(x, y, "+12 В", RED, 7, 5.5); return top, bot
tzT, tzB = drv(tz, ("D6", "D7"), "ЗУМ", 14, (169.6, 171.9), (47, 49.3)); tfT, tfB = drv(tf, ("D4", "D5"), "ФОКУС", 85.5, (176.5, 174.2), (54.2, 51.7))
for y0, a, n in ((13.4, "ЗУМ", "адреса 1: MS1 → +5 В"), (84.4, "ФОКУС", "адреса 0: MS1, MS2 → мінус")): tag("tmc", 224.5, y0, "Драйвер TMC2209 · " + a); lab(230.8, y0 + 4.2, n, 2.4, "start", GREY, 400)
a = P("D8"); wire([a, (a[0], 44.6), (179.5, 44.6)], ENC); dot(*a, ENC)
for tp, y in ((tzT, 9.4), (tfT, 80.9)): b = tp[7]; wire([(179.5, 44.6), (179.5, y), (b[0], y), b], ENC); dot(*b, ENC)
dot(179.5, 44.6, ENC, .8); res(158, 44.6, "R3 10 кОм"); S.append('<path d="M158 44.6V40.5" stroke="%s" stroke-width=".55"/>' % ENC); T.pop(); T.pop()
T.append('<rect x="157" y="35.4" width="2" height="5.2" fill="#fff" stroke="%s" stroke-width=".4"/>' % INK + text(155.7, 38.9, "R3 10 кОм", 2.4, "end", 700, halo=.9)); flag(158, 35.4, "+5 В", YEL, 0, -4)
a1, a2 = P("A1"), P("A2"); ux = 182; yy = 118
wire([a2, (a2[0], 97.9), (173, 97.9)], UART); wire([a1, (a1[0], 100.1), (165.4, 100.1)], UART); wire([(170.6, 100.1), (173, 100.1), (173, 97.9)], UART); res(168, 100.1, ""); T.append(text(168, 104, "R5 1 кОм", 2.4, "middle", 700, halo=.9)); dot(173, 97.9, UART, .7); dot(*a1, UART); dot(*a2, UART)
wire([(173, 97.9), (181.8, 97.9)], UART)
for tp, y in ((tzT, 18.8 - 7.1), (tfT, 83.2)): b = tp[4]; wire([(181.8, 97.9), (181.8, y), (b[0], y), b], UART); dot(*b, UART)
for tp, z in ((tzT, True), (tfT, False)): flag(*tp[5], "−", BLK, 0, -4.4, 4.4); flag(*tp[6], "+5" if z else "−", YEL if z else BLK, 0, -4.4, 5 if z else 4.4)

# моторы
for bot, m, y in ((tzB, mz, 66), (tfB, mf, 137)):
    for n, (i, (k, _, name, col)) in enumerate(zip((3, 2, 4, 5), MW)):
        b = bot[i]; yy = y + n * 2.7; wire([b, (b[0], yy), (229, yy)], col, .75); dot(*b, col); wire([(238.5, yy), (258 + n * 1.3, yy), (258 + n * 1.3, m.y + m.h * .93)], col, .75)
    T.append('<rect x="229" y="%.2f" width="9.5" height="12.4" rx="1.2" fill="#e9ebee" stroke="%s" stroke-width=".35"/>' % (y - 2.2, INK) + "".join(text(233.7, y + n * 2.7 + .9, w[0], 2.5, "middle", 700) for n, w in enumerate(MW)) + text(233.7, y - 3.9, "GX12-4", 2.6, "middle", 700) + num(226.4, y - 4.8, I["gx"].n) + num(241, y - 4.8, I["plug"].n))
tag("motor", 247, 28, "Мотор ЗУМ"); tag("motor", 247, 99, "Мотор ФОКУС"); tag("nano", 60.4, 58.2, "Nano")
T += ['<g>' + "".join('<path d="M%.2f %.2fv%.2f" stroke="%s" stroke-width=".55"/>' % (228.5, y, 3, RED) for y in ()) + '</g>']

LG = [("+12 В", RED), ("+5 В", YEL), ("3,3 В", VIO), ("Мінус", BLK), ("STEP і DIR", STP), ("EN", ENC), ("UART", UART), ("Радіо", SPI), ("Модуль OLED", UI), ("Контроль 12 В", SNS)]
lg = "".join('<span style="white-space:nowrap;margin-right:5.5mm"><span style="display:inline-block;width:5.5mm;height:1.5mm;border-radius:1mm;background:%s;vertical-align:.4mm;margin-right:1.4mm"></span>%s</span>' % (c, s) for s, c in LG)
NOTE = '<div class="card" style="position:absolute;left:0;top:114mm;width:58mm;margin:0;font-size:2.75mm;line-height:1.3">%s</div>' % rich("**Прапорці** одного кольору і з однаковим написом з’єднані між собою: «−» — спільний мінус, «+5 В» — вихід модуля MP1584, «+12 В» — живлення після D1.\nПід’єднувати **за написом** на модулі, а не за місцем виводу.\nВільні й не під’єднуються: D0, D1, REF, RST, VIN; на драйверах — CLK і UART.")
page("Схема з’єднань", '<div style="position:relative"><svg width="%gmm" height="%gmm" viewBox="0 0 %g %g" style="display:block">%s%s%s</svg>%s</div>' % (W, H, W, H, "".join(m.svg() for m in MODS), "".join(S), "".join(T), NOTE) + '<div style="font-size:2.9mm;margin-top:2mm">%s</div>' % lg,
     "Проводи приходять до справжніх виводів модулів; написи типові — звірте зі своїми", PART, key="wiring")
PART = "Блоки моторів"


# ------------------------------------------------------------------ разъёмы и кабель, переделка мотора
gx = Fig("mod-gx12", 46, 42, pad=(2, 0, 2, 0))
CT = [('<span class="ns" style="background:%s">%s</span>' % (c, k), a, n, "вивід %s драйвера" % a) for k, a, n, c in MW]
def coil(x, y, col1, n1, col2, n2, cut):
    arc = lambda x, y: "".join('<path d="M%.2f %.2fa2 2 0 0 1 4 0" fill="none" stroke="%s" stroke-width=".6"/>' % (x + 4 * i, y, INK) for i in range(3))
    o = arc(x, y) + arc(x + 14, y) + '<path d="M%g %gh2M%g %gh2" stroke="%s" stroke-width=".6"/>' % (x + 12, y, x + 26, y, INK) + '<path d="M%g %gh-8" stroke="%s" stroke-width="1"/><path d="M%g %gh8" stroke="%s" stroke-width="1"/>' % (x, y, col1, x + 28, y, col2)
    return o + '<circle cx="%g" cy="%g" r=".9" fill="%s"/>' % (x + 13, y, INK) + text(x - 9, y + 1, n1, 3, "end", 700, col1) + text(x + 37, y + 1, n2, 3, "start", 700, col2)
def scheme(cut):
    o = coil(30, 10, "#ee7a10", "помаранчевий", "#d9668f", "рожевий", cut) + coil(30, 34, "#b99300", "жовтий", "#2f74c8", "синій", cut)
    if not cut: o += '<path d="M43 10V34M43 22h11" stroke="#d62728" stroke-width=".9" fill="none"/>' + text(56, 23, "червоний — спільний", 3, "start", 700, "#d62728")
    else: o += '<path d="M43 10V19M43 25V34" stroke="#b9bdc3" stroke-width=".9" stroke-dasharray="1.4 1" fill="none"/><path d="M40.5 19.5l5 5M45.5 19.5l-5 5" stroke="#d62728" stroke-width="1"/>' + text(48, 23, "доріжку перерізано", 3, "start", 700, "#d62728")
    return '<svg width="92mm" height="40mm" viewBox="-2 2 92 40" style="display:block;margin:auto">%s</svg>' % o
page("Кабель і переробка мотора", cols("80mm 1fr", h2("Роз’єм мотора GX12-4") + str(gx) + cap("Гніздо GX12-4 у блоці. Номери контактів вибито біля штирів — паяти за ними") + table(["Контакт", "Обмотка", "Провід мотора", "Куди йде в блоці"], CT, [14, 16, 25, "auto"], "sm ic c1") +
     h2("Кабель") + ul(["Кабель ЗУМ {#czoom} і кабель ФОКУС {#cfoc} — однакові: сигнальний, 4 × 0,2 мм², по ≈ 1,5 м; для блока на ручці клітки — ЗУМ ≈ 0,8 м, ФОКУС ≈ 0,6 м.", "На кінці кабелю — вилка GX12-4 {#plug}, вона накручується на гніздо GX12-4 {#gx} блока.", "Контакти вилки — ті самі: 1 — помаранчевий, 2 — рожевий, 3 — жовтий, 4 — синій.", "На штирі вилки — термоусадку {#shrink}, оболонку кабелю затиснути хвостовиком."]) + warn("⚠ Не роз’єднувати під напругою: драйвер TMC2209 може згоріти."),
     h2("Мотор 28BYJ-48: із п’яти проводів — чотири") + cols("1fr 1fr", scheme(False) + cap("Як із заводу: середини обох обмоток — на червоному"), scheme(True) + cap("Після переробки: дві окремі обмотки"), gap=2) +
     cols("1fr 46mm", ol(["Зняти синю накладку мотора {#motor}: вона на засувках.", "Під нею маленька друкована плата. Знайти доріжку, яка з’єднує **середні** виводи двох обмоток із червоним проводом, і перерізати її ножем.", "Червоний провід відпаяти або відкусити — він більше не потрібен.", "Перевірити мультиметром: **помаранчевий–рожевий** і **жовтий–синій** — десятки ом; між парами — обрив.", "Повернути синю накладку на місце. Проводи вкоротити до ~35 мм і зростити з кабелем (аркуш {@motor_cut})."]), pic("motor-28byj", 44) + cap("Синя накладка — там, де виходять проводи")) +
     card(h2("Якщо крутить не так") + ul(["**Крутить у зворотний бік** — увімкнути в меню реверс цього мотора («ФОКУС РЕВЕРС», «ЗУМ РЕВЕРС»), перепаювати не потрібно.", "**Смикається на місці** — переплутано пари: перевірте, що контакти 1 і 2 — це помаранчевий і рожевий, а 3 і 4 — жовтий і синій.", "**Не крутить, екран пише «ДРАЙВЕРИ БЕЗ ЗВ’ЯЗКУ»** — аркуш {@trouble}."])), gap=6),
     "Однаково для обох моторів, ЗУМ і ФОКУС", PART, key="conn")
