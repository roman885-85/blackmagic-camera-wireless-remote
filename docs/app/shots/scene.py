# Нейтральний «кадр камери» для знімків програми: сцена, кафедра з мікрофонами, екран. Без людей і справжніх приміщень.
import bpy, math, sys, random
from mathutils import Vector
out = sys.argv[sys.argv.index("--") + 1]; random.seed(4)
bpy.ops.wm.read_factory_settings(use_empty=True); sc = bpy.context.scene
def mat(name, col, rough=0.5, metal=0.0, emit=0.0):
    m = bpy.data.materials.new(name); m.use_nodes = True; b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*col, 1); b.inputs["Roughness"].default_value = rough; b.inputs["Metallic"].default_value = metal
    if emit: b.inputs["Emission Color"].default_value = (*col, 1); b.inputs["Emission Strength"].default_value = emit
    return m
def box(name, size, at, m, rot=(0, 0, 0), bev=0.0):
    bpy.ops.mesh.primitive_cube_add(size=1, location=at, rotation=rot); o = bpy.context.object; o.name = name; o.scale = size; bpy.ops.object.transform_apply(location=False, rotation=False, scale=True); o.data.materials.append(m)
    if bev: d = o.modifiers.new("b", "BEVEL"); d.width = bev; d.segments = 3
    return o
def tube(pts, r, m):
    c = bpy.data.curves.new("t", "CURVE"); c.dimensions = "3D"; c.bevel_depth = r; c.bevel_resolution = 6; s = c.splines.new("BEZIER"); s.bezier_points.add(len(pts) - 1)
    for p, q in zip(s.bezier_points, pts): p.co = q; p.handle_left_type = p.handle_right_type = "AUTO"
    o = bpy.data.objects.new("t", c); sc.collection.objects.link(o); c.materials.append(m); return o
def wood(name, a, b, scale=1.0, rough=0.35):
    m = mat(name, a, rough); n = m.node_tree; w = n.nodes.new("ShaderNodeTexNoise"); w.inputs["Scale"].default_value = 3.0 * scale; w.inputs["Detail"].default_value = 8
    t = n.nodes.new("ShaderNodeTexCoord"); mp = n.nodes.new("ShaderNodeMapping"); mp.inputs["Scale"].default_value = (14, 14, 0.9); r = n.nodes.new("ShaderNodeValToRGB"); r.color_ramp.elements[0].color = (*a, 1); r.color_ramp.elements[1].color = (*b, 1); r.color_ramp.elements[0].position = 0.3; r.color_ramp.elements[1].position = 0.7
    n.links.new(t.outputs["Object"], mp.inputs[0]); n.links.new(mp.outputs[0], w.inputs["Vector"]); n.links.new(w.outputs["Fac"], r.inputs[0]); n.links.new(r.outputs[0], n.nodes["Principled BSDF"].inputs["Base Color"]); return m
