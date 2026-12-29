# -*- coding: utf-8 -*-
"""Картинки кейса: blender -b --factory-startup -P scene.py -- <тека OFF із build.py> <тека виводу> сцена…
   Поруч із PNG — <сцена>.json: камера знімка (для labels.py). Рахує процесор (SMP — проміні, TH — потоки, RX — ширина)."""
import bpy, json, math, os, sys
import numpy as np
from mathutils import Matrix, Vector
A = sys.argv[sys.argv.index("--") + 1:]; SRC, OUT, WANT = os.path.abspath(A[0]), os.path.abspath(A[1]), A[2:]; os.makedirs(OUT, exist_ok=True)
H1, H2, H3 = 80, 67, 51; Z = [0, H1, H1 + H2, H1 + H2 + H3]                                            # крок лотків — storage_case.scad
T = lambda *v: Matrix.Translation(v); R = lambda a, b, c: Matrix.Rotation(math.radians(c), 4, "Z") @ Matrix.Rotation(math.radians(b), 4, "Y") @ Matrix.Rotation(math.radians(a), 4, "X")
FL = 1.6; BOX = T(-28.6, -22.4, 37.0) @ R(90, 0, 0); RING = lambda z: T(-27, 20, FL + z)
IN = {1: [("rail", T(0, -40.6, 83.6)), ("cab", T(0, 0, 0))],
      2: [("box", BOX), ("clamp", BOX @ T(0, 0, -27.4)), ("bridge", T(-40.4, 68.9, 12.2) @ R(90, 0, 0)), ("B4", T(-77.2, 28.8, FL + 27.6) @ R(0, 90, 0)), ("B5", T(1.4, -7.2, FL + 17.4) @ R(0, 90, 0)), ("B5", T(15.0, -7.2, FL + 17.4) @ R(0, 90, 0)), ("B6", T(2, 20, FL + 13) @ R(0, 90, 0)), ("shoe", T(-28.6, 40, FL + .2)), ("psu", T(0, 0, 0))],
      3: [("band", RING(0)), ("band", RING(6)), ("nikon-zoom", RING(12)), ("nikon-focus", RING(18)), ("oly-zoom", RING(24)), ("oly-focus", RING(30)), ("lumix-zoom", RING(36.2)), ("lumix-focus", RING(42.2))] + [(x, T(0, 0, 0)) for x in ("usb", "psu5", "keys", "screws")]}
