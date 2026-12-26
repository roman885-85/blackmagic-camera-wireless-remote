#!/usr/bin/env python3
"""Перевірка кандидатів адреси пульта: чекає сигнал пульта, потім слухає з кожним кандидатом (швидкість, канал,
адреса, CRC вимкнено, 32 байти) і показує, скільки кадрів прийшло та чи повторюються їхні початки.

  python3 tools/ptz-try-addr.py 250k 9,10,11 0015a1,a11500,0015a17090,9070a11500 [очікування_с=600]
"""
import collections
import importlib.util
import os
import sys
import time

spec = importlib.util.spec_from_file_location("sniff", os.path.join(os.path.dirname(__file__), "ptz-sniff.py"))
sniff = importlib.util.module_from_spec(spec); spec.loader.exec_module(sniff)
WIFI = set(range(54, 61))


def wait_signal(limit):
    t0, hist = time.time(), []
    while time.time() - t0 < limit:
        c = sniff.get("/api/ptz/scan?sweeps=10", timeout=20).get("counts") or [0] * 126
        hist = (hist + [c])[-3:]
        acc = [sum(h[i] for h in hist) for i in range(126)]
        if max(sum(acc[max(0, i - 1):i + 2]) for i in range(126) if i not in WIFI) >= 4:
            return time.time() - t0
    return None


def main():
    rate, chans, addrs = sys.argv[1], [int(x) for x in sys.argv[2].split(",")], sys.argv[3].split(",")
    limit = float(sys.argv[4]) if len(sys.argv) > 4 else 600
    print("чекаю сигнал пульта…", flush=True)
    t = wait_signal(limit)
    if t is None:
        print("сигналу немає"); return
    print(f"{t:.0f} с: пульт передає", flush=True)
    for ch in chans:
        for a in addrs:
            fr = sniff.sniff(ch, rate, a, 4)
            pre = collections.Counter(f[:12] for f in fr).most_common(3)
            print(f"ch{ch} {rate} {a:>10}: {len(fr):3d} кадрів; початки: {pre}", flush=True)
            for f in fr[:6]:
                print("     ", f)
    sniff.get("/api/ptz/listen?on=0")


if __name__ == "__main__":
    main()
