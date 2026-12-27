# -*- coding: utf-8 -*-
# Схеми KiCad обох плат: kicad/fz1-pcb1/fz1-pcb1.kicad_sch і kicad/fz1-pcb2/fz1-pcb2.kicad_sch (аркуш A3, блоки за призначенням).
# Одиниця розмітки — 2,54 мм; y — вниз. З'єднання креслиться проводами; netlist потім незалежно звіряє verify.py.
import json, os, sys
sys.dont_write_bytecode = True
from fz1_design import *
from kisx import q, n, uid
import gen_lib
U = 2.54; HERE = os.path.dirname(os.path.abspath(__file__)); KI = os.path.join(HERE, "..", "kicad")
KIND = {"R": "R", "C": "C", "D": "SS34", "F": "PTC", "W": "Jumper"}


def project(num, prj):                                # правила плати: ті самі межі перевіряє DRC
    one = num == 1; err = "annular_width clearance copper_edge_clearance courtyards_overlap creepage drill_out_of_range footprint footprint_type_mismatch hole_clearance hole_near_hole hole_to_hole invalid_outline item_on_disabled_layer items_not_allowed length_out_of_range malformed_courtyard padstack shorting_items solder_mask_bridge starved_thermal through_hole_pad_without_hole track_width tracks_crossing unconnected_items unresolved_variable zone_has_empty_net zones_intersect extra_footprint missing_footprint net_conflict duplicate_footprints footprint_symbol_mismatch footprint_symbol_field_mismatch lib_footprint_mismatch lib_footprint_issues silk_over_copper silk_overlap silk_edge_clearance text_height text_thickness connection_width isolated_copper track_dangling via_dangling holes_co_located copper_sliver mirrored_text_on_front_layer nonmirrored_text_on_back_layer npth_inside_courtyard".split()
    cls = lambda name, w, pr: dict(name=name, clearance=0.33 if one else 0.25, track_width=w, via_diameter=0.8, via_drill=0.4, microvia_diameter=0.3, microvia_drill=0.1, diff_pair_gap=0.25, diff_pair_via_gap=0.25, diff_pair_width=0.2, bus_width=12, wire_width=6, line_style=0, priority=pr, pcb_color="rgba(0, 0, 0, 0.000)", schematic_color="rgba(0, 0, 0, 0.000)")
    return {"board": {"design_settings": {
        "defaults": dict(silk_line_width=0.15, silk_text_size_h=1.0, silk_text_size_v=1.0, silk_text_thickness=0.15, board_outline_line_width=0.1, courtyard_line_width=0.05, fab_line_width=0.1, zones=dict(min_clearance=0.5 if one else 0.3)),
        "rules": dict(min_clearance=0.3 if one else 0.25, min_track_width=0.5 if one else 0.3, min_copper_edge_clearance=0.3, min_hole_clearance=0.3 if one else 0.25, min_hole_to_hole=0.5, min_through_hole_diameter=0.4, min_via_annular_width=0.3 if one else 0.2, min_via_diameter=0.8, min_connection=0.4 if one else 0.25, min_resolved_spokes=1, min_silk_clearance=0.12, min_text_height=1.0, min_text_thickness=0.15, max_error=0.005, solder_mask_to_copper_clearance=0.0, allow_blind_buried_vias=False, allow_microvias=False),
        "rule_severities": {k: "error" for k in err}, "track_widths": [0.0, 0.5, 0.6, 1.2, 2.0] if one else [0.0, 0.3, 0.6, 1.5, 2.0], "via_dimensions": [dict(diameter=0.0, drill=0.0), dict(diameter=0.8, drill=0.4)], "drc_exclusions": [], "meta": dict(filename="board_design_settings.json", version=2)}},
        "boards": [], "cvpcb": {"equivalence_files": []}, "libraries": {"pinned_footprint_libs": [], "pinned_symbol_libs": []}, "meta": {"filename": prj + ".kicad_pro", "version": 3},
        "net_settings": {"classes": [cls("Default", 0.6 if one else 0.3, 2147483647), cls("Power", 1.5, 0)], "meta": {"version": 4}, "net_colors": None, "netclass_assignments": None, "netclass_patterns": [dict(netclass="Power", pattern=x) for x in ("GND", "+12V", "+5V", "/+12V_IN", "/+12V_F")]},
        "pcbnew": {"last_paths": {}, "page_layout_descr_file": ""}, "schematic": {"drawing": {"default_line_thickness": 6.0, "default_text_size": 63.0}, "legacy_lib_dir": "", "legacy_lib_list": []}, "sheets": [], "text_variables": {}}


