# FZ-1 · библиотека рендера для Blender (Cycles, процессор): материалы по цвету детали, загрузка сеток, провода, свет, снимок.
# Все размеры — мм, оси — как в рабочих моделях; в Blender 1 единица = 100 мм (SC).
import json, math, os, subprocess, sys, time
import bpy
import numpy as np
from mathutils import Matrix, Vector

HERE = os.path.dirname(os.path.abspath(__file__))
MESH = os.environ.get("MESH", os.path.join(HERE, "mesh"))
OUT = os.environ.get("OUT", os.path.join(HERE, "out"))
FZRT = os.environ.get("FZRT", os.path.join(HERE, "fzrt"))
SC = 0.01


def T(x=0, y=0, z=0): return Matrix.Translation((x, y, z))
def Rx(a): return Matrix.Rotation(math.radians(a), 4, "X")
def Ry(a): return Matrix.Rotation(math.radians(a), 4, "Y")
def Rz(a): return Matrix.Rotation(math.radians(a), 4, "Z")
def Mir(x=1, y=1, z=1): return Matrix.Diagonal((x, y, z, 1))
def P(M, p): v = M @ Vector(p); return (v.x, v.y, v.z)
def lin(h):
    h = h.lstrip("#"); c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return tuple(x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c)


# ---------------------------------------------------------------- материалы: код цвета → свойства
# col — цвет, m — металл, r — шероховатость, coat — лак (вес, шероховатость), bev — скругление рёбер в мм, n — рябь (сила, частота 1/мм)
PBR = {
    "b4b7bc": dict(col="#a9acb1", m=1, r=.34, bev=.12, n=(.10, 6)),          # оцинкованная сталь
    "d0d2d6": dict(col="#c9cbce", m=1, r=.17, bev=.10),                       # никель
    "c9a24b": dict(col="#c79a44", m=1, r=.24, bev=.08),                       # латунь
    "e0b050": dict(col="#d9a648", m=1, r=.26, bev=0),                         # золото площадок
    "cfd2d4": dict(col="#c6c9cc", m=1, r=.24, bev=.05, n=(.18, 5)),           # припой, олово
    "b87333": dict(col="#b56b35", m=1, r=.28, bev=0),
    "232428": dict(col="#26272b", m=.85, r=.38, bev=.10),                     # чернёная сталь
    "4a1f86": dict(col="#3a1573", r=.38, coat=(.7, .16), bev=0), "121315": dict(col="#0d0e10", r=.42, coat=(.6, .18), bev=0),
    "10437f": dict(col="#0c3a78", r=.38, coat=(.7, .16), bev=0), "0d3a66": dict(col="#0a3157", r=.36, coat=(.8, .14), bev=0),
    "1c6b34": dict(col="#17592b", r=.42, coat=(.6, .20), bev=0), "b9a66a": dict(col="#b9a66a", r=.6),
    "17181a": dict(col="#141517", r=.52, bev=.04, n=(.10, 9)), "8b8e92": dict(col="#7d8084", r=.6, bev=0), "f1f2f2": dict(col="#e9eaea", r=.55, bev=0),
    "1e1f21": dict(col="#17181a", r=.42, bev=.08), "1f62c4": dict(col="#1d5cc0", r=.36, bev=.25), "1c2f6b": dict(col="#16265c", r=.30, coat=(.4, .2), bev=0),
    "c9cfdc": dict(col="#c3cad8", r=.38, bev=0), "c4c7cb": dict(col="#bfc2c6", m=1, r=.30, bev=0), "8f9296": dict(col="#777a7e", m=1, r=.4, bev=0),
    "e3b21c": dict(col="#dda516", r=.42, bev=0, n=(.10, 2)), "2b2a20": dict(col="#2b2a20", r=.6, bev=0), "d8c29a": dict(col="#cdb283", r=.34, coat=(.4, .2), bev=0),
    "6b3a1a": dict(col="#5b2e12", r=.4, bev=0), "151516": dict(col="#121213", r=.4, bev=0), "e0701a": dict(col="#dd6410", r=.4, bev=0), "f2c81a": dict(col="#efc010", r=.4, bev=0),
    "6a3fa0": dict(col="#5a3096", r=.4, bev=0), "c3241c": dict(col="#b81d16", r=.45, bev=0), "c79a3a": dict(col="#c39433", m=.8, r=.35, bev=0), "1f7a3a": dict(col="#1a7036", r=.6, bev=0),
    "19191a": dict(col="#111112", r=.62, bev=.15, n=(.06, 4)), "0a0a0d": dict(col="#060608", r=.05, bev=.05), "17141f": dict(col="#0b0911", r=.07, bev=0),
    "a5651e": dict(col="#8a4d12", r=.25, coat=(.8, .1), bev=0), "141416": dict(col="#0f0f11", r=.5, bev=0, n=(.12, 3)), "eeeeea": dict(col="#e2e2dc", r=.42, bev=.12),
    "dfe2e4": dict(col="#cfd3d6", r=.4, bev=0), "b79a74": dict(col="#a5845c", r=.45, bev=.03), "141415": dict(col="#111112", r=.38, bev=.02), "3a3b3e": dict(col="#333438", r=.68, bev=.12, n=(.25, 4)),
    "a9abae": dict(col="#a9abae", r=.6, bev=0), "d9cda4": dict(col="#cdbf92", r=.40, bev=.08), "a9a594": dict(col="#a29d8b", m=1, r=.33, bev=.18, n=(.08, 5)), "777a7e": dict(col="#6d7074", m=1, r=.5, bev=0),
    "2c2d30": dict(col="#303135", r=.6, bev=0), "26272a": dict(col="#303135", r=.6, bev=0), "55585c": dict(col="#55585c", r=.6, bev=0), "e9e5c9": dict(col="#efe9c4", r=.25, bev=.05), "e9e9e4": dict(col="#dcdcd5", r=.85, bev=.05),
    # печать PETG
    "33363b": dict(col="#2c2f34", r=.43, bev=.18, fdm=1), "f07d00": dict(col="#e8700a", r=.38, bev=.18, fdm=1), "1d1f22": dict(col="#1b1d20", r=.43, bev=.18, fdm=1), "3d4046": dict(col="#383b41", r=.43, bev=.18, fdm=1),
    # камера, клетка, объектив, стойка
    "1b1c1e": dict(col="#1f2023", r=.44, bev=.5, n=(.16, 3.2)), "141517": dict(col="#1f2023", r=.66, bev=.2, n=(.10, 2)), "2a2b2e": dict(col="#2f3034", m=.6, r=.38, bev=.35, n=(.10, 5)), "8b8a86": dict(col="#827f79", m=.9, r=.36, bev=.25, n=(.12, 4)),
    "161718": dict(col="#1f2022", r=.40, bev=.15, n=(.10, 4)), "101112": dict(col="#17181a", r=.56, bev=.12, n=(.05, 3)), "c9a45a": dict(col="#c49b4c", m=.7, r=.4, bev=0), "ecece8": dict(col="#dcdcd6", r=.55, bev=0), "e0a070": dict(col="#f6d3ae", r=.75, bev=0, hatch=("#c2621a", 1.5)), "0b0d17": dict(col="#04050a", r=.03, coat=(1, .01), bev=0), "0b0d18": dict(glass=("#b9a4ff", .070, "#f2f4fb")), "0b0d19": dict(glass=("#7fe0b0", .085, "#eaf3ee")), "0b0d1a": dict(glass=("#ff9a5c", .11, "#efe6df")), "2c2d31": dict(col="#17181b", m=.6, r=.42, bev=0),
    "07080a": dict(col="#0a0b0e", r=.08, bev=0), "9da0a4": dict(col="#8f9297", m=1, r=.36, bev=.2, n=(.08, 5)), "e2574c": dict(col="#c22a1f", r=.35, bev=0), "2e3034": dict(col="#34363b", m=.3, r=.42, bev=.4, n=(.10, 4)), "3c3e42": dict(col="#3d3f44", r=.52, bev=.4, n=(.12, 3)), "d98a2b": dict(col="#d4761a", r=.4, bev=0),
    "303338": dict(col="#30333a", m=.2, r=.32, coat=(.5, .12), bev=.2), "202226": dict(col="#23252a", r=.58, bev=.3, n=(.08, 3)),
}
WIRE = {"red": "#b3140f", "black": "#141415", "blue": "#123fb8", "pink": "#dc6fa4", "yellow": "#e8bb10", "orange": "#e8730c", "white": "#dedbd3", "green": "#1f8a3d", "violet": "#6a35a0", "grey": "#7d8186", "brown": "#5a3216", "cable": "#17181a", "copper": "#b56b35"}
_mats, _mesh = {}, {}


