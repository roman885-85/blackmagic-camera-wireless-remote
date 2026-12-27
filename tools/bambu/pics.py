# -*- coding: utf-8 -*-
# Зображення столів: blender -b --factory-startup --python pics.py -- <тека> <потоки> [файл …]   (тільки процесор)
#   <файл>-<стіл>-plate.png (512, прозоре тло) і -small.png (128) — мініатюри в .3mf, -top.png — вигляд згори,
#   -doc.png (1100) — для інструкцій; -doc.json — де на знімку середина кожної деталі;
#   -face.png (1100) — двоколірні деталі знизу: саме ця грань лежить на столі, на ній видно обидва кольори (лише у файлі AMS)
# Стіл, що в кількох файлах однаковий, малюємо один раз: чия картинка — каже plan.pic
# FACE=1 — лише столи з двоколірними деталями; PLATE=2,9 — лише ці столи; DOC=1 — лише -doc.png
import bpy, json, math, os, sys
from mathutils import Vector
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); import plan, make
A = sys.argv[sys.argv.index("--") + 1:]; OUT, TH, ONLY = os.path.abspath(A[0]), int(A[1]), A[2:]; os.makedirs(OUT, exist_ok=True); WORK = os.environ.get("BAMBU_WORK") or os.path.join(OUT, ".work"); os.makedirs(WORK, exist_ok=True)
EL = math.radians(48)                                                 # кут погляду на стіл
rgb = lambda s: [((int(s[i:i + 2], 16) / 255 + .055) / 1.055) ** 2.4 if int(s[i:i + 2], 16) > 10 else int(s[i:i + 2], 16) / 255 / 12.92 for i in (1, 3, 5)] + [1]


def mat(col, rough):
    m = bpy.data.materials.new("m"); m.use_nodes = True; b = m.node_tree.nodes["Principled BSDF"]; b.inputs["Base Color"].default_value = rgb(col); b.inputs["Roughness"].default_value = rough; return m


def mesh(name, vs, ts, m, loc):
    me = bpy.data.meshes.new(name); me.from_pydata(vs, [], ts); me.materials.append(m); o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o); o.location = loc; return o


def sun(v, e, ang):
    l = bpy.data.lights.new("s", "SUN"); l.energy = e; l.angle = math.radians(ang); o = bpy.data.objects.new("s", l); bpy.context.scene.collection.objects.link(o); o.rotation_euler = Vector(v).to_track_quat("-Z", "Y").to_euler()


