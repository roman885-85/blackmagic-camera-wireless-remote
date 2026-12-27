# FZ-1 · снимки заводских плат (PCB-2 — двухсторонняя, PCB-1 — односторонняя): плата из ../../pcb/3d (GLB из KiCad), детали — точные модели, место каждой — placement.json.
#   blender -b --factory-startup --python pcb.py -- [-q] [-t потоков] имена…    → out/<имя>.fzb и .raw.png, дальше — как у scenes.py (queue.sh, finish.py)
#   имена: pcb2-top pcb2-bottom pcb1-top pcb1-bottom pcb2-box pcb1-box pcb2-wired pcb1-wired pcb-three
import sys, os, json; sys.dont_write_bytecode = True; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fzlib; from fzlib import *; import fzbox as B
AV = sys.argv[sys.argv.index("--") + 1:]; QUICK = "-q" in AV; TH = int(AV[AV.index("-t") + 1]) if "-t" in AV else 14; NAMES = [a for i, a in enumerate(AV) if not a.startswith("-") and (i == 0 or AV[i - 1] != "-t")]
PCB = os.environ.get("FZ_PCB", os.path.join(fzlib.HERE, "..", "..", "pcb")); PL = json.load(open(os.path.join(PCB, "3d", "placement.json"), encoding="utf-8"))["boards"]; I4 = Matrix(); FZ = (0, 0, 1, .2); W169 = (16 / 9, 16 / 9)
PBR.update({"fr4": dict(col="#b79f62", r=.46, coat=(.25, .25), n=(.05, 9)), "maskgrn": dict(col="#0b4a20", r=.30, coat=(.75, .12), alpha=.80), "pcbcu": dict(col="#b8733f", m=1, r=.34), "hasl": dict(col="#c9cdd0", m=1, r=.20, n=(.10, 4)), "silkw": dict(col="#e9eae6", r=.55), "enam": dict(col="#1f6fd1", r=.34)})
KEY = {"copper": "pcbcu", "vias": "pcbcu", "pads": "hasl", "core": "fr4", "mask_top": "maskgrn", "mask_bottom": "maskgrn", "silk_top": "silkw", "silk_bottom": "silkw"}; _glb = {}
NET = {"UART_RX": "#1390a6", "EN": "#2f78d8", "+5V": "#e0a010", "VSENSE": "#7d8186"}                   # перемычки PCB-1 — цвета документа № 8


def board(S, n, M=I4):
    """плата без деталей: у каждой составляющей GLB свой материал; оси — оси коробки"""
    if n not in _glb:
        old = set(bpy.data.objects); bpy.ops.import_scene.gltf(filepath=os.path.join(PCB, "3d", "FZ-1-PCB-%d-v1-bare.glb" % n)); d = _glb[n] = {}
        for o in [o for o in bpy.data.objects if o not in old]:
            if o.type == "MESH": me = o.data; me.transform(Matrix.Scale(1000, 4) @ o.matrix_world); me.materials.clear(); me.materials.append(material(KEY[o.name.split(".")[0]], bev=0)); me.polygons.foreach_set("material_index", [0] * len(me.polygons)); d[o.name.split(".")[0]] = me
            bpy.data.objects.remove(o)
    for k, me in _glb[n].items(): ob = bpy.data.objects.new("pcb." + k, me); S.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ M @ T(0, 0, 9.545); S.objs.append(("pcb", ob, k == "core"))


MESHES = {"R1206": "r1206", "C1206": "c1206", "F1812": "f1812", "SMA": "ss34"}
def parts(S, n, M=I4, modules=True, solder=True):
    b = PL["FZ-1-PCB-%d-v1" % n]; tht = []
    if modules:
        S.add("nano", "nano", M @ T(B.GX0 - 3.81, B.GY0 + 7.62 - 8.9, B.MOD_Z)); tht += B.NANO_PINS + B.TMC_PINS
        for k, i in (("tmc_z", 0), ("tmc_f", 7)): S.add(k, "tmc", M @ T(B.GX0 + 20.5 * B.GP, B.GY0 + (i + 2.5) * B.GP, B.MOD_Z))
    for c in b["components"]:
        if "pad1" not in c: continue
        x, y = c["x"], c["y"]; a = math.degrees(math.atan2(c["pad1"][1] - y, c["pad1"][0] - x)) + 180; top = c["side"] == "top"; m = "ecap" if c["package"].startswith("radial") else MESHES[c["package"]]     # у моделей вывод 1 (катод, «+») — со стороны −x
        S.add(c["ref"].lower(), m, M @ T(x, y, B.PCB_TOP if top else B.PCB_Z) @ Rz(a) @ (I4 if top else Rx(180)))
        if m == "ecap": tht += [tuple(c["pad1"]), (2 * x - c["pad1"][0], 2 * y - c["pad1"][1])]
    for q in b["jumpers"]:
        (x0, y0), (x1, y1) = q["from"], q["to"]; L = math.hypot(x1 - x0, y1 - y0); ux, uy = (x1 - x0) / L, (y1 - y0) / L; z = q["axis_z"]; f = lambda s, h: (x0 + ux * s, y0 + uy * s, h); e = .55
        S.tube(q["ref"].lower() + "c", [f(0, B.PCB_Z - 1.3), f(0, z - e), f(e * .3, z - e * .3), f(e, z), f(L - e, z), f(L - e * .3, z - e * .3), f(L, z - e), f(L, B.PCB_Z - 1.3)], .30, "tin", spline=False, lines=False, M=M)
        S.tube(q["ref"].lower(), [f(.95, z), f(L - .95, z)], .56, NET[q["net"]], spline=False, M=M); tht += [(x0, y0), (x1, y1)]
    if solder: B.joints(S, "joint", tht, M=M)
    return b


