# Снимки моста: плата, радиомодуль, корпус, сборка, на клетке. Запуск (процессор, без окна):
#   OUT=папка /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python scenes.py -- [-q] [-t потоки] имена…
# Библиотека — ../../focus-zoom-module/cad/render/fzlib.py; точные модели — mesh/*.fzm (real/bridge.cpp), печатные детали — mesh/*.off (../cad).
import os, sys, time
DIR_ = os.path.dirname(os.path.abspath(__file__)); B = os.path.dirname(os.path.dirname(DIR_)); FZ = os.path.join(B, "focus-zoom-module", "cad", "render")
os.environ.setdefault("MESH", DIR_ + "/mesh:" + FZ + "/mesh"); os.environ.setdefault("TEX", DIR_ + "/tex"); os.environ.setdefault("OUT", DIR_ + "/out"); sys.path.insert(0, FZ)
import math
from fzlib import *
LANG = os.environ.get("FZ_LANG", "uk"); SHOT = B + "/docs/bridge/shots/%s-" + LANG + ".png"
PBR.update({
    "plugbody": dict(col="#17181a", r=.5, n=(.25, 9)), "tieblack": dict(col="#141416", r=.42),
    "pcb": dict(dim=.62, r=.32, coat=(.6, .14), relief=.16, maps=("board-back", "board-front", (0, 0, 86, 50), "#c9a04a")),
    "radio-pcb": dict(dim=.5, r=.34, coat=(.6, .16), relief=.10, maps=("radio-front", "radio-back", (0, 0, 12, 18), "#3a3428")),
    "esp-pcb": dict(r=.34, coat=(.6, .16), relief=.12, maps=("esp-front", "esp-back", (.3, 16.7, 25.5, 18), "#2b2822")),
})
LIST = {}
def sc(name, samples=44, **kw):
    def d(f): LIST[name] = (f, samples, kw); return f
    return d


# ---------------------------------------------------------------- плата моста: оси — как в real/bridge.cpp (z = 0 — сторона деталей, экран вниз)
SMD = {"R06": ("R06.tin", "R06.body", "R06.top"), "C06": ("C06.tin", "C06.body"), "C08": ("C08.tin", "C08.body"), "SOP8": ("SOP8.body", "SOP8.tin"), "SOP16": ("SOP16.body", "SOP16.tin"), "SSOP16": ("SSOP16.body", "SSOP16.tin"), "SOT3": ("SOT3.body", "SOT3.tin"), "SOT5": ("SOT5.body", "SOT5.tin"),
       "SOD": ("SOD.body", "SOD.band", "SOD.tin"), "LED": ("LED.body", "LED.frame", "LED.dies", "LED.sil"), "TACT": ("TACT.base", "TACT.cover", "TACT.stem", "TACT.tin")}
MARK = {"SOP8": ("m-8002", 4.2, 2.6, 1.555), "SOP16": ("m-ch340", 8.4, 2.6, 1.575), "SSOP16": ("m-xpt", 4.4, 2.6, 1.105), "SOT5": ("m-s1", 2.2, .9, 1.105), "SOT3": ("m-s3", 2.2, .9, 1.105)}
RV = ["103", "472", "102", "103", "510", "000", "101", "103"]


def board(S, M=None, oid="плата", screen="main", lines=True, glare=1.0):
    """glare — сила відблиску на склі екрана: у корпусі менша, щоб напис читався"""
    M = M or Matrix(); S.real(oid, "bridge-board", M, texs={"screen": (SHOT % screen) + "?emit=1.0&r=.12&coat=%g,.04" % glare} if screen else None, skip=() if screen else ("screen",), lines=lines); k = 0
    for ln in open(DIR_ + "/parts.txt"):
        t, x, y, a = ln.split(); x, y, a = float(x), float(y), float(a)
        if t in ("ESP32", "USBC", "SD", "J4", "J2", "V2"): continue
        m = M @ T(x, y, 0) @ Rz(a); q = "TACT" if t == "TACTW" else t; S.real("%s.%s%d" % (oid, t, k), "bridge-smd", m, only=SMD[q], mats={"stem": "stemw"} if t == "TACTW" else None, lines=lines); k += 1
        if t in MARK: n, w, h, z = MARK[t]; S.plate("%s.m%d" % (oid, k), w, h, m @ T(0, 0, z), n + ".png?r=.6")
        if t == "R06": S.plate("%s.m%d" % (oid, k), 1.0, .56, m @ T(0, 0, .478), "r-%s.png?r=.5" % RV[k % len(RV)])


