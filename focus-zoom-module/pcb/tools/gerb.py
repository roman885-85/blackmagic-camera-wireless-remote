# -*- coding: utf-8 -*-
# Власний розбір файлів для фабрики — Gerber RS-274X і сверловка Excellon — у растр (numpy). Від KiCad не залежить.
# Розбір суворий: незнайома команда — помилка, а не пропуск.
import math, re, struct, zlib
import numpy as np
PX = 0.02                                             # мм на точку растру


class Pic:
    def __init__(s, x0, y0, x1, y1, px=PX): s.x0, s.y1, s.px = x0, y1, px; s.W, s.H = int(round((x1 - x0) / px)), int(round((y1 - y0) / px)); s.a = np.zeros((s.H, s.W), bool); s.n = 0

    def win(s, x0, y0, x1, y1): return max(0, int((x0 - s.x0) / s.px) - 1), max(0, int((s.y1 - y1) / s.px) - 1), min(s.W, int((x1 - s.x0) / s.px) + 2), min(s.H, int((s.y1 - y0) / s.px) + 2)

    def cap(s, xa, ya, xb, yb, r, v=True):            # відрізок пером радіуса r; відрізок нульової довжини — коло
        c0, r0, c1, r1 = s.win(min(xa, xb) - r, min(ya, yb) - r, max(xa, xb) + r, max(ya, yb) + r)
        if c1 <= c0 or r1 <= r0: return
        X = s.x0 + (np.arange(c0, c1) + 0.5) * s.px - xa; Y = (s.y1 - (np.arange(r0, r1) + 0.5) * s.px - ya)[:, None]; dx, dy = xb - xa, yb - ya; q = dx * dx + dy * dy
        t = np.clip((X * dx + Y * dy) / q, 0, 1) if q > 0 else 0.0; s.a[r0:r1, c0:c1][(X - t * dx) ** 2 + (Y - t * dy) ** 2 <= r * r] = v

    def poly(s, P, v=True):                           # многокутник, правило парності, за центрами точок
        P = np.asarray(P, float); A, B = P, np.roll(P, -1, 0); m = A[:, 1] != B[:, 1]; A, B = A[m], B[m]
        if len(A) < 2: return
        ra, rb = (s.y1 - A[:, 1]) / s.px - 0.5, (s.y1 - B[:, 1]) / s.px - 0.5; lo = np.maximum(0, np.ceil(np.minimum(ra, rb))).astype(int); hi = np.minimum(s.H, np.ceil(np.maximum(ra, rb))).astype(int); n = np.maximum(0, hi - lo)
        if not n.sum(): return
        i = np.repeat(np.arange(len(n)), n); row = np.arange(n.sum()) - np.repeat(np.cumsum(n) - n, n) + lo[i]; x = A[i, 0] + (B[i, 0] - A[i, 0]) * (row - ra[i]) / (rb[i] - ra[i]); c = np.clip(np.ceil((x - s.x0) / s.px - 0.5), 0, s.W).astype(int)
        o = np.lexsort((x, row)); row, c = row[o], c[o]; assert len(row) % 2 == 0; r0, r1 = row.min(), row.max() + 1; D = np.zeros((r1 - r0, s.W + 1), np.int32)
        np.add.at(D, (row[0::2] - r0, c[0::2]), 1); np.add.at(D, (row[1::2] - r0, c[1::2]), -1); s.a[r0:r1][np.cumsum(D, 1)[:, :-1] > 0] = v


def arc(xa, ya, xb, yb, cx, cy, cw):                  # дуга → ламана (крок до 5°)
    r = math.hypot(xa - cx, ya - cy); a, b = math.atan2(ya - cy, xa - cx), math.atan2(yb - cy, xb - cx)
    if cw and b >= a: b -= 2 * math.pi
    if not cw and b <= a: b += 2 * math.pi
    n = max(2, int(abs(b - a) / math.radians(5)) + 1); return [(cx + r * math.cos(a + (b - a) * i / n), cy + r * math.sin(a + (b - a) * i / n)) for i in range(1, n)] + [(xb, yb)]


