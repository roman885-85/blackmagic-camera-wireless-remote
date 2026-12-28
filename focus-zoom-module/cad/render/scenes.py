# FZ-1 · все картинки проекта. Запуск: Blender -b --factory-startup --python scenes.py -- [-q] [-t потоков] имена… (без имён — все)
import sys, os; sys.dont_write_bytecode = True; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from fzlib import *; import fzbox as B, fzrig as R, screen as Q
AV = sys.argv[sys.argv.index("--") + 1:]; QUICK = "-q" in AV; TH = int(AV[AV.index("-t") + 1]) if "-t" in AV else 14; NAMES = [a for i, a in enumerate(AV) if not a.startswith("-") and (i == 0 or AV[i - 1] != "-t")]
SCN = {}
def sc(name, smp=56, **kw):
    def d(f): SCN[name] = (f, smp, kw); return f
    return d
px = lambda rows: np.array(Q.screen(rows), np.float32); FZ, FD, FY = (0, 0, 1, .2), (0, 0, -1, .2), (0, 1, 0, .2)
I4 = Matrix()


def box(S, plugs=False, screen=Q.MAIN, inner=True, W=None):
    n = len(S.objs); B.base(S); S.add("paint", "paint", lines=False); B.panel(S); B.knob(S); B.oled(S, screen=px(screen)); B.connectors(S); B.hardware(S, lidz=0, pcbz=None, ins=False)
    if inner: B.perfboard(S)
    if plugs: B.plugs(S)
    if W is not None:
        for _i, ob, _l in S.objs[n:]: ob.matrix_world = Matrix.Scale(SC, 4) @ W @ Matrix.Scale(1 / SC, 4) @ ob.matrix_world


def inside(S, wires=True, screws=True, ins=True, oledw=False, base="base"):
    B.base(S) if base == "base" else S.add("base", base, fdm=FZ); S.add("paint", "paint", lines=False); B.perfboard(S); B.mp1584(S); B.nrf(S); B.connectors(S); B.hardware(S, lidz=None, pcbz=0 if screws else None, ins=ins)
    if wires: B.wires(S, oledw=oledw)


# ================================================================ блок управления
@sc("control-box")
def _(S): box(S); S.view(30, 38, floor=True)
@sc("control-box-back")
def _(S): box(S); S.view(-42, 30, floor=True)
@sc("box-top")
def _(S): box(S); S.view(0, 90, ortho=True)
@sc("box-end-left")
def _(S): box(S); S.view(-90, 0, ortho=True, long=1400)
@sc("box-end-right")
def _(S): box(S); S.view(90, 0, ortho=True, long=1400)
@sc("box-front")
def _(S): box(S); S.view(0, 0, ortho=True, long=1600)
@sc("box-bottom")
def _(S): box(S); S.add("ib0", "insert_m3", T(0, -13, .2)); S.add("ib1", "insert_m3", T(0, 13, .2)); S.view(24, -42, key=1.15, env=1.25, flip="below", fill=.35)
@sc("control-box-inside")
def _(S): inside(S); S.view(-26, 50, floor=True)
@sc("box-layout")
def _(S): inside(S); S.view(0, 90, ortho=True, long=2000, key=1.15)
@sc("box-floor")
def _(S): B.base(S); S.add("paint", "paint", lines=False); B.mp1584(S); B.nrf(S); B.connectors(S); B.hardware(S, lidz=None, pcbz=None); S.view(0, 90, ortho=True, long=2000, key=1.15)
@sc("control-box-board")
def _(S): B.perfboard(S); B.mp1584(S); B.nrf(S); B.connectors(S); B.wires(S, oledw=False); S.view(0, 90, ortho=True, long=2000)
@sc("board-top")
def _(S): B.perfboard(S); S.view(0, 90, ortho=True, long=2600, margin=.01)
@sc("board-3d")
def _(S): B.perfboard(S); S.view(-24, 42, floor=True)


@sc("box-section")
def _(S):                                                                       # продольный разрез по оси блока: слои по высоте
    for n, m, f in (("base", "base_c", FZ), ("lid", "lid_c", FD), ("frame", "frame_c", FD), ("dial", "dial_c", FD)): S.add(n, m, fdm=f)
    S.add("knob", "knob_c", T(*B.EC, B.KZ), mat=None, fdm=(0, 0, 1, .16)); S.add("button1", "button", T(*B.EC, 0), fdm=(0, 0, 1, .12)); B.oled(S); B.perfboard(S); B.mp1584(S); B.nrf(S); B.connectors(S); B.wires(S, oledw=True)
    S.add("nut_q", "nut_q", T(0, 0, 2.45)); [S.add("scr_pcb%d" % i, "m3x6_btn", T(*p, B.PCB_TOP)) for i, p in enumerate(B.SCR[:2])]; [S.add("ins%d" % i, "insert_m3", T(*p, B.PCB_Z - 5.9)) for i, p in enumerate(B.SCR[:2])]
    [S.add("scr_mod%d" % i, "m3x6_cap", T(*p, B.MODT - 1.6) @ Rx(180)) for i, p in enumerate(B.MH) if p[1] > 0]; S.view(0, 0, ortho=True, long=2200, key=1.0, env=1.3, fill=1.0)
@sc("box-section-screw")
def _(S):                                                                       # разрез по винту M3 × 25: потайная головка в дне, колонна, вставка в бобышке крышки
    for n, m, f in (("base", "base_s", FZ), ("lid", "lid_s", FD), ("frame", "frame_s", FD)): S.add(n, m, fdm=f)
    p = B.POSTS[0]; S.add("scr", "m3x25_csk", T(*p, B.SEAT) @ Rx(180)); S.add("ins", "insert_m3", T(*p, B.INS + 5.7) @ Rx(180)); S.view(0, 0, ortho=True, long=1500, key=1.0, env=1.3, fill=1.0)
@sc("box-section-hook")
def _(S):                                                                       # разрез вдоль борта, по зацепу длинной стороны
    for n, m, f in (("base", "base_h", FZ), ("lid", "lid_h", FD), ("frame", "frame_h", FD)): S.add(n, m, fdm=f)
    S.view(0, 0, ortho=True, long=1500, key=1.0, env=1.3, fill=1.0)
@sc("box-section-left")
def _(S):                                                                       # разрез по зацепу в левой торцевой стенке
    for n, m, f in (("base", "base_l", FZ), ("lid", "lid_l", FD), ("frame", "frame_l", FD)): S.add(n, m, fdm=f)
    S.view(0, 0, ortho=True, long=1500, key=1.0, env=1.3, fill=1.0)


def lid_in(S, ex=0, n=9):                                                       # крышка лицом вниз; n — сколько деталей уже вложено
    W = Rx(180); k = len(S.objs); B.lid(S); B.lid_inserts(S)
    if n > 0: B.frame(S, -ex * .35)
    if n > 1: B.dial(S, -ex * .75)
    if n > 2: B.buttons(S, -ex * 1.15)
    if n > 3: B.oled(S, -ex * 1.75); [S.add("scr_mod%d" % i, "m3x6_cap", T(*p, B.MODT - 1.6 - ex * 2.25) @ Rx(180)) for i, p in enumerate(B.MH)]
    for _i, ob, _l in S.objs[k:]: ob.matrix_world = Matrix.Scale(SC, 4) @ W @ Matrix.Scale(1 / SC, 4) @ ob.matrix_world
