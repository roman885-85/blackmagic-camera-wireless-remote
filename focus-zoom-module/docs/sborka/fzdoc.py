# FZ-1 · листы документации: рамка, номера деталей с выносками, размеры, таблицы → HTML (печать в PDF — Chrome)
import json, math, os, html, subprocess, re, time
import parts as K
from parts import I
D = os.environ.get("FZ_SRC") or os.path.dirname(os.path.abspath(__file__)); LANG = os.environ.get("FZ_LANG", "uk"); W = os.environ.get("FZ_WORK", "/tmp/fz1-sborka-" + LANG); SRC = os.environ.get("FZ_OUT", D + "/snimki"); SET = os.path.basename(os.path.normpath(SRC)); OR, INK, GREY, LINE = "#f07d00", "#1d1f22", "#5b5f66", "#c9ccd1"
esc = lambda s: html.escape(str(s), quote=False)
def snim(name): e = "%s-%s/%s" % (os.path.normpath(SRC), LANG, name); return e if os.path.exists(e + ".json") else "%s/%s" % (SRC, name)      # снимок с экраном на языке выпуска, если есть (папка snimki-en)


CHIPS = []                                                                       # номера в тексте: (ключ, что стоит перед ним) — для проверки
def rich(s):
    """**жирно**, `файл`, ⚠ → оранжевым; {#ключ} → номер детали в кружке; {!3} → шаг"""
    s = esc(s)
    for m in re.finditer(r"\{#(\w+)\}", s): CHIPS.append((m.group(1), re.sub(r"\{[#@!][^}]*\}|\*\*|`", "", s[:m.start()])[-46:], s[max(0, m.start() - 46):m.end()]))
    s = re.sub(r"\{#(\w+)\}", lambda m: '<span class="ni%s">%d</span>' % (" n1" if I[m.group(1)].n < 10 else "", I[m.group(1)].n), s); s = re.sub(r"\{!([^}]+)\}", r'<span class="ns">\1</span>', s)
    s = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", s); s = re.sub(r"`(.+?)`", r"<code>\1</code>", s); return s.replace("Г-подібн", "Г-\u2060подібн").replace("L-shaped", "L-\u2060shaped").replace("⚠", '<span class="wr">⚠</span>').replace("\n", "<br>")


class Cam:
    """камера снимка: точка модели (мм) → доля кадра; точки деталей из name.json"""
    def __init__(s, name):
        s.j = json.load(open(snim(name) + ".json")); s.w, s.h = s.j["w"], s.j["h"]; s.parts = {p["name"]: p for p in sorted(s.j["parts"], key=lambda p: p["n"])}
    def uv(s, p):
        j = s.j; d = [p[i] - j["eye"][i] for i in range(3)]; dot = lambda v: sum(d[i] * v[i] for i in range(3)); x, y, z = dot(j["r"]), dot(j["u"]), dot(j["f"])
        k = s.h / j["cam"] if j["ortho"] else s.h / 2 / math.tan(math.radians(j["cam"] / 2)) / z
        return .5 + x * k / s.w, .5 - y * k / s.h
    def part(s, n):
        p = s.parts.get(n)
        if not p: raise KeyError("нет детали %s; есть: %s" % (n, " ".join(s.parts)))
        if not p["n"]: raise KeyError("деталь %s не видна" % n)
        return (p["x"] + .5) / s.w, (p["y"] + .5) / s.h
    def box(s, n): b = s.parts[n]["box"]; return b[0] / s.w, b[1] / s.h, (b[2] + 1) / s.w, (b[3] + 1) / s.h


WARN = []; NEED = {}; DPI = float(os.environ.get("FZ_DPI", 300)); Q = os.environ.get("FZ_Q", "84")
def jpg(name, px=0):
    """путь JPEG для листа; размер выбирает prepare() — по самому крупному показу на листах"""
    NEED[name] = max(NEED.get(name, 0), px); return "img-%s/%s.jpg" % (SET, name)


def prepare():
    """PNG (или JPEG) снимков → JPEG нужного размера (DPI на листе)"""
    from concurrent.futures import ThreadPoolExecutor
    os.makedirs("%s/img-%s" % (W, SET), exist_ok=True)
    def one(name):
        src = snim(name) + ".png"; src = src if os.path.exists(src) else src[:-3] + "jpg"; dst = "%s/img-%s/%s.jpg" % (W, SET, name)
        long = max(Cam(name).w, Cam(name).h); px = min(long, int(math.ceil(NEED[name] / 40) * 40)); key = "%s %s %d %d" % (src, Q, px, os.path.getmtime(src))
        if os.path.exists(dst) and os.path.exists(dst + ".key") and open(dst + ".key").read() == key: return
        subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", Q, "-Z", str(px), src, "--out", dst], check=True, stdout=subprocess.DEVNULL); open(dst + ".key", "w").write(key)
    with ThreadPoolExecutor(4) as ex: list(ex.map(one, NEED))


