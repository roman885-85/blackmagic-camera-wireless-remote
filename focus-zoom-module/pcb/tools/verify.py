# -*- coding: utf-8 -*-
# Звірка заводських плат із макетною платою і прошивкою — за файлами KiCad, а не за даними, з яких вони зроблені.
#   python3 verify.py                      netlist вивантажується зі схем заново, далі звірка обох плат
#   python3 verify.py 1=a.xml 2=b.xml      звірка готових netlist
#   python3 verify.py --selftest           перевірка самої звірки: зіпсовані копії netlist мають бути відхилені
# Джерела: docs/sborka/board_net.py (кожне з'єднання), firmware/common/fz1.h (виводи), cad/control_box.scad (місця).
import copy, os, re, sys
import xml.etree.ElementTree as ET
sys.dont_write_bytecode = True
import kicad as K
MOD = os.path.normpath(os.path.join(K.PCB, "..")); rd = lambda *p: open(os.path.join(MOD, *p), encoding="utf-8").read()


# ---------------------------------------------------------------- макетна плата: точки → виводи
def perfboard():
    g, src = {}, rd("docs", "sborka", "board_net.py")
    while True:                                       # кольори ліній тут не потрібні: будь-яке незнайоме ім'я — порожній рядок
        try: exec(compile(src, "board_net", "exec"), g); break
        except NameError as e: g[re.search(r"'(\w+)'", str(e)).group(1)] = ""
    scad = rd("cad", "control_box.scad")
    assert "выводы — j4 k8/k10" in scad and "между j5 и j7 ряда k8 (катод — к j7 = C1+)" in scad, "у control_box.scad змінилися місця F1 чи D1"
    at = {}; put = lambda jk, t: at.setdefault(jk, []).append(t)
    for (j, k), s in g["pin_lbl"].items():
        ref = "U1" if j < 15 else "U2" if k in g["TMC_ROWS"]["A"] else "U3"; put((j, k), "%s.%s" % (ref, "RST2" if (ref, s, k) == ("U1", "RST", 6) else s))
    names = {"DC+": "X1.+", "DC−": "X1.-", "IN−": "X2.IN-", "IN+": "X2.IN+", "OUT−": "X2.OUT-", "OUT+": "X2.OUT+"}
    for (j, k), s in g["pads"].items():
        put((j, k), names.get(s) or ("X4." + s if k == 12 else "X3." + s if k == 11 else ("X5." if k < 7 else "X6.") + s))
    val = {}
    for a, b, s in g["RES"]: r, v = s.split(); val[r] = v.replace("к", "k"); put(a, r + ":a"); put(b, r + ":b")     # резистори неполярні: a і b — кінці
    for a, b, s in g["CAPS"]: put(a, s + ".1"); put(b, s + ".2")                                                     # плюс — перший
    put((4, 10), "F1:a"); put((4, 8), "F1:b"); put((5, 8), "D1.2"); put((7, 8), "D1.1")                              # D1: 1 — катод, 2 — анод
    wires = [(a, b, cap) for _, _, prs, cap in g["POWER"] + g["SIGNAL"] for a, b in prs]
    t = rd("docs", "sborka", "a3_board.py")
    for need, r, v in (("100 мкФ 25 В", "C1 C2", "100uF 25V"), ("SS34", "D1", "SS34"), ("0,5 А", "F1", "0.5A PTC"), ("10 мкФ і 100 нФ", "C3", "10uF"), ("10 мкФ і 100 нФ", "C4", "100nF"), ("1 кОм", "R6 R7 R8 R9", "1k")):
        assert need in t, "a3_board.py: немає «%s»" % need
        for x in r.split(): val[x] = v
    return at, wires, val, g


class Uni(dict):
    def f(s, x):
        s.setdefault(x, x)
        while s[x] != x: x = s[x]
        return x

    def u(s, a, b): s[s.f(a)] = s.f(b)


def netlist(root):                                    # netlist KiCad → {вивід: коло}, {деталь: значення}
    pin = {}
    for n in root.iter("net"):
        for d in n.iter("node"):
            k = "%s.%s" % (d.get("ref"), d.get("pin")); assert pin.get(k, n.get("name")) == n.get("name"), "вивід %s у двох колах" % k; pin[k] = n.get("name")
    return pin, {c.get("ref"): c.findtext("value") for c in root.iter("comp")}


