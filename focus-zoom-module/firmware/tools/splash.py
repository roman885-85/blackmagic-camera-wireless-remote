#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Заставка FZ-1: чверть зубчастого кільця об'єктива (решта — дзеркально) і кадри діафрагми → app/pic.h.
splash.py app/pic.h [перегляд.png]"""
import math, struct, sys, zlib
N = 16                                     # кадрів розкриття
def ring(x, y):                            # x, y — у пікселях від центра
    r = math.hypot(x, y); a = math.degrees(math.atan2(y, x)) % 10          # 36 зубців
    tooth = min(a, 10 - a) < 2.55
    return r < 28.2 and r > 24.3 or tooth and 28 <= r < 31.6 or 20.7 < r < 22.0
def frame(k):
    t = k / (N - 1); e = t * t * (3 - 2 * t)
    a = 2.2 + 10.8 * e; f = math.radians(8 + 44 * e)
    q = lambda v: int(round(64 * v))
    return int(round(a * 16)), q(math.cos(f)), q(math.sin(f)), q(math.cos(f + math.pi / 3)), q(math.sin(f + math.pi / 3))
W = 88                                     # половина товщини межі пелюсток, 1/128 пікселя
def iris(fr, x2, y2):                      # x2, y2 — у пів-пікселях; так само рахує app/ui.cpp
    if x2 * x2 + y2 * y2 > 38 * 38: return False
    A = fr[0] * 8; u0 = fr[1] * x2 + fr[2] * y2; u1 = fr[3] * x2 + fr[4] * y2; u2 = u1 - u0
    if max(abs(u0), abs(u1), abs(u2)) < A: return False
    for u, t in ((u0, u1 + u2), (u1, u2 - u0), (u2, -u0 - u1)):
        if u < 0: u, t = -u, -t
        if t > 0 and abs(u - A) < W: return False
    return True
q = [sum(ring(c - 31.5, p * 8 + b - 31.5) << b for b in range(8)) for p in range(4) for c in range(32)]
fr = [frame(k) for k in range(N)]
with open(sys.argv[1], 'w', encoding='utf-8') as f:
    f.write('// Малюнок заставки — зроблено tools/splash.py, руками не правити.\n#pragma once\n#include <avr/pgmspace.h>\n')
    f.write('#define IRIS_FRAMES %d\n#define IRIS_EDGE %d\n' % (N, W))
    f.write('// ліва верхня чверть кільця: 4 сторінки × 32 стовпці\nstatic const uint8_t RING[128] PROGMEM = {\n')
    for i in range(0, 128, 16): f.write('  ' + ','.join('0x%02X' % v for v in q[i:i + 16]) + ',\n')
    f.write('};\n// діафрагма: пів-отвір × 16, cos і sin повороту × 64, вони ж + 60°\nstatic const int8_t IRIS[IRIS_FRAMES][5] PROGMEM = {\n')
    for a in fr: f.write('  {(int8_t)%d,%d,%d,%d,%d},\n' % a)
    f.write('};\n')
if len(sys.argv) > 2:
    K, sel = 4, [0, 4, 8, 11, 15]
    w, h = 64 * K * len(sel) + 8 * (len(sel) - 1), 64 * K
    rows = []
    for y in range(h):
        row = bytearray([0])
        for i, k in enumerate(sel):
            if i: row += bytes([90]) * 8
            for x in range(64 * K):
                px, py = x // K, y // K
                on = ring(px - 31.5, py - 31.5) or iris(fr[k], 2 * px - 63, 2 * py - 63)
                row.append(255 if on else 12)
        rows.append(bytes(row))
    c = lambda t, d: struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d))
    open(sys.argv[2], 'wb').write(b'\x89PNG\r\n\x1a\n' + c(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 0, 0, 0, 0)) + c(b'IDAT', zlib.compress(b''.join(rows))) + c(b'IEND', b''))