oak, walnut = wood("oak", (0.32, 0.17, 0.075), (0.46, 0.27, 0.13)), wood("walnut", (0.055, 0.028, 0.014), (0.115, 0.06, 0.03))
black, steel, wall = mat("black", (0.012, 0.012, 0.014), 0.4), mat("steel", (0.6, 0.6, 0.62), 0.25, 1), mat("wall", (0.035, 0.04, 0.052), 0.8)
warm, leaf, pot = mat("warm", (1.0, 0.62, 0.28), 0.5, 0, 9), mat("leaf", (0.03, 0.12, 0.035), 0.45), mat("pot", (0.55, 0.53, 0.5), 0.7)
box("floor", (16, 12, 0.1), (0, 1, -0.05), walnut); box("wall", (16, 0.2, 7), (0, 4.6, 3.5), wall); box("step", (9, 3.4, 0.16), (0, 3.0, 0.08), walnut, bev=0.01)
# екран: спокійний абстрактний малюнок
scr = box("screen", (4.6, 0.08, 2.5), (-0.9, 4.42, 2.35), black); m = bpy.data.materials.new("led"); m.use_nodes = True; n = m.node_tree; n.nodes.clear()
tc, mp, w, r, e, o = (n.nodes.new(x) for x in ("ShaderNodeTexCoord", "ShaderNodeMapping", "ShaderNodeTexWave", "ShaderNodeValToRGB", "ShaderNodeEmission", "ShaderNodeOutputMaterial"))
mp.inputs["Rotation"].default_value = (0, math.radians(58), 0); mp.inputs["Scale"].default_value = (0.42, 1, 0.42); w.inputs["Scale"].default_value = 0.55; w.inputs["Distortion"].default_value = 5.5; w.inputs["Detail"].default_value = 0.6; w.inputs["Detail Scale"].default_value = 0.8
cr = r.color_ramp; cr.elements[0].color = (0.004, 0.018, 0.075, 1); cr.elements[1].color = (0.05, 0.42, 0.62, 1); q = cr.elements.new(0.55); q.color = (0.012, 0.085, 0.27, 1); q = cr.elements.new(0.86); q.color = (0.10, 0.16, 0.50, 1); e.inputs["Strength"].default_value = 1.5
for a, b in ((tc.outputs["Object"], mp.inputs[0]), (mp.outputs[0], w.inputs["Vector"]), (w.outputs["Fac"], r.inputs[0]), (r.outputs[0], e.inputs["Color"]), (e.outputs[0], o.inputs["Surface"])): n.links.new(a, b)
scr.data.materials[0] = m; box("frame", (4.72, 0.06, 2.62), (-0.9, 4.47, 2.35), black)
for i in range(13):                                                              # рейки праворуч і ліворуч від екрана, між ними — тепле світло
    for x in (1.75 + i * 0.17, -3.55 - i * 0.17): box("slat", (0.075, 0.09, 3.6), (x, 4.43, 1.95), oak, bev=0.004)
for x in (2.8, -4.6): box("glow", (2.3, 0.02, 0.05), (x, 4.46, 3.82), warm); box("glow2", (2.3, 0.02, 0.03), (x, 4.46, 0.17), warm)
# кафедра
L = Vector((0.62, 1.75, 0.16))
box("l-base", (0.62, 0.46, 0.05), L + Vector((0, 0, 0.025)), black, bev=0.008); box("l-body", (0.46, 0.26, 0.98), L + Vector((0, 0.03, 0.54)), oak, bev=0.012); box("l-front", (0.30, 0.02, 0.86), L + Vector((0, -0.105, 0.55)), walnut, bev=0.004)
box("l-line", (0.012, 0.006, 0.80), L + Vector((-0.175, -0.103, 0.55)), warm); box("l-line2", (0.012, 0.006, 0.80), L + Vector((0.175, -0.103, 0.55)), warm)
box("l-top", (0.70, 0.50, 0.035), L + Vector((0, 0.02, 1.075)), oak, rot=(math.radians(-13), 0, 0), bev=0.01)
for s in (-1, 1):
    a = L + Vector((0.13 * s, 0.17, 1.12)); b = a + Vector((0.01 * s, 0.03, 0.17)); c = a + Vector((-0.035 * s, 0.10, 0.33)); tube([a, b, c], 0.0038, black)
    bpy.ops.mesh.primitive_cylinder_add(radius=0.018, depth=0.012, location=a + Vector((0, 0, -0.004))); bpy.context.object.data.materials.append(black)
    d = (c - b).normalized(); bpy.ops.mesh.primitive_uv_sphere_add(radius=1, segments=48, ring_count=24, location=c + d * 0.018); g = bpy.context.object; g.scale = (0.0125, 0.0125, 0.024); g.rotation_euler = d.to_track_quat("Z", "Y").to_euler(); g.data.materials.append(black); bpy.ops.object.shade_smooth()
