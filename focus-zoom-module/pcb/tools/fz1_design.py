# -*- coding: utf-8 -*-
# FZ-1, заводська плата: спільні дані обох варіантів (PCB-1 — одностороння, PCB-2 — двостороння).
# Координати — як у cad/control_box.scad: мм, вигляд згори, x — до гнізд GX12, y — до задньої стінки.
# Схема — та сама, що в docs/sborka/board_net.py; це перевіряє verify.py, з'єднання за з'єднанням.
import math

X0, Y0, X1, Y1 = -43.3, -17.0, 30.0, 17.0            # контур 73,3 × 34 мм
HOLES = [("H1", -38.59, 15.24), ("H2", 27.45, 15.24), ("H3", 27.45, -15.24)]   # Ø3,2, гвинти M3
R_SCREW = 3.25                                       # головка гвинта Ø5,7 згори, стовпчик Ø6,5 знизу
SHELF = (-43.6, -17.0, -41.0, -13.0)                 # опорна полиця коробки під кутом плати (x0, y0, x1, y1)
POST = (-41.5, -14.8, 2.5)                           # у коробок, надрукованих до 27.12.2026, замість полиці — круглий стовпчик Ø5: плата підходить до обох
ANT = (-17.5, 13.9, -2.5, 17.0)                      # радіомодуль стоїть за краєм плати: тут без суцільної міді
SQ = 0.25                                            # радіус кута квадратної площадки; квадратна — завжди плюс
KX, KY = 150.0, 100.0                                # KiCad: X = 150 + x, Y = 100 − y


def g(j, k): return (round(-38.59 + 2.54 * j, 3), round(-15.24 + 2.54 * k, 3))   # сітка 2,54 макетної плати


NANO_A = ["D13", "3V3", "REF", "A0", "A1", "A2", "A3", "A4", "A5", "A6", "A7", "5V", "RST", "GND", "VIN"]     # k = 0, від USB
NANO_D = ["D12", "D11", "D10", "D9", "D8", "D7", "D6", "D5", "D4", "D3", "D2", "GND", "RST", "RX0", "TX1"]    # k = 6
TMC_P = ["GND", "VDD", "1B", "1A", "2A", "2B", "GND", "VM"]                                                   # j = 17…24
TMC_L = ["DIR", "STEP", "CLK", "UART", "PDN", "MS2", "MS1", "EN"]
TMC_ROWS = {"U2": (0, 5), "U3": (7, 12)}             # U2 — ЗУМ, U3 — ФОКУС: ряд живлення, ряд логіки

# ---------------------------------------------------------------- з'єднання: коло → виводи (позначення.площадка)
NETS = {
    "+12V_IN": "X1.+ F1.1",
    "+12V_F": "F1.2 D1.2",
    "+12V": "D1.1 C1.1 C2.1 U2.VM U3.VM X2.IN+ R1.2 C5.1 C6.1",
    "+5V": "X2.OUT+ U1.5V U2.VDD U3.VDD U2.MS1 X4.VCC R3.2 R4.2",
    "+3V3": "U1.3V3 X3.3V3 C3.1 C4.1",
    "GND": "X1.- X2.IN- X2.OUT- U1.GND U2.GND U3.GND U2.MS2 U3.MS1 U3.MS2 X3.GND X4.GND C1.2 C2.2 C3.2 C4.2 C5.2 C6.2 R2.2",
    "EN": "U1.D8 U2.EN U3.EN R3.1",
    "UART_TX": "U1.A1 R5.1",
    "UART_RX": "U1.A2 R5.2 U2.PDN U3.PDN",
    "VSENSE": "U1.A6 R1.1 R2.1",
    "OK": "U1.A7 R4.1 X4.CON",
    "STEP_Z": "U1.D6 U2.STEP", "DIR_Z": "U1.D7 U2.DIR", "STEP_F": "U1.D4 U3.STEP", "DIR_F": "U1.D5 U3.DIR",
    "CE": "U1.D9 R6.1", "CSN": "U1.D10 R7.1", "SCK": "U1.D13 R8.1", "MOSI": "U1.D11 R9.1", "MISO": "U1.D12 X3.MISO",
    "R_CE": "R6.2 X3.CE", "R_CSN": "R7.2 X3.CSN", "R_SCK": "R8.2 X3.SCK", "R_MOSI": "R9.2 X3.MOSI",
    "ENC_A": "U1.D2 X4.TRA", "ENC_B": "U1.D3 X4.TRB", "PSH": "U1.A0 X4.PSH", "BAK": "U1.A3 X4.BAK", "SDA": "U1.A4 X4.SDA", "SCL": "U1.A5 X4.SCL",
    "Z_1A": "U2.1A X5.1", "Z_1B": "U2.1B X5.2", "Z_2A": "U2.2A X5.3", "Z_2B": "U2.2B X5.4",
    "F_1A": "U3.1A X6.1", "F_1B": "U3.1B X6.2", "F_2A": "U3.2A X6.3", "F_2B": "U3.2B X6.4",
}
POWER = ("GND", "+12V", "+12V_IN", "+12V_F", "+5V", "+3V3")
NETS1 = {"UART_RX": "W1.1", "EN": "W2.1 W3.1", "+5V": "W4.1", "VSENSE": "W5.1", "GND": "R10.1 R10.2"}      # лише одностороння: перемички
NC = ["U1.REF", "U1.RST", "U1.RST2", "U1.RX0", "U1.TX1", "U1.VIN", "U2.CLK", "U2.UART", "U3.CLK", "U3.UART"]   # не під'єднані (RST2 — RST у ряду D)