@sc("box-lid-inside")
def _(S): lid_in(S); S.view(-24, 46, floor=True)
@sc("box-lid-exploded")
def _(S): lid_in(S, 34); S.view(-26, 26)
for _n in (1, 2, 3):
    SCN["box-lid-step%d" % _n] = ((lambda k: lambda S: (lid_in(S, 14 if k < 3 else 0, k), S.view(-24, 46, floor=True, long=1300)))(_n), 48, {})


@sc("control-box-exploded")
def _(S):
    S.noglare = True; B.base(S); S.add("paint", "paint", lines=False); [S.add("ins_bot%d" % i, "insert_m3", T(0, 13 * s, -14)) for i, s in enumerate((-1, 1))]; [S.add("scr_lid%d" % i, "m3x25_csk", T(*p, B.SEAT - 32) @ Rx(180)) for i, p in enumerate(B.POSTS)]
    S.add("nut_q", "nut_q", T(0, 0, 44)); [S.add("ins_pcb%d" % i, "insert_m3", T(*p, 42)) for i, p in enumerate(B.SCR)]
    B.connectors(S, 26, 0); S.add("tape", "tape", T(19.6, -8.5, 45)); S.add("mp1584", "mp1584", T(19.6, -8.5, 51)); S.add("nrf", "nrf24", T(-16, 21, 44) @ Rx(90)); B.perfboard(S, 66); [S.add("scr_pcb%d" % i, "m3x6_btn", T(*p, 92)) for i, p in enumerate(B.SCR)]
    [S.add("scr_mod%d" % i, "m3x6_cap", T(*p, 112) @ Rx(180)) for i, p in enumerate(B.MH)]; B.oled(S, 104, px(Q.MAIN)); B.buttons(S, 128); B.dial(S, 140); B.lid_inserts(S, 126); B.frame(S, 152); B.lid(S, 166); S.objs = [q for q in S.objs]; B.knob(S, 184); S.view(28, 24, fov=13, long=2500)


@sc("control-box-print")
def _(S):
    S.add("base", "base", fdm=FZ); S.add("lid", "lid", T(0, 60, 34) @ Rx(180), fdm=FD); S.add("frame", "frame", T(0, -60, 0), fdm=FZ); S.add("dial", "dial", T(68 - B.EC[0], 64, 40) @ Rx(180), fdm=FD); S.add("knob", "knob", T(68, 34, 15) @ Rx(180), mat="1d1f22", fdm=(0, 0, 1, .16)); S.add("knob2", "knob_n", T(68, 12, 15) @ Rx(180), mat="1d1f22", fdm=(0, 0, 1, .16)); [S.add("button%d" % i, "button", T(68, -48 - 16 * i, 0), fdm=(0, 0, 1, .12)) for i in range(2)]
    bpy.context.view_layer.update(); [setattr(o, "location", o.location + Vector((0, 0, -min((o.matrix_world @ v.co).z for v in o.data.vertices)))) for i, o, l in S.objs]; S.bed(-58, -96, 92, 96); S.view(-22, 48, floor=True)


# ---- шаги сборки блока
@sc("box-step1", 48)
def _(S): B.base(S); S.add("paint", "paint", lines=False); [S.add("ins_pcb%d" % i, "insert_m3", T(*p, B.PCB_Z - 5.9)) for i, p in enumerate(B.SCR)]; S.add("nut_q", "nut_q", T(0, 0, 2.45)); [S.add("ins_bot%d" % i, "insert_m3", T(0, 13 * s, .2)) for i, s in enumerate((-1, 1))]; S.view(-24, 52, floor=True, long=1500)
@sc("box-step2", 48)
def _(S):                                                                       # плата собрана вне корпуса: к ней на проводах — питание, радио, экран
    B.perfboard(S); W1 = T(62, -8, 4); S.add("mp1584", "mp1584", W1); W2 = T(-22, 40, 2) ; S.add("nrf", "nrf24", W2 @ Rz(0)); W3 = T(-14, 78, 8) @ Rz(0); S.add("oled", "oled", W3 @ T(0, 0, 0))
    for i in range(7): p = B.gxy(9 + i, 11); q = P(W2, (1.555 + 1.27 * i, .2, .5)); S.tube("wn%d" % i, [(p[0], p[1], B.PCB_TOP - .5), (p[0], p[1] + .4, B.PCB_TOP + 1.8), ((p[0] + q[0]) / 2, 27 + i * .4, 9 + i * .5), (q[0], q[1] - 3, 3.4), q], .45, B.NC[i])
    for i in range(9): p = B.gxy(6 + i, 12); q = P(W3, (-19.9 + 2.54 * i, 15.45, -3)); s = -19.9 + 2.54 * i; S.tube("wo%d" % i, [(p[0], p[1], B.PCB_TOP - .5), (p[0], p[1] + .6, B.PCB_TOP + 2.4), (p[0] - 6 - i * .5, 30, 14 + i * .6), (-58 + i * 1.6, 60, 9 + i * .5), (-50 + i * 1.8, 92 + i * 1.2, 6), (q[0], q[1] + 4 + i * .2, 5), (q[0], q[1], q[2] + .4)], .55, B.OC[i])
    Qx = [B.gxy(24, 3), B.gxy(24, 9), B.gxy(25, 6), B.gxy(26, 6)]
    for i in range(4): q = P(W1, (1.5 if i < 2 else 20.5, 1.5 if i % 2 == 0 else 15.5, 1.7)); p = Qx[i]; S.tube("wm%d" % i, [(p[0], p[1], B.PCB_TOP + .3), (p[0] + .5, p[1], B.PCB_Z - 1.6), (p[0] + 12, p[1] * .6 + (i - 1.5) * 1.4, 6 + i * .5), (q[0] - (6 if i < 2 else 3), q[1] + (1.5 if i > 1 else 0), 7.5 + i * .5), (q[0], q[1], q[2] + .2)], .6, "black" if i % 2 == 0 else ("red" if i == 1 else "orange"))
    S.view(-16, 50, floor=True, long=1700)
@sc("box-step3", 48)
def _(S): B.base(S); S.add("paint", "paint", lines=False); B.mp1584(S); B.hardware(S, pcbz=22, ins=True); B.perfboard(S, 0); S.view(-24, 48, floor=True, long=1500)
@sc("box-step4", 48)
def _(S): inside(S, wires=False); S.objs = [q for q in S.objs if not q[0].startswith(("gx", "dc")) or bpy.data.objects.remove(q[1])]; S.move("nrf", T(-16, 21, 10.2 + 24) @ Rx(90)); S.view(-14, 40, floor=True, long=1500)
@sc("box-step5", 48)
def _(S):
    inside(S, wires=True); S.move("gx_z", T(46 + 22, -9, 17) @ Ry(90) @ Rz(30)); S.objs = [q for q in S.objs if not (q[0].startswith("w_gx1") and not bpy.data.objects.remove(q[1]))]; S.view(38, 42, floor=True, long=1500)
@sc("box-step7", 48)
def _(S):
    B.base(S); S.add("paint", "paint", lines=False); B.connectors(S); B.perfboard(S); B.nrf(S); B.hardware(S, lidz=30, pcbz=0); B.panel(S, 24); B.lid_inserts(S, 24); B.oled(S, 24, px(Q.MAIN)); B.knob(S, 46)
    for i in range(9): x = B.MX - 19.9 + i * 2.54; p = B.gxy(6 + i, 12); S.tube("w%d" % i, [(x, 15.45, 42.5), (x, 15.2, 40), (x - 1.5, 10 - (i % 3), 33), (p[0] - .6, p[1] - 1.6, 21), (p[0], p[1], B.PCB_TOP - .3)], .55, B.OC[i])
    S.view(28, 14, long=1500)