def macro(body, V):                                   # макрос апертури → примітиви: ("c", x, y, r) або ("p", точки)
    out = []; ev = lambda e: float(eval(re.sub(r"\$(\d+)", lambda m: repr(V[int(m.group(1)) - 1]), e.replace("X", "*").replace("x", "*")), {"__builtins__": {}}))
    for st in body.split("*"):
        st = st.strip()
        if not st or st[0] == "0": continue
        if st[0] == "$": k, e = st[1:].split("="); V += [0.0] * (int(k) - len(V)); V[int(k) - 1] = ev(e); continue
        q = [ev(e) for e in st.split(",")]; k = int(q[0]); assert q[1] == 1, "макрос: стирання всередині апертури не підтримано"; rot = 0.0
        if k == 1: rot = q[5] if len(q) > 5 else 0; g = ("c", q[3], q[4], q[2] / 2)
        elif k == 4: n = int(q[2]); rot = q[3 + 2 * (n + 1)]; g = ("p", [(q[3 + 2 * i], q[4 + 2 * i]) for i in range(n)])
        elif k == 20:
            w, xa, ya, xb, yb, rot = q[2:8]; l = math.hypot(xb - xa, yb - ya)
            if l == 0: continue
            nx, ny = -(yb - ya) / l * w / 2, (xb - xa) / l * w / 2; g = ("p", [(xa + nx, ya + ny), (xb + nx, yb + ny), (xb - nx, yb - ny), (xa - nx, ya - ny)])
        elif k == 21: w, h, x, y, rot = q[2:7]; g = ("p", [(x - w / 2, y - h / 2), (x + w / 2, y - h / 2), (x + w / 2, y + h / 2), (x - w / 2, y + h / 2)])
        else: raise ValueError("макрос: примітив %d" % k)
        c, d = math.cos(math.radians(rot)), math.sin(math.radians(rot)); tr = lambda x, y: (x * c - y * d, x * d + y * c); out.append(("c",) + tr(g[1], g[2]) + (g[3],) if g[0] == "c" else ("p", [tr(*p) for p in g[1]]))
    return out


def gerber(text, box, px=PX):
    """→ Pic, відомості: атрибути, відрізки пера, спалахи (для контуру й підрахунків)"""
    P = Pic(*box, px=px); ap, mac, info, cur, mode, reg, v = {}, {}, {"attr": {}, "lines": [], "flash": [], "regions": 0}, None, 1, None, True; x = y = 0.0; k = None
    for m in re.finditer(r"%([^%]*)%|([^*%]+)\*", text):
        if m.group(1) is not None:
            c = m.group(1).strip()
            if c.startswith("AM"): nm, body = c[2:].split("*", 1); mac[nm.strip()] = body; continue
            for c in [q.strip() for q in c.split("*") if q.strip()]:
                if c[:2] in ("TA", "TO", "TD"): continue
                if c[:2] == "TF": a = c[2:].split(","); info["attr"][a[0].lstrip(".")] = ",".join(a[1:]); continue
                if c[:2] == "FS": z = re.match(r"FSLAX(\d)(\d)Y(\d)(\d)$", c); assert z and z.group(2) == z.group(4), c; k = 10.0 ** -int(z.group(2)); continue
                if c == "MOMM": continue
                if c in ("LPD", "LPC"): v = c == "LPD"; continue
                if c[:2] == "AD":
                    z = re.match(r"ADD(\d+)([^,]+)(?:,(.*))?$", c); d, t, q = int(z.group(1)), z.group(2), [float(e) for e in (z.group(3) or "").split("X") if e]
                    if t == "C": assert len(q) == 1; ap[d] = [("c", 0, 0, q[0] / 2)]
                    elif t == "R": assert len(q) == 2; w, h = q[0] / 2, q[1] / 2; ap[d] = [("p", [(-w, -h), (w, -h), (w, h), (-w, h)])]
                    elif t == "O": assert len(q) == 2; w, h = q; r = min(w, h) / 2; ap[d] = [("l", -(w / 2 - r), -(h / 2 - r), w / 2 - r, h / 2 - r, r)]
                    elif t in mac: ap[d] = macro(mac[t], q)
                    else: raise ValueError("апертура " + c)
                    continue
                raise ValueError("Gerber: незнайома команда %" + c)
            continue
        c = m.group(2).strip()
        if not c or c.startswith("G04") or c == "M02": continue
        if c in ("G01", "G02", "G03"): mode = int(c[2]); continue
        if c == "G75": continue
        if c == "G36": reg = []; continue
        if c == "G37":
            for q in reg:
                if len(q) > 2: P.poly(q, v)
            info["regions"] += len(reg); reg = None; continue
        z = re.match(r"D(\d+)$", c)
        if z and int(z.group(1)) >= 10: cur = int(z.group(1)); continue
        z = re.match(r"(?:G0?([123]))?(?:X([+-]?\d+))?(?:Y([+-]?\d+))?(?:I([+-]?\d+))?(?:J([+-]?\d+))?D0?([123])$", c)
        if not z: raise ValueError("Gerber: незнайома команда " + c)
        if z.group(1): mode = int(z.group(1))
        X = int(z.group(2)) * k if z.group(2) else x; Y = int(z.group(3)) * k if z.group(3) else y; op = int(z.group(6))
        if op == 1:
            L = [(X, Y)] if mode == 1 else arc(x, y, X, Y, x + int(z.group(4) or 0) * k, y + int(z.group(5) or 0) * k, mode == 2)
            if reg is not None: reg[-1] += L
            else:
                a = ap[cur]; assert len(a) == 1 and a[0][0] == "c", "лінія не круглим пером"; r = a[0][3]; info["lines"].append((x, y, X, Y, 2 * r)); q = (x, y)
                for p in L: P.cap(*q, *p, r, v); q = p
        elif op == 2:
            if reg is not None: reg.append([(X, Y)])
        else:
            info["flash"].append((X, Y, cur))
            for g in ap[cur]:
                if g[0] == "c": P.cap(X + g[1], Y + g[2], X + g[1], Y + g[2], g[3], v)
                elif g[0] == "l": P.cap(X + g[1], Y + g[2], X + g[3], Y + g[4], g[5], v)
                else: P.poly([(X + p[0], Y + p[1]) for p in g[1]], v)
        x, y = X, Y
    return P, info


