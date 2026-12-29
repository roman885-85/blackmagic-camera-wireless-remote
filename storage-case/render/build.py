#!/usr/bin/env python3
"""Кольорові моделі для картинок кейса (OFF із кольором граней): python3 build.py <тека>   — лотки, кришка, засувки й увесь вміст.
   Потрібен OpenSCAD 2024+ (OPENSCAD=…); моделі вмісту — з focus-zoom-module/cad і bridge-case/cad."""
import concurrent.futures as cf, os, subprocess, sys
H = os.path.dirname(os.path.abspath(__file__)); B = os.path.abspath(H + "/../.."); O = os.path.abspath(sys.argv[1]); os.makedirs(O, exist_ok=True)
SC = os.environ.get("OPENSCAD", "/Applications/OpenSCAD.app/Contents/MacOS/OpenSCAD"); FZ = B + "/focus-zoom-module/cad/"; BR = B + "/bridge-case/cad/"; K = B + "/storage-case/cad/storage_case.scad"
BK, OR = "#33363b", "#ff7a1a"; inc = lambda f, body: 'include <%s>\npart = "none";\n%s\n' % (f, body); S = {}
for i in (1, 2, 3): S["K%d" % i] = inc(K, 'color("%s") tray(%d);' % (BK, i))
S.update(K4=inc(K, 'color("%s") lid();' % BK), K5=inc(K, 'color("%s") latch();' % OR), K6=inc(K, 'color("%s") handle_at(0);' % OR), K6up=inc(K, 'color("%s") handle_at(90);' % OR), K7=inc(K, 'color("%s") translate([W / 2, 0, az]) mirror([1, 0, 0]) pin();' % OR), K7l=inc(K, 'color("%s") mirror([1, 0, 0]) translate([W / 2, 0, az]) mirror([1, 0, 0]) pin();' % OR))
S["box"] = inc(FZ + "control_box.scad", "box(0, false, true); connectors();"); S["clamp"] = inc(FZ + "leg_clamp.scad", 'dd = 25; clamp_on_leg(dd, 0);')
S["bridge"] = inc(BR + "bridge_case.scad", 'color("%s") { body(); lid(); } color("%s") accent(); color("#0c0d0f") translate([8, 2, -.2]) cube([62, 46, 1]);' % (BK, OR))
S["rail"] = inc(FZ + "rail.scad", "rail_part(); rail_screws(); fz_arms(); fz_units(); fz_hw();"); S["test"] = None
def stl(n, f, c): S[n] = 'color("%s") import("%s");' % (c, f)
stl("B4", BR + "stl/B4-cage-bracket.stl", BK); stl("B5", BR + "stl/B5-clamp-x2.stl", BK); stl("B6", BR + "stl/B6-knob.stl", OR); stl("shoe", FZ + "stl/handle-mount.stl", BK); stl("band", FZ + "stl/uni-band.stl", BK)
for n in ("nikon-zoom-id72.5-z111", "nikon-focus-id72.5-z101", "oly-zoom-id72-z100", "oly-focus-id71.5-z111", "lumix-zoom-id56-z90", "lumix-focus-id56-z80"): stl(n.split("-id")[0], FZ + "stl/rings/%s.stl" % n, BK)
for w in ("psu", "usb", "psu5", "keys", "screws", "cab"): S[w] = 'include <%s>\nwhat = "%s";\n' % (H + "/extras.scad", w)
def one(n):
    if not S[n]: return n, 0, ""
    f = "%s/%s.scad" % (O, n); open(f, "w", encoding="utf-8").write(S[n]); r = subprocess.run(["nice", "-n", "15", SC, "--backend=Manifold", "--export-format", "off", "-o", f[:-4] + "off", f], capture_output=True, text=True); return n, r.returncode, "\n".join(l for l in r.stderr.split("\n") if l.startswith(("ERROR", "WARNING")))[:200]
want = sys.argv[2:] or list(S)
with cf.ThreadPoolExecutor(6) as ex:
    for n, c, e in ex.map(one, want): print("%-12s %s %s" % (n, "ok" if not c else "ПОМИЛКА", e))
