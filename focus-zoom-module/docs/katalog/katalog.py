#!/usr/bin/env python3
# -*- coding: utf-8 -*-
# Каталог всех печатных деталей FZ-1 (PDF, украинский и английский): python3 -B katalog.py <куда>
# Номера и названия — из docs/sborka/parts.py, положение, цвет и настройки — из таблицы листа 13 (tablytsi-*.json), пробные детали — из инструкции 3. Картинки рисует stl.py (numpy: NUMPY_PYTHON).
# IT — «путь в архиве моделей → файл проекта»: из него же собирается архив с моделями.
import sys, os, json, html, subprocess, re, hashlib, tempfile
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); L = os.path.dirname(os.path.dirname(H)) + "/"; sys.path.insert(0, L + "docs/sborka")
import parts as PP
CHROME = os.environ.get("CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"); NP = os.environ.get("NUMPY_PYTHON", "/Applications/Blender.app/Contents/Resources/4.5/python/bin/python3.11")
W = os.path.join(os.environ.get("FZ_WORK") or os.path.join(tempfile.gettempdir(), "fz1-katalog"), ""); sha = lambda p: hashlib.sha256(open(p, "rb").read()).hexdigest()
def walk(d): return [os.path.join(a, f) for a, _, fs in os.walk(d) for f in fs]
M = W; STL = L + "cad/stl/"; OLD = L + "cad/old-rail/stl/"; ISS = ("випуск 5 від 27.12.2026", "issue 5 of 27 Dec 2026")
F = ["1. FZ-1 — комплект для друку (kit to print)", "2. FZ-1 — пробні деталі (test pieces)", "3. FZ-1 — інші діаметри кілець (other ring sizes)", "4. FZ-1 — UNI однією пластиною (UNI on one plate)", "5. FZ-1 — старий варіант кронштейнів (old version of the brackets)"]
TAB = {l: json.load(open(L + "docs/sborka/tablytsi-%s.json" % l, encoding="utf-8")) for l in ("uk", "en")}
ROW = {l: {r[0]: r for r in TAB[l]["kit"] if isinstance(r, list)} for l in TAB}; HEAD = {l: [r for r in TAB[l]["kit"] if isinstance(r, str)] for l in TAB}
K_ = "nikon-zoom-id72.5-z111 nikon-focus-id72.5-z101 lumix-zoom-id56-z90 lumix-focus-id56-z80 oly-zoom-id72-z100 oly-focus-id71.5-z111".split(); LS = {"nikon": "Nikon 16-85", "lumix": "Lumix 35-100", "oly": "Olympus 14-45"}
# папка → (ключ детали, файл проекта, файл комплекта, сколько укр., англ., уточнение укр., англ.)
one = lambda k, f, n=None: (k, f, (n or f) + "_x1", "1 шт.", "1 pc", "", ""); two = lambda k, f: (k, f, f + "_x2", "2 шт.", "2 pcs", "", "")
KIT = [("1-control-box", [one("base", "box-base"), one("lid", "box-lid"), ("knob", "box-knob-nakatka", "box-knob-nakatka_x1", "1 з двох", "1 of 2", "на вал із накаткою", "for a knurled shaft"), ("knob", "box-knob", "box-knob-lyska_x1", "1 з двох", "1 of 2", "на вал із лискою", "for a flatted shaft"), two("button", "box-button")]),
       ("2-box-mount", [one("cbase", "clamp-base"), one("cjaw", "clamp-jaw"), one("shoe", "handle-mount")]), ("3-rail-and-arms", [one("rail", "rail"), one("armr", "arm-r"), one("arml", "arm-l")]),
       ("4-motor-units", [two("mbody", "motor-body"), one("capz", "motor-cap-zoom"), one("capf", "motor-cap-focus"), two("pinion", "pinion-28byj48-z18")]),
       ("5-lens-rings", [("ringz" if "zoom" in f else "ringf", "rings/" + f, f + "_x1", "1 шт.", "1 pc", LS[f.split("-")[0]], LS[f.split("-")[0]]) for f in K_]), ("6-uni-rings", [two("band", "uni-band"), one("spacer", "uni-spacer")])]
