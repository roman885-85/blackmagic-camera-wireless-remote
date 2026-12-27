# Блок управления: расстановка деталей (координаты — из cad/control_box.scad)
from fzlib import *
GP, GX0, GY0 = 2.54, -38.59, -15.24
gxy = lambda j, k: (GX0 + j * GP, GY0 + k * GP)
PCB_Z, PCB_TOP, MOD_Z, H = 9.5, 11.1, 13.6, 31.0
# POSTS — колонны под потайные M3 × 25 снизу: плоскость головки z 1.6, вставка в бобышке крышки с z 22.5
POSTS = [(33.7, 15.6), (33.7, -15.6)]; SEAT, INS = 1.6, 22.5; SCR = [gxy(0, 12), gxy(26, 12), gxy(26, 0)]
MX, MODT = -3.0, 25.0; MH = [(MX + sx * 29.5, sy * 14.5) for sx in (-1, 1) for sy in (-1, 1)]; EC = (MX + 21.3, 0); KZ = 35.8
FB = (0, 0, 1, .2); FT = (0, 0, -1, .2)


def base(S, e=0): S.add("base", "base", fdm=FB)
def lid(S, z=0, **o): S.add("lid", "lid", T(0, 0, z), fdm=FT, **o)
def frame(S, z=0): S.add("frame", "frame", T(0, 0, z), fdm=FT)
def dial(S, z=0): S.add("dial", "dial", T(0, 0, z), fdm=FT)
def knob(S, z=0): S.add("knob", "knob_n", T(EC[0], EC[1], KZ + z), mat="1d1f22", fdm=(0, 0, -1, .16))
def buttons(S, z=0, d=0):
    for i, a in enumerate((0, 180)): S.add("button%d" % (i + 1), "button", T(EC[0], EC[1] + (d if i == 0 else -d), z) @ Rz(a), fdm=(0, 0, 1, .12))
def panel(S, z=0): lid(S, z); frame(S, z); dial(S, z); buttons(S, z)                          # лицевая часть в сборе, без экрана и ручки
def oled(S, z=0, screen=None):
    S.add("oled", "oled", T(MX, 0, MODT + z))
    if screen is not None: S.image_plane("screen", 29.4, 14.7, T(MX - 10.9, 1.4, MODT + z + 2.135), screen)
def perfboard(S, z=0):
    Z = T(0, 0, z); S.add("perfboard", "perfboard", Z @ T(0, 0, PCB_TOP)); S.add("nano", "nano", Z @ T(GX0 - 3.81, GY0 + 7.62 - 8.9, MOD_Z))
    for n, k in (("tmc_z", 0), ("tmc_f", 7)): S.add(n, "tmc", Z @ T(GX0 + 20.5 * GP, GY0 + (k + 2.5) * GP, MOD_Z))
    for n, x in (("c1", -19.54), ("c2", -11.92)): S.add(n, "ecap", Z @ T(x, 5.08, PCB_TOP))
    S.add("f1", "ptc", Z @ T(-38.6, 3.92, PCB_Z)); S.add("d1", "ss34", Z @ T(-23.35, 5.08, PCB_Z) @ Ry(180))
    cx, cy = gxy(9.5, 11)
    if os.path.exists(os.path.join(MESH, "c1206.off")): S.add("c3", "c1206", Z @ T(cx, cy + .55, PCB_Z) @ Rx(180)); S.add("c4", "c0805", Z @ T(cx, cy - 1.0, PCB_Z) @ Rx(180))
    for n, m, j, k in (("r1", "r47k", 3, 11), ("r2", "r10k", 6, 10), ("r3", "r10k", 11, 10), ("r4", "r10k", 12, 9), ("r5", "r1k", 12, 8)): x, y = gxy(j, k); S.add(n, m, Z @ T(x, y, PCB_TOP))