class Sch:
    def __init__(s, num):
        s.num, s.prj = num, "fz1-pcb%d" % num; s.root = uid(s.prj, "root"); s.o, s.lines, s.labels, s.used, s.at, s.k, s.nc = [], [], [], set(), {}, 0, []
        s.b = __import__("board%d" % num).B

    def pins(s, sym, x, y, rot=0):                    # місця виводів на аркуші (в одиницях 2,54)
        r = {}
        for num, l in gen_lib.SYM[sym].items():
            for px, py in l:
                a, b = px / U, py / U
                if rot == 90: a, b = -b, a
                if rot == 180: a, b = -a, -b
                if rot == 270: a, b = b, -a
                r.setdefault(num, []).append((round(x + a, 3), round(y - b, 3)))
        return r

    def put(s, ref, sym, x, y, rot=0, value="", fields=None, fp=None, extra=()):
        s.used.add(sym); s.k += 1; P = s.pins(sym, x, y, rot); s.at[ref] = P
        if fp is None: fp = "FZ1:" + s.b.parts[ref]["fp"] if ref in s.b.parts else ""
        if ref == "R10": fp = "FZ1:R1206J_FZ1"
        pw = ref.startswith("#"); f = fields or [(0, 0, None), (0, 0, None)]
        def pr(k, v, t, hide=False, size=gen_lib.TX):
            dx, dy, just = t; return '(property %s %s (at %s %s %d)%s (show_name no) (do_not_autoplace no) (effects (font (size %s %s))%s))' % (q(k), q(v), n((x + dx) * U), n((y + dy) * U), 90 if rot in (90, 270) else 0, " (hide yes)" if hide else "", n(size), n(size), " (justify %s)" % just if just else "")
        yes = "no" if pw or ref[0] in "XW" else "yes"; o = '(symbol (lib_id %s) (at %s %s %d) (unit 1) (body_style 1) (exclude_from_sim no) (in_bom %s) (on_board yes) (in_pos_files %s) (dnp no) (uuid %s) ' % (q("FZ1:" + sym), n(x * U), n(y * U), rot, yes, yes, uid(s.prj, "sym", ref))
        o += pr("Reference", ref, f[0], pw) + pr("Value", value or sym, f[1], sym == "PWR_FLAG") + pr("Footprint", fp, (0, 0, None), True) + pr("Datasheet", "", (0, 0, None), True) + pr("Description", "", (0, 0, None), True)
        for k, v in extra: o += pr(k, v, (0, 0, None), True)
        for num, l in P.items():
            for i in range(len(l)): o += ' (pin %s (uuid %s))' % (q(num), uid(s.prj, "pin", ref, num, i))
        s.o.append(o + ' (instances (project %s (path %s (reference %s) (unit 1)))))' % (q(s.prj), q("/" + s.root.strip('"')), q(ref)))
        return P

    def part(s, ref, x, y, rot=0, up=False):                    # R, C, D, F, W — значення з fz1_design.PARTS
        k = KIND[ref[0]]; val = PARTS[ref][0] if ref in PARTS else "провід"
        if k == "C" and PARTS[ref][1] == "CP": k = "CP"
        h = {"R": ((-0.35, -0.95, "right"), (0.1, -0.95, "left")), "SS34": ((0, -1.05, None), (0, 1.25, None)), "PTC": ((0, -1.25, None), (0, 1.35, None)), "Jumper": ((0, -1.1, None), (0, 0.9, None))}
        f = [(1.15, -0.45, "left"), (1.15, 0.45, "left")] if k in ("C", "CP") else [(0.75, 0.5, "right"), (0.75, -0.1, "right")] if rot else h[k]
        if rot in (90, 270) and k == "R": j = "left" if rot == 270 else "right"; f = [(0.75, -0.45, j), (0.75, 0.45, j)]
        if rot == 180: f = [(-0.35, -0.95, "left"), (0.1, -0.95, "right")]
        mf = [("Manufacturer", PARTS[ref][4]), ("MPN", PARTS[ref][5]), ("LCSC", PARTS[ref][6])] if ref in PARTS else []
        s.put(ref, k, x, y, rot, val, f, extra=mf)
        return s.at[ref]

    def pwr(s, name, x, y, flag=False):               # живлення: стрілка вгору або GND вниз
        r = ("#FLG%02d" if name == "PWR_FLAG" else "#PWR%02d") % (s.k + 1)
        s.put(r, name, x, y, 0, name, [(0, 0, None), (0, 1.62 if name == "GND" else -1.5, None)])

    def w(s, *pts): s.lines += [(tuple(map(float, a)), tuple(map(float, b))) for a, b in zip(pts, pts[1:]) if a != b]
    def lab(s, t, x, y, rot=0): s.labels.append((t, x, y, rot))
    def text(s, t, x, y, size=1.8, bold=False, just="left", ang=0):
        s.k += 1; s.o.append('(text %s (exclude_from_sim no) (at %s %s %d) (effects (font (size %s %s)%s)%s) (uuid %s))' % (q(t), n(x * U), n(y * U), ang, n(size), n(size), " (thickness %s) (bold yes)" % n(size * 0.16) if bold else "", "" if just == "center" else " (justify %s)" % just, uid(s.prj, "text", s.k)))

    def frame(s, x0, y0, x1, y1, uk, en):
        s.k += 1; s.o.append('(rectangle (start %s %s) (end %s %s) (stroke (width 0.2) (type dash) (color 90 90 90 1)) (fill (type none)) (uuid %s))' % (n(x0 * U), n(y0 * U), n(x1 * U), n(y1 * U), uid(s.prj, "frame", s.k)))
        s.text("%s / %s" % (uk, en), x0 + 0.7, y0 + 1.1, 2.4, True)

    def box(s, ref, sym, x, y, hw, top, value):       # модуль або роз'єм: позначення й назва — рядком над рамкою
        return s.put(ref, sym, x, y, 0, value, [(-hw, -top - 0.65, "left"), (-hw + 2.1, -top - 0.65, "left")])

    def finish(s):
        pins = [p for P in s.at.values() for l in P.values() for p in l]; ends = [p for l in s.lines for p in l]; hot = set(pins) | set(ends)
        seg = []
        for a, b in s.lines:                          # поділити проводи в місцях відгалужень
            inner = [p for p in hot if p not in (a, b) and ((a[0] == b[0] == p[0] and min(a[1], b[1]) < p[1] < max(a[1], b[1])) or (a[1] == b[1] == p[1] and min(a[0], b[0]) < p[0] < max(a[0], b[0])))]
            c = sorted(set([a, b] + inner)); seg += list(zip(c, c[1:]))
        seg = sorted(set(seg)); cnt = {}
        for a, b in seg:
            if a[0] != b[0] and a[1] != b[1]: sys.exit("%s: косий провід %s %s" % (s.prj, a, b))
            for p in (a, b): cnt[p] = cnt.get(p, 0) + 1
        for p in set(pins): cnt[p] = cnt.get(p, 0) + pins.count(p)
        for i, (a, b) in enumerate(seg): s.o.append('(wire (pts (xy %s %s) (xy %s %s)) (stroke (width 0) (type default)) (uuid %s))' % (n(a[0] * U), n(a[1] * U), n(b[0] * U), n(b[1] * U), uid(s.prj, "wire", a, b)))
        for p, c in sorted(cnt.items()):
            if c > 2: s.o.append('(junction (at %s %s) (diameter 0) (color 0 0 0 0) (uuid %s))' % (n(p[0] * U), n(p[1] * U), uid(s.prj, "j", p)))
        for i, (t, x, y, r) in enumerate(s.labels): s.o.append('(label %s (at %s %s %d) (effects (font (size 1.6 1.6)) (justify %s bottom)) (uuid %s))' % (q(t), n(x * U), n(y * U), r, "right" if r == 180 else "left", uid(s.prj, "label", t, i)))
        for x, y in s.nc: s.o.append('(no_connect (at %s %s) (uuid %s))' % (n(x * U), n(y * U), uid(s.prj, "nc", x, y)))
        lib = "\n".join(gen_lib.TEXT[k].replace("(symbol " + q(k), "(symbol " + q("FZ1:" + k), 1) for k in sorted(s.used))
        d = os.path.join(KI, s.prj); os.makedirs(d, exist_ok=True)
        t = '(kicad_sch (version 20260306) (generator "eeschema") (generator_version "10.0") (uuid %s) (paper "A3") (title_block (title %s) (date "2026-12-27") (rev "1") (company "FZ-1") (comment 1 %s) (comment 2 %s))\n(lib_symbols %s)\n%s\n(sheet_instances (path "/" (page "1"))) (embedded_fonts no))\n' % (
            s.root, q(s.b.name + (" — плата одностороння / single-sided board" if s.num == 1 else " — плата двостороння / two-layer board")), q("Привід фокуса і зуму FZ-1: плата блока керування"), q("FZ-1 focus and zoom drive: control box board"), lib, "\n".join(s.o))
        open(os.path.join(d, s.prj + ".kicad_sch"), "w", encoding="utf-8").write(t)
        open(os.path.join(d, s.prj + ".kicad_pro"), "w", encoding="utf-8").write(json.dumps(project(s.num, s.prj), indent=2, ensure_ascii=False) + "\n")
        for f, h in (("sym-lib-table", '(sym_lib_table (version 7) (lib (name "FZ1") (type "KiCad") (uri "${KIPRJMOD}/../lib/FZ1.kicad_sym") (options "") (descr "FZ-1")))\n'), ("fp-lib-table", '(fp_lib_table (version 7) (lib (name "FZ1") (type "KiCad") (uri "${KIPRJMOD}/../lib/FZ1.pretty") (options "") (descr "FZ-1")))\n')): open(os.path.join(d, f), "w").write(h)
        if s.num == 1: open(os.path.join(d, s.prj + ".kicad_dru"), "w", encoding="utf-8").write('(version 1)\n# Одностороння плата: згори міді немає — лише дротяні перемички W1–W5 в ізоляції.\n(rule "copper on the bottom side only"\n  (layer "F.Cu")\n  (constraint disallow track via zone))\n')
        print("%s: проводів %d, позначень %d" % (s.prj, len(seg), len(s.at)))


