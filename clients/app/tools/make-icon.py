#!/usr/bin/env python3
"""Значок програм BMPCC Control (Mac, Windows, Android): пелюстки діафрагми в бірюзовому кільці + точка REC.
Малює з запасом (4×) і зменшує — рівні краї. Пише desktop/icons/icon-1024.png, icon.ico, icon.icns (через iconutil)
і android/app/src/main/res/mipmap-*/ic_launcher.png.
Запуск: python3 tools/make-icon.py (з теки clients/app)."""
import math, os, shutil, subprocess, sys, tempfile
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
S = 4096


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(len(a)))


def draw(rounded=True):
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    # тло: темний квадрат із заокругленням і легким вертикальним градієнтом
    bg = Image.new("RGBA", (S, S))
    g = ImageDraw.Draw(bg)
    for y in range(S):
        g.line([(0, y), (S, y)], fill=lerp((26, 32, 40, 255), (10, 12, 15, 255), y / S))
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * 0.225) if rounded else 0, fill=255)
    img.paste(bg, (0, 0), mask)
    d = ImageDraw.Draw(img)
    c = S / 2
    R = S * 0.36
    teal = (46, 196, 182, 255)
    # кільце об’єктива
    d.ellipse([c - R - S * 0.035, c - R - S * 0.035, c + R + S * 0.035, c + R + S * 0.035], fill=teal)
    d.ellipse([c - R, c - R, c + R, c + R], fill=(16, 21, 27, 255))
    # пелюстки: шість смуг, кожна — продовження сторони шестикутного отвору до кільця
    r = R * 0.40
    v = [(c + r * math.cos(math.radians(60 * k - 90)), c + r * math.sin(math.radians(60 * k - 90))) for k in range(6)]
    shades = [(30, 40, 49), (24, 32, 40), (34, 46, 56), (22, 29, 36), (32, 43, 52), (26, 35, 43)]
    for k in range(6):
        a, b = v[k], v[(k + 1) % 6]
        dx, dy = b[0] - a[0], b[1] - a[1]
        n = math.hypot(dx, dy); dx /= n; dy /= n
        # точка, де продовження сторони перетинає коло
        px, py = b[0] - c, b[1] - c
        bb = px * dx + py * dy
        t = -bb + math.sqrt(bb * bb - (px * px + py * py - R * R))
        e = (b[0] + dx * t, b[1] + dy * t)
        # пелюстка — від сторони отвору до кола (ділянка між цією стороною і наступною)
        a2 = math.atan2(e[1] - c, e[0] - c)
        nb = v[(k + 2) % 6]
        dx2, dy2 = nb[0] - b[0], nb[1] - b[1]
        n2 = math.hypot(dx2, dy2); dx2 /= n2; dy2 /= n2
        qx, qy = nb[0] - c, nb[1] - c
        bb2 = qx * dx2 + qy * dy2
        t2 = -bb2 + math.sqrt(bb2 * bb2 - (qx * qx + qy * qy - R * R))
        e2 = (nb[0] + dx2 * t2, nb[1] + dy2 * t2)
        a3 = math.atan2(e2[1] - c, e2[0] - c)
        while a3 < a2: a3 += 2 * math.pi
        arc = [(c + R * math.cos(a2 + (a3 - a2) * i / 40), c + R * math.sin(a2 + (a3 - a2) * i / 40)) for i in range(41)]
        d.polygon([b, e] + arc + [e2, nb], fill=shades[k] + (255,))
    for k in range(6):
        a, b = v[k], v[(k + 1) % 6]
        dx, dy = b[0] - a[0], b[1] - a[1]
        n = math.hypot(dx, dy); dx /= n; dy /= n
        px, py = b[0] - c, b[1] - c
        bb = px * dx + py * dy
        t = -bb + math.sqrt(bb * bb - (px * px + py * py - R * R))
        d.line([a, (b[0] + dx * t, b[1] + dy * t)], fill=(46, 196, 182, 200), width=int(S * 0.012))
    # отвір
    d.polygon(v, fill=(5, 7, 9, 255))
    # точка REC (праворуч угорі)
    rr = S * 0.085
    cx, cy = S * 0.80, S * 0.20
    d.ellipse([cx - rr - S * 0.018, cy - rr - S * 0.018, cx + rr + S * 0.018, cy + rr + S * 0.018], fill=(10, 12, 15, 255))
    d.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=(229, 48, 58, 255))
    return img


def main():
    big = draw().resize((1024, 1024), Image.LANCZOS)
    icons = os.path.join(ROOT, "desktop", "icons")
    os.makedirs(icons, exist_ok=True)
    big.save(os.path.join(icons, "icon-1024.png"))
    big.save(os.path.join(icons, "icon.ico"), sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    if shutil.which("iconutil"):
        tmp = tempfile.mkdtemp()
        st = os.path.join(tmp, "icon.iconset")
        os.makedirs(st)
        for sz in (16, 32, 128, 256, 512):
            big.resize((sz, sz), Image.LANCZOS).save(os.path.join(st, f"icon_{sz}x{sz}.png"))
            big.resize((sz * 2, sz * 2), Image.LANCZOS).save(os.path.join(st, f"icon_{sz}x{sz}@2x.png"))
        subprocess.run(["iconutil", "-c", "icns", st, "-o", os.path.join(icons, "icon.icns")], check=True)
        shutil.rmtree(tmp)
    # Android: квадратний значок (система сама обріже за формою лаунчера)
    res = os.path.join(ROOT, "android", "app", "src", "main", "res")
    sq = draw(rounded=False)
    for name, sz in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        dd = os.path.join(res, f"mipmap-{name}")
        os.makedirs(dd, exist_ok=True)
        sq.resize((sz, sz), Image.LANCZOS).save(os.path.join(dd, "ic_launcher.png"))
    print("ok")


if __name__ == "__main__":
    sys.exit(main())
