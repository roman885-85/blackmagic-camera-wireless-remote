# -*- coding: utf-8 -*-
# Бібліотека KiCad проєкту: kicad/lib/FZ1.kicad_sym (умовні позначення) і FZ1.pretty (корпуси).
# Площадки корпусів беруться з board1.py / board2.py — тому бібліотека і плати завжди однакові.
import math, os, sys
sys.dont_write_bytecode = True
from fz1_design import *
from kisx import q, n, eff
import geom
HERE = os.path.dirname(os.path.abspath(__file__)); LIB = os.path.join(HERE, "..", "kicad", "lib")
U = 2.54

# ================================================================ умовні позначення
TX, TN = 1.8, 1.4                                     # розмір напису: назва виводу, номер виводу
SYM, TEXT = {}, {}                                    # назва → {вивід: [(x, y)]} у координатах позначення (мм, y вгору); назва → текст позначення


def prop(name, val, x=0, y=0, size=TX, hide=False, just=None):
    return '(property %s %s (at %s %s 0) (show_name no) (do_not_autoplace no)%s (effects (font (size %s %s))%s))' % (q(name), q(val), n(x), n(y), " (hide yes)" if hide else "", n(size), n(size), " (justify %s)" % just if just else "")


def pin(num, name, typ, x, y, ang, ln=U):
    return '(pin %s line (at %s %s %d) (length %s) (name %s (effects (font (size %s %s)))) (number %s (effects (font (size %s %s)))))' % (typ, n(x), n(y), ang, n(ln), q(name), n(TX), n(TX), q(num), *([n(0.05 if num == name else 1.1 if len(num) > 2 else TN)] * 2))   # номер, що збігається з назвою, вдруге не показувати


def rect(x0, y0, x1, y1, w=0.254, fill="background"): return '(rectangle (start %s %s) (end %s %s) (stroke (width %s) (type default)) (fill (type %s)))' % (n(x0), n(y0), n(x1), n(y1), n(w), fill)
def poly(pts, w=0.254, fill="none"): return '(polyline (pts %s) (stroke (width %s) (type default)) (fill (type %s)))' % (" ".join("(xy %s %s)" % (n(x), n(y)) for x, y in pts), n(w), fill)
def arc(a, m, b, w=0.254): return '(arc (start %s %s) (mid %s %s) (end %s %s) (stroke (width %s) (type default)) (fill (type none)))' % (*map(n, a), *map(n, m), *map(n, b), n(w))
def circ(x, y, r, w=0.254, fill="none"): return '(circle (center %s %s) (radius %s) (stroke (width %s) (type default)) (fill (type %s)))' % (n(x), n(y), n(r), n(w), fill)
def stext(t, x, y, size=TX, ang=0): return '(text %s (at %s %s %d) (effects (font (size %s %s))))' % (q(t), n(x), n(y), ang * 10, n(size), n(size))


def symbol(name, ref, value, fp, desc, pins, gfx, power=False, numbers=True, names=True, off=0.762, jump=False, hide_ref=False, refat=(0, 0), valat=(0, 0), just=None):
    SYM[name] = {}
    for p in pins: SYM[name].setdefault(p[0], []).append((p[3], p[4]))
    TEXT[name] = ('(symbol %s%s%s (pin_names (offset %s)%s) (exclude_from_sim no) (in_bom %s) (on_board yes) (in_pos_files yes) (duplicate_pin_numbers_are_jumpers %s) %s %s %s %s %s (symbol %s %s) (symbol %s %s) (embedded_fonts no))' % (
        q(name), " (power global)" if power else "", "" if numbers else " (pin_numbers (hide yes))", n(off), "" if names else " (hide yes)", "no" if power else "yes", "yes" if jump else "no",
        prop("Reference", ref, *refat, hide=hide_ref, just=just), prop("Value", value, *valat, just=just), prop("Footprint", fp, hide=True), prop("Datasheet", "", hide=True), prop("Description", desc, hide=True),
        q(name + "_0_1"), " ".join(gfx), q(name + "_1_1"), " ".join(pin(*p) for p in pins)))
    return TEXT[name]