box("paper", (0.21, 0.297, 0.003), L + Vector((0, 0.0, 1.10)), mat("paper", (0.85, 0.84, 0.8), 0.7), rot=(math.radians(-13), 0, math.radians(3)))
# рослини
for px, py, h in ((-2.75, 3.3, 1.25), (2.72, 3.45, 1.4), (3.25, 3.0, 1.0)):
    bpy.ops.mesh.primitive_cone_add(vertices=64, radius1=0.15, radius2=0.2, depth=0.36, location=(px, py, 0.34)); bpy.context.object.data.materials.append(pot); bpy.ops.object.shade_smooth()
    for k in range(26):
        t, hh, lean = random.uniform(0, 2 * math.pi), h * random.uniform(0.55, 1), random.uniform(0.10, 0.42); v, f = [], []
        for j in range(9):
            u = j / 8; wd = 0.045 * math.sin(math.pi * min(1, 0.18 + 0.82 * u)) ** 0.8 * (1.02 - u); rr = 0.05 + lean * u ** 1.8; z = 0.5 + hh * u - 0.18 * lean * u * u
            cx, cy = px + rr * math.cos(t), py + rr * math.sin(t); v += [(cx - wd * math.sin(t), cy + wd * math.cos(t), z), (cx + wd * math.sin(t), cy - wd * math.cos(t), z)]
            if j: f.append((2 * j - 2, 2 * j - 1, 2 * j + 1, 2 * j))
        me = bpy.data.meshes.new("leaf"); me.from_pydata(v, [], f); me.materials.append(leaf); ob = bpy.data.objects.new("leaf", me); sc.collection.objects.link(ob)
        for p in me.polygons: p.use_smooth = True
# світло
def spot(at, to, power, col, size=38, blend=0.6, r=0.12):
    d = bpy.data.lights.new("s", "SPOT"); d.energy = power; d.color = col; d.spot_size = math.radians(size); d.spot_blend = blend; d.shadow_soft_size = r; o = bpy.data.objects.new("s", d); o.location = at; o.rotation_euler = (Vector(to) - Vector(at)).to_track_quat("-Z", "Y").to_euler(); sc.collection.objects.link(o)
spot((-2.2, -2.6, 4.6), L + Vector((0, 0, 0.9)), 620, (1, 0.86, 0.70)); spot((3.6, -1.6, 4.4), L + Vector((0, 0, 0.9)), 330, (1, 0.90, 0.78)); spot((1.9, 4.2, 4.7), L + Vector((0, 0, 1.0)), 420, (0.62, 0.78, 1.0), 40)
spot((2.8, 1.8, 4.8), (2.9, 4.3, 0.8), 230, (1, 0.72, 0.45), 60); spot((-3.8, 1.8, 4.8), (-3.6, 4.3, 0.8), 230, (1, 0.72, 0.45), 60); spot((-2.6, 0.4, 4.6), (-2.7, 3.3, 0.7), 160, (1, 0.93, 0.85), 40)
w = bpy.data.worlds.new("w"); sc.world = w; w.use_nodes = True; w.node_tree.nodes["Background"].inputs[0].default_value = (0.012, 0.016, 0.028, 1); w.node_tree.nodes["Background"].inputs[1].default_value = 1.2
cd = bpy.data.cameras.new("c"); cam = bpy.data.objects.new("c", cd); sc.collection.objects.link(cam); sc.camera = cam; cam.location = (-0.15, -4.35, 1.62); tgt = Vector((0.12, 2.0, 1.36)); cam.rotation_euler = (tgt - cam.location).to_track_quat("-Z", "Y").to_euler(); cd.lens = 52; cd.dof.use_dof = True; cd.dof.focus_distance = (L + Vector((0, 0, 1.3)) - cam.location).length; cd.dof.aperture_fstop = 1.1
sc.render.engine = "CYCLES"; sc.cycles.device = "CPU"; sc.cycles.samples = int(sys.argv[-1]); sc.cycles.use_denoising = True; sc.cycles.denoiser = "OPENIMAGEDENOISE"; sc.cycles.denoising_use_gpu = False; sc.render.threads_mode = "FIXED"; sc.render.threads = 12
sc.render.resolution_x, sc.render.resolution_y = 1920, 1080; sc.view_settings.view_transform = "AgX"; sc.view_settings.look = "AgX - Medium High Contrast"; sc.view_settings.exposure = 0.35; sc.render.filepath = out; bpy.ops.render.render(write_still=True)