# радиомодуль: контакты y = 0, антенна вверху, детали на +z
RC = ((7.1, 9.6, 0), (5.2, 9.7, 0), (3.2, 9.8, 0), (1.2, 8.4, 90), (1.2, 6.4, 90), (1.2, 4.4, 90), (7.0, 3.0, 90), (4.6, 2.6, 0), (2.6, 2.6, 0), (9.3, 4.2, 0), (9.2, 10.2, 0))
def radio(S, M=None, oid="радио", lines=True):
    M = M or Matrix(); S.real(oid, "bridge-radio", M, lines=lines)
    for i, (x, y, a) in enumerate(RC): S.real("%s.c%d" % (oid, i), "bridge-smd", M @ T(x, y, 1.0) @ Rz(a) @ Matrix.Scale(.62, 4), only=SMD["R06" if i in (4, 7, 8) else "C06"], lines=lines)


# ---------------------------------------------------------------- корпус: осі — як у cad/bridge_case.scad (z = 0 — лицьова площина, углиб — до клітки)
ZB = 8.35                                        # задня площина плати
STAND = Rx(-90)                                  # стоїть екраном до глядача
FLAT = Rx(180)                                   # лежить екраном угору
WC = {"mosi": "blue", "miso": "violet", "sck": "yellow", "csn": "green", "v33": "red", "ce": "red", "gnd": "black", "irq": "grey"}
PADS = ["v33", "gnd", "ce", "csn", "sck", "mosi", "miso", "irq"]                   # порядок контактів радіомодуля, x = 1.555 + 1.27·i
P4X = {"v33": 16.36, "irq": 17.61, "gnd": 20.11}; P3X = {"mosi": 32.59, "miso": 33.84, "sck": 35.09, "csn": 36.34}   # контакти вилок уздовж плати
RADIO = Matrix(((0, 1, 0, 65.6), (0, 0, -1, -5.1), (-1, 0, 0, 14.15), (0, 0, 0, 1)))   # радіомодуль стоїть на ребрі в каналі: контакти — до P3/P4, антена — до USB, написи — до плати, деталі — до стінки


def solder(S, oid, M, r=.62, h=.5):
    """капля припоя: сплющенная сфера"""
    import bmesh
    me = bpy.data.meshes.new(oid); bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=20, v_segments=12, radius=1); bm.to_mesh(me); bm.free(); me.polygons.foreach_set("use_smooth", [True] * len(me.polygons)); me.materials.append(material("tin", bev=0)); ob = bpy.data.objects.new(oid, me); S.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ M @ Matrix.Diagonal((r, r, h, 1)); S.objs.append((oid, ob, False))


def ecap(S, M, oid="конденсатор"): S.add(oid, "ecap5", M)


def cap_leads(S, M, pts, oid=""):
    for k, p in pts.items(): S.tube("вывод%s%s" % (k, oid), p, .24, "tin", M=M)


