# -*- coding: utf-8 -*-
# Перевірка готових .3mf: офіційна програма Bambu Studio сама відкриває файл і нарізає кожен стіл, а тут читаємо її G-код і звіт.
#   python3 -B check.py <тека з .3mf> <робоча тека> [частина назви …]      → таблиця і check.json
# Будь-яке попередження програми — помилка: її причину прибирають у моделі, а не дописують у винятки. Самій програмі теж не віримо:
# air.cpp (потрібен clang++ або g++) перевіряє кожен шар — чи є опора під лінією і чи надруковано все, що є в моделі.
# Без вікон і без відеокарти; найнижчий пріоритет. Кожен стіл — окреме завдання: PROC — скільки їх водночас (типово 8), з них нарізають — SLICE
# (типово 4: програма бере до 2,3 ГБ пам'яті на стіл і сама займає всі ядра). KEEP=1 — не стирати G-код.
import concurrent.futures as cf, json, math, multiprocessing as mp, os, re, shutil, subprocess, sys, zipfile
import make, plan, presets
HERE = os.path.dirname(os.path.abspath(__file__))
MOVE = re.compile(r"^G[123] "); NUM = re.compile(r"([XYZEIJ])(-?\d*\.?\d+)"); SEL = re.compile(r"^\s*(?:T(\d+)|M620 S(\d+)A)"); TEMP = re.compile(r"\s*M(104|109|140|190)\b[^;]*?S(\d+)")          # на деяких принтерах (P2S, H2…) команди в початковому коді — з відступом


def reach(x, y, nx, ny, i, j, cw):
    """крайні точки дуги G2/G3: її вершина може лежати далі за обидва кінці"""
    cx, cy, R = x + i, y + j, math.hypot(i, j); a, b = math.atan2(y - cy, x - cx), math.atan2(ny - cy, nx - cx); a, b = (b, a) if cw else (a, b); w = (b - a) % (2 * math.pi) or 2 * math.pi
    p = [(x, y), (nx, ny)] + [(cx + R * math.cos(q * math.pi / 2), cy + R * math.sin(q * math.pi / 2)) for q in range(4) if (q * math.pi / 2 - a) % (2 * math.pi) <= w]
    return min(u for u, _ in p), min(v for _, v in p), max(u for u, _ in p), max(v for _, v in p)


def gcode(path):
    """один стіл: висоти змін прутка й пауз, які лінії яким прутком на кожному шарі, межі друку"""
    z = 0.0; feat = ""; x = y = 0.0; r = dict(change=[], pause=[], box={}, feat={}, tower=None, layers={}, tools=set(), temp={}, soak=0); tool = None; done = 0.0
    for ln in open(path, encoding="utf-8", errors="replace"):
        c = ln[0]
        if c == ";":
            if ln.startswith("; Z_HEIGHT:"): z = round(float(ln[11:]), 3); r["layers"].setdefault(z, {})
            elif ln.startswith("; FEATURE:"): feat = ln[10:].strip()
            continue
        if c == "G":
            if not MOVE.match(ln):
                if not done and ln.startswith("G4 S90"): r["soak"] += 90          # прогрів камери до першого шару
                continue
            nx, ny, e, i, j = x, y, 0.0, 0.0, 0.0
            for a, b in NUM.findall(ln.split(";")[0]):
                if a == "X": nx = float(b)
                elif a == "Y": ny = float(b)
                elif a == "E": e = float(b)
                elif a == "I": i = float(b)
                elif a == "J": j = float(b)
            if e > 0 and (nx != x or ny != y) and feat not in ("Custom", "Flush", "Undefined", ""):
                k = "tower" if feat == "Prime tower" else "part"; b = r["box"].setdefault(k, [1e9, 1e9, -1e9, -1e9]); b[0] = min(b[0], x, nx); b[1] = min(b[1], y, ny); b[2] = max(b[2], x, nx); b[3] = max(b[3], y, ny)
                q = r["layers"].setdefault(z, {}); q[(feat, tool)] = q.get((feat, tool), 0) + e; r["feat"][feat] = r["feat"].get(feat, 0) + e
                if k == "part" and feat in ("Outer wall", "Overhang wall"): b = r["box"].setdefault("wall", [1e9, 1e9, -1e9, -1e9]); t = reach(x, y, nx, ny, i, j, ln[1] == "2") if i or j else (min(x, nx), min(y, ny), max(x, nx), max(y, ny)); b[:] = [min(b[0], t[0]), min(b[1], t[1]), max(b[2], t[2]), max(b[3], t[3])]
                if k == "tower": r["tower"] = max(r["tower"] or 0, z)
                else: done = z
            x, y = nx, ny; continue
        m = SEL.match(ln)
        if m:                                      # перша котушка: M620 S0A на початку; зміна — T1 (на деяких принтерах — теж M620)
            t = int(m.group(1) or m.group(2))
            if t > 15: continue
            if t != tool and tool is not None: r["change"].append((done, tool + 1, t + 1))   # done — верх останнього надрукованого шару деталі
            tool = t; r["tools"].add(t + 1)
        elif ln.startswith("M400 U1") and done: r["pause"].append(done)
        else:
            q = TEMP.match(ln)
            if q: r["temp"].setdefault("bed" if q.group(1) in ("140", "190") else "nozzle", set()).add(int(q.group(2)))
    return r


