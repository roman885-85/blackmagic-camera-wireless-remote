"""Имитаторы плат для проверки мастера: Nano с загрузчиком STK500v1 и ESP32 (загрузчик в ПЗУ + стаб).
   Плата не знает, кто с ней говорит: страница в Chrome (wizard_test.py) или настоящие avrdude и esptool.py (check_sims.py).
   Board simulators for the wizard tests; the same classes are checked against the real avrdude and esptool.py."""
import hashlib, os, pty, select, struct, termios, threading, tty, zlib

class Board:
    def __init__(s, out):
        s.out, s.baud, s.dtr, s.rts, s.gen, s.lock, s.mode, s.buf, s.dead = out, 0, False, False, 0, threading.RLock(), "run", bytearray(), False
    def later(s, sec, fn):                               # відкладена дія; скасовується наступним перезапуском
        g = s.gen
        def run():
            with s.lock:
                if g == s.gen and not s.dead: fn()
        t = threading.Timer(sec, run); t.daemon = True; t.start()
    def say(s, text, at=115200): s.out(text if s.baud == at else bytes((c * 7 + 0x85) & 0xff for c in text[:len(text) // 2]))   # не та швидкість — сміття

class Nano(Board):
    """Nano LGT8F328P: перезапуск по DTR, завантажувач на speed, потім програма друкує рядок на 115200."""
    LEN = {0x30: 2, 0x41: 3, 0x42: 22, 0x45: 7, 0x50: 2, 0x51: 2, 0x52: 2, 0x55: 4, 0x56: 6, 0x74: 5, 0x75: 2}
    def __init__(s, out, fl=None, speed=57600, apps=None, boot=.7, start=.15, flip=None, nrf=0, oled=0, cfg="ok", wrong=None, mute=False, reset=True):
        super().__init__(out); s.fl = bytearray(b"\xff" * 0x8000); s.fl[:len(fl or b"")] = fl or b""
        s.speed, s.apps, s.boot, s.start, s.flip, s.nrf, s.oled, s.cfg, s.wrong, s.mute, s.auto = speed, apps or {}, boot, start, flip, nrf, oled, cfg, wrong, mute, reset
        s.addr, s.cmds, s.written, s.resets = 0, [], 0, 0
        if not reset: s.mode = "boot"
    def open(s, baud): s.baud = baud; s.signals(True, True)
    def close(s): s.signals(False, False)
    def signals(s, dtr, rts):
        with s.lock:
            up = dtr and not s.dtr; s.dtr, s.rts = dtr, rts
            if up and s.auto: s.reset()
    def reset(s): s.gen += 1; s.resets += 1; s.buf.clear(); s.mode = "boot"; s.addr = 0; s.later(s.boot, s.app)
    def app(s):
        s.gen += 1; s.mode = "run"
        for n, img in s.apps.items():
            if bytes(s.fl[:len(img)]) == img:
                t = "FZ-1 fw%d cfg %s nrf=%d oled=%d%s\r\n" % (s.wrong or n, s.cfg, s.nrf, s.oled, " ver=%d.0.0" % n if n > 2 else ""); s.later(s.start, lambda: s.say(t.encode())); return
    def feed(s, b):
        with s.lock:
            if s.dead or s.mute or s.mode != "boot" or s.baud != s.speed: return
            s.buf += b
            while s.buf:
                c = s.buf[0]; n = s.LEN.get(c, 2)
                if c == 0x64:
                    if len(s.buf) < 3: return
                    n = 5 + (s.buf[1] << 8 | s.buf[2])
                if len(s.buf) < n: return
                p = bytes(s.buf[:n]); del s.buf[:n]
                if p[-1] != 0x20: s.out(b"\x15"); s.buf.clear(); return
                s.cmds.append(p); s.gen += 1; s.later(s.boot * 2, s.app) if s.auto else None; o = b""
                if c == 0x41: o = {0x81: b"\x04", 0x82: b"\x04"}.get(p[1], b"\x03")
                elif c == 0x55: s.addr = (p[1] | p[2] << 8) * 2
                elif c == 0x56: o = b"\x00"
                elif c == 0x64 and p[3:4] == b"F":
                    s.fl[s.addr:s.addr + n - 5] = p[4:-1]; s.written += 1
                    if s.flip is not None and s.addr <= s.flip < s.addr + n - 5: s.fl[s.flip] ^= 1; s.flip = None
                elif c == 0x74: k = p[1] << 8 | p[2]; o = bytes(s.fl[s.addr:s.addr + k])
                elif c == 0x75: o = b"\x1e\x95\x0f"
                s.out(b"\x14" + o + b"\x10")
                if c == 0x51 and s.auto: s.gen += 1; s.later(.02, s.app)

class Esp32(Board):
    """ESP32 на платі з двома транзисторами DTR/RTS: EN і IO0; завантажувач у ПЗУ, стаб після MEM_END, журнал запуску."""
    def __init__(s, out, mac="24:6f:28:aa:bb:cc", fl=None, chip=None, ready=.3, bad_md5=False, needs_button=False, mute=False, reset=True, breaks=False):
        super().__init__(out); m = bytes(int(x, 16) for x in mac.split(":")); s.fl = bytearray(b"\xff" * 0x400000)
        for a, d in (fl or {}).items(): s.fl[a:a + len(d)] = d
        s.reg = {0x40001000: 0x00f01d83, 0x3ff5a004: int.from_bytes(m[2:], "big"), 0x3ff5a008: int.from_bytes(m[:2], "big"), 0x3ff5a00c: 1 << 15 | 1 << 9, 0x3ff5a014: 1 << 20, 0x3ff6607c: 1 << 31, 0x3ff40014: 347, 0x3ff42080: 0x1640ef, 0x60000078: 0x15122500}
        s.chip, s.ready, s.bad_md5, s.button, s.mute, s.auto, s.breaks = chip, ready, bad_md5, needs_button, mute, reset, breaks; s.stub = False; s.writes = []; s.ops = []; s.resets = 0; s.en = True; s.frame = None; s.esc = False
        if not reset: s.mode = "rom"
    def open(s, baud): s.baud = baud; s.signals(True, True)
    def close(s): s.signals(False, False)
    def signals(s, dtr, rts):
        with s.lock:
            s.dtr, s.rts = dtr, rts
            if not s.auto: return
            en, io0 = not (rts and not dtr), not (dtr and not rts)
            if s.en and not en: s.gen += 1; s.mode = "off"
            if en and not s.en: s.start(io0 and True)
            s.en = en
    def start(s, io0):
        s.gen += 1; s.resets += 1; s.stub = False; s.frame = None
        if s.breaks: s.out(None)
        if not io0 and not s.button:
            s.mode = "rom"; s.say(b"ets Jul 29 2019 12:21:46\r\n\r\nrst:0x1 (POWERON_RESET),boot:0x3 (DOWNLOAD_BOOT(UART0/UART1/SDIO_REI_REO_V2))\r\nwaiting for download\r\n"); return
        s.mode = "run"; s.say(b"ets Jul 29 2019 12:21:46\r\n\r\nrst:0x1 (POWERON_RESET),boot:0x13 (SPI_FAST_FLASH_BOOT)\r\n")
        if s.fl[0x1000] == 0xe9 and s.fl[0x8000:0x8002] == b"\xaa\x50" and s.fl[0x10000] == 0xe9:
            s.later(.05, lambda: s.say(b"[MEM] start: heap 190000\r\n[HTTP] server on :80\r\n")); s.later(s.ready, lambda: s.say(b"[MAIN] ready. Open http://bmpcc.local/ or http://192.168.4.1/\r\n"))
        else: s.say(b"flash read err, 1000\r\n")
    def send(s, op, val=0, data=b"", st=0, err=0):
        d = data + (bytes([st, err]) if s.stub else bytes([st, err, 0, 0])); p = struct.pack("<BBHI", 1, op, len(d), val & 0xffffffff) + d
        s.out(b"\xc0" + p.replace(b"\xdb", b"\xdb\xdd").replace(b"\xc0", b"\xdb\xdc") + b"\xc0")
    def feed(s, b):
        with s.lock:
            if s.dead or s.mute or s.mode != "rom" or s.baud != 115200: return
            for c in b:
                if c == 0xc0:
                    if s.frame: f = bytes(s.frame); s.frame = None; s.packet(f)
                    else: s.frame = bytearray()
                elif s.frame is None: continue
                elif s.esc: s.frame.append({0xdc: 0xc0, 0xdd: 0xdb}[c]); s.esc = False
                elif c == 0xdb: s.esc = True
                else: s.frame.append(c)
    def packet(s, f):
        d, op, n, chk = struct.unpack("<BBHI", f[:8]); x = f[8:]; assert d == 0 and n == len(x), "кривой пакет %02x: %d != %d" % (op, n, len(x)); s.ops.append(op); w = struct.unpack("<%dI" % (len(x) // 4), x[:len(x) // 4 * 4]) if len(x) < 64 else struct.unpack("<4I", x[:16])
        def body():
            q = x[16:]; assert w[0] == len(q); c = 0xef
            for i in q: c ^= i
            assert c == chk, "контрольная сумма блока"
            return q
        if op == 0x08:
            for _ in range(8): s.send(op, 0 if s.stub else 0x20120707)
        elif op == 0x14:
            if s.chip: s.send(op, 0, struct.pack("<IB7sII", 0, 0, b"\0" * 7, s.chip, 0))
            else:
                for _ in range(8): s.send(0, 0, b"", 1, 5)
        elif op == 0x0a: s.send(op, 0 if w[0] == 0x3ff42000 else s.reg.get(w[0], 0))
        elif op == 0x09: s.reg[w[0]] = s.reg.get(w[0], 0) & ~w[2] | w[1] & w[2] if w[0] != 0x3ff42080 else s.reg[w[0]]; s.send(op)
        elif op in (0x05, 0x0b, 0x0d, 0x0f, 0xd0, 0xd1): s.send(op)
        elif op == 0x07: body(); s.send(op)
        elif op == 0x06:
            s.send(op)
            if w[1]: s.stub = True; s.out(b"\xc0OHAI\xc0")
        elif op == 0x10: s.z = zlib.decompressobj(); s.at = w[3]; s.left = w[0]; s.seq = 0; s.writes.append([w[3], 0]); s.send(op)
        elif op == 0x11:
            q = body(); assert w[1] == s.seq, "порядок блоков"; s.seq += 1; r = s.z.decompress(q); s.fl[s.at:s.at + len(r)] = r; s.at += len(r); s.writes[-1][1] += len(r); s.send(op)
        elif op == 0x02: s.at = w[3]; s.seq = 0; s.writes.append([w[3], 0]); s.send(op)
        elif op == 0x03: q = body(); s.fl[s.at:s.at + len(q)] = q; s.at += len(q); s.writes[-1][1] += len(q); s.send(op)
        elif op in (0x12, 0x04): s.send(op)
        elif op == 0x13:
            h = hashlib.md5(bytes(s.fl[w[0]:w[0] + w[1]])).digest(); h = b"\0" * 16 if s.bad_md5 and w[0] == 0x10000 else h; s.send(op, 0, h if s.stub else h.hex().encode())
        else: s.send(0, 0, b"", 1, 5)

class Pty:
    """Плата на псевдотерміналі — для справжніх avrdude та esptool.py."""
    SP = {termios.B57600: 57600, termios.B115200: 115200, termios.B9600: 9600}
    def __init__(s, make):
        s.m, s.s = pty.openpty(); tty.setraw(s.s); s.port = os.ttyname(s.s); s.stop = False; s.board = make(lambda b: b and os.write(s.m, b)); threading.Thread(target=s.run, daemon=True).start()
    def run(s):
        while not s.stop:
            if select.select([s.m], [], [], .1)[0]:
                try: b = os.read(s.m, 65536)
                except OSError: return
                s.board.baud = s.SP.get(termios.tcgetattr(s.s)[4], 0); s.board.feed(b)

def intel_hex(path):
    fl = bytearray(b"\xff" * 0x8000); top = 0
    for l in open(path):
        b = bytes.fromhex(l.strip()[1:]) if l.strip() else b"\0\0\0\x05"; assert sum(b) & 255 == (5 if not l.strip() else 0)
        if b[3] == 0: a = b[1] << 8 | b[2]; fl[a:a + b[0]] = b[4:4 + b[0]]; top = max(top, a + b[0])
    return bytes(fl[:top])
