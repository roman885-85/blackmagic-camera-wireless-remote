# -*- coding: utf-8 -*-
# Знімки зібраних плат для документа № 8 → docs/img/*.png: kicad-cli pcb render (промені рахує процесор, без вікон і відеокарти).
# Робить ЛИШЕ ті знімки, яких немає: кращі знімки з тими самими іменами, покладені в docs/img, збірка не чіпає.
#   python3 render.py              — чого бракує;   python3 render.py --all [ім'я…]   — зробити наново
import os, sys
sys.dont_write_bytecode = True
import export as E, gen_3d as M, kicad as K
from fz1_design import KX, KY
IMG = os.path.join(K.PCB, "docs", "img"); W, H = 1800, 1012; TOP = 11.1                # верх плати у висотах коробки
# знімок: (плата, бік, поворот X,Y,Z, наближення, у коробці)
VIEW = {"pcb2-top": (2, "top", "-32,0,14", 1.32, 0), "pcb2-bottom": (2, "bottom", "-24,0,192", 1.36, 0), "pcb1-top": (1, "top", "-32,0,14", 1.32, 0), "pcb1-bottom": (1, "bottom", "-24,0,192", 1.36, 0), "pcb2-box": (2, "top", "-33,0,12", 0.93, 1), "pcb1-box": (1, "top", "-33,0,12", 0.93, 1)}


def rx(p): return p[0], -p[2], p[1]                                                  # +90° навколо X
def ry(p): return p[2], p[1], -p[0]                                                  # +90° навколо Y
def ryn(p): return -p[2], p[1], p[0]                                                 # −90° навколо Y
def no(p): return p


def scene(num):
    """основа блока, MP1584, радіомодуль, гнізда й гвинти на своїх місцях — одним файлом VRML у координатах плати (z = 0 — її верх)"""
    from fz1_design import HOLES
    d = os.path.join(K.WORK, "scene"); os.makedirs(d, exist_ok=True); out = os.path.join(d, "box.wrl"); BOX = os.path.join(K.MOD, "cad", "control_box.scad"); RP = M.SCAD
    L = [("base", BOX, no, (0, 0, 0)), ("mp1584", RP, no, (21.4, -8.5, 3.4)), ("nrf24", RP, rx, (-16, 21, 11.5)), ("dc_jack", RP, ryn, (-46, 7.0, 17.6)), ("dc_nut", RP, ry, (-43.55, 7.0, 17.6))]
    for y in (9, -9): L += [("gx12_socket", RP, ry, (46, y, 17)), ("gx12_nut", RP, ry, (41.05, y, 17))]
    L += [("m3x6_btn", RP, no, (x, y, TOP)) for _, x, y in HOLES]; V, F = [], {}
    for part, src, r, t in L:
        off = os.path.join(d, part + ".off")
        if not os.path.exists(off) or os.path.getmtime(off) < os.path.getmtime(src): K.scad("-D", 'part="%s"' % part, "-o", off, src)
        v, f = M.read_off(off); k = len(V); V += [tuple(a + b for a, b in zip(r(p), t)) for p in v]; V[k:] = [(x, y, z - TOP) for x, y, z in V[k:]]
        for c, T in f.items(): F.setdefault((66, 70, 76) if part == "base" else c, []).extend(tuple(i + k for i in q) for q in T)
    M.wrl(out, V, F); return out


def shot(name):
    num, side, rot, zoom, box = VIEW[name]; b = E.twin(num, model=True)
    if box:
        t = open(b, encoding="utf-8").read().rstrip(); assert t.endswith(")"); b = b.replace("-3d.", "-box."); g = '\t(footprint "scene" (layer "F.Cu") (uuid "7d0a1f2e-0000-4000-8000-000000000002") (at %g %g) (attr board_only exclude_from_pos_files exclude_from_bom) (model "%s" (offset (xyz 0 0 0)) (scale (xyz 1 1 1)) (rotate (xyz 0 0 0))))\n)\n' % (KX, KY, scene(num))
        open(b, "w", encoding="utf-8").write(t[:-1] + g); p = b.replace(".kicad_pcb", ".kicad_pro"); open(p, "w").write(open(b.replace("-box.", "-3d.").replace(".kicad_pcb", ".kicad_pro")).read())
    out = os.path.join(IMG, name + ".png"); os.makedirs(IMG, exist_ok=True); q = os.environ.get("FZ_QUALITY", "high"); s = float(os.environ.get("FZ_SIZE", "1"))
    K.cli("pcb", "render", "-o", out, "-w", str(int(W * s)), "-h", str(int(H * s)), "--side", side, "--quality", q, "--background", "transparent", "--perspective", "--rotate", rot, "--zoom", str(zoom), "--light-top", "0.55", "--light-bottom", "0.55", "--light-side", "0.45", "--light-camera", "0.3", b); print("знімок %s: %d КБ" % (name, os.path.getsize(out) // 1024))


if __name__ == "__main__":
    a = [x for x in sys.argv[1:] if not x.startswith("-")]
    for n in a or VIEW:
        if "--all" in sys.argv or not os.path.exists(os.path.join(IMG, n + ".png")): shot(n)
