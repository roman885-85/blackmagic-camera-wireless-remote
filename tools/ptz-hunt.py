#!/usr/bin/env python3
"""Автоматична «облава» на пульт поворотної голови: чекає, поки пульт почне передавати (рух джойстика), знаходить
частоту сканером RPD і за ~2 хвилини перебирає швидкості й адреси-приманки. Сирі кадри — у теку (аргумент).

  python3 tools/ptz-hunt.py /тека/для/кадрів [макс_очікування_с=600]

Потрібна прошивка моста з 01.12.2026 (save=0, адреса 2..5 байт, обмежений прийом).
"""
import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(__file__))
import importlib.util
spec = importlib.util.spec_from_file_location("sniff", os.path.join(os.path.dirname(__file__), "ptz-sniff.py"))
sniff = importlib.util.module_from_spec(spec); spec.loader.exec_module(sniff)

WIFI = set(range(54, 61))          # Wi-Fi канал 10 (2457 МГц) — мережа Mac і моста, не пульт


def scan(sweeps=10):
    d = sniff.get(f"/api/ptz/scan?sweeps={sweeps}", timeout=20)
    return d.get("counts") or [0] * 126


def main():
    out = sys.argv[1]; os.makedirs(out, exist_ok=True)
    wait = float(sys.argv[2]) if len(sys.argv) > 2 else 600
    t0 = time.time()
    print("чекаю сигнал пульта…", flush=True)
    # Поодинокі спалахи на випадкових каналах бувають і без пульта (фон). Пульт на каналі 00 давав 9:8 10:7 11:4 за
    # 10 сканів — тобто кілька влучань у купці сусідніх каналів. Умова: за 3 останні скани купка (i−1..i+1) ≥ 4.
    hist = []
    while True:
        c = scan()
        hist = (hist + [c])[-3:]
        acc = [sum(h[i] for h in hist) for i in range(126)]
        cl = [(sum(acc[max(0, i - 1):i + 2]), i) for i in range(126) if i not in WIFI]
        best = max(cl)
        if best[0] >= 4:
            hot = [i for i, v in enumerate(acc) if v and i not in WIFI]
            break
        if time.time() - t0 > wait:
            print("сигналу немає"); return
    print(f"{time.time() - t0:.0f} с: сигнал пульта біля каналу {best[1]} (влучання: {hot})", flush=True)
    tot = [0] * 126
    for _ in range(5):
        for i, v in enumerate(scan()):
            tot[i] += v
    for i in WIFI:
        tot[i] = 0
    busy = sorted(((v, i) for i, v in enumerate(tot) if v), reverse=True)
    print("частоти (попадань):", " ".join(f"{i}:{v}" for v, i in busy[:10]), flush=True)
    if not busy:
        print("сигнал зник"); return
    ch = busy[0][1]
    if len(busy) > 1 and abs(busy[1][1] - ch) == 1 and busy[1][0] >= busy[0][0] * 0.6:
        ch = ch                                     # сусідні канали — той самий сигнал; беремо найсильніший
    print(f"слухаю канал {ch}", flush=True)
    plan = [(r, "02070c5652", 4) for r in ("1M", "2M", "250k")] + \
           [(r, a, 5) for r in ("250k", "1M", "2M") for a in ("0000aa", "000055")] + \
           [(r, a, 4) for r in ("250k", "1M", "2M") for a in ("00aa", "0055")]
    summary = []
    for rate, addr, sec in plan:
        fr = sniff.sniff(ch, rate, addr, sec)
        with open(os.path.join(out, f"ch{ch}-{rate}-{addr}.txt"), "w") as f:
            f.write("\n".join(fr))
        reps = sniff.common_runs(fr, top=1)
        best = reps[0][1] if reps else 0
        line = f"ch{ch} {rate:>4} {addr:>10}: {len(fr):4d} кадрів, найчастіший 40-біт шаблон у {best} кадрах"
        print(line, flush=True); summary.append(line)
        ok = sniff.get("/api/state?since=999999", timeout=3)
        if not ok:
            print("   (міст не відповів за 3 с)", flush=True)
    with open(os.path.join(out, "summary.txt"), "w") as f:
        f.write("\n".join(summary) + "\n" + "частоти: " + " ".join(f"{i}:{v}" for v, i in busy[:10]) + "\n")


if __name__ == "__main__":
    main()
