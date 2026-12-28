# -*- coding: utf-8 -*-
# Вивантаження з KiCad: об'ємні моделі (3d/), файли для фабрики (fab/), шари для креслень.   python3 export.py 3d|fab|pcbway|svg
import csv, io, json, math, os, re, shutil, sys, zipfile
sys.dont_write_bytecode = True
import kicad as K, glb
from fz1_design import *
NAME = {1: "FZ-1-PCB-1-v1", 2: "FZ-1-PCB-2-v1"}; Z0 = 9.545                      # z коробки = z моделі + 9,545: нуль моделі — верх нижньої міді, низ плати — 9,5


def twin(num, model=False, plain=False):              # робоча копія плати з ім'ям для файлів; PCB-1 — отвори без міді всередині
    """KiCad вважає кожний отвір виводу металізованим і креслить мідь з обох боків. Фабриці для одностороньої плати потрібне інше: мідь лише знизу, отвори неметалізовані."""
    d = os.path.join(K.WORK, "kicad", "p%d" % num); lib = os.path.join(K.WORK, "kicad", "lib"); os.makedirs(d, exist_ok=True)
    for r, _, fs in os.walk(os.path.join(K.KI, "lib")):
        q = os.path.join(lib, os.path.relpath(r, os.path.join(K.KI, "lib"))); os.makedirs(q, exist_ok=True)
        for f in fs: shutil.copyfile(os.path.join(r, f), os.path.join(q, f))
    d = os.path.join(d, "plain") if plain else d; os.makedirs(d, exist_ok=True); s = os.path.join(K.KI, "fz1-pcb%d" % num, "fz1-pcb%d" % num); n = os.path.join(d, NAME[num] + ("-3d" if model else "")); shutil.copyfile(s + ".kicad_pro", n + ".kicad_pro"); t = open(s + ".kicad_pcb", encoding="utf-8").read()
    if num == 1 and not plain:
        a = len(re.findall(r'" thru_hole ', t)); t = re.sub(r'" thru_hole ', '" np_thru_hole ', t); b = t.count('(layers "*.Cu" "B.Mask")'); t = t.replace('(layers "*.Cu" "B.Mask")', '(layers "B.Cu" "B.Mask")'); c = t.count('(layers "*.Cu")'); t = t.replace('(layers "*.Cu")', '(layers "B.Cu")')
        assert a == b + c and c == 1, (a, b, c)
        if model: t = t.rstrip()[:-1] + '\t(gr_rect (start %s %s) (end %s %s) (stroke (width 0.2) (type solid)) (fill yes) (layer "F.Mask") (uuid "7d0a1f2e-0000-4000-8000-000000000001"))\n)\n' % (KX + X0 - 1, KY - Y0 + 1, KX + X1 + 1, KY - Y1 - 1)      # згори маски немає
    open(n + ".kicad_pcb", "w", encoding="utf-8").write(t); return n + ".kicad_pcb"


# ---------------------------------------------------------------- 3d/
FULL = ["--include-tracks", "--include-pads", "--include-zones", "--include-silkscreen", "--include-soldermask"]; ORG = ["--user-origin", "%gx%gmm" % (KX, KY)]
MAT = {"copper": ("мідь / copper", (184, 115, 51), 1.0, 0.35, 1.0), "pads": ("покриття площадок / pad finish", (205, 207, 210), 1.0, 0.3, 1.0), "silk": ("написи / silkscreen", (240, 240, 236), 0.0, 0.8, 1.0), "mask": ("маска / solder mask", (16, 82, 40), 0.0, 0.35, 0.86), "core": ("склотекстоліт / FR-4", (170, 158, 104), 0.0, 0.8, 1.0)}


