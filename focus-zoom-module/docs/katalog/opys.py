#!/usr/bin/env python3
# -*- coding: utf-8 -*-
# Опис усіх моделей для друку — FZ-1, корпус моста, друковане кріплення (PDF, укр. й англ.): python3 -B opys.py <куди> <папка з проєктами Bambu X1C/ABS>
# Сторінки каталогу FZ-1 — ті самі (katalog.py), номери й назви — з parts.py обох виробів, столи, кольори й налаштування — з самих файлів .3mf, час і маса — tools/bambu/times.json.
import sys, os, re, json, glob, zipfile, subprocess, importlib.util
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H)
import katalog as K
from opys_text import FZ, BR, KS, TESTS, TXT
PP = K.PP; R = os.path.dirname(K.L.rstrip("/")) + "/"; W = K.W; OUT, BD = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]); os.makedirs(OUT, exist_ok=True)
sp = importlib.util.spec_from_file_location("bridge_parts", R + "bridge-case/parts.py"); BP = importlib.util.module_from_spec(sp); sp.loader.exec_module(BP)
sp = importlib.util.spec_from_file_location("case_parts", R + "storage-case/parts.py"); CP = importlib.util.module_from_spec(sp); sp.loader.exec_module(CP); CPIC = R + "storage-case/pics/"
TIMES = json.load(open(R + "tools/bambu/times.json", encoding="utf-8")); PIC = os.environ.get("FZ_PIC", K.L + "docs/"); BPIC = R + "bridge-case/pics/"
PR = ["FZ-1_probni-detali", "FZ-1_usi-detali", "FZ-1-i-mist_kriplennia", "Korpus-mosta_usi-detali", "FZ-1_inshi-kiltsia", "FZ-1_staryi-variant", "Keis_usi-detali"]          # порядок = номер файлу в описі
def hm(m, q): h, x = divmod(m, 60); a, b = (("год", "хв"), ("h", "min"))[q]; return ("%d %s %02d %s" % (h, a, x, b)) if h else "%d %s" % (x, b)
def gr(v, q): s = ("%.0f" if v >= 10 else "%.1f") % v; return (s if q else s.replace(".", ",")) + (" г", " g")[q]
def load():
    D = {}
    for p in PR:
        f = [x for x in glob.glob(BD + "/" + p + "_X1C_ABS_*.3mf")]; assert len(f) == 1, (p, f); z = zipfile.ZipFile(f[0]); c = z.read("Metadata/model_settings.config").decode("utf-8"); O = {}
        for m in re.finditer(r'<object id="(\d+)">(.*?)</object>', c, re.S): O[m.group(1)] = dict(re.findall(r'<metadata key="([^"]*)" value="([^"]*)"', m.group(2).split("<part")[0]))
        P = []
        for m in re.finditer(r"<plate>(.*?)</plate>", c, re.S):
            t = m.group(1); i = int(re.search(r'plater_id" value="(\d+)"', t).group(1)); n = re.search(r'plater_name" value="([^"]*)"', t).group(1).split(" · "); ids = re.findall(r'object_id" value="(\d+)"', t); im = W + "img/plate-%s-%d.png" % (p, i)
            b = z.read("Metadata/plate_%d.png" % i); open(im, "wb").write(b); P.append(dict(i=i, name=[re.sub(r"^\S+ — ", "", x) for x in n], orange="ORANGE" in n[1], obj=[O[x] for x in ids], img=im, t=TIMES[p][str(i)]["X1C_ABS"]))
        D[p] = dict(file=os.path.basename(f[0]), plates=P)
    return D
B = load(); WHERE = {}                                                                                                                             # номер деталі → {(файл, стіл): скільки}, колір, налаштування
for n, p in enumerate(PR, 1):
    for pl in B[p]["plates"]:
        for o in pl["obj"]:
            m = re.match(r"([BK]?\d+) ", o["name"])
            if m and p not in ("FZ-1_inshi-kiltsia", "FZ-1_staryi-variant"): w = WHERE.setdefault(m.group(1), dict(at={}, orange=pl["orange"], o=o)); w["at"][(n, pl["i"])] = w["at"].get((n, pl["i"]), 0) + 1; assert w["orange"] == pl["orange"], o["name"]