def excellon(text):                                   # → [(x, y, діаметр)], вид: PTH чи NPTH
    tool, cur, out, kind, body = {}, None, [], None, False
    for l in text.split("\n"):
        l = l.strip(); z = re.match(r"; #@! TF\.FileFunction,(\w+),", l); kind = z.group(1) if z else kind
        if not l or l[0] == ";" or l in ("M48", "FMAT,2", "METRIC", "G90", "G05", "M30"): continue
        if l == "%": body = True; continue
        z = re.match(r"T(\d+)C([\d.]+)$", l)
        if z and not body: tool[int(z.group(1))] = float(z.group(2)); continue
        z = re.match(r"T(\d+)$", l)
        if z: cur = int(z.group(1)); continue
        z = re.match(r"X(-?[\d.]+)Y(-?[\d.]+)$", l)
        if not z: raise ValueError("Excellon: незнайомий рядок " + l)
        out.append((float(z.group(1)), float(z.group(2)), tool[cur]))
    return out, kind


class Areas:
    """зв'язані ділянки растру: смуги по рядках, об'єднані з сусіднім рядком"""
    def __init__(s, a):
        z = np.zeros((a.shape[0], 1), np.int8); d = np.diff(np.concatenate([z, a.astype(np.int8), z], 1), axis=1); s.r, s.c0 = np.nonzero(d == 1); s.c1 = np.nonzero(d == -1)[1]; s.first = np.searchsorted(s.r, np.arange(a.shape[0] + 1)); s.p = list(range(len(s.r))); f = s.first.tolist(); A, B = s.c0.tolist(), s.c1.tolist()
        for r in range(1, a.shape[0]):
            i, j = f[r - 1], f[r]; ie, je = f[r], f[r + 1]
            while i < ie and j < je:
                if A[i] < B[j] and A[j] < B[i]: s.u(i, j)
                if B[i] < B[j]: i += 1
                else: j += 1
        s.root = np.array([s.f(i) for i in range(len(s.p))]) if s.p else np.zeros(0, int); s.ids = sorted(set(s.root.tolist())); s.A, s.B = A, B; s.shape = a.shape

    def f(s, x):
        while s.p[x] != x: s.p[x] = s.p[s.p[x]]; x = s.p[x]
        return x

    def u(s, a, b): s.p[s.f(a)] = s.f(b)

    def at(s, r, c):                                  # ділянка в точці растру або None
        if not (0 <= r < s.shape[0]): return None
        i = int(np.searchsorted(s.c0[s.first[r]:s.first[r + 1]], c, "right")) - 1 + int(s.first[r]); return int(s.root[i]) if i >= s.first[r] and s.c1[i] > c else None

    def image(s, num):                                # растр із номерами: ділянка → num[ділянка]
        D = np.zeros((s.shape[0], s.shape[1] + 1), np.int32); v = np.array([num.get(int(q), 0) for q in s.root], np.int32); np.add.at(D, (s.r, s.c0), v); np.add.at(D, (s.r, s.c1), -v); return np.cumsum(D, 1)[:, :-1]


def png(path, a):                                     # растр H × W × 3 (uint8) → PNG
    h, w = a.shape[:2]; raw = np.concatenate([np.zeros((h, 1), np.uint8), a.reshape(h, w * 3)], 1).tobytes(); ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw, 6)) + ch(b"IEND", b""))
