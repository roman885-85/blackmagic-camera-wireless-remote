# -*- coding: utf-8 -*-
# Власна точна перевірка міді (незалежно від KiCad): зазори, краї, отвори, зв'язність кожного кола.  python3 geom.py 1 | 2
import math, sys
sys.dont_write_bytecode = True
from fz1_design import X0, Y0, X1, Y1, HOLES, R_SCREW, POST, SHELF, nets


def ss(a, b, c, d):                                  # відстань між відрізками
    def ps(p, q, r):
        dx, dy = r[0] - q[0], r[1] - q[1]; L = dx * dx + dy * dy
        t = 0 if L == 0 else max(0, min(1, ((p[0] - q[0]) * dx + (p[1] - q[1]) * dy) / L)); return math.hypot(p[0] - q[0] - t * dx, p[1] - q[1] - t * dy)

    def o(p, q, r): return (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])
    if a != b and c != d and o(a, b, c) * o(a, b, d) < 0 and o(c, d, a) * o(c, d, b) < 0: return 0.0
    return min(ps(a, c, d), ps(b, c, d), ps(c, a, b), ps(d, a, b))


def inside(p, poly):
    s = 0
    for i in range(len(poly)):
        a, b = poly[i], poly[(i + 1) % len(poly)]; v = (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])
        if abs(v) < 1e-12: continue
        if s == 0: s = 1 if v > 0 else -1
        elif s * v < 0: return False
    return True


def edges(V): return [(V[0], V[0])] if len(V) == 1 else [(V[0], V[1])] if len(V) == 2 else [(V[i], V[(i + 1) % len(V)]) for i in range(len(V))]


def dist(A, B):                                      # фігура = опукле ядро + радіус
    (P, r), (Q, q) = A, B
    if len(P) > 2 and inside(Q[0], P) or len(Q) > 2 and inside(P[0], Q): return -r - q
    return min(ss(a, b, c, d) for a, b in edges(P) for c, d in edges(Q)) - r - q


def shape(x, y, w, h, r, rot=0):                     # прямокутник із заокругленими кутами
    r = min(r, w / 2, h / 2); a, b = w / 2 - r, h / 2 - r; c, s = math.cos(math.radians(rot)), math.sin(math.radians(rot)); R = lambda u, v: (x + u * c - v * s, y + u * s + v * c)
    if a < 1e-6 and b < 1e-6: return [(x, y)], r
    if a < 1e-6: return [R(0, -b), R(0, b)], r
    if b < 1e-6: return [R(-a, 0), R(a, 0)], r
    return [R(-a, -b), R(a, -b), R(a, b), R(-a, b)], r


def box(s): P, r = s; return min(p[0] for p in P) - r, min(p[1] for p in P) - r, max(p[0] for p in P) + r, max(p[1] for p in P) + r


def objects(b):                                      # (назва, коло, фігура, шари, шматок)
    o = [("%s.%s" % (p["ref"], p["num"]), p["net"], shape(p["x"], p["y"], p["w"], p["h"], p["r"], p["rot"]), "BF" if p["layer"] == "*" else p["layer"]) for p in b.pads]
    for i, (n, w, P, l) in enumerate(b.tracks): o += [("t%d:%s" % (i, n), n, ([P[k], P[k + 1]], w / 2), l) for k in range(len(P) - 1)]
    o += [("via:%s" % n, n, ([(x, y)], d / 2), "BF") for n, x, y, d, _ in b.vias]
    return o


def check(b, clr, edge, hole, zones=(), quiet=False):
    O = objects(b); X = [box(o[2]) for o in O]; bad, mn, near = {}, 9, []
    par = list(range(len(O)))

    def f(a):
        while par[a] != a: par[a] = par[par[a]]; a = par[a]
        return a
    for i in range(len(O)):
        for j in range(i + 1, len(O)):
            A, B = X[i], X[j]
            if A[0] - B[2] > clr or B[0] - A[2] > clr or A[1] - B[3] > clr or B[1] - A[3] > clr or not set(O[i][3]) & set(O[j][3]): continue
            d = dist(O[i][2], O[j][2])
            if O[i][1] == O[j][1] and O[i][1] is not None:
                if d < -0.05: par[f(i)] = f(j)
            else:
                mn = min(mn, d)
                if d < clr - 1e-4: k = tuple(sorted((O[i][0], O[j][0]))); bad[k] = min(d, bad.get(k, 9))
    drills = [(p["x"], p["y"], p["drill"] / 2, p["net"], "%s.%s" % (p["ref"], p["num"])) for p in b.pads if p["drill"]] + [(x, y, 1.6, 0, n) for n, x, y in HOLES] + [(x, y, d / 2, 0, r + "." + n) for r, n, x, y, d in getattr(b, "bare", [])] + [(x, y, r / 2, n, "via") for n, x, y, _, r in b.vias]
    a, c, d, e = SHELF; keep = [(([(x, y)], R_SCREW), n) for n, x, y in HOLES] + [(([(a, c), (d, c), (d, e), (a, e)], 0), "полиця"), (([POST[:2]], POST[2]), "стовпчик")]
    for nm, net, (P, r), l in O:
        m = min(min(p[0] - r - X0, X1 - p[0] - r, p[1] - r - Y0, Y1 - p[1] - r) for p in P)
        if m < edge - 1e-4: bad[(nm, "край")] = m
        for hx, hy, hr, hn, ht in drills:
            if hn == net and hn is not None: continue
            d = dist((P, r), ([(hx, hy)], hr))
            if ht != nm and d < hole - 1e-4: bad[(nm, "отвір " + ht)] = d
        for ks, kn in keep:                          # D13 і старий круглий стовпчик: площадку там закрито маскою (gen_lib.d13mask)
            d = dist((P, r), ks)
            if d < -1e-4 and not (kn[0] != "H" and "B" not in l) and (nm, kn) != ("U1.D13", "стовпчик"): bad[(nm, "зона " + kn)] = d
    ref = {}
    for i, o in enumerate(O): ref.setdefault(o[0], []).append(i)
    jump = {}
    for p, i in zip(b.pads, range(len(b.pads))):
        if p["ref"][0] == "W" or p["ref"] == "R10": jump.setdefault(p["ref"], []).append(i)
    for a in jump.values(): par[f(a[0])] = f(a[1])
    isl = {}
    for i in range(len(b.pads)):
        if O[i][1]: isl.setdefault(O[i][1], {}).setdefault(f(i), []).append(O[i][0])
    opn = {n: list(v.values()) for n, v in isl.items() if len(v) > 1}
    if not quiet:
        for k, v in sorted(bad.items(), key=lambda t: t[1]): print("  %.3f  %s / %s" % (v, *k))
        for n, v in opn.items(): print("  РОЗРИВ", n, v)
        print("%s: найменший зазор %.3f мм, зауважень %d, розривів %d" % (b.name, mn, len(bad), len(opn)))
    return bad, opn, mn


if __name__ == "__main__":
    n = int(sys.argv[1]) if len(sys.argv) > 1 else 1
    b = __import__("board%d" % n).B
    c = (0.35, 0.3, 0.3) if n == 1 else (0.25, 0.3, 0.25)
    check(b, *c)
