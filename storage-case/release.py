#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""архів кейса для зберігання: python3 -B release.py <тека PDF з uk/ та en/> <куди> [--folder тека]
STL, вихідна модель OpenSCAD, картинки, інструкція 11 двома мовами, README. --folder — те саме просто текою."""
import os, sys, zipfile, hashlib, shutil
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H); import parts
NAME, DATE = "Keis-2026-12-29-v8", "29.12.2026"
PICS = [("keis", "keis", "case"), ("all", "lotky", "trays"), ("top1", "lotok-1", "tray-1"), ("top2", "lotok-2", "tray-2"), ("top3", "lotok-3", "tray-3"), ("open", "vidkryty", "open"), ("latch", "zasuvka", "latch"), ("latchin", "vstavyty-zasuvku", "fit-latch"), ("handle", "ruchka", "handle")]


def table(l): return "\n".join("%-4s%s%s: %s — %s, %s" % (v.n, (v.uk, v.en)[l], " × %d" % v.qty if v.qty > 1 else "", v.stl, ({"black": "чорний", "orange": "помаранчевий"}[v.colour], v.colour)[l], parts.BED[v.n][l]) for v in parts.I.values())


UK = """КЕЙС ДЛЯ ЗБЕРІГАННЯ: FZ-1 І МІСТ BMPCC
Українською — тут, English — below.

Випуск 8 від %s. Кейс у ньому вперше.

Друкований кейс для всього комплекту. Три лотки стають один на одний, кожен стик тримає помаранчева засувка, зверху — кришка з ручкою. Розмір 162 × 163 × 211 мм, з піднятою ручкою 261 мм. Порожній — близько 0,6 кг з ABS або 0,7 кг із PETG.

ЩО ДЕ ЛЕЖИТЬ
Лоток 1 — планка з кронштейнами й обома моторами, як знято з камери.
Лоток 2 — блок керування з хомутом, башмак, міст у корпусі, його кронштейн, блок живлення 12 В.
Лоток 3 — кільця, кабелі, ключі, блок живлення 5 В, дрібне.

ДЕТАЛІ
%s

З ЧОГО ПОЧАТИ
1. Друкувати останнім, коли деталі FZ-1 і корпус моста вже приміряно на камері: зміниться деталь — зміниться і її гніздо.
2. Спершу K5, K6, K7 і K1: на них видно, чи клацає засувка й чи ходить ручка. Далі K2, потім K3 і K4.
3. Шар 0,2 мм, без підтримок. Літо, спека в машині — друкувати з ABS.
4. Складання й користування — «11. Кейс для зберігання.pdf».

ПАПКИ
STL — деталі для друку. Готові файли для принтерів Bambu Lab, Keis_usi-detali, — в окремих архівах «Bambu-Lab».
Зображення — кейс, лотки, засувка, ручка.
OpenSCAD — вихідна модель, щоб змінити гнізда під свої речі.

ВАЖЛИВО
Кейс перевірено лише на комп’ютерній моделі, на принтері його ще не друкували. Він не водонепроникний і не розрахований на падіння.
"""
EN = """STORAGE CASE FOR FZ-1 AND THE BMPCC BRIDGE

Issue 8 of 29 Dec 2026, the first one with the case.

A printed case for the whole kit. Three trays stack on one another, an orange latch holds every joint, and a lid with a handle goes on top. 162 × 163 × 211 mm, 261 mm with the handle up. Empty it weighs about 0.6 kg in ABS or 0.7 kg in PETG.

WHAT GOES WHERE
Tray 1: the rail with its brackets and both motors, just as it comes off the camera.
Tray 2: the control box with its clamp, the shoe, the bridge in its case, its bracket, the 12 V power supply.
Tray 3: rings, cables, keys, the 5 V power supply, small things.

PARTS
%s

WHERE TO START
1. Print it last, when the FZ-1 parts and the bridge case have been tried on the camera: if a part changes, so does its place in the tray.
2. First K5, K6, K7 and K1: they show whether the latch clicks and the handle moves. Then K2, then K3 and K4.
3. 0.2 mm layers, no supports. For summer heat in a car, print it from ABS.
4. Assembly and use: “11. Storage case.pdf”.

FOLDERS
STL — parts to print. Ready files for Bambu Lab printers, Keis_usi-detali, are in the separate “Bambu-Lab” archives.
Зображення (pictures) — the case, trays, latch and handle. Labels in English are in the folder “English”.
OpenSCAD — the source model, to change the places for your own things.

IMPORTANT
The case has been checked only on a computer model and has not been printed yet. It is not waterproof and is not made to be dropped.
"""


def files(pdf):
    W = {"STL/" + v.stl: os.path.join(H, "cad", "stl", v.stl) for v in parts.I.values()}
    assert {f for f in os.listdir(os.path.join(H, "cad", "stl")) if f.endswith(".stl")} == {v.stl for v in parts.I.values()}, "STL і parts.py розходяться"
    for f in ("storage_case.scad", "build.sh"): W["OpenSCAD/" + f] = os.path.join(H, "cad", f)
    for n, (k, uk, en) in enumerate(PICS, 1):
        a = os.path.join(H, "pics", "uk", k + ".jpg"); W["Зображення/%02d-%s.jpg" % (n, uk)] = a if os.path.isfile(a) else os.path.join(H, "pics", k + ".jpg")
        if os.path.isfile(a): W["Зображення/English/%02d-%s.jpg" % (n, en)] = os.path.join(H, "pics", "en", k + ".jpg")
    for l in ("uk", "en"):
        fs = [f for f in os.listdir(os.path.join(pdf, l)) if f.startswith("11.") and f.endswith(".pdf")]; assert len(fs) == 1, fs; W[fs[0]] = os.path.join(pdf, l, fs[0])
    for v in W.values(): assert os.path.isfile(v), v
    return W


def main():
    a = sys.argv[1:]; folder = a[a.index("--folder") + 1] if "--folder" in a else None; W = files(a[0]); text = ("\ufeff" + (UK % (DATE, table(0))) + "\n\n" + (EN % table(1))).replace("\n", "\r\n").encode("utf-8")
    os.makedirs(a[1], exist_ok=True); p = os.path.join(a[1], NAME + ".zip")
    with zipfile.ZipFile(p, "w", zipfile.ZIP_DEFLATED) as z:
        i = zipfile.ZipInfo(NAME + "/ПРОЧИТАЙТЕ — README.txt", (2026, 12, 29, 12, 0, 0)); i.compress_type = zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16; z.writestr(i, text)
        for k, v in W.items(): i = zipfile.ZipInfo.from_file(v, NAME + "/" + k); i.compress_type = zipfile.ZIP_STORED if v.endswith(".jpg") else zipfile.ZIP_DEFLATED; i.external_attr = (0o755 if v.endswith(".sh") else 0o644) << 16; z.writestr(i, open(v, "rb").read())
    with zipfile.ZipFile(p) as z:
        assert z.testzip() is None
        for k, v in W.items(): assert hashlib.sha256(z.read(NAME + "/" + k)).digest() == hashlib.sha256(open(v, "rb").read()).digest(), k
    print("%s: %.1f МіБ, файлів %d" % (p, os.path.getsize(p) / 2 ** 20, len(W) + 1))
    if folder:
        for k, v in W.items(): d = os.path.join(folder, k); os.makedirs(os.path.dirname(d), exist_ok=True); shutil.copy2(v, d)
        open(os.path.join(folder, "ПРОЧИТАЙТЕ — README.txt"), "wb").write(text); print("тека", folder)


if __name__ == "__main__": main()
