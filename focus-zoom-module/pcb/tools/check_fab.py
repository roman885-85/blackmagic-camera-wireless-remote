# -*- coding: utf-8 -*-
# Файли для фабрики, прочитані назад: архіви fab/*.zip розбирає власний код (gerb.py), без KiCad, і звіряє з netlist, вивантаженим зі схеми.
#   python3 check_fab.py [тека для картинок]        потрібен numpy (якщо його немає — береться Python із Blender)
import csv, math, os, re, subprocess, sys, zipfile
sys.dont_write_bytecode = True; HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
try: import numpy as np
except ImportError:
    q = os.environ.get("NUMPY_PYTHON") or "/Applications/Blender.app/Contents/Resources/4.5/python/bin/python3.11"
    if not os.path.exists(q) or os.path.realpath(q) == os.path.realpath(sys.executable): sys.exit("check_fab.py: потрібен Python з numpy (змінна NUMPY_PYTHON)")
    sys.exit(subprocess.call([q, "-I", "-B", os.path.abspath(__file__)] + sys.argv[1:], env=dict(os.environ, OPENBLAS_NUM_THREADS="1")))
import xml.etree.ElementTree as ET
import gerb, kicad as K, verify
from fz1_design import *
NAME = {1: "FZ-1-PCB-1-v1", 2: "FZ-1-PCB-2-v1"}; BOX = (-0.5, -0.5, X1 - X0 + 0.5, Y1 - Y0 + 0.5)


def netxml(num):                                      # netlist зі схеми — свіжий, від kicad-cli
    f = os.path.join(K.WORK, "net%d.xml" % num); K.cli("sch", "export", "netlist", "--format", "kicadxml", "-o", f, os.path.join(K.KI, "fz1-pcb%d" % num, "fz1-pcb%d.kicad_sch" % num)); return verify.netlist(ET.parse(f).getroot())[0]


def closed(L):                                        # чи замкнений контур: кожна точка з'єднує рівно два відрізки
    P = {}
    for x0, y0, x1, y1, _ in L:
        for q in ((round(x0, 4), round(y0, 4)), (round(x1, 4), round(y1, 4))): P[q] = P.get(q, 0) + 1
    return all(v == 2 for v in P.values()), min(p[0] for p in P), min(p[1] for p in P), max(p[0] for p in P), max(p[1] for p in P)


def gap(I, far):                                      # найменша відстань між різними колами, мм: зсуваємо растр номерів, доки не торкнеться чужого
    V = sorted((math.hypot(i, j), i, j) for i in range(-far, far + 1) for j in range(0, far + 1) if (j > 0 or i > 0) and math.hypot(i, j) <= far)
    for d, i, j in V:
        a = I[j:, max(0, i):I.shape[1] + min(0, i)]; b = I[:I.shape[0] - j, max(0, -i):I.shape[1] - max(0, i)]
        if ((a != b) & (a > 0) & (b > 0)).any(): return d * gerb.PX
    return None


