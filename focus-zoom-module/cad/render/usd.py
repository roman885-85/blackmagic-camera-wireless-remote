# -*- coding: utf-8 -*-
# FZ-1 · об'ємна модель для перегляду (USDZ: Mac — пробіл у Finder, iPhone — «Файли»). Blender -b --factory-startup --python usd.py -- <тека> сцена=ім'я_файлу …
# Точні сітки завеликі: спершу полегшити — real/lite.cpp, потім MESH="<легкі>:$PWD/mesh". Матеріали — ті, що розуміє будь-який переглядач: колір, метал, шорсткість, лак, малюнок плати.
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); sys.dont_write_bytecode = True
A = sys.argv[sys.argv.index("--") + 1:]; sys.argv = ["x", "--"]
import bpy, time, tempfile, numpy as np, fzlib as F
_m = {}; TMP = tempfile.mkdtemp(prefix="fz1-usd-"); EPS = 1e-4
def base(name): mt = bpy.data.materials.new(name); mt.use_nodes = True; return mt, mt.node_tree, mt.node_tree.nodes["Principled BSDF"]
def simple(k, r=None, m=None, col=None, **o):
    """замість складних матеріалів — колір, метал, шорсткість, лак, прозорість, світіння"""
    h = str(k).lstrip("#").lower(); q = dict(F.PBR.get(h, dict(col="#" + h))); q.update({a: b for a, b in o.items() if a in ("coat", "alpha", "emit")}); g = q.get("glass"); c = col or (g[2] if g else q.get("col", "#808080"))
    key = (h if q.get("maps") else c, m, r, bool(g), str(q.get("coat")), q.get("alpha"), str(q.get("emit")))
    if key in _m: return _m[key]
    mt, nt, b = base("m%03d" % len(_m)); b.inputs["Base Color"].default_value = (*F.lin(c), 1); b.inputs["Metallic"].default_value = float(m if m is not None else q.get("m", 0)); b.inputs["Roughness"].default_value = float(r if r is not None else q.get("r", .5))
    if q.get("coat"): b.inputs["Coat Weight"].default_value, b.inputs["Coat Roughness"].default_value = q["coat"]
    if g: b.inputs["Base Color"].default_value = (.02, .02, .03, 1); b.inputs["Alpha"].default_value = .22; b.inputs["Roughness"].default_value = .03
    elif q.get("alpha", 1) < 1: b.inputs["Alpha"].default_value = max(.3, q["alpha"])
    if q.get("emit"): b.inputs["Emission Color"].default_value = (*F.lin(q["emit"][0]), 1); b.inputs["Emission Strength"].default_value = q["emit"][1]
    if q.get("maps"): mt["maps"] = h
    _m[key] = mt; return mt
def shrink(name, dim, px):
    """малюнок плати — зменшений, з тією ж поправкою яскравості, що й на знімках"""
    im = F.picture(name); w, h = im.size; k = min(1, px / max(w, h)); a = np.empty(w * h * 4, np.float32); im.pixels.foreach_get(a); a = a.reshape(h, w, 4)
    if dim != 1: L = a[..., :3]; L = np.where(L <= .04045, L / 12.92, ((L + .055) / 1.055) ** 2.4) * dim; a[..., :3] = np.where(L <= .0031308, L * 12.92, 1.055 * L ** (1 / 2.4) - .055)
    n = bpy.data.images.new("s_" + name, w, h, alpha=False); n.pixels.foreach_set(a.ravel()); n.update()
    if k < 1: n.scale(int(w * k), int(h * k))
    p = os.path.join(TMP, name.replace(".", "-", 1)); sc = bpy.context.scene.render.image_settings; n.filepath_raw = p; n.file_format = "PNG"; n.save(); bpy.data.images.remove(n); return p
