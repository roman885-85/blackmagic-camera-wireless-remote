"""Проверка на модели: точные модели покупных деталей не врезаются в печатные детали и друг в друга.
MESH=<грубые модели>:mesh blender -b --factory-startup --python cross.py -- <box|motor|…> [порог, мм]
Печатает пары, которые пересекаются (глубина), и пары ближе порога (зазор). Модели — с COARSE=2.5 (real/build.sh), иначе долго."""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from fzlib import *
import fzbox as BX, fzrig as R
from mathutils.bvhtree import BVHTree
A = sys.argv[sys.argv.index("--") + 1:]; WHAT = A[0] if A else "box"; LIM = float(A[1]) if len(A) > 1 else .3
S = Scene("cross")
def box_():
    BX.base(S); BX.lid(S); BX.knob(S); BX.buttons(S); BX.oled(S); BX.perfboard(S); BX.mp1584(S); BX.nrf(S); BX.connectors(S); BX.plugs(S); BX.hardware(S, lidz=0, modz=0)
def motor_(): R.unit(S, "", Matrix(), capscr=8)
{"box": box_, "motor": motor_}[WHAT]()
g = {}
for oid, ob, _l in S.objs:
    if ob.type != "MESH" or len(ob.data.vertices) < 200 and "." in ob.name: continue      # наклейки и надписи не считаем
    me = ob.data; n = len(me.vertices); v = np.empty(n * 3, np.float32); me.vertices.foreach_get("co", v); M = np.array(Matrix.Scale(1 / SC, 4) @ ob.matrix_world, np.float32); v = v.reshape(-1, 3) @ M[:3, :3].T + M[:3, 3]
    me.calc_loop_triangles(); t = np.empty(len(me.loop_triangles) * 3, np.int32); me.loop_triangles.foreach_get("vertices", t); t = t.reshape(-1, 3)
    if np.linalg.det(M[:3, :3]) < 0: t = t[:, ::-1]
    if len(t): g.setdefault(oid, []).append((v, t, ob.name))
T = {}
for k, ps in g.items():
    o = 0; V, F = [], []
    for v, t, _n in ps: V.append(v); F.append(t + o); o += len(v)
    V = np.concatenate(V); F = np.concatenate(F); T[k] = (V, F, V.min(0), V.max(0), BVHTree.FromPolygons(V.tolist(), F.tolist(), all_triangles=True), [(len(v), n) for v, _t, n in ps])
def part(k, i):
    for n, nm in T[k][5]:
        if i < n: return nm.split(".")[-1] if "." in nm else ""
        i -= n
    return ""
def depth(a, b, ids):
    """наибольшая глубина вершин детали a внутри b"""
    V = T[a][0]; tr = T[b][4]; best = (0, None, None)
    for i in ids:
        c, n, f, d = tr.find_nearest(V[i], 6)
        if c is None or d <= best[0]: continue
        if (Vector(V[i]) - c).dot(n) < -.5 * d: best = (d, i, f)            # на кромках нормаль грани не решает: берём только явное «внутри»
    return best
ks = sorted(T); res = []; near = []
for i, a in enumerate(ks):
    for b in ks[i + 1:]:
        lo = np.maximum(T[a][2], T[b][2]) - LIM; hi = np.minimum(T[a][3], T[b][3]) + LIM
        if (lo > hi).any(): continue
        ov = T[a][4].overlap(T[b][4])
        if ov:
            ia = np.unique(T[a][1][[p[0] for p in ov]]); ib = np.unique(T[b][1][[p[1] for p in ov]]); da = depth(a, b, ia[:: max(1, len(ia) // 6000)]); db = depth(b, a, ib[:: max(1, len(ib) // 6000)]); d, p = max((da[0], (a, da[1], b)), (db[0], (b, db[1], a)), key=lambda q: q[0])
            q = T[p[0]][0][p[1]] if p[1] is not None else T[a][0][ia[0]]; res.append((d, a, b, "%s.%s" % (p[0], part(p[0], p[1])) if p[1] is not None else "", tuple(round(float(x), 1) for x in q)))
        else:
            V = T[a][0]; W = T[b][0]; m = (V >= lo).all(1) & (V <= hi).all(1); n = (W >= lo).all(1) & (W <= hi).all(1); best = (LIM, None)
            for X, tr in ((V[m], T[b][4]), (W[n], T[a][4])):
                for v in X[:: max(1, len(X) // 4000)]:
                    c, _n, _f, d = tr.find_nearest(v, best[0])
                    if c is not None and d < best[0]: best = (d, tuple(round(float(x), 1) for x in v))
            if best[1]: near.append((best[0], a, b, best[1]))
print("ПЕРЕСЕКАЮТСЯ:"); [print("  %5.2f мм  %-12s %-12s %-22s %s" % r) for r in sorted(res, key=lambda r: -r[0])]
print("БЛИЖЕ %.2f мм:" % LIM); [print("  %5.2f мм  %-12s %-12s %s" % r) for r in sorted(near, key=lambda r: r[0])]