def plate(half, m1, m2):
    """стіл із сіткою через 10 мм, кожна п'ята лінія ширша"""
    r = 6; p = [(sx * (half - r) + r * math.cos(math.radians(a)), sy * (half - r) + r * math.sin(math.radians(a))) for sx, sy, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)) for a in range(a0, a0 + 91, 10)]
    n = len(p); mesh("plate", [(x, y, -.05) for x, y in p] + [(x, y, -2.5) for x, y in p], [tuple(range(n)), tuple(range(2 * n - 1, n - 1, -1))] + [(i, i + n, (i + 1) % n + n, (i + 1) % n) for i in range(n)], m1, (0, 0, 0))
    v, t = [], []
    for i in range(-int(half // 10) + (half % 10 == 0), int(half // 10) + (half % 10 != 0)):
        w = .35 if i % 5 == 0 else .14; c = 10 * i
        for q in ([(c - w, -half + 1), (c + w, -half + 1), (c + w, half - 1), (c - w, half - 1)], [(-half + 1, c - w), (half - 1, c - w), (half - 1, c + w), (-half + 1, c + w)]): t.append(tuple(range(len(v), len(v) + 4))); v += [(x, y, -.02) for x, y in q]
    mesh("grid", v, t, m2, (0, 0, 0))


def shot(cam, path, size, samples, clear):
    sc = bpy.context.scene; sc.camera = cam; r = sc.render; r.resolution_x, r.resolution_y = size; sc.cycles.samples = samples; r.film_transparent = clear; r.image_settings.color_mode = "RGBA" if clear else "RGB"; r.filepath = path; bpy.ops.render.render(write_still=True)


for f, (tu, te, plates) in plan.FILES.items():
    if ONLY and f not in ONLY: continue
    for pi, (pu, pe, items, tw) in enumerate(plates):
        if plan.pic(f, pi) != f or (os.environ.get("PLATE") and str(pi + 1) not in os.environ["PLATE"].split(",")): continue
        bpy.ops.wm.read_factory_settings(use_empty=True); sc = bpy.context.scene; mt = {plan.GR: mat("#3F434A", .5), plan.OR: mat("#F07D00", .45)}; nm = plan.names(); info = []; half = 90; X = []
        plate(half, mat("#8B9198", .75), mat("#6E747B", .8))
        for it in items:
            k, x, y = it[:3]; bd = make.bodies(k, WORK, plan.MODE[f] != "one"); lo, hi = make.box([v for b in bd for v in b[1]]); mid = [(lo[i] + hi[i]) / 2 for i in range(3)]
            for c, vs, ts in bd: mesh(k, [(a - mid[0], b - mid[1], d - lo[2]) for a, b, d in vs], ts, mt[c], (x, y, 0))
            up = [v for _, vs, _ in bd for v in vs]; X += [(x + a - mid[0], (y + b - mid[1]) * math.sin(EL) + (d - lo[2]) * math.cos(EL)) for a, b, d in up[::3]]
            info.append(dict(key=k, n=nm[k][0], uk=nm[k][1], en=nm[k][2], at=(x, y, hi[2] - lo[2]), size=[hi[i] - lo[i] for i in range(3)]))
        wd = bpy.data.worlds.new("w"); wd.use_nodes = True; b = wd.node_tree.nodes["Background"]; b.inputs[0].default_value = (1, 1, 1, 1); b.inputs[1].default_value = .75; sc.world = wd; sun((.55, .65, -1), 2.6, 12); sun((-.8, .3, -.6), .8, 20)
        sc.render.engine = "CYCLES"; sc.cycles.device = "CPU"; sc.cycles.use_denoising = True; sc.render.threads_mode = "FIXED"; sc.render.threads = TH; sc.view_settings.view_transform = "Standard"; sc.render.image_settings.file_format = "PNG"
        two = plan.MODE[f] == "ams" and plan.two(items)
        def camera(d, sc_, up=None, aim=(0, 0, 4)):
            c = bpy.data.cameras.new("c"); c.type = "ORTHO"; c.ortho_scale = sc_; c.clip_end = 1e4; o = bpy.data.objects.new("c", c); sc.collection.objects.link(o); d = Vector(d).normalized(); o.location = Vector(aim) + d * 900; o.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler(); return o
        ey = (0, -math.cos(EL), math.sin(EL)); iso = camera(ey, 188); top = camera((0, -1e-4, 1), 184, aim=(0, 0, 0)); n = "%s/%s-%d-" % (OUT, f, pi + 1)
        if os.environ.get("FACE") and not two: continue
        if not os.environ.get("DOC"):
            shot(iso, n + "plate.png", (512, 512), 24, True); shot(top, n + "top.png", (512, 512), 16, True)
            im = bpy.data.images.load(n + "plate.png"); im.scale(128, 128); im.filepath_raw = n + "small.png"; im.file_format = "PNG"; im.save()
        # стіл і високі деталі разом: якщо вгорі не вміщаються — відступити
        lo2, hi2 = min(-half * math.sin(EL) - 2, min(v for _, v in X)), max(half * math.sin(EL), max(v for _, v in X)); mid2 = (lo2 + hi2) / 2; iso = camera(ey, max(188, (hi2 - lo2 + 8) * 1100 / 860), aim=(0, mid2 * math.sin(EL), mid2 * math.cos(EL)))
        shot(iso, n + "doc.png", (1100, 860), 40, True); from bpy_extras.object_utils import world_to_camera_view as wc
        for q in info: p = wc(sc, iso, Vector(q["at"])); q["px"] = (round(p.x * 1100, 1), round((1 - p.y) * 860, 1))
        if two:                                                       # вигляд знизу, без стола
            for q in ("plate", "grid"): bpy.data.objects[q].hide_render = True
            sun((.5, -.6, 1), 2.6, 12); sun((-.7, .4, .8), .8, 20); xs = [q["at"][0] + s_ * q["size"][0] / 2 for q in info for s_ in (-1, 1)]; ys = [q["at"][1] + s_ * q["size"][1] / 2 for q in info for s_ in (-1, 1)]
            mx, my, w = (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2, max(xs) - min(xs); h_ = max(ys) - min(ys); low = camera((0, -1e-4, -1), w * 1.06, aim=(mx, my, 0)); low.rotation_euler = (math.pi, 0, 0)
            shot(low, n + "face.png", (1100, int(1100 * (h_ + w * .06) / (w * 1.06))), 40, True)
        json.dump(dict(file=f, plate=pi + 1, uk=pu, en=pe, w=1100, h=860, parts=info), open(n + "doc.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1); print("СТІЛ", f, pi + 1, flush=True)