def box(name, ref, value, fp, desc, L=(), R=(), T=(), B=(), hw=4, top=2, bot=2, numbers=False, gfx=(), rows=None):
    # L, R: (номер, назва, тип, ряд); T, B: (номер, назва, тип, стовпчик). Ряд 0 — y = 0; одиниця — 2,54 мм
    rr = rows or [p[3] for p in list(L) + list(R)]; y1, y0 = top * U - min(rr) * U, -max(rr) * U - bot * U
    pins = [(a, b, t, -(hw + 1) * U, -r * U, 0) for a, b, t, r in L] + [(a, b, t, (hw + 1) * U, -r * U, 180) for a, b, t, r in R]
    pins += [(a, b, t, c * U, y1 + U, 270) for a, b, t, c in T] + [(a, b, t, c * U, y0 - U, 90) for a, b, t, c in B]
    return symbol(name, ref, value, fp, desc, pins, [rect(-hw * U, y1, hw * U, y0)] + list(gfx), numbers=numbers, refat=(-hw * U, y1 + 1.6), valat=(-hw * U, y0 - 1.6), just="left")


def symbols():
    o = []
    left = [("D9", "CE", "output", 0), ("D10", "CSN", "output", 2), ("D13", "SCK", "output", 4), ("D11", "MOSI", "output", 6), ("D12", "MISO", "input", 8),
            ("A7", "OK", "input", 22), ("A4", "SDA", "bidirectional", 24), ("A5", "SCL", "output", 26), ("A0", "PSH", "input", 28), ("D2", "ENC_A", "input", 30), ("D3", "ENC_B", "input", 32), ("A3", "BAK", "input", 34)]
    right = [("D7", "DIR_Z", "output", 0), ("D6", "STEP_Z", "output", 2), ("D8", "EN", "output", 4), ("A2", "RX", "input", 6), ("A1", "TX", "output", 10), ("A6", "U_12V", "input", 16), ("D5", "DIR_F", "output", 30), ("D4", "STEP_F", "output", 32)]
    free = [("REF", -4), ("RST", -2), ("RST2", 0), ("RX0", 2), ("TX1", 4)]
    for nm, extra, d in (("Nano", [("VIN", 6)], "двостороння плата"), ("Nano_1L", [], "одностороння плата: VIN без площадки")):
        o.append(box(nm, "U", "Nano", "", "Nano LGT8F328P, USB-C; %s" % d, left, right, [("5V", "5V", "power_in", -3), ("3V3", "3V3", "power_out", 3)],
                     [("GND", "GND", "power_in", -6)] + [(a, a, "no_connect", c) for a, c in free + extra], hw=7, top=4, bot=4, numbers=True))
    o.append(box("TMC2209", "U", "TMC2209", "", "Драйвер TMC2209 V985, формат StepStick",
                 [("DIR", "DIR", "input", 0), ("STEP", "STEP", "input", 2), ("EN", "EN", "input", 4), ("PDN", "PDN", "bidirectional", 6), ("CLK", "CLK", "no_connect", 11), ("UART", "UART", "no_connect", 14)],
                 [("1A", "1A", "output", 0), ("1B", "1B", "output", 2), ("2A", "2A", "output", 4), ("2B", "2B", "output", 6), ("MS1", "MS1", "input", 11), ("MS2", "MS2", "input", 14)], [("VDD", "VDD", "power_in", -2), ("VM", "VM", "power_in", 2)], [("GND", "GND", "power_in", 0)], hw=5, top=4, bot=3))
    o.append(box("MP1584", "X", "MP1584", "", "Проводи до модуля MP1584 (лежить під платою)", [("IN+", "IN+", "power_in", 0), ("IN-", "IN−", "passive", 4)], [("OUT+", "OUT+", "power_out", 0), ("OUT-", "OUT−", "passive", 4)], hw=5))
    o.append(box("nRF24", "X", "nRF24", "", "Проводи до радіомодуля nRF24", [], [("3V3", "3V3", "power_in", -2), ("CE", "CE", "input", 0), ("CSN", "CSN", "input", 2), ("SCK", "SCK", "input", 4), ("MOSI", "MOSI", "input", 6), ("MISO", "MISO", "output", 8), ("GND", "GND", "power_in", 10)], hw=4))
    o.append(box("OLED", "X", "OLED", "", "Проводи до модуля OLED (екран, енкодер, дві кнопки)", [], [("VCC", "VCC", "power_in", -2), ("CON", "CON", "output", 0), ("SDA", "SDA", "bidirectional", 2), ("SCL", "SCL", "input", 4), ("PSH", "PSH", "output", 6), ("TRA", "TRA", "output", 8), ("TRB", "TRB", "output", 10), ("BAK", "BAK", "output", 12), ("GND", "GND", "power_in", 14)], hw=4))
    o.append(box("GX12-4", "X", "GX12-4", "", "Проводи до гнізда GX12-4: номер = контакт гнізда", [("1", "1A", "passive", 0), ("2", "1B", "passive", 2), ("3", "2A", "passive", 4), ("4", "2B", "passive", 6)], hw=3, numbers=True))
    o.append(box("DC", "X", "DC", "", "Проводи до гнізда живлення: плюс — центральний контакт", [], [("+", "+", "passive", 0), ("-", "−", "passive", 4)], hw=4))
    two = lambda a="passive": [("1", "", a, -2 * U, 0, 0), ("2", "", a, 2 * U, 0, 180)]
    o.append(symbol("R", "R", "R", "FZ1:R1206_FZ1", "Резистор", two(), [rect(-U, -1.0, U, 1.0, fill="none")], numbers=False, names=False, refat=(0, 2.2), valat=(0, -2.6)))
    o.append(symbol("PTC", "F", "PTC", "FZ1:F1812_FZ1", "Самовідновний запобіжник", two(), [rect(-U, -1.0, U, 1.0, fill="none"), poly([(-2.2, -1.9), (-1.3, -1.9), (1.7, 1.9)])], numbers=False, names=False, refat=(0, 3.1), valat=(0, -3.4)))
    o.append(symbol("SS34", "D", "SS34", "FZ1:SMA_FZ1", "Діод Шотткі: 1 — катод (смужка), 2 — анод", [("2", "A", "passive", -2 * U, 0, 0), ("1", "K", "passive", 2 * U, 0, 180)],
                    [poly([(-1.27, 1.27), (-1.27, -1.27), (1.27, 0), (-1.27, 1.27)]), poly([(0.8, 0.9), (0.8, 1.27), (1.27, 1.27), (1.27, -1.27), (1.74, -1.27), (1.74, -0.9)]), poly([(-U, 0), (-1.27, 0)]), poly([(1.27, 0), (U, 0)])], numbers=False, names=False, refat=(0, 2.6), valat=(0, -2.9)))
    pc = [("1", "", "passive", 0, U, 270, 1.8), ("2", "", "passive", 0, -U, 90, 1.8)]
    o.append(symbol("C", "C", "C", "FZ1:C1206_FZ1", "Керамічний конденсатор", pc, [poly([(-1.9, 0.74), (1.9, 0.74)], 0.4), poly([(-1.9, -0.74), (1.9, -0.74)], 0.4)], numbers=False, names=False, refat=(2.6, 1.2), valat=(2.6, -1.2), just="left"))
    o.append(symbol("CP", "C", "CP", "", "Електролітичний конденсатор: 1 — плюс", pc, [rect(-1.9, 1.05, 1.9, 0.5, fill="none"), rect(-1.9, -0.5, 1.9, -1.05, fill="outline"), poly([(-2.6, 1.9), (-1.6, 1.9)]), poly([(-2.1, 1.4), (-2.1, 2.4)])], numbers=False, names=False, refat=(2.6, 1.2), valat=(2.6, -1.2), just="left"))
    o.append(symbol("Jumper", "W", "провід", "", "Дротяна перемичка в ізоляції (лише одностороння плата)", [("1", "", "passive", -2 * U, 0, 0), ("1", "", "passive", 2 * U, 0, 180)], [circ(-U + 0.4, 0, 0.4), circ(U - 0.4, 0, 0.4), arc((-U + 0.6, 0.35), (0, 1.5), (U - 0.6, 0.35))], numbers=False, names=False, jump=True, refat=(0, 3.0), valat=(0, -2.2)))
    for nm in ("+12V", "+5V", "+3V3"):
        o.append(symbol(nm, "#PWR", nm, "", "Живлення " + nm, [("1", "", "power_in", 0, 0, 90, 0)], [poly([(-0.9, 1.4), (0, 2.7), (0.9, 1.4)]), poly([(0, 0), (0, 2.7)])], power=True, numbers=False, names=False, hide_ref=True, refat=(0, -2.5), valat=(0, 4.0)))
    o.append(symbol("GND", "#PWR", "GND", "", "Мінус (спільний)", [("1", "", "power_in", 0, 0, 270, 0)], [poly([(0, 0), (0, -1.27)]), poly([(-1.5, -1.27), (1.5, -1.27)], 0.4), poly([(-0.95, -1.95), (0.95, -1.95)], 0.4), poly([(-0.4, -2.6), (0.4, -2.6)], 0.4)], power=True, numbers=False, names=False, hide_ref=True, refat=(0, -6), valat=(0, -4.2)))
    o.append(symbol("PWR_FLAG", "#FLG", "PWR_FLAG", "", "Позначка для перевірки ERC: звідси йде живлення", [("1", "", "power_out", 0, 0, 90, 0)], [poly([(0, 0), (0, 1.27), (-1.0, 1.9), (0, U), (1.0, 1.9), (0, 1.27)])], power=True, numbers=False, names=False, hide_ref=True, refat=(0, 4), valat=(0, 3.6)))
    return "(kicad_symbol_lib (version 20251024) (generator \"fz1_gen_lib\") (generator_version \"10.0\")\n%s\n)\n" % "\n".join(o)


