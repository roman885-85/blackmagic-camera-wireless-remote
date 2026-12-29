# -*- coding: utf-8 -*-
"""Екрани для документів: знімки імітатора (sim/app_test doc 0|1, sim/boot_test) → cad/render/screens.json (128 × 64 точки, рядок = 32 шістнадцяткові знаки).
   python3 tools/docscr.py <build> <куди.json>"""
import json, os, struct, sys, zlib
def dots(p):
    b = open(p, "rb").read(); i = 8; z = b""
    while i < len(b):
        n = struct.unpack(">I", b[i:i + 4])[0]; k = b[i + 4:i + 8]; d = b[i + 8:i + 8 + n]; i += 12 + n
        if k == b"IHDR": w, h, bd, ct = struct.unpack(">IIBB", d[:10])
        elif k == b"IDAT": z += d
    assert ct == 2 and w % 136 == 0 and h * 136 == w * 72, (p, w, h, ct); s = w // 136; raw = zlib.decompress(z); st = w * 3 + 1; o = []
    for y in range(64):
        r = raw[((y + 4) * s + s // 2) * st + 1:]; v = 0
        for x in range(128): v = v << 1 | (r[((x + 4) * s + s // 2) * 3 + 1] > 110)
        o.append("%032x" % v)
    return o
b, out = sys.argv[1:3]; J = {}
for l in ("uk", "en"):
    J[l] = {f[3:-4]: dots(os.path.join(b, "doc", f)) for f in sorted(os.listdir(os.path.join(b, "doc"))) if f.startswith(l + "_")}
    for k in ("wait", "recv", "done", "empty", "noradio"): J[l]["boot_" + k] = dots(os.path.join(b, "scr_%s_%s.png" % (k, l)))
json.dump(J, open(out, "w"), indent=0); print(len(J["uk"]), len(J["en"]), os.path.getsize(out))
