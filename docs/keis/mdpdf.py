#!/usr/bin/env python3
"""Інструкція «Кейс для зберігання» українською та англійською: md/keis.*.md → PDF (A4) або .md із картинками для репозиторію.
   python3 mdpdf.py <куди PDF>                 (…/uk, …/en)
   python3 mdpdf.py --md <папка>               (keis.uk.md, keis.en.md, pics/uk, pics/en)
   Номери й назви деталей — зі storage-case/parts.py, bridge-case/parts.py і focus-zoom-module/docs/sborka/parts.py: {K5} — «Засувка (K5)», {K5!} — лише номер.
   Картинки: storage-case/pics (render/scene.py + labels.py), столи — ../bambu/pics (label.py). «%plates» — столи, «%times» — час і грами (tools/bambu/times.json).
   Верстка — ../bridge/mdpdf.py."""
import importlib.util, json, os, re, sys
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); B = os.path.abspath(H + "/../.."); os.environ.setdefault("FZ_WORK", "/tmp/bmpcc-keis-instruktsiya"); sys.path.insert(0, B + "/tools/bambu")
import plan, presets
def load(n, p): s = importlib.util.spec_from_file_location(n, p); x = importlib.util.module_from_spec(s); s.loader.exec_module(x); return x
m = load("mdpdf_bridge", os.path.join(H, "..", "bridge", "mdpdf.py")); KS, BR, FZ = load("ks", B + "/storage-case/parts.py"), load("br", B + "/bridge-case/parts.py"), load("fz", B + "/focus-zoom-module/docs/sborka/parts.py")
F = "Keis_usi-detali"; PL = plan.FILES[F][2]; T = json.load(open(B + "/tools/bambu/times.json", encoding="utf-8"))[F]; L = {"uk": 0, "en": 1}
m.STEM, m.MD = "keis", os.path.join(H, "md"); m.NAME = {"uk": "11. Кейс для зберігання", "en": "11. Storage case"}
m.REF = {"uk": {"L": "«Друк на Bambu Lab» (інструкція 9)", "B": "«Міст BMPCC — інструкція» (інструкція 6)", "A": "«FZ-1 — складальне креслення та документація» (інструкція 1)"},
         "en": {"L": "“Printing on Bambu Lab” (instruction 9)", "B": "“BMPCC bridge — user guide” (instruction 6)", "A": "“FZ-1 — assembly drawings and documentation” (instruction 1)"}}
m.T["uk"].update(iss="випуск 8 від ", date="29.12.2026"); m.T["en"].update(iss="issue 8 of ", date="29 Dec 2026")
CARD = "h1:last-of-type{break-before:page;margin-top:0}"                              # картка — на окремій сторінці, щоб надрукувати й покласти в кейс
m.CSS += CARD + "\n"
PIC = B + "/storage-case/pics/"; m.PLAIN = tuple(sorted({f[:-4] for d in ("", "uk") for f in os.listdir(PIC + d) if f.endswith(".jpg")})) + tuple("%s-%d" % (F, i + 1) for i in range(len(PL)))
def path(name, lang):
    for f in ("%s%s/%s.jpg" % (PIC, lang, name), "%s%s.jpg" % (PIC, name), "%s/docs/bambu/pics/%s/%s.jpg" % (B, lang, name)):
        if os.path.exists(f): return f
    raise SystemExit("немає картинки " + name)
def part(k, lang):
    v = KS.I.get(k) or BR.I.get(k) or FZ.BYN.get(int(k) if k.isdigit() else -1)
    if not v: raise SystemExit("немає деталі " + k)
    return (v.uk, v.en)[L[lang]], str(v.n)
def hm(x): return "%d:%02d" % divmod(int(x), 60)
def sums(k): return sum(T[str(i + 1)][k][0] for i in range(len(PL))), sum(T[str(i + 1)][k][1] for i in range(len(PL)))
base = m.rd
def rd(lang):
    i, o = L[lang], []; dec = lambda x: ("%.0f" % x)
    for l in base(lang).split("\n"):
        if l == "%plates":
            for a, z in ((0, 2), (2, 5)): o += [" ".join("![%s %d. %s](%s-%d =%d)" % (("Стіл", "Plate")[i], b + 1, PL[b][i], F, b + 1, 84 if z == 2 else 55) for b in range(a, z)), ""]
        elif l == "%times":
            ks = ["A1-mini", "A1", "P1S", "P2S", "X1C", "X2D"]; o += ["| %s | %s | %s |" % (("Стіл", "Plate")[i], ("Пластик, г", "Filament, g")[i], " | ".join(presets.PRINTERS[k][0].replace("X1 Carbon", "X1C") for k in ks)), "|" + "---|" * (2 + len(ks))]
            for n, pl in enumerate(PL): t = T[str(n + 1)]; o.append("| %d. %s | %s | %s |" % (n + 1, pl[i].split(" (")[0], dec(max(t[k][1] for k in ks)), " | ".join(hm(t[k][0]) for k in ks)))
            o.append("| **%s** | **%s** | %s |" % (("Разом", "Total")[i], dec(max(sums(k)[1] for k in ks)), " | ".join("**%s**" % hm(sums(k)[0]) for k in ks)))
        elif l.startswith("%"): raise SystemExit("невідомий рядок: " + l)
        else:
            l = re.sub(r"\{([KB]?\d+)(!?)\}", lambda x: part(x.group(1), lang)[1] if x.group(2) else "%s (%s)" % part(x.group(1), lang), l)
            l = re.sub(r"\{sum (\S+) ([hg])\}", lambda x: (hm(sums(x.group(1))[0]) if x.group(2) == "h" else dec(sums(x.group(1))[1])), l); o.append(l)
    return "\n".join(o)
m.rd, m.path = rd, path
if __name__ == "__main__": m.main()