# ================================================================ корпуси
DESC = {"Nano": "Nano LGT8F328P на своїх штирях 2,54", "TMC2209": "Драйвер TMC2209 V985 (StepStick) на своїх штирях 2,54", "R1206": "Резистор 1206, паяти рукою", "C1206": "Конденсатор 1206, паяти рукою", "SMA": "Діод SMA (DO-214AC): 1 — катод, 2 — анод",
        "F1812": "Запобіжник 1812", "F1812H": "Запобіжник 1812 або вивідний MF-R050 (крок 5,1)", "CP": "Електролітичний Ø6,3, крок 2,5: 1 — плюс", "Wires": "Площадки проводів", "Jumper": "Дротяна перемичка в ізоляції"}
MODEL = {"R1206": ("Resistor_SMD.3dshapes/R_1206_3216Metric", 0, 1), "C1206": ("Capacitor_SMD.3dshapes/C_1206_3216Metric", 0, 1), "SMA": ("Diode_SMD.3dshapes/D_SMA", 0, 1),
         "CP": ("Capacitor_THT.3dshapes/CP_Radial_D6.3mm_P2.50mm", -1.25, 1.746)}
OWN = {"Nano": ("Nano", -3.81, -1.28, 2.5), "TMC2209": ("TMC2209", 8.89, 6.35, 2.5), "Jumper": ("", 0, 0, 0), "F1812": ("PTC_1812", 0, 0, 0), "F1812H": ("PTC_1812", 0, 0, 0)}     # власні моделі (gen_3d.py): файл, зсув; 2,5 — пластик штирової планки


