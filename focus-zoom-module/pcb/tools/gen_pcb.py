# -*- coding: utf-8 -*-
# Плати KiCad: корпуси, кола (зі схеми), доріжки, перехідні отвори, зони GND, контур, написи.
# Запускати Python'ом із KiCad:  python3 gen_pcb.py 1|2 netlist.xml     (netlist — kicad-cli sch export netlist --format kicadxml)
import math, os, sys, uuid
import xml.etree.ElementTree as ET
sys.dont_write_bytecode = True
import pcbnew as pn
from fz1_design import *
import geom, silk
HERE = os.path.dirname(os.path.abspath(__file__)); KI = os.path.join(HERE, "..", "kicad"); LIB = os.path.join(KI, "lib", "FZ1.pretty")
NS = uuid.UUID("6f7a2d31-0000-4000-8000-000000000001"); mm = pn.FromMM
def V(x, y): return pn.VECTOR2I(mm(round(KX + x, 4)), mm(round(KY - y, 4)))      # координати коробки → KiCad
def L(l): return {"F": pn.F_Cu, "B": pn.B_Cu}[l]


class Gen:
    def __init__(s, num, netlist):
        s.num, s.prj, s.b = num, "fz1-pcb%d" % num, __import__("board%d" % num).B; s.k = 0
        s.brd = pn.CreateEmptyBoard(); s.brd.SetCopperLayerCount(2); d = s.brd.GetDesignSettings(); d.SetBoardThickness(mm(1.6))
        o = V(X0, Y0); d.SetAuxOrigin(o); d.SetGridOrigin(o)
        x = ET.parse(netlist).getroot(); s.comp = {c.get("ref"): c for c in x.iter("comp")}; s.netof = {}; s.nets = {}
        for i, nt in enumerate(x.iter("net")):
            nm = nt.get("name"); s.brd.Add(pn.NETINFO_ITEM(s.brd, nm))
            for nd in nt.iter("node"): s.netof[(nd.get("ref"), nd.get("pin"))] = nm
        s.short = lambda nm: nm if nm in ("GND", "+12V", "+5V", "+3V3") else "/" + nm

    def add(s, it, *key):                             # сталий UUID — повторна збірка дає той самий файл
        s.k += 1; it.SetUuidDirect(pn.KIID(str(uuid.uuid5(NS, "/".join([s.prj] + [str(k) for k in (key or (s.k,))]))))); s.brd.Add(it); return it

    def net(s, nm): return s.brd.FindNet(s.short(nm))

    # ------------------------------------------------------------ корпуси
    def footprints(s):
        want = {}
        for p in s.b.pads: want.setdefault((p["ref"], p["num"]), []).append((p["x"], p["y"]))
        for ref, part in s.b.parts.items():
            name = "R1206J_FZ1" if ref == "R10" else part["fp"]; f = pn.FootprintLoad(LIB, name); c = s.comp[ref]; s.add(f, "fp", ref)      # спершу на плату: Flip без плати падає
            f.SetFPIDAsString("FZ1:" + name); f.SetReference(ref); f.SetValue(c.findtext("value"))
            f.SetPath(pn.KIID_PATH("/" + c.findtext("tstamps"))); f.SetSheetname("/"); f.SetSheetfile(s.prj + ".kicad_sch")
            for fl in c.iter("field"):
                if fl.get("name") not in ("Footprint",): f.SetField(fl.get("name"), fl.text or "")
            f.SetPosition(V(part["x"], part["y"])); f.SetOrientationDegrees(part["rot"])
            if part["side"] == "B": f.Flip(f.GetPosition(), pn.FLIP_DIRECTION_LEFT_RIGHT)
            ok = False
            for a in (0, 90, 180, 270):               # знизу: повернути так, щоб площадка 1 стала на своє місце
                if part["side"] == "B": f.SetOrientationDegrees(a)
                have = {}
                for p in f.Pads():
                    if p.GetNumber(): q = p.GetPosition(); have.setdefault((ref, p.GetNumber()), []).append((round(pn.ToMM(q.x) - KX, 3), round(KY - pn.ToMM(q.y), 3)))
                if all(sorted((round(x, 3), round(y, 3)) for x, y in want[k]) == sorted(have.get(k, [])) for k in want if k[0] == ref): ok = True; break
                if part["side"] != "B": break
            if not ok: sys.exit("%s: площадки не на місці %s" % (ref, have))
            for p in f.Pads():
                if p.GetNumber():
                    nm = s.netof.get((ref, p.GetNumber()))
                    if nm: p.SetNet(s.brd.FindNet(nm))
            for fl in f.GetFields():
                fl.SetVisible(False)                  # позначення на платі пише silk.py — усі разом, без накладань
            for i, it in enumerate(list(f.Pads()) + list(f.GraphicalItems()) + list(f.GetFields())): it.SetUuidDirect(pn.KIID(str(uuid.uuid5(NS, "%s/%s/%d" % (s.prj, ref, i)))))
        for h, x, y in HOLES:
            f = pn.FootprintLoad(LIB, "MountingHole_M3"); s.add(f, "fp", h); f.SetFPIDAsString("FZ1:MountingHole_M3"); f.SetReference(h); f.SetValue("M3"); f.SetPosition(V(x, y))
            for fl in f.GetFields(): fl.SetVisible(False)
            for i, it in enumerate(list(f.Pads()) + list(f.GraphicalItems()) + list(f.GetFields())): it.SetUuidDirect(pn.KIID(str(uuid.uuid5(NS, "%s/%s/%d" % (s.prj, h, i)))))

    # ------------------------------------------------------------ мідь
    def track(s, net, w, a, b, l):
        t = pn.PCB_TRACK(s.brd); t.SetStart(V(*a)); t.SetEnd(V(*b)); t.SetWidth(mm(w)); t.SetLayer(L(l)); t.SetNet(s.net(net)); s.add(t, "t", net, l, a, b, w)

    def via(s, net, x, y, d=0.8, h=0.4):
        v = pn.PCB_VIA(s.brd); v.SetPosition(V(x, y)); v.SetWidth(mm(d)); v.SetDrill(mm(h)); v.SetNet(s.net(net)); s.add(v, "v", net, x, y)

    def copper(s):
        for net, w, P, l in s.b.tracks:
            for a, b in zip(P, P[1:]): s.track(net, w, a, b, l)
        for net, x, y, d, h in s.b.vias: s.via(net, x, y, d, h)

    def zone(s, layers, pts, net=None, clr=0.3, minw=0.3, gap=0.35, spoke=0.5, name="", keep=False):
        z = pn.ZONE(s.brd); o = z.Outline(); o.NewOutline()
        for x, y in pts: o.Append(V(x, y))
        ls = pn.LSET()
        for l in layers: ls.AddLayer(L(l))
        z.SetLayerSet(ls); z.SetZoneName(name)
        if keep:
            z.SetIsRuleArea(True); z.SetDoNotAllowZoneFills(True)
            for fn in (z.SetDoNotAllowTracks, z.SetDoNotAllowVias, z.SetDoNotAllowPads, z.SetDoNotAllowFootprints): fn(False)
            z.SetDoNotAllowTracks(keep == "all"); z.SetDoNotAllowVias(keep == "all")
        else:
            z.SetNet(s.net(net)); z.SetLocalClearance(mm(clr)); z.SetMinThickness(mm(minw)); z.SetThermalReliefGap(mm(gap)); z.SetThermalReliefSpokeWidth(mm(spoke))
            z.SetPadConnection(pn.ZONE_CONNECTION_THERMAL); z.SetIslandRemovalMode(pn.ISLAND_REMOVAL_MODE_ALWAYS); z.SetCornerSmoothingType(2); z.SetCornerRadius(mm(0.5))
        z.SetBorderDisplayStyle(pn.ZONE_BORDER_DISPLAY_STYLE_DIAGONAL_EDGE, mm(0.5), True); s.add(z, "z", name, *layers)

    def pours(s):
        circ = lambda x, y, r: [(x + r * math.cos(2 * math.pi * i / 36), y + r * math.sin(2 * math.pi * i / 36)) for i in range(36)]
        both = "FB" if s.num == 2 else "B"
        for h, x, y in HOLES: s.zone(both, circ(x, y, R_SCREW), name="гвинт %s" % h, keep="all")
        s.zone("B", circ(*POST[:2], POST[2] + 0.1), name="опорний стовпчик", keep="fill")
        a, c, b, e = SHELF; s.zone("B", [(X0, Y0), (b + 0.1, Y0), (b + 0.1, e + 0.1), (X0, e + 0.1)], name="опорна полиця", keep="fill")
        x0, y0, x1, y1 = ANT; s.zone(both, [(x0, y0), (x1, y0), (x1, y1), (x0, y1)], name="радіомодуль: без суцільної міді", keep="fill")
        e = 0.5; r = [(X0 + e, Y0 + e), (X1 - e, Y0 + e), (X1 - e, Y1 - e), (X0 + e, Y1 - e)]
        if s.num == 2:
            for l in "FB": s.zone(l, r, "GND", 0.3, 0.3, 0.35, 0.5, "GND " + l)
        else: s.zone("B", r, "GND", 0.5, 0.5, 0.5, 0.8, "GND")

    def stitch(s):                                    # PCB-2: перехідні отвори GND — біля кожної площадки SMD і далі рівномірно
        d, h, clr = 0.8, 0.4, 0.27; O = geom.objects(s.b); vias = []
        other = [(geom.box(o[2]), o) for o in O if o[1] != "GND"]; pads = [(p["x"], p["y"], geom.shape(p["x"], p["y"], p["w"], p["h"], p["r"], p["rot"]), p) for p in s.b.pads]
        hol = [(p["x"], p["y"], p["drill"] / 2) for p in s.b.pads if p["drill"]] + [(x, y, r / 2) for _, x, y, _, r in s.b.vias]

        lab = silk.zones(s.b)                         # під назвами виводів отворів не ставити

        def ok(x, y):
            if any(a < x < c and b < y < e for a, b, c, e in lab): return False
            if not (X0 + 0.9 < x < X1 - 0.9 and Y0 + 0.9 < y < Y1 - 0.9): return False
            if any(math.hypot(x - a, y - b) < R_SCREW + d / 2 + 0.1 for _, a, b in HOLES) or math.hypot(x - POST[0], y - POST[1]) < POST[2] + d / 2 + 0.15 or (x < SHELF[2] + d / 2 + 0.15 and y < SHELF[3] + d / 2 + 0.15): return False
            if ANT[0] - d / 2 < x < ANT[2] + d / 2 and y > ANT[1] - d / 2: return False
            if any(math.hypot(x - a, y - b) < r + h / 2 + 0.5 for a, b, r in hol): return False
            me = ([(x, y)], d / 2)
            for bx, o in other:
                if bx[0] - x > d / 2 + clr or x - bx[2] > d / 2 + clr or bx[1] - y > d / 2 + clr or y - bx[3] > d / 2 + clr: continue
                if geom.dist(me, o[2]) < clr: return False
            return all(abs(x - px) > 4 or abs(y - py) > 4 or geom.dist(me, sh) > 0.2 for px, py, sh, _ in pads)
        G = [(round(X0 + 0.25 * i, 2), round(Y0 + 0.25 * j, 2)) for i in range(int((X1 - X0) * 4) + 1) for j in range(int((Y1 - Y0) * 4) + 1)]; G = [p for p in G if ok(*p)]

        def put(x, y, link=None):
            vias.append((x, y)); s.via("GND", x, y, d, h)
            if link: s.track("GND", 0.8, link, (x, y), "F")
        for p in s.b.pads:                            # площадка SMD на GND → найближче вільне місце (коротка доріжка)
            if p["net"] == "GND" and not p["drill"]:
                q = sorted((math.hypot(x - p["x"], y - p["y"]) + 0.6 * min(abs(x - p["x"]), abs(y - p["y"])), x, y) for x, y in G if math.hypot(x - p["x"], y - p["y"]) < 3 and all(math.hypot(x - a, y - b) > 0.95 for a, b in vias))
                for c, x, y in q:                     # доріжка не повинна нікого торкатися
                    sg = ([(p["x"], p["y"]), (x, y)], 0.4)
                    if all(o[1] == "GND" or "F" not in o[3] or geom.dist(sg, o[2]) >= 0.25 for o in O): put(x, y, (p["x"], p["y"])); break
                else: print("  біля %s.%s місця для отвору GND немає" % (p["ref"], p["num"]))
        th = [(p["x"], p["y"]) for p in s.b.pads if p["net"] == "GND" and p["drill"]]
        while True:                                   # найвіддаленіша вільна точка, доки проміжок більший за 4,2 мм
            c = max(((min(math.hypot(x - a, y - b) for a, b in vias + th), -x, -y) for x, y in G), default=(0,))
            if c[0] < 4.2: break
            put(-c[1], -c[2])
        s.gv = vias; print("  отворів GND: %d" % len(vias))

    # ------------------------------------------------------------ контур, написи
    def shape(s, kind, layer, w, *a):
        q = pn.PCB_SHAPE(s.brd); q.SetShape(kind); q.SetLayer(layer); q.SetWidth(mm(w)); q.SetStart(V(*a[0]))
        if kind == pn.SHAPE_T_ARC: q.SetArcGeometry(V(*a[0]), V(*a[1]), V(*a[2]))
        else: q.SetEnd(V(*a[1]))
        return s.add(q, "s", layer, *a)

    def outline(s, r=1.0):
        E, k = pn.Edge_Cuts, r * (1 - math.sqrt(0.5)); g_ = lambda a, b: s.shape(pn.SHAPE_T_SEGMENT, E, 0.1, a, b)
        g_((X0 + r, Y0), (X1 - r, Y0)); g_((X1, Y0 + r), (X1, Y1 - r)); g_((X1 - r, Y1), (X0 + r, Y1)); g_((X0, Y1 - r), (X0, Y0 + r))
        for (cx, sx), (cy, sy) in (((X0, 1), (Y0, 1)), ((X1, -1), (Y0, 1)), ((X1, -1), (Y1, -1)), ((X0, 1), (Y1, -1))): s.shape(pn.SHAPE_T_ARC, E, 0.1, (cx + sx * r, cy), (cx + sx * k, cy + sy * k), (cx, cy + sy * r))

    def text(s, t, x, y, side="F", size=1.0, wf=0.85, th=0.15, ang=0, key=None):
        q = pn.PCB_TEXT(s.brd); q.SetText(t); q.SetLayer(pn.F_SilkS if side == "F" else pn.B_SilkS); q.SetTextSize(pn.VECTOR2I(mm(size * wf), mm(size))); q.SetTextThickness(mm(th))
        q.SetHorizJustify(pn.GR_TEXT_H_ALIGN_CENTER); q.SetVertJustify(pn.GR_TEXT_V_ALIGN_CENTER); q.SetMirrored(side == "B"); q.SetTextAngleDegrees(ang); q.SetPosition(V(x, y)); return s.add(q, "x", side, t, x, y)

    def size(s, t, size=1.0, wf=0.85, th=0.15):       # справжні розміри напису (ширина, висота) і зсув середини
        q = pn.PCB_TEXT(s.brd); q.SetText(t); q.SetLayer(pn.F_SilkS); q.SetTextSize(pn.VECTOR2I(mm(size * wf), mm(size))); q.SetTextThickness(mm(th)); q.SetPosition(pn.VECTOR2I(0, 0))
        P = pn.SHAPE_POLY_SET(); q.TransformShapeToPolygon(P, pn.F_SilkS, 0, mm(0.005), pn.ERROR_INSIDE); b = P.BBox()
        return pn.ToMM(b.GetWidth()), pn.ToMM(b.GetHeight()), pn.ToMM(b.GetCenter().x), -pn.ToMM(b.GetCenter().y)

    def save(s):
        d = os.path.join(KI, s.prj); p = os.path.join(d, s.prj + ".kicad_pcb"); tb = s.brd.GetTitleBlock(); tb.SetTitle(s.b.name); tb.SetDate("2026-12-27"); tb.SetRevision("1"); tb.SetCompany("FZ-1")
        s.brd.BuildConnectivity(); pn.SaveBoard(p, s.brd, True)
        lay = lambda n, k, th=None, col=None, x="": '(layer "%s" (type "%s")%s%s%s)' % (n, k, ' (color "%s")' % col if col else "", " (thickness %s)" % th if th else "", x)      # будова плати: 1,6 мм, зелена маска, білі написи
        st = "(stackup %s (copper_finish \"HAL lead-free\") (dielectric_constraints no))" % " ".join([lay("F.SilkS", "Top Silk Screen", None, "White"), lay("F.Paste", "Top Solder Paste"), lay("F.Mask", "Top Solder Mask", 0.01, "Green"), lay("F.Cu", "copper", 0.035),
            lay("dielectric 1", "core", 1.51, None, ' (material "FR4") (epsilon_r 4.5) (loss_tangent 0.02)'), lay("B.Cu", "copper", 0.035), lay("B.Mask", "Bottom Solder Mask", 0.01, "Green"), lay("B.Paste", "Bottom Solder Paste"), lay("B.SilkS", "Bottom Silk Screen", None, "White")])
        t = open(p, encoding="utf-8").read(); assert t.count("(setup") == 1; open(p, "w", encoding="utf-8").write(t.replace("(setup", "(setup " + st, 1)); return p


def build(num, netlist):
    g_ = Gen(num, netlist); g_.gv = []; g_.footprints(); g_.copper(); g_.outline()
    if num == 2: g_.stitch()
    g_.pours()
    silk.draw(g_)
    print(g_.save())


if __name__ == "__main__": build(int(sys.argv[1]), sys.argv[2])
