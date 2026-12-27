#!/usr/bin/env python3
"""Підписи на картинках столів: номер і назва біля кожної деталі (укр. / англ.).
   <python Blender> -B label.py <тека картинок tools/bambu/pics.py> [файл-стіл …]      → pics/uk/*.jpg, pics/en/*.jpg
   Номери й назви — ті самі, що у файлах .3mf (tools/bambu/plan.py бере їх з обох parts.py). Місце підпису — вільне поле
   картинки якомога ближче до деталі, кінець риски — на самій деталі (вершина її STL). Малює headless Chrome."""
import base64, glob, json, math, os, pathlib, sys, time
import numpy as np, OpenImageIO as oiio
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); B = os.path.abspath(H + "/../.."); sys.path[:0] = [B + "/tools/flash-wizard/test", B + "/tools/bambu"]
import plan
from chrome import Chrome, Page
W, HH, FS, PAD, EL = 1100, 860, 30, 16, math.radians(48)
def width(t): return sum(.66 if c.isupper() or c in "ШЩМЖЮФшщмжюфmwMW—" else .30 if c in " .,:;'іїl|!()·" else .55 for c in t) * FS
def points(key, at, px, k):
    """вершини STL деталі в пікселях картинки"""
    d = np.fromfile(plan.P[key][3], np.uint8)[84:].reshape(-1, 50)[:, 12:48].copy().view("<f4").reshape(-1, 3); lo, hi = d.min(0), d.max(0); d = np.unique(np.round(d, 1), axis=0); c = (lo + hi) / 2
    x, y, z = d[:, 0] - c[0], d[:, 1] - c[1], d[:, 2] - hi[2]; return np.stack([px[0] + x * k, px[1] - (y * math.sin(EL) + z * math.cos(EL)) * k], 1)
