# -*- coding: utf-8 -*-
# Легкі мініатюри для файлів .3mf з картинок pics.py: <python Blender> -I -B thumbs.py <тека картинок> <тека мініатюр>
# 512 × 512 і 128 × 128, RGBA; кольори округлено — файл у кілька разів менший, на око різниці немає
import glob, os, struct, sys, zlib
import numpy as np, OpenImageIO as o


def load(p):
    c = o.ImageSpec(); c["oiio:UnassociatedAlpha"] = 1; i = o.ImageInput.open(p, c); a = i.read_image(o.FLOAT); i.close(); return a


def png(p, a):
    h, w = a.shape[:2]; r = a.reshape(h, w * 4).astype(np.int16); out = bytearray()
    for y in range(h):                                                                  # кожному рядку — найдешевший фільтр
        x = r[y]; up = r[y - 1] if y else np.zeros_like(x); lf = np.concatenate([np.zeros(4, np.int16), x[:-4]]); best = min(((np.abs(((q + 128) & 255) - 128).sum(), t, (q & 255).astype(np.uint8)) for t, q in ((0, x), (1, x - lf), (2, x - up))), key=lambda v: v[0]); out.append(best[1]); out += best[2].tobytes()
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    open(p, "wb").write(b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + ch(b"IDAT", zlib.compress(bytes(out), 9)) + ch(b"IEND", b""))


def flat(a, step):
    q = np.clip(np.round(a[..., :3] * 255 / step) * step, 0, 255); al = np.round(a[..., 3:4] * 255); al = np.where(al < 6, 0, np.where(al > 249, 255, np.round(al / 16) * 16)); q = np.where(al == 0, 0, q); return np.concatenate([q, np.clip(al, 0, 255)], 2).astype(np.uint8)


if __name__ == "__main__":
    src, dst = sys.argv[1:3]; os.makedirs(dst, exist_ok=True); s = 0
    for f in sorted(glob.glob(os.path.join(src, "*-plate.png")) + glob.glob(os.path.join(src, "*-small.png"))):
        p = os.path.join(dst, os.path.basename(f)); png(p, flat(load(f), 8 if f.endswith("-plate.png") else 4)); s += os.path.getsize(p); print("%-40s %4d → %3d КБ" % (os.path.basename(f), os.path.getsize(f) // 1024, os.path.getsize(p) // 1024))
    print("разом %d КБ" % (s // 1024))