def pads(n): return {(q["ref"], q["pad"]): (q["x"], q["y"]) for q in PL["FZ-1-PCB-%d-v1" % n]["wire_pads"]}
def wires(S, n):
    """провода от площадок платы к модулям и разъёмам блока; у PCB-1 паяются снизу, у PCB-2 — сверху"""
    q = pads(n); up = n == 2; zt = B.PCB_TOP; end = lambda p: [(p[0], p[1], zt + .9), (p[0], p[1], B.PCB_Z - .7)]; J = []
    for i, k in enumerate(("3V3", "GND", "CE", "CSN", "SCK", "MOSI", "MISO")):                         # радио: порядок контактов модуля
        p = q["X3", k]; x = -16 + 1.555 + i * 1.27; J.append(p); S.tube("w_nrf%d" % i, [(x, 19.6, 10.9), (x, 18.5, 11.1), ((x * .6 + p[0] * .4), 17.6 + .2 * (i % 3), zt + 2.6 + .42 * i), ((x * .15 + p[0] * .85), p[1] + 1.0, zt + 2.2 + .2 * i)] + end(p), .38, B.NC[i])
    MC = ["orange", "pink", "yellow", "blue"]
    for r, (ref, y0) in enumerate((("X6", 9), ("X5", -9))):
        for i in range(4):
            a = math.radians(45 + 90 * i); yy, zz = y0 + 2.5 * math.cos(a), 17 + 2.5 * math.sin(a); p = q[ref, str(i + 1)]; J.append(p); S.tube("w_gx%d%d" % (r, i), [(28.6, yy, zz), (26.6, yy, zz + .3), ((26.6 + p[0]) / 2 - .6, (yy + p[1]) / 2, (zz + zt) / 2 + 1.6), (p[0], p[1], zt + 2.6)] + end(p), .55, MC[i])
    for i, k in enumerate("+-"):
        p = q["X1", k]; y = 7.0 + (-2.4 if i else 2.6) * .7; J.append(p); S.tube("w_dc%d" % i, [(-26.2, y, 17.6 + (1.6 if i else -1)), (-24.6, y, 17.0), (p[0] - .2, (p[1] + y) / 2, zt + 4.2), (p[0], p[1], zt + 2.2)] + end(p), .72, "black" if i else "red")
    for i, k in enumerate(("IN-", "IN+", "OUT-", "OUT+")):
        p = q["X2", k]; x = 21.4 + (1.5 if i < 2 else 20.5); y = -8.5 + (1.5 if i % 2 == 0 else 15.5); J.append(p); S.tube("w_mp%d" % i, [(x, y, 5.1), (x, y, 6.4), ((x * .7 + p[0] * .3), (y * .7 + p[1] * .3), 7.2 + .3 * i), ((x * .2 + p[0] * .8), (y * .2 + p[1] * .8), 7.4 + .3 * i), (p[0], p[1], 8.4), (p[0], p[1], zt + (.7 if up else .2))], .55, "black" if i % 2 == 0 else ("red" if i == 1 else "orange"))
    B.joints(S, "jw", J, z=zt if up else B.PCB_Z, up=up, r=.85, h=.9, rp=.5)


def box(S, n, wired=False):
    B.base(S); S.add("paint", "paint", lines=False); board(S, n); parts(S, n); B.mp1584(S); B.nrf(S); B.connectors(S); B.hardware(S, lidz=None, pcbz=0)
    if wired: wires(S, n)


SCN = {}
def sc(name, smp=56):
    def d(f): SCN[name] = (f, smp); return f
    return d
for n in (2, 1):
    sc("pcb%d-top" % n)(lambda S, n=n: (board(S, n), parts(S, n), S.view(-15, 54, fov=20, floor=True, long=1800, lim=W169, margin=.05)))
    sc("pcb%d-bottom" % n)(lambda S, n=n: (board(S, n, Rx(180)), parts(S, n, Rx(180)), S.view(-15, 58, fov=20, floor=True, long=1800, lim=W169, margin=.05)))   # перевёрнута на себя: левый конец остаётся слева
    sc("pcb%d-box" % n)(lambda S, n=n: (box(S, n), S.view(-14, 56, fov=20, floor=True, long=1800, lim=W169, margin=.03)))
    sc("pcb%d-wired" % n)(lambda S, n=n: (box(S, n, True), S.view(-14, 56, fov=20, floor=True, long=1800, lim=W169, margin=.03)))
@sc("pcb-three")
def _(S):                                                                       # три варианта рядом: макетная, PCB-2, PCB-1
    k = len(S.objs); B.perfboard(S)
    for _i, ob, _l in S.objs[k:]: ob.matrix_world = Matrix.Scale(SC, 4) @ T(-84, 0, 0) @ Matrix.Scale(1 / SC, 4) @ ob.matrix_world
    board(S, 2); parts(S, 2); board(S, 1, T(84, 0, 0)); parts(S, 1, T(84, 0, 0)); S.view(0, 58, fov=16, floor=True, long=2400, margin=.03)


for nm in NAMES or list(SCN):
    f, smp = SCN[nm]
    try: S = Scene(nm, samples=smp); f(S); S.render(threads=TH, quick=QUICK)
    except Exception as e:
        import traceback; print("ОШИБКА сцены", nm, repr(e)); traceback.print_exc()