def module(S, M, wires=True, screen="main", oid="", glare=.35):
    """плата, вилки, радіомодуль і дроти так, як вони стоять у корпусі"""
    board(S, M @ T(0, 0, ZB), "плата" + oid, screen, glare=glare); radio(S, M @ RADIO, "радио" + oid)
    if not wires: return
    for k, x in (("P4", 18.235), ("P3", 34.465)): S.real("вилка." + k + oid, "bridge-plug", M @ T(x, 3.96, ZB + 1.72))
    zc = {k: 14.15 - 1.555 - 1.27 * i for i, k in enumerate(PADS)}; z0 = ZB + 1.72
    lane = {"v33": 12.9, "gnd": 11.5, "csn": 8.6, "sck": 7.4, "mosi": 6.2, "miso": 5.0, "irq": 3.8}
    for k, x in list(P4X.items()) + list(P3X.items()):
        zl = lane[k]
        if k in ("v33", "gnd"): d = 0 if k == "v33" else 1.3; p = [(x, -1.2, z0), (x, -2.4, z0), (x + .6, -4.3 + d, z0 + .5), (x + 4, -5.2 + d, zl), (44, -3.6 + d * .6, zl), (50, -1.75, zl), (60, -1.75, zl), (64.2, -3.0, zc[k]), (66.0, -4.35, zc[k]), (66.7, -4.6, zc[k])]
        else: d = {"csn": 0, "sck": .5, "mosi": 1.0, "miso": 1.5, "irq": 2.6}[k]; p = [(x, -1.2, z0), (x, -2.2, z0), (x + .5, -3.2 - d * .6, z0 + (zl - z0) * .35), (x + 4 + d, -3.4 - d, zl), (52, -3.2 - d, zl), (61, -3.0 - d * .5, zl), (64.4, -3.6, zc[k]), (66.0, -4.35, zc[k]), (66.7, -4.6, zc[k])]
        S.tube("провод.%s%s" % (k, oid), p, .55, WC[k], M=M); S.tube("жила.%s%s" % (k, oid), [(65.8, -4.3, zc[k]), (67.0, -4.75, zc[k])], .26, "tin", spline=False, M=M)
    for k in PADS: solder(S, "пайка.%s%s" % (k, oid), M @ T(66.35, -5.1, zc[k]) @ Rx(90), .56, .46)
    S.tube("перемычка" + oid, [(66.7, -4.85, zc["v33"]), (67.6, -4.2, zc["v33"] - .5), (67.9, -3.9, zc["gnd"]), (67.6, -4.2, zc["ce"] + .5), (66.7, -4.85, zc["ce"])], .4, "red", M=M)
    S.add("конденсатор" + oid, "ecap5", M @ T(49.4, -5.3, 11.2) @ Ry(90)); cap_leads(S, M, {"+": [(60.3, -5.3, 12.2), (63.4, -5.2, 12.5), (66.2, -4.95, zc["v33"])], "-": [(60.3, -5.3, 10.2), (63.4, -5.2, 10.8), (66.2, -4.95, zc["gnd"])]}, oid)