# ================================================================ плата снизу: настоящие соединения (списки — docs/sborka/board_net.py)
def netwires():
    import re; src = open(os.path.join(os.environ.get("FZ_DOCS", os.path.join(HERE, "..", "..", "docs", "sborka")), "board_net.py"), encoding="utf-8").read(); g = dict(C12="#c22018", C12IN="#e8730c", C5="#e0a010", C33="#7a4fb0", CG="#1a1a1c", MOT_A="#1f66b0", MOT_B="#2a8f35", STP="#2f78d8", ENC="#7a4a38", SPI="#7040c8", UART="#1390a6", UI="#cc2f78", SNS="#7d8186"); d = {}
    for n in ("POWER", "SIGNAL"): a = src.index(n + " = ["); b = src.index("\n]", a) + 2; exec(src[a:b], g, d)
    return d["POWER"], d["SIGNAL"]
def underwires(S, grps, k=0):
    for grp, r, h0 in grps:
        for col, _w, pairs, _t in grp:
            for (a, b) in pairs:
                p, q = B.gxy(*a), B.gxy(*b); d = math.hypot(q[0] - p[0], q[1] - p[1]) or 1; ux, uy = (q[0] - p[0]) / d, (q[1] - p[1]) / d; h = B.PCB_Z - h0 - (k % 5) * .22 * (1 if r < .5 else .7); e = min(1.6, d * .3); off = ((k * 7) % 5 - 2) * .10
                if r > .5 and d < 11: off = 0
                nx, ny = -uy * off * 3, ux * off * 3; S.tube("n%d" % k, [(p[0], p[1], B.PCB_Z - .1), (p[0], p[1], B.PCB_Z - .5), (p[0] + ux * e + nx, p[1] + uy * e + ny, h), (q[0] - ux * e + nx, q[1] - uy * e + ny, h), (q[0], q[1], B.PCB_Z - .5), (q[0], q[1], B.PCB_Z - .1)], r, col, spline=True, lines=True); k += 1
def pins(S, grps=()):                                                           # пайка: ножки модулей и деталей + концы проводов
    q = {(round(x, 1), round(y, 1)) for x, y in B.NANO_PINS + B.TMC_PINS + B.CAP_PINS + B.RES_PINS} | {tuple(round(v, 1) for v in B.gxy(*e)) for g in grps for _c, _w, pp, _t in g for ab in pp for e in ab}; B.joints(S, "joint", sorted(q))
def under(S): S.view(0, -90, ortho=True, long=2600, margin=.01, key=1.2, env=1.2)
@sc("board-bottom", 48)
def _(S): B.perfboard(S); pw, sg = netwires(); underwires(S, ((pw, .55, .85), (sg, .34, 1.75))); pins(S, (pw, sg)); under(S)
@sc("board-power", 48)
def _(S): B.perfboard(S); underwires(S, ((netwires()[0], .55, .85),)); pins(S, (netwires()[0],)); under(S)
@sc("board-signal", 48)
def _(S): B.perfboard(S); underwires(S, ((netwires()[1], .34, .85),)); pins(S, (netwires()[1],)); under(S)
@sc("board-bare", 48)
def _(S): B.perfboard(S); pins(S); under(S)


# ================================================================ блок мотора
AX = Matrix(((0, 0, 1, 0), (1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 0, 1)))           # ось мотора — вправо, кабель — вниз
@sc("motor-unit")
def _(S): R.unit(S, "", AX, "ФОКУС", hw=False, capscr=8, tail=22); S.view(42, 22, floor=False, long=1500)
@sc("motor-unit-back")
def _(S): R.unit(S, "", AX, "ФОКУС", hw=False, capscr=8, tail=22); S.view(-48, 20, long=1500)
@sc("motor-unit-zoom")
def _(S): R.unit(S, "", AX, "ЗУМ", hw=False, capscr=8, tail=22); S.view(-48, 20, long=1500)


@sc("motor-unit-exploded")
def _(S):
    M = AX; S.add("body", "mbody", M, fdm=FZ); S.add("pinion", "pinion", M @ T(0, 8, 14.5 + 13) @ Mir(z=-1), fdm=FZ); S.add("motor", "motor", M @ T(0, 0, -58))
    for i, s in enumerate((-1, 1)): S.add("ins_f%d" % i, "insert_m3", M @ T(s * 17.5, 0, -40)); S.add("ins_b%d" % i, "insert_m3", M @ T(s * 20, 10, -40)); S.add("ear%d" % i, "m3x6_cap", M @ T(s * 17.5, 0, -74) @ Rx(180)); S.add("cscr%d" % i, "m3x8_cap", M @ T(s * 20, 10, -126) @ Rx(180))
    S.add("capi", "mins_f", M @ T(0, 0, -29 - 70), fdm=FZ); S.add("cap", "mcapb_f", M @ T(0, 0, -29 - 86), fdm=FZ); S.view(34, 24, fov=13, long=2200)


@sc("motor-unit-cut")
def _(S):                                                                       # корпус и крышка разрезаны по оси: мотор, провода, стяжка внутри
    M = AX @ Mir(x=1); S.add("body", "mbody_c", M, fdm=FZ); S.add("cap", "mcap_c", M @ T(0, 0, -29), fdm=FZ); S.add("motor", "motor", M @ T(0, 0, -.05)); R.motor_wires(S, "", M, 13); S.add("pinion", "pinion", M @ T(0, 8, 14.5) @ Mir(z=-1), fdm=FZ)
    S.add("ins_f", "insert_m3", M @ T(-17.5, 0, .1)); S.add("ear", "m3x6_cap", M @ T(-17.5, 0, -.85) @ Rx(180)); S.view(180, 0, ortho=True, long=1700, key=1.0, env=1.3, fill=1.0)
@sc("motor-unit-cut3d")
def _(S):
    M = AX; S.add("body", "mbody_c", M, fdm=FZ); S.add("cap", "mcap_c", M @ T(0, 0, -29), fdm=FZ); S.add("motor", "motor", M @ T(0, 0, -.05)); R.motor_wires(S, "", M, 13); S.add("pinion", "pinion", M @ T(0, 8, 14.5) @ Mir(z=-1), fdm=FZ)
    S.add("ins_f", "insert_m3", M @ T(-17.5, 0, .1)); S.add("ear", "m3x6_cap", M @ T(-17.5, 0, -.85) @ Rx(180)); S.view(150, 26, long=1600, fill=.5)


UP = Rx(180) @ T(0, 0, -7)                                                       # корпус лицом на столе, открытой стороной вверх
def mstep(S, n):
    M = UP; S.add("body", "mbody", M, fdm=FZ); h = 26 if n == 1 else 0
    for i, s in enumerate((-1, 1)): S.add("ins_f%d" % i, "insert_m3", M @ T(s * 17.5, 0, .1 - (40 if n == 1 else 0))); S.add("ins_b%d" % i, "insert_m3", M @ T(s * 20, 10, -24.9 - (14 if n == 1 else 0)))
    if n == 2: S.add("motor", "motor", M @ T(0, 0, -44)); R.motor_wires(S, "", M @ T(0, 0, -44), 26)
    if n >= 3: S.add("motor", "motor", M @ T(0, 0, -.05)); R.motor_wires(S, "", M, 26); [S.add("ear%d" % i, "m3x6_cap", M @ T(s * 17.5, 0, -.85 - (44 if n == 3 else 0)) @ Rx(180)) for i, s in enumerate((-1, 1))]
    if n == 4: S.add("capi", "mins_f", M @ T(0, 0, -29 - 14), fdm=FZ); S.add("cap", "mcapb_f", M @ T(0, 0, -29 - 27), fdm=FZ); [S.add("cscr%d" % i, "m3x8_cap", M @ T(s * 20, 10, -26.6 - 38) @ Rx(180)) for i, s in enumerate((-1, 1))]