def board(num, view, say=print):
    B = __import__("board%d" % num).B; bad = []; er = lambda *a: bad.append(" ".join(str(x) for x in a)); z = zipfile.ZipFile(os.path.join(K.PCB, "fab", NAME[num] + "-gerber.zip")); T = {f: z.read(f).decode("utf-8") for f in z.namelist()}; assert z.testzip() is None
    ext = sorted(f.rsplit(".", 1)[-1] + ("" if ".drl" not in f else " " + re.search(r"-(N?PTH)\.", f).group(1)) for f in T); want = {2: ["drl NPTH", "drl PTH", "gbl", "gbo", "gbrjob", "gbs", "gm1", "gtl", "gto", "gtp", "gts"], 1: ["drl NPTH", "gbl", "gbo", "gbrjob", "gbs", "gm1", "gto"]}[num]
    say("%s: файлів в архіві %d (%s)" % (z.filename.rsplit("/", 1)[-1], len(T), ", ".join(ext)))
    if ext != want: er("перелік файлів: має бути", want)
    if any(re.search(r"[^\x20-\x7e]|/", f) for f in T): er("у назвах файлів є не латинські знаки або теки")
    if any("/Users/" in t or "/private/" in t for t in T.values()): er("у файлах є шляхи комп'ютера")
    G = {}
    for f, t in T.items():
        e = f.rsplit(".", 1)[-1]
        if e not in ("drl", "gbrjob"): G[e] = gerb.gerber(t, BOX)
    say("   шари за їхніми ж атрибутами: " + "; ".join("%s = %s" % (e, G[e][1]["attr"].get("FileFunction")) for e in sorted(G)))
    # контур
    o, xa, ya, xb, yb = closed(G["gm1"][1]["lines"]); say("   контур: %s, %.2f × %.2f мм, від (%.2f, %.2f)" % ("замкнений" if o else "НЕ ЗАМКНЕНИЙ", xb - xa, yb - ya, xa, ya))
    if not o or abs(xb - xa - 73.3) > 1e-6 or abs(yb - ya - 34) > 1e-6 or abs(xa) + abs(ya) > 1e-6: er("контур не той")
    # отвори
    H = {k: h for h, k in (gerb.excellon(t) for f, t in T.items() if f.endswith(".drl"))}; pl, npl = H.get("Plated", []), H.get("NonPlated", []); key = lambda x, y, d: (round(x - X0, 2), round(y - Y0, 2), round(d, 2)); hol = [key(x, y, 3.2) for _, x, y in HOLES]
    pads = [key(p["x"], p["y"], p["drill"]) for p in B.pads if p["drill"]]; via = [key(v[1], v[2], v[4]) for v in B.vias]; bare = [key(q[2], q[3], q[4]) for q in B.bare]; r2 = lambda L: sorted((round(x, 2), round(y, 2), round(d, 2)) for x, y, d in L)
    if num == 1:
        if pl: er("металізовані отвори на односторонній платі")
        if r2(npl) != sorted(pads + bare + hol): er("отвори не збігаються з платою", set(r2(npl)) ^ set(pads + bare + hol))
    else:
        if r2(npl) != sorted(hol): er("NPTH: має бути лише 3 × 3,2")
        ex = sorted(set(r2(pl)) - set(pads) - set(via)); lost = (set(pads) | set(via)) - set(r2(pl))
        if lost or any(d != 0.4 for _, _, d in ex) or len(r2(pl)) != len(set(r2(pl))): er("PTH не збігається з платою", lost, ex)
        say("   з них зшивних GND: %d" % len(ex))
    for t, L in (("металізовані", pl), ("неметалізовані", npl)):
        by = {}
        for _, _, d in L: by[d] = by.get(d, 0) + 1
        say("   отвори %s: %d%s" % (t, len(L), " (" + ", ".join("Ø%.1f × %d" % q for q in sorted(by.items())) + ")" if L else ""))
    # мідь → ділянки → кола
    pin = netxml(num); px = gerb.PX; rc = lambda x, y: (int((BOX[3] - y) / px), int((x - BOX[0]) / px)); drill = pl + npl; cu = {"B": "gbl", "F": "gtl"}; A = {}
    for s in ("B", "F") if num == 2 else ("B",):
        a = G[cu[s]][0]
        for x, y, d in drill: a.cap(x, y, x, y, d / 2, False)
        A[s] = gerb.Areas(a.a)
    U = verify.Uni()
    def ring(s, x, y, d):                             # ділянки міді навколо отвору: ціле кільце — одна ділянка
        q = {A[s].at(*rc(x + (d / 2 + 0.06) * math.cos(t * math.pi / 36), y + (d / 2 + 0.06) * math.sin(t * math.pi / 36))) for t in range(72)}; return q.pop() if len(q) == 1 else None
    at = {}
    for x, y, d in pl:
        q = [ring(s, x, y, d) for s in A]
        if None in q: er("розірване кільце навколо отвору", x, y); continue
        U.u(("B", q[0]), ("F", q[1]))
    for p in B.pads:
        x, y = p["x"] - X0, p["y"] - Y0; s = "B" if p["layer"] != "F" else "F"; q = ring(s, x, y, p["drill"]) if p["drill"] else A[s].at(*rc(x, y)); n = "%s.%s" % (p["ref"], p["num"])
        if q is None: er("немає міді під площадкою", n); continue
        if n not in pin: er("площадки немає в схемі:", n); continue
        at.setdefault(n, []).append((s, q))
    for n in set(pin) - set(at): 
        if not (num == 1 and n == "U1.VIN"): er("вивід схеми без площадки:", n)
    for n, L in at.items():
        if len(L) > 1 and n[0] != "W": er("кілька площадок з одним номером:", n) if n.split(".")[1] not in ("GND",) else None
        if n[0] == "W": U.u(*L)                       # перемичка
    if num == 1: U.u(at["R10.1"][0], at["R10.2"][0])
    comp = {}; bynet = {}
    for n, L in at.items():
        for q in L: comp.setdefault(U.f(q), set()).add(pin[n]); bynet.setdefault(pin[n], set()).add(U.f(q))
    op = [n for n, c in bynet.items() if len(c) > 1]; sh = [c for c in comp.values() if len(c) > 1]
    for n in op: er("розрив кола", n)
    for c in sh: er("замикання", c)
    isl = sum(1 for s in A for i in A[s].ids if U.f((s, i)) not in comp); real = [n for n in bynet if not n.startswith("unconnected")]
    say("   кола з міді, отворів%s: %d з %d виводами, розривів %d, замикань %d; мідних ділянок без жодної площадки %d" % (" і перемичок" if num == 1 else "", len(real), sum(len(L) for n, L in at.items() if pin[n] in real), len(op), len(sh), isl))
    num_ = {n: i + 1 for i, n in enumerate(sorted(bynet))}; I = {}
    for s in A:
        I[s] = A[s].image({i: num_[next(iter(comp[U.f((s, i))]))] if U.f((s, i)) in comp else 999 for i in A[s].ids}); m = gap(I[s], 20); ys, xs = np.nonzero(I[s]); e = min(xs.min() * px - 0.5, ys.min() * px - 0.5, 73.3 - (xs.max() + 1) * px + 0.5, 34 - (ys.max() + 1) * px + 0.5)
        say("   мідь %s: %.1f %% площі; найменша відстань між колами %s мм (± 0,02); до краю плати %.2f мм" % ({"B": "знизу", "F": "згори"}[s], 100.0 * (I[s] > 0).sum() * px * px / (73.3 * 34), "%.2f" % m if m else "понад 0,40", e))
        if (m or 9) < (0.23 if num == 2 else 0.30) or e < 0.3: er("завеликий ризик: зазор %s, край %.2f" % (m, e))
    # маска: відкриті площадки, закриті перехідні отвори, під одним вікном — одне коло
    for s, e in (("B", "gbs"), ("F", "gts")):
        if e not in G: continue
        M = G[e][0].a; W = gerb.Areas(M); k = 0
        for p in B.pads:
            if not p["drill"] and p["layer"] != s: continue
            if num == 1 and s == "F": continue
            x, y = p["x"] - X0, p["y"] - Y0; pt = [rc(x + (p["drill"] / 2 + 0.15) * math.cos(t), y + (p["drill"] / 2 + 0.15) * math.sin(t)) for t in ((0,) if p["ref"] + p["num"] == "U1D13" and s == "B" else (0, 1.57, 3.14, 4.71))] if p["drill"] else [rc(x, y)]; k += 1
            if not all(M[q] for q in pt): er("маска закриває площадку %s.%s (%s)" % (p["ref"], p["num"], s))
        w = np.zeros(M.shape, bool); two = 0
        for i in W.ids:
            pass
        lab = W.image({i: n + 1 for n, i in enumerate(W.ids)}); f = (lab > 0) & (I[s] > 0); pr = set(zip(lab[f].tolist(), I[s][f].tolist())); cnt = {}
        for a, b in pr: cnt.setdefault(a, set()).add(b)
        two = [v for v in cnt.values() if len(v) > 1]; tent = sum(1 for x, y, d in drill if num == 2 and d in (0.4, 0.5) and M[rc(x, y)])
        say("   маска %s: вікон %d, площадок відкрито %d, вікон над двома колами %d%s" % ({"B": "знизу", "F": "згори"}[s], len(W.ids), k, len(two), ", відкритих перехідних отворів %d" % tent if num == 2 else ""))
        if two or tent or not len(W.ids): er("маска %s" % s)
    # написи не на площадках; паста
    for s, e, mk in (("згори", "gto", "gts"), ("знизу", "gbo", "gbs")):
        q = G[e][0].a; k = int((q & G[mk][0].a).sum()) if mk in G else sum(int(q[rc(p["x"] - X0, p["y"] - Y0)]) for p in B.pads if p["drill"]); w = min(l[4] for l in G[e][1]["lines"]); say("   написи %s: %.0f мм² фарби, на відкритих площадках %d точок, найтонша лінія %.2f мм" % (s, q.sum() * px * px, k, w))
        if k or w < 0.149: er("написи %s" % s)
    if "gtp" in G:
        k = len(gerb.Areas(G["gtp"][0].a).ids); n = sum(1 for p in B.pads if not p["drill"]); say("   паста: %d вікон, SMD-площадок %d" % (k, n))
        if k != n: er("паста")
    # IPC-356 і pick-and-place
    t = open(os.path.join(K.PCB, "fab", NAME[num] + ".d356"), encoding="utf-8").read().split("\n"); rec = [l for l in t if l[:3] in ("317", "327")]; q = {}
    for l in rec:
        r, n = l[20:26].strip(), l[27:31].strip(); q[(r, n)] = q.get((r, n), 0) + 1
    say("   IPC-356: записів %d (%s)" % (len(rec), "усі неметалізовані, доступ знизу" if num == 1 and all("A02" in l for l in rec) and not any(re.search(r"D\d{4}P", l) for l in rec) else "металізовані, доступ з обох боків"))
    if view: picture(view, num, G, I, drill)
    return bad


