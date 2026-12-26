# -*- coding: utf-8 -*-
# FZ-1 · трёхмерная сборка для просмотра (USDZ: открывается пробелом в Finder, на iPhone — в «Файлах»). Blender -b --factory-startup --python usd.py -- <папка> сцена=имя_файла …
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); sys.dont_write_bytecode = True
A = sys.argv[sys.argv.index("--") + 1:]; sys.argv = ["x", "--"]
import bpy, time, fzlib as F
_m = {}
def simple(k, r=None, m=None, col=None, **_o):
    """вместо сложных материалов — цвет, металл, шероховатость: их понимает любой просмотрщик"""
    h = str(k).lstrip("#"); q = F.PBR.get(h, dict(col="#" + h)); c = q.get("col", "#" + h); g = q.get("glass"); key = (c, m, r, bool(g))
    if key in _m: return _m[key]
    mt = bpy.data.materials.new("m%03d" % len(_m)); mt.use_nodes = True; b = mt.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*F.lin(c), 1); b.inputs["Metallic"].default_value = float(m if m is not None else q.get("m", 0)); b.inputs["Roughness"].default_value = float(r if r is not None else q.get("r", .5))
    if g: b.inputs["Alpha"].default_value = .25; b.inputs["Roughness"].default_value = .05
    _m[key] = mt; return mt
F.material = simple
import scenes as Z
for a in A[1:]:
    n, out = a.split("="); t = time.time(); f, smp, kw = Z.SCN[n]; _m.clear(); S = F.Scene(n); S.view = lambda *a, **k: S; f(S)
    for oid, ob, _l in S.objs: ob.name = oid
    p = os.path.join(os.path.abspath(A[0]), out + ".usdz")
    bpy.ops.wm.usd_export(filepath=p, selected_objects_only=False, export_animation=False, export_materials=True, generate_preview_surface=True, export_textures_mode="NEW", export_lights=False, export_cameras=False, export_hair=False, evaluation_mode="RENDER", convert_orientation=True, export_global_forward_selection="NEGATIVE_Z", export_global_up_selection="Y", convert_world_material=False)
    print("USDZ", out, "%.1f МБ" % (os.path.getsize(p) / 1e6), "%d деталей" % len(S.objs), "%.0f с" % (time.time() - t))
