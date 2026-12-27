#!/usr/bin/env python3
"""Інструкція «Друк на Bambu Lab» українською та англійською: md/bambu.*.md → PDF (A4) або .md із картинками для репозиторію.
   python3 mdpdf.py <куди PDF>                 (…/uk, …/en)
   python3 mdpdf.py --md <папка>               (bambu.uk.md, bambu.en.md, pics/uk, pics/en)
   Номери, назви, столи — з tools/bambu/plan.py, час і грами — з tools/bambu/times.json (times.py), картинки столів — pics/ (label.py).
   У тексті: {ключ деталі} — «назва (номер)»; «%plates файл» — картинки столів файлу; «%rings» — таблиця кілець під інші діаметри; «%times» — таблиця часу; «%plastics» — час і грами X1C у різних пластиках; «%swap» — таблиця пауз; «%printers» — список принтерів.
   Оглядові картинки «all-…» (усі столи файлу разом) — overview.py.
   Верстка — ../bridge/mdpdf.py."""
import importlib.util, json, os, re, sys
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); os.environ.setdefault("FZ_WORK", "/tmp/bmpcc-bambu-instruktsiya"); sys.path.insert(0, os.path.join(H, "..", "..", "tools", "bambu"))
import plan, presets
sp = importlib.util.spec_from_file_location("mdpdf_bridge", os.path.join(H, "..", "bridge", "mdpdf.py")); m = importlib.util.module_from_spec(sp); sp.loader.exec_module(m)
m.STEM, m.MD = "bambu", os.path.join(H, "md"); T = json.load(open(os.path.join(H, "..", "..", "tools", "bambu", "times.json"), encoding="utf-8")); NM = plan.names()
m.NAME = {"uk": "9. Друк на Bambu Lab", "en": "9. Printing on Bambu Lab"}
m.REF = {"uk": {"P": "«FZ-1 — друк деталей» (інструкція 3)", "K": "«FZ-1 — список деталей комплекту» (інструкція 2)", "A": "«FZ-1 — складальні рисунки» (інструкція 1)", "B": "«Міст BMPCC — інструкція» (інструкція 6)"}, "en": {"P": "“FZ-1 — printing the parts” (instruction 3)", "K": "“FZ-1 — kit parts list” (instruction 2)", "A": "“FZ-1 — assembly drawings” (instruction 1)", "B": "“BMPCC bridge — user guide” (instruction 6)"}}
m.T["uk"].update(iss="випуск 2 від ", date="27.12.2026"); m.T["en"].update(iss="issue 2 of ", date="27 Dec 2026")
m.CSS += "tr.grp{break-after:avoid}\n"                         # назва файлу в таблиці часу не лишається сама внизу сторінки
PLATES = [k for k in plan.FILES if k not in plan.PAUSE]
m.PLAIN = tuple("%s-%d" % (f, i + 1) for f in PLATES for i in range(len(plan.FILES[f][2]))) + ("face-lid", "face-covers", "face-b1", "all-FZ-1", "all-Korpus-mosta")
W = {"uk": dict(all1="FZ-1, столи 1–11", all2="Корпус моста, столи 1–4", p="Стіл", part="Деталь", st="Почати кольором", at="На паузі поставити", mm="мм", g="г", tot="Разом", pl="Стіл", gr="Графіт, г", or_="Помаранч., г", hint="час — години:хвилини", dir="Папка", pr="Принтер", n="Котушок за раз", lens="Об’єктив", bore="Отвір", th="зубів", zs="Столи"),
     "en": dict(all1="FZ-1, plates 1–11", all2="Bridge case, plates 1–4", p="Plate", part="Part", st="Start with", at="Load at the pause", mm="mm", g="g", tot="Total", pl="Plate", gr="Graphite, g", or_="Orange, g", hint="time is hours:minutes", dir="Folder", pr="Printer", n="Spools at a time", lens="Lens", bore="Bore", th="teeth", zs="Plates")}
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
            for a in range(0, len(pl), per): o += [" ".join("![%s %d. %s](%s-%d =%d)" % (w["p"], b + 1, pl[b][i], f, b + 1, ww if per > 1 else 96) for b in range(a, min(a + per, len(pl)))), ""]
        elif l == "%swap":
            o += ["| %s | %s | %s |" % (w["part"], w["st"], w["at"]), "|---|---|---|"]
            for f in sorted(plan.PAUSE):
                for _, _, it, _ in plan.FILES[f][2]:
                    for k in (q[0] for q in it if isinstance(plan.P[q[0]][4], list)): c = plan.P[k][4]; o.append("| **%s** | %s | %s |" % (part(k, lang), plan.COLOUR[c[0][1]][1 + i], "; ".join("%s %s → %s" % (("%g" % c[a][0]).replace(".", "," if lang == "uk" else "."), w["mm"], plan.COLOUR[c[a + 1][1]][1 + i]) for a in range(len(c) - 1))))
        elif l == "%rings":
            q = lambda k: "Ø%s, %s %s" % (re.search(r"id([\d.]+)-z(\d+)", plan.P[k][3]).group(1).replace(".", "," if lang == "uk" else "."), re.search(r"-z(\d+)", plan.P[k][3]).group(1), w["th"])
            z, f = (plan.names()[k] for k in ("nz", "nf")); o += ["| %s | %s | %s | %s (%s) | %s (%s) |" % (w["pl"], w["lens"], w["bore"], *(x for v in (z, f) for x in (v[1 + i].split(",")[0], v[0]))), "|---|---|---|---|---|"]
            for n, pl in enumerate(plan.RINGS): m_ = re.search(r"(?:Кільця|Rings for) (.+), (?:отвір|bore) (.+)$", pl[i]); o.append("| %d | %s | %s | %s | %s |" % (n + 1, m_.group(1), m_.group(2), q(pl[2][0][0]), q(pl[2][1][0])))
        elif l == "%times":
            ks = [k for k in ("A1-mini", "A1", "P1S", "P2S", "X1C", "H2S", "H2D") if k in presets.PRINTERS]; o += ["| %s | %s | %s | %s |" % (w["pl"], w["gr"], w["or_"], " | ".join(presets.PRINTERS[k][0].replace("X1 Carbon", "X1C") for k in ks)), "|" + "---|" * (3 + len(ks))]
            for f in PLATES:
                o.append("| §%s |%s" % ("`%s`" % f, " |" * (2 + len(ks))))
                for n, pl in enumerate(plan.FILES[f][2]): t = T[f][str(n + 1)]; g = [max(t[k][c] for k in ks) for c in (1, 2)]; o.append("| %d. %s | %s | %s | %s |" % (n + 1, pl[i], dec(g[0], lang) if g[0] else "—", dec(g[1], lang) if g[1] else "—", " | ".join(hm(t[k][0]) for k in ks)))
        elif l == "%plastics":
            ks = [t for t in plan.PLASTIC if "X1C" + plan.tail(t) in T[PLATES[0]]["1"]]; o += ["| | %s |" % " | ".join(ks), "|" + "---|" * (1 + len(ks))]
            for f, ps, t in (("FZ-1_usi-detali_AMS", range(1, 12), w["all1"]), ("Korpus-mosta_usi-detali_AMS", range(1, 5), w["all2"])):
                q = [[T[f][str(n)]["X1C" + plan.tail(k)] for n in ps] for k in ks]; o.append("| %s | %s |" % (t, " | ".join("%s, %d %s" % (hm(sum(v[0] for v in a)), round(sum(v[1] + v[2] for v in a)), w["g"]) for a in q)))
        elif l == "%printers":
            o.append(" · ".join("`%s`" % k if v[0] == k else "`%s` (%s)" % (k, v[0]) for k, v in presets.PRINTERS.items()))
        elif l.startswith("%"): raise SystemExit("невідомий рядок: " + l)
        else: o.append(re.sub(r"\{([\w-]{2,})\}", lambda x: part(x.group(1), lang) if x.group(1) in NM else sys.exit("немає деталі " + x.group(1)), l))
    return "\n".join(o)
base = m.rd
def path(name, lang):
    f = os.path.join(H, "pics", "" if name.startswith("face-") else lang, name + ".jpg")
    if not os.path.exists(f): raise SystemExit("немає картинки " + f)
    return f
m.rd, m.path = rd, path
if __name__ == "__main__": m.main()
