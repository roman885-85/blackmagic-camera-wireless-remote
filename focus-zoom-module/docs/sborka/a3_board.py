# -*- coding: utf-8 -*-
# FZ-1 · плата: вид сверху, карта пайки снизу (питание, сигналы), таблица соединений
from fzdoc import *
PART = "Плата і схема"
DOCS = os.environ.get("FZ_DOCS", D)


def net():
    """списки соединений — из docs/sborka/board_net.py (единственный источник), без запуска самого файла"""
    s = open(DOCS + "/board_net.py", encoding="utf-8").read(); g = dict(C12="#d62728", C12IN="#ff7f0e", C5="#e8a317", C33="#9467bd", CG="#222222", MOT_A="#1f77b4", MOT_B="#2ca02c", STP="#1f6fd1", ENC="#8c564b", SPI="#7b4bd1", UART="#139bb0", UI="#d63384", SNS="#6c757d")
    a = s.index("NANO_A = ["); b = s.index("\n]", s.index("SIGNAL = [")) + 2; exec(s[a:b], g); return g


N = net(); GP, GX0, GY0 = 2.54, -38.59, -15.24
XY = lambda j, k, z=9.5: (GX0 + j * GP, GY0 + k * GP, z)
NM = {}
for j, s in enumerate(N["NANO_A"]): NM[(j, 0)] = ("Nano", s)
for j, s in enumerate(N["NANO_D"]): NM[(j, 6)] = ("Nano", s)
for d, (kp, kl) in (("ЗУМ", (0, 5)), ("ФОКУС", (7, 12))):
    for i in range(8): NM[(17 + i, kp)] = ("TMC " + d, N["TMC_P"][i]); NM[(17 + i, kl)] = ("TMC " + d, N["TMC_L"][i])
for i, s in enumerate(N["OLED"]): NM[(6 + i, 12)] = ("OLED", s)
for i, s in enumerate(N["NRF"]): NM[(9 + i, 11)] = ("nRF24", s)
NM.update({(5, 9): ("гніздо", "DC+"), (5, 10): ("гніздо", "DC−"), (24, 3): ("MP1584", "IN−"), (24, 9): ("MP1584", "IN+"), (25, 6): ("MP1584", "OUT−"), (26, 6): ("MP1584", "OUT+")})
for k0, d in ((2, "ЗУМ"), (8, "ФОКУС")): NM.update({(26, k0): ("GX12 " + d, "1"), (26, k0 + 2): ("GX12 " + d, "2"), (25, k0): ("GX12 " + d, "3"), (25, k0 + 2): ("GX12 " + d, "4")})
NM.update({(4, 10): ("F1", ""), (4, 8): ("F1", ""), (5, 8): ("D1", "анод"), (7, 8): ("C1", "+"), (8, 8): ("C1", "−"), (10, 8): ("C2", "+"), (11, 8): ("C2", "−"), (3, 11): ("R1", ""), (7, 11): ("R1", ""), (6, 10): ("R2", ""), (10, 10): ("R2", ""), (11, 10): ("R3", ""), (15, 10): ("R3", ""), (12, 9): ("R4", ""), (16, 9): ("R4", ""), (12, 8): ("R5", ""), (16, 8): ("R5", "")})
nm = lambda q: " ".join(x for x in NM.get(q, ("", "")) if x); at = lambda q: "j%d k%d" % q


# ------------------------------------------------------------------ плата сверху
f = Fig("board-top", 236, 118, pad=(9, 9, 9, 7)); Z = 11.1; pt = lambda j, k: f.at(XY(j, k, Z)); PX = pt(1, 0)[0] - pt(0, 0)[0]
for j in range(-1, 27): x, y = pt(j, 0); f.add(text(x, f.pad[1] + f.ih + 3.6, str(j), 2.6, "middle", c=GREY))
for k in range(13): x, y = pt(0, k); f.add(text(f.pad[0] - 2.2, y + .9, str(k), 2.6, "end", c=GREY))
f.add(text(f.pad[0] - 2, f.pad[1] + f.ih + 3.6, "j →", 2.6, "end", 700, GREY) + text(f.pad[0] - 6.4, f.pad[1] + 2, "k ↑", 2.6, "start", 700, GREY))
def pad(q, s, dx, dy, a="middle", c=OR):
    x, y = pt(*q); f.add('<circle cx="%.2f" cy="%.2f" r="1.75" fill="none" stroke="#fff" stroke-width="1.1"/><circle cx="%.2f" cy="%.2f" r="1.75" fill="none" stroke="%s" stroke-width=".65"/>' % (x, y, x, y, c) + text(x + dx, y + dy, s, 2.55, a, 700, "#a04a00", halo=.95))
