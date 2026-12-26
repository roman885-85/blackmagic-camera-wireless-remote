#!/usr/bin/env python3
"""Журнал моста по USB у файл (з міткою часу на кожен рядок).

  ~/.platformio/penv/bin/python tools/serial-log.py /dev/cu.usbserial-1450 журнал.log [секунд]

Увага: відкриття порту (CH340) ПЕРЕЗАВАНТАЖУЄ міст, навіть із dtr/rts = False.
"""
import sys
import time

import serial

port, out = sys.argv[1], sys.argv[2]
limit = float(sys.argv[3]) if len(sys.argv) > 3 else 1e9
s = serial.Serial()
s.port, s.baudrate, s.timeout = port, 115200, 0.5
s.dtr = False
s.rts = False
s.open()
t0 = time.time()
buf = b""
with open(out, "a", encoding="utf-8") as f:
    while time.time() - t0 < limit:
        buf += s.read(4096)
        while b"\n" in buf:
            line, buf = buf.split(b"\n", 1)
            f.write("%.1f %s\n" % (time.time() - t0, line.decode("utf-8", "replace").rstrip("\r")))
            f.flush()
