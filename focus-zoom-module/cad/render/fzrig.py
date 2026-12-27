# Привод у объектива, крепления и съёмочная техника (координаты — rail.scad, motor_unit.scad, leg_clamp.scad, handle_mount.scad, overview.scad)
from fzlib import *; import fzbox as B
FZ = (0, 0, 1, .2); FY = (0, 1, 0, .2); m, zp = .8, 18
RW, ARM = -68.0, 6.05                      # высота винтов M4 × 20; толщина кронштейна с зазором
XW = 25.06                                 # дно выемки лапы под шайбу M4 (rail.scad: 15,05 + 14 − 4)
def npy(y0, q):                            # y двух винтов M4 кронштейна: гнёзда через одно (rail.scad: np_y0 24, шаг 10; прорез 12,8…23)
    k = next(k for k in range(9) if 12.8 <= q * (24 + 10 * k - y0) <= 23.0); return [24 + 10 * (k + 2 * i * q) for i in (0, 1)]
cd, sd = lambda a: math.cos(math.radians(a)), lambda a: math.sin(math.radians(a))
ringZ = lambda id, rim: round(2 * (id / 2 + rim + 1.25 * m) / m)
ringD = lambda id, rim: m * (ringZ(id, rim) + zp) / 2
# [что, сетка кольца, Ø отверстия, стенка, yr, развёрнут, угол]; объектив
LENS = {"nikon": [("ЗУМ", "ring_nz", 72.5, 7, 96.25, False, -45), ("ФОКУС", "ring_nf", 72.5, 3, 59.75, False, -135)],
        "lumix": [("ЗУМ", "ring_lz", 56, 7, 27.45, True, -45), ("ФОКУС", "ring_lf", 56, 3, 41.5, True, -135)],
        "olympus": [("ЗУМ", "ring_oz", 72, 3, 52.6, False, -45), ("ФОКУС", "ring_of", 71.5, 7.5, 81.42, False, -135)]}


def unitM(th, D, yr, rev):
    if not rev: return T((D + 8) * cd(th), yr - 11.5, (D + 8) * sd(th)) @ Ry(90 - th) @ Rx(-90)
    return T((D + 8) * cd(th), yr + 11.5, (D + 8) * sd(th)) @ Ry(-th - 90) @ Rx(90)


def motor_wires(S, p, M, tail=25, cable=True, splice=True):
    for i, c in enumerate(("blue", "pink", "yellow", "orange")):
        x = -4.5 + i * 3; S.tube(p + "wa%d" % i, [(x * .6, -16.6, -3), (x * .6, -17.9, -3.4), (x, -18.7, -5.4), (x, -18.7, -8)], .55, c, M=M); S.tube(p + "wb%d" % i, [(x, -18.7, -15), (x, -18.7, -17.6), (x * .5, -17.6, -20.4), (x * .28, -16.6, -21.8)], .5, c, M=M)
        if splice: S.add(p + "spl%d" % i, "splice", M @ T(x, -18.7, -16.2), lines=True)
    if cable: S.tube(p + "cable", [(0, -15.8, -21.8), (0, -19, -21.8), (0, -23.2 - tail, -21.8)], 2.25, "cable", spline=False, M=M)
    S.add(p + "zip", "ziptie", M @ T(0, -18.5, -21.8) @ Rx(90) @ Rz(180))


def unit(S, p, M, label="ФОКУС", ex=0, wires=True, body=True, cap=True, motor=True, pin=True, hw=True, capscr=None, tail=25, cable=True, bmesh="mbody", cz=0):
    """ex — разнос по оси мотора; capscr: None — без винтов крышки, 8 — M3×8"""
    if body: S.add(p + "body", bmesh, M, fdm=FZ)
    if cap: S.add(p + "cap", "mcap_f" if label == "ФОКУС" else "mcap_z", M @ T(0, 0, -29 - 2.4 * ex - cz), fdm=FZ)
    if motor: S.add(p + "motor", "motor", M @ T(0, 0, -.05 - 1.4 * ex))
    if wires and motor and not ex: motor_wires(S, p, M, tail, cable)
    if pin: S.add(p + "pinion", "pinion", M @ T(0, 8, 14.5 + .8 * ex) @ Mir(z=-1), fdm=FZ)
    if hw:
        for i, s in enumerate((-1, 1)): S.add(p + "ins_f%d" % i, "insert_m3", M @ T(s * 17.5, 0, .1 - .42 * ex)); S.add(p + "ins_b%d" % i, "insert_m3", M @ T(s * 20, 10, -24.9 - .42 * ex)); S.add(p + "ear%d" % i, "m3x6_cap", M @ T(s * 17.5, 0, -.85 - 1.95 * ex) @ Rx(180))
    if capscr:
        for i, s in enumerate((-1, 1)): S.add(p + "cscr%d" % i, "m3x8_cap", M @ T(s * 20, 10, -26.6 - 3.1 * ex - cz) @ Rx(180))