SERIES = {"R6": "CE", "R7": "CSN", "R8": "SCK", "R9": "MOSI"}      # 1 кОм послідовно; на макетній платі — у проводах до радіомодуля
MOVED = {"C3": ("X3.3V3", "GND"), "C4": ("X3.3V3", "GND")}          # на макетній платі — біля радіомодуля
EXTRA = {"C5": ("U2.VM", "GND"), "C6": ("U3.VM", "GND")}            # нові: 100 нФ біля VM драйверів
ONLY1 = {"R10": "GND", "W1": "UART_RX", "W2": "EN", "W3": "EN", "W4": "+5V", "W5": "VSENSE"}        # лише одностороння: перемички в межах одного кола
VAL = {"C5": "100nF", "C6": "100nF", "R10": "0R"}
FUNC = {"P_ENC_A": ["X4.TRA"], "P_ENC_B": ["X4.TRB"], "P_STEP_F": ["U3.STEP"], "P_DIR_F": ["U3.DIR"], "P_STEP_Z": ["U2.STEP"], "P_DIR_Z": ["U2.DIR"], "P_EN": ["U2.EN", "U3.EN", "R3"], "P_CE": ["R6>X3.CE"], "P_CSN": ["R7>X3.CSN"],
        "P_ENC_SW": ["X4.PSH"], "P_TMC_TX": ["R5>U2.PDN", "R5>U3.PDN"], "P_TMC_RX": ["U2.PDN", "U3.PDN"], "P_BACK": ["X4.BAK"], "P_VIN": ["R1>U2.VM", "R2>X1.-"], "P_OK": ["X4.CON", "R4>U1.5V"]}
HARD = {"D11": ["R9>X3.MOSI"], "D12": ["X3.MISO"], "D13": ["R8>X3.SCK"], "A4": ["X4.SDA"], "A5": ["X4.SCL"]}        # SPI та I2C мікроконтролера — завжди на цих виводах
ADDR = {"U2": ("5V", "GND"), "U3": ("GND", "GND")}                  # MS1, MS2: зум — адреса 1, фокус — адреса 0 (firmware/app/tmc.cpp)