def line(x0, y0, x1, y1, w=0.15, layer="F.SilkS"): return "(fp_line (start %s %s) (end %s %s) (stroke (width %s) (type solid)) (layer %s))" % (n(x0), n(y0), n(x1), n(y1), n(w), q(layer))
def prect(x0, y0, x1, y1, w, layer): return "(fp_rect (start %s %s) (end %s %s) (stroke (width %s) (type solid)) (fill no) (layer %s))" % (n(x0), n(y0), n(x1), n(y1), n(w), q(layer))
def pcirc(x, y, r, w, layer): return "(fp_circle (center %s %s) (end %s %s) (stroke (width %s) (type solid)) (fill no) (layer %s))" % (n(x), n(y), n(x + r), n(y), n(w), q(layer))
def parc(cx, cy, r, a0, a1, w=0.15, layer="F.SilkS"):
    p = lambda a: (cx + r * math.cos(math.radians(a)), cy + r * math.sin(math.radians(a))); a, m, b = p(a0), p((a0 + a1) / 2), p(a1)
    return "(fp_arc (start %s %s) (mid %s %s) (end %s %s) (stroke (width %s) (type solid)) (layer %s))" % (*map(n, a), *map(n, m), *map(n, b), n(w), q(layer))
def ppoly(pts, layer): return "(fp_poly (pts %s) (stroke (width 0) (type solid)) (fill yes) (layer %s))" % (" ".join("(xy %s %s)" % (n(x), n(y)) for x, y in pts), q(layer))


