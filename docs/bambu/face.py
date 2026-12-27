#!/usr/bin/env python3
"""Лице двоколірних деталей після друку → pics/face-*.jpg: <python Blender> -B face.py <тека картинок tools/bambu/pics.py, FACE=1>"""
import os, sys
import numpy as np, OpenImageIO as oiio
H = os.path.dirname(os.path.abspath(__file__))
for name, src, turn in (("face-lid", "FZ-1_usi-detali_AMS-1", 0), ("face-covers", "FZ-1_usi-detali_AMS-2", 2), ("face-b1", "Korpus-mosta_usi-detali_AMS-2", 0)):
    i = oiio.ImageInput.open(os.path.join(sys.argv[1], src + "-face.png")); a = i.read_image("float"); i.close(); c = np.clip(a[..., :3] + (1 - a[..., 3:4]), 0, 1) if a.shape[2] == 4 else a[..., :3]; c = np.rot90(c, turn)
    w = 1500; h = 1060; k = min(w * .97 / c.shape[1], h * .97 / c.shape[0]); b = oiio.ImageBuf(np.ascontiguousarray(c).astype(np.float32)); b = oiio.ImageBufAlgo.resize(b, roi=oiio.ROI(0, round(c.shape[1] * k), 0, round(c.shape[0] * k), 0, 1, 0, 3)); q = b.get_pixels(oiio.FLOAT); o = np.ones((h, w, 3), np.float32); y, x = (h - q.shape[0]) // 2, (w - q.shape[1]) // 2; o[y:y + q.shape[0], x:x + q.shape[1]] = q
    s = oiio.ImageSpec(w, h, 3, "uint8"); s.attribute("CompressionQuality", 90); u = oiio.ImageOutput.create("x.jpg"); u.open(os.path.join(H, "pics", name + ".jpg"), s); u.write_image(np.clip(o, 0, 1)); u.close()
