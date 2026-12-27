#!/usr/bin/env python3
# каталог деталей: STL → габарит, объём, замкнутость и картинка «как лежит на столе» (программный z-буфер, без видеокарты). Нужен numpy.
# python3 stl.py задание.json отчёт.json — задание: [{"src": STL, "img": PNG, "kw": {"az": …, "el": …}}]
import sys, os, json, zlib, struct, time
import numpy as np
from concurrent.futures import ProcessPoolExecutor
def load(p):
    d = open(p, "rb").read()
    if d[:5] == b"solid" and b"facet" in d[:400]:
        import re
        v = np.array(re.findall(rb"vertex\s+(\S+)\s+(\S+)\s+(\S+)", d), dtype=np.float64); return v.reshape(-1, 3, 3)
    n = struct.unpack("<I", d[80:84])[0]; a = np.frombuffer(d, dtype=np.dtype([("n", "<f4", 3), ("v", "<f4", (3, 3)), ("a", "<u2")]), count=n, offset=84); return a["v"].astype(np.float64)
def info(t):
    lo, hi = t.reshape(-1, 3).min(0), t.reshape(-1, 3).max(0); vol = np.einsum("ij,ij->i", t[:, 0], np.cross(t[:, 1], t[:, 2])).sum() / 6
    q = np.round(t.reshape(-1, 3), 4); u, ix = np.unique(q, axis=0, return_inverse=True); f = ix.reshape(-1, 3); e = np.concatenate([f[:, [0, 1]], f[:, [1, 2]], f[:, [2, 0]]]); e = e[e[:, 0] != e[:, 1]]
    k = e[:, 0].astype(np.int64) * len(u) + e[:, 1]; r = e[:, 1].astype(np.int64) * len(u) + e[:, 0]; ku, kc = np.unique(k, return_counts=True); ru, rc = np.unique(r, return_counts=True); closed = len(ku) == len(ru) and bool((ku == ru).all() and (kc == rc).all())
    return lo, hi, vol / 1000, closed
def png(p, im):
    h, w = im.shape[:2]; raw = b"".join(b"\0" + im[y].tobytes() for y in range(h)); c = lambda k, d: struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))
    open(p, "wb").write(b"\x89PNG\r\n\x1a\n" + c(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + c(b"IDAT", zlib.compress(raw, 9)) + c(b"IEND", b""))
def render(t, out, az=-60, el=38, W=560, H=420, SS=3, col=(0.32, 0.35, 0.40)):
    a, e = np.radians(az), np.radians(el); f = -np.array([np.cos(e) * np.cos(a), np.cos(e) * np.sin(a), np.sin(e)]); r = np.array([-np.sin(a), np.cos(a), 0]); u = np.cross(r, f)
    P = np.stack([t @ r, t @ u, t @ f], -1); lo, hi = P.reshape(-1, 3).min(0), P.reshape(-1, 3).max(0); w, h = W * SS, H * SS; s = min((w * .93) / (hi[0] - lo[0]), (h * .93) / (hi[1] - lo[1])); c = (lo + hi) / 2
    X = (P[..., 0] - c[0]) * s + w / 2; Y = h / 2 - (P[..., 1] - c[1]) * s; Z = P[..., 2]
    n = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0]); l = np.linalg.norm(n, axis=1); ok = l > 1e-12; n[ok] /= l[ok, None]; ok &= (n @ f) < 0
    L1 = np.array([-.35, -.55, .76]) if el > 0 else -f * .75 + u * .6 - r * .45; L1 /= np.linalg.norm(L1); L2 = np.array([.8, -.2, .3]) if el > 0 else -f * .5 + r * .8; L2 /= np.linalg.norm(L2); sh = .30 + .62 * np.clip(n @ L1, 0, 1) + .22 * np.clip(n @ L2, 0, 1)
    zb = np.full((h, w), np.inf); idx = np.full((h, w), -1, np.int32)
    for i in np.nonzero(ok)[0]:
        x, y, z = X[i], Y[i], Z[i]; x0, x1 = int(max(np.floor(x.min()), 0)), int(min(np.ceil(x.max()) + 1, w)); y0, y1 = int(max(np.floor(y.min()), 0)), int(min(np.ceil(y.max()) + 1, h))
        if x1 <= x0 or y1 <= y0: continue
        D = (y[1] - y[2]) * (x[0] - x[2]) + (x[2] - x[1]) * (y[0] - y[2])
        if abs(D) < 1e-9: continue
        gx = np.arange(x0, x1) + .5; gy = (np.arange(y0, y1) + .5)[:, None]; b0 = ((y[1] - y[2]) * (gx - x[2]) + (x[2] - x[1]) * (gy - y[2])) / D; b1 = ((y[2] - y[0]) * (gx - x[2]) + (x[0] - x[2]) * (gy - y[2])) / D; b2 = 1 - b0 - b1
        zz = b0 * z[0] + b1 * z[1] + b2 * z[2]; m = (b0 >= -1e-6) & (b1 >= -1e-6) & (b2 >= -1e-6) & (zz < zb[y0:y1, x0:x1])
        zb[y0:y1, x0:x1][m] = zz[m]; idx[y0:y1, x0:x1][m] = i
    im = np.ones((h, w, 3)); m = idx >= 0; im[m] = np.clip(np.array(col) * 1.9 * sh[idx[m]][:, None], 0, 1)
    z = np.where(m, zb, zb[m].max() + 50); ed = np.zeros((h, w), bool)                                   # тёмные линии на перепадах глубины и сгибах
    for ax in (0, 1):
        d = np.abs(np.diff(z, axis=ax)) > 1.2; ed |= np.pad(d, ((0, 1), (0, 0)) if ax == 0 else ((0, 0), (0, 1)))
        nn = np.where(m[..., None], n[np.maximum(idx, 0)], 0); q = (nn[1:] * nn[:-1]).sum(-1) if ax == 0 else (nn[:, 1:] * nn[:, :-1]).sum(-1); q = (q < .8); ed |= np.pad(q, ((0, 1), (0, 0)) if ax == 0 else ((0, 0), (0, 1))) & m
    im[ed] *= .45; im = im.reshape(H, SS, W, SS, 3).mean((1, 3)); png(out, (np.clip(im, 0, 1) ** (1 / 1.05) * 255 + .5).astype(np.uint8))
def one(a):
    p, out, kw = a; t = load(p); lo, hi, v, c = info(t); render(t, out, **kw); return os.path.basename(p), len(t), [round(float(x), 2) for x in hi - lo], [round(float(x), 2) for x in lo], round(float(v), 2), c
if __name__ == "__main__":
    J = json.load(open(sys.argv[1])); t0 = time.time()
    with ProcessPoolExecutor(int(os.environ.get("JOBS", "4"))) as ex: R = list(ex.map(one, [(j["src"], j["img"], j.get("kw", {})) for j in J]))
    json.dump(R, open(sys.argv[2], "w"), ensure_ascii=False, indent=0)
    for r in R: print("%-34s %6d тр.  %s мм  от %s  %.2f см³  замкнута: %s" % (r[0], r[1], " × ".join("%g" % x for x in r[2]), r[3], r[4], r[5]))
    print("%.0f с" % (time.time() - t0))
