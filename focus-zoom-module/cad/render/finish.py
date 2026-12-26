# доводка снимков: оранжевый пластик — в фирменный тон, соринки контура убраны, пол плавно уходит в белый лист; имя.json копируется рядом. Запуск: python3.11 -I finish.py -- папка_снимков папка_вывода floor.txt [имена…]
import sys, os, shutil, numpy as np, OpenImageIO as o
from concurrent.futures import ThreadPoolExecutor
A = sys.argv[sys.argv.index("--") + 1:]; src, dst = A[0], A[1]; FLOOR = set(open(A[2]).read().split()); names = A[3:] or sorted(f[:-4] for f in os.listdir(src) if f.endswith(".png") and f.count(".") == 1); os.makedirs(dst, exist_ok=True)
ss = lambda x, a, b: (lambda t: t * t * (3 - 2 * t))(np.clip((x - a) / (b - a), 0, 1))


def orange(a):
    """оттенок 12–26° (так выходит светлый оранжевый пластик) → 28°, насыщеннее; золото, латунь, красные провода и надписи не трогаются"""
    mx, mn = a.max(-1), a.min(-1); d = mx - mn; r, g, b = a[..., 0], a[..., 1], a[..., 2]; h = np.where((mx == r) & (d > 1e-4) & (g >= b), 60 * (g - b) / np.maximum(d, 1e-6), 0); s = d / np.maximum(mx, 1e-6)
    w = ss(h, 8, 14) * (1 - ss(h, 27, 33)) * ss(s, .22, .50) * ss(mx, .12, .30); h2 = h + (28 - h) * .85 * w; s2 = np.minimum(s * (1 + .34 * w), np.maximum(s, .95))
    c = mx * s2; x = c * (h2 / 60); n = np.stack([mx, mx - c + x, mx - c], -1); return np.where(w[..., None] > 1e-3, n, a)


def flood(m):
    """часть маски m, связанная с краем кадра: проходы по строкам и столбцам, пока что-то меняется"""
    s = np.zeros_like(m); s[0], s[-1], s[:, 0], s[:, -1] = m[0], m[-1], m[:, 0], m[:, -1]
    def runs(M, S):
        f = np.pad(M, ((0, 0), (0, 1))).ravel(); g = np.pad(S, ((0, 0), (0, 1))).ravel(); k = np.concatenate([[0], np.flatnonzero(f[1:] != f[:-1]) + 1]); v = np.logical_or.reduceat(g, k); return (np.repeat(v, np.diff(np.append(k, f.size))) & f).reshape(M.shape[0], -1)[:, :-1]
    for _ in range(60):
        n = int(s.sum()); s = runs(m, s); s = runs(m.T, s.T).T
        if int(s.sum()) == n: break
    return s


def grow(m, r):
    """расширить маску на r точек (квадрат)"""
    for ax in (0, 1):
        o_ = m.copy()
        for k in range(1, r + 1): o_ |= np.roll(m, k, ax) | np.roll(m, -k, ax)
        m = o_
    return m


def fade(a):
    """подложка у края кадра плавно светлеет до белого листа; детали — светлый мотор, белая стяжка — не трогаются"""
    h, w = a.shape[:2]; y, x = np.mgrid[0:h, 0:w]; r = .11 * min(w, h); k = np.clip(np.minimum(np.minimum(x, w - 1 - x), np.minimum(y, h - 1 - y)) / r, 0, 1); k = k * k * (3 - 2 * k)
    mx, mn = a.max(-1), a.min(-1); light = ((mx - mn) < .035) & (mn > .60); inner = ~grow(~light, 2); fl = grow(flood(inner), 2) & light
    bg = np.where(fl, np.clip((mn - .60) / .08, 0, 1), 0); return 1 - (1 - a) * (1 - bg * (1 - k))[..., None]


def dust(a):
    """одиночные тёмные точки контура (до 3 × 3) на ровной поверхности: вокруг, в двух кольцах, цвет один и тот же — значит, соринка"""
    y = a.mean(-1); lo, hi, m4 = y + 9, y - 9, np.zeros_like(a)
    for r in (2, 4):
        O = [(dy, dx) for dy in range(-r, r + 1) for dx in range(-r, r + 1) if max(abs(dy), abs(dx)) == r and (r == 2 or (dy % 2 == 0 and dx % 2 == 0))]
        for d in O:
            q = np.roll(y, d, (0, 1)); lo = np.minimum(lo, q); hi = np.maximum(hi, q)
            if r == 4: m4 += np.roll(a, d, (0, 1)) / len(O)
    k = (hi - lo < .055) & (y < lo - .045); k[:5] = k[-5:] = False; k[:, :5] = k[:, -5:] = False; k = grow(k, 1)
    return np.where(k[..., None], m4, a), int(k.sum())


def one(n):
    p, q = "%s/%s.png" % (src, n), "%s/%s.png" % (dst, n)
    if os.path.exists(p[:-3] + "json"): shutil.copyfile(p[:-3] + "json", q[:-3] + "json")
    if not os.path.exists(p) or (os.path.exists(q) and os.path.getmtime(q) >= os.path.getmtime(p)): return
    i = o.ImageInput.open(p); a = i.read_image(o.FLOAT)[..., :3]; i.close(); a, nd = dust(a); a = orange(a); a = fade(a) if n in FLOOR else a; h, w = a.shape[:2]
    g = o.ImageOutput.create(q); s = o.ImageSpec(w, h, 3, o.UINT8); g.open(q + ".tmp.png", s); g.write_image(np.ascontiguousarray(a.astype(np.float32))); g.close(); os.replace(q + ".tmp.png", q); print("готов", n, "точек", nd, flush=True)


with ThreadPoolExecutor(int(os.environ.get("FZ_J", 3))) as ex: list(ex.map(one, names))