# винты планки (rail.scad, rail_screws): M4 — ниже лица фланца, 1/4″ с шайбами М6 — в карманах боковых блоков
def rail_scr(S, m4=4.8, w6=-17.68, q=-16.08):
    for i, x in enumerate((-13.65, 13.65)): S.add("m4c%d" % i, "m4x10_csk", T(x, m4, -51.7) @ Rx(-90))
    for i, x in enumerate((41.5, -44.4)): S.add("qw%d" % i, "washer_m6", T(x, w6, -51.8) @ Rx(-90)); S.add("q%d" % i, "q20_low", T(x, q, -51.8) @ Rx(-90))
def rail(S, scr=True, mesh="rail"):
    S.add("rail", mesh, fdm=FZ)
    if scr: rail_scr(S)


def arm(S, p, right, yr, rev, D, th, ex=0, nuts=True, scr=True):
    y0 = yr - 40.5 - ARM if not rev else yr + 40.5 + ARM; s = 1 if right else -1; M = T(0, y0, 0) @ (Rz(180) if rev else Matrix())
    S.add(p + "arm", ("arm_r" if right else "arm_l") if not rev else ("arm_l" if right else "arm_r"), M, fdm=FY)
    if scr:
        q = -1 if rev else 1; u = (cd(th), sd(th)); v = (-sd(th), cd(th))
        for i, k in enumerate((-1, 1)): px, pz = (D - 2) * u[0] + k * 20 * v[0], (D - 2) * u[1] + k * 20 * v[1]; S.add(p + "m3l%d" % i, "m3x16_csk", T(px, y0 + q * (.4 - ex), pz) @ Rx(90 * q))
        for i, y in enumerate(npy(y0, q)): S.add(p + "m4w%d" % i, "washer_m4", T(s * (XW + .6 * ex), y, RW) @ Ry(90 * s)); S.add(p + "m4f%d" % i, "m4x20_cap", T(s * (XW + .8 + ex), y, RW) @ Ry(90 * s))
    if nuts:
        for i, y in enumerate(npy(y0, 1 if not rev else -1)): S.add(p + "m4n%d" % i, "nut_m4", T(s * 6.79, y, RW + .04) @ Ry(90 * s))


def rings(S, L, uni=False, ex=0):
    for (w, mesh, id, rim, yr, rev, th), n in zip(LENS[L], ("rz", "rf")): S.add(n, mesh, T(0, yr - 3 + ex, 0) @ Rx(-90), fdm=FZ)


def kit(S, L="nikon", ring=True, units=True, arms=True, tail=25, cable=True, scr=True, dD=0):
    rail(S, scr)
    if ring: rings(S, L)
    for (w, mesh, id, rim, yr, rev, th), n in zip(LENS[L], ("z_", "f_")):
        D = ringD(id, rim) + dD
        if units: unit(S, n, unitM(th, D, yr, rev), w, tail=tail, cable=cable, hw=False)
        if arms: arm(S, n, th > -90, yr, rev, D, th, scr=scr)


# ---------------------------------------------------------------- блок управления целиком
def box_closed(S, W=None, plugs=True, screen=None):
    n = len(S.objs); B.base(S); B.lid(S); B.knob(S); B.buttons(S); B.oled(S, screen=screen); B.connectors(S); B.hardware(S, lidz=0, pcbz=None, ins=False)
    if plugs: B.plugs(S)
    if W is not None:
        for _i, ob, _l in S.objs[n:]: ob.matrix_world = Matrix.Scale(SC, 4) @ W @ Matrix.Scale(1 / SC, 4) @ ob.matrix_world


