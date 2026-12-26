"""Чи поводяться імітатори, як справжні плати: пишемо в них справжніми avrdude 6.3 та esptool.py (плати не потрібні).
   python3 -B check_sims.py <avrdude> <avrdude.conf> <esptool.py>
   Типово: avrdude — з Arduino IDE (~/Library/Arduino15), esptool — з PlatformIO (~/.platformio), запускати Python, у якому є pyserial."""
import glob, json, os, subprocess, sys, threading
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H); import sim
def first(m): return (sorted(glob.glob(os.path.expanduser(m))) or [""])[-1]
AV, CONF, ET = (sys.argv[1:4] + [""] * 3)[:3]; AV = AV or first("~/Library/Arduino15/packages/arduino/tools/avrdude/6.3.0-*/bin/avrdude"); CONF = CONF or first("~/Library/Arduino15/packages/arduino/tools/avrdude/6.3.0-*/etc/avrdude.conf"); ET = ET or os.path.expanduser("~/.platformio/packages/tool-esptoolpy/esptool.py")
R = os.path.abspath(H + "/../../.."); FZ = R + "/focus-zoom-module/firmware/release/FZ1-fw2-2026-12-25.hex"; P = R + "/.pio/build/esp32-32e/"; ok = []
def run(*a, **k): return subprocess.run(a, capture_output=True, text=True, timeout=200, **k)
def nano():
    img = sim.intel_hex(FZ); p = sim.Pty(lambda o: sim.Nano(o, reset=False)); r = run(AV, "-C", CONF, "-patmega328p", "-carduino", "-P", p.port, "-b", "57600", "-D", "-Uflash:w:%s:i" % FZ)
    b = p.board; ok.append(("avrdude записав і звірив fw2 в імітатор Nano", r.returncode == 0 and "bytes of flash verified" in r.stderr and bytes(b.fl[:len(img)]) == img, r.stderr[-300:]))
    want = json.load(open(H + "/avrdude-6.3.json")); ok.append(("обмін avrdude такий самий, як записано в avrdude-6.3.json", [c.hex() for c in b.cmds] == want, "%d і %d команд" % (len(b.cmds), len(want)))); p.stop = True
def esp():
    p = sim.Pty(lambda o: sim.Esp32(o, reset=False)); f = [("0x1000", P + "bootloader.bin"), ("0x8000", P + "partitions.bin"), ("0xe000", H + "/../boot_app0.bin"), ("0x10000", P + "firmware.bin")]
    r = run(sys.executable, "-B", ET, "--chip", "esp32", "--port", p.port, "--baud", "115200", "--before", "no_reset", "--after", "no_reset", "write_flash", "-z", "--flash_mode", "keep", "--flash_freq", "keep", "--flash_size", "keep", *[x for q in f for x in q], env=dict(os.environ, PYTHONDONTWRITEBYTECODE="1"))
    b = p.board; same = all(bytes(b.fl[int(a, 16):int(a, 16) + os.path.getsize(q)]) == open(q, "rb").read() for a, q in f)
    ok.append(("esptool.py записав і звірив міст в імітатор ESP32", r.returncode == 0 and same and r.stdout.count("Hash of data verified") == 4 and "24:6f:28:aa:bb:cc" in r.stdout.lower(), (r.stdout + r.stderr)[-700:])); p.stop = True
t = [threading.Thread(target=f) for f in (nano, esp)]; [x.start() for x in t]; [x.join() for x in t]
for n, o, why in ok: print("OK " if o else "НІ ", n, "" if o else "\n" + why)
sys.exit(0 if len(ok) == 3 and all(o for _, o, _ in ok) else 1)