CW = json.load(open(D + "/ptsans.json", encoding="utf-8"))                      # ширина букв PT Sans, 1/1000 кегля
def tw(s, fs, w=400): return sum(CW[str(w)].get(c, 560) for c in s) * fs / 1000


def wrap(s, mx, fs, w=400):
    """перенос подписи по словам: строк — как можно меньше, длина строк — поровну"""
    ws = s.split(" "); best = None
    for n in range(1, len(ws) + 1):
        def go(i, k):
            if k == 1: q = " ".join(ws[i:]); return (tw(q, fs, w), [q])
            return min(((max(tw(" ".join(ws[i:j]), fs, w), r[0]), [" ".join(ws[i:j])] + r[1]) for j in range(i + 1, len(ws) - k + 2) for r in [go(j, k - 1)]), key=lambda z: z[0])
        best = go(0, n)
        if best[0] <= mx: break
    return best[1]


def spread(v, sz, lo, hi):
    """v — желаемые места (уже в нужном порядке), sz — размер каждого вдоль оси; раздвинуть с наименьшим сдвигом (изотонная регрессия)"""
    n = len(v)
    if not n: return []
    of = [0]
    for i in range(1, n): of.append(of[-1] + (sz[i - 1] + sz[i]) / 2)
    lo, hi = lo + sz[0] / 2, hi - sz[-1] / 2; k = 1
    if of[-1] > hi - lo: k = (hi - lo) / of[-1]; of = [q * k for q in of]
    bl = []
    for q in (v[i] - of[i] for i in range(n)):
        bl.append([q, 1])
        while len(bl) > 1 and bl[-2][0] > bl[-1][0]: a, b = bl.pop(), bl.pop(); bl.append([(a[0] * a[1] + b[0] * b[1]) / (a[1] + b[1]), a[1] + b[1]])
    f = [q for q, c in bl for _ in range(c)]; return [min(max(q, lo), hi - of[-1]) + of[i] for i, q in enumerate(f)]


def cross(a, b, c, d):
    """пересекаются ли отрезки ab и cd (касание концов не считается)"""
    s = lambda p, q, r: (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0]); return s(a, b, c) * s(a, b, d) < -1e-9 and s(c, d, a) * s(c, d, b) < -1e-9


def num(x, y, n, r=2.55, fs=None):
    n = str(n); fs = fs or (3.0 if len(n) < 3 else 2.35); return '<circle cx="%.2f" cy="%.2f" r="%g" fill="%s"/><text x="%.2f" y="%.2f" class="n" font-size="%g">%s</text>' % (x, y, r, OR, x, y + fs * .355, fs, esc(n))


def leader(x0, y0, x1, y1, dot=True):
    s = '<path d="M%.2f %.2fL%.2f %.2f" stroke="#fff" stroke-width=".75" opacity=".8" fill="none"/><path d="M%.2f %.2fL%.2f %.2f" stroke="%s" stroke-width=".2" fill="none"/>' % (x0, y0, x1, y1, x0, y0, x1, y1, INK)
    return s + ('<circle cx="%.2f" cy="%.2f" r=".72" fill="%s" stroke="#fff" stroke-width=".25"/>' % (x1, y1, OR) if dot else "")


def text(x, y, s, fs=2.9, a="start", w=400, c=INK, halo=0, rot=0, lh=None):
    t = ' transform="rotate(%g %.2f %.2f)"' % (rot, x, y) if rot else ""; ls = str(s).split("\n"); o = ""
    for i, l in enumerate(ls): o += '<text x="%.2f" y="%.2f" font-size="%g" text-anchor="%s" font-weight="%d" fill="%s"%s%s>%s</text>' % (x, y + i * (lh or fs * 1.18), fs, a, w, c, ' paint-order="stroke" stroke="#fff" stroke-width="%g" stroke-linejoin="round"' % halo if halo else "", t, esc(l))
    return o