def clean(path, num):                                 # GLB плати від KiCad → по одній сітці на шар, зі зрозумілими назвами
    raw, mats = glb.read(path); out, seen = [], {}
    for name, m, P, N, I in raw:
        ys = P[1::3]; lo, hi = min(ys) * 1000, max(ys) * 1000; c = mats[m]["pbrMetallicRoughness"]; col = c["baseColorFactor"]
        k = "copper" if c["metallicFactor"] > 0.5 else "mask" if col[3] < 0.95 else "silk" if min(col[:3]) > 0.8 else "core"; top = lo > 0.7
        if k == "copper": seen["cu"] = seen.get("cu", 0) + 1; nm = {1: "copper", 2: "pads", 3: "vias"}[seen["cu"]]; k = "pads" if nm == "pads" else k
        else: nm = k if k == "core" else "%s_%s" % (k, "top" if top else "bottom")
        out.append((nm, k, P, N, I, (lo, hi)))
    return out


def meshes(num, comp):                                # Nano, драйвери, перемички — з кольорових сіток проєкту; решта — моделі KiCad (з вивантаженого GLB)
    import gen_3d as G; B = __import__("board%d" % num).B; mats, idx, out = [], {}, []

    def mat(rgb, metal, rough):
        k = (rgb, metal, rough)
        if k not in idx: idx[k] = len(mats); mats.append(glb.material("колір %d-%d-%d" % rgb, rgb, metal, rough))
        return idx[k]
    arr = __import__("array").array

    def add(name, V, F, o):
        pr = []
        for c, T in F.items():
            ix, P, I = {}, arr("f"), arr("I")
            for f in T:
                for i in f:
                    if i not in ix: ix[i] = len(ix); x, y, z = V[i]; P.extend(((x + o[0]) / 1000, (z + o[2]) / 1000, -(y + o[1]) / 1000))
                for q in range(1, len(f) - 1): I.extend((ix[f[0]], ix[f[q]], ix[f[q + 1]]))
            pr.append((mat(tuple(c), 1.0 if tuple(c) in G.METAL else 0.0, 0.35 if tuple(c) in G.METAL else 0.6), P, None, I))
        out.append((name, pr))
    top = 1.6 - 0.045
    for r, m, dx, dy in (("U1", "nano", -3.81, -1.28), ("U2", "tmc", 8.89, 6.35), ("U3", "tmc", 8.89, 6.35)):
        V, F = G.read_off(os.path.join(K.WORK, m + ".off")); add("%s %s" % (r, MODULES[r][1]), V, F, (B.parts[r]["x"] + dx, B.parts[r]["y"] + dy, top + 2.5))
    for r, p in B.parts.items():
        if "to" in p: add(r + " перемичка", *G.jumper((p["to"][0] - p["x"], p["to"][1] - p["y"]), B.net[(r, "1")]), (p["x"], p["y"], top))
    raw, km = glb.read(comp); base = len(mats); by = {}
    for name, m, P, N, I in raw: by.setdefault("%s %s" % (name, PARTS[name][0]), []).append((base + m, P, N, I))
    for m in km: m["pbrMetallicRoughness"].setdefault("metallicFactor", 0.0); m["pbrMetallicRoughness"].setdefault("roughnessFactor", 0.6)
    return out + sorted(by.items()), mats + km


def model(*a):                                        # відсутню модель KiCad мовчки пропускає — тут це помилка
    t = K.cli("pcb", "export", *a)
    if re.search(r"не знайдено|Не вдалося|not found|Could not", t): sys.exit("3D: " + t)