assert set(WHERE) == {str(v.n) for v in PP.I.values() if v.g == "p"} | {v.n for v in BP.I.values() if v.stl} | set(CP.I), "у файлах Bambu не всі деталі"
def bshots():                                                                                                                                       # картинки деталей корпуса моста й кейса, «як лежить на столі»
    J, I = [], {}; inf = W + "binfo.json"; I = json.load(open(inf)) if os.path.exists(inf) else {}
    for v in [*BP.I.values(), *CP.I.values()]:
        if v.stl:
            p = R + ("storage-case" if v.n[0] == "K" else "bridge-case") + "/cad/stl/" + v.stl; k = K.sha(p)
            if I.get(v.n, {}).get("k") != k or not os.path.exists(W + "img/" + v.n + ".png"): J.append(dict(src=p, img=W + "img/" + v.n + ".png", kw=dict(az=-60, el=48 if v.n in ("B1", "K1", "K2", "K3", "K4") else 38), k=k))
    if J:
        json.dump(J, open(W + "bjobs.json", "w")); subprocess.run([K.NP, "-B", H + "/stl.py", W + "bjobs.json", W + "bnew.json"], check=True, stdout=subprocess.DEVNULL)
        for j, r in zip(J, json.load(open(W + "bnew.json"))): assert r[5], "модель не замкнута: " + j["src"]; I[os.path.basename(j["img"])[:-4]] = dict(k=j["k"], r=r)
        json.dump(I, open(inf, "w"))
    return {k: v["r"] for k, v in I.items()}