def tray(i, z=0, x=0, full=True, latch=True): return [("K%d" % i, T(x, 0, z))] + ([("K5", T(x, 0, z))] if i > 1 and latch else []) + ([(n, T(x, 0, z) @ m) for n, m in IN[i]] if full else [])
def lid(z=0, x=0, up=False, latch=True): return [("K4", T(x, 0, z)), ("K6up" if up else "K6", T(x, 0, z)), ("K7", T(x, 0, z)), ("K7l", T(x, 0, z))] + ([("K5", T(x, 0, z))] if latch else [])
# сцена: предмети, азимут, кут, ширина поля (мм), центр, відношення сторін. Підписи ставить labels.py
S = {
    "keis": (tray(1, full=False) + tray(2, Z[1], full=False) + tray(3, Z[2], full=False) + lid(Z[3], up=True), 28, 17, 344, (0, 0, 122), .92),
    "all": (tray(1) + tray(2, 175) + tray(3, 335) + lid(478), 26, 27, 560, (0, 0, 250), 1.30),
    "t1": (tray(1), 18, 56, 272, (0, 0, 28), .84), "t2": (tray(2), 18, 56, 272, (0, 0, 24), .84), "t3": (tray(3), 18, 56, 272, (0, 0, 18), .84),
    "top1": (tray(1), 0, 89.9, 186, (0, 0, 80), 1), "top2": (tray(2), 0, 89.9, 186, (0, 0, 67), 1), "top3": (tray(3), 0, 89.9, 186, (0, 0, 51), 1),
    "open": (tray(1, full=False) + tray(2, Z[1], 16, full=False) + tray(3, Z[2], 16, full=False) + lid(Z[3], 16), 20, 16, 330, (8, 0, 104), .86),
    "latch": (tray(1, full=False) + tray(2, Z[1], full=False), 12, 18, 118, (6, -74, 84), .56),
    "latchin": ([("K4", T(0, 0, 0)), ("K6", T(0, 0, 0)), ("K7", T(0, 0, 0)), ("K7l", T(0, 0, 0)), ("K5", T(0, 0, -26))], 16, -24, 132, (4, -76, -5), .60),
    "handle": ([("K4", T(0, 0, 0)), ("K6up", T(0, 0, 26)), ("K7", T(46, 0, 0)), ("K7l", T(-46, 0, 0)), ("K5", T(0, 0, 0))], 28, 36, 330, (0, 0, 30), .66),
}
MATS = {}
PLAIN = {(249, 215, 44): (51, 54, 59), (157, 203, 81): (51, 54, 59), (249, 215, 45): (51, 54, 59)}                       # колір OpenSCAD «без кольору» → чорний пластик
def mat(c):
    c = PLAIN.get(c, c)
    if c in MATS: return MATS[c]
    m = bpy.data.materials.new("m%02x%02x%02x" % c); m.use_nodes = True; nt = m.node_tree; b = nt.nodes["Principled BSDF"]; lin = [((v / 255 + .055) / 1.055) ** 2.4 if v > 10 else v / 255 / 12.92 for v in c]; plastic = c in ((51, 54, 59), (255, 122, 26), (240, 125, 0))
    if c == (51, 54, 59): lin = [.027, .029, .033]
    if c in ((255, 122, 26), (240, 125, 0)): lin = [.86, .17, .008]
    b.inputs["Base Color"].default_value = (*lin, 1); metal = max(c) - min(c) < 14 and 90 < min(c) < 226; b.inputs["Metallic"].default_value = .85 if metal else 0; b.inputs["Roughness"].default_value = .34 if metal else .46 if plastic else .42
    if plastic:                                                                                       # ледь помітні шари друку
        g = nt.nodes.new("ShaderNodeNewGeometry"); s = nt.nodes.new("ShaderNodeSeparateXYZ"); w = nt.nodes.new("ShaderNodeMath"); w.operation = "MULTIPLY"; w.inputs[1].default_value = 2 * math.pi / .4; q = nt.nodes.new("ShaderNodeMath"); q.operation = "SINE"; p = nt.nodes.new("ShaderNodeBump"); p.inputs["Strength"].default_value = .10; p.inputs["Distance"].default_value = .03
        nt.links.new(g.outputs["Position"], s.inputs[0]); nt.links.new(s.outputs["Z"], w.inputs[0]); nt.links.new(w.outputs[0], q.inputs[0]); nt.links.new(q.outputs[0], p.inputs["Height"]); nt.links.new(p.outputs[0], b.inputs["Normal"])
    MATS[c] = m; return m
MESH = {}
def mesh(n):                                                              # у кейсі блок вимкнено: напис на екрані моделі — чорний
    if n in MESH: return MESH[n]
    l = open("%s/%s.off" % (SRC, n)).read().split("\n"); h = l[0].split(); k = 1
    if len(h) < 4: h = ["OFF"] + l[1].split(); k = 2
    nv, nf = int(h[1]), int(h[2]); v = np.array(" ".join(l[k:k + nv]).split(), dtype=np.float32).reshape(-1, 3); F, C = [], []
    for x in l[k + nv:k + nv + nf]: q = x.split(); m = int(q[0]); F.append([int(i) for i in q[1:m + 1]]); C.append(tuple(int(float(i)) for i in q[m + 1:m + 4]) if len(q) >= m + 4 else (51, 54, 59)); C[-1] = (11, 11, 11) if n == "box" and C[-1] == (255, 255, 255) else C[-1]
    e = bpy.data.meshes.new(n); e.from_pydata(v.tolist(), [], F); cs = sorted(set(C)); ix = {c: i for i, c in enumerate(cs)}
    for c in cs: e.materials.append(mat(c))
    e.polygons.foreach_set("material_index", [ix[c] for c in C]); e.validate(); e.update(); e.shade_smooth(); e.set_sharp_from_angle(angle=math.radians(24)); MESH[n] = e; return e