def nrf_table(S):
    """з’єднання на столі: плата лежить екраном униз, радіомодуль — написами вгору; осі — модель плати (z = 0 — бік деталей)"""
    board(S); RX, RY = 20.6, -31.0; R = T(RX, RY, 1.0) @ Rx(180) @ T(0, 0, -.0); radio(S, R, "радио")     # x — як у плати, контакти — до плати (y = RY), антена — від неї; деталями вниз
    for k, x in (("P4", 18.235), ("P3", 34.465)): S.real("вилка." + k, "bridge-plug", T(x, 3.96, 1.72))
    px = {k: RX + 1.555 + 1.27 * i for i, k in enumerate(PADS)}; zt = 1.1
    way = {"v33": ((-3.4, 3.0), (-2.6, 5.0)), "irq": ((-1.0, 6.2), (8.0, 7.0)), "gnd": ((.4, 3.0), (.6, 4.0)), "mosi": ((-1.5, 4.0), (0, 5.6)), "miso": ((1.2, 3.4), (3.4, 4.6)), "sck": ((-.6, 5.0), (-2.6, 6.6)), "csn": ((2.6, 2.6), (-1.6, 3.2))}
    for k, x in list(P4X.items()) + list(P3X.items()):
        (d1, h1), (d2, h2) = way[k]; p = [(x, -1.2, 1.72), (x, -3.0, 1.8), (x + d1, -9.5, h1), (px[k] + d2, -20.5, h2), (px[k], -28.0, zt + 1.3), (px[k], RY - .1, zt + .45), (px[k], RY - 1.0, zt + .3)]
        S.tube("провод." + k, p, .55, WC[k]); S.tube("жила." + k, [(px[k], RY + .25, zt + .52), (px[k], RY - 1.3, zt + .25)], .26, "tin", spline=False)
    for k in PADS: solder(S, "пайка." + k, T(px[k], RY - .85, zt - .1), .56, .46)
    S.tube("перемычка", [(px["v33"], RY - 1.4, zt + .3), (px["v33"] + .5, RY - 2.4, zt + .9), (px["gnd"], RY - 2.9, zt + 1.1), (px["ce"] - .5, RY - 2.4, zt + .9), (px["ce"], RY - 1.4, zt + .3)], .4, "red")
    S.add("конденсатор", "ecap5", T(px["v33"] - 18.2, RY - 5.8, 1.55) @ Rz(16) @ Ry(90)); S.points and None
    S.tube("вывод+", [(px["v33"] - 7.6, RY - 1.9, 1.75), (px["v33"] - 3.4, RY - .9, 1.7), (px["v33"] - .1, RY - .9, zt + .35)], .24, "tin"); S.tube("вывод-", [(px["v33"] - 7.2, RY - 3.6, 1.5), (px["v33"] - 2.6, RY - 3.5, 2.3), (px["gnd"] - .5, RY - 2.3, 2.5), (px["gnd"], RY - 1.0, zt + .4)], .24, "tin")
    return R


def shell(S, M, body=True, lid="case-lid", screws=True, dz=(0, 0, 0), ins=True, face=0):
    """корпус, кришка, вставки, гвинти; dz — на скільки розсунуто корпус, кришку і гвинти вздовж z; face — вставка лиця B20 від корпуса"""
    if body: S.add("корпус", "case-body", M @ T(0, 0, dz[0]), fdm=(0, 0, 1, .2)); S.add("вставка-лица", "case-accent", M @ T(0, 0, dz[0] + face), fdm=(0, 0, 1, .16))
    if body and ins:
        for i, (x, y) in enumerate(((4, 4), (4, 46), (82, 4), (82, 46))): S.add("вставка.%d" % i, "insert_m3", M @ T(x, y, 6.75 + dz[0]) @ Rx(180))
    if lid: S.add("крышка", lid, M @ T(0, 0, dz[1]), fdm=(0, 0, -1, .2))
    if screws:
        for i, (x, y) in enumerate(((4, 4), (4, 46), (82, 4), (82, 46))): S.add("винт16.%d" % i, "m3x16_csk", M @ T(x, y, 17.4 + dz[2]))


@sc("bridge-board-back")
def _(S): board(S, screen="main"); S.view(-24, 48, fov=14, floor=True, long=1800, margin=.05, key=.85, env=.7); return S


@sc("bridge-board-front")
def _(S): board(S, Rx(180)); S.view(22, 50, fov=14, floor=True, long=1800, margin=.05, key=.85, env=.7); return S


@sc("bridge-radio")
def _(S): radio(S); S.view(-20, 52, fov=14, long=1300, margin=.06); return S


@sc("bridge-nrf")
def _(S): nrf_table(S); S.view(8, 58, fov=13, floor=True, long=2000, margin=.05, key=.85, env=.7); return S


@sc("bridge-case-front")
def _(S): shell(S, STAND); module(S, STAND); S.view(-26, 14, fov=13, floor=True, long=1800, margin=.05, key=.9, env=.8); return S


@sc("bridge-case-back")
def _(S): shell(S, STAND); module(S, STAND); S.view(206, 18, fov=13, floor=True, long=1800, margin=.05, key=.9, env=.8); return S


@sc("bridge-case-open")
def _(S): M = Matrix(); shell(S, M, lid=False, screws=False); module(S, M); S.view(-22, 50, fov=13, floor=True, long=1800, margin=.05, key=.9, env=.8); return S