def _node(nt, kind, **kw):
    n = nt.nodes.new(kind)
    for k, v in kw.items():
        if k == "op": n.operation = v
        elif k.startswith("i"): n.inputs[int(k[1:])].default_value = v
        else: setattr(n, k, v)
    return n


def material(key, fdm=None, **over):
    """key — код цвета из PBR или '#rrggbb'; fdm = (dx, dy, dz, слой мм) — направление печати в осях детали"""
    k = key.lstrip("#").lower(); d = dict(PBR.get(k, dict(col="#" + k, r=.5, bev=.1))); d.update(over)
    ck = (k, fdm if d.get("fdm") else None, tuple(sorted(over.items())))
    if ck in _mats: return _mats[ck]
    if d.get("glass"):                                          # тонкое просветлённое стекло: насквозь + цветной отблеск, у края сильнее
        rc, k0, tr = d["glass"]; m = bpy.data.materials.new("g_" + k); m.use_nodes = True; nt = m.node_tree; nt.nodes.clear(); L = nt.links.new; o = nt.nodes.new("ShaderNodeOutputMaterial"); mx = nt.nodes.new("ShaderNodeMixShader"); tb = nt.nodes.new("ShaderNodeBsdfTransparent"); gb = nt.nodes.new("ShaderNodeBsdfAnisotropic"); lw = nt.nodes.new("ShaderNodeLayerWeight"); lw.inputs[0].default_value = .5; pw = _node(nt, "ShaderNodeMath", op="POWER"); pw.inputs[1].default_value = 4.0; mp = nt.nodes.new("ShaderNodeMapRange"); mp.inputs[3].default_value = k0; mp.inputs[4].default_value = .75
        tb.inputs[0].default_value = (*lin(tr), 1); gb.inputs["Color"].default_value = (*lin(rc), 1); gb.inputs["Roughness"].default_value = .015; L(lw.outputs["Facing"], pw.inputs[0]); L(pw.outputs[0], mp.inputs[0]); L(mp.outputs[0], mx.inputs[0]); L(tb.outputs[0], mx.inputs[1]); L(gb.outputs[0], mx.inputs[2]); L(mx.outputs[0], o.inputs["Surface"]); _mats[ck] = m; return m
    m = bpy.data.materials.new("m_" + k); m.use_nodes = True; nt = m.node_tree; b = nt.nodes["Principled BSDF"]; L = nt.links.new
    b.inputs["Base Color"].default_value = (*lin(d["col"]), 1); b.inputs["Metallic"].default_value = d.get("m", 0); b.inputs["Roughness"].default_value = d.get("r", .5)
    if d.get("coat"): b.inputs["Coat Weight"].default_value, b.inputs["Coat Roughness"].default_value = d["coat"]
    if d.get("film"): b.inputs["Thin Film Thickness"].default_value, b.inputs["Thin Film IOR"].default_value = d["film"]
    if d.get("hatch"):                                          # штриховка разреза под 45°
        c2, st = d["hatch"]; tc = _node(nt, "ShaderNodeTexCoord"); dt = _node(nt, "ShaderNodeVectorMath", op="DOT_PRODUCT"); dt.inputs[1].default_value = (1 / st / 1.414, 1 / st / 1.414, 1 / st / 1.414); L(tc.outputs["Object"], dt.inputs[0])
        fr = _node(nt, "ShaderNodeMath", op="FRACT"); L(dt.outputs["Value"], fr.inputs[0]); lt = _node(nt, "ShaderNodeMath", op="LESS_THAN"); lt.inputs[1].default_value = .24; L(fr.outputs[0], lt.inputs[0])
        mx = _node(nt, "ShaderNodeMix", data_type="RGBA"); L(lt.outputs[0], mx.inputs[0]); mx.inputs[6].default_value = (*lin(d["col"]), 1); mx.inputs[7].default_value = (*lin(c2), 1); L(mx.outputs[2], b.inputs["Base Color"])
    if d.get("alpha", 1) < 1: b.inputs["Alpha"].default_value = d["alpha"]
    if d.get("emit"): b.inputs["Emission Color"].default_value = (*lin(d["emit"][0]), 1); b.inputs["Emission Strength"].default_value = d["emit"][1]
    nrm = None
    if d.get("bev"):
        n = _node(nt, "ShaderNodeBevel", samples=5); n.inputs["Radius"].default_value = d["bev"] * SC; nrm = n.outputs[0]
    if d.get("n"):
        tc = _node(nt, "ShaderNodeTexCoord"); nz = _node(nt, "ShaderNodeTexNoise"); nz.inputs["Scale"].default_value = d["n"][1]; nz.inputs["Detail"].default_value = 3; L(tc.outputs["Object"], nz.inputs["Vector"])
        bp = _node(nt, "ShaderNodeBump"); bp.inputs["Strength"].default_value = d["n"][0]; bp.inputs["Distance"].default_value = 0.25 * SC; L(nz.outputs[0], bp.inputs["Height"])
        if nrm: L(nrm, bp.inputs["Normal"])
        nrm = bp.outputs[0]
    if d.get("fdm") and fdm:                                    # слои печати: валики высотой в слой, на горизонтальных гранях — дорожки под 45°
        v = Vector(fdm[:3]).normalized(); h = fdm[3]; e1 = v.orthogonal().normalized(); e2 = v.cross(e1); r45 = (e1 + e2).normalized()
        tc = _node(nt, "ShaderNodeTexCoord")
        def dotn(src, vec): q = _node(nt, "ShaderNodeVectorMath", op="DOT_PRODUCT"); q.inputs[1].default_value = vec; L(src, q.inputs[0]); return q.outputs["Value"]
        def mt(op, a, bb=None, c=None):
            q = _node(nt, "ShaderNodeMath", op=op)
            for i, s in enumerate((a, bb, c)):
                if s is None: continue
                if isinstance(s, (int, float)): q.inputs[i].default_value = s
                else: L(s, q.inputs[i])
            return q.outputs[0]
        pos = mt("DIVIDE", dotn(tc.outputs["Object"], v), h); lay = mt("POWER", mt("PINGPONG", pos, .5), .5)
        ras = mt("POWER", mt("PINGPONG", mt("DIVIDE", dotn(tc.outputs["Object"], r45), .45), .5), .5)
        flat = mt("GREATER_THAN", mt("ABSOLUTE", dotn(tc.outputs["Normal"], v)), .93); ht = mt("ADD", mt("MULTIPLY", lay, mt("SUBTRACT", 1, flat)), mt("MULTIPLY", mt("MULTIPLY", ras, .4), flat))
        bp = _node(nt, "ShaderNodeBump"); bp.inputs["Strength"].default_value = .55; bp.inputs["Distance"].default_value = .075 * SC; L(ht, bp.inputs["Height"])
        if nrm: L(nrm, bp.inputs["Normal"])
        nrm = bp.outputs[0]
        wn = _node(nt, "ShaderNodeTexWhiteNoise", noise_dimensions="1D"); L(mt("FLOOR", pos), wn.inputs["W"]); k2 = mt("ADD", .94, mt("MULTIPLY", wn.outputs["Value"], .12))
        sc = _node(nt, "ShaderNodeVectorMath", op="SCALE"); sc.inputs[0].default_value = lin(d["col"]); L(k2, sc.inputs["Scale"]); L(sc.outputs[0], b.inputs["Base Color"])
    if nrm: L(nrm, b.inputs["Normal"])
    if nrm and d.get("coat"): L(nrm, b.inputs["Coat Normal"])
    _mats[ck] = m; return m