BI = bshots()
CSS = K.CSS + """.b{display:inline-flex;align-items:center;justify-content:center;background:#ee7f00;color:#fff;font-weight:700;border-radius:2.8mm;padding:0 1.3mm;height:5.6mm;font-size:3.1mm;line-height:1}td .b{height:4mm;font-size:2.5mm;border-radius:2mm;padding:0 1mm;vertical-align:.2mm}td .n{vertical-align:.2mm}
.d td{padding:.95mm 1.3mm;font-size:3.05mm;line-height:1.25}.d td:nth-child(2){font-weight:700;width:38mm}.d .nw{white-space:nowrap}.d th{font-size:2.9mm}.d .gh td{font-weight:700;color:#c25e00;font-size:3.6mm;padding-top:2.2mm;border-bottom:.35mm solid #1d1f22}.o{color:#c25e00;font-weight:700}
.ph{display:flex;gap:5mm;align-items:center;justify-content:space-between;height:54mm;margin:2mm 0 3mm}.ph figure{margin:0;height:100%;display:flex;flex-direction:column;align-items:center;justify-content:flex-end;min-width:0}.ph img{height:48mm;max-width:100%;object-fit:contain}.ph figcaption{font-size:2.8mm;color:#5b5f66;margin-top:.8mm;text-align:center}
.nb{white-space:nowrap}.st{margin:0;padding-left:5mm}.st li{margin:.7mm 0;padding-left:.5mm}.pl{border:.25mm solid #d5d8dd;border-radius:1.4mm;padding:1mm 1.2mm 1.1mm;position:relative}.pl img{display:block;height:19.5mm;margin:0 auto}.pl b{display:block;font-size:2.75mm;line-height:1.18;min-height:6.4mm}.pl p{margin:.4mm 0 0;font-size:2.65mm;color:#5b5f66}.pl i{position:absolute;left:1.2mm;top:1mm;font-style:normal;font-weight:700;font-size:3.3mm}.pl .dot{position:absolute;right:1.4mm;top:1.5mm;width:3mm;height:3mm;border-radius:50%;background:#3b3f45}.pl .or{background:#ee7f00}
.pg h2{margin:2.2mm 0 1.1mm}.f td{padding:.75mm 1.2mm;font-size:3mm}.f td.r,.f th.r{text-align:right;white-space:nowrap}"""
def page(g, q, h, P):
    e, dc = h["e"], h["dc"]; X = {k: v[q] for k, v in TXT.items()}; bb = lambda k: '<i class="b" style="font-style:normal">%s</i>' % k; nb = lambda s: re.sub(r"\b[BK]\d+\b", lambda m: bb(m.group(0)), s)
    def keep(s):                                                                                                                                    # слово, номер у колі й розділовий знак — на одному рядку
        o = []
        for x in s.split(" "):
            t = re.search(r"\{\w+\}|\b[BK]\d+\b", x)
            if t: x = '<span class="nb">%s</span>' % ((o.pop() + " " if o and not o[-1].startswith("<span") else "") + x)
            o.append(x)
        return " ".join(o)
    def tx(s):                                                                                                                                      # {ключ} → номер у колі; перед номером має стояти назва деталі
        for m in re.finditer(r"\{(\w+)\}", s): b = re.sub(r"\{\w+\}", "", s[:m.start()]); assert re.search(PP.STEM[m.group(1)][q], b.lower()[-60:]), (m.group(1), s)
        return nb(re.sub(r"\{(\w+)\}", lambda m: h["badge"](m.group(1)), keep(e(s))))
    at = lambda k: ", ".join("%d · %d" % x for x in sorted(WHERE[k]["at"])); col = lambda k: '<span class="o">%s</span>' % X["orange"] if WHERE[k]["orange"] else X["black"]; tot = lambda k: sum(WHERE[k]["at"].values())
    pcs_ = lambda n: "%d %s" % (n, "pc" if q and n == 1 else X["pc"])
    # 1 — що це, файли, з чого почати
    im = lambda f, t: '<figure><img src="file://%s"><figcaption>%s</figcaption></figure>' % (f, e(t))
    def fz(n): a = PIC + "english-screen/" + n + ".jpg"; return a if q and os.path.exists(a) else PIC + n + ".jpg"
    br_ = lambda n: BPIC + ("uk/", "en/")[q] + n + ".jpg"; rows = []
    for n, p in enumerate(PR, 1): d = B[p]; pcs = sum(len(x["obj"]) for x in d["plates"]); rows.append('<tr><td><b>%d</b></td><td><code>%s</code></td><td>%s</td><td class="r">%d</td><td class="r">%d</td><td class="r">%s</td><td class="r">%s</td></tr>' % (n, d["file"], e(X["what"][n - 1]), pcs, len(d["plates"]), hm(sum(x["t"][0] for x in d["plates"]), q), gr(sum(x["t"][1] for x in d["plates"]), q)))
    li = lambda L: '<ol class="st">%s</ol>' % "".join("<li>%s</li>" % nb(keep(e(x))) for x in L)
    P0 = h["hd"](X["t0"], X["s0"]) + '<div class="ph">%s</div>' % "".join((im(fz("overview-hero"), X["c"][0]), im(fz("control-box"), X["c"][1]), im(fz("motor-unit"), X["c"][2]), im(br_("bridge-swivel-close"), X["c"][3])))
    P0 += '<h2>%s</h2><table class="f"><tr>%s</tr>%s</table>' % (e(X["h1"]), "".join('<th%s>%s</th>' % (' class="r"' if i > 2 else "", e(z)) for i, z in enumerate(X["th"])), "".join(rows)) + h["row"]("1fr 1fr", "<div><h2>%s</h2>%s</div>" % (e(X["h2"]), li(X["start"])), "<div><h2>%s</h2>%s</div>" % (e(X["h3"]), li(X["done"]))) + '<p style="margin:2mm 0 0;color:#5b5f66">%s</p>' % e(X["note"])
    # 2 — столи
    def pl(n, x): return '<div class="pl"><i>%d · %d</i><span class="dot%s"></span><img src="file://%s"><b>%s</b><p>%s · %s</p></div>' % (n, x["i"], " or" if x["orange"] else "", x["img"], e(x["name"][q]), hm(x["t"][0], q), gr(x["t"][1], q))
    G = lambda c, n, a, b=99: '<div style="grid-column:span %d"><h2>%d. %s</h2><div style="display:grid;grid-template-columns:repeat(%d,1fr);gap:2mm">%s</div></div>' % (c, n, e(X["short"][n - 1]), c, "".join(pl(n, x) for x in B[PR[n - 1]]["plates"][a:b]))
    L5 = {}
    for x in B[PR[4]]["plates"]: a, b = x["name"][q].rsplit(", ", 1); L5.setdefault(re.sub(r"^кільця |^rings? (for )?|^the ", "", a), {})[b] = x
    c5 = list(next(iter(L5.values()))); assert len(L5) == 3 and all(list(v) == c5 for v in L5.values()) and len(c5) == 3
    oth = '<div style="grid-column:span 3"><h2>5. %s</h2><table class="f"><tr><th></th>%s</tr>%s</table></div>' % (e(X["short"][4]), "".join("<th>%s</th>" % e(c) for c in c5), "".join('<tr><td><b>%s</b></td>%s</tr>' % (e(a), "".join('<td><b>5 · %d</b><br>%s · %s</td>' % (v[c]["i"], hm(v[c]["t"][0], q), gr(v[c]["t"][1], q)) for c in c5)) for a, v in L5.items()))
    g7 = lambda *c: '<div style="display:grid;grid-template-columns:repeat(7,1fr);gap:0 2mm">%s</div>' % "".join(c); a2 = B[PR[1]]["plates"]
    PL = '<div class="pg">' + h["hd"](X["t2"], X["s2"]) + g7(G(4, 1, 0), G(3, 3, 0)) + g7(G(7, 2, 0, 7)) + g7('<div style="grid-column:span 4;display:grid;grid-template-columns:repeat(4,1fr);gap:2mm;margin-top:2mm;align-self:start">%s</div>' % "".join(pl(2, x) for x in a2[7:]), oth) + g7(G(6, 4, 0), G(1, 6, 0)) + "</div>"
    # 7 — корпус моста
    def bc(k):
        C = CP if k[0] == "K" else BP; v = C.I[k]; o = WHERE[k]["o"]; qn = v.qty if C is CP else max(v.swivel, v.fixed); s = " × ".join("%.0f" % x for x in BI[k][2]); inf = o["sparse_infill_density"].replace("%", " %")
        return '<div class="c"><span class="nn">%s</span><span class="q">%s</span><div class="im"><img src="file://%simg/%s.png"></div><b>%s</b><code>%s</code><p>%s %s</p><p>%s</p><p class="m">%s</p><p class="m">%s</p></div>' % (bb(k), pcs_(qn), W, k, e((v.uk, v.en)[q]), v.stl, s, ("мм", "mm")[q], e(h["X"]["bed"] % C.BED[k][q]), col(k), e(" · ".join([h["X"]["lay"] % dc(o["layer_height"].replace(".", ",") if not q else o["layer_height"]), h["X"]["wal"] % o["wall_loops"], inf])))
    P7 = h["hd"](X["t7"], X["s7"]) + "<h2>%s</h2>" % e(X["h7"]) + h["grid"]([bc(k) for k in "B1 B20 B2 B3 B4 B5 B6 B7".split()], 8, 33).replace("PETG", "PETG") + h["row"]("6fr 4fr", "<div><h2>%s</h2>%s</div>" % (e(X["h8"]), h["grid"]([bc(k) for k in "B21 B22 B23 B24".split()], 4, 27)), '<div style="align-self:end;text-align:center"><img style="max-height:66mm;max-width:100%%" src="file://%s"></div>' % br_("bridge-swivel-parts"))
    # 8, 9 — для чого кожна деталь
    qty = {x[0]: x[3 + q] for s in K.KIT for x in s[1]}; qty["ringz"] = qty["ringf"] = X["ring"]; tr = lambda *c: "<tr>%s</tr>" % "".join("<td>%s</td>" % x if i not in (0, 2, 5, 6) else '<td class="nw">%s</td>' % x for i, x in enumerate(c)); head = "<tr>%s</tr>" % "".join("<th>%s</th>" % e(z) for z in X["thd"])
    assert {k for S_ in FZ for k, *_ in S_[1]} == {k for k, v in PP.I.items() if v.g == "p"} and {k for S_ in BR for k, *_ in S_[1]} == {k for k, v in BP.I.items() if v.stl}
    def spare(k, s): n = tot(k); m = re.match(r"(\d+) ", s); return s + ((" + %d %s" % (n - int(m.group(1)), X["inf"])) if m and " з " not in s and " of " not in s and n > int(m.group(1)) and k not in ("15", "16", "66") else "")
    gh = lambda t: '<tr class="gh"><td colspan="7">%s</td></tr>' % e(t); fr = lambda k, *a: tr(h["badge"](k), e(h["nm"](k)), spare(str(PP.I[k].n), qty[k]), tx(a[2 * q]), tx(a[2 * q + 1]), col(str(PP.I[k].n)), at(str(PP.I[k].n)))
    bz = lambda k, *a: tr(bb(k), e((BP.I[k].uk, BP.I[k].en)[q]), spare(k, pcs_(max(BP.I[k].swivel, BP.I[k].fixed))), tx(a[2 * q]), tx(a[2 * q + 1]), col(k), at(k)); kz = lambda k, *a: tr(bb(k), e((CP.I[k].uk, CP.I[k].en)[q]), spare(k, pcs_(CP.I[k].qty)), tx(a[2 * q]), tx(a[2 * q + 1]), col(k), at(k)); T_ = lambda *b: '<table class="d">%s%s</table>' % (head, "".join(b))
    TN = {x[0]: x[1:3] for x in K.TEST}; assert {x[0] for x in TESTS} == set(TN)
    ts = "".join(tr("—", e(TN[a][q]), pcs_(1), tx(c[q]), tx(d[q]), '<span class="o">%s</span>' % X["orange"] if o else X["black"], w) for a, c, d, o, w in TESTS)
    S1 = [gh(s[0][q]) + "".join(fr(*r) for r in s[1]) for s in FZ]; S2 = [gh(s[0][q]) + "".join(bz(*r) for r in s[1]) for s in BR]
    P8 = h["hd"](X["t8"], X["s8"]) + T_(*S1[:3]); P9 = h["hd"](X["t9"], X["s8"]) + T_(*S1[3:]); P10 = h["hd"](X["t10"], X["s8"]) + T_(*S2, gh(X["gt"]), ts)
    assert {k for S_ in KS for k, *_ in S_[1]} == set(CP.I)
    P11 = '<div class="pg">' + h["hd"](X["t11"], X["s11"]) + g7(G(5, 7, 0), '<div style="grid-column:span 2;align-self:end;text-align:center"><img style="max-height:43mm;max-width:100%%" src="file://%s"></div>' % (CPIC + "keis.jpg")) + '<div style="margin-top:2mm">' + h["grid"]([bc(k) for k in CP.I], 7, 24) + "</div>" + "<h2>%s</h2>" % e(X["h11"]) + T_(*("".join(kz(*r) for r in s[1]) for s in KS)) + "</div>"
    A = [P0, PL, *P, P7, P8, P9, P10, P11]; t = "<!DOCTYPE html><html lang=%s><meta charset=utf-8><title>%s</title><style>%s</style><body>%s</body></html>" % (g, X["t0"], CSS, "".join('<section>%s<div class="ft">%s</div></section>' % (p, X["ft"] % (i + 1, len(A))) for i, p in enumerate(A)))
    open(W + "o-%s.html" % g, "w", encoding="utf-8").write(t); o = os.path.join(OUT, ("Опис моделей.pdf", "Description of the models.pdf")[q])
    subprocess.run(["nice", K.CHROME, "--headless=new", "--disable-gpu", "--no-first-run", "--user-data-dir=" + W + "chr-" + g, "--no-pdf-header-footer", "--print-to-pdf=" + o, "file://" + W + "o-%s.html" % g], capture_output=True, timeout=90, check=True); return o