@sc("bridge-case-radio")                          # канал: радіомодуль, конденсатор, дроти; корпус — у розрізі площиною y = -7
def _(S): M = Matrix(); shell(S, M, lid=False, screws=False); module(S, M); S.view(-8, 60, fov=11, floor=True, long=1800, margin=.06, key=.9, env=.8, only=("радио", "конденсатор", "вилка", "провод")); return S


@sc("bridge-case-explode")                        # порядок збирання: корпус лежить екраном униз, усе кладуть згори
def _(S): M = Matrix(); shell(S, M, dz=(0, 76, 106), face=20); module(S, M @ T(0, 0, 44)); S.view(-30, 24, fov=11, floor=True, long=1800, margin=.04, key=.9, env=.8); return S


@sc("print-letters")                              # інструкція 9: чорна деталь із прорізами, під нею — помаранчева з літерами
def _(S):
    F = (0, 0, 1, .2); G = (0, 0, 1, .16); R_ = Rx(180)
    S.add("lid", "lid", T(0, 0, 48), fdm=F); S.add("frame", "frame", T(0, 0, 0), fdm=G)
    S.add("cap", "mcapb_f", T(84, -4, 79) @ Rz(180) @ R_, fdm=F); S.add("capi", "mins_f", T(84, -4, 31) @ Rz(180) @ R_, fdm=G)
    S.add("корпус", "case-body", T(120, 25, 86) @ R_, fdm=F); S.add("вставка-лица", "case-accent", T(120, 25, 6) @ R_, fdm=G)
    S.view(-14, 40, fov=11, floor=False, long=2200, margin=.03, key=.95, env=.9); return S


@sc("bridge-case-explode-front")
def _(S): shell(S, FLAT, dz=(-48, 34, 62), face=20); module(S, FLAT); S.view(-34, 24, fov=11, floor=False, long=1800, margin=.04, key=.9, env=.8); return S


# ---------------------------------------------------------------- на клітці: осі FZ-1 (0 — вісь об’єктива, y = 0 — передня площина низу клітки, X — до рукоятки, Y — уперед, Z — угору)
ZO = 17.55; ZF = 11.55                           # зовнішня площина кришки; видимий бік фланця
CAGE = Matrix(((0, 0, -1, 134.55), (1, 0, 0, -7.1), (0, -1, 0, -2.1), (0, 0, 0, 1)))    # корпус → клітка: прокладка B3 (1,2 мм) лежить на стійці (x = 115,8)
LEAN = math.radians(7.37); QP = lambda d: (-9.3 - d * math.sin(LEAN), 1.1 + d * math.cos(LEAN))   # отвори 1/4″ в осях корпуса: 0 — верхній, 40,53 — п’ятий


def camera(S, lens="lumix", handle=True):
    """BMPCC 4K у клітці; ручка TA-QRTH і Lumix 35–100 — як на робочій камері"""
    S.real("камера", "camera", T(0, 3, 0)); S.real("клетка", "cage")
    if handle: S.real("ручка", "handle")
    if lens: S.real("объектив", lens)


# поворотний вузол: числа — ті самі, що в cad/bridge_case.scad
XA, YT, HB, ZT, XS = 15.0, 13.5, 13.5, ZO - 10 * math.sin(math.pi / 4), -27.8
def turned(yaw): return T(XA, YT, ZT) @ Ry(yaw) @ T(-XA, -YT, -ZT)
def cased(yaw, tilt=0): return T(XA, YT, ZT) @ Ry(yaw) @ Rx(tilt) @ T(-XS, -YT, -ZT)          # осі корпуса → осі кронштейна
LOOP = {0: [(124.2, 160, -28.5), (121, 170, -35), (112, 176, -47), (98, 174, -56), (78, 163, -60), (48, 138, -60.3), (12, 100, -60.3), (-22, 62, -60.3), (-70, 30, -60.3), (-112, -20, -60.3), (-120, -90, -60.3)],
        90: [(276, 7.6, -28.5), (285, 9, -35), (290, 14, -46), (285, 21, -56), (268, 30, -60), (232, 44, -60.3), (180, 60, -60.3), (120, 70, -60.3), (50, 70, -60.3), (-30, 56, -60.3), (-90, 20, -60.3), (-120, -40, -60.3)]}