def nets(board):                                     # повний перелік кіл плати: коло → [(позначення, площадка)]
    r = {n: [tuple(p.split(".", 1)) for p in s.split()] for n, s in NETS.items()}
    if board == 1:
        for n, s in NETS1.items(): r[n] += [tuple(p.split(".", 1)) for p in s.split()]
    return r


# ---------------------------------------------------------------- деталі: значення, корпус, опис, виробник, позначення виробника, № LCSC / JLCPCB (перевірено 26–27.12.2026)
R12 = ("R1206", "резистор 1206, 1 %, 0,25 Вт", "resistor 1206, 1 %, 0.25 W", "UNI-ROYAL")
PARTS = {
    "R1": ("47k",) + R12 + ("1206W4F4702T5E", "C25833"), "R2": ("10k",) + R12 + ("1206W4F1002T5E", "C17902"), "R3": ("10k",) + R12 + ("1206W4F1002T5E", "C17902"), "R4": ("10k",) + R12 + ("1206W4F1002T5E", "C17902"),
    **{r: ("1k",) + R12 + ("1206W4F1001T5E", "C4410") for r in ("R5", "R6", "R7", "R8", "R9")}, "R10": ("0R",) + R12 + ("1206W4F0000T5E", "C17888"),
    "C1": ("100uF 25V", "CP", "електролітичний, Ø6,3 × 11, крок 2,5", "electrolytic, Ø6.3 × 11, pitch 2.5", "CX (Chengxing)", "KM107M025E11RR0VH2FP0", "C26761"),
    "C2": ("100uF 25V", "CP", "електролітичний, Ø6,3 × 11, крок 2,5", "electrolytic, Ø6.3 × 11, pitch 2.5", "CX (Chengxing)", "KM107M025E11RR0VH2FP0", "C26761"),
    "C3": ("10uF", "C1206", "керамічний 1206, 50 В, X5R", "ceramic 1206, 50 V, X5R", "Samsung", "CL31A106KBHNNNE", "C13585"),
    **{c: ("100nF", "C1206", "керамічний 1206, 50 В, X7R", "ceramic 1206, 50 V, X7R", "Samsung", "CL31B104KBCNNNC", "C24497") for c in ("C4", "C5", "C6")},
    "D1": ("SS34", "SMA", "діод Шотткі 3 А 40 В, корпус SMA", "Schottky diode 3 A 40 V, SMA case", "MDD", "SS34", "C8678"),
    "F1": ("0.5A PTC", "F1812", "самовідновний запобіжник 1812, 0,5 А, 24 В", "resettable fuse 1812, 0.5 A, 24 V", "Littelfuse", "MINISMDC050F-2", "C2649901"),
}
F1_THT = ("MF-R050", "вивідний, 0,5 А, крок виводів 5,1", "leaded, 0.5 A, lead pitch 5.1", "Bourns", "MF-R050", "C208476")     # лише PCB-1: замість F1 1812
# модулі й проводи: № і назва — з docs/sborka/parts.py
MODULES = {"U1": (20, "Nano", "Nano (LGT8F328P, USB-C)"), "U2": (21, "Драйвер TMC2209", "TMC2209 driver (V985)"), "U3": (21, "Драйвер TMC2209", "TMC2209 driver (V985)"),
           "X1": (25, "Гніздо живлення", "Power socket"), "X2": (22, "Модуль MP1584", "MP1584 module"), "X3": (23, "Радіомодуль nRF24", "nRF24 radio module"),
           "X4": (24, "Модуль OLED", "OLED module"), "X5": (26, "Гніздо GX12-4", "GX12-4 socket"), "X6": (26, "Гніздо GX12-4", "GX12-4 socket")}
BODY = {"R1206": (3.2, 1.6, 0.55), "C1206": (3.2, 1.6, 1.8), "SMA": (4.6, 2.7, 2.4), "F1812": (4.5, 3.2, 1.2), "CP": (6.3, 6.3, 11.0)}   # розміри корпусів: довжина, ширина, висота


# ---------------------------------------------------------------- корпуси: площадки (номер, x, y, ширина, висота, радіус кута, отвір)
def two(p, w, h, r=0.25): return [("1", -p / 2, 0, w, h, r, 0), ("2", p / 2, 0, w, h, r, 0)]


