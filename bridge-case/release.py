#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""архив корпуса моста: python3 -B release.py <папка PDF с uk/ и en/> <куда> [--folder папка]
STL, вихідні моделі OpenSCAD, картинки з підписами, інструкція 6 двома мовами, README; окремим архівом — 3D-моделі для перегляду. --folder — усе разом просто папкою."""
import os, sys, zipfile, hashlib, shutil
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H); import parts
NAME, DATE = "Korpus-mosta-2026-12-30-v8.2", "30.12.2026"
MAIN = ["bridge-swivel-operator", "bridge-swivel-front", "bridge-swivel-close", "bridge-swivel-parts", "bridge-swivel-angles", "bridge-case-parts", "bridge-case-front", "bridge-case-back", "bridge-case-open", "bridge-case-radio", "bridge-board-front", "bridge-board-back", "bridge-radio", "bridge-nrf-wiring", "bridge-fixed-parts", "bridge-fixed-front", "bridge-with-fz1-front", "bridge-with-fz1-operator", "bridge-swivel-printed-parts"]

D3 = {"Міст на клітці камери": "bridge-on-cage", "Міст у корпусі, рознесений": "bridge-case-exploded", "Плата моста з радіомодулем nRF24": "bridge-board-nrf24"}          # 3d/*.usdz — render/usd.sh


def table(l):
    r = []
    for g in ("p", "f", "e", "o"):
        r.append(parts.GROUPS[g][l].upper())
        for v in parts.I.values():
            if v.g != g: continue
            q = {(1, 1): "1", (0, 1): ""}.get((v.swivel, v.fixed), str(v.swivel)); a = v.stl or (v.a, v.b)[l]
            note = ((" — замість B2, B4, B5 і B6, якщо поворот не потрібен", " — instead of B2, B4, B5 and B6 if you do not need the swivel")[l] if v.n == "B7" else (" — надрукувати першою", " — print it first")[l] if v.n == "B3" else "")
            r.append("%-4s%s%s%s%s" % (v.n, (v.uk, v.en)[l], " × " + q if q and q != "1" else "", ": " + a if a else "", note))
        r.append("")
    return "\n".join(r)


UK = """КОРПУС МОСТА BMPCC НА КЛІТКУ TILTA TA-T01-B
Українською — тут, English — below.

Випуск 8.2 від %s.

ЩО ЗМІНИЛОСЯ. У випусках 8–8.2 — лише інструкція 6: прошивка моста 2.2.20, оновлення з програми, рознімання радіомодуля. Деталі ті самі, що у випуску 7, передруковувати нічого не треба.

ЯКЩО КОРПУС НАДРУКОВАНО ДО 28.12.2026. Кожна деталь — одного кольору. Помаранчева рамка екрана й напис «BMPCC BRIDGE» — окрема суцільна деталь B20: її вставляють у чорний корпус B1 зсередини, клей не потрібен. Заново надрукувати B1 і B20, обидві з цієї теки або обидві з файлу …_v8.3mf для Bambu Lab: літери з файлу v7 сюди не підходять. Решта надрукованих раніше деталей придатна: звислі нитки на B2, B4 і B7 зрізати ножем.

Корпус для плати моста й радіомодуля nRF24. Кріпиться двома гвинтами 1/4″ до правої стійки клітки, з боку рукоятки. Екран повертається від «праворуч» (0°) до «назад, до оператора» (90°) і далі до 110°, нахил — до 40° в обидва боки. Є й простіша кришка без повороту.

%s
З ЧОГО ПОЧАТИ
1. Надрукувати B3 і прикласти до правої стійки клітки: круглий отвір — до верхнього отвору, паз — до п’ятого.
2. Збіглися — друкувати решту: PETG, шар 0,2 мм, без підтримок. B20 — помаранчевим, шар 0,16 мм, заповнення 100 %%.
3. Складання, підключення nRF24 і кріплення — «6. Міст BMPCC — інструкція.pdf», розділи 8 і 9.
4. Немає сталевих гвинтів — у розділі 9 є друковане кріплення B21–B24. Його друкувати з ABS, лежачи: шар 0,12 мм, 5 стінок, заповнення 100 %%, кайма 5 мм. Сталеве міцніше.

ПАПКИ
STL — деталі для друку. Файли для Bambu Lab — в окремих архівах «Bambu-Lab».
Зображення — вигляд на клітці, окремо й разом із FZ-1, деталі, підключення nRF24.
OpenSCAD — вихідні моделі, щоб змінити розміри.
3D-модель — три моделі, які можна крутити: на Mac — пробіл у Finder, на iPhone просто відкрити. Якщо цієї папки тут немає — вона в окремому архіві Korpus-mosta-3D.

ВАЖЛИВО
Корпус перевірено лише на комп’ютерній моделі, на клітці його ще не приміряли. Отвори клітки взято з фото, похибка до 0,5 мм: тому B3 — першою.
"""
EN = """THE BMPCC BRIDGE CASE FOR THE TILTA TA-T01-B CAGE

Issue 8.2 of 30 Dec 2026.

WHAT HAS CHANGED. In issues 8 to 8.2, only instruction 6: bridge firmware 2.2.20, updates from the app, the connectors of the radio module. The parts are the same as in issue 7, nothing has to be printed again.