def joint(S, M, yaw=0, d=None, own=False):
    """вузол без корпуса: кронштейн, болт, два затискачі, шайба, ручка з гайкою; d — на скільки розсунуто деталі вздовж болта (болт, нижній затискач, верхній, шайба, ручка, гайка); own — друковані болт, гайка й шайба (cad/abs_fasteners.scad)"""
    b, c0, c1, w, k, n = d or (0,) * 6; R = M @ turned(yaw)
    S.add("кронштейн", "case-bracket", M, fdm=(0, 0, -1, .2)); FL, FT = (0, 1, 0, .12), (0, 0, 1, .12)          # шари: болт і гвинт друкуються лежачи, гайка й шайба — торцем
    S.add("болт", "abs-bolt", M @ T(XA, YT + HB + 5 + b, ZT) @ Rx(90) @ Rz(90), fdm=FL) if own else S.add("болт", "m6x45", M @ T(XA, YT + HB + 5 + b, ZT) @ Rx(-90) @ Rz(30))
    S.add("зажим.0", "case-clamp", R @ T(XA, YT + HB - c0, ZT) @ Rx(90), fdm=(0, 0, 1, .2)); S.add("зажим.1", "case-clamp", R @ T(XA, YT - HB - c1, ZT) @ Rx(-90), fdm=(0, 0, 1, .2))
    S.add("шайба.b", "abs-washer" if own else "washer_m6", M @ T(XA, YT - HB - w, ZT) @ Rx(90), fdm=FT if own else None); S.add("ручка.b", "case-knob", M @ T(XA, YT - HB - 1.6 - k, ZT) @ Rx(90) @ Rz(12), fdm=(0, 0, 1, .2)); S.add("гайка", "abs-nut" if own else "nut_m6", M @ T(XA, YT - HB - 4.6 - n, ZT) @ Rx(90) @ Rz(12), fdm=FT if own else None)


def cage_screws(S, M, screw=0, spacer=0, own=False):
    """гвинти 1/4″ з шайбами і прокладка B3 між кронштейном і стійкою"""
    S.add("прокладка", "case-test", M @ T(0, 0, ZO - spacer))
    if own:
        for i, d in enumerate((0, 40.53)): x, y = QP(d); S.add("винтQ.%d" % i, "abs-screw", M @ T(x, y, ZF - screw) @ Rz(160 if d else -20), fdm=(0, 1, 0, .12))
        return
    for i, d in enumerate((0, 40.53)): x, y = QP(d); S.add("шайба.%d" % i, "washer_m6", M @ T(x, y, ZF - 1.6 - screw * .6)); S.add("винтQ.%d" % i, "q20_low", M @ T(x, y, ZF - 1.6 - screw) @ Rx(180))


def plug(S, K, pts=None):
    """вилка USB-C у платі, стяжка і кабель; pts — точки кабелю в осях клітки"""
    S.real("кабель", "usbc", K @ Matrix(((0, 0, 1, 86.75), (1, 0, 0, 25), (0, 1, 0, 9.975), (0, 0, 0, 1)))); S.real("стяжка", "usbc-tie", K)
    if pts: S.tube("кабель.провод", [tuple(K @ Vector(q)) for q in ((115.5, 25, 9.975), (120, 25.1, 9.975))] + pts, 2.15, "cable")


def swivel(S, yaw=90, tilt=0, M=CAGE, usb=True, pts=None, screen="main", glare=.35):
    """корпус на поворотному кріпленні: yaw — поворот (0 — екран праворуч, 90 — до оператора), tilt — нахил"""
    joint(S, M, yaw); cage_screws(S, M); K = M @ cased(yaw, tilt); shell(S, K); module(S, K, screen=screen, glare=glare)
    if usb: plug(S, K, pts if pts is not None else LOOP.get(yaw))
    return K


