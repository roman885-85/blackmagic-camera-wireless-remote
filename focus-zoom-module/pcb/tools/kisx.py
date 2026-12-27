# -*- coding: utf-8 -*-
# Дрібні помічники для запису файлів KiCad (S-вирази). UUID — сталі: з назви, тому повторна збірка дає ті самі файли.
import uuid
NS = uuid.UUID("6f7a2d31-0000-4000-8000-000000000001")


def q(s): return '"%s"' % str(s).replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n")
def n(v): r = ("%.4f" % v).rstrip("0").rstrip("."); return "0" if r in ("-0", "") else r
def uid(*k): return q(uuid.uuid5(NS, "/".join(str(i) for i in k)))
def eff(size=1.27, th=None, just=None, hide=False, bold=False, wf=1.0):
    return "(effects (font (size %s %s)%s%s)%s)%s" % (n(size), n(size * wf), " (thickness %s)" % n(th) if th else "", " (bold yes)" if bold else "", " (justify %s)" % just if just else "", " (hide yes)" if hide else "")