class Fig:
    """снимок + слой SVG в миллиметрах листа. w × h — рамка, в которую вписать; pad — поля под номера (л, в, п, н)"""
    def __init__(s, name, w, h=999, pad=(0, 0, 0, 0), crop=(0, 0, 1, 1), bg=None):
        s.name, s.pad = name, pad; s.cam = Cam(name); c = s.cam; s.crop = crop; asp = c.w * (crop[2] - crop[0]) / (c.h * (crop[3] - crop[1])); iw = w - pad[0] - pad[2]; ih = iw / asp
        if ih + pad[1] + pad[3] > h: ih = h - pad[1] - pad[3]; iw = ih * asp
        s.iw, s.ih = iw, ih; s.W, s.H = iw + pad[0] + pad[2], ih + pad[1] + pad[3]; s.o = []; s.src = jpg(name); s.bg = bg
    def at(s, t):
        u, v = t if isinstance(t, tuple) and len(t) == 2 else s.cam.uv(t) if isinstance(t, tuple) else s.cam.part(t); c = s.crop
        return s.pad[0] + (u - c[0]) / (c[2] - c[0]) * s.iw, s.pad[1] + (v - c[1]) / (c[3] - c[1]) * s.ih
    @property
    def mm(s): return s.ih / (s.cam.j["cam"] * (s.crop[3] - s.crop[1]))        # мм листа на мм модели (ortho)
    def calls(s, L, fs=2.75, r=2.55, wt=30, gap=.9):
        """подписи деталей: (ключ из parts.py, цель | [цели], сторона l r t b[, к-сть[, своя подпись вместо имени]]) → кружок с номером и имя рядом; без номера — только имя.
        Цель — имя детали снимка (сверяется с parts.SNAP), точка модели (x, y, z) или доля кадра (u, v)"""
        S = {"l": [], "r": [], "t": [], "b": []}; lh = fs * 1.13; s.keys = getattr(s, "keys", []); s.marks = getattr(s, "marks", [])
        for c in L:
            key, ts, sd = c[0], c[1] if isinstance(c[1], list) else [c[1]], c[2]
            if os.environ.get('FZ_DRAFT'):
                ts = [q for q in ts if not isinstance(q, str) or q in s.cam.parts]
                if not ts: WARN.append("%s: чернетка, немає %s" % (s.name, key)); continue
            for q in ts:
                if isinstance(q, str) and s.cam.parts[q].get("d", 9) * s.iw / (s.cam.w * (s.crop[2] - s.crop[0])) < .3: WARN.append("%s: %s (%s) видно лише краєчком" % (s.name, key, q))
                if isinstance(q, str) and key not in K.allowed(s.name, q): raise SystemExit("%s: %s подписана как %s, можно только %s" % (s.name, q, key, K.allowed(s.name, q)))
            P = [s.at(t) for t in ts]; s.keys.append(key); s.marks += [(key, q, p) for q, p in zip(ts, P)]; n = K.num(key); nm = c[4] if len(c) > 4 else K.name(key); mx = (s.pad[0] if sd == "l" else s.pad[2]) - (2 * r + 1.4 if n else .8) if sd in "lr" else wt
            q = " ×%s" % c[3] if len(c) > 3 and c[3] else ""; T = wrap(nm + q.replace(" ", "\u00a0"), mx, fs, 400 if n else 700); w = max(tw(x, fs, 400 if n else 700) for x in T); h = len(T) * lh
            S[sd].append(dict(n=n, P=P, T=T, sz=max(h, 2 * r if n else 0) + gap if sd in "lr" else max(w, 2 * r) + 2.4, a=(sum(p[0] for p in P) / len(P), sum(p[1] for p in P) / len(P)), w=w))
        for sd, Q in S.items():
            if not Q: continue
            ax = 1 if sd in "lr" else 0; hi = s.H if ax else s.W; Q.sort(key=lambda q: q["a"][ax]); x0 = {"l": s.pad[0] - r - .1, "r": s.W - s.pad[2] + r + .1, "t": s.pad[1] - r - .1, "b": s.H - s.pad[3] + r + .1}[sd]
            def place(Q): return spread([q["a"][ax] for q in Q], [q["sz"] for q in Q], 0, hi)
            def cost(Q):
                v = place(Q); E = [((x0, p) if ax else (p, x0), t) for q, p in zip(Q, v) for t in q["P"]]; G = [i for i, q in enumerate(Q) for _ in q["P"]]
                return sum(cross(*E[i], *E[j]) for i in range(len(E)) for j in range(i) if G[i] != G[j]), sum(abs(p - q["a"][ax]) for q, p in zip(Q, v))
            c = cost(Q); go = True
            while go:
                go = False
                for i in range(len(Q)):
                    for j in range(i):
                        R = Q[:]; R[i], R[j] = R[j], R[i]; d = cost(R)
                        if d[0] < c[0] or d[0] == c[0] and d[1] < c[1] - .5: Q, c, go = R, d, True
            for q, p in zip(Q, place(Q)):
                x, y = (x0, p) if ax else (p, x0); T, n = q["T"], q["n"]; w = 400 if n else 700
                for a, b in q["P"]: s.o.append(leader(x if n or not ax else x + (r if sd == "l" else -r) + (.1 if sd == "l" else -.1), y if n or ax else y + (r if sd == "t" else -r), a, b))
                if n: s.o.append(num(x, y, n, r))
                if ax: X = x + (-r - .7 if sd == "l" else r + .7) if n else x + (r - .5 if sd == "l" else .5 - r); s.o.append(text(X, y - (len(T) - 1) * lh / 2 + fs * .35, "\n".join(T), fs, "end" if sd == "l" else "start", w, lh=lh))
                else: Y = (y - r - .8 - (len(T) - 1) * lh if n else y + r - 1.1 - (len(T) - 1) * lh) if sd == "t" else (y + r + fs * .86 if n else y - r + fs * .95); s.o.append(text(x, Y, "\n".join(T), fs, "middle", w, lh=lh))
            vs = place(Q); mg = gap if ax else 2.4
            if any(vs[i + 1] - vs[i] < (Q[i]["sz"] + Q[i + 1]["sz"]) / 2 - mg for i in range(len(Q) - 1)): WARN.append("%s: виноски зі сторони %s налягають одна на одну" % (s.name, sd))
            if c[0]: WARN.append("%s: выноски со стороны %s пересекаются %d раз" % (s.name, sd, c[0]))
        return s
    def dim(s, p1, p2, off, txt=None, ax="h", fs=3.0, side=None):
        """размер между точками модели p1, p2 (или долями кадра); off — координата размерной линии, мм листа"""
        (x1, y1), (x2, y2) = s.at(p1), s.at(p2); L = 'stroke="%s" stroke-width=".18" fill="none"' % INK; ah = lambda x, y, d: '<path d="M%.2f %.2fl%.2f %.2fl%.2f %.2fz" fill="%s"/>' % ((x, y, d * 1.9, -.36, 0, .72, INK) if ax == "h" else (x, y, -.36, d * 1.9, .72, 0, INK))
        if ax == "h":
            e = .9 if off > max(y1, y2) else -.9; a, b = min(x1, x2), max(x1, x2); s.o.append('<path d="M%.2f %.2fV%.2fM%.2f %.2fV%.2fM%.2f %.2fH%.2f" %s/>' % (x1, y1, off + e, x2, y2, off + e, a, off, b, L)); val = txt or "%g" % round(abs(x2 - x1) / s.mm, 1); small = b - a < len(val) * fs * .55 + 3
            s.o.append(ah(a, off, 1 if not small else -1) + ah(b, off, -1 if not small else 1)); s.o.append(text((a + b) / 2 if not small else b + 2.4, off - .7 if not small else off + fs * .35, val, fs, "middle" if not small else "start", halo=.7))
        else:
            e = .9 if off > max(x1, x2) else -.9; a, b = min(y1, y2), max(y1, y2); s.o.append('<path d="M%.2f %.2fH%.2fM%.2f %.2fH%.2fM%.2f %.2fV%.2f" %s/>' % (x1, y1, off + e, x2, y2, off + e, off, a, b, L)); val = txt or "%g" % round(abs(y2 - y1) / s.mm, 1); small = b - a < fs + 3.2
            s.o.append(ah(off, a, 1 if not small else -1) + ah(off, b, -1 if not small else 1)); s.o.append(text(off - .7, (a + b) / 2, val, fs, "middle", halo=.7, rot=-90) if not small and side is None else text(off + (1.1 if (side or "r") == "r" else -1.1), (a + b) / 2 + fs * .35, val, fs, "start" if (side or "r") == "r" else "end", halo=.7))
        return s
    def add(s, x): s.o.append(x); return s
    def svg(s, cls="fig", style=""):
        c = s.crop; iw, ih = s.iw / (c[2] - c[0]), s.ih / (c[3] - c[1]); NEED[s.name] = max(NEED[s.name], max(iw, ih) / 25.4 * DPI); im = '<image href="%s" x="%.2f" y="%.2f" width="%.2f" height="%.2f" preserveAspectRatio="none"/>' % (s.src, -c[0] * iw - .12, -c[1] * ih - .12, iw + .24, ih + .24)
        return '<svg class="%s" style="%s" width="%.2fmm" height="%.2fmm" viewBox="0 0 %.2f %.2f"><svg x="%.2f" y="%.2f" width="%.2f" height="%.2f" viewBox="0 0 %.2f %.2f">%s</svg>%s</svg>' % (cls, style, s.W, s.H, s.W, s.H, s.pad[0], s.pad[1], s.iw, s.ih, s.iw, s.ih, im, "".join(s.o))
    __str__ = svg