VD = lambda d: d / 2 / sd(60)
ZB = lambda d: VD(d) + 12
def clamp(S, W, d=28, ex=0, strips=True):
    zb, vd = ZB(d), VD(d); S.add("cbase", "cbase", W @ T(0, 0, zb + ex) @ Ry(180), fdm=FZ); S.add("cjaw", "cjaw", W @ T(0, 0, -vd - 8 - ex), fdm=FZ, mat="3d4046")
    for i, x in enumerate((-18.5, 18.5)): S.add("m5s%d" % i, "m5x45_cap", W @ T(x, 0, -vd - 5 - 2 * ex) @ Rx(180)); S.add("m5n%d" % i, "nut_m5", W @ T(x + (1 if x > 0 else -1) * (ex * .6), 0, zb - 13.85 + ex))
    S.add("q_cl", "q20_cap", W @ T(0, 0, zb - 4 - ex * .15) @ Rx(180)); S.add("rubw", "washer_rub", W @ T(0, 0, zb + 1.35 * ex)); S.add("m3cl", "m3x8_cap", W @ T(0, 13, zb - 4 - ex * .15) @ Rx(180))
    if strips:
        for s in (-1, 1):
            for z in (1, -1): S.add("strip%d%d" % (s, z), "strip", W @ T(0, 0, z * ex) @ Ry(0 if z > 0 else 180) @ Ry(-60 * s) @ T(0, 0, d / 2))


# ---------------------------------------------------------------- стойка: ножка 330°, блок на 150 мм ниже её верха; SPZ — низ головы (real/head.cpp, real/stand.cpp)
Z0 = -61.7; SPZ = -178.9; LT = SPZ - 16; LSP = 22; AZ = 330
ltop = lambda az: Vector((42 * cd(az), -40 + 42 * sd(az), LT)); ldir = lambda az: Vector((sd(LSP) * cd(az), sd(LSP) * sd(az), -cd(LSP))); lout = lambda az: Vector((cd(LSP) * cd(az), cd(LSP) * sd(az), sd(LSP))); ltan = lambda az: Vector((-sd(az), cd(az), 0))
LP = ltop(AZ) + 150 * ldir(AZ); LX, LY, LZ = ltan(AZ), -ldir(AZ), lout(AZ)
LEG = Matrix(((LX.x, LY.x, LZ.x, LP.x), (LX.y, LY.y, LZ.y, LP.y), (LX.z, LY.z, LZ.z, LP.z), (0, 0, 0, 1))); BZ = ZB(28) + 1; BOXLEG = LEG @ T(0, 0, BZ)
lf = lambda x, y, z: Vector(P(LEG, (x, y, z))); bf = lambda x, y, z: Vector(P(BOXLEG, (x, y, z)))


def _exits(L): return [(Vector(P(M, (0, -20, -21.8))), Vector(P(M, (0, -34, -21.8)))) for M in (unitM(th, ringD(id, rim), yr, rev) for w, mesh, id, rim, yr, rev, th in LENS[L])]


def cables_leg(S, L="nikon"):
    """от моторов — свободная петля у головы (запас на поворот и наклон), дальше оба кабеля лежат на ножке под стяжками; ФОКУС сходит с ножки первым — к верхнему разъёму"""
    z, f = _exits(L); V = Vector; on = lambda a, y, r=16.42: lf(r * cd(a), y, r * sd(a)); tube = lambda n, p, r=2.25: S.tube(n, p, r, "cable", rough=.55)
    tube("c_zoom", [z[0], z[1], V((76, 57, -80)), V((81, 42, -99)), V((80, 20, -118)), V((77, -3, -137)), V((74, -24, -155)), V((70, -38, -172)), lf(23.5, 149, 15), on(23.5, 134, 22.5), on(23.5, 120, 20.6), on(23.5, 111, 19.9), on(23.5, 103, 16.6), on(23.5, 95), on(23.5, 80), on(23.5, 64), on(23.5, 50), on(23.5, 40, 17), lf(20, 31, 12), lf(36, 28, 20), lf(64, 31, 29), bf(88, 33, 6), bf(103, 26, 10), bf(110, 12, 14), bf(107, -3, 17), bf(99, -9, 17), bf(90, -9, 17), bf(80, -9, 17)])
    tube("c_foc", [f[0], f[1], V((-74, 26, -78)), V((-68, 27, -94)), V((-48, 26, -106)), V((-18, 24.5, -111)), V((14, 24.5, -114)), V((42, 24, -118)), V((60, 16, -127)), V((66, -2, -141)), V((66, -22, -157)), V((62, -36, -172)), lf(23.5, 150, 3), on(6, 134, 22.5), on(6, 120, 20.6), on(6, 111, 19.9), on(6, 103, 16.6), on(6, 95), on(6, 80), on(6, 64), on(6, 54), lf(19.5, 46, 4), lf(34, 43, 13), lf(60, 44, 30), bf(83, 38, 14), bf(94, 30, 18), bf(98, 20, 18), bf(95.5, 11.5, 17), bf(89, 9, 17), bf(80, 9, 17)])
    tube("c_pwr", [bf(-70, 7.0, 17.6), bf(-80, 5, 17), bf(-91, -8, 13), bf(-90, -28, 2), lf(-62, -46, 14), lf(-32, -58, 4), lf(-17.6, -72, 1), lf(-16.1, -86, .5), lf(-16.1, -118, .5), lf(-17.5, -131, .5), lf(-20.5, -146, .5), lf(-20.5, -172, .5), lf(-18.5, -190, 0), lf(-18, -230, 0)], 1.9)
    for i, y in enumerate((100, 56)): S.add("tie%d" % i, "legtie", LEG @ T(0, y, 0) @ Rx(90))
    S.add("tie9", "legtie_p", LEG @ T(0, -94, 0) @ Rx(90))