assert [k for g in KIT for k in dict.fromkeys(x[0] for x in g[1])] == [v.key for v in PP.I.values() if v.g == "p"]                          # порядок и состав — как в едином списке
for (d, L_), h in zip(KIT, HEAD["uk"]): assert "`%s`" % d in h, (d, h)
for g in KIT:                                                                                                                                # имя файла комплекта разрешено единым списком
    for k, f, n, *_ in g[1]: assert any(re.fullmatch(re.escape(x).replace("…", ".+"), n) for x in PP.I[k].files), (k, n)
ALLR = sorted(p[len(STL):-4] for p in walk(STL + "rings") if p.endswith(".stl")); assert len(ALLR) == 24
TEST = [("test-mesh-kit", "Проба зачеплення і посадки на вал", "Test of the mesh and the shaft fit", "як є", "as it is", "0,16", "3", "100 %"), ("rail-test-flange", "Проба фланця і гнізда планки", "Test of the rail flange and pocket", "як є", "as it is", "0,2", "4", "30 %"), ("motor-test-slice", "Проба корпуса мотора", "Test of the motor housing", "лицем", "face down", "0,2", "4", "40 %")]
for l, j in (("uk", 0), ("en", 1)):                                                                                                          # настройки пробных деталей — те же, что в инструкции 3
    dc = lambda s: s if j == 0 else re.sub(r"(\d),(\d)", r"\1.\2", s); t = open(L + "docs/instruktsii/md/print.%s.md" % l, encoding="utf-8").read(); any_ = ("будь-який", "any")[j]
    for f, u, e_, a, b, *s in TEST: assert "| `%s` | 1 | %s | %s | %s | %s | %s |" % (f, (a, b)[j], any_, *map(dc, s)) in t, (l, f)
OLDP = [("rail", "old-rail"), ("armr", "old-arm-r"), ("arml", "old-arm-l")]
IT = [(F[0] + "/" + g[0] + "/" + x[2] + ".stl", STL + x[1] + ".stl") for g in KIT for x in g[1]] + [(F[1] + "/" + x[0] + ".stl", STL + x[0] + ".stl") for x in TEST] + [(F[2] + "/" + s.split("/")[1] + ".stl", STL + s + ".stl") for s in ALLR] + [(F[3] + "/uni-plate.stl", STL + "uni-plate.stl")] + [(F[4] + "/" + f + "_x1.stl", OLD + f + ".stl") for _, f in OLDP]
allp = {p for d in (STL, OLD) for p in walk(d) if p.endswith(".stl")}; assert {p for _, p in IT} == allp and len(allp) == 48 and len(IT) == 54, (len(IT), len(allp), allp ^ {p for _, p in IT})          # в каталоге — все детали, что есть в папках STL
def shots():                                                                                                                                 # картинки и размеры; перерисовывается только изменившееся
    os.makedirs(W + "img", exist_ok=True); inf = W + "info.json"; I = json.load(open(inf)) if os.path.exists(inf) else {}; J = []; key = {}
    for p in sorted(allp):
        b = os.path.basename(p)[:-4]
        for n, kw in [(b, {})] + ([(b + "-low", dict(az=90, el=-55, W=420, H=420))] if b in ("motor-cap-zoom", "motor-cap-focus", "box-lid") else []):
            key[n] = sha(p) + sha(H + "/stl.py")[:8]
            if n not in I or I[n]["key"] != key[n] or not os.path.exists(W + "img/" + n + ".png"): J.append(dict(src=p, img=W + "img/" + n + ".png", kw=kw))
    if J:
        json.dump(J, open(W + "jobs.json", "w")); subprocess.run([NP, "-B", H + "/stl.py", W + "jobs.json", W + "new.json"], check=True, stdout=subprocess.DEVNULL)
        for j, r in zip(J, json.load(open(W + "new.json"))): n = os.path.basename(j["img"])[:-4]; assert r[5], "модель не замкнута: " + n; I[n] = dict(key=key[n], r=r)
        json.dump(I, open(inf, "w"))
    return {n: I[n]["r"] for n in key}