def pic(name, w, h=999, **k): return Fig(name, w, h, **k).svg()


def cut(name, parts, w, h, m=.012, **k):
    """вырезка из снимка вокруг деталей parts (доля кадра m — поле)"""
    c = Cam(name); B = [c.box(q) for q in (parts if isinstance(parts, (list, tuple)) else [parts])]; my = m * c.w / c.h; return Fig(name, w, h, crop=(max(0, min(q[0] for q in B) - m), max(0, min(q[1] for q in B) - my), min(1, max(q[2] for q in B) + m), min(1, max(q[3] for q in B) + my)), **k)


def table(head, rows, widths=None, cls=""):
    cg = "<colgroup>" + "".join('<col style="width:%s">' % (w if isinstance(w, str) else "%gmm" % w) for w in widths) + "</colgroup>" if widths else ""; o = '<table class="%s">%s' % (cls, cg)
    if head: o += "<thead><tr>" + "".join("<th>%s</th>" % rich(h) for h in head) + "</tr></thead>"
    o += "<tbody>"
    for r in rows:
        if isinstance(r, str): o += '<tr class="grp"><td colspan="%d">%s</td></tr>' % (len(head or rows[1]), rich(r)); continue
        o += "<tr>" + "".join("<td>%s</td>" % (c if str(c).startswith("<") else rich(c)) for c in r) + "</tr>"
    return o + "</tbody></table>"


