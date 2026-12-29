#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Образи FZ-1: дописати розмір і CRC у заголовок програми, зробити .fz1 (по радіо) і .hex (резидент + програма, USB).
   mkimg.py boot.hex app.bin out.hex out.fz1"""
import sys

APP_BASE, APP_END, BOOT_END = 0x0C00, 0x7400, 0x0C00


def crc16(b, c=0xFFFF):
    for x in b:
        c ^= x
        for _ in range(8):
            c = (c >> 1) ^ 0x8408 if c & 1 else c >> 1
    return c


def seal(app):
    """Байти програми від APP_BASE → той самий образ із розміром і CRC у заголовку."""
    a = bytearray(app)
    if a[:4] != b'FZ1A':
        sys.exit('no FZ1A header')
    while len(a) % 4:
        a.append(0xFF)
    if len(a) > APP_END - APP_BASE:
        sys.exit('program is too big: %d of %d bytes' % (len(a), APP_END - APP_BASE))
    a[6:8] = len(a).to_bytes(2, 'little')
    a[4:6] = crc16(a[6:]).to_bytes(2, 'little')
    return bytes(a)


def read_hex(path):
    mem = {}
    for ln in open(path, encoding='ascii'):
        ln = ln.strip()
        if not ln.startswith(':'):
            continue
        b = bytes.fromhex(ln[1:])
        if sum(b) & 255:
            sys.exit('bad checksum in ' + path)
        n, ad, ty = b[0], b[1] << 8 | b[2], b[3]
        if ty == 0:
            for i in range(n):
                mem[ad + i] = b[4 + i]
    return mem


def write_hex(path, mem):
    out, ks, i = [], sorted(mem), 0
    while i < len(ks):
        a = ks[i]
        n = 1
        while n < 16 and i + n < len(ks) and ks[i + n] == a + n and (a + n) % 16:
            n += 1
        rec = bytes([n, a >> 8, a & 255, 0]) + bytes(mem[a + k] for k in range(n))
        out.append(':' + (rec + bytes([-sum(rec) & 255])).hex().upper())
        i += n
    out.append(':00000001FF')
    open(path, 'w', encoding='ascii').write('\n'.join(out) + '\n')


if __name__ == '__main__':
    boot, app, ohex, ofz = sys.argv[1:5]
    img = seal(open(app, 'rb').read())
    mem = read_hex(boot)
    if max(mem) >= BOOT_END:
        sys.exit('resident is too big')
    mem.update({APP_BASE + i: x for i, x in enumerate(img)})
    write_hex(ohex, mem)
    open(ofz, 'wb').write(img)
    print('%s: resident %d of %d, program %d of %d bytes (free %d), CRC %04X' % (
        img[12:24].rstrip(b'\0').decode(), max(read_hex(boot)) + 1, BOOT_END, len(img), APP_END - APP_BASE,
        APP_END - APP_BASE - len(img), int.from_bytes(img[4:6], 'little')))