def compare(num, root, say=lambda *a: None):          # → список помилок
    at, wires, val, g = perfboard(); pin, comp = netlist(root); bad = []; er = lambda *a: bad.append(" ".join(str(x) for x in a))
    other = lambda r, p: [k for k in pin if k.split(".", 1)[0] == r and k != p]
    # 1. послідовні резистори радіо: Nano — R — площадка радіомодуля, більше нічого
    j = Uni()
    for r, s in SERIES.items():
        a, b = pin.get(r + ".1"), pin.get(r + ".2"); m = pin.get("X3." + s)
        if m is None or m not in (a, b) or a == b: er("%s: не стоїть послідовно в %s" % (r, s)); continue
        if sorted(k for k in pin if pin[k] == m) != sorted(["X3." + s] + [r + (".2" if m == b else ".1")]): er("%s: до площадки радіо %s під'єднано зайве" % (r, s))
        j.u(a, b)
    net = lambda p: j.f(pin[p]) if p in pin else None
    # 2. кожне з'єднання макетної плати
    u = Uni()
    for a, b, _ in wires: u.u(a, b)
    fixed = {}                                        # коло макетної плати → коло заводської (за виводами модулів, C, D)
    for p, ts in at.items():
        for t in ts:
            if ":" in t or p not in u: continue
            n = net(t)
            if n is None: er("немає в netlist виводу", t); continue
            q = fixed.setdefault(u.f(p), {}); q.setdefault(n, []).append(t)
    end = {}                                          # кінці неполярних деталей: який вивід якому кінцю відповідає
    for r in sorted({t[:-2] for ts in at.values() for t in ts if ":" in t}):
        pa, pb = [[p for p, ts in at.items() if "%s:%s" % (r, e) in ts][0] for e in "ab"]; ok = False
        for x, y in ((".1", ".2"), (".2", ".1")):
            if net(r + x) in fixed.get(u.f(pa), {}) and net(r + y) in fixed.get(u.f(pb), {}): end[r + ":a"], end[r + ":b"] = r + x, r + y; ok = True; break
        if not ok: er(r, "під'єднано не так, як на макетній платі"); end[r + ":a"], end[r + ":b"] = r + ".1", r + ".2"
    P = lambda p: [end.get(t, t) for t in at[p]]; good = 0; by = {}
    for a, b, cap in wires:
        w = {net(t) for t in P(a) + P(b)}; o = len(w) == 1 and None not in w; good += o; c = by.setdefault(cap, [0, 0]); c[0] += o; c[1] += 1
        if not o: er("розірвано:", " = ".join(P(a)), "—", " = ".join(P(b)), "(%s)" % cap)
    for cap, (o, n) in by.items(): say("   %2d із %2d  %s" % (o, n, cap))
    # 3. зайвих з'єднань немає: одне коло заводської плати — одне коло макетної
    here = {end.get(t, t): u.f(p) for p, ts in at.items() for t in ts if p in u}; free = {t for p, ts in at.items() for t in ts if p not in u}; back = {}
    for t, r in here.items(): back.setdefault(net(t), {}).setdefault(r, []).append(t)
    for n, q in back.items():
        if len(q) > 1: er("замкнено між собою на заводській платі (%s):" % n, " / ".join(",".join(v) for v in q.values()))
    alone = 0
    for t in sorted(free):                            # не під'єднані виводи так і лишаються
        n = pin.get(t); mates = [k for k in pin if n and pin[k] == n and k != t]; alone += not mates
        if mates: er("мав бути не під'єднаний:", t, "→", *mates)
    known = set(here) | free | {"%s.%d" % (r, i) for r in list(SERIES) + list(MOVED) + list(EXTRA) + ["R10"] for i in (1, 2)} | {"W%d.1" % i for i in range(1, 6)}
    for k in sorted(set(pin) - known): er("невідомий вивід", k)
    # 4. додані деталі: де стоять
    gnd = net("X1.-"); up = lambda n: "GND" if n == gnd else n
    for r, (a, b) in list(MOVED.items()) + list(EXTRA.items()):
        if {net(r + ".1"), net(r + ".2")} != {net(a), gnd} or net(a) == gnd: er("%s має стояти між %s і GND" % (r, a))
    for r, n in ONLY1.items():
        if num == 2:
            if r in comp: er(r, "зайва на двосторонній платі")
        elif {(pin.get(k) or "").lstrip("/") for k in (r + ".1", r + ".2") if k in pin} != {n}: er("%s має бути в колі %s" % (r, n))
    # 5. значення
    for r, v in list(val.items()) + list(VAL.items()):
        if (r in comp or r not in ONLY1) and comp.get(r) != v: er("%s: значення %s, має бути %s" % (r, comp.get(r), v))
    refs = {r for r in comp if r[0] in "RCDFW"}; exp = set(val) | set(EXTRA) | (set(ONLY1) if num == 1 else set())
    if refs != exp: er("перелік деталей: зайві %s, бракує %s" % (sorted(refs - exp), sorted(exp - refs)))
    # 6. прошивка
    fw = rd("firmware", "common", "fz1.h"); cfg = {a: ("A" if p == "C" else "D") + str(int(k) + (8 if p == "B" else 0)) for a, p, k in re.findall(r"#define\s+(P_\w+)\s+P([BCD])(\d)\b", fw)}
    cfg.update({"P_" + a: "A" + k for a, k in re.findall(r"#define\s+CH_(\w+)\s+(\d)\b", fw)}); [cfg.pop("P_" + x, None) for x in ("MOSI", "MISO", "SCK", "SDA", "SCL")]      # SPI та I²C — у HARD
    if set(cfg) != set(FUNC): er("fz1.h: інший перелік виводів", sorted(set(cfg) ^ set(FUNC)))
    raw = lambda p: pin.get(p); chk = 0
    for a, w, to in [(k, cfg.get(k, "?"), v) for k, v in FUNC.items()] + [(k, k, v) for k, v in HARD.items()]:
        n = raw("U1." + w)
        for t in to:
            chk += 1
            if ">" in t: r, e = t.split(">"); q = [pin[k] for k in (r + ".1", r + ".2") if k in pin]; o = n in q and len(set(q)) == 2 and raw(e) == [x for x in q if x != n][0]
            elif "." in t: o = n is not None and raw(t) == n
            else: o = n is not None and n in (raw(t + ".1"), raw(t + ".2"))
            if not o: er("прошивка: %s = %s не приходить до %s" % (a, w, t))
    for d, (m1, m2) in ADDR.items():
        for ms, w in (("MS1", m1), ("MS2", m2)):
            chk += 1
            if raw("%s.%s" % (d, ms)) is None or raw("%s.%s" % (d, ms)) != raw("U1." + w): er("адреса UART: %s.%s має бути на %s" % (d, ms, w))
    say("   з'єднань макетної плати: %d із %d; кіл %d; виводів у них %d; не під'єднаних %d" % (good, len(wires), len(back), len(here), alone)); say("   прошивка: виводів %d, перевірок %d" % (len(cfg) + len(HARD), chk))
    return bad


