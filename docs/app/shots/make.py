#!/usr/bin/env python3
"""Знімки програми для інструкції (../pics/uk, ../pics/en): програма малює себе без вікна, дані — з імітатора моста.
   python3 make.py [куди]
   NODE — node, якщо його немає в PATH;  JAVA — java 17 або новіша;
   CP   — готовий classpath (замість JARS), CLIENTS — тека clients: щоб зняти ще не встановлену версію;
   JARS — тека з jar програми: типово встановлена «BMPCC Control.app», інакше зберіть (cd clients/app/desktop && ./gradlew createDistributable);
   RES  — ресурси, які беруться раніше за jar: типово clients/app/shared/res (малюнки камер).
   Справжнього моста, камери й відео не торкається: пошук моста вимкнено, помічника захвату немає, картинка — stage.png."""
import os, shutil, subprocess, sys, tempfile, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
H = os.path.dirname(os.path.abspath(__file__)); R = os.path.abspath(os.path.join(H, "..", "..", "..")); PORT = 8931
OUT = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.path.join(H, "..", "pics")
NODE = os.environ.get("NODE") or shutil.which("node"); JAVA = os.environ.get("JAVA") or shutil.which("java")
JARS = os.environ.get("JARS", "/Applications/BMPCC Control.app/Contents/app"); RES = os.environ.get("RES", os.path.join(R, "clients", "app", "shared", "res"))
SHOTS = [(1440, 900, {"shoot-video-hf": "shoot", "shoot-video-vset": "video"}), (1280, 800, {"head-prog": "program", "help": "help"}), (1280, 1120, {"look": "look"}), (1280, 660, {"audio": "audio", "slate": "slate"}),
         (1280, 1500, {"device-fz": "fz", "device-lens": "lens"}), (1280, 1700, {"device-ptz-ptz": "ptz"}), (1280, 820, {"head": "head"}), (412, 900, {"shoot-video-split-hf-phone": "phone-shoot", "head-phone": "phone-head"})]
LATE = [(1280, 1500, {"device-upd": "upd"})]                                           # окремо: у мості стоїть старіша прошивка — видно «Оновити»
CUT = {"device": "upd:10,232,632,352|fz:639,78,632,410|lens:639,484,632,316", "device-ptz": {"uk": "ptz:639,780,632,462", "en": "ptz:639,780,632,492"}}      # картки: назва:x,y,ширина,висота
BASE = {"device-upd": "device", "device-fz": "device", "device-lens": "device", "device-ptz-ptz": "device-ptz"}                 # з якого знімка картка
def cut(n, lang): c = CUT[n]; return c[lang] if isinstance(c, dict) else c
def run(job):
    lang, w, h, names, tmp = job; d = tempfile.mkdtemp(dir=tmp); cp = os.environ.get("CP") or ":".join([RES] + sorted(os.path.join(JARS, f) for f in os.listdir(JARS) if f.endswith(".jar")))
    k = {"java.awt.headless": "true", "apple.awt.UIElement": "true", "skiko.data.path": os.path.join(tmp, "skiko"), "java.io.tmpdir": d, "bmpcc.log.dir": d, "bmpcc.data.dir": d, "bmpcc.prefsNode": "ua/bmpcc/control-shots", "bmpcc.nodiscovery": "1", "bmpcc.helper": os.path.join(d, "no-helper"),
         "frame": os.path.join(H, "stage.png"), "lang": lang, "only": ",".join(dict.fromkeys(BASE.get(n, n) for n in names)), "w": w, "h": h, "cut": "|".join(dict.fromkeys(cut(BASE[n], lang) for n in names if n in BASE))}
    subprocess.run(["nice", "-n", "15", JAVA, "-Xmx900m", "-XX:ActiveProcessorCount=4"] + ["-D%s=%s" % x for x in k.items()] + ["-cp", cp, "ua.bmpcc.control.desktop.ShotKt", "127.0.0.1:%d" % PORT, d], cwd=d, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=300)
    os.makedirs(os.path.join(OUT, lang), exist_ok=True)
    for a, b in names.items(): shutil.copyfile(os.path.join(d, a + ".png"), os.path.join(OUT, lang, b + ".png"))
    return "%s %s" % (lang, ", ".join(names.values()))
if not NODE or not JAVA: raise SystemExit("потрібні node і java (NODE=…, JAVA=…)")
tmp = tempfile.mkdtemp(prefix="bmpcc-shots-"); m = subprocess.Popen(["nice", "-n", "15", NODE, os.path.join(os.environ.get("CLIENTS") or os.path.join(R, "clients"), "tools", "mock-bridge.mjs"), str(PORT)], env=dict(os.environ, TMPDIR=tmp), stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
try:
    print(m.stdout.readline().decode().strip()); subprocess.run([sys.executable, os.path.join(H, "fill.py"), "127.0.0.1:%d" % PORT], check=True); urllib.request.urlopen("http://127.0.0.1:%d/api/mockfz?on=1" % PORT, timeout=5).read()
    with ThreadPoolExecutor(4) as ex:
        for r in ex.map(run, [(l, w, h, n, tmp) for l in ("uk", "en") for w, h, n in SHOTS]): print(r, flush=True)
        urllib.request.urlopen("http://127.0.0.1:%d/api/mockver?v=2.2.12" % PORT, timeout=5).read()
        for r in ex.map(run, [(l, w, h, n, tmp) for l in ("uk", "en") for w, h, n in LATE]): print(r, flush=True)
finally:
    m.terminate(); m.wait(5)
print("тимчасова тека:", tmp)