INF = shots(); e = lambda s: re.sub(r"(\d) (walls|%)", "\\1\u00a0\\2", re.sub(r"(стінок|шар|layer) (\d)", "\\1\u00a0\\2", html.escape(s, quote=False).replace(" × ", "\u00a0×\u00a0").replace("V-", "V-\u2060")))
CSS = """@page{size:297mm 210mm;margin:0}*{box-sizing:border-box}body{margin:0;font:3.1mm/1.25 "PT Sans",sans-serif;color:#1d1f22;-webkit-print-color-adjust:exact}section{width:297mm;height:210mm;padding:9mm 9mm 0;overflow:hidden;page-break-after:always;position:relative}section:last-child{page-break-after:auto}
h1{font:700 6mm/1.1 "PT Sans";margin:0 0 1mm;padding-left:3mm;border-left:1.6mm solid #ee7f00}h2{font:700 4.1mm/1.2 "PT Sans";margin:3.4mm 0 1.6mm;color:#c25e00;white-space:nowrap}h2 code{font:3.7mm "PT Mono",monospace}
.s{color:#5b5f66;margin:0 0 1mm 4.6mm}.g{display:grid;gap:2.4mm}.c{position:relative;border:.25mm solid #d5d8dd;border-radius:1.6mm;padding:2mm 1.5mm 1.5mm;text-align:center;background:#fff;display:flex;flex-direction:column}.im{height:var(--h);display:flex;gap:1mm;align-items:center;justify-content:center;margin-bottom:1mm;padding-top:5mm}.im img{max-width:100%;max-height:100%;min-width:0;flex:0 1 auto;object-fit:contain}
.c b{display:block;font-size:3.3mm;line-height:1.18}.c .w{font-size:2.9mm;color:#1d1f22}.c code{display:block;font:2.5mm "PT Mono",monospace;background:#f1f2f4;border-radius:.6mm;margin:.9mm 0;padding:.5mm .3mm;overflow-wrap:anywhere}.c p{margin:0;font-size:2.7mm;color:#3c4046}.c .m{color:#5b5f66}
.n{display:inline-flex;align-items:center;justify-content:center;background:#ee7f00;color:#fff;font-weight:700;border-radius:50%;width:5.6mm;height:5.6mm;font-size:3.3mm;line-height:1}.nn{position:absolute;left:1.4mm;top:1.4mm;display:flex;gap:.8mm;z-index:2}.q{position:absolute;right:1.8mm;top:1.9mm;font-weight:700;font-size:3.5mm;z-index:2}td .n,.s .n{width:4mm;height:4mm;font-size:2.5mm}.s .n{vertical-align:.35mm}.r .c{padding-left:.7mm;padding-right:.7mm}.r .c code{font-size:2.2mm;padding:.5mm 0}
table{border-collapse:collapse;width:100%;font-size:3mm}td,th{border-bottom:.15mm solid #c9ccd1;padding:.35mm 1.2mm;text-align:left;vertical-align:middle}th{border-bottom:.35mm solid #1d1f22}td code{font:2.65mm "PT Mono",monospace;white-space:nowrap}.ft{position:absolute;right:9mm;bottom:5mm;color:#5b5f66;font-size:2.7mm}"""
TX = {"uk": dict(mm="мм", t1="FZ-1 — комплект для друку: блок керування, кріплення, планка", t2="FZ-1 — комплект для друку: блоки моторів і кільця", t3="FZ-1 — пробні деталі, інші діаметри кілець, UNI однією пластиною, старий варіант", s1="Папка архіву «1. FZ-1 — комплект для друку». Число в помаранчевому колі {1} — номер деталі, той самий, що в усіх інструкціях; праворуч — скільки штук друкувати. Розмір — як деталь лежить на столі. Планка 8 нова, від 27.12.2026: надруковану раніше замінити.", s2="Папка архіву «1. FZ-1 — комплект для друку». Кільця-шестерні друкують тільки на свої об’єктиви. Стрічку UNI 17, надруковану до 27.12.2026, замінити.", s3="Три пробні деталі надрукуйте першими: вони показують, чи підійдуть розміри. У сам привід вони не входять, тому номерів у них немає.",
              f2="Папка архіву 2. Пробні деталі", f4="Папка архіву 4. UNI", f5="Папка архіву 5. Старий варіант: лише всі три разом", sup="з підтримками в пазах", f3="Папка архіву 3. Інші діаметри кілець — якщо замір не збігся з розрахунком", th=["№", "Кільце-шестерня", "Розрахунковий Ø, він і в комплекті", "Ø на 1 мм менший", "Ø на 1 мм більший", "Ø на 2 мм більший"], id="id — діаметр отвору, мм; z — кількість зубів. В обох кілець одного об’єктива беріть однаковий зсув.", ttl="FZ-1 — каталог деталей для друку", one="1 шт.", bed="на стіл — %s", any="колір будь-який", lay="шар %s", wal="стінок %s", pg="FZ-1 — каталог деталей · %s · %d / 3", pl="Стрічка UNI і проставка UNI разом", pet=" PETG, сопло 0,4 мм, без підтримок."),
      "en": dict(mm="mm", t1="FZ-1 — kit to print: control box, mounts, rail", t2="FZ-1 — kit to print: motor units and rings", t3="FZ-1 — test pieces, other ring sizes, UNI on one plate, old version", s1="Archive folder “1. FZ-1 — комплект для друку (kit to print)”. The number in the orange circle {1} is the part number, the same as in all the instructions; on the right is how many to print. The size is as the part lies on the bed. Rail 8 is new, of 27 Dec 2026: replace one printed earlier.", s2="Archive folder “1. FZ-1 — комплект для друку (kit to print)”. Print the ring gears for your own lenses only. Replace a UNI band 17 printed before 27 Dec 2026.", s3="Print the three test pieces first: they show whether the sizes will fit. They are not part of the drive itself, so they have no numbers.",
              f2="Archive folder 2. Test pieces", f4="Archive folder 4. UNI", f5="Archive folder 5. Old version: all three together only", sup="with supports in the slots", f3="Archive folder 3. Other ring sizes, if your measurement differs from the calculated one", th=["No.", "Ring gear", "Calculated Ø, also in the kit", "Ø 1 mm smaller", "Ø 1 mm larger", "Ø 2 mm larger"], id="id is the hole Ø in mm, z the number of teeth. Both rings of one lens get the same shift.", ttl="FZ-1 — catalogue of the parts to print", one="1 pc", bed="on the bed: %s", any="any colour", lay="layer %s", wal="%s walls", pg="FZ-1 — parts catalogue · %s · %d / 3", pl="UNI band and UNI spacer together", pet=" PETG, 0.4 mm nozzle, no supports.")}
