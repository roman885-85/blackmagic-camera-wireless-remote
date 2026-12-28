# -*- coding: utf-8 -*-
# Заводська плата FZ-1: усе однією командою — плати, перевірки, файли для фабрики, 3D, креслення, документ № 8.
#   python3 make.py              усе по черзі
#   python3 make.py doc          лише названі частини: boards verify fab 3d box pics drawings doc
# Перша ж помилка зупиняє збірку. Тимчасове й журнали — у робочій папці поза проєктом: FZ_WORK або $TMPDIR/fz1-pcb.
import os, re, subprocess, sys, time
sys.dont_write_bytecode = True
import kicad as K
DOC = os.path.join(K.PCB, "docs"); LOG = os.path.join(K.WORK, "log"); PRJ = {i: os.path.join(K.KI, "fz1-pcb%d" % i, "fz1-pcb%d" % i) for i in (1, 2)}
os.makedirs(LOG, exist_ok=True); num = [0]


def say(name, t0, out, show):
    num[0] += 1; open(os.path.join(LOG, "%02d-%s.txt" % (num[0], re.sub(r"[^\w.-]+", "-", name))), "w", encoding="utf-8").write(out)
    print("  %-34s %4.0f с" % (name, time.time() - t0))
    for l in out.split("\n"):
        if show and re.search(show, l): print("      " + l.strip()[:150])
    sys.stdout.flush()


def py(name, script, *a, show=None, cwd=K.HERE):
    t = time.time(); r = subprocess.run(["nice", "-n", "19", sys.executable, "-B", script] + list(a), cwd=cwd, env=dict(os.environ, FZ_WORK=K.WORK), stdout=subprocess.PIPE, stderr=subprocess.STDOUT); out = r.stdout.decode("utf-8", "replace"); say(name, t, out, show)
    if r.returncode: sys.exit("ЗУПИНЕНО: %s, код %d\n%s" % (name, r.returncode, "\n".join(out.strip().split("\n")[-25:])))


def ki(name, *a, how=K.cli, show=None): t = time.time(); say(name, t, how(*a), show)      # помилка KiCad або хоч одне порушення → зупинка в kicad.run


def boards():
    py("моделі деталей", "gen_3d.py"); py("бібліотека", "gen_lib.py", show="."); py("схеми", "gen_sch.py", show=".")
    for i in (1, 2):
        net = os.path.join(K.WORK, "net%d.xml" % i); b = "PCB-%d: " % i
        ki(b + "ERC", "sch", "erc", "--severity-all", "--exit-code-violations", "-o", os.path.join(LOG, "erc%d.rpt" % i), PRJ[i] + ".kicad_sch", show="порушень|iolations")
        ki(b + "кола", "sch", "export", "netlist", "--format", "kicadxml", "-o", net, PRJ[i] + ".kicad_sch")
        ki(b + "плата", os.path.join(K.HERE, "gen_pcb.py"), str(i), net, how=K.py, show="без місця")
        ki(b + "DRC і звірка зі схемою", "pcb", "drc", "--schematic-parity", "--severity-all", "--refill-zones", "--save-board", "--exit-code-violations", "--units", "mm", "-o", os.path.join(LOG, "drc%d.rpt" % i), PRJ[i] + ".kicad_pcb", show="Знайдено|Found")


def verify(): py("звірка з макетною платою", "verify.py", show="з'єднань|помилок"); py("звірка: чи ловить помилки", "verify.py", "--selftest", show="[Пп]іймано|САМО")
def fab(): py("файли для фабрики", "export.py", "fab"); py("файли прочитано назад", "check_fab.py", os.path.join(K.WORK, "fab-img"), show="gerber.zip|PCBWay|контур|отвори|кола з|ФАЙЛИ")
def three(): py("3D", "export.py", "3d")
def box(): py("плата в коробці", "check_cad.py", show="полиця|ПЕРЕВІРКИ"); py("коробка: чи ловить зіткнення", "check_cad.py", "--selftest", show="САМО")
def pics(): py("шари й схема", "export.py", "svg"); py("знімки, яких бракує", "render.py", show=".")


def drawings():
    for k, i in (("layout", 1), ("layout", 2), ("fabrication", 1), ("fabrication", 2), ("assembly", 1), ("assembly", 2), ("template", 1)): py("креслення: %s %d" % (k, i), "draw.py", k, str(i), cwd=DOC)


def doc():
    for l in ("uk", "en"): py("документ № 8, " + l, "doc8.py", l, cwd=DOC, show=r"\.pdf|УВАГА|ВЫЛ")


ALL = [("boards", boards), ("verify", verify), ("fab", fab), ("3d", three), ("box", box), ("pics", pics), ("drawings", drawings), ("doc", doc)]
if __name__ == "__main__":
    a = sys.argv[1:] or [k for k, _ in ALL]; bad = [x for x in a if x not in dict(ALL)]
    if bad: sys.exit("невідома частина: %s; є: %s" % (" ".join(bad), " ".join(k for k, _ in ALL)))
    if not {"boards", "pics"} & set(a) and {"drawings", "doc"} & set(a) and not os.path.isdir(os.path.join(K.WORK, "svg")): a = ["pics"] + a      # кресленням потрібні шари
    t = time.time()
    for k, f in ALL:
        if k in a: print(k); f()
    for i in PRJ:                                                                 # особисті налаштування вікон KiCad у проєкті не потрібні
        if os.path.exists(PRJ[i] + ".kicad_prl"): os.remove(PRJ[i] + ".kicad_prl")
    print("ГОТОВО за %.1f хв; журнали: %s" % ((time.time() - t) / 60, LOG))
