# -*- coding: utf-8 -*-
# Пресети Bambu Studio: зібрати повний файл із ланцюжка inherits + include (програма в режимі командного рядка сама цього не робить).
import json, os, re, subprocess, tempfile, threading, time
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "../../../.."))
APPS = [os.environ.get("BAMBU_STUDIO", ""), os.path.join(ROOT, "instrumenty/bambu-studio/BambuStudio.app"), "/Applications/BambuStudio.app"]
STUDIO = next((a for a in APPS if a and os.path.isdir(a)), APPS[-1])      # своя тека або /Applications; інше місце — змінна BAMBU_STUDIO
EXE = os.path.join(STUDIO, "Contents/MacOS/BambuStudio")
BBL = os.path.join(STUDIO, "Contents/Resources/profiles/BBL")
DATA = os.environ.get("BAMBU_DATA") or (os.path.join(os.path.dirname(STUDIO), "data") if STUDIO.startswith(ROOT) else os.path.join(tempfile.gettempdir(), "bambu-studio-data"))      # налаштувань встановленої програми не чіпаємо

# ключ у назві файлу: (назва для людини, принтер, процес, пластик, стіл X, Y)
PRINTERS = {
    "A1-mini": ("A1 mini", "Bambu Lab A1 mini 0.4 nozzle", "0.20mm Standard @BBL A1M", "Generic PETG @BBL A1M", 180, 180),
    "A1": ("A1", "Bambu Lab A1 0.4 nozzle", "0.20mm Standard @BBL A1", "Generic PETG @BBL A1", 256, 256),
    "P1S": ("P1S", "Bambu Lab P1S 0.4 nozzle", "0.20mm Standard @BBL X1C", "Generic PETG", 256, 256),
    "P2S": ("P2S", "Bambu Lab P2S 0.4 nozzle", "0.20mm Standard @BBL P2S", "Generic PETG @BBL P2S", 256, 256),
    "X1C": ("X1 Carbon", "Bambu Lab X1 Carbon 0.4 nozzle", "0.20mm Standard @BBL X1C", "Generic PETG", 256, 256),
    "H2S": ("H2S", "Bambu Lab H2S 0.4 nozzle", "0.20mm Standard @BBL H2S", "Generic PETG @BBL H2S", 340, 320),
    "H2D": ("H2D", "Bambu Lab H2D 0.4 nozzle", "0.20mm Standard @BBL H2D", "Generic PETG @BBL H2D", 350, 320),
    "H2D-Pro": ("H2D Pro", "Bambu Lab H2D Pro 0.4 nozzle", "0.20mm Standard @BBL H2DP", "Generic PETG @BBL H2DP", 350, 320),
    "H2C": ("H2C", "Bambu Lab H2C 0.4 nozzle", "0.20mm Standard @BBL H2C", "Generic PETG @BBL H2C 0.4 nozzle", 330, 320),
    "H3C": ("H3C", "Bambu Lab H3C 0.4 nozzle", "0.20mm Standard @BBL H3C", "Generic PETG @BBL H3C", 330, 320),
    "A2L": ("A2L", "Bambu Lab A2L 0.4 nozzle", "0.20mm Standard @BBL A2L", "Generic PETG @BBL A2L", 330, 320),
    "X2D": ("X2D", "Bambu Lab X2D 0.4 nozzle", "0.20mm Standard @BBL X2D", "Generic PETG @BBL X2D 0.4 nozzle", 256, 256),
    "P3C": ("P3C", "Bambu Lab P3C 0.4 nozzle", "0.20mm Standard @BBL P3C", "Generic PETG @BBL P3C", 256, 256),
    "P1P": ("P1P", "Bambu Lab P1P 0.4 nozzle", "0.20mm Standard @BBL P1P", "Bambu PETG Basic @BBL X1C", 256, 256),   # «Generic PETG» для P1P у програмі немає
    "X1": ("X1", "Bambu Lab X1 0.4 nozzle", "0.20mm Standard @BBL X1C", "Generic PETG", 256, 256),
    "X1E": ("X1E", "Bambu Lab X1E 0.4 nozzle", "0.20mm Standard @BBL X1C", "Generic PETG", 256, 256),
}
OPEN = ("A1-mini", "A1", "A2L", "P1P")          # відкриті принтери: ABS та ASA на них Bambu друкувати не радить


