#!/usr/bin/env python3
"""Інструкція «Друк на Bambu Lab» українською та англійською: md/bambu.*.md → PDF (A4) або .md із картинками для репозиторію.
   python3 mdpdf.py <куди PDF>                 (…/uk, …/en)
   python3 mdpdf.py --md <папка>               (bambu.uk.md, bambu.en.md, pics/uk, pics/en)
   Номери, назви, столи — з tools/bambu/plan.py, час і грами — з tools/bambu/times.json (times.py), картинки столів — pics/ (label.py).
   У тексті: {ключ деталі} — «назва (номер)»; «%plates файл» — картинки столів файлу; «%rings» — таблиця кілець під інші діаметри; «%times» — таблиця часу; «%plastics» — час і грами X1C у різних пластиках; «%printers» — список принтерів.
   Оглядові картинки «all-…» (усі столи файлу разом) — overview.py.
   Верстка — ../bridge/mdpdf.py."""
import importlib.util, json, os, re, sys
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); os.environ.setdefault("FZ_WORK", "/tmp/bmpcc-bambu-instruktsiya"); sys.path.insert(0, os.path.join(H, "..", "..", "tools", "bambu"))
import plan, presets
sp = importlib.util.spec_from_file_location("mdpdf_bridge", os.path.join(H, "..", "bridge", "mdpdf.py")); m = importlib.util.module_from_spec(sp); sp.loader.exec_module(m)
m.STEM, m.MD = "bambu", os.path.join(H, "md"); T = json.load(open(os.path.join(H, "..", "..", "tools", "bambu", "times.json"), encoding="utf-8")); NM = plan.names(); NM["pbolt"] = tuple(x.split(", 37")[0] for x in NM["pbolt37"])      # назва без довжини
m.NAME = {"uk": "9. Друк на Bambu Lab", "en": "9. Printing on Bambu Lab"}
m.REF = {"uk": {"P": "«FZ-1 — друк деталей» (інструкція 3)", "K": "«FZ-1 — список деталей комплекту» (інструкція 2)", "A": "«FZ-1 — складальне креслення та документація» (інструкція 1)", "B": "«Міст BMPCC — інструкція» (інструкція 6)", "J": "«FZ-1 — друковане кріплення» (інструкція 10)", "E": "«Кейс для зберігання» (інструкція 11)"}, "en": {"E": "“Storage case” (instruction 11)", "J": "“FZ-1 — printed fasteners” (instruction 10)", "P": "“FZ-1 — printing the parts” (instruction 3)", "K": "“FZ-1 — kit parts list” (instruction 2)", "A": "“FZ-1 — assembly drawings and documentation” (instruction 1)", "B": "“BMPCC bridge — user guide” (instruction 6)"}}
m.T["uk"].update(iss="випуск 8 від ", date="29.12.2026"); m.T["en"].update(iss="issue 8 of ", date="29 Dec 2026")
m.CSS += "tr.grp{break-after:avoid}\n"                         # назва файлу в таблиці часу не лишається сама внизу сторінки
PLATES = list(plan.FILES)                                              # у кожному файлі — одна котушка: колір стола — на початку його назви
def pic(f, i): return "%s-%d" % (f, i + 1)
m.PLAIN = tuple(pic(f, i) for f in PLATES for i in range(len(plan.FILES[f][2]))) + ("letters", "all-FZ-1", "all-Korpus-mosta")
W = {"uk": dict(all1="FZ-1, столи 1–11", all2="Корпус моста, столи 1–5", all3="Друковане кріплення, столи 1–3", all4="Кейс, столи 1–5", p="Стіл", part="Деталь", mm="мм", g="г", tot="Разом", pl="Стіл", gr="Пластик, г", dir="Папка", pr="Принтер", n="Котушок за раз", lens="Об’єктив", bore="Отвір", th="зубів", zs="Столи"),
     "en": dict(all1="FZ-1, plates 1–11", all2="Bridge case, plates 1–5", all3="Printed fasteners, plates 1–3", all4="Storage case, plates 1–5", p="Plate", part="Part", mm="mm", g="g", tot="Total", pl="Plate", gr="Filament, g", dir="Folder", pr="Printer", n="Spools at a time", lens="Lens", bore="Bore", th="teeth", zs="Plates")}