def pad(p, x, y, board, d13=False):
    m = min(p["w"], p["h"]); rr = p["r"] / m
    shp = "roundrect" if rr < 0.499 else ("circle" if p["w"] == p["h"] else "oval"); ext = " (roundrect_rratio %s)" % n(rr) if shp == "roundrect" else ""
    if p["drill"]:
        lay = '"*.Cu" "*.Mask"' if p["layer"] == "*" else '"*.Cu" "B.Mask"' if p["ref"] != "F1" else '"*.Cu" "F.Mask"'
        if d13: lay = '"*.Cu" "F.Mask"' if p["layer"] == "*" else '"*.Cu"'
        return "(pad %s thru_hole %s (at %s %s) (size %s %s) (drill %s) (layers %s)%s%s)" % (q(p["num"]), shp, n(x), n(y), n(p["w"]), n(p["h"]), n(p["drill"]), lay, " (remove_unused_layers no)", ext)
    return '(pad %s smd %s (at %s %s) (size %s %s) (layers "F.Cu" "F.Mask" "F.Paste")%s)' % (q(p["num"]), shp, n(x), n(y), n(p["w"]), n(p["h"]), ext)


def d13mask(x, y, r):
    # У коробок, надрукованих до 27.12.2026, круглий опорний стовпчик Ø5 підходить на 0,45 мм до центра виводу D13: тут маска відкрита лише праворуч (і вузьке кільце навколо отвору), щоб припій не ліг на стовпчик.
    a0 = math.acos(-0.33 / r); pts = [(x + r * math.cos(a), y + r * math.sin(a)) for a in [(-a0 + 2 * a0 * i / 32) for i in range(33)]]
    return [ppoly(pts, "B.Mask"), "(fp_circle (center %s %s) (end %s %s) (stroke (width 0) (type solid)) (fill yes) (layer \"B.Mask\"))" % (n(x), n(y), n(x + 0.62), n(y))]


def clipped(b, ref, q0, q1, w=0.15, e=0.2):            # лінія контуру без ділянок, де вона лягла б на площадку, отвір, перемичку чи сусідню деталь
    at = [(v["x"], v["y"]) for v in b.parts.values() if v["fp"] == b.parts[ref]["fp"]]; L = math.hypot(q1[0] - q0[0], q1[1] - q0[1]); m = int(L / 0.05); ob = []
    for p in b.pads:
        if p["layer"] != "B": ob.append((geom.shape(p["x"], p["y"], p["w"], p["h"], p["r"], p["rot"]), e))
        elif p["drill"]: ob.append((([(p["x"], p["y"])], p["drill"] / 2 + 0.08), 0.1))      # одностороння: згори лише отвір
    for r, pt in b.parts.items():
        if "to" in pt: ob.append((([(pt["x"], pt["y"]), pt["to"]], 0.15), e))
        k = pt["fp"].split("_")[0]
        if k == "CP": ob.append((([(pt["x"], pt["y"])], 3.17), e))
        elif k in BODY and pt["side"] == "F": ob.append((geom.shape(pt["x"], pt["y"], BODY[k][0], BODY[k][1] + 0.3, 0, pt["rot"]), e))
    ob += [(geom.shape(*t, 0), 0.1) for t in b.gaps]
    ob += [(([(x, y)], R_SCREW), 0.0) for _, x, y in HOLES] + [(([(v[1], v[2])], v[4] / 2), 0.1) for v in b.vias]; out, st = [], None
    for i in range(m + 1):
        f = i / m; x, y = q0[0] + f * (q1[0] - q0[0]), q0[1] + f * (q1[1] - q0[1]); ok = all(X0 + 0.35 < px + x < X1 - 0.35 and Y0 + 0.35 < py - y < Y1 - 0.35 and all(geom.dist(([(px + x, py - y)], w / 2), o) >= d for o, d in ob) for px, py in at)     # однаковий корпус у двох місцях (драйвери) — придатний для обох
        if ok and st is None: st = (x, y)
        if st is not None and (not ok or i == m):
            en = (x, y) if ok else last
            if math.hypot(en[0] - st[0], en[1] - st[1]) > 0.6: out.append(line(*st, *en, w))
            st = None
        last = (x, y)
    return out