def joints(S, oid, pts, z=PCB_Z, r=.98, h=1.0, rp=.44, up=False, M=None, seg=20, n=9):
    """пайка: по конусу припоя на каждой точке (x, y[, r площадки]); z — плоскость площадок, up — с верхней стороны платы"""
    V, F, k = [], [], (1 if up else -1)
    for q in pts:
        x, y = q[:2]; R0 = q[2] if len(q) > 2 else r; o = len(V); hh = h * (.94 + .12 * ((x * 7.3 + y * 3.1) % 1))
        for i in range(n + 1):
            t = i / n; R1 = rp + (R0 - rp) * (1 - t) ** 2.4; V += [(x + R1 * math.cos(2 * math.pi * j / seg), y + R1 * math.sin(2 * math.pi * j / seg), z + k * hh * t) for j in range(seg)]
        V.append((x, y, z + k * (hh + .10))); c = len(V) - 1
        for i in range(n):
            for j in range(seg): a, b = o + i * seg + j, o + i * seg + (j + 1) % seg; F.append((a, b, b + seg, a + seg) if up else (a, a + seg, b + seg, b))
        for j in range(seg): a, b = o + n * seg + j, o + n * seg + (j + 1) % seg; F.append((a, b, c) if up else (b, a, c))
    me = bpy.data.meshes.new(oid); me.from_pydata(V, [], F); me.polygons.foreach_set("use_smooth", [True] * len(me.polygons)); me.materials.append(material("tin", bev=0)); ob = bpy.data.objects.new(oid, me); S.col.objects.link(ob); ob.matrix_world = Matrix.Scale(SC, 4) @ (M or Matrix()); S.objs.append((oid, ob, False))
NANO_PINS = [(GX0 + GP * i, GY0 + 6 * GP * k) for k in (0, 1) for i in range(15)]
TMC_PINS = [(GX0 + (17 + i) * GP, GY0 + (7 * m + 5 * k) * GP) for m in (0, 1) for k in (0, 1) for i in range(8)]
CAP_PINS = [(x + s * GP / 2, 5.08) for x in (-19.54, -11.92) for s in (-1, 1)]
RES_PINS = [(gxy(j, k)[0] + e * 4 * GP, gxy(j, k)[1]) for j, k in ((3, 11), (6, 10), (11, 10), (12, 9), (12, 8)) for e in (0, 1)]
def mp1584(S, z=0, tape=True):
    if tape: S.add("tape", "tape", T(19.6, -8.5, 2.4 + z * .5))
    S.add("mp1584", "mp1584", T(19.6, -8.5, 3.4 + z))
def nrf(S, z=0): S.add("nrf", "nrf24", T(-16, 21, 10.2 + z) @ Rx(90))
def connectors(S, d=0, dn=0):
    for n, y in (("gx_f", 9), ("gx_z", -9)): S.add(n, "gx12_socket", T(46 + d, y, 17) @ Ry(90) @ Rz(30)); S.add(n + "_nut", "gx12_nut", T(46 - 2.4 - 2.55 - dn, y, 17) @ Ry(90))
    S.add("dc", "dc_jack", T(-46 - d, 7.0, 17.6) @ Ry(-90)); S.add("dc_nut", "dc_nut", T(-46 + 2.4 + .05 + dn, 7.0, 17.6) @ Ry(90))
def plugs(S):
    for n, y in (("plug_f", 9), ("plug_z", -9)): S.add(n, "gx12_plug", T(48.1, y, 17) @ Ry(90) @ Rz(90))
    S.add("plug_dc", "dc_plug", T(-47.7, 7.0, 17.6) @ Ry(-90))
def lid_inserts(S, z=0):                                                       # две вставки M3 в бобышках крышки, входят снизу
    for i, p in enumerate(POSTS): S.add("ins_lid%d" % i, "insert_m3", T(p[0], p[1], INS + 5.7 + z) @ Rx(180))