SIZE = {}
def size(k):
    """габарит деталі з її STL, мм"""
    if k not in SIZE: lo, hi = make.box(make.stl(plan.P[k][3])[0]); SIZE[k] = (hi[0] - lo[0], hi[1] - lo[1])
    return SIZE[k]


def slice_(path, n, out):
    """один стіл: звіт програми; G-код — out/plate_<n>.gcode"""
    d = os.path.join(out, str(n)); os.makedirs(d, exist_ok=True)
    for k in range(3):                                                             # Bambu Studio 2.9.2 зрідка сама аварійно закривається посеред нарізання (EdgeGrid::has_intersecting_edges, раз на сотні столів): друга спроба, і про це видно у звіті
        for f in os.listdir(d): os.remove(os.path.join(d, f))
        with GATE: r = subprocess.run(["taskpolicy", "-b", "nice", "-n", "19", presets.EXE, "--datadir", presets.DATA, "--debug", "2", "--slice", str(n), "--outputdir", d, path], cwd=d, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        if r.returncode >= 0: break
        print("   ~  %s, стіл %d: Bambu Studio аварійно закрилася (сигнал %d), спроба %d" % (os.path.basename(path), n, -r.returncode, k + 1), flush=True)
    open(os.path.join(d, "log.txt"), "wb").write(r.stdout); g = "plate_%d.gcode" % n
    if os.path.exists(os.path.join(d, g)): os.replace(os.path.join(d, g), os.path.join(out, g))
    return r.returncode, json.load(open(os.path.join(d, "result.json"), encoding="utf-8"))


def air(work):
    os.makedirs(work, exist_ok=True); exe = os.path.join(work, "air"); src = os.path.join(HERE, "air.cpp")
    if not os.path.exists(exe) or os.path.getmtime(exe) < os.path.getmtime(src): subprocess.run([shutil.which("clang++") or shutil.which("g++") or "clang++", "-std=c++17", "-O3", "-o", exe, src], check=True)
    return exe


def layers(exe, code, items, kind):
    """кожен шар стола: лінії без опори і місця моделі, яких немає у друці"""
    lst = code[:-6] + ".txt"; open(lst, "w", encoding="utf-8").write("".join("%g\t%s\t%s\n" % (plan.PLASTIC[kind]["scale"], k, plan.P[k][3]) for k in items))
    r = subprocess.run(["taskpolicy", "-b", "nice", "-n", "19", exe, code, lst], stdout=subprocess.PIPE, stderr=subprocess.STDOUT); t = r.stdout.decode("utf-8", "replace").splitlines(); key = ""; bad = []
    for ln in t:
        if ln.startswith("    "): bad.append(key + ": " + " ".join(ln.split()))
        elif ln.startswith("!!"): bad.append(ln)
        else: key = ln.split("\t")[0]
    if r.returncode and not bad: bad.append("air: код %d %s" % (r.returncode, t[-1:]))
    return bad


def split(path):
    """файл з плану, принтер і пластик — за назвою файлу"""
    name = os.path.basename(path)[:-4]; fk = max((k for k in plan.FILES if name.startswith(k + "_")), key=len); key, _, kind = name[len(fk) + 1:].partition("_"); return name, fk, key, kind or "PETG"


GATE = None
def start(gate):
    global GATE; GATE = gate


def plate(path, n, work, exe):
    """один стіл цілком: нарізати, перевірити кожен шар, прочитати G-код"""
    name, fk, _, kind = split(path); out = os.path.join(work, name); code, j = slice_(path, n, out); g = os.path.join(out, "plate_%d.gcode" % n); sp = j.get("sliced_plates") or []
    if code or j["return_code"] or len(sp) != 1 or sp[0]["id"] != n or not os.path.exists(g): return None, "код %s, %s: %s" % (code, j["return_code"], j["error_string"]), None, []
    q = layers(exe, g, [it[0] for it in plan.FILES[fk][2][n - 1][2]], kind); r = gcode(g)
    if not os.environ.get("KEEP"): os.remove(g); os.remove(g[:-6] + ".txt")
    return sp[0], "", r, q


def one(path, res):
    name, fk, key, kind = split(path); plates = plan.FILES[fk][2]; bx, by = presets.PRINTERS[key][4:6]; bad, rows = [], []; mode = plan.MODE[fk]
    conf = json.loads(zipfile.ZipFile(path).read("Metadata/project_settings.config").decode("utf-8")); nf = len(plan.colours(fk))
    if any(len(conf[k]) != nf for k in ("filament_settings_id", "filament_colour", "filament_type")): bad.append("котушок у проєкті %d замість %d" % (len(conf["filament_settings_id"]), nf))
    warm = presets.own(key, kind)
    if len(res) != len(plates): bad.append("столів у файлі %d замість %d" % (len(res), len(plates)))
    for i, (pl, (sp, err, g, q)) in enumerate(zip(plates, res)):
        if err: bad.append("стіл %d не нарізано: %s" % (i + 1, err)); continue
        bad += ["стіл %d: %s" % (i + 1, t) for t in q]
        for a, k in (("nozzle", "nozzle_temperature"), ("bed", "textured_plate_temp")):          # температури — саме ті, що в профілі пластику
            for v in (conf[k + "_initial_layer"][0], conf[k][0]):
                if int(v) not in g["temp"].get(a, ()): bad.append("стіл %d: немає температури %s %s: %s" % (i + 1, a, v, sorted(g["temp"].get(a, ()))))
        if bool(warm) != (g["soak"] == 360): bad.append("стіл %d: прогрів камери %d с" % (i + 1, g["soak"]))
        n = i + 1; want, cols, by_z = [], set(), []
        for it in pl[2]:
            c = plan.GR if mode == "one" else plan.P[it[0]][4]; c = [(1e9, c)] if isinstance(c, int) else c; by_z.append(c); cols |= {q for _, q in c}
            for (z0, a), (_, b) in zip(c, c[1:]): want.append((z0, a, b))
        want = sorted(set(want)); got = [(round(z, 3), a, b) for z, a, b in g["change"]]
        if mode == "ams":
            if want != got: bad.append("стіл %d: зміни прутка %s замість %s" % (n, got, want))
        elif got or g["tools"] != {1}: bad.append("стіл %d: у файлі без AMS є зміна котушки %s %s" % (n, got, g["tools"]))
        stop = [z for z, _, _ in want] if mode == "pause" else []
        if [round(z, 3) for z in g["pause"]] != stop: bad.append("стіл %d: паузи %s замість %s" % (n, g["pause"], stop))
        for z, q in g["layers"].items():                                           # кожен шар деталі — тільки своїм прутком; тонкий кольоровий шар — суцільний
            exp = {next(c for t, c in b if z <= t + 1e-6) for b in by_z} if mode == "ams" else {1}; use = {t + 1 for (f, t), e in q.items() if f != "Prime tower"}
            if use != exp: bad.append("стіл %d, z %.2f: прутки %s замість %s" % (n, z, use, exp))
            thin = any(len(b) > 1 and next(t for t, c in b if z <= t + 1e-6) < 2 for b in by_z)
            if thin and any(f == "Sparse infill" for f, _ in q): bad.append("стіл %d, z %.2f: у тонкому кольоровому шарі розріджене заповнення" % (n, z))
        if len(sp["objects"]) != len(pl[2]): bad.append("стіл %d: деталей %d замість %d" % (n, len(sp["objects"]), len(pl[2])))
        bad += ["стіл %d: %s" % (n, w) for w in filter(None, sp.get("warning_message", "").split("\n"))]
        brim = any(plan.par(it[0], kind)["brim_type"] != "no_brim" for it in pl[2])
        sup = any(plan.P[it[0]][5].get("enable_support") == "1" for it in pl[2])
        if brim != ("Brim" in g["feat"]) or sup != ("Support" in " ".join(g["feat"])): bad.append("стіл %d: кайма чи підпори не за планом: %s" % (n, sorted(g["feat"])))
        a = g["box"]["part"]; t = g["box"].get("tower"); w = g["box"]["wall"]
        for i_, ax in ((0, "X"), (1, "Y")):                                       # розмір надрукованого: чи та усадка врахована; лінія зовнішньої стінки йде на пів ширини (0,21 мм) усередині контуру, а до вершин дрібних зубів не доходить
            q = plan.PLASTIC[kind]; need = max(it[1 + i_] * q["spread"] + size(it[0])[i_] * q["scale"] / 2 for it in pl[2]) - min(it[1 + i_] * q["spread"] - size(it[0])[i_] * q["scale"] / 2 for it in pl[2]); got_ = w[2 + i_] - w[i_] + .42
            if abs(got_ - need) > (.5 if any(it[0] == "pinion" for it in pl[2]) else .12): bad.append("стіл %d: розмір по %s %.2f замість %.2f" % (n, ax, got_, need))
        if a[0] < 1 or a[1] < 1 or a[2] > bx - 1 or a[3] > by - 1: bad.append("стіл %d: друк за краєм %s" % (n, a))
        if t and (t[0] < 1 or t[1] < 1 or t[2] > bx - 1 or t[3] > by - 1 or not (t[0] > a[2] + 2 or t[1] > a[3] + 2 or t[2] < a[0] - 2 or t[3] < a[1] - 2)): bad.append("стіл %d: вежа %s біля деталі %s" % (n, t, a))
        if bool(t) != bool(want and mode == "ams"): bad.append("стіл %d: вежа %s" % (n, t))
        w = {f["id"]: f for f in sp["filaments"]}; grams = {k: round(f["total_used_g"], 2) for k, f in w.items()}
        if mode != "ams" and set(grams) != {1}: bad.append("стіл %d: котушки %s замість однієї" % (n, sorted(grams)))
        rows.append(dict(plate=n, uk=pl[0], en=pl[1], items=[it[0] for it in pl[2]], time=sp["total_predication"], grams=grams, changes=got, pauses=g["pause"], first=by_z[0][0][1], layers=len(g["layers"]), tower=t, box=a, warn=sp.get("warning_message", "")))
    return name, bad, rows


def count(path):
    """скільки столів у самому файлі"""
    return len(re.findall(r"<plate>", zipfile.ZipFile(path).read("Metadata/model_settings.config").decode("utf-8")))


if __name__ == "__main__":
    src, work = map(os.path.abspath, sys.argv[1:3]); pat = sys.argv[3:]; files = sorted(os.path.join(d, f) for d, _, fs in os.walk(src) for f in fs if f.endswith(".3mf") and (not pat or any(p in f for p in pat))); nbad = 0; exe = air(work)
    with cf.ProcessPoolExecutor(int(os.environ.get("PROC", 8)), initializer=start, initargs=(mp.Semaphore(int(os.environ.get("SLICE", 4))),)) as pool:
        jobs = {f: {n: None for n in range(1, count(f) + 1)} for f in files}
        for f in files:
            for n in reversed(jobs[f]): jobs[f][n] = pool.submit(plate, f, n, work, exe)          # найдовші столи — в кінці файлу
        for f in files:
            name, bad, rows = one(f, [q.result() for q in jobs[f].values()]); nbad += len(bad); print("%-48s %s" % (name, "ДОБРЕ" if not bad else "ПОМИЛКИ"), flush=True)
            for b in bad: print("      !!", b)
            for q in rows: print("   %d  %-46s %3d хв  %-22s %s" % (q["plate"], q["uk"][:46], round(q["time"] / 60), " + ".join("%.1f %s" % (v, plan.COLOUR[k][1][:3]) for k, v in q["grams"].items()), ("зміни: " + ", ".join("%.1f" % z for z, _, _ in q["changes"])) if q["changes"] else ("паузи: " + ", ".join("%.1f" % z for z in q["pauses"])) if q["pauses"] else ""), flush=True)
            json.dump(dict(bad=bad, plates=rows), open(os.path.join(work, name + ".json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print("файлів %d, зауважень %d" % (len(files), nbad)); sys.exit(1 if nbad else 0)