for _n in (1, 2, 3, 4):
    SCN["motor-step%d" % _n] = ((lambda k: lambda S: (mstep(S, k), S.view(150, 42, floor=0, long=1300)))(_n), 48, {})
@sc("motor-step5", 48)
def _(S): R.unit(S, "", AX, "ФОКУС", hw=False, capscr=8, tail=22, pin=False); S.add("pinion", "pinion", AX @ T(0, 8, 14.5 + 20) @ Mir(z=-1), fdm=FZ); S.view(46, 22, long=1300)
@sc("motor-28byj")
def _(S): S.add("motor", "motor", AX); S.view(40, 24, long=1300)


@sc("motor-unit-print")
def _(S): S.add("body", "mbody", Rx(180) @ T(0, 0, -7), fdm=FZ); S.add("capf", "mcapb_f", T(54, 2, 0), fdm=FZ); S.add("capz", "mcapb_z", T(108, 2, 0), fdm=FZ); S.add("capif", "mins_f", T(54, -50, 4) @ Rx(180), fdm=FZ); S.add("capiz", "mins_z", T(108, -50, 4) @ Rx(180), fdm=FZ); [S.add("pin%d" % i, "pinion", T(-12 + 26 * i, -50, 0), fdm=(0, 0, 1, .12)) for i in range(2)]; S.bed(-34, -82, 142, 36); S.view(-20, 46, floor=True)
@sc("pinion-28byj48")
def _(S): S.add("pinion", "pinion", fdm=(0, 0, 1, .12)); S.view(-24, 48, floor=True, long=1300)
@sc("motor-test")
def _(S): S.add("ms", "mslice", fdm=FZ); S.bed(-34, -34, 34, 34); S.view(-22, 44, floor=True, long=1200)


# ================================================================ планка, кольца, объективы
def rig(S, L="nikon", cam=False, cage=False, uni=False, tail=24):
    R.gear(S, L, cage=cage, camera=cam, handle=False, head=False, stand=False); R.kit(S, L, ring=not uni, tail=tail, cable=True)
@sc("rail-assembly", 64)
def _(S): rig(S, cam=True, cage=True); S.view(148, 14, floor=False, key=1.2, env=1.2)
@sc("rail-nikon")
def _(S): rig(S); S.view(150, 16, key=1.1, env=1.15)
@sc("rail-side")
def _(S): rig(S, cam=True, cage=True); S.view(90, 0, ortho=True, long=2000, key=1.2, env=1.4, fill=.45)
@sc("rail-front")
def _(S): rig(S, cam=True, cage=True); S.view(180, 0, ortho=True, long=1900, key=1.2, env=1.4, fill=.35)
@sc("rail-below")
def _(S): rig(S, cage=True); S.view(180, -90, ortho=True, long=1800, roll=(0, 1, 0), key=1.0, env=1.3, flip="below", fill=.5)
@sc("rail-lumix", 64)
def _(S): rig(S, "lumix", cam=True, cage=True); S.view(148, 14, key=1.2, env=1.2)
@sc("rail-lumix-side")
def _(S): rig(S, "lumix", cam=True, cage=True); S.view(90, 0, ortho=True, long=2000, key=1.2, env=1.3)
@sc("rail-oly", 64)
def _(S): rig(S, "olympus", cam=True, cage=True); S.view(148, 14, key=1.2, env=1.2)
@sc("rail-oly-side")
def _(S): rig(S, "olympus", cam=True, cage=True); S.view(90, 0, ortho=True, long=2000, key=1.2, env=1.3)


@sc("rail-uni", 64)
def _(S):                                                                       # Nikon на кольцах UNI: зум — на проставке, фокус — тонкое
    R.gear(S, "nikon", handle=False, head=False, stand=False); R.rail(S)
    for (w, mesh, id_, rim, yr, rev, th), n, rr, bs in zip(R.LENS["nikon"], ("z_", "f_"), (7, 3), (("us_z", "ub_z"), ("ub_f",))):
        D = 72 / 2 + 1 + rr + 1.25 * .8 + .8 * 18 / 2; R.unit(S, n, R.unitM(th, D, yr, rev), w, hw=False, tail=24); R.arm(S, n, th > -90, yr, rev, D, th)
        for k, b in enumerate(bs): S.add(n + "uni%d" % k, b, T(0, yr - 3, 0) @ Rx(-90), fdm=FZ)
    S.view(148, 14, key=1.2, env=1.2)


@sc("rail-exploded", 64)
def _(S):                                                                       # сторона зума разнесена, сторона фокуса собрана
    L = R.LENS["nikon"]; R.rail(S, scr=False); S.add("rail_ink", "rail_p", lines=False); S.real("cage", "cage", T(0, -46, 0)); R.rail_scr(S, 26, 14, 27)
    w, mesh, id_, rim, yr, rev, th = L[1]; D = R.ringD(id_, rim); R.unit(S, "f_", R.unitM(th, D, yr, rev), w, hw=False, tail=24); R.arm(S, "f_", False, yr, rev, D, th)
    w, mesh, id_, rim, yr, rev, th = L[0]; D = R.ringD(id_, rim); ux, uz = R.cd(th), R.sd(th); K = T(46, 0, -14); y0 = yr - 40.5 - R.ARM
    S.add("z_arm", "arm_r", K @ T(0, y0, 0), fdm=FY); R.unit(S, "z_", K @ T(0, 92, 0) @ R.unitM(th, D, yr, rev), w, hw=False, tail=24)
    u, v = (ux, uz), (-uz, ux)
    for i, k in enumerate((-1, 1)): S.add("z_m3l%d" % i, "m3x16_csk", K @ T((D - 2) * u[0] + k * 20 * v[0], y0 - 28, (D - 2) * u[1] + k * 20 * v[1]) @ Rx(90))
    for i, y in enumerate(R.npy(y0, 1)): S.add("z_m4w%d" % i, "washer_m4", K @ T(R.XW + 14, y, R.RW) @ Ry(90)); S.add("z_m4f%d" % i, "m4x20_cap", K @ T(R.XW + 38, y, R.RW) @ Ry(90)); S.add("z_m4n%d" % i, "nut_m4", T(6.79, y, R.RW + 25) @ Ry(90)); S.tube("ax_n%d" % i, [(8.2, y, R.RW + 20.5), (8.2, y, -60.6)], .25, "orange", spline=False); S.tube("ax_s%d" % i, [P(K, (R.XW + 38, y, R.RW)), P(K, (15.2, y, R.RW))], .25, "orange", spline=False)
    S.add("rz", "ring_nz", T(0, yr - 3 + 46, 14) @ Rx(-90), fdm=FZ); S.add("rf", "ring_nf", T(0, L[1][4] - 3, 0) @ Rx(-90), fdm=FZ); S.view(142, 22, fov=14, long=2200, key=1.1, env=1.15, skip=("cage",))