def place(png, parts):
    """[(прямокутник підпису, кінець риски)] для груп однакових деталей"""
    i = oiio.ImageInput.open(png); a = i.read_image("uint8")[..., :3].astype(int); i.close(); busy = (a.max(2) < 128) | (a[..., 0] - a[..., 2] > 70); s = np.zeros((HH + 1, W + 1)); s[1:, 1:] = busy.cumsum(0).cumsum(1); out = [None] * len(parts); done = []
    for g in sorted(range(len(parts)), key=lambda g: len(parts[g]["at"])):
        p = parts[g]; w, h = int(width(p["t"]) + (width(p["n"]) + 30 if p["n"] else 0) + 2 * PAD), FS + 18; X, Y = np.meshgrid(np.arange(8, W - w - 8, 8), np.arange(8, HH - h - 8, 8)); best = None
        c = (s[Y + h, X + w] - s[Y, X + w] - s[Y + h, X] + s[Y, X]) * 1.0
        for q in done: c += np.clip(np.minimum(X + w, q[2] + 10) - np.maximum(X, q[0] - 10), 0, None) * np.clip(np.minimum(Y + h, q[3] + 10) - np.maximum(Y, q[1] - 10), 0, None) * 50.
        for pt in p["pts"]:
            pt = pt[:: max(1, len(pt) // 1500)]; d = np.full(X.shape, 1e9)
            for u, v in pt: d = np.minimum(d, np.hypot(np.maximum(np.maximum(X - u, u - X - w), 0), np.maximum(np.maximum(Y - v, v - Y - h), 0)))
            t = c + d * 14 + np.abs(X + w / 2 - pt[:, 0].mean()) * 1.5 + np.where(d < 8, 600, 0); j = np.unravel_index(t.argmin(), t.shape)
            if best is None or t[j] < best[0]:
                r = (int(X[j]), int(Y[j]), int(X[j]) + w, int(Y[j]) + h); m = np.array([(r[0] + r[2]) / 2, (r[1] + r[3]) / 2]); e = np.hypot(np.maximum(np.maximum(r[0] - pt[:, 0], pt[:, 0] - r[2]), 0), np.maximum(np.maximum(r[1] - pt[:, 1], pt[:, 1] - r[3]), 0)) + np.abs(pt[:, 0] - m[0]) * .2; o = np.argsort(e); tip = pt[o[0]]
                y, x = np.nonzero(busy[max(0, int(tip[1]) - 26):int(tip[1]) + 27, max(0, int(tip[0]) - 26):int(tip[0]) + 27]); q = np.array([x.mean() + max(0, int(tip[0]) - 26), y.mean() + max(0, int(tip[1]) - 26)]) if len(x) else tip; n = np.hypot(*(q - tip)); tip = tip + (q - tip) * min(1, 11 / n) if n > .1 else tip; best = (t[j], r, tuple(tip))
        out[g] = best[1:]; done.append(best[1])
    return out
def html(img, parts, pl):
    o = ""
    for (a, (tx, ty)) in pl:
        mx, my = min(max(tx, a[0] + 26), a[2] - 26), min(max(ty, a[1] + 10), a[3] - 10); o += '<path d="M%.1f %.1fL%.1f %.1f" stroke="#fff" stroke-width="7" stroke-linecap="round"/><path d="M%.1f %.1fL%.1f %.1f" stroke="#22272b" stroke-width="3" stroke-linecap="round"/><circle cx="%.1f" cy="%.1f" r="6" fill="#22272b" stroke="#fff" stroke-width="2.5"/>' % (tx, ty, mx, my, tx, ty, mx, my, tx, ty)
    t = "".join('<div class="t" style="left:%dpx;top:%dpx;width:%dpx;height:%dpx">%s<span>%s</span></div>' % (a[0], a[1], a[2] - a[0], a[3] - a[1], "<b>%s</b>" % p["n"] if p["n"] else "", p["t"]) for p, (a, _) in zip(parts, pl))
    return '<!doctype html><meta charset="utf-8"><style>*{margin:0;box-sizing:border-box}body{width:%dpx;height:%dpx;position:relative;background:#fff;overflow:hidden}img,svg{position:absolute;left:0;top:0;width:%dpx;height:%dpx}.t{position:absolute;display:flex;align-items:center;justify-content:center;gap:9px;background:#fff;border-radius:%dpx;font:%dpx/1 "PT Sans";color:#22272b;white-space:nowrap;box-shadow:0 1px 5px #0005}b{background:#ee7f00;color:#fff;border-radius:99px;padding:3px 10px 1px;font-size:.92em}</style><img src="%s"><svg>%s</svg>%s' % (W, HH, W, HH, FS, FS, img, o, t)
if __name__ == "__main__":
    src = os.path.abspath(sys.argv[1]); nm = plan.names(); ch = Chrome("--force-color-profile=srgb", "--allow-file-access-from-files"); tmp = os.path.join(os.environ.get("TMPDIR", "/tmp"), "bambu-label.html"); n = 0
    for f in sorted(glob.glob(src + "/*-doc.json")):
        name = os.path.basename(f)[:-9]
        if sys.argv[2:] and name not in sys.argv[2:]: continue
        j = json.load(open(f, encoding="utf-8")); png = f[:-5] + ".png"; far = max(j["parts"], key=lambda p: abs(p["at"][0])); k = (far["px"][0] - W / 2) / far["at"][0] if abs(far["at"][0]) > 1 else W / 188; g = {}
        for p in j["parts"]: q = g.setdefault(p["key"], dict(at=[], pts=[])); q["at"].append(p["at"]); q["pts"].append(points(p["key"], p["at"], p["px"], k))
        for lang in ("uk", "en"):
            ps = [dict(q, n=nm[key][0], t=nm[key][1 if lang == "uk" else 2] + (" ×%d" % len(q["at"]) if len(q["at"]) > 1 else "")) for key, q in g.items()]
            open(tmp, "w", encoding="utf-8").write(html(pathlib.Path(png).as_uri(), ps, place(png, ps))); pg = Page(ch, W, HH, lang=lang); pg.go(pathlib.Path(tmp).as_uri()); time.sleep(.2)
            d = pg.ch.call("Page.captureScreenshot", pg.sid, format="jpeg", quality=88, clip=dict(x=0, y=0, width=W, height=HH, scale=1)); out = os.path.join(H, "pics", lang, name + ".jpg"); os.makedirs(os.path.dirname(out), exist_ok=True); open(out, "wb").write(base64.b64decode(d["data"])); pg.close(); n += 1
    ch.close(); print("картинок", n)