for i, s in enumerate(N["OLED"]): pad((6 + i, 12), s, 0, -2.6)
for i, s in enumerate(N["NRF"]): pad((9 + i, 11), s, 0, 4.1)
for q, s in (((5, 9), "DC+"), ((5, 10), "DC−")): pad(q, s, -2.5, .9, "end")
for q, s in (((24, 3), "IN−"), ((24, 9), "IN+")): pad(q, s, -2.5, .9, "end", "#1565c0")
pad((25, 6), "OUT−", 0, -2.6, "middle", "#1565c0"); pad((26, 6), "OUT+", 0, 4.6, "middle", "#1565c0")
for k0 in (2, 8):
    for q, s in (((26, k0), "1"), ((26, k0 + 2), "2")): pad(q, s, 2.6, .9, "start", "#2a8f35")
    for q, s in (((25, k0), "3"), ((25, k0 + 2), "4")): pad(q, s, -2.5, .9, "end", "#2a8f35")
for a, b, s in N["RES"]: x, y = pt((a[0] + b[0]) / 2, a[1]); f.add(text(x, y + .9, s, 2.6, "middle", 700, INK, halo=1.1))
for a, b, s in N["CAPS"]: x, y = pt((a[0] + b[0]) / 2, a[1]); f.add(text(x, y + 1, s, 3, "middle", 700, "#1e3a8a", halo=1.1)); x, y = pt(*a); f.add(text(x - 4.6, y + 5.6, "+", 4.2, "middle", 700, "#d62728", halo=1.1))
for q in N["SCREWS"]: x, y = pt(*q); f.add(text(x, y + .8, "Ø3,2", 2.3, "middle", 700, GREY, halo=.8))
x, y = pt(20.5, 2.6); f.add(text(x + 2.4, y - 4.6, "TMC2209 · ЗУМ", 3.6, "middle", 700, INK, halo=1.4) + num(x - (13.2 if LANG == "uk" else 14.9), y - 5.9, I["tmc"].n)); x, y = pt(20.5, 9.6); f.add(text(x + 2.4, y - 4.6, "TMC2209 · ФОКУС", 3.6, "middle", 700, INK, halo=1.4) + num(x - 15.2, y - 5.9, I["tmc"].n)); x, y = pt(15.05, 1.1); f.add(num(x, y, I["nano"].n) + text(x + 1.1, y - 3.6, "Nano", 3.4, "start", 700, "#fff", rot=-90))
P1 = [(nb("nano"), "Nano LGT8F328P", "впаяти на штирях, USB-C — ліворуч"), (nb("tmc"), "Драйвер TMC2209 V985 ×2", "обидва однаково: EN і VM — до правого краю"), ("R1", "47 кОм 0,25 Вт", "між j3 і j7, ряд k11"), ("R2, R3, R4", "10 кОм 0,25 Вт", "ряди k10, k10, k9"), ("R5", "1 кОм 0,25 Вт", "ряд k8")]
P2 = [("C1, C2", "100 мкФ 25 В, Ø6,3 × 11", "плюс — j7 і j10, ряд k8"), ("F1", "MF-R050 (0,5 А)", "**під платою**, лежма: j4 k8 і j4 k10"), ("D1", "SS34 (SMD)", "**під платою**, j5–j7 ряду k8; смужка (катод) — до j7"), ("C3, C4", "10 мкФ і 100 нФ (SMD)", "**під платою**, j9–j10 ряду k11"), ("R6–R9", "1 кОм × 4", "не на платі: у проводах CE, CSN, SCK, MOSI біля радіомодуля")]
page("Плата — вигляд зверху", str(f) + cols("1fr 1fr", table(["", "Деталь", "Місце"], P1, [20, 40, "auto"], "sm ic"), table(["", "Деталь", "Місце"], P2, [17, 40, "auto"], "sm"), gap=7) +
     p("Плата {#board} — макетна, з кроком 2,54 мм, вирізати **73,3 × 34 мм** — 28 × 13 отворів; підійде і двостороння, і одностороння. Замість неї можна замовити заводську: двосторонню плату {#pcb2} або односторонню плату {#pcb1}, інструкція 8. Стовпці рахують зліва (j), ряди — знизу (k). Кружечки — площадки для проводів: помаранчеві — модуль OLED, радіомодуль і гніздо живлення, сині — модуль MP1584, зелені — гнізда моторів GX12 (1–4 — номери контактів).", "mut"),
     "Так плата лягає в блок: ліворуч USB, праворуч гнізда моторів", PART, key="board_top")