@sc("old-rail-exploded", 64)
def _(S):                                                                       # старий варіант: суцільні пази; у пазу — сталева смужка з двома різьбами M4 замість гайок, мотор — на M3 × 16 з циліндричною головкою
    L = R.LENS["nikon"]; S.add("rail", "o_rail", fdm=FZ); S.real("cage", "cage", T(0, -46, 0)); R.rail_scr(S, 26, 14, 27)
    w, mesh, id_, rim, yr, rev, th = L[1]; D = R.ringD(id_, rim); y0 = yr - 40.5 - R.ARM; u, v = (R.cd(th), R.sd(th)), (-R.sd(th), R.cd(th)); R.unit(S, "f_", R.unitM(th, D, yr, rev), w, hw=False, tail=24); S.add("f_arm", "o_arm_l", T(0, y0, 0), fdm=FY); S.add("f_strip", "strip_m4", T(-9.5, y0 + 13, R.RW) @ Ry(-90))
    for i, k in enumerate((-1, 1)): S.add("f_m3l%d" % i, "m3x16_cap", T((D - 2) * u[0] + k * 20 * v[0], y0, (D - 2) * u[1] + k * 20 * v[1]) @ Rx(90)); S.add("f_m4f%d" % i, "m4x20_cap", T(-29.05, y0 + 13 + 3 * k, R.RW) @ Ry(-90))
    w, mesh, id_, rim, yr, rev, th = L[0]; D = R.ringD(id_, rim); u, v = (R.cd(th), R.sd(th)), (-R.sd(th), R.cd(th)); K = T(46, 0, -14); y0 = yr - 40.5 - R.ARM; S.add("z_arm", "o_arm_r", K @ T(0, y0, 0), fdm=FY); R.unit(S, "z_", K @ T(0, 92, 0) @ R.unitM(th, D, yr, rev), w, hw=False, tail=24)
    for i, k in enumerate((-1, 1)):
        S.add("z_m3l%d" % i, "m3x16_cap", K @ T((D - 2) * u[0] + k * 20 * v[0], y0 - 28, (D - 2) * u[1] + k * 20 * v[1]) @ Rx(90)); y = y0 + 13 + 3 * k; S.add("z_m4f%d" % i, "m4x20_cap", K @ T(29 + 24, y, R.RW) @ Ry(90))
        S.tube("ax_s%d" % i, [P(K, (29 + 24, y, R.RW)), P(K, (15.2, y, R.RW))], .25, "orange", spline=False)
    S.add("z_strip", "strip_m4", T(9.5, 142, R.RW) @ Ry(90)); S.tube("ax_n", [(11, 131.5, R.RW), (11, 110.2, R.RW)], .25, "orange", spline=False)
    S.add("rz", "ring_nz", T(0, yr - 3 + 46, 14) @ Rx(-90), fdm=FZ); S.add("rf", "ring_nf", T(0, L[1][4] - 3, 0) @ Rx(-90), fdm=FZ); S.view(142, 22, fov=14, long=2200, key=1.1, env=1.15, skip=("cage",))


@sc("rail-joint", 64)
def _(S):                                                                       # вузол кронштейна: гайки — у гнізда зверху, лапа — полицею на планку, шайби й гвинти збоку
    w, mesh, id_, rim, yr, rev, th = R.LENS["nikon"][0]; y0 = yr - 40.5 - R.ARM; S.add("rail", "rail", fdm=FZ); S.add("rail_ink", "rail_p", lines=False); S.add("z_arm", "arm_r", T(34, y0, 0), fdm=FY)
    for i, y in enumerate(R.npy(y0, 1)):
        S.add("z_m4n%d" % i, "nut_m4", T(6.79, y, R.RW + 25) @ Ry(90)); S.add("z_m4w%d" % i, "washer_m4", T(R.XW + 34 + 14, y, R.RW) @ Ry(90)); S.add("z_m4f%d" % i, "m4x20_cap", T(R.XW + 34 + 38, y, R.RW) @ Ry(90))
        S.tube("ax_n%d" % i, [(8.2, y, R.RW + 20.5), (8.2, y, -60.6)], .22, "orange", spline=False); S.tube("ax_s%d" % i, [(R.XW + 34 + 38, y, R.RW), (15.2, y, R.RW)], .22, "orange", spline=False)
    S.view(124, 34, fov=14, long=1900, key=1.15, env=1.25)
@sc("rail-joint-cut", 64)
def _(S):                                                                       # той самий вузол складений, розріз через вісь гвинта; дивитися ззаду вперед
    S.add("rail", "rail_j", fdm=FZ); S.add("rail_ink", "rail_jp", lines=False); S.add("z_arm", "arm_j", T(0, 49.7, 0), fdm=FY); y = 64
    S.add("z_m4n0", "nut_m4", T(6.79, y, R.RW + .04) @ Ry(90)); S.add("z_m4w0", "washer_m4", T(R.XW, y, R.RW) @ Ry(90)); S.add("z_m4f0", "m4x20_cap", T(R.XW + .8, y, R.RW) @ Ry(90)); S.view(-20, 24, fov=12, long=1700, key=1.1, env=1.2)


# друковане кріплення кронштейнів (abs_fasteners.scad); кронштейн R під мотор ЗУМ на Nikon: гнізда 5 і 7
FX = (1, 0, 0, .12); AY0 = R.LENS["nikon"][0][4] - 40.5 - R.ARM; AYS = R.npy(AY0, 1)
def alock(S, dx=0, ds=0, dn=0, dc=0, rail=True, arm=True, comb=True, nut=True):  # dx — кронштейн від планки, ds і dn — шпильки й гайки ще далі назовні, dc — замок угору
    if rail: S.add("rail", "rail", fdm=FZ); S.add("rail_ink", "rail_p", lines=False)
    if arm: S.add("z_arm", "arm_r", T(dx, AY0, 0), fdm=FY); S.add("z_arm_ink", "arm_r_p", T(dx, AY0, 0), lines=False)
    if comb: S.add("acomb", "acomb", T(0, AYS[0], R.RW + dc), fdm=FX)
    for i, y in enumerate(AYS):
        S.add("astud%d" % i, "astud", T(dx + ds, y, R.RW), fdm=(0, 0, 1, .12))
        if nut: S.add("anut%d" % i, "anut", T(dx + dn, y, R.RW), fdm=FX)
@sc("arm-lock-joint", 64)
def _(S):                                                                       # усе окремо: куди що йде
    alock(S, 34, 28, 34, 24)
    for i, y in enumerate(AYS): S.tube("ax_n%d" % i, [(8.4, y, R.RW + 19), (8.4, y, -60.6)], .22, "orange", spline=False); S.tube("ax_s%d" % i, [(93, y, R.RW), (15.2, y, R.RW)], .22, "orange", spline=False)
    S.view(124, 34, fov=14, long=1900, key=1.15, env=1.25)
@sc("arm-lock-cut", 64)
def _(S):                                                                       # складене, розріз через вісь шпильки
    S.add("rail", "rail_j", fdm=FZ); S.add("rail_ink", "rail_jp", lines=False); S.add("z_arm", "arm_j", T(0, AY0, 0), fdm=FY); M = T(0, AYS[0], R.RW)
    S.add("astud0", "astud", M, fdm=(0, 0, 1, .12)); S.add("anut0", "anut_j", M, fdm=FX); S.add("acomb", "acomb_j", M, fdm=FX); S.view(-20, 24, fov=12, long=1700, key=1.1, env=1.2)
