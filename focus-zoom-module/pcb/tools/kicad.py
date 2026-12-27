# -*- coding: utf-8 -*-
# Виклик KiCad без вікон: kicad-cli і Python із KiCad.app. Налаштування KiCad користувача не чіпаються — усе в робочій папці.
# Кожна програма йде з найнижчим пріоритетом і в середньому займає не більше FZ_CORES ядер (типово 2,5): комп'ютер може бути зайнятий.
import ctypes, os, signal, subprocess, sys, tempfile, time
HERE = os.path.dirname(os.path.abspath(__file__)); PCB = os.path.normpath(os.path.join(HERE, "..")); KI = os.path.join(PCB, "kicad"); MOD = os.path.normpath(os.path.join(PCB, ".."))
APPS = [os.environ.get("KICAD_APP", ""), os.path.normpath(os.path.join(PCB, "../../../../instrumenty/kicad/KiCad.app")), "/Applications/KiCad/KiCad.app"]
APP = next((a for a in APPS if a and os.path.exists(os.path.join(a, "Contents/MacOS/kicad-cli"))), None)
if not APP: sys.exit("KiCad 10 не знайдено: вкажіть шлях у KICAD_APP")
CLI = os.path.join(APP, "Contents/MacOS/kicad-cli"); PY = os.path.join(APP, "Contents/Frameworks/Python.framework/Versions/Current/bin/python3")
WORK = os.path.abspath(os.environ.get("FZ_WORK") or os.path.join(os.environ.get("TMPDIR", "/tmp"), "fz1-pcb")); CORES = float(os.environ.get("FZ_CORES", "2.5"))


def env():
    e = dict(os.environ, LANG="en_US.UTF-8", LC_ALL="en_US.UTF-8", OPENBLAS_NUM_THREADS="1")
    for k in ("config", "cache", "docs"): e["KICAD_%s_HOME" % {"docs": "DOCUMENTS"}.get(k, k.upper())] = d = os.path.join(WORK, "kc", k); os.makedirs(d, exist_ok=True)
    a = os.path.join(e["KICAD_CONFIG_HOME"], "10.0", "kicad_advanced")
    if not os.path.exists(a): os.makedirs(os.path.dirname(a), exist_ok=True); open(a, "w").write("MaximumThreads=2\n")
    return e


class _RU(ctypes.Structure): _fields_ = [("uuid", ctypes.c_uint8 * 16), ("user", ctypes.c_uint64), ("sys", ctypes.c_uint64), ("rest", ctypes.c_uint64 * 32)]


class _TB(ctypes.Structure): _fields_ = [("n", ctypes.c_uint32), ("d", ctypes.c_uint32)]


def meter():                                          # лічильник часу процесора для процесу (macOS); на інших системах — без обмеження
    try:
        lib = ctypes.CDLL("/usr/lib/libproc.dylib"); tb = _TB(); ctypes.CDLL("/usr/lib/libSystem.dylib").mach_timebase_info(ctypes.byref(tb)); k = tb.n / float(tb.d) / 1e9
        def cpu(pid):
            r = _RU(); return (r.user + r.sys) * k if lib.proc_pid_rusage(pid, 0, ctypes.byref(r)) == 0 else None
        return cpu
    except OSError: return lambda pid: None


def limited(cmd, out, e=None, cores=CORES):           # запуск із паузами: щойно програма перебрала норму — коротка зупинка
    cpu = meter(); p = subprocess.Popen(["nice", "-n", "19"] + [str(c) for c in cmd], env=e, stdout=out, stderr=subprocess.STDOUT); t0 = time.time()
    try:
        while p.poll() is None:
            time.sleep(0.02); c = cpu(p.pid)
            over = 0 if c is None else c - cores * (time.time() - t0)
            if over > 0.05: p.send_signal(signal.SIGSTOP); time.sleep(min(over / cores, 2)); p.send_signal(signal.SIGCONT)
    finally:
        if p.poll() is None: p.send_signal(signal.SIGCONT); p.terminate()
    return p.returncode


def run(cmd, ok=(0,), quiet=True, e=None):
    with tempfile.TemporaryFile() as f:
        rc = limited(cmd, f, e or env()); f.seek(0); out = f.read().decode("utf-8", "replace")
    out = "\n".join(l for l in out.split("\n") if "Fontconfig" not in l and "NSCocoaErrorDomain" not in l).strip()
    if rc not in ok: sys.exit("помилка %s: %s\n%s" % (rc, " ".join(str(c) for c in cmd[:8]), out))
    if not quiet and out: print(out)
    return out


def cli(*a, **k): return run([CLI] + list(a), **k)
def py(*a, **k): return run([PY, "-B"] + list(a), **k)
def scad(*a, **k): return run([os.environ.get("OPENSCAD", "openscad"), "--backend=manifold"] + list(a), **k)


if __name__ == "__main__": sys.exit(limited(sys.argv[1:], None, env()))        # python3 kicad.py програма аргументи…