def filament(key, plastic="PETG"):
    """назва пресета пластику для принтера; None — такого немає або принтер для нього не годиться"""
    if plastic == "PETG": return PRINTERS[key][3]
    if plastic in ("ABS", "ASA") and key in OPEN: return None
    r = [n[:-5] for n in sorted(os.listdir(os.path.join(BBL, "filament"))) if re.match(r"Generic %s( @BBL .+)?\.json$" % plastic, n)]
    r = [n for n in r if raw("filament", n).get("instantiation") == "true" and PRINTERS[key][1] in (flat("filament", n).get("compatible_printers") or [])]
    assert len(r) < 2, (key, plastic, r); return r[0] if r else None


TUNE = {k: {"sparse_infill_acceleration": "40%"} for k in ("P3C", "H3C")}      # гіроїд на 20 000 мм/с² дуже трясе принтер; програма попереджає від 10 000 — тут 8 000, як у H2D
KIND = {"machine": "machine", "process": "process", "filament": "filament"}


def raw(kind, name): return json.load(open(os.path.join(BBL, kind, name + ".json"), encoding="utf-8"))


def flat(kind, name):
    j = raw(kind, name); base = flat(kind, j["inherits"]) if j.get("inherits") else {}
    for i in j.get("include", []): base.update({k: v for k, v in raw(kind, i).items() if k not in ("name", "type", "from", "instantiation")})
    base.update({k: v for k, v in j.items() if k not in ("inherits", "include")})
    return base


def write(kind, name, folder):
    j = flat(kind, name); j["type"] = kind; j["from"] = "system"; j["name"] = name
    p = os.path.join(folder, "%s.json" % name.replace("/", "_")); json.dump(j, open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=1); return p


def run(args, log=None, threads=None, timeout=1800):
    os.makedirs(DATA, exist_ok=True)
    r = subprocess.Popen(["taskpolicy", "-b", "nice", "-n", "19", EXE, "--datadir", DATA] + args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    def calm():                                 # на кожному столі програма знову піднімає собі пріоритет вище за звичайний — щоразу повертаємо фоновий, щоб не заважати роботі на комп'ютері
        while r.poll() is None: time.sleep(1); subprocess.run(["taskpolicy", "-b", "-p", str(r.pid)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    threading.Thread(target=calm, daemon=True).start()
    try: t = r.communicate(timeout=timeout)[0].decode("utf-8", "replace")
    except subprocess.TimeoutExpired: r.kill(); raise
    if log: open(log, "w", encoding="utf-8").write(t)
    return r.returncode, t


def settings(key, colours, folder, plastic="PETG"):
    """Повні налаштування проєкту (те, що лежить у Metadata/project_settings.config) для принтера key і двох котушок."""
    os.makedirs(folder, exist_ok=True); _, m, p, _, _, _ = PRINTERS[key]; f = filament(key, plastic); tag = key + ("" if plastic == "PETG" else "-" + plastic)
    if f is None: raise SystemExit("%s: пресета %s немає або принтер відкритий" % (key, plastic))
    a, b, c = write("machine", m, folder), write("process", p, folder), write("filament", f, folder)
    out = os.path.join(folder, "settings-%s.json" % tag)
    if os.path.exists(out): os.remove(out)
    code, t = run(["--load-settings", a + ";" + b, "--load-filaments", ";".join([c] * len(colours)), "--filament-colour", ";".join(colours), "--export-settings", out], os.path.join(folder, "settings-%s.log" % tag))
    if not os.path.exists(out): raise SystemExit("немає налаштувань %s, код %s\n%s" % (key, code, t[-1500:]))
    j = json.load(open(out, encoding="utf-8")); n = len(j["nozzle_diameter"])
    for k, v in TUNE.get(key, {}).items(): j[k] = [v] * len(j[k]) if isinstance(j[k], list) else v
    if key in TUNE: j["different_settings_to_system"][0] = ";".join(sorted(TUNE[key]))      # щоб програма показала змінене значення, а не повернула своє
    top = max(int(x) for x in j.get("extruder_max_nozzle_count") or ["1"])
    if n > 1 or top > 1:                       # дві головки (H2D) або змінні сопла (H3C): скільки сопел стоїть у кожній головці й до якої головки йде котушка — без цього стіл не нарізається
        k = 1 if n > 1 else min(top, len(colours)); j["extruder_nozzle_stats"] = ["%s#%d" % (v, k) for v in j["nozzle_volume_type"]]; j["filament_map"] = ["%d" % (n - i % n) for i in range(len(colours))]
    return j


if __name__ == "__main__":
    import sys
    j = settings(sys.argv[1], ["#33363B", "#F07D00"], sys.argv[2]); print(len(j), "ключів")