@sc("arm-lock-s1", 64)
def _(S):                                                                       # на столі: шпильки ззовні у прорізи, гайки — на різьбу
    alock(S, 0, 17, 32, rail=False, comb=False)
    for i, y in enumerate(AYS): S.tube("ax_s%d" % i, [(60, y, R.RW), (24, y, R.RW)], .22, "orange", spline=False)
    S.view(120, 24, fov=14, long=1900, key=1.15, env=1.25)
@sc("arm-lock-s2", 64)
def _(S):                                                                       # кронштейн до планки, замок — згори
    alock(S, 0, 0, 3.4, 20)
    for i, y in enumerate(AYS): S.tube("ax_n%d" % i, [(8.4, y, R.RW + 15), (8.4, y, -60.6)], .22, "orange", spline=False)
    S.view(124, 40, fov=14, long=1500, key=1.15, env=1.25)
@sc("arm-lock-s3", 64)
def _(S): alock(S); S.add("akey", "akey", T(0, AYS[1], R.RW) @ Rx(-60), fdm=FX); S.view(110, 28, fov=14, long=1500, key=1.15, env=1.25)          # ключ у гайці
@sc("arm-lock-parts", 64)
def _(S):                                                                       # чотири деталі так, як вони лежать на столі принтера
    S.add("astud", "astud", T(-30, 9, 0) @ T(-4.3, 0, 1.85), fdm=(0, 0, 1, .12)); S.add("anut", "anut", T(-17, -7, 0) @ Ry(-90) @ T(-25.05, 0, 0), fdm=FX)
    S.add("acomb", "acomb", T(12, 0, 0) @ Ry(90) @ T(-10, -10, -2), fdm=FX); S.add("akey", "akey", T(33, 4, 0) @ Ry(90) @ T(-34.75, 0, 8), fdm=FX); S.view(-16, 44, floor=True, long=1700)


@sc("rail-flange")
def _(S): S.real("cage", "cage"); R.rail(S); S.add("rail_ink", "rail_p", lines=False); S.view(158, 20, long=1800, key=1.15, env=1.2, skip=("cage",), margin=.10)
@sc("rail-flange-exploded")
def _(S): S.real("cage", "cage"); S.add("rail", "rail", T(0, 38, 0), fdm=FZ); S.add("rail_ink", "rail_p", T(0, 38, 0), lines=False); R.rail_scr(S, 66, 52, 66); S.view(156, 24, long=1800, key=1.15, env=1.2)
@sc("rail-print")
def _(S): S.add("rail", "rail", T(0, 0, 75), fdm=FZ); S.add("armr", "arm_r", T(17, 12, 0) @ Rx(90), fdm=FY); S.add("arml", "arm_l", T(-17, 12, 0) @ Rx(90), fdm=FY); bpy.context.view_layer.update(); [setattr(o, "location", o.location + Vector((0, 0, -min((o.matrix_world @ v.co).z for v in o.data.vertices)))) for i, o, l in S.objs]; V = S.points(); S.bed(V[:, 0].min() - 10, V[:, 1].min() - 10, V[:, 0].max() + 10, V[:, 1].max() + 10); S.view(-24, 40, floor=True)
def ink(S, p, right, M): S.add(p + "_ink", "arm_r_p" if right else "arm_l_p", M, lines=False)          # гравіювання, залите білою фарбою
@sc("arms", 64)                                                                   # кронштейни R і L ззаду, з боку камери: «R 9», «L 10» і шкала до осі об'єктива
def _(S): S.add("armr", "arm_r", T(4, 0, 0), fdm=FY); ink(S, "armr", True, T(4, 0, 0)); S.add("arml", "arm_l", T(-4, 0, 0), fdm=FY); ink(S, "arml", False, T(-4, 0, 0)); S.view(0, 8, fov=12, long=1700, key=1.2, env=1.25)
@sc("arm-scale", 64)
def _(S):                                                                       # блок мотора ЗУМ на кронштейні R, вигляд ззаду: середина головки M3 × 16 — на поділці 51,6 (Nikon)
    w, mesh, id_, rim, yr, rev, th = R.LENS["nikon"][0]; D = R.ringD(id_, rim); y0 = yr - 40.5 - R.ARM; R.unit(S, "z_", R.unitM(th, D, yr, rev), w, hw=False, tail=10); S.add("z_arm", "arm_r", T(0, y0, 0), fdm=FY); ink(S, "z_arm", True, T(0, y0, 0)); u, v = (R.cd(th), R.sd(th)), (-R.sd(th), R.cd(th))
    for i, k in enumerate((-1, 1)): S.add("z_m3l%d" % i, "m3x16_csk", T((D - 2) * u[0] + k * 20 * v[0], y0 + .4, (D - 2) * u[1] + k * 20 * v[1]) @ Rx(90))
    S.view(-10, 12, fov=12, long=1500, key=1.25, env=1.3)