def mounted(S, M=CAGE, usb=True, cable=None, dz=0, screw=0, spacer=0, screen="main"):
    """корпус на клітці; dz — на скільки відсунуто корпус від стійки, screw — гвинти від корпуса, spacer — прокладку від стійки"""
    K = M @ T(0, 0, -dz); shell(S, K, lid="case-lid-fixed"); module(S, K, screen=screen); S.add("прокладка", "case-test", M @ T(0, 0, ZO - spacer))
    for i, d in enumerate((0, 40.53)):
        x, y = QP(d); S.add("шайба.%d" % i, "washer_m6", K @ T(x, y, ZF - 1.6 - screw * .6)); S.add("винтQ.%d" % i, "q20_low", K @ T(x, y, ZF - 1.6 - screw) @ Rx(180))
    if usb:
        S.real("кабель", "usbc", K @ Matrix(((0, 0, 1, 86.75), (1, 0, 0, 25), (0, 1, 0, 9.975), (0, 0, 0, 1)))); S.real("стяжка", "usbc-tie", K)
        S.tube("кабель.провод", cable or [(115.5, 25, 9.975), (121, 25.2, 9.975), (128.5, 28, 10.5), (133, 35, 12), (133.5, 44, 15.5), (131.5, 52.5, 23), (128, 57.2, 34), (124, 58.4, 48), (118, 58.4, 66), (108, 58.4, 88), (92, 58.4, 114), (66, 58.4, 142), (30, 58.4, 168), (-20, 58.4, 190), (-90, 58.4, 205)], 2.15, "cable", M=K)


@sc("bridge-swivel-operator")                    # головний знімок: екран повернуто до оператора
def _(S): camera(S); swivel(S, 90, -12); S.view(24, 17, fov=17, floor=True, long=2000, margin=.05, key=.95, env=.85); return S


@sc("bridge-swivel-front")                       # спереду праворуч: екран праворуч, корпус уздовж камери
def _(S): camera(S); swivel(S, 0, 0); S.view(124, 15, fov=17, floor=True, long=2000, margin=.05, key=.95, env=.85); return S


@sc("bridge-swivel-close")                       # великий план вузла
def _(S): camera(S); swivel(S, 50, -10, usb=False); S.view(66, 20, fov=17, floor=False, long=2000, margin=.07, key=.95, env=.85, only=("кронштейн", "ручка.b", "корпус", "крышка", "винтQ")); return S


def top(S, yaw):
    """кут повороту: камера знімання однакова для всіх кутів, щоб знімки можна було порівнювати"""
    camera(S, handle=False); swivel(S, yaw, 0, usb=False); S.size = (1000, 1240); S.look((70, 35, -20), 90, 56, 1500, 14.2); S.floor(-61.72); S.studio(300, key=.95, env=.85); return S
for _a in (0, 45, 90, 120): sc("bridge-swivel-%d" % _a)(lambda S, a=_a: top(S, a))


@sc("bridge-swivel-explode")                     # поворотний вузол розсунуто вздовж болта
def _(S):
    M = STAND; joint(S, M, 0, d=(26, 0, 44, 56, 66, 92)); K = M @ T(34, -22, 0) @ cased(0); shell(S, K); module(S, K)
    S.view(-32, 16, fov=12, floor=False, long=2000, margin=.05, key=.9, env=.8); return S


@sc("bridge-swivel-printed")                     # друковане кріплення: той самий вузол без корпуса, гвинти й прокладку теж відсунуто
def _(S):
    M = STAND; joint(S, M, 0, d=(26, 0, 44, 56, 66, 92), own=True); cage_screws(S, M, screw=34, spacer=-16, own=True)
    S.view(42, 18, fov=12, floor=False, long=2000, margin=.05, key=.95, env=.9); return S


