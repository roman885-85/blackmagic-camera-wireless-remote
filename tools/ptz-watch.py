#!/usr/bin/env python3
"""Живий розбір пакетів пульта Zifon YT1500Pro через радіомодуль моста.

Знайдено 01.12.2026: 250 кбіт/с, канал 10 (пульт на каналі 00), адреса 00 15 A1 70 90 (в ефірі старшим байтом уперед;
у /api/ptz/config — addr=0015a17090), далі 9 біт службового поля (6 біт «довжини» — у цього пульта завжди 110011,
2 біти лічильника 0–3, біт NO_ACK), 5 байт даних, CRC16-CCITT (init FFFF) по адресі + службовому полю + даних.
Модуль слухає без CRC і з довжиною 9 байт (65 біт пакета), CRC перевіряємо тут.

  python3 tools/ptz-watch.py [секунд=60] [канал=10] [файл-журнал]  — друкує кожну зміну даних з часом
"""
import importlib.util
import os
import sys
import time

spec = importlib.util.spec_from_file_location("sniff", os.path.join(os.path.dirname(__file__), "ptz-sniff.py"))
sniff = importlib.util.module_from_spec(spec); spec.loader.exec_module(sniff)

ADDR = "0015a17090"


def crc16(bitstr, init=0xFFFF):
    c = init
    for b in bitstr:
        c ^= (b == "1") << 15
        c = ((c << 1) ^ 0x1021) & 0xFFFF if c & 0x8000 else (c << 1) & 0xFFFF
    return c


def decode(hexframe):
    """Кадр (hex) → (pid, no_ack, дані bytes) або None, якщо CRC не зійшовся.
    Пакети бувають з 5 байтами даних (рух/кнопки) і порожні (опитування голови, коли пульт «просто передає»)."""
    b = sniff.bits(hexframe)
    a = sniff.bits(ADDR)
    for n in (5, 0, 1, 2, 3, 4, 6, 7, 8, 10):
        end = 9 + n * 8
        if len(b) >= end + 16 and crc16(a + b[:end]) == int(b[end:end + 16], 2):
            pay = bytes(int(b[9 + i * 8:17 + i * 8], 2) for i in range(n))
            return int(b[6:8], 2), int(b[8]), pay
    return None


def main():
    sec = float(sys.argv[1]) if len(sys.argv) > 1 else 60
    ch = int(sys.argv[2]) if len(sys.argv) > 2 else 10
    for _ in range(15):                 # міст інколи «задумується» (Wi-Fi) — пробуємо до ~1 хв
        if "radio" in sniff.get(f"/api/ptz/config?ch={ch}&rate=250k&addr={ADDR}&payload=9&crc=0&ack=0&save=0"):
            break
        time.sleep(2)
    else:
        raise SystemExit("міст не прийняв налаштування")
    while not sniff.get("/api/ptz/listen?on=1").get("listen"):
        time.sleep(1)
    seq = sniff.get("/api/ptz").get("rxSeq", 0)
    t0, last, good, bad = time.time(), None, 0, 0
    log = open(sys.argv[3], "w") if len(sys.argv) > 3 else None     # усі пакети з часом — для розбору
    print(f"слухаю канал {ch}, 250k, адреса {ADDR} — {sec:.0f} с", flush=True)
    while time.time() - t0 < sec:
        d = sniff.get(f"/api/ptz/rx?since={seq}", timeout=3)
        if d and d.get("seq", seq) < seq:                     # міст перезавантажився — знову вмикаємо прийом
            print(f"{time.time() - t0:6.1f} с  (міст перезавантажився — вмикаю прийом знову)", flush=True)
            sniff.get(f"/api/ptz/config?ch={ch}&rate=250k&addr={ADDR}&payload=9&crc=0&ack=0&save=0")
            sniff.get("/api/ptz/listen?on=1")
        seq = d.get("seq", seq)
        for it in d.get("items", []):
            r = decode(it[2])
            if not r:
                bad += 1
                continue
            good += 1
            pid, noack, pay = r
            if log:
                log.write(f"{time.time():.2f} {pid} {pay.hex()}\n"); log.flush()   # абсолютний час — щоб зіставити з кроками
            if pay != last:
                print(f"{time.time() - t0:6.1f} с  {pay.hex(' ') or '(порожній)'}   (pid {pid}, no_ack {noack})", flush=True)
                last = pay
        time.sleep(0.05)
    sniff.get("/api/ptz/listen?on=0")
    print(f"пакетів з вірним CRC: {good}, інших кадрів: {bad}")


if __name__ == "__main__":
    main()