# ------------------------------------------------------------------ карты пайки снизу
SKIP = {"UART", "CLK"}
def under(img, wires, title, key, extra):
    f = Fig(img, 236, 122, pad=(9, 9, 9, 7)); U = lambda q: f.at(XY(*q)); used = {}
    for j in range(-1, 27): x, y = U((j, 12)); f.add(text(x, f.pad[1] + f.ih + 3.6, str(j), 2.6, "middle", c=GREY))
    for k in range(13): x, y = U((0, k)); f.add(text(f.pad[0] - 2.2, y + .9, str(k), 2.6, "end", c=GREY))
    f.add(text(f.pad[0] - 2, f.pad[1] + f.ih + 3.6, "j →", 2.6, "end", 700, GREY) + text(f.pad[0] - 6.4, f.pad[1] + 2, "k ↓", 2.6, "start", 700, GREY))
    for col, w, pairs, t in wires:
        for a, b in pairs: used.setdefault(a, col); used.setdefault(b, col)
    for (j, k), col in used.items():
        x, y = U((j, k)); q = NM.get((j, k), ("", "")); s = q[0] + q[1] if q[0] in ("C1", "C2") else " ".join(q) if q[0] == "D1" else q[1] or q[0]
        dx, dy, a = (-2.4, .9, "end") if (j, k) == (5, 9) else (0, 4.4, "middle") if (j, k) == (5, 10) else (0, -2.7, "middle") if k in (0,) else (0, 4.5, "middle") if k == 12 else (0, 4.3, "middle") if k in (6, 5, 11, 9) else (0, -2.5, "middle")
        if j in (25, 26) and k not in (6,): dx, dy, a = (2.6, .9, "start") if j == 26 else (-2.4, .9, "end")
        if (j, k) in ((25, 6),): dx, dy, a = 0, -2.5, "middle"
        if (j, k) in ((26, 6),): dx, dy, a = 0, 4.6, "middle"
        f.add('<circle cx="%.2f" cy="%.2f" r="1.35" fill="%s" stroke="#fff" stroke-width=".45"/>' % (x, y, col) + text(x + dx, y + dy, s, 2.45, a, 700, INK, halo=1))
    x, y = U((8.2, 2.7)); f.add(text(x, y, "під Nano", 3.4, "middle", 700, "#e9f5ea")); x, y = U((20.5, 2.6)); f.add(text(x, y, "під драйвером ЗУМ", 3.4, "middle", 700, "#e9f5ea")); x, y = U((20.5, 9.6)); f.add(text(x, y, "під драйвером ФОКУС", 3.4, "middle", 700, "#e9f5ea"))
    L = "".join('<div style="display:grid;grid-template-columns:9mm 1fr;align-items:center"><span style="display:block;width:7mm;height:1.5mm;border-radius:1mm;background:%s"></span><span>%s</span></div>' % (c, esc(t)) for c, w, _, t in wires)
    page(title, str(f) + '<div style="height:1.5mm"></div>' + cols("1fr 98mm", card('<div style="display:grid;gap:.9mm;font-size:3mm">%s</div>' % L), extra, gap=6), "Плату перевернути **на себе**, через довгий край: лівий кінець лишається ліворуч, ряд k0 опиняється зверху", PART, key=key)


under("board-power", N["POWER"], "Плата знизу — живлення і мотори", "board_pow",
      warn("⚠ **Провід:** «+12 В» і мінус — 0,35–0,5 мм², решта — МГТФ 0,12. Проводи до VM і C1, C2 — якомога коротші, до 4 см.\nВиводи відкусити до 1 мм: під платою всього 7 мм, там само гайка 1/4″ і модуль MP1584."))
under("board-signal", N["SIGNAL"], "Плата знизу — сигнали", "board_sig",
      warn("⚠ Спочатку припаяти живлення, потім сигнали — вони лягають поверх. Провід — МГТФ 0,12.\n**Не під’єднувати:** виводи UART і CLK на драйверах, IRQ на радіомодулі, D0, D1, REF, RST і VIN на Nano."))


# ------------------------------------------------------------------ таблица соединений и порядок пайки
R, i = [], 0
WN = {"#ff7f0e": "+12 В, вхід", "#d62728": "+12 В", "#222222": "Мінус", "#e8a317": "+5 В", "#9467bd": "+3,3 В", "#1f77b4": "Мотор ЗУМ", "#2ca02c": "Мотор ФОКУС", "#1f6fd1": "STEP і DIR", "#8c564b": "EN", "#139bb0": "UART", "#7b4bd1": "Радіо", "#d63384": "Модуль OLED", "#6c757d": "Контроль живлення"}
for grp in (N["POWER"], N["SIGNAL"]):
    for col, w, pairs, t in grp:
        R.append(("h", col, WN[col]))
        for a, b in pairs: i += 1; R.append(("w", i, nm(a), at(a), nm(b), at(b)))