_b = {}
def board(h):
    """три матеріали плати: верх, низ, торець"""
    if h in _b: return _b[h]
    q = F.PBR[h]; up, dn, box, core = q["maps"]; r = []
    for n in (up, dn):
        mt, nt, b = base("b_" + n); t = nt.nodes.new("ShaderNodeTexImage"); t.image = bpy.data.images.load(shrink(n + ".col.png", q.get("dim", 1), 1400)); nt.links.new(t.outputs[0], b.inputs["Base Color"]); s = nt.nodes.new("ShaderNodeTexImage"); s.image = bpy.data.images.load(shrink(n + ".met.png", 1, 900)); s.image.colorspace_settings.name = "Non-Color"
        nt.links.new(s.outputs[0], b.inputs["Metallic"]); b.inputs["Roughness"].default_value = .32; b.inputs["Coat Weight"].default_value, b.inputs["Coat Roughness"].default_value = q.get("coat", (.5, .16)); r.append(mt)
    mt, nt, b = base("b_core_" + h); b.inputs["Base Color"].default_value = (*F.lin(core), 1); b.inputs["Roughness"].default_value = .6; _b[h] = (*r, mt, box); return _b[h]
_w = {}
def weld(me):
    """нормалі по кутах → по вершинах (вершина на ребрі роздвоюється): файл утричі менший; для плати — ще й розгортка за x, y"""
    if me.name in _w: return _w[me.name]
    nt = len(me.polygons)
    if not nt: _w[me.name] = me; return me
    at = me.attributes.get("custom_normal"); nv = len(me.vertices); v = np.empty(nv * 3, np.float32); me.vertices.foreach_get("co", v); v = v.reshape(-1, 3); idx = np.empty(len(me.loops), np.int32); me.loops.foreach_get("vertex_index", idx); n = np.empty(len(me.loops) * 3, np.float32)
    if at: at.data.foreach_get("vector", n)
    else: me.corner_normals.foreach_get("vector", n)
    n = n.reshape(-1, 3); uv = None
    if me.uv_layers: uv = np.empty(len(me.loops) * 2, np.float32); me.uv_layers[0].data.foreach_get("uv", uv); uv = uv.reshape(-1, 2)
    # спільна вершина: кути з близькими нормалями (≤ 12°) — одна нова вершина
    o = np.argsort(idx, kind="stable"); g = idx[o]; first = np.concatenate([[True], g[1:] != g[:-1]]); lab = np.zeros(len(o), np.int64); ref = n[o][np.flatnonzero(first)][np.cumsum(first) - 1]; far = (n[o] * ref).sum(1) < .978; key = np.where(far, 1 + np.round((n[o] + 1) * 9).astype(np.int64) @ np.array([1, 32, 1024]), 0)
    if uv is not None: key = key * 1000003 + np.round(uv[o] * 20000).astype(np.int64) @ np.array([1, 40009])
    pr = np.stack([g.astype(np.int64), key], 1); u, inv = np.unique(pr, axis=0, return_inverse=True); inv = inv.ravel(); new = np.empty(len(o), np.int32); new[o] = inv; N = np.zeros((len(u), 3), np.float64); np.add.at(N, inv, n[o]); N /= np.maximum(np.linalg.norm(N, axis=1, keepdims=True), 1e-9)
    ls = np.empty(nt, np.int32); me.polygons.foreach_get("loop_start", ls); mi = np.empty(nt, np.int32); me.polygons.foreach_get("material_index", mi); q = bpy.data.meshes.new("w_" + me.name); q.vertices.add(len(u)); q.vertices.foreach_set("co", v[u[:, 0]].ravel()); q.loops.add(len(new)); q.loops.foreach_set("vertex_index", new); q.polygons.add(nt); q.polygons.foreach_set("loop_start", ls); q.update(calc_edges=True)
    if uv is not None: q.uv_layers.new(name="uv").data.foreach_set("uv", uv.ravel())
    q.attributes.new("custom_normal", "FLOAT_VECTOR", "POINT").data.foreach_set("vector", N.astype(np.float32).ravel())
    for _s in me.materials: q.materials.append(None)
    q.polygons.foreach_set("material_index", mi); _w[me.name] = q; return q