def footprint(b, ref):
    part = b.parts[ref]; name = part["fp"]; kind = name.split("_")[0]; a = math.radians(-part["rot"]); c, s = math.cos(a), math.sin(a)
    P = []
    for p in b.pads:
        if p["ref"] == ref: dx, dy = p["x"] - part["x"], p["y"] - part["y"]; P.append((p, c * dx - s * dy, -(s * dx + c * dy)))
    P = [(p, round(x, 4) + 0.0, round(y, 4) + 0.0) for p, x, y in P]
    bare = [(x - part["x"], -(y - part["y"]), d) for r, nm, x, y, d in b.bare if r == ref]
    xs = [x for _, x, y in P] + [t[0] for t in bare]; ys = [y for _, x, y in P] + [t[1] for t in bare]; x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
    smd = all(p["layer"] == "F" or (p["layer"] == "B" and kind in CHIP) for p, _, _ in P); g = []
    if kind in CHIP:
        L, Wd, H = BODY["F1812" if kind == "F1812H" else kind]; w, h = P[0][0]["w"], P[0][0]["h"]; X, Y = max(abs(x) for _, x, y in P) + w / 2 + 0.1, max(h, Wd) / 2 + 0.1; k = abs(P[0][1]) - w / 2 - 0.2
        g += [prect(-L / 2, -Wd / 2, L / 2, Wd / 2, 0.1, "F.Fab"), prect(-X, -Y, X, Y, 0.05, "F.CrtYd")]
        if kind == "SMA": g += [ppoly([(-0.45, 0), (0.55, -0.75), (0.55, 0.75)], "F.SilkS"), line(-0.62, -0.8, -0.62, 0.8, 0.25), line(-L / 2 + 0.6, -Wd / 2, -L / 2 + 0.6, Wd / 2, 0.1, "F.Fab")]     # знак діода між площадками: риска — катод (площадка 1)
        else: e = 0.05 if kind[:2] == "F1" else 0.12; g += [line(-k, -Wd / 2 - e, k, -Wd / 2 - e), line(-k, Wd / 2 + e, k, Wd / 2 + e)]
        ry, vy = -Y - 0.9, Y + 0.9
    elif kind == "CP":
        sd = [(3.02 * math.cos(math.radians(t)), 3.02 * math.sin(math.radians(t))) for t in range(-42, 43, 3)]
        g += [pcirc(0, 0, 3.15, 0.1, "F.Fab"), pcirc(0, 0, 3.2, 0.05, "F.CrtYd"), pcirc(0, 0, 3.1, 0.15, "F.SilkS"), ppoly(sd, "F.SilkS")]     # зафарбований край — мінус
        ry, vy = -4.4, 4.4
    elif kind in ("Nano", "TMC2209"):
        (ax, ay, bx, by) = (-3.81, -1.28 - 6 * U, 39.39, 1.28) if kind == "Nano" else (-1.27, -1.27 - 5 * U, 7 * U + 1.27, 1.27)
        g += [prect(ax, ay, bx, by, 0.1, "F.Fab")]
        for q0, q1 in (((ax, ay), (bx, ay)), ((bx, ay), (bx, by)), ((bx, by), (ax, by)), ((ax, by), (ax, ay))): g += clipped(b, ref, q0, q1)
        for y in (y0, y1): g.append(prect(x0 - 1.27, y - 1.27, x1 + 1.27, y + 1.27, 0.05, "F.CrtYd"))
        if kind == "Nano": g += [prect(ax - 0.9, -7.62 - 4.5, ax + 6.4, -7.62 + 4.5, 0.1, "F.Fab"), ]
        if kind == "Nano":                            # контур гнізда USB-C: цим боком до вікна коробки
            u = [(ax + 0.3, -11.0), (ax + 6.4, -11.0), (ax + 6.4, -4.24), (ax + 0.3, -4.24)]
            for q0, q1 in zip(u, u[1:]): g += clipped(b, ref, q0, q1)
        ry, vy = -7.62, -5.6
    elif kind == "Jumper":
        qx, qy = P[1][1], P[1][2]; L = math.hypot(qx, qy); ux, uy = qx / L, qy / L; e = 1.15
        g += [line(ux * e, uy * e, qx - ux * e, qy - uy * e, 0.3), line(0, 0, qx, qy, 0.1, "F.Fab")]; ry, vy = -1.8, 1.8
    else: ry, vy = y0 - 2.2, y1 + 2.2
    fl = []
    for p, x, y in P:
        d13 = p["ref"] == "U1" and p["num"] == "D13"; fl.append(pad(p, x, y, b.num, d13))
        if d13: g += d13mask(x, y, p["w"] / 2 + 0.05)
    for x, y, d in bare: fl.append('(pad "" np_thru_hole circle (at %s %s) (size %s %s) (drill %s) (layers "*.Cu" "*.Mask"))' % (n(x), n(y), n(d), n(d), n(d)))
    mdl = ""
    if kind in MODEL:
        f, ox, sz = MODEL[kind]; mdl = ' (model "${KICAD10_3DMODEL_DIR}/%s.step" (offset (xyz %s 0 0)) (scale (xyz 1 1 %s)) (rotate (xyz 0 0 0)))' % (f, n(ox), n(sz))
    if kind in OWN: f, ox, oy, oz = OWN[kind]; mdl = ' (model "${KIPRJMOD}/../lib/FZ1.3dshapes/%s.wrl" (offset (xyz %s %s %s)) (scale (xyz 1 1 1)) (rotate (xyz 0 0 0)))' % (f or name, n(ox), n(oy), n(oz))
    val = {"CP": "100uF 25V", "SMA": "SS34"}.get(kind, name)
    txt = lambda k, v, y, lay: '(property %s %s (at 0 %s 0) (layer %s)%s (effects (font (size 1 1) (thickness 0.15))))' % (q(k), q(v), n(y), q(lay), " (hide yes)" if lay == "F.Fab" and k != "Value" else "")
    x_attr = " exclude_from_pos_files exclude_from_bom" if kind in ("Jumper", "Wires") else ""
    return name, '(footprint %s (version 20260206) (generator "fz1_gen_lib") (generator_version "10.0") (layer "F.Cu") (descr %s) (tags "FZ-1") %s %s (attr %s%s) (duplicate_pad_numbers_are_jumpers %s)%s\n  %s\n  %s\n  (embedded_fonts no)%s)\n' % (
        q(name), q(DESC[kind]), txt("Reference", "REF**", ry, "F.SilkS"), txt("Value", val, vy, "F.Fab"), "smd" if smd and kind != "F1812H" else "through_hole", x_attr, "yes" if kind == "Jumper" else "no",
        ' (jumper_pad_groups ("1" "2"))' if ref == "R10" else "", "\n  ".join(g), "\n  ".join(fl), mdl)


