#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""заводська плата FZ-1 — готовий набір: python3 -B release.py <куди> [--folder папка]
Архіви gerber, креслення, KiCad, знімки, інструкція 8 двома мовами, README; 3D-моделі — другим архівом (разом більше 30 МіБ). --folder — усе просто папкою."""
import os, sys, zipfile, hashlib, shutil, subprocess
H = os.path.dirname(os.path.abspath(__file__)); NAME, DATE = "FZ-1-zavodska-plata-2026-12-29-v8", ("29.12.2026", "29 Dec 2026")
UK = """FZ-1 — ЗАВОДСЬКА ПЛАТА ЗАМІСТЬ МАКЕТНОЇ
Українською — тут, English — below.

Випуск 8 від %s. Плати й архіви для фабрики ті самі, що у випуску 7: уже завантажене замовлення міняти не треба. Оновлено лише інструкцію 8.

Дві плати на вибір. Кожна стає на місце макетної плати (19) у тому самому блоці керування: модулі, корпус і прошивка ті самі. Підходять обидва корпуси блока: новий (від випуску 7) і попередній. Варіант із макетною платою лишається.

PCB-2 — двостороння (53). Радимо всім, хто замовляє на фабриці: отвори з металом, перемичок немає, дрібні деталі може поставити фабрика.
PCB-1 — одностороння (54). Для тих, хто робить плату сам або не може замовити двосторонню.

ЯК ЗАМОВИТИ
1. Завантажити на сайт фабрики один архів, не розпаковуючи.
   PCBWay: fab/FZ-1-PCB-2-v1-PCBWay.zip або fab/FZ-1-PCB-1-v1-PCBWay.zip.
   JLCPCB та інші: fab/FZ-1-PCB-2-v1-gerber.zip або fab/FZ-1-PCB-1-v1-gerber.zip.
2. Параметри: FR-4, товщина 1,6 мм, мідь 35 мкм (1 oz), 73,3 × 34 мм, шарів 2 для PCB-2 або 1 для PCB-1, маска зелена, написи білі, покриття HASL без свинцю.
3. Щоб дрібні деталі PCB-2 поставила фабрика, додати з папки fab: для PCBWay — BOM-PCBWay і Centroid-PCBWay, для JLCPCB — BOM-JLCPCB і CPL-JLCPCB.
Усе по кроках, до першого вмикання, — «8. FZ-1 — заводська плата.pdf».

ПАПКИ
fab — архіви gerber для фабрики, списки деталей, розстановка SMD.
drawings — схема A3, розкладка, креслення, шаблон 1:1 для PCB-1 удома.
kicad — вихідні проєкти для KiCad 10.
3d — моделі плат: STEP і GLB. Немає тут цієї папки — вона в окремому архіві, FZ-1-zavodska-plata-3D.
Зображення — плати окремо, у блоці та з проводами.

ВАЖЛИВО
Плати перевірено лише на комп’ютері: жодної ще не виготовлено, не спаяно й не ввімкнено.
До паяння порівняйте написи на своїх модулях із написами на платі.
Лишаєте старий корпус блока, а його основу (1) надруковано до 27.12.2026? Тоді підріжте в ній один стовпчик: інструкція 8, аркуш 24.
""" % DATE[0]
EN = """FZ-1 — FACTORY BOARD INSTEAD OF THE PERFBOARD

Issue 8 of %s. The boards and the archives for the factory are the same as in issue 7: an order you have already uploaded does not have to be changed. Only instruction 8 has been updated.

Two boards to choose from. Either one takes the place of the perfboard (19) in the same control box: the modules, box and firmware are the same. Both control boxes fit: the new one (since issue 7) and the previous one. The perfboard variant stays.

PCB-2, two-layer (53). Recommended for anyone ordering from a factory: plated holes, no wire links, and the factory can fit the small parts.
PCB-1, single-sided (54). For those who make the board themselves or cannot order a two-layer one.

HOW TO ORDER
1. Upload one archive to the factory’s site without unpacking it.
   PCBWay: fab/FZ-1-PCB-2-v1-PCBWay.zip or fab/FZ-1-PCB-1-v1-PCBWay.zip.
   JLCPCB and others: fab/FZ-1-PCB-2-v1-gerber.zip or fab/FZ-1-PCB-1-v1-gerber.zip.
