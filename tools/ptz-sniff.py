#!/usr/bin/env python3
"""Пошук пакетів пульта поворотної голови через радіомодуль моста (без знання адреси).

Прийом «адреса-преамбула»: модуль на мосту слухає з адресою на кшталт 00 00 AA (CRC вимкнено), тоді він ловить
справжні кадри разом із шумом — після «адреси» йдуть справжня адреса, керуюче поле, корисні дані й CRC пульта.
Кадри одного пульта повторюються, тому шукаємо послідовності бітів, що трапляються в багатьох кадрах.

  python3 tools/ptz-sniff.py 10 1M 0000aa 8      — канал, швидкість, адреса-приманка, секунд
  python3 tools/ptz-sniff.py 10 1M 0000aa 8 --raw — ще й усі кадри

До моста — лише через системний curl (з цієї машини python/node отримують «No route to host»).
"""
import collections
import json
import subprocess
import sys
import time

BRIDGE = "http://bmpcc.local"


def get(path, timeout=5):
    r = subprocess.run(["curl", "-s", "-m", str(timeout), BRIDGE + path], capture_output=True, text=True)
    return json.loads(r.stdout) if r.stdout.strip() else {}


def sniff(ch, rate, addr, seconds, payload=32):
    # save=0 — прошивка з 01.12.2026 не запам’ятовує пробні налаштування (стара просто ігнорує параметр)
    for _ in range(4):                  # міст під час прийому інколи «задумується» на кілька секунд — повторюємо
        st = get(f"/api/ptz/config?ch={ch}&rate={rate}&addr={addr}&payload={payload}&crc=0&ack=0&save=0")
        if "radio" in st:
            break
        time.sleep(2)
    else:
        raise SystemExit(f"config: {st}")
    get("/api/ptz/listen?on=1")
    seq = get("/api/ptz").get("rxSeq", 0)
    frames, t0 = [], time.time()
    while time.time() - t0 < seconds:
        d = get(f"/api/ptz/rx?since={seq}")
        for it in d.get("items", []):
            frames.append(it[2])
        seq = d.get("seq", seq)
        time.sleep(0.05)
    return frames


def bits(h):
    return "".join(f"{int(h[i:i + 2], 16):08b}" for i in range(0, len(h), 2))


def common_runs(frames, width=40, top=12):
    """Біт-послідовності завдовжки width, що трапляються в найбільшій кількості кадрів (будь-який зсув)."""
    cnt = collections.Counter()
    for f in frames:
        b = bits(f)
        seen = set()
        for i in range(0, len(b) - width + 1):
            w = b[i:i + width]
            if w.count("0") in (0, width) or w.count("0") < 6 or w.count("1") < 6:
                continue                      # суцільні нулі/одиниці — шум несучої, не цікаво
            seen.add(w)
        cnt.update(seen)
    return cnt.most_common(top)


def main():
    a = sys.argv[1:]
    ch, rate, addr, sec = int(a[0]), a[1], a[2], float(a[3])
    fr = sniff(ch, rate, addr, sec)
    print(f"ch{ch} {rate} addr={addr}: {len(fr)} кадрів за {sec:.0f} с")
    if "--raw" in a:
        for f in fr:
            print("  ", f)
    pre = collections.Counter(f[:8] for f in fr)
    print("  найчастіші початки:", pre.most_common(6))
    for w, n in common_runs(fr):
        print(f"  {n:4d}× {w}  ({int(w, 2):0{len(w) // 4}x})")


if __name__ == "__main__":
    main()