def load(name):
    if name in _mesh: return _mesh[name]
    p = name if name.startswith("/") else os.path.join(MESH, name + ".off")
    with open(p) as f:
        f.readline(); nv, nf, _ = map(int, f.readline().split()); a = f.read()
    ls = a.split("\n"); v = np.array(" ".join(ls[:nv]).split(), np.float32).reshape(-1, 3); fl = [l.split() for l in ls[nv:nv + nf]]
    idx = np.array([[int(q[1]), int(q[2]), int(q[3])] for q in fl], np.int32); col = [("%02x%02x%02x" % (int(q[4]), int(q[5]), int(q[6]))) if len(q) >= 7 else "808080" for q in fl]
    keys = sorted(set(col)); ki = {c: i for i, c in enumerate(keys)}; mi = np.array([ki[c] for c in col], np.int32)
    me = bpy.data.meshes.new(name); me.vertices.add(nv); me.vertices.foreach_set("co", v.ravel()); me.loops.add(3 * nf); me.loops.foreach_set("vertex_index", idx.ravel()); me.polygons.add(nf); me.polygons.foreach_set("loop_start", np.arange(0, 3 * nf, 3, dtype=np.int32))
    for _k in keys: me.materials.append(None)
    me.polygons.foreach_set("material_index", mi); me.update(calc_edges=True); me.validate(); me.polygons.foreach_set("use_smooth", np.ones(nf, bool)); me.set_sharp_from_angle(angle=math.radians(33)); _mesh[name] = (me, keys); return _mesh[name]