nb = lambda k: '<span class="nb">%d</span>' % I[k].n                             # номер детали в кружке: только из parts.py
sq = lambda n: '<span class="ns">%s</span>' % esc(n)                              # номер шага или этапа: тёмный квадрат, чтобы не путать с деталью
def ul(L, cls=""): return '<ul class="%s">' % cls + "".join("<li>%s</li>" % (x if x.startswith("<") else rich(x)) for x in L) + "</ul>"
def ol(L, start=1, cls=""): return '<ol class="st %s">' % cls + "".join('<li><span class="sn">%s.</span><div>%s</div></li>' % (i + start, x if x.startswith("<") else rich(x)) for i, x in enumerate(L)) + "</ol>"
def bom(rows, w, head=None, cls="sm c1 ic", groups=True):
    """таблица деталей в порядке номеров: строка — (ключ, к-сть, примечание, …); заголовки групп — из parts.py"""
    o, g = [], None; assert len({q[0] for q in rows}) == len(rows), "деталь в таблице дважды"
    for q in sorted(rows, key=lambda q: (list(K.GROUPS).index(I[q[0]].g) if groups else 0, I[q[0]].n)):
        v = I[q[0]]
        if groups and v.g != g: g = v.g; o.append(K.GROUPS[g][K.L_])
        o.append((nb(q[0]), v.name) + tuple(q[1:]))
    return table(head or ["№", {"uk": "Назва", "en": "Name"}[LANG], {"uk": "К-сть", "en": "Qty"}[LANG], {"uk": "Примітка", "en": "Note"}[LANG]], o, w, cls)
def p(s, cls=""): return '<p class="%s">%s</p>' % (cls, rich(s))
def h2(s): return "<h2>%s</h2>" % rich(s)
def h3(s): return "<h3>%s</h3>" % rich(s)
def card(s, cls=""): return '<div class="card %s">%s</div>' % (cls, s)
def cols(w, *c, gap=5): return '<div class="cols" style="grid-template-columns:%s;gap:%gmm">%s</div>' % (w, gap, "".join("<div>%s</div>" % x for x in c))
def warn(s): return '<div class="warn">%s</div>' % rich(s)
def cap(s): return '<div class="cap">%s</div>' % rich(s)

PAGES = []
DATA = {}                                                                         # таблиці, які з цих самих рядків беруть малі інструкції (docs/instruktsii/mdpdf.py)
def page(title, body, sub="", part="", cls="", key=None): PAGES.append(dict(title=title, body=body, sub=sub, part=part, cls=cls, key=key))
# ссылка на лист (в PDF нажимается): {@ключ} → его номер; {@a-b} — от листа a до листа b