def abs_(keys, f, lay, wal, inf):                                                                                                                   # налаштування — ті, що у файлах ABS, а не в каталозі для PETG
    f = f.split("/")[-1]; at = lambda n, t: [x for pl in B[PR[n]]["plates"] for x in pl["obj"] if x["name"].startswith(t)]
    o = at(0, TEST_P[f]) if f in TEST_P else at(5, "%d " % PP.I[keys[0]].n) if f.startswith("old-") else [WHERE[str(PP.I[k].n)]["o"] for k in keys]; assert o, f; o = o[0]
    return o.get("layer_height", BASE["layer_height"]).replace(".", ","), o["wall_loops"], o["sparse_infill_density"].replace("%", " %")
BASE = json.loads(zipfile.ZipFile(glob.glob(BD + "/" + PR[1] + "_X1C_ABS_*.3mf")[0]).read("Metadata/project_settings.config")); TEST_P = {"test-letters-plate": "Проба літер (пластинка)", "test-letters-insert": "Проба літер (вставка)", "test-mesh-kit": "Пробник зубів", "rail-test-flange": "Проба фланця планки", "motor-test-slice": "Проба корпусу мотора"}; assert set(TEST_P) == {x[0] for x in K.TEST}
K.WRAP, K.SET = page, abs_
for g in K.TX: K.TX[g]["pet"] = TXT["pet"][g == "en"]
for g, a, b in (("uk", "Папка архіву", "Папка архіву STL"), ("en", "Archive folder", "STL archive folder")):                                              # поруч ще архів із проєктами Bambu
    for k, v in K.TX[g].items():
        if isinstance(v, str): K.TX[g][k] = v.replace(a, b)
for g in ("uk", "en"): print(K.make(g))