def wire(ob, oid):
    """провід чи кабель — крива, а Quick Look кривих не показує: проріджуємо точки (поворот ≤ 7°, крок ≤ 12 r) і робимо звичайну сітку"""
    cu = ob.data; sp = cu.splines[0]; n = len(sp.points); c = np.empty(n * 4, np.float32); sp.points.foreach_get("co", c); c = c.reshape(-1, 4)[:, :3]; r = cu.bevel_depth; keep = [0]
    for i in range(1, n - 1):
        a, b = c[i] - c[keep[-1]], c[i + 1] - c[i]; la, lb = np.linalg.norm(a), np.linalg.norm(b)
        if la > 12 * r or (la > 1e-6 and lb > 1e-6 and a @ b < .9925 * la * lb): keep.append(i)
    c = c[keep + ([n - 1] if n > 1 else [])]; cu.splines.clear(); q = cu.splines.new("POLY"); q.points.add(len(c) - 1); q.points.foreach_set("co", np.c_[c, np.ones(len(c))].astype(np.float32).ravel()); q.use_smooth = True; cu.bevel_resolution = 3 if r > .6 else 2
    me = bpy.data.meshes.new_from_object(ob); o = bpy.data.objects.new(oid, me); o.matrix_world = ob.matrix_world.copy(); ob.users_collection[0].objects.link(o)
    for sl, m in zip(o.material_slots, [x.material for x in ob.material_slots]): sl.link = "OBJECT"; sl.material = m
    bpy.data.objects.remove(ob); return o
F.material = simple
import importlib.util as _iu                     # SCENES=<шлях> — сцени з іншого файлу (корпус моста: ../../../bridge-case/render/scenes.py)
_sp = _iu.spec_from_file_location("usd_scenes", os.environ.get("SCENES") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "scenes.py")); Z = _iu.module_from_spec(_sp); _sp.loader.exec_module(Z); SCN = Z.SCN if hasattr(Z, "SCN") else Z.LIST
for a in A[1:]:
    n, out = a.split("="); t = time.time(); f, smp, kw = SCN[n]; _m.clear(); _b.clear(); S = F.Scene(n); S.view = lambda *a, **k: S; f(S); tri = 0
    for oid, ob, _l in S.objs:
        if ob.type == "CURVE": ob = wire(ob, oid)
        ob.name = oid
        if ob.type != "MESH": continue
        for md in list(ob.modifiers): ob.modifiers.remove(md)
        mats = [sl.material for sl in ob.material_slots]; me = weld(ob.data); mp = mats[0].get("maps") if mats and mats[0] else None
        if mp:
            top, bot, core, (x0, y0, w, h) = board(mp); me = me.copy(); c = np.empty(len(me.vertices) * 3, np.float32); me.vertices.foreach_get("co", c); c = c.reshape(-1, 3); ix = np.empty(len(me.loops), np.int32); me.loops.foreach_get("vertex_index", ix); me.uv_layers.new(name="uv").data.foreach_set("uv", ((c[ix, :2] - (x0, y0)) / (w, h)).astype(np.float32).ravel()); z = np.empty(len(me.polygons) * 3, np.float32); me.polygons.foreach_get("normal", z); z = z.reshape(-1, 3)[:, 2]
            mats = [top, bot, core]
            while len(me.materials) < 3: me.materials.append(None)
            me.polygons.foreach_set("material_index", np.where(z > .6, 0, np.where(z < -.6, 1, 2)).astype(np.int32))
        ob.data = me; tri += len(me.polygons)
        for sl, mt in zip(ob.material_slots, mats): sl.link = "OBJECT"; sl.material = mt
    p = os.path.join(os.path.abspath(A[0]), out + ".usdz"); os.makedirs(os.path.dirname(p), exist_ok=True)
    bpy.ops.wm.usd_export(filepath=p, selected_objects_only=False, export_animation=False, export_materials=True, generate_preview_surface=True, export_textures_mode="NEW", export_lights=False, export_cameras=False, export_hair=False, evaluation_mode="RENDER", convert_orientation=True, export_global_forward_selection="NEGATIVE_Z", export_global_up_selection="Y", convert_world_material=False)
    print("USDZ", out, "%.1f МБ" % (os.path.getsize(p) / 1e6), "%d частин" % len(S.objs), "%.0f тис. трикутників" % (tri / 1e3), "%.0f с" % (time.time() - t))
for x in os.listdir(TMP): os.remove(os.path.join(TMP, x))
os.rmdir(TMP)