CSS = """
@page{size:297mm 210mm;margin:0}*{box-sizing:border-box}a{color:inherit;text-decoration:none}html,body{margin:0;padding:0;background:#fff;color:%(INK)s;font:3.3mm/1.36 "PT Sans",sans-serif;-webkit-print-color-adjust:exact}
.p{position:relative;width:297mm;height:210mm;overflow:hidden;page-break-after:always;break-after:page}.p:last-child{page-break-after:auto;break-after:auto}
.fr{position:absolute;left:10mm;top:5mm;right:5mm;bottom:5mm;border:.5mm solid %(INK)s;pointer-events:none}
.tb{position:absolute;left:10mm;right:5mm;bottom:5mm;height:10.5mm;border:.5mm solid %(INK)s;display:grid;grid-template-columns:47mm 1fr 62mm 26mm 27mm;font-size:3mm;background:#fff}
.tb>div{border-left:.25mm solid %(INK)s;padding:.7mm 2mm;display:flex;flex-direction:column;justify-content:center;line-height:1.2;white-space:nowrap;overflow:hidden}.tb>div:first-child{border-left:0;font:700 4.4mm "PT Sans";flex-direction:row;align-items:center;justify-content:flex-start;gap:2mm}.tb i{font-style:normal;color:%(GREY)s;font-size:2.3mm}
.tb b{font-size:3.5mm}.ct{position:absolute;left:14mm;top:8.5mm;right:9mm;bottom:18mm}
h1{font:700 6.3mm/1.12 "PT Sans";margin:0;padding-left:3.6mm;border-left:1.6mm solid %(OR)s}.sub{color:%(GREY)s;font-size:3.25mm;margin:.9mm 0 0 5.2mm;line-height:1.3}.hd{margin-bottom:3mm}
h2{font:700 4.15mm/1.2 "PT Sans";margin:0 0 1.4mm}h3{font:700 3.35mm/1.25 "PT Sans";margin:1.8mm 0 .7mm;color:%(OR)s}p{margin:0 0 1.5mm}ul{margin:0 0 1.5mm;padding-left:4mm}li{margin:0 0 .75mm}li::marker{color:%(OR)s}
ol.st{list-style:none;margin:0 0 1.5mm;padding:0}ol.st>li{display:grid;grid-template-columns:4.4mm 1fr;gap:1.4mm;margin-bottom:1.2mm}
.nb{display:inline-flex;align-items:center;justify-content:center;min-width:5mm;height:5mm;border-radius:2.5mm;background:%(OR)s;color:#fff;font:700 3mm/1 "PT Sans";padding:0 1mm;vertical-align:0}
.ni{background:%(OR)s;color:#fff;font:700 2.5mm/1 "PT Sans";padding:.57mm .62mm .27mm;border-radius:2mm;position:relative;top:-.12mm;margin:0 .15mm;white-space:nowrap}.ni.n1{padding:.57mm 1.19mm .27mm}
.ns{display:inline-flex;align-items:center;justify-content:center;min-width:4.6mm;height:4.6mm;border-radius:.7mm;background:%(INK)s;color:#fff;font:700 3mm/1 "PT Sans";padding:0 1.3mm;vertical-align:0;white-space:nowrap}.sn{font-weight:700;text-align:right}
.tk{display:inline-block;width:2.7mm;height:2.7mm;border:.25mm solid %(GREY)s;border-radius:.4mm;vertical-align:-.35mm}
.cols{display:grid;align-items:start}table{border-collapse:collapse;width:100%%;font-size:2.95mm;line-height:1.24}th{font-weight:700;text-align:left;border-bottom:.35mm solid %(INK)s;padding:.6mm 1.3mm;vertical-align:bottom}td{border-bottom:.15mm solid %(LINE)s;padding:.62mm 1.3mm;vertical-align:top}
table+h2,table+p,table+ul,.cols+p,.cols+ol.st,table+ol.st,.fig+ol.st{margin-top:2.4mm}tr.grp td{font-weight:700;color:%(OR)s;border-bottom:.25mm solid %(OR)s;padding-top:1.4mm}table.sm{font-size:2.7mm}table.sm td{padding:.42mm 1.1mm}table.sm .nb{min-width:4.3mm;height:4.3mm;font-size:2.7mm;padding:0 .7mm}table.c1 tr:not(.grp) td:first-child{line-height:0}table tr.grp td:first-child{text-align:left}table.dn td{padding:.2mm 1.1mm}table.dn .nb{min-width:4.05mm;height:4.05mm;font-size:2.55mm}table.dx{font-size:2.6mm}table.dx td{padding:.06mm 1.1mm}table.dx .nb{min-width:3.75mm;height:3.75mm;font-size:2.4mm}table.dn tr.grp td{padding-top:.5mm}table.xs{font-size:2.45mm;line-height:1.2}table.xs td{padding:.32mm .9mm}table.c1 td:first-child,table.c1 th:first-child{text-align:center}
code{font:2.85mm "PT Mono",monospace;background:#f1f2f4;padding:0 .7mm;border-radius:.6mm;white-space:nowrap}.card{background:#f8f8f8;border:.25mm solid #e2e4e8;border-radius:2mm;padding:2.6mm 3mm;margin-bottom:3mm}.card>:last-child{margin-bottom:0}
.warn{border-left:1mm solid %(OR)s;background:#fff5ea;padding:1.6mm 2.4mm;margin:0 0 2.5mm;border-radius:0 1.2mm 1.2mm 0}.wr{color:%(OR)s;font-weight:700}.cap{color:%(GREY)s;font-size:2.85mm;line-height:1.25;text-align:center;margin:.6mm 0 2mm}.fig{display:block;margin:0 auto;overflow:visible}svg text{font-family:"PT Sans",sans-serif}svg .n{fill:#fff;font-weight:700;text-anchor:middle}
table+p,table+.warn,.fig+ul,.fig+p{margin-top:2mm}table.big{font-size:3.15mm}table.big td{padding:.85mm 1.4mm}.ic td{vertical-align:middle}.mut{color:%(GREY)s}table.toc td{border-bottom:.15mm dotted %(LINE)s;padding:.3mm 1.1mm;line-height:1.12}table.toc tr.grp td{border-bottom:.25mm solid %(OR)s;padding-top:.9mm}.tr{text-align:right}
""" % globals()


