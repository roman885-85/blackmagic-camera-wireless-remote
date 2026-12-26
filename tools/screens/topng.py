#!/usr/bin/env python3
"""Кадри 320×240 RGB → PNG зі збільшенням без розмиття. topng.py <тека .rgb> <тека .png> [масштаб]"""
import pathlib, struct, sys, zlib
src, out, k = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), int(sys.argv[3]) if len(sys.argv) > 3 else 3
W, H = 320, 240
def png(w, h, rows):
    def part(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(b"".join(b"\0" + r for r in rows), 9)) + part(b"IEND", b"")
out.mkdir(parents=True, exist_ok=True)
for f in sorted(src.glob("*.rgb")):
    d = f.read_bytes(); assert len(d) == W * H * 3, f
    rows = []
    for y in range(H):
        r = d[y * W * 3:(y + 1) * W * 3]
        big = b"".join(r[i:i + 3] * k for i in range(0, len(r), 3))
        rows += [big] * k
    (out / (f.stem + ".png")).write_bytes(png(W * k, H * k, rows))
print(len(list(out.glob("*.png"))), "PNG")
