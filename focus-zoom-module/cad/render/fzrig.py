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


def rail(S, scr=True, mesh="rail", ex=0):
    S.add("rail", mesh, T(0, ex, 0), fdm=FZ)
    if scr:
        for i, x in enumerate((-14, 14)): S.add("m4c%d" % i, "m4x10_csk", T(x, 5.5 + 2.2 * ex, -53.3) @ Rx(-90))
        for i, x in enumerate((41.4, -44.9)): S.add("qw%d" % i, "washer_m6", T(x, 6 + 1.6 * ex, -51.3) @ Rx(-90)); S.add("q%d" % i, "q20_low", T(x, 7.6 + 2.2 * ex, -51.3) @ Rx(-90))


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


# ---------------------------------------------------------------- стойка: ножка 330°, блок на 150 мм ниже её верха
Z0 = -61.7; SPZ = Z0 - 80; LT = SPZ - 16; LSP = 22; AZ = 330
ltop = lambda az: Vector((42 * cd(az), -40 + 42 * sd(az), LT)); ldir = lambda az: Vector((sd(LSP) * cd(az), sd(LSP) * sd(az), -cd(LSP))); lout = lambda az: Vector((cd(LSP) * cd(az), cd(LSP) * sd(az), sd(LSP))); ltan = lambda az: Vector((-sd(az), cd(az), 0))
LP = ltop(AZ) + 150 * ldir(AZ); LX, LY, LZ = ltan(AZ), -ldir(AZ), lout(AZ)
LEG = Matrix(((LX.x, LY.x, LZ.x, LP.x), (LX.y, LY.y, LZ.y, LP.y), (LX.z, LY.z, LZ.z, LP.z), (0, 0, 0, 1))); BZ = ZB(28) + 1; BOXLEG = LEG @ T(0, 0, BZ)
lf = lambda x, y, z: Vector(P(LEG, (x, y, z))); bf = lambda x, y, z: Vector(P(BOXLEG, (x, y, z)))


def _exits(L): return [(Vector(P(M, (0, -20, -21.8))), Vector(P(M, (0, -34, -21.8)))) for M in (unitM(th, ringD(id, rim), yr, rev) for w, mesh, id, rim, yr, rev, th in LENS[L])]


def cables_leg(S, L="nikon"):
    """от моторов — свободная петля у головы, дальше оба кабеля лежат на ножке под стяжками и уходят к разъёмам"""
    z, f = _exits(L); V = Vector; on = lambda a, y, r=16.42: lf(r * cd(a), y, r * sd(a))
    S.tube("c_zoom", [z[0], z[1], V((75, 58, -78)), V((71, 42, -94)), V((62, 18, -101)), V((61, -6, -106)), V((67, -28, -115)), V((70.5, -45, -128)), V((66.5, -57, -143)), lf(20, 142, 13), on(6, 128, 18.4), on(6, 112), on(6, 96), on(6, 80), on(6, 64), on(6, 50), lf(17.4, 42, 3), lf(33, 35.5, 13), lf(62, 34, 28), bf(86, 31, 11), bf(101, 20, 16), bf(105, 5, 17), bf(99, -6.6, 17), bf(90, -9, 17), bf(80, -9, 17)], 2.25, "cable", rough=.55)
    S.tube("c_foc", [f[0], f[1], V((-73, 24, -76)), V((-66, 16, -91)), V((-42, 12, -99)), V((-10, 13, -101)), V((22, 12, -102)), V((46, -2, -107)), V((60, -24, -116)), V((64.5, -42, -129)), V((62, -54.5, -144)), lf(17, 143, 18), on(23.5, 128, 18.4), on(23.5, 112), on(23.5, 96), on(23.5, 80), on(23.5, 64), on(23.5, 50), lf(17, 43, 9), lf(31, 39.5, 19), lf(60, 40, 34), bf(84, 37.5, 16), bf(97, 29, 18), bf(101, 18, 17.5), bf(96.5, 10.4, 17), bf(89, 9, 17), bf(80, 9, 17)], 2.25, "cable", rough=.55)
    S.tube("c_pwr", [bf(-70, 7.0, 17.6), bf(-80, 5, 17), bf(-91, -8, 13), bf(-90, -28, 2), lf(-62, -46, 14), lf(-32, -58, 4), lf(-17.6, -72, 1), lf(-16.1, -86, .5), lf(-16.1, -118, .5), lf(-16.1, -180, .5)], 1.9, "cable", rough=.55)
    for i, y in enumerate((104, 56)): S.add("tie%d" % i, "legtie", LEG @ T(0, y, 0) @ Rx(90))
    S.add("tie9", "legtie_p", LEG @ T(0, -94, 0) @ Rx(90))


HB = (21, -81, 127.3)                       # верх ручки у заднего приёмника
def cables_handle(S, L="nikon"):
    """вниз по задней стойке клетки под стяжками, дальше под клеткой к моторам; питание — по левой стойке"""
    z, f = _exits(L); V = lambda *q: [Vector(p) for p in q]
    S.tube("c_zoom", [z[0], z[1]] + V((76.5, 61, -77), (91, 47, -83), (105, 16, -78), (114, -18, -74), (120, -46, -69), (123.2, -63, -55), (121.45, -72.6, -36), (121.35, -72.6, -14), (121.35, -72.6, 14), (121.6, -76.1, 38), (122.2, -79, 60), (123, -83, 96), (121.5, -87, 126), (116, -89.6, 145), (109, -90, 151.6), (101, -90, 152.2)), 2.25, "cable", rough=.55)
    S.tube("c_foc", [f[0], f[1]] + V((-74, 24, -75), (-70, 8, -79), (-52, -7, -72), (-20, -12, -68), (30, -12, -68), (74, -15, -69), (102, -28, -69), (117.5, -45, -63.5), (123, -57, -52), (121.45, -67.4, -36), (121.35, -67.4, -14), (121.35, -67.4, 14), (121.6, -63.9, 38), (122.8, -64.5, 60), (124, -67, 96), (122.5, -70, 126), (117, -71.8, 145), (109, -72, 151.6), (101, -72, 152.2)), 2.25, "cable", rough=.55)
    S.tube("c_pwr", V((-49, -74, 152.8), (-59, -74, 152.4), (-70, -74, 146), (-77.5, -74.6, 128), (-80, -75.2, 92), (-79.1, -75.5, 56), (-78.95, -75.5, 34), (-78.95, -75.5, 0), (-78.95, -75.5, -40), (-79.2, -75.6, -62), (-80, -77, -110)), 1.9, "cable", rough=.55)
    for i, h in enumerate((12, -28)): S.add("tie%d" % i, "posttie_r", T(115, -70, h)); S.add("tie%d" % (i + 2), "posttie_l", T(-73, -70, h))


def gear(S, L="nikon", cage=True, camera=True, handle=True, head=True, stand=True, lens=True):
    if camera: S.add("camera", "camera")
    if cage: S.add("cage", "cage")
    if handle: S.add("handle", "handle")
    if lens: S.add("lens", L)
    if head: S.add("head", "head")
    if stand: S.add("stand", "stand")