def draw(num):
    s = Sch(num); w, L, pw = s.w, s.lab, s.pwr
    # ------------------------------------------------------------ живлення
    s.frame(6, 6, 100, 33, "ЖИВЛЕННЯ", "POWER")
    s.box("X1", "DC", 14, 14, 4, 2, "Гніздо живлення (25)"); s.part("F1", 26, 14); s.part("D1", 36, 14); s.part("C2", 45, 20); s.part("C1", 54, 20); s.part("R1", 65, 17, 90); s.part("R2", 65, 24, 270)
    s.box("X2", "MP1584", 84, 14, 5, 2, "Модуль MP1584 (22)")
    w((19, 14), (24, 14)); L("+12V_IN", 19.4, 14); w((28, 14), (34, 14)); L("+12V_F", 28.6, 14); w((38, 14), (78, 14)); w((45, 14), (45, 19)); w((54, 14), (54, 19)); w((65, 14), (65, 15)); w((65, 19), (65, 22)); w((65, 20.5), (70, 20.5)); L("VSENSE", 70, 20.5, 180)
    w((19, 18), (19, 28), (91, 28)); w((45, 21), (45, 28)); w((54, 21), (54, 28)); w((65, 26), (65, 28)); w((78, 18), (78, 28)); w((90, 18), (91, 18), (91, 28)); w((90, 14), (95, 14)); pw("+5V", 95, 14); pw("+12V", 49.5, 14); pw("GND", 49.5, 28); pw("PWR_FLAG", 41, 14); pw("PWR_FLAG", 24, 28)
    s.text("12 В, плюс — у центрі", 20.2, 21.6, 1.6); s.text("12 V, centre positive", 20.2, 22.8, 1.6); s.text("вихід 5,0 В", 79.2, 21.6, 1.6); s.text("output 5.0 V", 79.2, 22.8, 1.6)
    # ------------------------------------------------------------ радіомодуль
    s.frame(6, 35, 46, 59, "РАДІО", "RADIO")
    s.box("X3", "nRF24", 14, 46, 4, 4, "Радіомодуль nRF24 (23)")
    w((19, 44), (43, 44), (43, 39), (31, 39)); s.part("C3", 31, 40); s.part("C4", 37, 40); pw("GND", 31, 41); pw("GND", 37, 41); pw("+3V3", 43, 39)
    for r, nn, y in (("R6", "CE", 46), ("R7", "CSN", 48), ("R8", "SCK", 50), ("R9", "MOSI", 52)):
        s.part(r, 34, y, 180); w((19, y), (32, y)); w((36, y), (52, y)); L("R_" + nn, 21, y); L(nn, 40, y)
    w((19, 54), (52, 54)); L("MISO", 40, 54); w((19, 56), (22, 56)); pw("GND", 22, 56)
    # ------------------------------------------------------------ панель
    s.frame(6, 60, 46, 87, "ПАНЕЛЬ", "PANEL")
    s.box("X4", "OLED", 14, 68, 4, 4, "Модуль OLED (24)")
    w((19, 66), (25, 66)); pw("+5V", 25, 66); s.part("R4", 36, 66, 90); pw("+5V", 36, 64); w((19, 82), (22, 82)); pw("GND", 22, 82)
    for nn, y in (("OK", 68), ("SDA", 70), ("SCL", 72), ("PSH", 74), ("ENC_A", 76), ("ENC_B", 78), ("BAK", 80)): w((19, y), (52, y)); L(nn, 40, y)
    # ------------------------------------------------------------ контролер
    s.frame(47, 35, 73, 98, "КОНТРОЛЕР", "CONTROLLER")
    P = s.put("U1", "Nano" if num == 2 else "Nano_1L", 60, 46, 0, "Nano (20)", [(-7, -4.65, "left"), (-0.2, 14, None)])
    pw("+5V", 57, 41); w((63, 41), (63, 40)); pw("+3V3", 63, 40); pw("GND", 54, 85)
    s.nc += [P[k][0] for k in ("REF", "RST", "RST2", "RX0", "TX1", "VIN") if k in P]; w((68, 62), (72, 62)); L("VSENSE", 72, 62, 180)
    s.text("Хрестик — вивід", 50, 92.0, 1.6); s.text("не під’єднаний.", 50, 93.2, 1.6); s.text("Cross: pin not connected.", 50, 94.6, 1.6)
    # ------------------------------------------------------------ драйвери і роз'єми
    s.frame(74, 35, 122, 98, "ДРАЙВЕРИ", "DRIVERS"); s.frame(123, 35, 159, 98, "МОТОРИ", "MOTORS")
    for u, c, x, y, z, nm in (("U2", "C5", "X5", 46, "Z", "ЗУМ  ZOOM"), ("U3", "C6", "X6", 76, "F", "ФОКУС  FOCUS")):
        P = s.put(u, "TMC2209", 98, y, 0, "Драйвер TMC2209 (21)", [(-5, -4.65, "left"), (1.6, 18.1, "left")]); s.text(nm, 98, y + 5, 2.4, True, "center", 90)
        w((68, y), (92, y)); w((68, y + 2), (92, y + 2)); L("DIR_" + z, 74.6, y); L("STEP_" + z, 74.6, y + 2)
        pw("+5V", 96, y - 5); w((100, y - 5), (100, y - 7), (109, y - 7), (109, y - 6)); pw("+12V", 100, y - 7); s.part(c, 109, y - 5); pw("GND", 109, y - 4); pw("GND", 98, y + 18); s.nc += [P["CLK"][0], P["UART"][0]]
        s.box(x, "GX12-4", 141, y, 3, 2, "Гніздо GX12-4 (26)"); s.text(nm.replace("  ", " / "), 145.2, y + 3, 2.4, True)
        for i, ph in enumerate(("1A", "1B", "2A", "2B")): w((104, y + 2 * i), (137, y + 2 * i)); L("%s_%s" % (z, ph), 126, y + 2 * i)
        if z == "Z": w((104, y + 11), (108, y + 11)); pw("+5V", 108, y + 11); w((104, y + 14), (108, y + 14)); pw("GND", 108, y + 14); a = 1
        else: w((104, y + 11), (108, y + 11), (108, y + 14)); w((104, y + 14), (108, y + 14)); pw("GND", 108, y + 14); a = 0
        s.text("адреса UART: %d" % a, 111, y + 12.0, 1.6); s.text("UART address: %d" % a, 111, y + 13.2, 1.6)
    w((68, 50), (92, 50)); L("EN", 74.6, 50); w((86, 50), (86, 80), (92, 80)); s.part("R3", 89, 67); w((86, 67), (87, 67)); w((91, 67), (93, 67)); pw("+5V", 93, 67)
    w((68, 52), (92, 52)); L("UART_RX", 74.6, 52); w((81, 52), (81, 82), (92, 82)); s.part("R5", 77, 56); w((68, 56), (75, 56)); L("UART_TX", 68.3, 56); w((79, 56), (81, 56))
    # ------------------------------------------------------------ примітки
    s.frame(102, 6, 159, 33, "ПРИМІТКИ", "NOTES"); y = 9.6
    for uk, en in (("1. Схема та сама, що на макетній платі; прошивка блока не змінюється.", "Same circuit as the perfboard version; the unit firmware is unchanged."),
                   ("2. Модуль MP1584: спершу виставити 5,0 В на виході, потім під’єднувати.", "MP1584 module: set the output to 5.0 V first, connect afterwards."),
                   ("3. Струм моторів задає прошивка через UART (лінія PDN); підстроювачі не чіпати.", "Motor current is set by firmware over UART (PDN line); leave the trimmers alone."),
                   ("4. C5, C6 — 100 нФ біля VM драйверів; інші деталі — як на макетній платі.", "C5, C6: 100 nF at the drivers’ VM; the other parts are as on the perfboard."),
                   ("5. Якщо мотор крутиться не в той бік — змінити напрямок у меню блока.", "If a motor turns the wrong way, change its direction in the unit’s menu."),
                   ("6. Число в дужках — номер деталі в загальному списку.", "Number in brackets: part number in the parts list.")):
        s.text(uk, 103, y, 1.7); s.text(en, 104.6, y + 1.35, 1.7); y += 3.35
    if num == 1:
        s.frame(6, 88, 46, 111, "ПЕРЕМИЧКИ", "WIRE JUMPERS")
        for i, (r, nn) in enumerate((("W1", "UART_RX"), ("W2", "EN"), ("W3", "EN"), ("W4", "+5V"), ("W5", "VSENSE"), ("R10", "GND"))):
            x, y = 16 + 20 * (i % 2), 94 + 6.5 * (i // 2); s.part(r, x, y); w((x - 6, y), (x - 2, y)); w((x + 2, y), (x + 6, y))
            for k in (-6, 6):
                if nn in ("+5V", "GND"): pw(nn, x + k, y)
                else: L(nn, x + k, y, 0 if k < 0 else 180)
    s.finish()


if __name__ == "__main__":
    for i in (1, 2): draw(i)