IF THE CASE WAS PRINTED BEFORE 28 DEC 2026. Every part is one colour. The orange screen frame and the lettering “BMPCC BRIDGE” are a separate solid part, B20: it goes into the black body B1 from the inside, no glue is needed. Print B1 and B20 again, both from this folder or both from the Bambu Lab file …_v8.3mf: the letters of the v7 file do not fit these. The other parts printed earlier will do: cut off hanging strings on B2, B4 and B7 with a knife.

A case for the bridge board and the nRF24 radio module. It is held by two 1/4″ screws on the right-hand bar of the cage, on the grip side. The screen swivels from “to the right” (0°) to “back, to the operator” (90°) and on to 110°, and tilts up to 40° both ways. There is also a simpler lid without the swivel.

%s
WHERE TO START
1. Print B3 and hold it against the right-hand bar of the cage: the round hole to the top hole, the slot to the fifth.
2. If they line up, print the rest: PETG, 0.2 mm layers, no supports. B20 in orange, 0.16 mm layers, 100 %% infill.
3. Assembly, nRF24 wiring and mounting: “6. BMPCC bridge — user guide.pdf”, sections 8 and 9.
4. No steel screws? Section 9 describes the printed fasteners B21–B24. Print them from ABS, lying down: 0.12 mm layers, 5 walls, 100 %% infill, a 5 mm brim. Steel ones are stronger.

FOLDERS
STL — parts to print. Files for Bambu Lab are in the separate “Bambu-Lab” archives.
Зображення (pictures) — on the cage, alone and together with FZ-1, the parts, the nRF24 wiring. Labels in English are in the folder “English”.
OpenSCAD — the source models, to change the sizes.
3D-модель (3D models) — three models you can turn around: on a Mac press Space in Finder, on an iPhone just open the file. If this folder is not here, it is in a separate archive, Korpus-mosta-3D.

IMPORTANT
The case has been checked only on a computer model and has not been tried on the cage yet. The cage holes come from photos, with an error of up to 0.5 mm: that is why B3 comes first.
"""


def files(pdf):
    W = {}
    for f in sorted(os.listdir(os.path.join(H, "cad", "stl"))):
        if f.endswith(".stl"): W["STL/" + f] = os.path.join(H, "cad", "stl", f)
    assert {os.path.basename(k) for k in W} == {v.stl for v in parts.I.values() if v.stl}, "STL и parts.py расходятся"
    for f in ("bridge_case.scad", "abs_fasteners.scad", "abs_screw.scad", "style.scad", "glyphs.scad", "build.sh"): W["OpenSCAD/" + f] = os.path.join(H, "cad", f)
    for n, k in enumerate(MAIN, 1):
        W["Зображення/%02d-%s.jpg" % (n, k)] = os.path.join(H, "pics", "uk", k + ".jpg")
        if k.endswith(("-parts", "-angles", "-wiring")): W["Зображення/English/%02d-%s.jpg" % (n, k)] = os.path.join(H, "pics", "en", k + ".jpg")
    for l in ("uk", "en"):
        fs = [f for f in os.listdir(os.path.join(pdf, l)) if f.startswith("6.") and f.endswith(".pdf")]; assert len(fs) == 1, fs; W[fs[0]] = os.path.join(pdf, l, fs[0])
    for a, b in D3.items(): W["3D-модель/%s.usdz" % a] = os.path.join(H, "3d", b + ".usdz")
    for v in W.values(): assert os.path.isfile(v), v
    return W


def pack(p, top, W, text):
    with zipfile.ZipFile(p, "w", zipfile.ZIP_DEFLATED) as z:
        if text: i = zipfile.ZipInfo(top + "/ПРОЧИТАЙТЕ — README.txt", (2026, 12, 29, 12, 0, 0)); i.compress_type = zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16; z.writestr(i, text)
        for k, v in W.items(): i = zipfile.ZipInfo.from_file(v, top + "/" + k); i.compress_type = zipfile.ZIP_STORED if v.endswith(".jpg") else zipfile.ZIP_DEFLATED; i.external_attr = (0o755 if v.endswith(".sh") else 0o644) << 16; z.writestr(i, open(v, "rb").read())
    with zipfile.ZipFile(p) as z:
        assert z.testzip() is None
        for k, v in W.items(): assert hashlib.sha256(z.read(top + "/" + k)).digest() == hashlib.sha256(open(v, "rb").read()).digest(), k
    print("%s: %.1f МиБ, файлов %d" % (p, os.path.getsize(p) / 2 ** 20, len(W) + bool(text)))


def main():
    a = sys.argv[1:]; folder = a[a.index("--folder") + 1] if "--folder" in a else None; pdf, out = a[0], a[1]; W = files(pdf); text = ("\ufeff" + (UK % (DATE, table(0))) + "\n\n" + (EN % table(1))).replace("\n", "\r\n").encode("utf-8")
    os.makedirs(out, exist_ok=True); m = NAME.replace("mosta-", "mosta-3D-"); d3 = lambda k: k.startswith("3D-")
    pack(os.path.join(out, NAME + ".zip"), NAME, {k: v for k, v in W.items() if not d3(k)}, text); pack(os.path.join(out, m + ".zip"), m, {k: v for k, v in W.items() if d3(k)}, None)
    if folder:
        for k, v in W.items(): d = os.path.join(folder, k); os.makedirs(os.path.dirname(d), exist_ok=True); shutil.copy2(v, d)
        open(os.path.join(folder, "ПРОЧИТАЙТЕ — README.txt"), "wb").write(text); print("папка", folder)


if __name__ == "__main__": main()