def hole():
    return "MountingHole_M3", '(footprint "MountingHole_M3" (version 20260206) (generator "fz1_gen_lib") (generator_version "10.0") (layer "F.Cu") (descr "Отвір Ø3,2 під гвинт M3 × 6 напівкруглий (голівка Ø5,7), без металізації") (tags "FZ-1") (property "Reference" "H" (at 0 -4 0) (layer "F.Fab") (hide yes) (effects (font (size 1 1) (thickness 0.15)))) (property "Value" "M3" (at 0 4 0) (layer "F.Fab") (hide yes) (effects (font (size 1 1) (thickness 0.15)))) (attr board_only exclude_from_pos_files exclude_from_bom)\n  %s\n  %s\n  (pad "" np_thru_hole circle (at 0 0) (size 3.2 3.2) (drill 3.2) (layers "*.Cu" "*.Mask"))\n  (embedded_fonts no))\n' % (pcirc(0, 0, 2.85, 0.1, "F.Fab"), pcirc(0, 0, R_SCREW, 0.05, "F.CrtYd"))


def build():
    out = {}; f = hole(); out[f[0]] = f[1]
    for m in ("board1", "board2"):
        b = __import__(m).B
        for ref in b.parts:
            nm, tx = footprint(b, ref)
            if ref == "R10": nm = "R1206J_FZ1"; tx = tx.replace("R1206_FZ1", nm, 2)
            if nm in out and out[nm] != tx: sys.exit("корпус %s у різних місцях різний (%s)" % (nm, ref))
            out[nm] = tx
    d = os.path.join(LIB, "FZ1.pretty"); os.makedirs(d, exist_ok=True)
    open(os.path.join(LIB, "FZ1.kicad_sym"), "w", encoding="utf-8").write(symbols())
    old = {x for x in os.listdir(d) if x.endswith(".kicad_mod")}
    for nm, tx in out.items(): open(os.path.join(d, nm + ".kicad_mod"), "w", encoding="utf-8").write(tx)
    extra = old - {k + ".kicad_mod" for k in out}
    print("бібліотека: позначень %d, корпусів %d%s" % (len(SYM), len(out), ("; зайві файли: " + ", ".join(sorted(extra))) if extra else ""))


symbols()                                             # заповнює SYM (місця виводів) для gen_sch.py
if __name__ == "__main__": build()
