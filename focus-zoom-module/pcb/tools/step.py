# -*- coding: utf-8 -*-
# Прості тіла у STEP (AP214): призми з кольором — для моделей Nano, драйвера і перемичок у KiCad. Мм, z — вгору.
import math


class Step:
    def __init__(s, name): s.name, s.e, s.solids, s.col = name, [], [], {}

    def a(s, t): s.e.append(t); return "#%d" % (len(s.e) + 100)

    def pt(s, p): return s.a("CARTESIAN_POINT('',(%s))" % ",".join("%.5f" % (v + 0.0) for v in p))
    def dr(s, d): l = math.sqrt(sum(v * v for v in d)); return s.a("DIRECTION('',(%s))" % ",".join("%.6f" % (v / l + 0.0) for v in d))

    def prism(s, poly, o, w, h, rgb, u=None):         # poly — [(a, b)] проти годинникової стрілки у площині, перпендикулярній до w; o — початок; h — висота вздовж w
        cr = lambda p, q: (p[1] * q[2] - p[2] * q[1], p[2] * q[0] - p[0] * q[2], p[0] * q[1] - p[1] * q[0]); un = lambda p: tuple(x / math.sqrt(sum(y * y for y in p)) for x in p); w = un(w); u = un(u) if u else ((1.0, 0.0, 0.0) if abs(w[2]) > 0.9 else (0.0, 0.0, 1.0)); v = cr(w, u); n = len(poly)
        at = lambda q, z: tuple(o[k] + u[k] * q[0] + v[k] * q[1] + w[k] * z for k in range(3)); P = [[at(q, z) for q in poly] for z in (0, h)]; V = [[s.a("VERTEX_POINT('',%s)" % s.pt(p)) for p in r] for r in P]

        def edge(a, b, va, vb):
            d = tuple(y - x for x, y in zip(a, b)); l = math.sqrt(sum(x * x for x in d)); return s.a("EDGE_CURVE('',%s,%s,%s,.T.)" % (va, vb, s.a("LINE('',%s,%s)" % (s.pt(a), s.a("VECTOR('',%s,%.6f)" % (s.dr(d), l))))))
        E = [[edge(P[z][i], P[z][(i + 1) % n], V[z][i], V[z][(i + 1) % n]) for i in range(n)] for z in (0, 1)]; S = [edge(P[0][i], P[1][i], V[0][i], V[1][i]) for i in range(n)]

        def face(ed, p, nor, x):
            lp = s.a("EDGE_LOOP('',(%s))" % ",".join(s.a("ORIENTED_EDGE('',*,*,%s,%s)" % (e, ".T." if d else ".F.")) for e, d in ed)); ax = s.a("AXIS2_PLACEMENT_3D('',%s,%s,%s)" % (s.pt(p), s.dr(nor), s.dr(x)))
            return s.a("ADVANCED_FACE('',(%s),%s,.T.)" % (s.a("FACE_OUTER_BOUND('',%s,.T.)" % lp), s.a("PLANE('',%s)" % ax)))
        F = [face([(E[0][i], False) for i in reversed(range(n))], P[0][0], tuple(-x for x in w), u), face([(E[1][i], True) for i in range(n)], P[1][0], w, u)]
        for i in range(n):
            d = tuple(y - x for x, y in zip(P[0][i], P[0][(i + 1) % n])); F.append(face([(E[0][i], True), (S[(i + 1) % n], True), (E[1][i], False), (S[i], False)], P[0][i], cr(d, w), d))
        s.solids.append((s.a("MANIFOLD_SOLID_BREP('',%s)" % s.a("CLOSED_SHELL('',(%s))" % ",".join(F))), rgb))

    def box(s, x0, y0, z0, x1, y1, z1, rgb): s.prism([(0, 0), (x1 - x0, 0), (x1 - x0, y1 - y0), (0, y1 - y0)], (x0, y0, z0), (0, 0, 1), z1 - z0, rgb)
    def rod(s, o, w, h, d, rgb, n=8): r = d / 2 / math.cos(math.pi / n); s.prism([(r * math.cos(math.pi * (2 * i + 1) / n), r * math.sin(math.pi * (2 * i + 1) / n)) for i in range(n)], o, w, h, rgb)

    def save(s, path):
        n0 = len(s.e); sty = []
        for b, rgb in s.solids:
            if rgb not in s.col:
                c = s.a("COLOUR_RGB('',%s)" % ",".join("%.4f" % (x / 255.0) for x in rgb)); f = s.a("FILL_AREA_STYLE('',(%s))" % s.a("FILL_AREA_STYLE_COLOUR('',%s)" % c)); q = s.a("SURFACE_SIDE_STYLE('',(%s))" % s.a("SURFACE_STYLE_FILL_AREA(%s)" % f)); s.col[rgb] = s.a("PRESENTATION_STYLE_ASSIGNMENT((%s))" % s.a("SURFACE_STYLE_USAGE(.BOTH.,%s)" % q))
            sty.append(s.a("STYLED_ITEM('',(%s),%s)" % (s.col[rgb], b)))
        mm = s.a("(LENGTH_UNIT()NAMED_UNIT(*)SI_UNIT(.MILLI.,.METRE.))"); ra = s.a("(NAMED_UNIT(*)PLANE_ANGLE_UNIT()SI_UNIT($,.RADIAN.))"); sr = s.a("(NAMED_UNIT(*)SI_UNIT($,.STERADIAN.)SOLID_ANGLE_UNIT())"); un = s.a("UNCERTAINTY_MEASURE_WITH_UNIT(LENGTH_MEASURE(1.E-06),%s,'distance_accuracy_value','')" % mm)
        cx = s.a("(GEOMETRIC_REPRESENTATION_CONTEXT(3)GLOBAL_UNCERTAINTY_ASSIGNED_CONTEXT((%s))GLOBAL_UNIT_ASSIGNED_CONTEXT((%s,%s,%s))REPRESENTATION_CONTEXT('',''))" % (un, mm, ra, sr)); ax = s.a("AXIS2_PLACEMENT_3D('',%s,%s,%s)" % (s.pt((0, 0, 0)), s.dr((0, 0, 1)), s.dr((1, 0, 0))))
        rep = s.a("ADVANCED_BREP_SHAPE_REPRESENTATION('',(%s),%s)" % (",".join([ax] + [b for b, _ in s.solids]), cx)); s.a("MECHANICAL_DESIGN_GEOMETRIC_PRESENTATION_REPRESENTATION('',(%s),%s)" % (",".join(sty), cx))
        ac = s.a("APPLICATION_CONTEXT('automotive design')"); s.a("APPLICATION_PROTOCOL_DEFINITION('international standard','automotive_design',2000,%s)" % ac); pr = s.a("PRODUCT('%s','%s','',(%s))" % (s.name, s.name, s.a("PRODUCT_CONTEXT('',%s,'mechanical')" % ac))); s.a("PRODUCT_RELATED_PRODUCT_CATEGORY('part',$,(%s))" % pr)
        pd = s.a("PRODUCT_DEFINITION('design','',%s,%s)" % (s.a("PRODUCT_DEFINITION_FORMATION('','',%s)" % pr), s.a("PRODUCT_DEFINITION_CONTEXT('part definition',%s,'design')" % ac))); s.a("SHAPE_DEFINITION_REPRESENTATION(%s,%s)" % (s.a("PRODUCT_DEFINITION_SHAPE('','',%s)" % pd), rep))
        open(path, "w").write("ISO-10303-21;\nHEADER;\nFILE_DESCRIPTION(('FZ-1'),'2;1');\nFILE_NAME('%s','2026-12-27T00:00:00',(''),(''),'','FZ-1 pcb/tools','');\nFILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));\nENDSEC;\nDATA;\n%s\nENDSEC;\nEND-ISO-10303-21;\n" % (s.name, "\n".join("#%d=%s;" % (i + 101, t) for i, t in enumerate(s.e))))