def pcbway(num, say=print):                           # набір для PCBWay: ті самі шари й отвори; назви — за таблицею фабрики; площадки — без параметрів у макросах
    n = NAME[num]; bad = []; rd = lambda s: {f[len(n) + 1:]: z.read(f).decode("utf-8") for z in (zipfile.ZipFile(os.path.join(K.PCB, "fab", n + s)),) for f in z.namelist()}
    A, B = rd("-gerber.zip"), rd("-PCBWay.zip"); A = {f.rsplit(".", 1)[0]: t for f, t in A.items()}; want = ["B_Cu.gbr", "B_Mask.gbr", "B_Silkscreen.gbr", "Edge_Cuts.gbr"] + (["F_Cu.gbr", "F_Mask.gbr", "F_Paste.gbr"] if num == 2 else []) + ["F_Silkscreen.gbr", "NPTH.drl"] + (["PTH.drl"] if num == 2 else []) + ["job.gbrjob"]; dif = 0
    if sorted(B) != want or {f.rsplit(".", 1)[0] for f in B} != set(A): bad.append("PCBWay, перелік файлів: %s" % sorted(B))
    for f, t in B.items():
        o = A.get(f.rsplit(".", 1)[0], "")
        if "/Users/" in t or "/private/" in t: bad.append("PCBWay, шляхи комп'ютера: " + f)
        if f.endswith(".gbr"):
            if "$" in t or "RoundRect," in t: bad.append("PCBWay, макрос із параметрами: " + f)
            a, b = gerb.gerber(o, BOX)[0].a, gerb.gerber(t, BOX)[0].a; k = int((a != b).sum()); dif += k
            if k or not b.any(): bad.append("PCBWay, шар не той: %s, точок %d" % (f, k))
        elif f.endswith(".drl"):
            a, b = gerb.excellon(o), gerb.excellon(t)
            if a[1] != b[1] or sorted(a[0]) != sorted(b[0]): bad.append("PCBWay, отвори не ті: " + f)
    if num == 2:
        L = lambda s, **k: list(csv.reader(open(os.path.join(K.PCB, "fab", n + s), encoding="utf-8-sig", newline=""), **k))[1:]; mine = {r: (q[4], q[7]) for q in L("-BOM-PCBWay.csv") for r in q[1].split(",")}; main = {r: q[6] for q in L("-BOM.csv", delimiter=";") for r in q[0].split(", ")}; pos = {q[0]: (q[2], q[3], q[4], float(q[5])) for q in L("-Centroid-PCBWay.csv")}
        if {r: v[0] for r, v in mine.items()} != main: bad.append("PCBWay, список деталей не збігається з основним")
        if {r for r, v in mine.items() if v[1] == "SMD"} != set(pos) or {r for r, v in mine.items() if v[1] != "SMD"} != {"C1", "C2"}: bad.append("PCBWay, не ті деталі для фабрики")
        if pos != {q[0]: (q[1], q[2], "T", float(q[4])) for q in L("-CPL-JLCPCB.csv")}: bad.append("PCBWay, розстановка не та")
    say("%s-PCBWay.zip: файлів %d, відмінних точок у шарах %d, отвори ті самі%s" % (n, len(B), dif, "; деталей для фабрики %d" % len(pos) if num == 2 else "")); return bad