def wt(rows):
    o = '<table style="font-size:3.05mm"><colgroup><col style="width:6.5mm"><col><col style="width:14.5mm"><col><col style="width:14.5mm"></colgroup>'
    for r in rows: o += '<tr><td colspan="5" style="font-weight:700;border-bottom:.25mm solid %s;padding-top:.9mm;text-align:left"><span style="display:inline-block;width:5mm;height:1.3mm;border-radius:1mm;background:%s;vertical-align:.4mm;margin-right:1.6mm"></span>%s</td></tr>' % (r[1], r[1], r[2]) if r[0] == "h" else '<tr><td style="text-align:center"><span class="tk"></span></td><td><b>%s</b></td><td class="mut">%s</td><td><b>%s</b></td><td class="mut">%s</td></tr>' % (esc(r[2]), r[3], esc(r[4]), r[5])
    return o + "</table>"
n3 = -(-len(R) // 3); Z3 = [0]
for q in (1, 2): x = q * n3; x -= 1 if R[x - 1][0] == "h" else 0; Z3.append(x)
Z3.append(len(R))
page("Таблиця всіх з’єднань плати", cols("1fr 1fr 1fr", *[wt(R[Z3[q]:Z3[q + 1]]) for q in range(3)], gap=6), "Кожен рядок — один провід знизу плати: звідки, отвір → куди, отвір. Припаяли — поставте позначку в квадратику", PART, key="board_tab")
ST = ["**Модуль MP1584** {#mp}**.** Подати 9–12 В на вхід, підстроювачем виставити **5,0 В** за мультиметром. Робити до припаювання до плати.", "**Заготовка.** Вирізати 28 × 13 отворів, розсвердлити три отвори до Ø3,2 (j0 k12, j26 k12, j26 k0), приміряти на стовпчики основи блока {#base}.", "**Знизу.** Припаяти D1, C3 і C4. F1 покласти під плату, виводи вгору, паяти зверху.",
      "**Зверху.** R1–R5, потім C1 і C2 — плюс до j7 і j10. Далі Nano {#nano} і обидва драйвери {#tmc} на своїх штирях, без гніздових планок.", "**Проводи живлення** за аркушем {@board_pow}, потім **сигнали** за аркушем {@board_sig}. Виводи знизу — не довші за 1 мм.", "**Проводи назовні:** до модуля MP1584 — 4 по ~6 см, до радіомодуля {#nrf} — 7 по ~5 см, до модуля OLED {#oled} — 9 по ~7 см. Резистори R6–R9 — у проводах CE, CSN, SCK, MOSI біля радіомодуля, під термоусадкою {#shrink}.",
      "**Перевірка мультиметром без живлення:** між +12 В і мінусом, +5 В і мінусом, 3,3 В і мінусом немає короткого замикання; кожна перемичка продзвонюється, сусідні площадки — ні.", "**Перше вмикання** — без моторів, аркуш {@on}: на виводі 5V Nano 5,0 В, на 3V3 — 3,2–3,4 В, екран світиться."]
a = Fig("board-3d", 122, 74); b = cut("board-bare", ["f1", "d1"], 122, 60, m=.05)
AD = [("ЗУМ", "MS1 → +5 В, MS2 → мінус", "1"), ("ФОКУС", "MS1 і MS2 → мінус", "0")]
page("Порядок паяння", cols("1fr 122mm", ol(ST) + warn("⚠ Підстроювачі VREF на драйверах не крутити: струм моторів задає прошивка через UART. Радіатори не потрібні — струм 0,12–0,3 А.\nНаписи на ваших модулях можуть відрізнятися від рисунка: під’єднуйте **за написом**, а не за місцем виводу."),
     str(a) + cap("Готова плата зверху: Nano, два драйвери, C1, C2, R1–R5") + str(b) + cap("Знизу під лівим кінцем: F1 (жовтий) і D1; проводів не показано") + table(["Драйвер", "Перемички адреси UART", "Адреса"], AD, [26, "auto", 18], "sm"), gap=8),
     "Плата {#board} складається окремо, до встановлення в блок; усі карти паяння — на аркушах {@board_top:board_tab}", PART, key="board_sol")