UNITS = "мм²|мм|см|мА|мкФ|мВ|нФ|кОм|МГц|ГГц|кг|м|г|В|А|с|Н|°C|mm²|mm|cm|mA|mV|µF|nF|kΩ|MHz|GHz|AWG|kg|kN|m|g|V|A|W|s|N|%"
def glue(t):
    """текст между тегами: десятичная точка в английском; размер, диапазон и единица не переносятся на другую строку"""
    if LANG == "en": t = re.sub(r"(?<=\d),(?=\d)", ".", t)
    t = re.sub(r"(?<=[\dØ″]) × (?=[\dØ])", "\u00a0×\u00a0", t); t = re.sub(r"(?<=[≈~±−]) (?=\d)", "\u00a0", t); t = re.sub(r"(?<=\d) (?=(?:%s)(?![\w²]))" % UNITS, "\u00a0", t)
    t = re.sub(r"(?<=\d) → (?=\d)", "\u00a0→\u00a0", t); t = re.sub(r"(?<=[^\s>]) (?=[—→] )", "\u00a0", t); t = re.sub(r"\b(DIN|ISO) (?=\d)", "\\1\u00a0", t)
    t = re.sub(r"(?<=\d)–(?=[\d+−])", "\u2060–\u2060", t); t = re.sub(r"(?<=[A-Z\d″])-(?=[A-Z\d])|(?<=\bV)-(?=\w)", "\u2060-\u2060", t)
    return re.sub(r"\b((?:[Bb]racket|[Кк]ронштейн(?:и|а|у|ом|ів)?|[Аа]ркуш[а-яії]*|[Ss]heets?|[Кк]рок[а-яії]*|[Ss]teps?)) (?=[RL\d]\b|\d)", "\\1\u00a0", t)


