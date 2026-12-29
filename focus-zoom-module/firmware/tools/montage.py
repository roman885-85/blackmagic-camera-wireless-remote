# -*- coding: utf-8 -*-
# Зібрати кілька PNG стенда (незжаті RGB) в один: montage.py вихід.png колонок файл…
import sys, zlib, struct
def rd(p):
    b = open(p, 'rb').read(); i = 8; w = h = 0; z = b''
    while i < len(b):
        n = struct.unpack('>I', b[i:i+4])[0]; k = b[i+4:i+8]; d = b[i+8:i+8+n]; i += 12 + n
        if k == b'IHDR': w, h, bd, ct = struct.unpack('>IIBB', d[:10])
        elif k == b'IDAT': z += d
    raw = zlib.decompress(z); ch = {0: 1, 2: 3, 6: 4}[ct]; st = w * ch + 1
    rows = []
    for y in range(h):
        r = raw[y*st+1:(y+1)*st]
        rows.append(r if ch == 3 else bytes(v for g in r for v in (g, g, g)) if ch == 1 else b''.join(r[j:j+3] for j in range(0, len(r), 4)))
    return w, h, rows
out, cols, fs = sys.argv[1], int(sys.argv[2]), sys.argv[3:]
im = [rd(f) for f in fs]; w, h = im[0][0], im[0][1]; g = 12
R = (len(im) + cols - 1) // cols; W = cols * w + (cols + 1) * g; H = R * h + (R + 1) * g; bg = b'\x60\x60\x60'
buf = [bg * W for _ in range(H)]
for i, (iw, ih, rows) in enumerate(im):
    x, y = g + (i % cols) * (w + g), g + (i // cols) * (h + g)
    for j in range(ih): buf[y+j] = buf[y+j][:x*3] + rows[j] + buf[y+j][(x+iw)*3:]
z = zlib.compress(b''.join(b'\0' + r for r in buf), 9)
def ck(k, d): return struct.pack('>I', len(d)) + k + d + struct.pack('>I', zlib.crc32(k + d))
open(out, 'wb').write(b'\x89PNG\r\n\x1a\n' + ck(b'IHDR', struct.pack('>IIBBBBB', W, H, 8, 2, 0, 0, 0)) + ck(b'IDAT', z) + ck(b'IEND', b''))
print(W, H)