L = {"uk": 0, "en": 1}
def part(k, lang): n, u, e = NM[k]; t = (u, e)[L[lang]]; return "%s (%s)" % (t, n) if n else t
def hm(x): return "%d:%02d" % divmod(int(x), 60)
def dec(x, lang): t = "%.1f" % x; return t.replace(".", ",") if lang == "uk" else t
def rd(lang):
    w, i, o = W[lang], L[lang], []
    for l in base(lang).split("\n"):
        q = re.match(r"%plates (\S+)(?: (\d))?$", l)
        if q:
            f, per = q.group(1), int(q.group(2) or 2); pl = plan.FILES[f][2]; ww = (176 - 5 * (per - 1)) // per
            for a in range(0, len(pl), per): o += [" ".join("![%s %d. %s](%s =%d)" % (w["p"], b + 1, pl[b][i], pic(f, b), ww if per > 1 else 96) for b in range(a, min(a + per, len(pl)))), ""]
        elif l == "%rings":
            q = lambda k: "Ø%s, %s %s" % (re.search(r"id([\d.]+)-z(\d+)", plan.P[k][3]).group(1).replace(".", "," if lang == "uk" else "."), re.search(r"-z(\d+)", plan.P[k][3]).group(1), w["th"])
            z, f = (plan.names()[k] for k in ("nz", "nf")); o += ["| %s | %s | %s | %s (%s) | %s (%s) |" % (w["pl"], w["lens"], w["bore"], *(x for v in (z, f) for x in (v[1 + i].split(",")[0], v[0]))), "|---|---|---|---|---|"]
            for n, pl in enumerate(plan.RINGS): m_ = re.search(r"(?:кільця|rings for) (.+), (?:отвір|bore) (.+)$", pl[i]); o.append("| %d | %s | %s | %s | %s |" % (n + 1, m_.group(1), m_.group(2), q(pl[2][0][0]), q(pl[2][1][0])))
        elif l == "%times":
            ks = [k for k in ("A1-mini", "A1", "P1S", "P2S", "X1C", "X2D")]; o += ["| %s | %s | %s |" % (w["pl"], w["gr"], " | ".join(presets.PRINTERS[k][0].replace("X1 Carbon", "X1C") for k in ks)), "|" + "---|" * (2 + len(ks))]
            for f in PLATES:
                o.append("| §%s |%s" % ("`%s`" % f, " |" * (1 + len(ks))))
                for n, pl in enumerate(plan.FILES[f][2]): t = T[f][str(n + 1)]; o.append("| %d. %s | %s | %s |" % (n + 1, pl[i], dec(max(t[k][1] for k in ks), lang), " | ".join(hm(t[k][0]) for k in ks)))
        elif l == "%plastics":
            ks = [t for t in plan.PLASTIC if "X1C" + plan.tail(t) in T[PLATES[0]]["1"]]; o += ["| | %s |" % " | ".join(ks), "|" + "---|" * (1 + len(ks))]
            for f, ps, t in (("FZ-1_usi-detali", range(1, 12), w["all1"]), ("Korpus-mosta_usi-detali", range(1, 6), w["all2"]), ("FZ-1-i-mist_kriplennia", range(1, 4), w["all3"]), ("Keis_usi-detali", range(1, 6), w["all4"])):
                q = [[T[f][str(n)].get("X1C" + plan.tail(k)) for n in ps] for k in ks]; o.append("| %s | %s |" % (t, " | ".join("%s, %d %s" % (hm(sum(v[0] for v in a)), round(sum(v[1] for v in a)), w["g"]) if all(a) else "—" for a in q)))
        elif l == "%printers":
            o.append(" · ".join("`%s`" % k if v[0] == k else "`%s` (%s)" % (k, v[0]) for k in plan.FAMILY for v in [presets.PRINTERS[k]]))
        elif l.startswith("%"): raise SystemExit("невідомий рядок: " + l)
        else: o.append(re.sub(r"\{([\w-]{2,})\}", lambda x: part(x.group(1), lang) if x.group(1) in NM else sys.exit("немає деталі " + x.group(1)), l))
    return "\n".join(o)
base = m.rd
def path(name, lang):
    f = os.path.join(H, "pics", "" if name == "letters" else lang, name + ".jpg")
    if not os.path.exists(f): raise SystemExit("немає картинки " + f)
    return f
m.rd, m.path = rd, path
if __name__ == "__main__": m.main()
