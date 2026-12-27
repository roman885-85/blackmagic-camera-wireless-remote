# Зазор між мостом у корпусі (поворот і нахил) та всім, що стоїть поруч: камера, клітка, ручка, FZ-1 з кожним із трьох об'єктивів, обидва місця блока FZ-1.
#   /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python fit.py -- [крок повороту 15] [крок нахилу 20]
# Точні моделі важкі; легші копії (usd.sh, real/lite.cpp) можна поставити першими в MESH. Відстань рахується від вершин до поверхні в обидва боки, перетин — окремо.
import importlib.util, os, sys, time
D = os.path.dirname(os.path.abspath(__file__)); s = importlib.util.spec_from_file_location("bridge_scenes", D + "/scenes.py"); C = importlib.util.module_from_spec(s); s.loader.exec_module(C)
import bpy, numpy as np
import scenes as Z                                  # сцени FZ-1
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree
from fzlib import Scene, T, Rz
a = [float(x) for x in sys.argv[sys.argv.index("--") + 1:]] if "--" in sys.argv else []; DY, DT = (a + [15, 20][len(a):])[:2]; NEAR = 25.0; t0 = time.time()
PIV = np.array((C.CAGE @ Vector((C.XA, C.YT, C.ZT)))[:]); REACH = 150.0      # вісь повороту; далі за REACH корпус не дістає


def mesh(ob):
    """вершини (мм, осі FZ-1) і трикутники об'єкта; криві (дроти) теж"""
    e = ob.evaluated_get(bpy.context.evaluated_depsgraph_get()) if ob.type != "MESH" else ob; me = e.to_mesh() if ob.type != "MESH" else ob.data; me.calc_loop_triangles()
    v = np.empty(len(me.vertices) * 3, np.float32); me.vertices.foreach_get("co", v); t = np.empty(len(me.loop_triangles) * 3, np.int32); me.loop_triangles.foreach_get("vertices", t); m = np.array(ob.matrix_world)
    return v.reshape(-1, 3) @ m[:3, :3].T * 100 + m[:3, 3] * 100, t.reshape(-1, 3)


class Set:
    """кілька об'єктів одним деревом; далекі від мосту трикутники відкинуто"""
    def __init__(s, objs, cut=True):
        V, F, N, n = [], [], [], 0; s.names = []
        for oid, ob, _ in objs:
            v, f = mesh(ob)
            if cut: c = v[f]; k = (np.abs(c - PIV).min(1) < REACH).all(1); f = f[k]
            if not len(f): continue
            u, i = np.unique(f, return_inverse=True); V.append(v[u]); F.append(i.reshape(-1, 3) + n); N.append(np.full(len(f), len(s.names))); s.names.append(oid); n += len(u)
        s.v = np.concatenate(V); s.f = np.concatenate(F); s.n = np.concatenate(N); s.vn = np.empty(len(s.v), int); s.vn[s.f.ravel()] = np.repeat(s.n, 3); s.t = BVHTree.FromPolygons(s.v.tolist(), s.f.tolist())


def gap(A, B, M):
    """найменша відстань між A (нерухоме) і B, зсунутим матрицею M; 0 — є перетин"""
    m = np.array(M); w = B.v @ m[:3, :3].T + m[:3, 3]; i = np.array(M.inverted()); best = (NEAR, "", ""); lo, hi = w.min(0) - NEAR, w.max(0) + NEAR
    for p, n in zip(w.tolist(), B.vn):
        _, _, k, d = A.t.find_nearest(p, best[0])
        if d is not None and d < best[0]: best = (d, A.names[A.n[k]], B.names[n])
    q = ((A.v > lo) & (A.v < hi)).all(1)
    for p, n in zip((A.v[q] @ i[:3, :3].T + i[:3, 3]).tolist(), A.vn[q]):
        _, _, k, d = B.t.find_nearest(p, best[0])
        if d is not None and d < best[0]: best = (d, A.names[n], B.names[B.n[k]])
    if best[0] < 3.0:
        x = A.t.overlap(BVHTree.FromPolygons(w.tolist(), B.f.tolist()))
        if x: best = (0.0, A.names[A.n[x[0][0]]], B.names[B.n[x[0][1]]])
    return best


def around():
    """що стоїть поруч: назва → набір"""
    r = {}; S = Scene("gear"); Z.R.gear(S, lens=False, stand=False); r["камера, клітка, ручка, голова"] = Set(S.objs)
    for l, n in (("nikon", "Nikon 16-85"), ("lumix", "Lumix 35-100"), ("olympus", "Olympus 14-45")):
        S = Scene(l); S.real("lens", l); Z.R.kit(S, L=l, cable=False); W = T(*Z.R.HB); S.add("shoe", "shoe", W @ T(0, 0, 3.9) @ Rz(180)); Z.R.box_closed(S, W=W @ T(0, 0, 7.9)); Z.R.cables_handle(S, l); r["FZ-1, %s, блок на ручці" % n] = Set(S.objs)
        S = Scene(l + "leg"); Z.R.cables_leg(S, l); r["кабелі FZ-1, %s, блок на ніжці" % n] = Set(S.objs)
    return r


def main():
    A = around(); K0 = C.CAGE @ C.cased(0, 0); R0 = C.CAGE @ C.turned(0); S = Scene("bridge"); C.shell(S, K0); C.plug(S, K0, None); k = len(S.objs); C.joint(S, C.CAGE, 0); C.cage_screws(S, C.CAGE); J = S.objs[k:]
    case, turn, fix = Set(S.objs[:k], False), Set([o for o in J if o[0].startswith("зажим")], False), Set([o for o in J if not o[0].startswith("зажим")], False)
    print("ЗАЗОР готово за %.0f с; трикутників: %s; міст %d" % (time.time() - t0, ", ".join("%s %d" % (n, len(x.f)) for n, x in A.items()), len(case.f)))
    ys = np.arange(0, 120.1, DY); ts = np.arange(-40, 40.1, DT); worst = {}
    for n, x in A.items():
        r = []
        for y in ys:
            if n.startswith("FZ") or n.startswith("каб"): r.append((gap(x, turn, C.CAGE @ C.turned(y) @ R0.inverted()), y, 0))
            for t in ts:
                if y > 110 and t < -20: continue                 # цього положення немає й без FZ-1
                r.append((gap(x, case, C.CAGE @ C.cased(y, t) @ K0.inverted()), y, t))
        if n.startswith("FZ") or n.startswith("каб"): r.append((gap(x, fix, Matrix()), 0, 0))
        r.sort(key=lambda q: q[0][0]); worst[n] = r[0]
        print("ЗАЗОР %-42s найменше %s мм; %s" % (n, "> %g" % NEAR if r[0][0][0] >= NEAR else "%.1f" % r[0][0][0], "; ".join("%.1f %s ↔ %s (поворот %g, нахил %g)" % (*q[0], q[1], q[2]) for q in r[:4] if q[0][0] < NEAR)), flush=True)
    print("ЗАЗОР разом %.0f с" % (time.time() - t0))


if __name__ == "__main__": main()
