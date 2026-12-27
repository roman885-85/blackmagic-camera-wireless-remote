#!/usr/bin/env python3
"""Готові знімки PNG → JPEG на білому тлі (поруч — .json із камерою, без змін): <python Blender> -I -B pack.py <звідки> <куди> [імена…]"""
import os, shutil, sys
import numpy as np, OpenImageIO as oiio
src, dst = sys.argv[1:3]; os.makedirs(dst, exist_ok=True); names = sys.argv[3:] or sorted(f[:-4] for f in os.listdir(src) if f.endswith(".png"))
for n in names:
    i = oiio.ImageInput.open(os.path.join(src, n + ".png")); a = i.read_image("float"); i.close()
    if a.shape[2] == 4: a = a[..., :3] * a[..., 3:4] + (1 - a[..., 3:4]) if i.spec().get_int_attribute("oiio:UnassociatedAlpha") else a[..., :3] + (1 - a[..., 3:4])
    p = os.path.join(dst, n + ".jpg"); s = oiio.ImageSpec(a.shape[1], a.shape[0], 3, "uint8"); s.attribute("Compression", "jpeg:92"); s.attribute("jpeg:subsampling", "4:4:4"); o = oiio.ImageOutput.create(p); o.open(p, s); o.write_image(np.ascontiguousarray(np.clip(a[..., :3], 0, 1)).astype(np.float32)); o.close()
    j = os.path.join(src, n + ".json")
    if os.path.exists(j) and os.path.abspath(src) != os.path.abspath(dst): shutil.copyfile(j, os.path.join(dst, n + ".json"))
    print("%-28s %5d КБ" % (n, os.path.getsize(p) // 1024))