NM = {"uk": ("FZ-1 — складальне креслення та документація", "Привід фокуса й зуму для BMPCC 4K", "Випуск %s від" % os.environ.get("FZ_ISS", "8" if os.environ.get("FZ_ONLY") else "8.1"), "Аркуш / аркушів"), "en": ("FZ-1 — assembly drawings and documentation", "Focus and zoom drive for the BMPCC 4K", "Issue %s of" % os.environ.get("FZ_ISS", "8" if os.environ.get("FZ_ONLY") else "8.1"), "Sheet / sheets")}[LANG]
def write(path, date, doc="FZ-1"):
    n = len(PAGES); o = ['<!DOCTYPE html><html lang="%s"><meta charset="utf-8"><title>%s</title><style>%s</style><body>' % (LANG, NM[0], CSS)]
    for i, q in enumerate(PAGES):
        b = q["body"](i + 1, PAGES) if callable(q["body"]) else q["body"]
        if q["cls"] == "cover": o.append('<section class="p cover">%s</section>' % b); continue
        o.append('<section class="p %s" id="p%d"><div class="fr"></div><div class="ct"><div class="hd"><h1>%s</h1>%s</div>%s</div><div class="tb"><div><span>%s</span></div><div><b>%s</b></div><div><i>%s</i><span>%s</span></div><div><i>%s</i>%s</div><div><i>%s</i><b>%d / %d</b></div></div></section>' % (q["cls"], i + 1, rich(q["title"]), '<div class="sub">%s</div>' % rich(q["sub"]) if q["sub"] else "", b, "FZ-1", rich(q["title"]), NM[1], esc(q["part"]), NM[2], date, NM[3], i + 1, n))
    KEY = {q["key"]: i + 1 for i, q in enumerate(PAGES) if q["key"]}; bad = set()
    def ref(m):
        a = m.group(1).split(":")
        if any(x not in KEY for x in a): bad.update(x for x in a if x not in KEY); return "?"
        return "–".join('<a href="#p%d">%d</a>' % (KEY[x], KEY[x]) for x in a)
    T_ = {q["title"] for q in PAGES}; assert len(T_) == len(PAGES), "одинаковые названия листов"
    s = re.sub(r"\{@([a-z0-9:_]+)\}", ref, "".join(o) + "</body></html>")
    if bad: print("НЕТ ЛИСТОВ:", " ".join(sorted(bad)))
    a = s.index("</style>"); t = re.sub(r"(<code[^>]*>[^<]*</code>)|>[^<]+(?=<)", lambda m: m.group(0) if m.group(1) else glue(m.group(0)), s[a:])
    t = re.sub(r'(?<=[^\s]) (?=<span class="ni)', "\u00a0", t); t = re.sub(r'(<span class="ni[^>]*>\d+</span>) (?=[—→] )', "\\1\u00a0", t)      # номер стоит за своим словом, на той же строке
    s = s[:a] + re.sub(r'([^\s<>()]+) (<a href="#p\d+">)', "\\1\u00a0\\2", t)
    for k, pre, ctx in CHIPS:                                                  # имя перед номером в тексте — той же детали?
        if not K.stem_ok(k, pre): WARN.append("номер %d (%s) в тексте не после своего имени: …%s" % (I[k].n, I[k].name, ctx))
    prepare()
    open(path, "w", encoding="utf-8").write(s)


CHK = """<script>window.onload=()=>{document.fonts.ready.then(()=>{let r=[];document.querySelectorAll('.p').forEach((p,i)=>{let c=p.querySelector('.ct');if(!c)return;let C=c.getBoundingClientRect(),mb=0,mr=0,wb='',wr='';c.querySelectorAll('*').forEach(e=>{if(e.parentElement&&e.parentElement.closest('svg'))return;let q=e.getBoundingClientRect();if(!q.width||!q.height)return;if(q.bottom>mb){mb=q.bottom;wb=e.tagName+' '+(e.textContent||'').slice(0,40)}if(q.right>mr){mr=q.right;wr=e.tagName+' '+(e.textContent||'').slice(0,40)}});let k=25.4/96;r.push((i+1)+': низ '+((C.bottom-mb)*k).toFixed(1)+' мм, право '+((C.right-mr)*k).toFixed(1)+(mb>C.bottom+1?' ВЫЛЕЗЛО ВНИЗ: '+wb:'')+(mr>C.right+1.5?' ВЫЛЕЗЛО ВПРАВО: '+wr:''))});let d=document.createElement('pre');d.id='chk';d.textContent=r.join('\\n');document.body.innerHTML='';document.body.appendChild(d)})}</script>"""
def check(htm):
    """остаток места на каждом листе; «ВЫЛЕЗЛО» — содержимое не помещается"""
    q = htm.replace(".html", "-chk.html"); open(q, "w", encoding="utf-8").write(open(htm, encoding="utf-8").read().replace("</body>", CHK + "</body>")); r = subprocess.run(["nice", "-n", "15", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome", "--headless=new", "--disable-gpu", "--no-first-run", "--user-data-dir=" + W + "/chrome-profile", "--virtual-time-budget=20000", "--dump-dom", "file://" + q], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL).stdout.decode()
    m = re.search(r'<pre id="chk">(.*?)</pre>', r, re.S); return html.unescape(m.group(1)) if m else "проверка не сработала"


def pdf(htm, out):
    """печать в PDF; Chrome изредка выходит с ошибкой (занят профиль прошлого запуска) — тогда ещё раз с чистым профилем"""
    tmp = out + ".tmp.pdf"
    for k in range(3):
        if os.path.exists(tmp): os.remove(tmp)
        subprocess.run(["nice", "-n", "15", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome", "--headless=new", "--disable-gpu", "--no-first-run", "--user-data-dir=%s/chrome-profile-pdf%d" % (W, k), "--no-pdf-header-footer", "--generate-pdf-document-outline", "--print-to-pdf=" + tmp, "file://" + htm], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if os.path.exists(tmp) and b"%%EOF" in open(tmp, "rb").read()[-64:]: os.replace(tmp, out); return
        time.sleep(1.5)
    raise SystemExit("Chrome не записал PDF за три попытки")
