#!/usr/bin/env python3
"""Інструкція до програми BMPCC Control українською та англійською: md/app.*.md → PDF (A4) або .md із картинками для репозиторію.
   python3 mdpdf.py <куди PDF>                 (…/uk, …/en)
   python3 mdpdf.py --md <папка>               (app.uk.md, app.en.md, pics/uk, pics/en)
   Тексти розділів — із довідки самої програми (Help.kt), щоб не розходилися: «%help тема», «%signs» — словничок позначень.
   Картинки: pics/<мова>/ — знімки програми (shots/make.py), wiring — креслення моста (../bridge/pics).
   Верстка — ../bridge/mdpdf.py."""
import importlib.util, os, re, sys
H = os.path.dirname(os.path.abspath(__file__)); os.environ.setdefault("FZ_WORK", "/tmp/bmpcc-app-instruktsiya")
sp = importlib.util.spec_from_file_location("mdpdf_bridge", os.path.join(H, "..", "bridge", "mdpdf.py")); m = importlib.util.module_from_spec(sp); sp.loader.exec_module(m)
HELP = os.path.join(H, "..", "..", "clients", "app", "shared", "src", "ua", "bmpcc", "control", "ui", "Help.kt")
m.STEM, m.MD, m.PLAIN = "app", os.path.join(H, "md"), ("wiring",)
m.NAME = {"uk": "7. BMPCC Control — інструкція", "en": "7. BMPCC Control — user guide"}
m.T["uk"].update(iss="випуск 1 від ", date="26.12.2026"); m.T["en"].update(iss="issue 1 of ", date="26 Dec 2026")          # свій номер випуску: у ../bridge він інший
m.REF = {"uk": {"B": "«Міст BMPCC — інструкція» (інструкція 6)"}, "en": {"B": "“BMPCC bridge — user guide” (instruction 6)"}}
SIGN = {"uk": ("Напис", "Що означає"), "en": ("Sign", "What it means")}
# ---- довідка програми: T("uk"[, "en"[, "ru"]]) → {"uk": …, "en": …}
def lits(s): return [x.replace("\\n", "\n").replace('\\"', '"').replace("\\$", "$").replace("\\\\", "\\") for x in re.findall(r'"((?:[^"\\]|\\.)*)"', s)]
def T(s): q = lits(s); return {"uk": q[0], "en": q[1] if len(q) > 1 else q[0]}
def close(s, i):
    d, q = 0, False
    while True:
        c = s[i]
        if q:
            if c == "\\": i += 1
            elif c == '"': q = False
        elif c == '"': q = True
        elif c == "(": d += 1
        elif c == ")":
            d -= 1
            if not d: return i
        i += 1
def parse():
    s = open(HELP, encoding="utf-8").read(); b = s.index("private val HELP"); k = s.index("private val SIGNS"); signs, topics = [], {}
    while True:
        x = re.compile(r"\bT\(").search(s, k, b)
        if not x: break
        e = close(s, x.end() - 1); y = re.compile(r"\s*to\s+T\(").match(s, e + 1); f = close(s, y.end() - 1); signs.append((T(s[x.end():e]), T(s[y.end():f]))); k = f + 1
    end = close(s, s.index("(", b)); k = b
    while True:
        x = re.compile(r'\bTopic\(\s*"(\w+)"\s*,\s*"\w+"\s*,\s*T\(').search(s, k, end)
        if not x: break
        e = close(s, x.end() - 1); y = re.compile(r"\s*,\s*T\(").match(s, e + 1)
        if y: f = close(s, y.end() - 1); topics[x.group(1)] = T(s[y.end():f]); k = f + 1
        else: k = e + 1
    return topics, signs
def plain(t): return t.replace("\u2011", "-").replace("＋", "+").replace("⟳", "↻")
def md(t):
    """текст довідки → md: «1. …» і «• …» — списки, решта — абзаци"""
    o, was = [], ""
    for l in plain(t).split("\n"):
        kind = "n" if re.match(r"\d+\. ", l) else "b" if l.startswith("• ") else "p" if l.strip() else ""
        if kind and o and not (kind == was and kind in "nb"): o.append("")
        if kind: o.append("- " + l[2:] if kind == "b" else l)
        was = kind or was
    return re.sub(r"\n{3,}", "\n\n", "\n".join(o)).split("\n")
base = m.rd
def rd(lang):
    topics, signs = parse(); o = []; used = set()
    for l in base(lang).split("\n"):
        x = re.match(r"%help (\w+)$", l)
        if x: used.add(x.group(1)); o += md(topics[x.group(1)][lang])
        elif l == "%signs": o += ["| %s | %s |" % SIGN[lang], "|---|---|"] + ["| %s | %s |" % (plain(a[lang]), plain(b[lang])) for a, b in signs]
        elif l.startswith("%"): raise SystemExit("невідомий рядок: " + l)
        else: o.append(l)
    if set(topics) - used: raise SystemExit("теми довідки не взято: " + ", ".join(sorted(set(topics) - used)))
    return "\n".join(o)
def path(name, lang):
    f = [os.path.join(H, "pics", lang, name + ".png"), os.path.join(H, "..", "bridge", "pics-en" if lang == "en" else "pics", name + ".png"), os.path.join(H, "..", "bridge", "pics", name + ".png")]
    for x in f:
        if os.path.exists(x): return os.path.abspath(x)
    raise SystemExit("немає картинки " + name)
m.rd, m.path = rd, path
if __name__ == "__main__": m.main()