def threed():
    out = os.path.join(K.PCB, "3d"); os.makedirs(out, exist_ok=True); res = []
    for num in (2, 1):
        src = twin(num, True); n = NAME[num]; w = lambda e: os.path.join(K.WORK, "%s-%s" % (n, e))
        model("glb", "-f", "--no-components", *FULL, *ORG, "-o", w("raw.glb"), src); model("glb", "-f", "--no-board-body", "--subst-models", "--component-filter", "R*,C*,D*,F*", *ORG, "-o", w("comp.glb"), src)
        lay = clean(w("raw.glb"), num); keys = list(MAT); mats = [glb.material(*MAT[k]) for k in keys]; board = [(nm, [(keys.index(k), P, N, I)]) for nm, k, P, N, I, _ in lay if not (num == 1 and nm == "mask_top")]
        note = {"units": "m", "x": "x коробки / box x", "y": "z коробки − %.3f мм / box z − %.3f mm" % (Z0, Z0), "z": "−y коробки / −box y"}
        a = glb.write(os.path.join(out, n + "-bare.glb"), board, mats, "FZ-1 PCB-%d v1" % num, note); it, mm = meshes(num, w("comp.glb"))
        b = glb.write(os.path.join(out, n + "-populated.glb"), board + [(k, [(m + len(mats), P, N, I) for m, P, N, I in pr]) for k, pr in it], mats + mm, "FZ-1 PCB-%d v1" % num, note)
        for f, o in (("bare", ["--no-components"] + FULL), ("populated", ["--subst-models"] + FULL[:3])): model("step", "-f", *o, *ORG, "-o", os.path.join(out, "%s-%s.step" % (n, f)), src)
        res.append("%s: шари %s; трикутників — гола %d, зібрана %d" % (n, ", ".join("%s %.3f…%.3f" % (nm, *z) for nm, _, _, _, _, z in lay), a, b))
    placement(os.path.join(out, "placement.json")); print("\n".join(res)); print("\n".join("%8d КБ  %s" % (os.path.getsize(os.path.join(out, f)) // 1024, f) for f in sorted(os.listdir(out))))


def placement(path):                                  # де що стоїть — у координатах cad/control_box.scad
    H = {"Nano": (43.2, 17.8, 8.0), "TMC2209": (20.32, 15.24, 7.0)}; r = {"units": "mm", "coordinates": "cad/control_box.scad: x — до гнізд GX12, y — до задньої стінки, z — вгору; вигляд згори / x towards the GX12 sockets, y towards the rear wall, z up; seen from above",
         "board": {"x": [X0, X1], "y": [Y0, Y1], "z_bottom": 9.5, "z_top": 11.1, "thickness": 1.6, "corner_radius": 1.0, "holes": [{"name": n, "x": x, "y": y, "d": 3.2, "screw": "M3 × 6 (30)"} for n, x, y in HOLES]},
         "glb": {"units": "m", "axes": "X = x, Y = z − %.3f mm, Z = −y (після імпорту в Blender: X = x, Y = y, Z = z − %.3f mm, усе × 0,001) / after import into Blender: X = x, Y = y, Z = z − %.3f mm, all × 0.001" % (Z0, Z0, Z0), "nodes": ["copper", "pads", "vias", "silk_top", "silk_bottom", "mask_top", "mask_bottom", "core"]},
         "step": {"units": "mm", "axes": "X = x, Y = y, Z = z − %.3f" % Z0}, "modules_underside_z": 13.6, "boards": {}}
    for num in (2, 1):
        B = __import__("board%d" % num).B; C, W, J = [], [], []
        for ref, p in B.parts.items():
            k = p["fp"].split("_")[0]; k = "F1812" if k == "F1812H" else k; q = {"ref": ref, "side": "top" if p["side"] == "F" else "bottom", "rotation": p["rot"]}
            if "to" in p: J.append({"ref": ref, "net": B.net[(ref, "1")], "from": [p["x"], p["y"]], "to": list(p["to"]), "length": round(math.hypot(p["to"][0] - p["x"], p["to"][1] - p["y"]), 2), "side": "top", "wire_d": 0.6, "insulation_d": 1.12, "axis_z": 11.72}); continue
            if p["fp"].startswith("Wires"):
                for a in B.pads:
                    if a["ref"] == ref: W.append({"ref": ref, "pad": a["num"], "net": a["net"], "x": a["x"], "y": a["y"], "size": [a["w"], a["h"]], "drill": a["drill"], "part_no": MODULES[ref][0], "part": MODULES[ref][1], "part_en": MODULES[ref][2]})
                continue
            if ref in MODULES: L_, W_, h = H[k]; cx, cy = (p["x"] - 3.81 + 21.6, p["y"] - 1.28 + 8.9) if ref == "U1" else (p["x"] + 8.89, p["y"] + 6.35); q.update(type=MODULES[ref][1], type_en=MODULES[ref][2], part_no=MODULES[ref][0], x=round(cx, 3), y=round(cy, 3), size=[L_, W_], pcb_z=[13.6, 15.2], pin1=[p["x"], p["y"]], pin1_name="D13" if ref == "U1" else "GND")
            else:
                v = PARTS[ref]; L_, W_, h = BODY[k]; q.update(value=v[0], package=k if k != "CP" else "radial 6.3 × 11, pitch 2.5", x=round(p["x"], 3), y=round(p["y"], 3), size=[L_, W_], height=h, z=[11.1, round(11.1 + h, 2)] if p["side"] == "F" else [round(9.5 - h, 2), 9.5]); a = [t for t in B.pads if t["ref"] == ref and t["num"] == "1"][0]; q.update(pad1=[a["x"], a["y"]], pad1_net=a["net"])
                if ref in ("C1", "C2"): q["pad1_mark"] = "+"
                if ref == "D1": q["pad1_mark"] = "катод, смужка / cathode, band"
            C.append(q)
        r["boards"][NAME[num]] = {"title": B.name, "part_no": 53 if num == 2 else 54, "part": "Плата заводська двостороння" if num == 2 else "Плата заводська одностороння", "part_en": "Factory board, two-layer" if num == 2 else "Factory board, single-sided", "components": C, "wire_pads": W, "jumpers": J, "module_pins": {u: {a["num"] if a["num"] != "GND" else "GND@%.2f,%.2f" % (a["x"], a["y"]): [a["x"], a["y"]] for a in B.pads if a["ref"] == u} for u in ("U1", "U2", "U3")}}
    json.dump(r, open(path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)


# ---------------------------------------------------------------- fab/
LAY = {2: "F.Cu,B.Cu,F.Mask,B.Mask,F.SilkS,B.SilkS,F.Paste,Edge.Cuts", 1: "B.Cu,B.Mask,F.SilkS,B.SilkS,Edge.Cuts"}      # PCB-1: згори ні міді, ні маски; порожній файл маски фабрика читає як «плата вся під маскою»


def job(path, num):                                   # файл завдання: у PCB-1 — один шар, без верхньої міді й маски
    j = json.load(open(path, encoding="utf-8")); g = j["GeneralSpecs"]; g["ProjectId"]["Name"] = NAME[num]; g["Size"] = {"X": round(X1 - X0, 3), "Y": round(Y1 - Y0, 3)}
    if num == 1:
        g["LayerNumber"] = 1; j["DesignRules"] = [d for d in j.get("DesignRules", []) if d.get("Layers") == "Outer"]; st = [s for s in j.get("MaterialStackup", []) if not (s["Type"] in ("Copper", "SolderMask", "SolderPaste") and s.get("Name", "").startswith(("F.", "Top"))) and s["Type"] != "SolderPaste"]; j["MaterialStackup"] = st
        for f in j["FilesAttributes"]:
            if f["FileFunction"].startswith("Copper"): f["FileFunction"] = "Copper,L1,Bot"
    else: j["MaterialStackup"] = [s for s in j.get("MaterialStackup", []) if not (s["Type"] == "SolderPaste" and s.get("Name", "").startswith(("B.", "Bottom")))]
    json.dump(j, open(path, "w", encoding="utf-8"), indent=2)


def table(path, rows, sep=","):                       # csv для Excel: UTF-8 з позначкою
    with open(path, "w", encoding="utf-8-sig" if sep == ";" else "utf-8", newline="") as f: csv.writer(f, delimiter=sep, lineterminator="\r\n").writerows(rows)


def bom(num):                                         # деталі плати: рядок на кожне значення
    B = __import__("board%d" % num).B; by = {}
    for r in B.parts:
        if r in PARTS: by.setdefault(PARTS[r], []).append(r)
    return sorted(((sorted(rs, key=lambda r: int(r[1:])), v) for v, rs in by.items()), key=lambda q: ("CDFR".index(q[0][0][0]), int(q[0][0][1:])))


def swap(path, a, b): t = open(path, encoding="utf-8").read(); assert t.count(a) == 1, (path, a); open(path, "w", encoding="utf-8").write(t.replace(a, b))


def plot(num, src, own, g, *opt):                     # шари, свердління і файл завдання — в одну теку
    n = NAME[num]; os.makedirs(g, exist_ok=True)
    for f in os.listdir(g): os.remove(os.path.join(g, f))
    K.cli("pcb", "export", "gerbers", "-o", g + "/", "-l", LAY[num], "--use-drill-file-origin", "--subtract-soldermask", "--precision", "6", *opt, own)      # шари — зі звичайної копії: у її площадок лишаються номери й кола; отвори — з копії без металізації
    K.cli("pcb", "export", "drill", "-o", g + "/", "--format", "excellon", "--drill-origin", "plot", "-u", "mm", "--excellon-zeros-format", "decimal", "--excellon-separate-th", "--generate-report", "--report-path", os.path.join(K.WORK, n + "-drill.rpt"), src)
    if num == 1:                                      # PTH порожній: металізованих отворів у односторонньої плати немає
        os.remove(os.path.join(g, n + "-PTH.drl")); cu, = [f for f in os.listdir(g) if "-B_Cu." in f]; swap(os.path.join(g, cu), "TF.FileFunction,Copper,L2,Bot*", "TF.FileFunction,Copper,L1,Bot*"); swap(os.path.join(g, n + "-NPTH.drl"), "TF.FileFunction,NonPlated,1,2,NPTH", "TF.FileFunction,NonPlated,1,1,NPTH")
    job(os.path.join(g, n + "-job.gbrjob"), num)


def pack(g, z):
    fs = sorted(os.listdir(g))
    with zipfile.ZipFile(z, "w", zipfile.ZIP_DEFLATED) as q:
        for f in fs: q.write(os.path.join(g, f), f)
    print("%s: %s" % (os.path.basename(z), ", ".join(fs)))


def flat(t):                                          # заокруглені площадки: макрос KiCad із параметрами → макрос із готовими числами на кожну форму
    """Переглядач на сайті PCBWay не читає від'ємних параметрів макросу, а KiCad пише їх завжди: шар на картинці пропадає. Форма й числа не змінюються."""
    m = re.search(r"^%AMRoundRect\*\n(.*?)\*%\n", t, re.M | re.S)
    if not m: return t
    body = [l.rstrip("*").split(",") for l in m.group(1).split("\n") if l[:2] != "0 "]; new = []; assert all(re.fullmatch(r"\$\d(\+\$\d)?|\d+", e) for a in body for e in a), body

    def tool(q):
        v = [float(a) for a in q.group(2).split("X")]; num = lambda e: "%.6f" % sum(v[int(k) - 1] for k in re.findall(r"\$(\d)", e)) if "$" in e else e
        new.append("%%AMRoundRect%s*\n%s%%\n" % (q.group(1), "\n".join(",".join([num(e) for e in a] + ["0"] * (a[0] == "1" and len(a) == 5)) + "*" for a in body))); return "%%ADD%sRoundRect%s*%%" % (q.group(1), q.group(1))
    t = re.sub(r"^%ADD(\d+)RoundRect,([-\d.X]+)\*%", tool, t, flags=re.M); t = t.replace(m.group(0), "".join(new)); assert "RoundRect," not in t and "$" not in t; return t


def pcbway(num, src, own):                            # набір для PCBWay: назви файлів — за таблицею фабрики (F_Cu.gbr … PTH.drl), без X2
    out = os.path.join(K.PCB, "fab"); n = NAME[num]; g = os.path.join(K.WORK, "pcbway%d" % num); plot(num, src, own, g, "--no-protel-ext", "--no-x2")
    for f in os.listdir(g):
        if f.endswith(".gbr"): p = os.path.join(g, f); t = flat(open(p, encoding="utf-8").read()); open(p, "w", encoding="utf-8").write(t)
    pack(g, os.path.join(out, n + "-PCBWay.zip"))
    if num == 1: return
    en = lambda s: s.replace("Ø", "dia. ").replace(" × ", " x "); hand = "Do not fit. The customer solders it by hand."; rows = [["Item #", "Designator", "Qty", "Manufacturer", "Mfg Part #", "Description / Value", "Package/Footprint", "Type", "Your Instructions / Notes"]]
    for i, (rs, v) in enumerate(sorted(bom(num), key=lambda q: q[1][1] == "CP")): c = v[1] == "CP"; rows.append([i + 1, ",".join(rs), len(rs), v[4], v[5], "%s, %s" % (v[0], en(v[3])), "radial 6.3 x 11, pitch 2.5" if c else v[1].lstrip("RCF") if v[1] != "SMA" else "SMA", "DNS" if c else "SMD", hand if c else "LCSC %s%s" % (v[6], ". Cathode band towards the bar printed on the board." if rs[0] == "D1" else ". No polarity." if rs[0] == "F1" else "")])
    table(os.path.join(out, n + "-BOM-PCBWay.csv"), rows); smd = {r: v for rs, v in bom(num) if v[1] != "CP" for r in rs}; q = place(src, n, set(smd))
    table(os.path.join(out, n + "-Centroid-PCBWay.csv"), [["Designator", "Footprint", "Mid X", "Mid Y", "TB", "Rotation", "Comment"]] + [[r["Ref"], smd[r["Ref"]][1], "%.3fmm" % float(r["PosX"]), "%.3fmm" % float(r["PosY"]), "T", "%.2f" % (float(r["Rot"]) % 360), smd[r["Ref"]][0]] for r in q])


def place(src, n, want):                              # центри й кути SMD від KiCad, у порядку позначень
    p = os.path.join(K.WORK, n + "-pos.csv"); K.cli("pcb", "export", "pos", "--format", "csv", "--units", "mm", "--side", "front", "--smd-only", "--use-drill-file-origin", "-o", p, src); q = list(csv.DictReader(open(p, encoding="utf-8"))); assert {r["Ref"] for r in q} == want, [r["Ref"] for r in q]
    return sorted(q, key=lambda r: ("CDFR".index(r["Ref"][0]), int(r["Ref"][1:])))


def fab():
    out = os.path.join(K.PCB, "fab"); os.makedirs(out, exist_ok=True)
    for num in (2, 1):
        src, own, n = twin(num), twin(num, plain=True), NAME[num]; g = os.path.join(K.WORK, "fab%d" % num); plot(num, src, own, g); pack(g, os.path.join(out, n + "-gerber.zip")); pcbway(num, src, own)
        ipc = os.path.join(out, n + ".d356"); K.cli("pcb", "export", "ipcd356", "-o", ipc, own)
        if num == 1: d356(ipc)
        rows = [["Позначення / Designator", "К-сть / Qty", "Значення / Value", "Що це", "What it is", "Виробник / Manufacturer", "Позначення виробника / MPN", "№ LCSC", "Примітка", "Note"]]
        for rs, v in bom(num): rows.append([", ".join(rs), len(rs), v[0], v[2], v[3], v[4], v[5], v[6]] + list(NOTE.get((num, rs[0]), NOTE.get(rs[0], ("", "")))))
        if num == 1: rows.append(["W1, W2, W3, W4, W5", 5, "—", "перемички: дріт 0,6 мм в ізоляції не товстішій за Ø1,1 або МГТФ 0,12; разом 10 см", "jumpers: 0.6 mm wire with insulation up to Ø1.1, or thin PTFE stranded wire 0.12 mm²; 10 cm in total", "", "", "", "прямі, лежать на платі згори, під модулями", "straight, flat on top of the board, below the modules"])
        table(os.path.join(out, n + "-BOM.csv"), rows, ";")
        if num == 2:
            smd = [(rs, v) for rs, v in bom(num) if v[1] != "CP"]; table(os.path.join(out, n + "-BOM-JLCPCB.csv"), [["Comment", "Designator", "Footprint", "LCSC Part #"]] + [[v[0], ",".join(rs), {"R1206": "R1206", "C1206": "C1206", "SMA": "SMA", "F1812": "F1812"}[v[1]], v[6]] for rs, v in smd])
            q = place(src, n, {r for rs, v in smd for r in rs})
            table(os.path.join(out, n + "-CPL-JLCPCB.csv"), [["Designator", "Mid X", "Mid Y", "Layer", "Rotation"]] + [[r["Ref"], "%.3fmm" % float(r["PosX"]), "%.3fmm" % float(r["PosY"]), "Top", "%g" % (float(r["Rot"]) % 360)] for r in q])


NOTE = {"C1": ("плюс — квадратна площадка", "plus is the square pad"), "D1": ("смужка на корпусі (катод) — з боку риски на платі", "band on the case (cathode) on the side of the bar printed on the board"), "F1": ("сторони однакові", "no polarity"),
        (1, "F1"): ("або вивідний MF-R050 (LCSC C208476) згори в ті самі площадки, нахилити", "or a leaded MF-R050 (LCSC C208476) from the top into the same pads, tilted"), (1, "R10"): ("перемичка 0 Ом", "0 Ω link")}


def d356(path):                                       # PCB-1: отвори неметалізовані, доступ лише знизу (A02); KiCad пише «металізований, з обох боків»
    o = []
    for l in open(path, encoding="utf-8").read().split("\n"):
        if l[:3] == "317": l = re.sub(r"(D\d{4})P(A)00", r"\1U\g<2>02", l)
        o.append(l)
    open(path, "w", encoding="utf-8").write("\n".join(o))


# ---------------------------------------------------------------- шари й схеми для креслень і документа (docs/fig.py)
def svg():
    out = os.path.join(K.WORK, "svg"); os.makedirs(out, exist_ok=True)
    for num in (2, 1):
        src = twin(num, plain=True); s = os.path.join(K.KI, "fz1-pcb%d" % num, "fz1-pcb%d.kicad_sch" % num)
        for l in ["B.Cu", "B.Mask", "F.SilkS", "B.SilkS", "Edge.Cuts"] + (["F.Cu", "F.Mask"] if num == 2 else []): K.cli("pcb", "export", "svg", "--mode-single", "--black-and-white", "--page-size-mode", "2", "--exclude-drawing-sheet", "--drill-shape-opt", "0", "-l", l, "-o", os.path.join(out, "%d-%s.svg" % (num, l)), src)
        K.cli("sch", "export", "svg", "--exclude-drawing-sheet", "--no-background-color", "-o", out, s)
        d = os.path.join(K.PCB, "drawings"); os.makedirs(d, exist_ok=True); K.cli("sch", "export", "pdf", "--no-background-color", "--exclude-pdf-property-popups", "-o", os.path.join(d, NAME[num] + "-schematic.pdf"), s)


if __name__ == "__main__":
    for a in sys.argv[1:]: {"3d": threed, "fab": fab, "pcbway": lambda: [pcbway(n, twin(n), twin(n, plain=True)) for n in (2, 1)], "svg": svg}[a]()