def picture(view, num, G, I, drill):                  # вигляд готової плати з прочитаних файлів: верх і низ (низ — як у руках, дзеркально)
    base, MASK, CU, PAD, SILK = [np.array(c, float) for c in ((168, 156, 104), (18, 92, 45), (30, 118, 62), (208, 210, 214), (244, 244, 240))]; os.makedirs(view, exist_ok=True); h = np.zeros(I["B"].shape, bool); H = gerb.Pic(*BOX); O = gerb.Pic(*BOX)
    for x, y, d in drill: H.cap(x, y, x, y, d / 2)
    O.poly([(1, 0), (72.3, 0), (73.3, 1), (73.3, 33), (72.3, 34), (1, 34), (0, 33), (0, 1)])
    for s, m, k in (("F", "gts", "gto"), ("B", "gbs", "gbo")):
        a = np.empty(h.shape + (3,)); a[:] = base; c = I[s] > 0 if s in I else h
        if m in G: a[:] = MASK; a[c] = CU; w = G[m][0].a; a[w] = base; a[w & c] = PAD
        a[G[k][0].a] = SILK; a[H.a | ~O.a] = 255; a = a[:a.shape[0] // 2 * 2, :a.shape[1] // 2 * 2]; a = (a[0::2, 0::2] + a[1::2, 0::2] + a[0::2, 1::2] + a[1::2, 1::2]) / 4; gerb.png(os.path.join(view, "gerber-pcb%d-%s.png" % (num, {"F": "top", "B": "bottom"}[s])), (a if s == "F" else a[:, ::-1]).astype(np.uint8))


if __name__ == "__main__":
    v = [a for a in sys.argv[1:] if a[0] != "-"]; bad = []
    for n in (2, 1): b = board(n, v[0] if v else None) + pcbway(n); bad += b; print("   " + ("зауважень немає" if not b else "ПОМИЛКИ:\n      " + "\n      ".join(b)))
    print("ФАЙЛИ ДЛЯ ФАБРИКИ: %s" % ("помилок немає" if not bad else "помилок %d" % len(bad))); sys.exit(1 if bad else 0)