2. Parameters: FR-4, 1.6 mm thick, 35 µm copper (1 oz), 73.3 × 34 mm, 2 layers for PCB-2 or 1 for PCB-1, green mask, white silkscreen, lead-free HASL.
3. To have the factory fit the small parts of PCB-2, add from the fab folder: for PCBWay, BOM-PCBWay and Centroid-PCBWay; for JLCPCB, BOM-JLCPCB and CPL-JLCPCB.
Everything step by step, up to the first switch-on: “8. FZ-1 — factory board.pdf”.

FOLDERS
fab — gerber archives for the factory, parts lists, SMD placement.
drawings — A3 schematic, layout, drawings, 1:1 template for making PCB-1 at home.
kicad — source projects for KiCad 10.
3d — board models: STEP and GLB. If this folder is not here, it is in a separate archive, FZ-1-zavodska-plata-3D.
Зображення (pictures) — the boards on their own, in the box and with the wires.

IMPORTANT
The boards have been checked on a computer only: none has been made, soldered or powered yet.
Before soldering, compare the names on your modules with those on the board.
Keeping the old control box, with a base (1) printed before 27 Dec 2026? Then trim one post in it: instruction 8, sheet 24.
""" % DATE[1]
PICS = ["pcb-three", "pcb2-top", "pcb2-bottom", "pcb1-top", "pcb1-bottom", "pcb2-box", "pcb1-box", "pcb2-wired", "pcb1-wired"]
def files(tmp):
    W = {}
    for l, n in (("uk", "8. FZ-1 — заводська плата.pdf"), ("en", "8. FZ-1 — factory board.pdf")): W[n] = os.path.join(H, "docs", l, n)
    for d in ("fab", "drawings", "3d", "kicad"):
        for r, ds, fs in os.walk(os.path.join(H, d)):
            ds[:] = [x for x in ds if not x.endswith("-backups")]
            for f in sorted(fs):
                if f[0] != "." and not f.endswith((".kicad_prl", ".lck", "-bak")) and f != "fp-info-cache": p = os.path.join(r, f); W[os.path.relpath(p, H)] = p
    os.makedirs(tmp, exist_ok=True)
    for i, n in enumerate(PICS, 1):
        a, b = os.path.join(H, "docs", "img", n + ".png"), os.path.join(tmp, n + ".jpg")
        if not os.path.exists(b) or os.path.getmtime(b) < os.path.getmtime(a): subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "90", a, "--out", b], check=True, stdout=subprocess.DEVNULL)
        W["Зображення/%02d-%s.jpg" % (i, n)] = b
    for v in W.values(): assert os.path.isfile(v), v
    return W
def pack(p, top, W, text):
    with zipfile.ZipFile(p, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        if text: i = zipfile.ZipInfo(top + "/ПРОЧИТАЙТЕ — README.txt", (2026, 12, 29, 12, 0, 0)); i.compress_type = zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16; z.writestr(i, text)
        for k, v in W.items(): i = zipfile.ZipInfo.from_file(v, top + "/" + k); i.compress_type = zipfile.ZIP_STORED if v.endswith((".jpg", ".zip")) else zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16; z.writestr(i, open(v, "rb").read())
    with zipfile.ZipFile(p) as z:
        assert z.testzip() is None
        for k, v in W.items(): assert hashlib.sha256(z.read(top + "/" + k)).digest() == hashlib.sha256(open(v, "rb").read()).digest(), k
    print("%s: %.1f МиБ, файлов %d" % (p, os.path.getsize(p) / 2 ** 20, len(W) + bool(text)))
def main():
    a = sys.argv[1:]; folder = a[a.index("--folder") + 1] if "--folder" in a else None; out = a[0]; W = files(os.path.join(os.environ.get("TMPDIR", "/tmp"), "fz1-pcb-jpg")); text = ("\ufeff" + UK + "\n\n" + EN).replace("\n", "\r\n").encode("utf-8"); os.makedirs(out, exist_ok=True)
    pack(os.path.join(out, NAME + ".zip"), NAME, {k: v for k, v in W.items() if not k.startswith("3d/")}, text); m = NAME.replace("plata-", "plata-3D-"); pack(os.path.join(out, m + ".zip"), m, {k: v for k, v in W.items() if k.startswith("3d/")}, None)
    if folder:
        for k, v in W.items(): d = os.path.join(folder, k); os.makedirs(os.path.dirname(d), exist_ok=True); shutil.copy2(v, d)
        open(os.path.join(folder, "ПРОЧИТАЙТЕ — README.txt"), "wb").write(text); print("папка", folder)
if __name__ == "__main__": main()