# ---------------------------------------------------------------- файл плати: місця виводів (дзеркало!) і кола площадок
def sexp(t):
    st = [[]]
    for m in re.finditer(r'"((?:[^"\\]|\\.)*)"|([()])|([^\s()"]+)', t):
        if m.group(2) == "(": st.append([])
        elif m.group(2) == ")": x = st.pop(); st[-1].append(x)
        else: st[-1].append(m.group(1) if m.group(1) is not None else m.group(3))
    return st[0][0]


def places(num, root):
    import math
    bad = []; at, wires, val, g = perfboard(); scad = rd("cad", "control_box.scad"); num_ = lambda p: [float(x) for x in re.search(p, scad).groups()]
    gp, gx, gy = num_(r"gp = ([\d.-]+); gx0 = ([\d.-]+); gy0 = ([\d.-]+)"); W, H, ox, oy = num_(r"pcb = \[([\d.-]+), ([\d.-]+)\]; pcb_o = \[([\d.-]+), ([\d.-]+)\]")
    pin, comp = netlist(root); b = sexp(open(os.path.join(K.KI, "fz1-pcb%d" % num, "fz1-pcb%d.kicad_pcb" % num), encoding="utf-8").read()); one = lambda e, k: next((x for x in e if isinstance(x, list) and x[0] == k), None); pos, nets, hole = {}, 0, []
    ed = [[float(v) for v in one(s, k)[1:3]] for s in b if isinstance(s, list) and s[0] in ("gr_line", "gr_arc") and one(s, "layer")[1] == "Edge.Cuts" for k in ("start", "end")]; X0, X1, Y0, Y1 = min(p[0] for p in ed), max(p[0] for p in ed), min(p[1] for p in ed), max(p[1] for p in ed)
    box = lambda x, y: (x - X0 + ox, Y1 - y + oy)      # лівий нижній кут плати → координати коробки
    for f in [e for e in b if isinstance(e, list) and e[0] == "footprint"]:
        ref = [p[2] for p in f if isinstance(p, list) and p[0] == "property" and p[1] == "Reference"][0]; A = [float(v) for v in one(f, "at")[1:]]; a = math.radians(A[2] if len(A) > 2 else 0); c, s = math.cos(a), math.sin(a)
        for p in [e for e in f if isinstance(e, list) and e[0] == "pad"]:
            dx, dy = [float(v) for v in one(p, "at")[1:3]]; x, y = box(A[0] + dx * c + dy * s, A[1] - dx * s + dy * c)
            if ref[0] == "H": hole.append((round(x, 2), round(y, 2), float(one(p, "drill")[1]))); continue
            if not p[1]: continue
            k = "%s.%s" % (ref, p[1]); pos.setdefault(k, []).append((x, y)); n = one(p, "net"); nets += 1
            if (n[-1] if n else None) != pin.get(k): bad.append("%s: на платі коло %s, у схемі %s" % (k, n and n[-1], pin.get(k)))
    cnt = 0
    for (j, k), ts in at.items():                      # виводи Nano і драйверів — точно там, де на макетній платі, без дзеркала
        for t in ts:
            if t[:2] in ("U1", "U2", "U3") and not (num == 1 and t == "U1.VIN"):
                q = (gx + gp * j, gy + gp * k); cnt += 1
                if not any(abs(x - q[0]) < 0.011 and abs(y - q[1]) < 0.011 for x, y in pos.get(t, [])): bad.append("%s: має бути в (%.2f, %.2f), є %s" % (t, q[0], q[1], pos.get(t)))
    want = sorted((round(gx + gp * j, 2), round(gy + gp * k, 2), 3.2) for j, k in g["SCREWS"])
    if sorted(hole) != want: bad.append("отвори кріплення %s, мають бути %s" % (hole, want))
    if abs(X1 - X0 - W) > 0.001 or abs(Y1 - Y0 - H) > 0.001: bad.append("контур %.2f × %.2f, має бути %g × %g" % (X1 - X0, Y1 - Y0, W, H))
    print("   плата: виводів Nano і драйверів на своїх місцях %d, отворів кріплення %d, контур %.1f × %.1f мм, кола площадок = схемі: %d" % (cnt, len(hole), X1 - X0, Y1 - Y0, nets)); return bad