@sc("bridge-fixed-front")                        # варіант без повороту (кришка B7): спереду праворуч
def _(S): camera(S); mounted(S); S.view(124, 15, fov=17, floor=True, long=2000, margin=.05, key=.95, env=.85); return S


@sc("bridge-fixed-side")                         # точно збоку, з боку рукоятки
def _(S): camera(S); mounted(S); S.view(90, 5, fov=12, floor=True, long=2000, margin=.05, key=.95, env=.85); return S


@sc("bridge-fixed-back")                         # як бачить оператор: ззаду праворуч
def _(S): camera(S); mounted(S); S.view(44, 20, fov=17, floor=True, long=2000, margin=.05, key=.95, env=.85); return S


@sc("bridge-fixed-screws")                       # великий план: гвинти 1/4″ із шайбами, прокладка, стійка клітки
def _(S): camera(S); mounted(S); S.look((118, -4, -20), 50, 14, 360, 21, dof=(345, 2.0)); S.studio(150, key=.95, env=.85); return S


@sc("bridge-fixed-explode")                      # як прикрутити: прокладка, корпус, шайби, гвинти
def _(S): camera(S, lens=None, handle=False); mounted(S, usb=False, dz=46, screw=30, spacer=16); S.view(118, 20, fov=15, floor=False, long=2000, margin=.05, key=.95, env=.85, only=("корпус", "крышка", "винтQ", "прокладка", "клетка")); return S


# ---------------------------------------------------------------- усе разом: FZ-1 (блок на ручці клітки, Nikon 16–85) і міст на одній камері
HANG = {0: [(124.2, 160, -28.5), (123, 169, -33), (121.5, 174.5, -44), (120, 175, -62), (118, 170, -90), (116, 164, -125), (115, 161, -170)],
        90: [(276, 7.6, -28.5), (285, 8, -33), (290.5, 8, -44), (291, 7, -62), (286, 4, -90), (279, 1, -125), (275, -1, -170)]}   # кабель USB звисає: під кліткою — планка FZ-1


def both(S, yaw, tilt=0):
    import scenes as Z                           # сцени FZ-1: ../../focus-zoom-module/cad/render/scenes.py (sys.path[0])
    W = T(*Z.R.HB); Z.R.gear(S, stand=False, head=False); Z.R.kit(S, cable=False); S.add("shoe", "shoe", W @ T(0, 0, 3.9) @ Rz(180), fdm=Z.FY); Z.box(S, W=W @ T(0, 0, 7.9), plugs=True); Z.R.cables_handle(S); swivel(S, yaw, tilt, pts=HANG[yaw])


@sc("bridge-with-fz1-front")                            # спереду праворуч: об’єктив із кільцями, мотори, блок FZ-1, міст
def _(S): both(S, 0); S.view(132, 14, fov=15, floor=False, long=2300, margin=.03, key=1.15, env=1.2, skip=("c_pwr", "кабель.провод")); return S


@sc("bridge-with-fz1-operator")                         # як бачить оператор: екран моста й блок FZ-1
def _(S): both(S, 90, -12); S.noglare = True; S.view(26, 22, fov=15, floor=False, long=2300, margin=.03, key=1.15, env=1.2, skip=("c_pwr", "кабель.провод")); return S


if __name__ == "__main__":
    a = sys.argv[sys.argv.index("--") + 1:]; q = "-q" in a; th = int(a[a.index("-t") + 1]) if "-t" in a else 12; nm = [x for i, x in enumerate(a) if not x.startswith("-") and (i == 0 or a[i - 1] != "-t")]
    if "-l" in a: print("\n".join(LIST)); sys.exit()
    for n in nm or list(LIST):
        try: f, s, kw = LIST[n]; S = Scene(n, samples=s); S = f(S) or S; S.render(threads=th, quick=q, **{**dict(lines=0), **kw})
        except Exception as e: import traceback; traceback.print_exc(); print("ОШИБКА", n, e, flush=True)
