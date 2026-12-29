# Экран блока FZ-1 (128 × 64 точки): снимки прошивки в имитаторе, screens.json.
# Обновить: firmware/sim/build.sh, build/app_test doc 0 и doc 1, sim/boot_all.sh, затем firmware/tools/docscr.py build ../cad/render/screens.json
import json, os
_J = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "screens.json")))["en" if os.environ.get("FZ_LANG") == "en" else "uk"]
def _m(k): return [[int(l, 16) >> (127 - x) & 1 for x in range(128)] for l in _J[k]]
SPLASH, MAIN, MOVE, LOCK, FOCUS, NOLIM, USB = map(_m, ("splash", "main", "move", "lock", "focus", "nolimits", "usb"))
MENU1, MENU2, MENU3, MENU4, MODE, LIM1, LIM2, INFO = map(_m, ("menu1", "menu2", "menu3", "menu4", "mode", "limits1", "limits2", "info"))
WAIT, RECV, DONE, EMPTY, NORADIO = map(_m, ("boot_wait", "boot_recv", "boot_done", "boot_empty", "boot_noradio"))


def svg(px, w=256, bg="#05070c", fg="#cfe9ff"):
    o = []
    for y, l in enumerate(px):
        x = 0
        while x < 128:
            if l[x]:
                n = x
                while n < 128 and l[n]: n += 1
                o.append("M%d %dh%dv.9h-%dz" % (x, y, n - x, n - x)); x = n
            else: x += 1
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="-4 -4 136 72" width="%g" style="background:%s;border-radius:4px"><path d="%s" fill="%s"/></svg>' % (w, bg, "".join(o), fg)