@sc("rail-test")
def _(S): S.add("rt", "rail_test", T(0, 0, 75), fdm=FZ); S.bed(-66, -32, 66, 41); S.view(154, 34, floor=True, long=1300)
@sc("rings")
def _(S): [S.add(n, n, T(106 * (i // 2), -106 * (i % 2), 0), fdm=(0, 0, 1, .16)) for i, n in enumerate(("ring_nz", "ring_nf", "ring_lz", "ring_lf", "ring_oz", "ring_of"))]; S.view(0, 58, floor=True)


@sc("mesh-closeup")
def _(S):                                                                       # зацепление: кольцо зума Nikon и шестерня мотора
    S.add("ring", "ring_nz", fdm=(0, 0, 1, .16)); D = R.ringD(72.5, 7); z1 = R.ringZ(72.5, 7); S.add("pinion", "pinion", T(D, 0, 0) @ Rz(180 / 18 * 1 + 180), fdm=(0, 0, 1, .12)); S.camera((D - 7.2 - 5, -34, 62), (D - 7.2, 0, 4), 17); S.size = (1600, 1100); S.studio(40, 1.0, 1.0)
@sc("test-mesh-assembly")
def _(S): S.add("plate", "tm_plate", fdm=FZ); S.add("gear", "tm_gear", T(0, 0, 4) @ Rz(180 / 80), fdm=FZ); S.add("pin", "tm_pin", T(39.2, 0, 4) @ Rz(180), fdm=FZ); S.view(-24, 42, floor=True, long=1500)
@sc("test-mesh-kit")
def _(S): S.add("plate", "tm_plate", fdm=FZ); S.add("gear", "tm_gear", T(100, 0, 0), fdm=FZ); S.add("pin", "tm_pin", T(100, 46, 0), fdm=FZ); S.bed(-18, -42, 142, 62); S.view(-18, 46, floor=True, long=1500)


# ---- UNI
@sc("uni-print")
def _(S): S.add("ub", "uni_band", fdm=(0, 0, 1, .16)); S.add("us", "uni_spacer", fdm=(0, 0, 1, .16)); V = S.points(); S.bed(V[:, 0].min() - 9, V[:, 1].min() - 9, V[:, 0].max() + 9, V[:, 1].max() + 9); S.view(0, 56, floor=True, long=1600)
def cyl(S, oid, d, h, M, col, r=.5, **o):
    import bmesh; me = bpy.data.meshes.new(oid); bm = bmesh.new(); bmesh.ops.create_cone(bm, cap_ends=True, segments=160, radius1=d / 2, radius2=d / 2, depth=h); bm.to_mesh(me); bm.free(); me.polygons.foreach_set("use_smooth", np.ones(len(me.polygons), bool)); me.set_sharp_from_angle(angle=.5); me.materials.append(material(col, r=r, **o)); ob = bpy.data.objects.new(oid, me); S.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ M @ T(0, 0, h / 2); S.objs.append((oid, ob, True)); return ob
@sc("uni-on-lens")
def _(S):
    for x, bs, rr in ((-52, ("ub_t",), 3), (54, ("us_k", "ub_k"), 7)):
        cyl(S, "lens%d" % x, 72, 22, T(x, 0, -14), "#5c6066", .42); cyl(S, "rub%d" % x, 74, 7.2, T(x, 0, -.6), "#17181a", .8); [S.add(b, b, T(x, 0, 0), fdm=(0, 0, 1, .16)) for b in bs]; D = 37 + rr + 1 + 7.2; S.add("pin%d" % x, "pinion", T(x, -D, 0) @ Rz(90 + 10), fdm=(0, 0, 1, .12))
    S.view(0, 46, long=1700, key=1.15)
@sc("uni-joint")
def _(S): cyl(S, "lens", 74, 8, T(0, 0, -1), "#6b6f75", .5); S.add("band", "uj_band", fdm=(0, 0, 1, .16)); S.add("tongue", "uj_tongue", fdm=(0, 0, 1, .16)); S.camera((-6, -10, 110), (0, 39.5, 2), 17, up=(0, 1, 0)); S.size = (1700, 900); S.studio(45)


# ================================================================ крепления блока
@sc("clamp-on-leg")
def _(S):
    W = Rx(90); cyl(S, "leg", 28, 210, W @ T(0, 0, 0) @ Rx(90) @ T(0, 0, -105), "#2a2d33", .32, m=.2, coat=(.5, .12)); R.clamp(S, W); box(S, W=W @ T(0, 0, R.BZ), plugs=True); S.view(-34, 16, long=1700)
@sc("clamp-back")
def _(S):
    W = Rx(90); cyl(S, "leg", 28, 150, W @ Rx(90) @ T(0, 0, -75), "#2a2d33", .32, m=.2, coat=(.5, .12)); R.clamp(S, W); box(S, W=W @ T(0, 0, R.BZ), plugs=False); S.view(150, 18, long=1500)
@sc("clamp-exploded")
def _(S):
    W = I4; ex = 26; cyl(S, "leg", 28, 150, W @ T(0, 0, 0) @ Rx(90) @ T(0, 0, -75), "#2a2d33", .32, m=.2, coat=(.5, .12)); zb, vd = R.ZB(28), R.VD(28)
    S.add("cbase", "cbase", W @ T(0, 0, zb + ex) @ Ry(180), fdm=FZ); S.add("cjaw", "cjaw", W @ T(0, 0, -vd - 8 - ex), fdm=FZ, mat="3d4046")
    for i, x in enumerate((-20.5, 20.5)): S.add("m5s%d" % i, "m5x45_cap", W @ T(x, 0, -vd - 5 - ex - 44) @ Rx(180)); S.add("m5n%d" % i, "nut_m5", W @ T(x + (18 if x > 0 else -18), 0, zb - 13.85 + ex))
    S.add("q_cl", "q20_cap", W @ T(0, 0, zb - 4 + ex - 20) @ Rx(180)); S.add("m3cl", "m3x8_cap", W @ T(0, 13, zb - 4 + ex - 20) @ Rx(180)); S.add("rubw", "washer_rub", W @ T(0, 0, zb + ex + 12))
    for s in (-1, 1): S.add("strip%d" % s, "strip", W @ T(0, 0, -ex * .55) @ Ry(180) @ Ry(-60 * s) @ T(0, 0, 14)); S.add("stript%d" % s, "strip", W @ T(0, 0, ex * .2) @ Ry(-60 * s) @ T(0, 0, 14))
    box(S, W=T(0, 0, zb + ex + 30)); S.view(34, 14, fov=13, long=2100)
# друковане кріплення замість сталевого 1/4″ і M5 (abs_screws.scad): лежачі деталі — шари вздовж осі
FQ = (0, 1, 0, .12); FN = (0, 0, 1, .12)
@sc("abs-rail", 64)
def _(S):                                                                       # планка на клітку: два друковані гвинти 1/4″ по краях, два сталеві M4 × 10 посередині
    S.real("cage", "cage"); S.add("rail", "rail", T(0, 38, 0), fdm=FZ); S.add("rail_ink", "rail_p", T(0, 38, 0), lines=False)
    for i, x in enumerate((-13.65, 13.65)): S.add("m4c%d" % i, "m4x10_csk", T(x, 70, -51.7) @ Rx(-90)); S.tube("ay%d" % i, [(x, 62, -51.7), (x, 4, -51.7)], .3, "orange", spline=False)
    for i, x in enumerate((41.5, -44.4)): S.add("pscr%d" % i, "pscr", T(x, 72, -51.8) @ Rx(90), fdm=FQ); S.tube("ax%d" % i, [(x, 62, -51.8), (x, -14, -51.8)], .3, "orange", spline=False)
    S.view(156, 24, long=1800, key=1.15, env=1.2)
@sc("abs-clamp", 64)
def _(S):                                                                       # хомут: друковані гвинт 1/4″, два болти, дві гайки
    W = I4; ex = 26; cyl(S, "leg", 28, 150, W @ Rx(90) @ T(0, 0, -75), "#2a2d33", .32, m=.2, coat=(.5, .12)); zb, vd = R.ZB(28), R.VD(28)
    S.add("cbase", "cbase", W @ T(0, 0, zb + ex) @ Ry(180), fdm=FZ); S.add("cjaw", "cjaw", W @ T(0, 0, -vd - 8 - ex), fdm=FZ, mat="3d4046")
    for i, x in enumerate((-20.5, 20.5)): S.add("pbolt%d" % i, "pbolt44", W @ T(x, 0, -vd - 5 - ex - 44), fdm=FQ); S.add("pcnut%d" % i, "pcnut", W @ T(x + (18 if x > 0 else -18), 0, zb - 14 + ex), fdm=FN)
    S.add("pscr", "pscr", W @ T(0, 0, zb - 4 + ex - 20), fdm=FQ); S.add("m3cl", "m3x8_cap", W @ T(0, 13, zb - 4 + ex - 20) @ Rx(180)); S.add("rubw", "washer_rub", W @ T(0, 0, zb + ex + 12))
    for s in (-1, 1): S.add("strip%d" % s, "strip", W @ T(0, 0, -ex * .55) @ Ry(180) @ Ry(-60 * s) @ T(0, 0, 14)); S.add("stript%d" % s, "strip", W @ T(0, 0, ex * .2) @ Ry(-60 * s) @ T(0, 0, 14))
    box(S, W=T(0, 0, zb + ex + 30)); S.view(34, 14, fov=13, long=2100)
@sc("abs-box-nut", 64)
def _(S):                                                                       # гайка блока — у кишеню основи, до плати
    B.base(S); S.add("paint", "paint", lines=False); S.add("pnut", "pnut", T(0, 0, 34), fdm=FN); S.tube("ax", [(0, 0, 32), (0, 0, 9)], .3, "orange", spline=False); S.view(-24, 52, floor=True, long=1500)
@sc("abs-screws-parts", 64)
def _(S):                                                                       # деталі так, як вони лежать на столі принтера
    L = lambda x, y, e: T(x, y, e) @ Rz(90) @ Rx(90)
    for l, y in ((37, 29), (44, 15), (52, 1)): S.add("pbolt%d" % l, "pbolt%d" % l, L(-20, y, 2.0), fdm=FQ)
    S.add("pscr", "pscr", L(-20, -14, 2.7), fdm=FQ); S.add("pnut", "pnut", T(14, -14, 0), fdm=FN); S.add("pcnut", "pcnut", T(32, -14, 0), fdm=FN); S.view(-16, 44, floor=True, long=1700)
@sc("clamp-print")
def _(S): S.add("cb", "cbase", fdm=FZ); S.add("cj", "cjaw", T(70, 0, 0), fdm=FZ, mat="3d4046"); bpy.context.view_layer.update(); [setattr(o, "location", o.location + Vector((0, 0, -min((o.matrix_world @ v.co).z for v in o.data.vertices)))) for i, o, l in S.objs]; V = S.points(); S.bed(V[:, 0].min() - 9, V[:, 1].min() - 9, V[:, 0].max() + 9, V[:, 1].max() + 9); S.view(-26, 40, floor=True, long=1500)


SH = I4                                                                          # башмак: подошва вниз, площадка 0…3,9 → дно блока
@sc("handle-mount")
def _(S): S.add("shoe", "shoe", fdm=FY); S.view(30, 30, long=1300)
@sc("handle-mount-bottom")
def _(S): S.add("shoe", "shoe", fdm=FY); [S.add("m3sh%d" % i, "m3x8_csk", T(0, 13 * s, 0) @ Rx(180)) for i, s in enumerate((-1, 1))]; S.view(30, -34, long=1300, key=1.1, env=1.2, flip="below")
@sc("handle-on-box")
def _(S): S.add("shoe", "shoe", Rz(180), fdm=FY); box(S, W=T(0, 0, 4)); [S.add("m3sh%d" % i, "m3x8_csk", T(0, 13 * s, 0) @ Rx(180)) for i, s in enumerate((-1, 1))]; S.view(30, -26, long=1600, key=1.1, env=1.2, flip="below", fill=.25)
@sc("handle-exploded")
def _(S): S.real("handle", "handle", T(*(-q for q in R.HB))); S.add("shoe", "shoe", T(0, -44, 3.9) @ Rz(180), fdm=FY); [S.add("m3sh%d" % i, "m3x8_csk", T(0, -44 + 13 * s, -12) @ Rx(180)) for i, s in enumerate((-1, 1))]; box(S, W=T(0, -44, 26)); S.view(-38, 16, long=1900, key=1.15)
@sc("handle-print")
def _(S): S.add("shoe", "shoe", Rx(90), fdm=FY); bpy.context.view_layer.update(); [setattr(o, "location", o.location + Vector((0, 0, -min((o.matrix_world @ v.co).z for v in o.data.vertices)))) for i, o, l in S.objs]; V = S.points(); S.bed(V[:, 0].min() - 14, V[:, 1].min() - 14, V[:, 0].max() + 14, V[:, 1].max() + 14); S.view(-30, 24, floor=True, long=1200)


# ================================================================ общий вид
def whole(S, L="nikon"): R.gear(S, L); R.kit(S, L, cable=False); R.clamp(S, R.LEG); box(S, W=R.BOXLEG, plugs=True); R.cables_leg(S, L)
@sc("overview-front", 72)
def _(S): whole(S); S.view(146, 10, fov=15, long=2300, key=1.2, env=1.3, skip=("stand", "c_pwr", "tie9"), margin=.02)
@sc("overview-operator", 72)
def _(S): whole(S); S.view(24, 24, fov=15, long=2300, key=1.2, env=1.3, skip=("stand", "c_pwr", "tie9"), margin=.02)
@sc("overview-handle", 72)
def _(S):
    R.gear(S, stand=False, head=False); R.kit(S, cable=False); W = T(*R.HB); S.add("shoe", "shoe", W @ T(0, 0, 3.9) @ Rz(180), fdm=FY); box(S, W=W @ T(0, 0, 7.9), plugs=True); R.cables_handle(S); S.view(-38, 22, fov=15, long=2100, key=1.25, env=1.3)
@sc("overview-hero", 80)
def _(S):
    R.gear(S, stand=False, head=False); R.kit(S, cable=False); W = T(*R.HB); S.add("shoe", "shoe", W @ T(0, 0, 3.9) @ Rz(180), fdm=FY); box(S, W=W @ T(0, 0, 7.9), plugs=True); R.cables_handle(S); S.view(66, 24, fov=15, long=2300, key=1.2, env=1.3)
@sc("overview-handle-front", 72)
def _(S):
    R.gear(S, stand=False, head=False); R.kit(S, cable=False); W = T(*R.HB); S.add("shoe", "shoe", W @ T(0, 0, 3.9) @ Rz(180), fdm=FY); box(S, W=W @ T(0, 0, 7.9), plugs=True); R.cables_handle(S); S.view(216, 14, fov=15, long=2100, key=1.25, env=1.3)


# ================================================================ модули по одному, сверху — для схемы соединений
for _n, _m, _w in (("nano", "nano", 1200), ("tmc", "tmc", 800), ("mp1584", "mp1584", 800), ("nrf24", "nrf24", 800), ("oled", "oled", 1300)):
    SCN["mod-" + _n] = ((lambda m, w: lambda S: (S.add("m", m), S.view(0, 90, ortho=True, long=w, margin=.0, key=.85, env=.9)))(_m, _w), 48, {})
@sc("mod-gx12", 48)
def _(S): S.add("g", "gx12_socket", I4); S.view(0, 90, ortho=True, long=700, margin=0, key=.9, env=1.1)
@sc("mod-dc", 48)
def _(S): S.add("g", "dc_jack", I4); S.view(0, 90, ortho=True, long=700, margin=0, key=.9, env=1.1)
@sc("fasteners", 64)
def _(S):                                                                       # весь крепёж в ряд, в одном масштабе
    x = 0; row = [("insert_m3", 0), ("m3x6_btn", 1), ("m3x6_cap", 1), ("m3x8_cap", 1), ("m3x8_csk", 1), ("m3x16_csk", 1), ("m3x25_csk", 1), ("m4x10_csk", 1), ("m4x20_cap", 1), ("washer_m4", 0), ("nut_m4", 0), ("q20_low", 1), ("washer_m6", 0), ("nut_q", 0), ("q20_cap", 1), ("m5x45_cap", 1), ("nut_m5", 0)]
    for n, s in row: lo, hi = bounds(n); w = max(hi[0] - lo[0], 6); x += w / 2 + 4; S.add(n, n, T(x, 0, -lo[2]) if not s else T(x, 0, hi[2]) @ Rx(180)); x += w / 2 + 4
    S.view(-8, 20, floor=0, long=2400, lim=(.4, 5))

if __name__ == "__main__":
    for n in NAMES or list(SCN):
        f, smp, kw = SCN[n]
        try: S = Scene(n, samples=smp); f(S); S.render(threads=TH, quick=QUICK, **kw)
        except Exception as e:
            import traceback; print("ОШИБКА сцены", n, repr(e)); traceback.print_exc()
