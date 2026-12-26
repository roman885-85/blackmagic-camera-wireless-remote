#!/usr/bin/env python3
"""Один крок розбору кнопок: чекає N секунд і показує дані пульта, що з’явилися в журналі ptz-watch.py за цей час
(по зсуву у файлі, а не за часом — міст інколи віддає пакети із запізненням). Порожні пакети (опитування) пропускає,
однакові підряд склеює: «00 3f 58 00 a1 ×14».

  python3 tools/ptz-step.py <журнал> <секунд> <назва кроку>
"""
import sys
import time

log, sec, name = sys.argv[1], float(sys.argv[2]), " ".join(sys.argv[3:])
with open(log) as f:
    f.seek(0, 2)
    start = f.tell()
t0 = time.time()
while time.time() - t0 < sec:
    time.sleep(0.5)
with open(log) as f:
    f.seek(start)
    lines = f.read().splitlines()
runs = []
for line in lines:
    p = line.split()
    if len(p) < 3:
        continue                                   # порожній пакет
    if runs and runs[-1][0] == p[2]:
        runs[-1][1] += 1
    else:
        runs.append([p[2], 1])
fmt = lambda h: " ".join(h[i:i + 2] for i in range(0, len(h), 2))
print(f"{name}: " + (" → ".join(f"{fmt(h)} ×{n}" for h, n in runs) if runs else "нічого"))