def hardware(S, lidz=None, pcbz=0, post=0, bottom=0, modz=None, nut=0, ins=True):
    if ins:
        for i, p in enumerate(SCR): S.add("ins_pcb%d" % i, "insert_m3", T(p[0], p[1], PCB_Z - 5.9))
        pass
        for i, s in enumerate((-1, 1)): S.add("ins_bot%d" % i, "insert_m3", T(0, 13 * s, .2 - bottom))
    S.add("nut_q", "nut_q", T(0, 0, 2.45 + nut) @ Rz(0))
    if pcbz is not None:
        for i, p in enumerate(SCR): S.add("scr_pcb%d" % i, "m3x6_btn", T(p[0], p[1], PCB_TOP + pcbz))
    if lidz is not None:
        for i, p in enumerate(POSTS): S.add("scr_lid%d" % i, "m3x25_csk", T(p[0], p[1], SEAT - lidz) @ Rx(180))
    if modz is not None:
        for i, p in enumerate(MH): S.add("scr_mod%d" % i, "m3x6_cap", T(p[0], p[1], MODT - 1.6 + modz) @ Rx(180))


OC = ["orange", "white", "violet", "grey", "green", "blue", "yellow", "black", "red"]        # CON SDA SCL PSH TRA TRB BAK GND VCC
NC = ["red", "black", "white", "grey", "yellow", "blue", "green"]                             # 3V3 GND CE CSN SCK MOSI MISO
def wires(S, lid_open=0, oledw=True):
    zt = MODT - 1.6 - 2.5 - 2
    if oledw:
        for i in range(9):
            x = MX - 19.9 + i * GP; j = round((x - GX0) / GP); p = gxy(j, 12); S.tube("w_oled%d" % i, [(x, 15.45, zt + 1.6), (x, 15.45, zt - .6), (x - .3, 14.6 - (i % 3) * .5, zt - 2.6), (p[0], p[1] - .9, PCB_TOP + 3.0), (p[0], p[1], PCB_TOP + 1.0), (p[0], p[1], PCB_TOP - .5)], .55, OC[i])
    for i in range(7):
        p = gxy(9 + i, 11); x = -16 + 1.555 + i * 1.27; S.tube("w_nrf%d" % i, [(x, 19.6, 10.9), (x, 18.4, 11.2), (p[0], p[1] + 2.6, PCB_TOP + 1.5), (p[0], p[1] + .6, PCB_TOP + 1.5), (p[0], p[1], PCB_TOP + .3), (p[0], p[1], PCB_TOP - .6)], .38, NC[i])
    MC = ["orange", "pink", "yellow", "blue"]; gk = [(8, 10), (2, 4)]
    for n, y0 in enumerate((9, -9)):
        for i in range(4):
            a = math.radians(45 + 90 * i); yy, zz = y0 + 2.5 * math.cos(a), 17 + 2.5 * math.sin(a); p = gxy(26 if i < 2 else 25, gk[n][i % 2]); S.tube("w_gx%d%d" % (n, i), [(43.6 - 15.0, yy, zz), (43.6 - 17.2, yy, zz), (p[0] + 1.0, p[1] + (yy - p[1]) * .4, PCB_TOP + 3.6), (p[0], p[1], PCB_TOP + 1.3), (p[0], p[1], PCB_TOP - .6)], .6, MC[i])
    for i in range(2):
        p = gxy(5, 9 + i); y = 7.0 + (-2.4 if i else 2.6) * .7; S.tube("w_dc%d" % i, [(-43.6 + 17.4, y, 17.6 + (1.6 if i else -1)), (-43.6 + 19.4, y, 16.8), (p[0] + .3, p[1], PCB_TOP + 2.8), (p[0], p[1], PCB_TOP - .6)], .75, "black" if i else "red")
    Q = [gxy(24, 3), gxy(24, 9), gxy(25, 6), gxy(26, 6)]
    for i in range(4):
        x = 19.6 + (1.5 if i < 2 else 20.5); y = -8.5 + (1.5 if i % 2 == 0 else 15.5); p = Q[i]; S.tube("w_mp%d" % i, [(x, y, 5.1), (x, y, 6.6), ((x + p[0]) / 2 + (.5 if i < 2 else 2.2), (y + p[1]) / 2, 7.8), (p[0], p[1], 8.6), (p[0], p[1], PCB_TOP + .4)], .55, "black" if i % 2 == 0 else ("red" if i == 1 else "orange"))