# ---------------------------------------------------------------- перевірка самої звірки
def spoil(root):                                      # зіпсовані копії: опис, дерево
    def nodes(r, *ks): return [(n, d) for n in r.iter("net") for d in list(n.iter("node")) if "%s.%s" % (d.get("ref"), d.get("pin")) in ks]
    def swap(a, b):
        r = copy.deepcopy(root); (n1, d1), (n2, d2) = [nodes(r, k)[0] for k in (a, b)]; n1.remove(d1); n2.remove(d2); n1.append(d2); n2.append(d1); return r
    yield "переставлено STEP і DIR зуму", swap("U2.STEP", "U2.DIR")
    yield "переставлено контакти 1 і 2 гнізда ФОКУС", swap("X6.1", "X6.2")
    yield "діод D1 навпаки", swap("D1.1", "D1.2")
    yield "C1 навпаки", swap("C1.1", "C1.2")
    yield "MS1 зуму на мінус (адреса UART)", swap("U2.MS1", "U2.MS2")
    yield "енкодер A і B переставлено", swap("X4.TRA", "X4.TRB")
    r = copy.deepcopy(root); n, d = nodes(r, "U3.EN")[0]; n.remove(d); yield "вивід EN фокуса від'єднано", r
    r = copy.deepcopy(root); (n1, _), (n2, _) = nodes(r, "U1.A4")[0], nodes(r, "U1.A5")[0]
    for d in list(n2.iter("node")): n2.remove(d); n1.append(d)
    yield "SDA і SCL замкнено", r
    r = copy.deepcopy(root); (n1, d1), (n2, d2) = nodes(r, "R6.1")[0], nodes(r, "R6.2")[0]; n2.remove(d2); n1.append(d2); n3, d3 = nodes(r, "X3.CE")[0]; n3.remove(d3); n1.append(d3); yield "R6 обійдено доріжкою", r
    r = copy.deepcopy(root); [c for c in r.iter("comp") if c.get("ref") == "R1"][0].find("value").text = "10k"; yield "R1 — 10k замість 47k", r


if __name__ == "__main__":
    A = [a for a in sys.argv[1:] if not a.startswith("--")]; os.makedirs(K.WORK, exist_ok=True); X = {int(a[0]): a[2:] for a in A if a[1:2] == "="}; fail = 0
    if not A:
        for i in (1, 2): X[i] = os.path.join(K.WORK, "net%d.xml" % i); K.cli("sch", "export", "netlist", "--format", "kicadxml", "-o", X[i], os.path.join(K.KI, "fz1-pcb%d" % i, "fz1-pcb%d.kicad_sch" % i))
    for i in sorted(X):
        root = ET.parse(X[i]).getroot(); print("FZ-1 PCB-%d v1 ↔ макетна плата і прошивка" % i); bad = compare(i, root, print) + places(i, root)
        for b in bad: print("   ПОМИЛКА:", b)
        fail += len(bad); print("   помилок: %d" % len(bad))
        if "--selftest" in sys.argv:
            for t, r in spoil(root):
                q = compare(i, r); fail += not q; print("   навмисна помилка «%s»: %s" % (t, "спіймано (%d): %s" % (len(q), q[0]) if q else "НЕ ПОМІЧЕНО"))
    add = "Додано проти макетної плати: C5, C6 — 100 нФ біля VM драйверів. Перенесено з проводів і з-під радіомодуля на плату: R6–R9 (1 кОм у CE, CSN, SCK, MOSI), C3 (10 мкФ), C4 (100 нФ). Лише одностороння: R10 (0 Ом, коло GND), перемички W1–W5. Окремих контрольних точок немає: міряти на площадках проводів, вони підписані."
    print(add); print("ЗВІРКА: %s" % ("помилок немає" if not fail else "ПОМИЛОК %d" % fail)); sys.exit(1 if fail else 0)