HB = (.5, -102.4, 127.15)                   # дно заднего приёмника ручки под серединой башмака (real/handle.cpp)
def cables_handle(S, L="nikon"):
    """оба кабеля моторов — перед блоком поверх ручки на сторону разъёмов, вниз по лицу передней стойки клетки под стяжками, ЗУМ — под планкой на другую сторону; питание — по задней стойке. Справа — мост и крышка карты памяти, там кабелей нет"""
    z, f = _exits(L); V = lambda *q: [Vector(p) for p in q]; tube = lambda n, p, r=2.25: S.tube(n, p, r, "cable", rough=.55)
    tube("c_zoom", [z[0], z[1]] + V((71, 60, -75), (66, 48, -83), (46, 32, -85), (20, 24, -84.5), (-12, 21, -84), (-40, 18, -83), (-62, 11, -78), (-75, 1, -66), (-78, -7, -50), (-76.35, -9.3, -37), (-76.35, -9.7, -28), (-76.35, -9.7, 12), (-76.35, -9.7, 22), (-80, -8, 38), (-87, -14, 56), (-91, -30, 78), (-88, -47, 102), (-76, -58, 121), (-52, -63, 131.5), (-26, -64.5, 134.2), (.5, -64.5, 133.3), (30, -64.5, 135), (62, -64.5, 139), (92, -67, 145), (105, -78, 150), (107, -94, 152), (102, -107, 152), (92, -111.4, 152.05), (80.5, -111.4, 152.05)))
    tube("c_foc", [f[0], f[1]] + V((-71, 22, -68), (-73.5, 12, -62), (-73, 0, -52), (-71.75, -9.1, -37), (-71.75, -9.7, -28), (-71.75, -9.7, 12), (-71.75, -9.7, 22), (-74.5, -7.5, 39), (-80.5, -12, 58), (-84, -29, 80), (-81, -48, 103), (-70, -61, 119.5), (-50, -67.5, 129.5), (-26, -69.6, 133.6), (.5, -69.6, 133.3), (30, -69.6, 135), (60, -69.6, 139.5), (86, -71.5, 146), (97, -79, 150.5), (98.5, -87, 152), (93, -93, 152.05), (87, -93.4, 152.05), (80.5, -93.4, 152.05)))
    tube("c_pwr", V((-69.5, -95.4, 152.65), (-79, -95.4, 151.5), (-88.5, -94.5, 143), (-92, -91, 124), (-91, -84, 94), (-86.5, -73, 66), (-81, -62, 44), (-79.75, -58.9, 28), (-79.75, -61.2, 12), (-79.75, -66.7, -28), (-79.75, -69.5, -46), (-81.5, -73, -64), (-83, -77, -110)), 1.9)
    for i, h in enumerate((12, -28)): S.add("tie%d" % i, "posttie_r", T(-74.05, -17.85, h)); S.add("tie%d" % (i + 2), "posttie_l", T(-74.05, -61.2 - (12 - h) * .1375, h) @ Rx(-7.8))


def gear(S, L="nikon", cage=True, camera=True, handle=True, head=True, stand=True, lens=True):
    """съёмочная техника: точные модели real/*.cpp → mesh/*.fzm; камера — y = 0 на байонете, он на 3 мм впереди клетки"""
    if camera: S.real("camera", "camera", T(0, 3, 0))
    if cage: S.real("cage", "cage")
    if handle: S.real("handle", "handle")
    if lens: S.real("lens", L)
    if head: S.real("head", "head")
    if stand: S.real("stand", "stand")
