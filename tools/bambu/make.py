# -*- coding: utf-8 -*-
# Проєкти Bambu Studio (.3mf) з деталей FZ-1 і корпуса моста: python3 -B make.py <тека> [принтер …] [--only файл] [--plastic PETG|ABS|ASA|PLA[,…]]
# Геометрія — ті самі STL, що й у комплекті. Налаштування принтера, процесу і пластику — офіційні пресети програми (presets.py; для X1C
# з ABS та ASA — перевірений друком профіль own/), для кожної деталі поверх них — свої стінки, шар, заповнення (plan.py).
# Котушок у проєкті рівно стільки, скільки їх стоїть у принтері (plan.MODE): без AMS — одна. Перевірка нарізкою — check.py.
import json, os, struct, subprocess, sys, zipfile
from xml.sax.saxutils import escape
import plan, presets
VER = "02.09.02.65"; GAP = 1.2; HERE = os.path.dirname(os.path.abspath(__file__))


def stl(path):
    d = open(path, "rb").read(); n = struct.unpack_from("<I", d, 80)[0]; assert len(d) == 84 + 50 * n, "не двійковий STL: " + path
    idx, vs, ts = {}, [], []
    for i in range(n):
        t = []
        for j in range(3):
            v = struct.unpack_from("<3f", d, 84 + 50 * i + 12 + 12 * j); k = idx.get(v)
            if k is None: k = idx[v] = len(vs); vs.append(v)
            t.append(k)
        if len(set(t)) == 3: ts.append(t)
    return vs, ts


def closed(ts):
    e = {}
    for a, b, c in ts:
        for p, q in ((a, b), (b, c), (c, a)): e[(p, q)] = e.get((p, q), 0) + 1
    return all(e.get((q, p), 0) == n for (p, q), n in e.items())


def volume(vs, ts):
    s = 0
    for a, b, c in ts:
        (x1, y1, z1), (x2, y2, z2), (x3, y3, z3) = vs[a], vs[b], vs[c]; s += x1 * (y2 * z3 - y3 * z2) - y1 * (x2 * z3 - x3 * z2) + z1 * (x2 * y3 - x3 * y2)
    return s / 6


def box(vs): return [min(v[i] for v in vs) for i in range(3)], [max(v[i] for v in vs) for i in range(3)]