def make(g):
    q = 0 if g == "uk" else 1; X = TX[g]; dc = lambda s: s if q == 0 else re.sub(r"(\d),(\d)", r"\1.\2", s); nm = lambda k: (PP.I[k].uk, PP.I[k].en)[q]; badge = lambda k: '<i class="n" style="font-style:normal">%d</i>' % PP.I[k].n
    def box(keys, f, n, qty, title, w, d, col, lay, wal, inf):
        b = f.split("/")[-1]; s = " × ".join("%.0f" % x for x in INF[b][2]); alt = M + "img/" + b + "-low.png"; im = '<img src="file://%simg/%s.png">' % (M, b) + ('<img src="file://%s">' % alt if os.path.exists(alt) else "")
        st = " · ".join([X["lay"] % dc(lay)] + ([X["wal"] % wal] if wal != "—" else []) + [inf])
        return '<div class="c">%s<span class="q">%s</span><div class="im">%s</div><b>%s</b>%s<code>%s.stl</code><p>%s</p><p>%s</p><p class="m">%s</p></div>' % ('<span class="nn">%s</span>' % "".join(badge(k) for k in keys) if keys else "", e(qty), im, e(title), '<span class="w">%s</span>' % e(w) if w else "", e(n), e("%s %s" % (s, X["mm"])), e(X["bed"] % d), e(col) + "<br>" + e(st))
    def card(x):
        k, f, n, u, en_, w1, w2 = x; r = ROW[g][k]; return box([k], f, n, (u, en_)[q], nm(k), (w1, w2)[q], r[4].replace("*", ""), r[5], *r[6:9])
    grid = lambda C, n, h: '<div class="g%s" style="grid-template-columns:repeat(%d,1fr);--h:%dmm">%s</div>' % (" r" if n == 6 else "", n, h, "".join(C)); row = lambda w, *c: '<div style="display:grid;grid-template-columns:%s;gap:5mm">%s</div>' % (w, "".join(c)); hd = lambda a, c: '<h1>%s</h1><p class="s">%s</p>' % (e(a), e(c).replace("{1}", badge("base")))
    def grp(i, n, h):
        t = re.sub(r"(, аркуш|, sheet) \{@\w+\}", "", HEAD[g][i]).replace("**", ""); assert "{" not in t and "*" not in t, t
        return '<div><h2>%s</h2>%s</div>' % (re.sub("`(.*?)`", r"<code>\1</code>", e(t)), grid(map(card, KIT[i][1]), n, h))
    SP = []
    for f in K_:
        a, b = f.split("-")[:2]; num = lambda x: float(re.search(r"id([\d.]+)", x).group(1)); v = sorted((x.split("/")[1] for x in ALLR if x.startswith("rings/%s-%s-" % (a, b)) and x.split("/")[1] != f), key=num); assert [round(num(x) - num(f), 2) for x in v] == [-1, 1, 2], v; k = "ringz" if b == "zoom" else "ringf"
        SP.append("<tr><td>%s</td><td>%s, %s</td><td><code>%s</code></td>%s</tr>" % (badge(k), e(nm(k)), LS[a], f, "".join("<td><code>%s</code></td>" % x for x in v)))
    r = ROW[g]["band"]; P1 = hd(X["t1"], X["s1"] + X["pet"]) + grp(0, 5, 46) + row("1fr 1fr", grp(1, 3, 46), grp(2, 3, 46)); P2 = hd(X["t2"], X["s2"]) + grp(3, 4, 46) + row("6fr 2.6fr", grp(4, 6, 34), grp(5, 2, 34))
    P3 = hd(X["t3"], X["s3"]) + '<h2>%s</h2>' % e(X["f2"]) + grid([box([], f, f, X["one"], (u, en_)[q], "", (a, b)[q], X["any"], *s) for f, u, en_, a, b, *s in TEST], 3, 25)
    P3 += '<h2>%s</h2><table><tr>%s</tr>%s</table><p style="margin:1.1mm 0 0;color:#5b5f66;font-size:2.8mm">%s</p>' % (e(X["f3"]), "".join("<th>%s</th>" % e(z) for z in X["th"]), "".join(SP), e(X["id"]))
    old = lambda k, f: (lambda t: box([k], f, f + "_x1", X["one"], nm(k), X["sup"] if k == "rail" else "", t[4].replace("*", ""), t[5], *t[6:9]))(ROW[g][k])
    P3 += row("62mm 1fr", '<div><h2>%s</h2>%s</div>' % (e(X["f4"]), grid([box(["band", "spacer"], "uni-plate", "uni-plate", X["one"], X["pl"], "", r[4], r[5], *r[6:9])], 1, 22)), '<div><h2>%s</h2>%s</div>' % (e(X["f5"]), grid([old(*x) for x in OLDP], 3, 22)))
    h = "<!DOCTYPE html><html lang=%s><meta charset=utf-8><title>%s</title><style>%s</style><body>%s</body></html>" % (g, X["ttl"], CSS, "".join('<section>%s<div class="ft">%s</div></section>' % (p, X["pg"] % (ISS[q], i + 1)) for i, p in enumerate((P1, P2, P3)))); open(W + "k-%s.html" % g, "w", encoding="utf-8").write(h); o = os.path.join(OUT, ("Каталог деталей.pdf", "Parts catalogue.pdf")[q])
    subprocess.run(["nice", CHROME, "--headless=new", "--disable-gpu", "--no-first-run", "--user-data-dir=" + W + "chr-" + g, "--no-pdf-header-footer", "--print-to-pdf=" + o, "file://" + W + "k-%s.html" % g], capture_output=True, timeout=90, check=True); return o
if __name__ == "__main__":
    OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
    for g in ("uk", "en"): print(make(g))
