#!/usr/bin/env python3
"""архивы с готовыми файлами Bambu Lab: python3 -B pack.py <папка с папками принтеров> <папка PDF: uk/ en/> <куда> [принтер …] [--plastic ABS]  |  … <папка PDF> [принтер …] --folder <папка>
Без принтеров — по архиву на серию (A, P, X, H), внутри все пластики; с принтерами — один архив только с ними и одним пластиком (PETG, если не сказано иначе). В каждом — обе инструкции и readme.txt.
Наборы под другие пластики лежат в подпапках принтера: X1C/ABS, X1C/ASA, X1C/PLA. Файлы на два цвета — рядом, в подпапке 2-kolory (plan.SUB): без AMS их не открывают по ошибке.
--folder — всё то же просто папкой: все принтеры вместе или только названные."""
import os, sys, zipfile, hashlib, shutil
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H)
import plan, presets
SERIES = {k: [p for p in presets.PRINTERS if p[0] == k] for k in "APXH"}; ALL = tuple(plan.PLASTIC)
DAY = (2026, 12, 27, 12, 0, 0)          # одна дата у всех файлов: из тех же файлов — тот же архив байт в байт
def add(z, path, name, store=False):
    i = zipfile.ZipInfo(name, DAY); i.create_system = 3; i.compress_type = zipfile.ZIP_STORED if store else zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16
    with open(path, "rb") as f: z.writestr(i, f.read())
def files(src, k, kinds=("PETG",)):
    """файлы принтера: путь внутри папки принтеров; набор каждого пластика проверяется на полноту"""
    out = []
    for t in kinds:
        d = k if t == "PETG" else k + "/" + t
        if not os.path.isdir(os.path.join(src, d)):
            if len(kinds) == 1: raise SystemExit("нет набора %s" % d)
            continue
        need = [os.path.join(d, plan.sub(f), "%s_%s%s.3mf" % (f, k, plan.tail(t))) for f in plan.FILES]; have = [os.path.join(q, f) for q in (d, os.path.join(d, plan.SUB)) for f in os.listdir(os.path.join(src, q)) if f.endswith(".3mf")]
        assert sorted(have) == sorted(need), (d, sorted(set(have) ^ set(need))); out += need
    return out
def readme(): return ("\ufeff" + open(os.path.join(H, "readme.txt"), encoding="utf-8").read()).replace("\n", "\r\n").encode("utf-8")
def one(src, pdf, out, name, printers, kinds=ALL):
    p = os.path.join(out, name + ".zip"); want = {}
    with zipfile.ZipFile(p, "w") as z:
        i = zipfile.ZipInfo(name + "/ПРОЧИТАЙТЕ — README.txt", DAY); i.create_system = 3; i.compress_type = zipfile.ZIP_DEFLATED; i.external_attr = 0o644 << 16; z.writestr(i, readme())
        for l in ("uk", "en"):
            for f in sorted(os.listdir(os.path.join(pdf, l))):
                if f.endswith(".pdf"): want[name + "/" + f] = os.path.join(pdf, l, f)
        for k in printers:
            for f in files(src, k, kinds): want["%s/%s" % (name, f)] = os.path.join(src, f)
        for a, b in want.items(): add(z, b, a, a.endswith(".3mf"))
    with zipfile.ZipFile(p) as z:
        assert z.testzip() is None
        for a, b in want.items(): assert hashlib.sha256(z.read(a)).digest() == hashlib.sha256(open(b, "rb").read()).digest(), a
    print("%-30s %5.1f МиБ, файлов %d: %s" % (os.path.basename(p), os.path.getsize(p) / 2 ** 20, len(want) + 1, " ".join(printers)))
def main(src, pdf, out, printers, kind="PETG"):
    os.makedirs(out, exist_ok=True); assert sorted(sum(SERIES.values(), [])) == sorted(presets.PRINTERS), "не все принтеры разложены по архивам"
    if printers: one(src, pdf, out, "Bambu-Lab_" + "_".join(printers) + plan.tail(kind), printers, (kind,))
    else:
        for k, g in SERIES.items(): one(src, pdf, out, "Bambu-Lab-%s-series" % k, g)
def folder(src, pdf, dst, printers):
    os.makedirs(dst, exist_ok=True); open(os.path.join(dst, "ПРОЧИТАЙТЕ — README.txt"), "wb").write(readme()); n = 1
    for l in ("uk", "en"):
        for f in sorted(os.listdir(os.path.join(pdf, l))):
            if f.endswith(".pdf"): shutil.copy2(os.path.join(pdf, l, f), dst); n += 1
    for k in printers or presets.PRINTERS:
        for f in files(src, k, ALL): os.makedirs(os.path.dirname(os.path.join(dst, f)), exist_ok=True); shutil.copy2(os.path.join(src, f), os.path.join(dst, f)); n += 1
    print("папка %s: файлов %d" % (dst, n))
if __name__ == "__main__":
    a = sys.argv[1:]; kind = "PETG"
    if "--plastic" in a: i = a.index("--plastic"); kind = a[i + 1]; a = a[:i] + a[i + 2:]
    if "--folder" in a: i = a.index("--folder"); folder(a[0], a[1], a[i + 1], a[2:i] + a[i + 2:])
    else: main(a[0], a[1], a[2], a[3:], kind)