CHIP = {"R1206": two(3.5, 1.4, 1.7), "C1206": two(3.5, 1.4, 1.7), "SMA": two(4.4, 2.0, 2.0), "F1812": two(4.5, 1.6, 3.4)}
CHIP["F1812H"] = [t[:6] + (1.0,) for t in two(5.2, 2.2, 3.4)]   # PCB-1: у площадках ще й отвори — підходить і вивідний MF-R050 (крок 5,1)


class Board:
    def __init__(s, num, d_mod):
        s.num, s.name = num, "FZ-1 PCB-%d v1" % num
        s.net = {rp: n for n, l in nets(num).items() for rp in l}
        s.parts, s.pads, s.tracks, s.vias, s.d_mod, s.gaps = {}, [], [], [], d_mod, []     # gaps — місця, де контур модуля на платі переривається (там стоїть напис)

    def _pad(s, ref, num, x, y, w, h, r, rot, drill, layer):
        s.pads.append(dict(ref=ref, num=num, net=s.net.get((ref, num)), x=round(x, 4), y=round(y, 4), w=w, h=h, r=min(w, h) / 2 if r is None else r, rot=rot, drill=drill, layer=layer))

    def modules(s, over={}, bare=()):                # Nano і два драйвери: місця — з макетної плати, не змінюються; bare — отвори без міді
        d, s.bare = s.d_mod, []
        rows = [("U1", NANO_A, 0, 0), ("U1", NANO_D, 0, 6)] + [(u, l, 17, k) for u, (kp, kl) in TMC_ROWS.items() for l, k in ((TMC_P, kp), (TMC_L, kl))]
        for ref, names, j0, k in rows:
            for i, n in enumerate(names):
                x, y = g(j0 + i, k)
                if (ref, n, k) in bare: s.bare.append((ref, n, x, y, 1.0)); continue
                s._pad(ref, "RST2" if n == "RST" and k == 6 else n, x, y, *over.get((ref, n, k), (d, d, None)), 0, 1.0, "*" if s.num == 2 else "B")
        for ref, fp in (("U1", "Nano"), ("U2", "TMC2209"), ("U3", "TMC2209")):
            x, y = g(0, 0) if ref == "U1" else g(17, TMC_ROWS[ref][0]); s.parts[ref] = dict(fp="%s_PCB%d" % (fp, s.num), x=x, y=y, rot=0, side="F")

    def chip(s, ref, kind, x, y, rot=0, side=None):  # SMD: площадка 1 — з боку −X (rot = 0), як видно згори
        side = side or ("B" if s.num == 1 else "F"); a = math.radians(rot); c, d = math.cos(a), math.sin(a)
        for n, dx, dy, w, h, r, dr in CHIP[kind]: s._pad(ref, n, x + c * dx - d * dy, y + d * dx + c * dy, w, h, r, rot, dr, side)
        s.parts[ref] = dict(fp="%s_FZ1" % kind, x=x, y=y, rot=rot, side=side)

    def cap(s, ref, plus, minus, d=1.9):             # електролітичний Ø6,3 × 11, крок виводів 2,5
        for n, (x, y) in (("1", plus), ("2", minus)): s._pad(ref, n, x, y, d, d, SQ if n == "1" else None, 0, 0.8, "*" if s.num == 2 else "B")     # плюс — квадратна площадка
        rot = round(math.degrees(math.atan2(minus[1] - plus[1], minus[0] - plus[0])))
        s.parts[ref] = dict(fp="CP_D6.3_P2.5_PCB%d" % s.num, x=(plus[0] + minus[0]) / 2, y=(plus[1] + minus[1]) / 2, rot=rot, side="F")

    def wires(s, ref, kind, pads):                   # площадки проводів: {назва: (x, y, ширина, висота, отвір)}
        for n, (x, y, w, h, dr) in pads.items(): s._pad(ref, n, x, y, w, h, SQ if n[-1] == "+" else None, 0, dr, "*" if s.num == 2 else "B")
        x, y = list(pads.values())[0][:2]; s.parts[ref] = dict(fp="Wires_%s_PCB%d" % (kind, s.num), x=x, y=y, rot=0, side="F")

    def jumper(s, ref, p, q, d=1.7):                 # дротяна перемичка: дві площадки з одним номером
        for x, y in (p, q): s._pad(ref, "1", x, y, d, d, None, 0, 0.8, "B")
        s.parts[ref] = dict(fp="Jumper_%s" % ref, x=p[0], y=p[1], rot=0, side="F", to=q)

    def t(s, net, w, *pts, layer="B"): s.tracks.append((net, w, [tuple(p) for p in pts], layer))
    def v(s, net, x, y, d=0.8, drill=0.4): s.vias.append((net, x, y, d, drill))