def light(n, c, az, el, dist, size, e):
    l = bpy.data.lights.new(n, "AREA"); l.size = size; l.energy = e; o = bpy.data.objects.new(n, l); bpy.context.scene.collection.objects.link(o); x, y = math.radians(az), math.radians(el); v = Vector((math.sin(x) * math.cos(y), -math.cos(x) * math.cos(y), math.sin(y))); o.location = c + v * dist; o.rotation_euler = (-v).to_track_quat("-Z", "Y").to_euler()
def shoot(name):
    it, az, el, wd, c, ar = S[name]; sc = bpy.context.scene
    for o in list(bpy.data.objects): bpy.data.objects.remove(o)
    for n, m in it: o = bpy.data.objects.new(n, mesh(n)); o.matrix_world = m; sc.collection.objects.link(o)
    c = Vector(c); g = bpy.data.meshes.new("g"); s = 4000; zf = min(m.translation.z for n, m in it if n[0] == "K"); g.from_pydata([(-s, -s, zf), (s, -s, zf), (s, s, zf), (-s, s, zf)], [], [(0, 1, 2, 3)]); fl = bpy.data.objects.new("g", g); sc.collection.objects.link(fl)
    if el < 0: fl.hide_render = True                                                                    # знизу — без підлоги
    fm = bpy.data.materials.new("floor"); fm.use_nodes = True; b = fm.node_tree.nodes["Principled BSDF"]; b.inputs["Base Color"].default_value = (.72, .74, .76, 1); b.inputs["Roughness"].default_value = .8; g.materials.append(fm)
    cam = bpy.data.cameras.new("c"); co = bpy.data.objects.new("c", cam); sc.collection.objects.link(co); sc.camera = co; a, e = math.radians(az), math.radians(el); d = Vector((math.sin(a) * math.cos(e), -math.cos(a) * math.cos(e), math.sin(e))); dist = wd * 3.0
    co.location = c + d * dist; co.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler(); cam.sensor_width = 36; cam.lens = 36 * dist / wd; cam.clip_end = 1e5
    k = max(1, wd / 420) ** 1.0; light("k", c, az - 48, 48, 900, 340, 5.6e6 * k); light("f", c, az + 62, 30, 900, 560, 2.6e6 * k); light("t", c, az + 175, 62, 900, 420, 3.8e6 * k)
    w = bpy.data.worlds.new("w"); sc.world = w; w.use_nodes = True; w.node_tree.nodes["Background"].inputs[0].default_value = (.93, .95, .97, 1); w.node_tree.nodes["Background"].inputs[1].default_value = .62
    sc.render.engine = "CYCLES"; sc.cycles.device = "CPU"; sc.cycles.samples = int(os.environ.get("SMP", "32")); sc.cycles.use_denoising = True; sc.render.threads_mode = "FIXED"; sc.render.threads = int(os.environ.get("TH", "8")); sc.view_settings.view_transform = "AgX"; sc.view_settings.look = "AgX - Medium High Contrast"; sc.view_settings.exposure = float(os.environ.get("EXP", ".35"))
    rx = int(os.environ.get("RX", "900")); sc.render.resolution_x = rx; sc.render.resolution_y = int(rx * ar); sc.render.filepath = "%s/%s.png" % (OUT, name); bpy.ops.render.render(write_still=True)
    json.dump(dict(w=rx, h=int(rx * ar), eye=list(co.location), r=list(co.matrix_world.to_3x3().col[0]), u=list(co.matrix_world.to_3x3().col[1]), f=list(-co.matrix_world.to_3x3().col[2]), cam=math.degrees(2 * math.atan(ar * 36 / 2 / cam.lens))), open("%s/%s.json" % (OUT, name), "w"), indent=1); print("ГОТОВО", name)
for n in WANT or list(S): shoot(n)