CUT = {}
def bodies(key, work, split=True):
    """[(колір, вершини, трикутники)] — двоколірна деталь розрізана по висоті на тіла; split=False — ціла деталь на одну котушку"""
    if (key, split) in CUT: return CUT[(key, split)]
    path, col = plan.P[key][3], plan.P[key][4]
    if not split: r = [(plan.GR, *stl(path))]
    elif isinstance(col, int): r = [(col, *stl(path))]
    else:
        r, z = [], -1.0
        for i, (top, c) in enumerate(col):
            out = os.path.join(work, "%s-%d.stl" % (key, i))
            if not (os.path.exists(out) and os.path.getmtime(out) > os.path.getmtime(path)):
                src = 'intersection() { import("%s"); translate([-500, -500, %g]) cube([1000, 1000, %g]); }' % (path, z, top - z)
                f = os.path.join(work, "cut.scad"); open(f, "w", encoding="utf-8").write(src)
                q = subprocess.run(["taskpolicy", "-b", "openscad", "--backend=manifold", "--export-format", "binstl", "-o", out, f], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
                assert os.path.exists(out), q.stdout.decode("utf-8", "replace")
            r.append((c, *stl(out))); z = top
        whole = volume(*stl(path)); parts = sum(volume(v, t) for _, v, t in r); assert abs(whole - parts) < .001 * whole, "%s: %.1f і %.1f мм³" % (key, whole, parts)
    for c, v, t in r: assert closed(t), "незамкнена сітка: %s" % key
    CUT[(key, split)] = r; return r


def fnum(v): return ("%.5f" % v).rstrip("0").rstrip(".") if v else "0"


XML = '<?xml version="1.0" encoding="UTF-8"?>\n'
NS = 'unit="millimeter" xml:lang="en-US" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:BambuStudio="http://schemas.bambulab.com/package/2021" xmlns:p="http://schemas.microsoft.com/3dmanufacturing/production/2015/06" requiredextensions="p"'
REL = XML + '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\n%s</Relationships>'


CARE = {      # що треба знати про пластик ще до друку
    "PETG": ("", ""),
    "ABS": ("Двері й кришка принтера зачинені, приміщення провітрюється.{own}{brim} Усадку вже враховано: деталі збільшено на 0,5 % по X і Y, масштаб не змінюйте.", "Keep the door and the lid closed, ventilate the room.{own}{brim} Shrinkage is already compensated: the parts are 0.5 % larger in X and Y, do not change the scale."),
    "PLA": ("PLA — лише для примірки: біля моторів і на сонці він м'якшає.", "PLA is for a trial fit only: it softens near the motors and in the sun."),
}; CARE["ASA"] = CARE["ABS"]
WARM = (" Перед друком принтер 6 хвилин прогріває камеру — так і має бути.", " Before printing the printer warms the chamber for 6 minutes — that is intended.")
BRIM = (" Навколо деталей — кайма: після друку обламайте її.", " The parts have a brim: break it off after printing.")
HOW = {
    "one": ("Одна котушка, AMS не потрібен.", "One spool, no AMS needed."),
    "pause": ("Два кольори без AMS. Назва стола каже, яку котушку ставити. Де в назві стрілка, принтер сам стане на паузу: вивантажте пластик, заправте наступний колір, натисніть «Продовжити». Обидві котушки — з одного пластику.", "Two colours without AMS. The plate name tells which spool to load. Where it has an arrow the printer pauses by itself: unload the filament, load the next colour, press “Resume”. Both spools must be the same plastic."),
    "ams": ("Дві котушки в AMS: 1 — графіт, 2 — помаранчевий, обидві з одного пластику. Без AMS цей файл не надрукувати: візьміть «…_bez-AMS».", "Two spools in the AMS: 1 is graphite, 2 is orange, both of the same plastic. This file cannot be printed without an AMS: take “…_bez-AMS”."),
}


def about(fname, plastic="PETG", key=""):
    """опис, який видно на вкладці «Проєкт» у Bambu Studio"""
    pl = plan.FILES[fname][2]; n = sum(len(p[2]) for p in pl); uk, en = HOW[plan.MODE[fname]]
    if fname == "FZ-1_staryi-variant": uk, en = uk + " У пазах планки — підпори, після друку їх вичистити. Старі й нові деталі не поєднуються.", en + " The slots of the rail are supported: clean them out after printing. Old and new parts do not fit each other."
    else: uk, en = uk + " Підтримки не потрібні.", en + " No supports needed."
    if "usi-detali" in fname: uk, en = "Тут усі деталі: %d шт. на %d столах. " % (n, len(pl)) + uk, "All parts are here: %d pcs on %d plates. " % (n, len(pl)) + en
    rim = any(plan.par(it[0], plastic)["brim_type"] == "outer_only" for p in pl for it in p[2]); warm = bool(presets.own(key, plastic))
    uk, en = (" ".join([plastic + ".", t, c.replace("{brim}", b if rim else "").replace("{own}", w if warm else "")]).strip() for t, c, b, w in zip((uk, en), CARE[plastic], BRIM, WARM))
    return "<p>%s</p><p>%s</p>" % (uk, en)


def project(fname, key, folder, work, conf, thumbs=None, plastic="PETG"):
    """один файл .3mf: fname — ключ plan.FILES, key — ключ presets.PRINTERS, plastic — ключ plan.PLASTIC"""
    q_ = plan.PLASTIC[plastic]; sc, away = q_["scale"], q_["spread"]
    title, title_en, plates = plan.FILES[fname]; mode = plan.MODE[fname]; ams = mode == "ams"; stops = []; assert len(conf["filament_settings_id"]) == len(plan.colours(fname)), "котушок у проєкті не стільки, скільки треба: " + fname; bx, by = presets.PRINTERS[key][4:6]; nm = plan.names()
    cols = int(round(len(plates) ** .5)); cols += len(plates) ** .5 > cols
    objs, build, cfg, plat, tower, oid, sub, info = [], [], [], [], [], 1, {}, []
    for pi, (pu, pe, items, tw) in enumerate(plates):
        ox, oy = (pi % cols) * bx * GAP, -(pi // cols) * by * GAP; inst = []; cx, cy = bx / 2, by / 2; zs = {}
        for it in items:
            k, x, y = it[0], it[1] * away, it[2] * away; bd = bodies(k, work, ams)
            if mode == "pause" and isinstance(plan.P[k][4], list):      # зміни кольору — паузами
                col = plan.P[k][4]; lh = float(plan.P[k][5]["layer_height"]); zs.update({round(z + lh, 3): c for (z, _), (_, c) in zip(col, col[1:])})
            lo, hi = box([v for b in bd for v in b[1]]); mid = [(lo[i] + hi[i]) / 2 for i in range(3)]; n = len(objs) + 1; vol, xml, comp = [], [], []
            num, uk, en = nm[k]; full = ("%s %s — %s" % (num, uk, en)).strip(); num2 = "B" if num[:1] == "B" else ""
            for bi, (c, vs, ts) in enumerate(bd):
                vid = oid; oid += 1; xml.append('  <object id="%d" p:UUID="%04x%04x-81cb-4c03-9d28-80fed5dfa1dc" type="model">\n   <mesh>\n    <vertices>\n' % (vid, n, bi))
                xml.append("".join('     <vertex x="%s" y="%s" z="%s"/>\n' % (fnum(a - mid[0]), fnum(b - mid[1]), fnum(d - mid[2])) for a, b, d in vs)); xml.append("    </vertices>\n    <triangles>\n")
                xml.append("".join('     <triangle v1="%d" v2="%d" v3="%d"/>\n' % tuple(t) for t in ts)); xml.append("    </triangles>\n   </mesh>\n  </object>\n")
                comp.append('    <component p:path="/3D/Objects/object_%d.model" objectid="%d" p:UUID="%04x%04x-b206-40ff-9872-83e8017abed1" transform="1 0 0 0 1 0 0 0 1 0 0 0"/>\n' % (n, vid, n, bi))
                pn = full if len(bd) == 1 else "%s · %s / %s" % (num or full, plan.COLOUR[c][1], plan.COLOUR[c][2])
                vol.append('    <part id="%d" subtype="normal_part">\n      <metadata key="name" value="%s"/>\n      <metadata key="matrix" value="1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1"/>\n      <metadata key="source_file" value="%s"/>\n      <metadata key="source_object_id" value="0"/>\n      <metadata key="source_volume_id" value="%d"/>\n      <metadata key="source_offset_x" value="%s"/>\n      <metadata key="source_offset_y" value="%s"/>\n      <metadata key="source_offset_z" value="%s"/>\n      <metadata key="extruder" value="%d"/>\n%s      <mesh_stat face_count="%d" edges_fixed="0" degenerate_facets="0" facets_removed="0" facets_reversed="0" backwards_edges="0"/>\n    </part>\n'
                           % (vid, escape(pn, {'"': "&quot;"}), os.path.basename(plan.P[k][3]), bi, fnum(mid[0]), fnum(mid[1]), fnum(mid[2]), c, '      <metadata key="sparse_infill_density" value="100%"/>\n      <metadata key="sparse_infill_pattern" value="zig-zag"/>\n' if len(bd) > 1 and max(v[2] for v in vs) - min(v[2] for v in vs) < 1.01 else "", len(ts)))
            for bi, q in enumerate(plan.SUPPORT.get(k, []), len(bd)):          # блоки, у яких дозволено підпори
                vid = oid; oid += 1; vs = [(q[0 + 3 * (i & 1)], q[1 + 3 * (i >> 1 & 1)], q[2 + 3 * (i >> 2)]) for i in range(8)]; ts = [(0, 2, 1), (1, 2, 3), (4, 5, 6), (5, 7, 6), (0, 1, 4), (1, 5, 4), (2, 6, 3), (3, 6, 7), (0, 4, 2), (2, 4, 6), (1, 3, 5), (3, 7, 5)]
                assert closed(ts) and volume(vs, ts) > 0
                xml.append('  <object id="%d" p:UUID="%04x%04x-81cb-4c03-9d28-80fed5dfa1dc" type="model">\n   <mesh>\n    <vertices>\n%s    </vertices>\n    <triangles>\n%s    </triangles>\n   </mesh>\n  </object>\n' % (vid, n, bi, "".join('     <vertex x="%s" y="%s" z="%s"/>\n' % (fnum(a - mid[0]), fnum(b - mid[1]), fnum(d - mid[2])) for a, b, d in vs), "".join('     <triangle v1="%d" v2="%d" v3="%d"/>\n' % t for t in ts)))
                comp.append('    <component p:path="/3D/Objects/object_%d.model" objectid="%d" p:UUID="%04x%04x-b206-40ff-9872-83e8017abed1" transform="1 0 0 0 1 0 0 0 1 0 0 0"/>\n' % (n, vid, n, bi))
                vol.append('    <part id="%d" subtype="support_enforcer">\n      <metadata key="name" value="підпори лише тут / supports only here"/>\n      <metadata key="matrix" value="1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1"/>\n      <metadata key="source_object_id" value="0"/>\n      <metadata key="source_volume_id" value="%d"/>\n      <metadata key="extruder" value="0"/>\n      <mesh_stat face_count="12" edges_fixed="0" degenerate_facets="0" facets_removed="0" facets_reversed="0" backwards_edges="0"/>\n    </part>\n' % (vid, bi))
            sub["3D/Objects/object_%d.model" % n] = XML + '<model %s>\n <metadata name="BambuStudio:3mfVersion">1</metadata>\n <resources>\n%s </resources>\n <build/>\n</model>\n' % (NS, "".join(xml))
            me = oid; oid += 1; h = hi[2] - lo[2]
            objs.append('  <object id="%d" p:UUID="%08x-61cb-4c03-9d28-80fed5dfa1dc" type="model">\n   <components>\n%s   </components>\n  </object>\n' % (me, n, "".join(comp)))
            build.append('  <item objectid="%d" p:UUID="%08x-b1ec-4553-aec9-835e5b724bb4" transform="%s 0 0 0 %s 0 0 0 1 %s %s %s" printable="1"/>\n' % (me, me, fnum(sc), fnum(sc), fnum(ox + cx + x), fnum(oy + cy + y), fnum(h / 2)))
            par = plan.par(k, plastic, mode); par["extruder"] = str(bd[-1][0]); faces = sum(len(b[2]) for b in bd)
            cfg.append('  <object id="%d">\n    <metadata key="name" value="%s"/>\n%s    <metadata face_count="%d"/>\n%s  </object>\n' % (me, escape(full, {'"': "&quot;"}), "".join('    <metadata key="%s" value="%s"/>\n' % kv for kv in sorted(par.items())), faces, "".join(vol)))
            inst.append('    <model_instance>\n      <metadata key="object_id" value="%d"/>\n      <metadata key="instance_id" value="0"/>\n      <metadata key="identify_id" value="%d"/>\n    </model_instance>\n' % (me, 100 + n))
            dx, dy = (hi[0] - lo[0]) * sc / 2, (hi[1] - lo[1]) * sc / 2; m_ = 3 + float(par.get("brim_width", 0)); w = (cx + x - dx, cx + x + dx, cy + y - dy, cy + y + dy); assert w[0] > m_ and w[2] > m_ and w[1] < bx - m_ and w[3] < by - m_, "%s, стіл %d: %s виходить за край: %s" % (fname, pi + 1, k, w)
            info.append((pi + 1, k, full, w, h))
        tower.append((cx + tw[0], cy + tw[1]) if tw else (15.0, by - 60.0))
        stops.append(sorted(zs.items()))
        th = "".join('    <metadata key="%s" value="Metadata/%s_%d.png"/>\n' % (a, b, pi + 1) for a, b in (("thumbnail_file", "plate"),) if "%s_%d.png" % (b, pi + 1) in (thumbs or {}))
        plat.append('  <plate>\n    <metadata key="plater_id" value="%d"/>\n    <metadata key="plater_name" value="%s"/>\n    <metadata key="locked" value="false"/>\n    <metadata key="bed_type" value="Textured PEI Plate"/>\n    <metadata key="filament_map_mode" value="Auto For Flush"/>\n%s%s  </plate>\n' % (pi + 1, escape("%s — %s" % (pu, pe), {'"': "&quot;"}), th, "".join(inst)))
    c = dict(conf); c["curr_bed_type"] = "Textured PEI Plate"; c["wipe_tower_x"] = [fnum(a) for a, _ in tower]; c["wipe_tower_y"] = [fnum(b) for _, b in tower]
    meta = dict(Application="BambuStudio-" + VER, Title="%s / %s%s" % (title, title_en, "" if plastic == "PETG" else " · " + plastic), Copyright="", CreationDate=os.environ.get("BAMBU_DATE", "2026-12-27"), ModificationDate=os.environ.get("BAMBU_DATE", "2026-12-27"), Description=about(fname, plastic, key), Designer="", DesignerCover="", DesignerUserId="", License="", Origin="", ProfileCover="", ProfileDescription="", ProfileTitle="")
    meta["BambuStudio:3mfVersion"] = "1"
    model = XML + "<model %s>\n%s <resources>\n%s </resources>\n <build p:UUID=\"2c7c17d8-22b5-4d84-8835-1976022ea369\">\n%s </build>\n</model>\n" % (NS, "".join(' <metadata name="%s">%s</metadata>\n' % (a, escape(b)) for a, b in sorted(meta.items())), "".join(objs), "".join(build))
    asm = "  <assemble>\n%s  </assemble>\n" % ""
    settings = XML + "<config>\n%s%s%s</config>\n" % ("".join(cfg), "".join(plat), asm)
    f = {"[Content_Types].xml": XML + '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\n <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\n <Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/>\n <Default Extension="png" ContentType="image/png"/>\n <Default Extension="gcode" ContentType="text/x.gcode"/>\n</Types>'}
    r = ' <Relationship Target="/3D/3dmodel.model" Id="rel-1" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>\n'
    if thumbs: r += ' <Relationship Target="/Metadata/plate_1.png" Id="rel-2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/thumbnail"/>\n <Relationship Target="/Metadata/plate_1.png" Id="rel-4" Type="http://schemas.bambulab.com/package/2021/cover-thumbnail-middle"/>\n <Relationship Target="/Metadata/plate_1_small.png" Id="rel-5" Type="http://schemas.bambulab.com/package/2021/cover-thumbnail-small"/>\n'
    f["_rels/.rels"] = REL % r; f["3D/3dmodel.model"] = model
    f["3D/_rels/3dmodel.model.rels"] = REL % "".join(' <Relationship Target="/3D/Objects/object_%d.model" Id="rel-%d" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>\n' % (i + 1, i + 1) for i in range(len(objs)))
    f.update(sub); f["Metadata/model_settings.config"] = settings; f["Metadata/project_settings.config"] = json.dumps(c, ensure_ascii=False, indent=4)
    if mode == "pause":
        f["Metadata/custom_gcode_per_layer.xml"] = '<?xml version="1.0" encoding="utf-8"?>\n<custom_gcodes_per_layer>\n%s</custom_gcodes_per_layer>\n' % "".join("" if not q else '<plate>\n<plate_info id="%d"/>\n%s<mode value="SingleExtruder"/>\n</plate>\n' % (i + 1, "".join('<layer top_z="%g" type="1" extruder="1" color="" extra="%s" gcode="%s"/>\n' % (z, "→ %s / %s" % plan.COLOUR[c][1:], conf["machine_pause_gcode"]) for z, c in q)) for i, q in enumerate(stops))
    f["Metadata/slice_info.config"] = XML + '<config>\n  <header>\n    <header_item key="X-BBL-Client-Type" value="slicer"/>\n    <header_item key="X-BBL-Client-Version" value="%s"/>\n  </header>\n</config>\n' % VER
    os.makedirs(folder, exist_ok=True); path = os.path.join(folder, "%s_%s%s.3mf" % (fname, key, plan.tail(plastic)))
    with zipfile.ZipFile(path + ".tmp", "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for n_, d in f.items():
            i = zipfile.ZipInfo(n_, (2026, 12, 27, 0, 0, 0)); i.compress_type = zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16; z.writestr(i, d.encode("utf-8") if isinstance(d, str) else d)
        for n_, d in (thumbs or {}).items():
            i = zipfile.ZipInfo("Metadata/" + n_, (2026, 12, 27, 0, 0, 0)); i.external_attr = 0o644 << 16; z.writestr(i, d)
    os.replace(path + ".tmp", path); return path, info


if __name__ == "__main__":
    a = sys.argv[1:]; only = None; kinds = ["PETG"]
    if "--plastic" in a: i = a.index("--plastic"); kinds = a[i + 1].split(","); a = a[:i] + a[i + 2:]
    if "--only" in a: i = a.index("--only"); only = a[i + 1].split(","); a = a[:i] + a[i + 2:]
    out = os.path.abspath(a[0]); keys = a[1:] or list(presets.PRINTERS); work = os.path.join(os.environ.get("BAMBU_WORK") or os.path.join(out, ".work")); os.makedirs(work, exist_ok=True)
    pics = os.environ.get("BAMBU_PICS") or os.path.join(HERE, "pics")
    for k, kind in [(k, x) for k in keys for x in kinds]:
        if presets.filament(k, kind) is None: print("%s: %s пропущено — пресета немає або принтер відкритий" % (k, kind)); continue
        conf = {}
        for f in only or plan.FILES:
            t = {}; col = plan.colours(f); n = len(col)
            if n not in conf: conf[n] = presets.settings(k, [plan.COLOUR[c][0] for c in col], os.path.join(work, "presets"), kind)
            for i in range(len(plan.FILES[f][2])):
                for a, b in (("plate_%d.png", "plate"), ("plate_%d_small.png", "small")):      # мініатюри з thumbs.py
                    q = os.path.join(pics, "%s-%d-%s.png" % (plan.pic(f, i), i + 1, b))
                    if os.path.exists(q): t[a % (i + 1)] = open(q, "rb").read()
            p, _ = project(f, k, os.path.join(out, k, *([] if kind == "PETG" else [kind]), plan.sub(f)), work, conf[n], t or None, kind); print("%-44s %6d КБ" % (os.path.relpath(p, out), os.path.getsize(p) // 1024), flush=True)