class Scene:
    def __init__(self, name, size=(1800, 1300), samples=56):
        self.name, self.size, self.samples = name, size, samples; self.objs = []; self.ground = None; self.sc = bpy.context.scene
        for o in list(bpy.data.objects): bpy.data.objects.remove(o)
        self.col = self.sc.collection

    def add(self, oid, mesh, M=None, mat=None, fdm=None, lines=True, **over):
        me, keys = load(mesh); ob = bpy.data.objects.new(oid, me); self.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ (M or Matrix())
        for i, k in enumerate(keys):
            s = ob.material_slots[i]; s.link = "OBJECT"; s.material = material(mat or k, fdm=fdm, **over)
        w = ob.modifiers.new("wn", "WEIGHTED_NORMAL"); w.keep_sharp = True; w.weight = 60; self.objs.append((oid, ob, lines)); return ob

    def tube(self, oid, pts, r, col="black", spline=True, lines=True, M=None, rough=.42, **over):
        """провод или кабель: сплайн через точки (мм)"""
        p = [Vector(q) for q in pts]
        if spline and len(p) > 2:
            q = [2 * p[0] - p[1]] + p + [2 * p[-1] - p[-2]]; c = []
            for i in range(1, len(q) - 2):
                n = max(5, min(48, int((q[i + 1] - q[i]).length / (r * .8)) + 3))
                kn = lambda a, b: max((a - b).length ** .5, 1e-3); t0 = 0; t1 = t0 + kn(q[i - 1], q[i]); t2 = t1 + kn(q[i], q[i + 1]); t3 = t2 + kn(q[i + 1], q[i + 2])
                for k in range(n):
                    u = t1 + (t2 - t1) * k / n; A1 = q[i - 1] * ((t1 - u) / (t1 - t0)) + q[i] * ((u - t0) / (t1 - t0)); A2 = q[i] * ((t2 - u) / (t2 - t1)) + q[i + 1] * ((u - t1) / (t2 - t1)); A3 = q[i + 1] * ((t3 - u) / (t3 - t2)) + q[i + 2] * ((u - t2) / (t3 - t2))
                    B1 = A1 * ((t2 - u) / (t2 - t0)) + A2 * ((u - t0) / (t2 - t0)); B2 = A2 * ((t3 - u) / (t3 - t1)) + A3 * ((u - t1) / (t3 - t1)); c.append(B1 * ((t2 - u) / (t2 - t1)) + B2 * ((u - t1) / (t2 - t1)))
            c.append(p[-1])
        else: c = p
        cu = bpy.data.curves.new(oid, "CURVE"); cu.dimensions = "3D"; cu.bevel_depth = r; cu.bevel_resolution = 4; cu.use_fill_caps = True; s = cu.splines.new("POLY"); s.points.add(len(c) - 1); s.points.foreach_set("co", np.array([(v.x, v.y, v.z, 1) for v in c], np.float32).ravel()); s.use_smooth = True
        hx = WIRE.get(col, col); mm = material(hx, r=rough, bev=0, **over) if col != "copper" else material("b87333"); cu.materials.append(mm); ob = bpy.data.objects.new(oid, cu); self.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ (M or Matrix()); self.objs.append((oid, ob, lines)); return ob

    def image_plane(self, oid, w, h, M, px, emit=3.4):
        """экран: картинка px (numpy h×w, 0…1) как светящиеся точки OLED"""
        H, Wd = px.shape; k = 8; big = np.zeros((H * k, Wd * k, 4), np.float32); cell = np.zeros((k, k), np.float32); cell[1:-1, 1:-1] = 1; g = np.kron(px, cell); tint = np.array([.80, .92, 1.0]); big[..., :3] = g[..., None] * tint; big[..., 3] = 1
        im = bpy.data.images.new(oid, Wd * k, H * k, alpha=False, float_buffer=True); im.pixels.foreach_set(big[::-1].ravel()); im.pack() if False else None
        me = bpy.data.meshes.new(oid); me.from_pydata([(-w / 2, -h / 2, 0), (w / 2, -h / 2, 0), (w / 2, h / 2, 0), (-w / 2, h / 2, 0)], [], [(0, 1, 2, 3)]); uv = me.uv_layers.new(); uv.data.foreach_set("uv", [0, 0, 1, 0, 1, 1, 0, 1])
        m = bpy.data.materials.new(oid); m.use_nodes = True; nt = m.node_tree; b = nt.nodes["Principled BSDF"]; b.inputs["Base Color"].default_value = (.004, .004, .006, 1); b.inputs["Roughness"].default_value = .06; t = nt.nodes.new("ShaderNodeTexImage"); t.image = im; t.interpolation = "Cubic"; nt.links.new(t.outputs[0], b.inputs["Emission Color"]); b.inputs["Emission Strength"].default_value = emit
        me.materials.append(m); ob = bpy.data.objects.new(oid, me); self.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ M; self.objs.append((oid, ob, False)); return ob

    def bed(self, x0, y0, x1, y1, z=0, col="#a9823c"):
        """стол принтера: стальной лист с порошковым PEI"""
        import bmesh
        me = bpy.data.meshes.new("bed"); bm = bmesh.new(); r = 5; pts = []
        for cx, cy, a0 in ((x1 - r, y1 - r, 0), (x0 + r, y1 - r, 90), (x0 + r, y0 + r, 180), (x1 - r, y0 + r, 270)):
            for k in range(9): a = math.radians(a0 + k * 11.25); pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
        top = [bm.verts.new((x, y, 0)) for x, y in pts]; bot = [bm.verts.new((x, y, -1.2)) for x, y in pts]; bm.faces.new(top); bm.faces.new(bot[::-1])
        for i in range(len(pts)): j = (i + 1) % len(pts); bm.faces.new((top[i], bot[i], bot[j], top[j]))
        bm.to_mesh(me); bm.free(); me.materials.append(material(col, r=.62, m=.25, bev=.2, n=(.55, 14))); ob = bpy.data.objects.new("bed", me); self.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ T(0, 0, z - .01); self.objs.append(("bed", ob, True)); return ob

    def floor(self, z): self.ground = z

    def camera(self, eye, target, fov=None, ortho=None, up=(0, 0, 1), dof=None):
        cd = bpy.data.cameras.new("cam"); ob = bpy.data.objects.new("cam", cd); self.col.objects.link(ob); f = (Vector(target) - Vector(eye)).normalized(); r = f.cross(Vector(up)).normalized(); u = r.cross(f)
        ob.matrix_world = Matrix(((r.x, u.x, -f.x, eye[0] * SC), (r.y, u.y, -f.y, eye[1] * SC), (r.z, u.z, -f.z, eye[2] * SC), (0, 0, 0, 1))); cd.sensor_fit = "VERTICAL"; cd.clip_start = .01; cd.clip_end = 500
        if ortho: cd.type = "ORTHO"; cd.ortho_scale = ortho * SC
        else: cd.angle_y = math.radians(fov)
        if dof: cd.dof.use_dof = True; cd.dof.focus_distance = dof[0] * SC; cd.dof.aperture_fstop = dof[1]
        self.sc.camera = ob; self.cam = dict(eye=eye, target=target, up=up, fov=fov, ortho=ortho); self.fwd = f; self.rt = r; self.upv = u; return self

    def look(self, target, az, el, dist, fov=18, ortho=None, **kw):
        """камера по азимуту (0 — спереди, со стороны −Y; + вправо) и высоте"""
        a, e = math.radians(az), math.radians(el); d = (math.sin(a) * math.cos(e), -math.cos(a) * math.cos(e), math.sin(e)); return self.camera(tuple(target[i] + d[i] * dist for i in range(3)), target, fov, ortho, up=(0, 0, 1) if abs(el) < 89 else (0, 1 if el > 0 else -1, 0), **kw)

    def points(self, skip=(), only=None):
        """все вершины сцены в мм (для подбора камеры); skip / only — начала имён"""
        dg = bpy.context.evaluated_depsgraph_get(); o = []
        for oid, ob, _l in self.objs:
            if any(oid.startswith(s) for s in skip) or (only and not any(oid.startswith(s) for s in only)): continue
            if ob.type == "CURVE": ev = ob.evaluated_get(dg); me = ev.to_mesh()
            else: me = ob.data
            c = np.empty(len(me.vertices) * 3, np.float32); me.vertices.foreach_get("co", c); c = c.reshape(-1, 3); M = np.array(ob.matrix_world, np.float64) / SC; o.append(c @ M[:3, :3].T + np.array(ob.matrix_world, np.float64)[:3, 3] / SC)
            if ob.type == "CURVE": ev.to_mesh_clear()
        return np.concatenate(o)

    def view(self, az, el, fov=16, ortho=False, floor=False, long=1800, margin=.03, skip=(), only=None, key=1.0, env=1.0, flip=False, fill=0.0, lim=(.42, 2.6), roll=None, size=None):
        """камера сама становится так, чтобы всё вошло в кадр; пропорции кадра — по предмету; long — длинная сторона, точек"""
        bpy.context.view_layer.update(); V = self.points(skip, only); lo, hi = V.min(0), V.max(0); ct = (lo + hi) / 2; a, e = math.radians(az), math.radians(el); f = -np.array([math.sin(a) * math.cos(e), -math.cos(a) * math.cos(e), math.sin(e)])
        up = np.array(roll if roll else (0, 0, 1) if abs(el) < 89 else (0, 1 if el > 0 else -1, 0), float); r = np.cross(f, up); r /= np.linalg.norm(r); u = np.cross(r, f); W = V - ct; x, y, z = W @ r, W @ u, W @ f; diag = float(np.linalg.norm(hi - lo))
        if ortho:
            cx, cy = (x.max() + x.min()) / 2, (y.max() + y.min()) / 2; w_, h_ = x.max() - x.min(), y.max() - y.min(); asp = min(max(w_ / h_, lim[0]), lim[1]); H = max(h_, w_ / asp) / (1 - 2 * margin); D = diag * 3; c = ct + r * cx + u * cy
        else:
            ty = math.tan(math.radians(fov / 2)) * (1 - 2 * margin); C, Dd = (y - ty * z).max(), (-y - ty * z).max(); zy = -(C + Dd) / (2 * ty)
            def fx(tx): A, Bb = (x - tx * z).max(), (-x - tx * z).max(); return -(A + Bb) / (2 * tx), (A - Bb) / 2
            l_, h2 = ty * lim[0], ty * lim[1]
            for _ in range(40):
                m_ = (l_ + h2) / 2
                if fx(m_)[0] < zy: l_ = m_
                else: h2 = m_
            asp = l_ / ty; zc, cx = fx(l_); zc = min(zc, zy); cy = (C - Dd) / 2; D = -zc; c = ct + r * cx + u * cy; H = None
        if long: self.size = (long, int(round(long / asp / 2)) * 2) if asp >= 1 else (int(round(long * asp / 2)) * 2, long)
        eye = c - f * D; tgt = c + f * (0 if ortho else 0); self.camera(tuple(float(q) for q in eye), tuple(float(q) for q in tgt), fov, float(H) if ortho else None, up=tuple(up))
        self.cam["target"] = tuple(float(q) for q in c)
        if floor is not False: self.floor(float(lo[2]) - .02 if floor is True else floor)
        self.studio(size or diag * .72, key, env, flip, fill); self.cam["target"] = tuple(float(q) for q in c); return self

    def studio(self, size=120, key=1.0, env=1.0, flip=False, fill=0.0):
        """студия: облачный HDRI Blender + три софтбокса, размер света — от размера предмета"""
        w = self.sc.world or bpy.data.worlds.new("w"); self.sc.world = w; w.use_nodes = True; nt = w.node_tree; nt.nodes.clear(); o = nt.nodes.new("ShaderNodeOutputWorld"); bg = nt.nodes.new("ShaderNodeBackground"); tx = nt.nodes.new("ShaderNodeTexEnvironment"); mp = nt.nodes.new("ShaderNodeMapping"); tc = nt.nodes.new("ShaderNodeTexCoord")
        pth = os.path.join(bpy.utils.resource_path("LOCAL"), "datafiles", "studiolights", "world", "interior.exr"); tx.image = bpy.data.images.load(pth, check_existing=True); hs = nt.nodes.new("ShaderNodeHueSaturation"); hs.inputs["Saturation"].default_value = 0; nt.links.new(tc.outputs["Generated"], mp.inputs[0]); mp.inputs["Rotation"].default_value[2] = math.atan2(self.fwd.y, self.fwd.x) + 1.9; nt.links.new(mp.outputs[0], tx.inputs[0]); nt.links.new(tx.outputs[0], hs.inputs["Color"])
        mixn = nt.nodes.new("ShaderNodeMix"); mixn.data_type = "RGBA"; mixn.inputs[0].default_value = .55; mixn.inputs[7].default_value = (.88, .88, .88, 1); nt.links.new(hs.outputs[0], mixn.inputs[6]); nt.links.new(mixn.outputs[2], bg.inputs[0]); bg.inputs[1].default_value = .70 * env; nt.links.new(bg.outputs[0], o.inputs[0])
        t = Vector(self.cam["target"]); f = Vector((self.fwd.x, self.fwd.y, 0)); f = f.normalized() if f.length > .05 else Vector((self.upv.x, self.upv.y, 0)).normalized(); r = f.cross(Vector((0, 0, 1))); s = -1 if flip else 1
        def soft(pos, w_, h_, power, look=None):
            ld = bpy.data.lights.new("soft", "AREA"); ld.shape = "RECTANGLE"; ld.size = w_ * size * SC; ld.size_y = h_ * size * SC; ld.energy = power * (size * SC) ** 2; ob = bpy.data.objects.new("soft", ld); self.col.objects.link(ob); p = t + (f * pos[0] + r * pos[1] * s + Vector((0, 0, 1)) * pos[2]) * size; d = (t - p).normalized(); q = d.to_track_quat("-Z", "Y"); ob.matrix_world = Matrix.Translation(p * SC) @ q.to_matrix().to_4x4(); ob.visible_camera = False
            if getattr(self, "noglare", False) and pos[0] > 1: ob.visible_glossy = False     # задняя лампа не отражается в платах
        z = -1 if flip == "below" else 1
        top = self.fwd.z < -.97 and z > 0                                    # вид отвесно сверху: верхний софтбокс убран с оси — иначе он отражается в платах и металле
        if top: soft((1.9, .9, 2.1), 2.2, 1.5, 62 * key); soft((-1.9, -.9, 2.1), 2.2, 1.5, 46 * key)
        else: soft((0, .1, 2.7 * z), 2.6, 2.6, 88 * key)
        soft((-1.7, -1.8, 1.7 * z), 1.9, 1.7, 62 * key); soft((1.4, 2.2, 1.5 * z), 1.6, 2.0, 46 * key); soft((2.2, -1.2, 1.4 * z), 2.2, 1.6, 44 * key); soft((-2.6, 1.2, .9 * z), 1.6, 1.4, 20 * key)
        if fill:                                                                # заполняющий свет от камеры — для разрезов и глубоких полостей
            ld = bpy.data.lights.new("fill", "AREA"); ld.shape = "DISK"; ld.size = 1.5 * size * SC; ld.energy = 60 * fill * (size * SC) ** 2; ob = bpy.data.objects.new("fill", ld); self.col.objects.link(ob); p = t - self.fwd * (2.4 * size); ob.matrix_world = Matrix.Translation(p * SC) @ self.fwd.to_track_quat("-Z", "Y").to_matrix().to_4x4()
        return self

    def render(self, threads=16, lines=.55, lw=1.15, crease=30, quick=False, exposure=0.0, keep_alpha=False, bg="#ffffff"):
        sc = self.sc; t0 = time.time(); w, h = self.size; k = .4 if quick else 1; w, h = int(w * k), int(h * k)
        if self.ground is not None:
            me = bpy.data.meshes.new("floor"); g = 60; me.from_pydata([(-g, -g, 0), (g, -g, 0), (g, g, 0), (-g, g, 0)], [], [(0, 1, 2, 3)]); ob = bpy.data.objects.new("floor", me); self.col.objects.link(ob); ob.location.z = self.ground * SC; me.materials.append(material("f4f4f4", r=.7, bev=0)); ob.is_shadow_catcher = True
        sc.render.engine = "CYCLES"; c = sc.cycles; c.device = "CPU"; c.samples = 24 if quick else min(self.samples, 44); c.use_adaptive_sampling = True; c.adaptive_threshold = .06 if quick else .03; c.adaptive_min_samples = 12; c.use_light_tree = False; c.use_denoising = True; c.denoiser = "OPENIMAGEDENOISE"; c.denoising_input_passes = "RGB_ALBEDO_NORMAL"; c.denoising_prefilter = "ACCURATE"; c.max_bounces = 6; c.diffuse_bounces = 3; c.glossy_bounces = 4; c.transparent_max_bounces = 24; c.sample_clamp_indirect = 6; c.caustics_reflective = False; c.caustics_refractive = False
        r = sc.render; r.threads_mode = "FIXED"; r.threads = threads; r.resolution_x, r.resolution_y, r.resolution_percentage = w, h, 100; r.film_transparent = True; r.use_persistent_data = False; r.image_settings.file_format = "PNG"; r.image_settings.color_mode = "RGBA"; r.image_settings.color_depth = "16"; r.image_settings.compression = 15
        sc.display_settings.display_device = "sRGB"; sc.view_settings.view_transform = "Khronos PBR Neutral"; sc.view_settings.exposure = exposure; sc.view_settings.look = "None"
        os.makedirs(OUT, exist_ok=True); raw = os.path.join(OUT, self.name + ".raw.png"); r.filepath = raw; ln = self._lines(w, h, threads, lw * (k if quick else 1), crease); bpy.ops.render.render(write_still=True); compose(raw, ln, os.path.join(OUT, self.name + ".png"), lines, bg, keep_alpha); print("СНИМОК %s %dx%d %.0f с" % (self.name, w, h, time.time() - t0), flush=True)

    def _lines(self, w, h, threads, lw, crease):
        """контуры и точки для номеров: та же геометрия и камера — в fzrt"""
        dg = bpy.context.evaluated_depsgraph_get(); p = os.path.join(OUT, self.name + ".fzb"); f = open(p, "wb"); f.write(b"FZB1"); f.write(np.array([len(self.objs)], np.int32).tobytes())
        for oid, ob, li in self.objs:
            ev = ob.evaluated_get(dg); me = ev.to_mesh(); me.calc_loop_triangles(); n = len(me.loop_triangles); co = np.empty(len(me.vertices) * 3, np.float32); me.vertices.foreach_get("co", co); co = co.reshape(-1, 3); tv = np.empty(n * 3, np.int32); me.loop_triangles.foreach_get("vertices", tv); tl = np.empty(n * 3, np.int32); me.loop_triangles.foreach_get("loops", tl); cn = np.empty(len(me.loops) * 3, np.float32); me.corner_normals.foreach_get("vector", cn); cn = cn.reshape(-1, 3)
            M = np.array(ob.matrix_world, np.float64) / SC; A = M[:3, :3]; tr = np.array(ob.matrix_world, np.float64)[:3, 3] / SC; V = (co[tv] @ A.T + tr).astype(np.float32); Nn = cn[tl] @ np.linalg.inv(A); Nn = (Nn / np.maximum(np.linalg.norm(Nn, axis=1, keepdims=True), 1e-9)).astype(np.float32); det = np.linalg.det(A)
            V = V.reshape(-1, 3, 3); Nn = Nn.reshape(-1, 3, 3)
            if det < 0: V = V[:, ::-1].copy(); Nn = Nn[:, ::-1].copy()
            nm = oid.encode(); f.write(np.array([len(nm), 1 if li else 0, n], np.int32).tobytes()); f.write(nm); f.write(np.concatenate([V.reshape(-1, 9), Nn.reshape(-1, 9)], 1).astype(np.float32).tobytes()); ev.to_mesh_clear()
        f.close(); c = self.cam; v = lambda q: "%.6g %.6g %.6g" % tuple(q); out = os.path.join(OUT, self.name + ".lines.png"); s = os.path.join(OUT, self.name + ".txt")
        open(s, "w").write("size %d %d\nthreads %d\npure\nlines 1 %.2f %.0f\ncamera %s %s %s %s %g\nraw %s\nout %s\n" % (w, h, threads, lw, crease, "ortho" if c["ortho"] else "persp", v(c["eye"]), v(c["target"]), v(c["up"]), c["ortho"] or c["fov"], p, out)); subprocess.run([FZRT, s], check=True); os.replace(out[:-4] + ".json", os.path.join(OUT, self.name + ".json")); return out


def compose(raw, lines, out, k, bg, keep_alpha=False):
    import OpenImageIO as o
    cfg = o.ImageSpec(); cfg["oiio:UnassociatedAlpha"] = 1; i = o.ImageInput.open(raw, cfg); a = i.read_image(o.FLOAT); i.close(); s2l = lambda c: np.where(c <= .04045, c / 12.92, ((c + .055) / 1.055) ** 2.4); l2s = lambda c: np.where(c <= .0031308, c * 12.92, 1.055 * np.maximum(c, 1e-9) ** (1 / 2.4) - .055)
    al = a[..., 3:4]; L = s2l(a[..., :3]); B = np.array(lin(bg), np.float32); C = L * al + (1 - al) * B; j = o.ImageInput.open(lines); q = j.read_image(o.FLOAT); j.close(); ln = 1 - q[..., :1]
    if k > 0: C = C * (1 - k * ln) + np.array([.010, .011, .013]) * k * ln
    R = np.clip(l2s(np.clip(C, 0, 1)), 0, 1).astype(np.float32); sp = o.ImageSpec(R.shape[1], R.shape[0], 3, o.UINT8); w = o.ImageOutput.create(out); w.open(out, sp); w.write_image(R); w.close()
