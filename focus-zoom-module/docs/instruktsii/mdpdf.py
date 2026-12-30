#!/usr/bin/env python3
"""Інструкції 2–5 українською та англійською: тексти md/ → PDF (A4) або файли .md для папок проєкту.
   python3 mdpdf.py <куди PDF> [тільки ці ключі]    ключі: parts print device flash
   python3 mdpdf.py --md <папка focus-zoom-module>      (ЧИТАЙ.md / README.md та інші)
   Вміє: # ## ###, абзаци, списки (вкладені), таблиці, блок коду, ![підпис](картинка), жирне, `код`, адреси, \\*
   Номери й назви деталей, номери аркушів і таблиці друку та кріплення — тільки з книги (docs/sborka: parts.py і tablytsi-*.json):
   {#ключ} — номер деталі, {=ключ} — її назва, {@аркуш} або {@від:до} — номер аркуша, {@pages} — скільки їх, рядок {kit папка} або {kit *} — таблиця друку, {fast} — таблиця кріплення."""
import concurrent.futures as cf, html, json, os, re, subprocess, sys, time
H = os.path.dirname(os.path.abspath(__file__)); MD = os.path.join(H, "md"); W = os.environ.get("FZ_WORK", "/tmp/fz1-instruktsii"); os.makedirs(W, exist_ok=True)
SHOTS = os.environ.get("FZ_OUT", os.path.join(H, "..", "sborka", "snimki"))
SB = os.environ.get("FZ_SB", os.path.join(H, "..", "sborka")); sys.dont_write_bytecode = True; sys.path.insert(0, SB)
import parts as K
TAB = {l: json.load(open(os.path.join(SB, "tablytsi-%s.json" % l), encoding="utf-8")) for l in ("uk", "en")}
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
REF = {"uk": {"G": "інструкції 1 «Складальне креслення та документація»", "A": "«Складальне креслення та документація» (інструкція 1)", "S": "«Список деталей комплекту» (інструкція 2)", "P": "«Друк деталей» (інструкція 3)",
              "L": "«Навантаження і вибір боку» (інструкція 3, частина 2)", "R": "«Опис пристрою та прошивки» (інструкція 4)", "F": "«Заводська плата» (інструкція 8)", "B": "«Друк на Bambu Lab» (інструкція 9)", "J": "«Друковане кріплення» (інструкція 10)", "W": "«FZ-1 і міст — прошивання» (інструкція 5)", "E": "«Кейс для зберігання» (інструкція 11)"},
       "en": {"G": "instruction 1, “Assembly drawings and documentation”", "A": "“Assembly drawings and documentation” (instruction 1)", "S": "“Kit parts list” (instruction 2)", "P": "“Printing the parts” (instruction 3)",
              "L": "“Loads and print orientation” (instruction 3, part 2)", "R": "“Device and firmware description” (instruction 4)", "F": "“Factory board” (instruction 8)", "B": "“Printing on Bambu Lab” (instruction 9)", "J": "“Printed fasteners” (instruction 10)", "W": "“FZ-1 and the bridge — flashing” (instruction 5)", "E": "“Storage case” (instruction 11)"}}
REFM = {"uk": {"G": "PDF «Складальне креслення та документація»", "A": "«Складальне креслення та документація» (PDF)", "S": "`СПИСОК-ДЕТАЛЕЙ.md`", "P": "`ДРУК.md`", "L": "`НАВАНТАЖЕННЯ.md`", "R": "`ЧИТАЙ.md`", "F": "`pcb/ЧИТАЙ.md`", "B": "«Друк на Bambu Lab» (PDF)", "J": "«Друковане кріплення» (PDF)", "W": "`ПРОШИВАННЯ.md`", "E": "«Кейс для зберігання» (PDF)"},
        "en": {"G": "the PDF “Assembly drawings and documentation”", "A": "“Assembly drawings and documentation” (PDF)", "S": "`PARTS-LIST.md`", "P": "`PRINTING.md`", "L": "`LOADS.md`", "R": "`README.md`", "F": "`pcb/README.md`", "B": "“Printing on Bambu Lab” (PDF)", "J": "“Printed fasteners” (PDF)", "W": "`FLASHING.md`", "E": "“Storage case” (PDF)"}}
FILES = {"device": ("ЧИТАЙ.md", "README.md"), "parts": ("СПИСОК-ДЕТАЛЕЙ.md", "PARTS-LIST.md"), "print": ("ДРУК.md", "PRINTING.md"), "loads": ("НАВАНТАЖЕННЯ.md", "LOADS.md"), "flash": ("ПРОШИВАННЯ.md", "FLASHING.md")}
# ключ: (файли md, назва PDF укр, назва PDF англ, зміст?)
DOCS = {"parts": (["parts"], "2. FZ-1 — список деталей комплекту", "2. FZ-1 — kit parts list", False),
        "print": (["print", "loads"], "3. FZ-1 — друк деталей", "3. FZ-1 — printing the parts", True),
        "device": (["device"], "4. FZ-1 — опис пристрою та прошивки", "4. FZ-1 — device and firmware description", True),
        "flash": (["flash"], "5. FZ-1 і міст — прошивання", "5. FZ-1 and the bridge — flashing", False)}
T = {"uk": dict(toc="Зміст", part="Частина", iss="випуск 8 від ", date="29.12.2026", new="30.12.2026", of="з"), "en": dict(toc="Contents", part="Part", iss="issue 8 of ", date="29 Dec 2026", new="30 Dec 2026", of="of")}
CSS = """
@page{size:A4;margin:15mm 16mm 17mm 17mm;@bottom-left{content:"%(foot)s";font:8pt "PT Sans";color:#6b737b}@bottom-right{content:counter(page) " / " counter(pages);font:8pt "PT Sans";color:#6b737b}}
*{box-sizing:border-box}html{-webkit-print-color-adjust:exact}body{margin:0;font:10pt/1.42 "PT Sans",sans-serif;color:#22272b}body.print{line-height:1.37}
h1{font-size:20pt;line-height:1.15;margin:0 0 3mm;padding:1mm 0 1mm 4.5mm;border-left:1.6mm solid #ee7f00;break-after:avoid}h1.next{break-before:page}
h2{font-size:13pt;line-height:1.2;margin:7mm 0 2mm;break-after:avoid}h3{font-size:11pt;margin:4.5mm 0 1.4mm;break-after:avoid}
p{margin:0 0 2.2mm;orphans:3;widows:3}p.keep{break-after:avoid}td.n{white-space:nowrap}td code,code.s,th.n{white-space:nowrap}table.fit{break-inside:avoid}figure.side{float:right;margin:1mm 0 3mm 7mm}figure.side img{max-width:46mm;max-height:70mm}figure.side figcaption{max-width:52mm}p.lead{font-size:10.6pt;color:#4a5259;margin-bottom:3mm}ul,ol{margin:0 0 2.6mm;padding-left:5.6mm}li{margin:0 0 1.1mm;break-inside:avoid-page}li>ul,li>ol{margin:1mm 0 1mm}
ul>li::marker{color:#ee7f00}ol>li::marker{color:#c96b00;font-weight:700}
table{border-collapse:collapse;width:100%%;margin:1mm 0 3.6mm;font-size:8.9pt;line-height:1.3}thead{display:table-header-group}tr{break-inside:avoid}tr.grp{break-after:avoid}
th{text-align:left;vertical-align:bottom;font-weight:700;border-bottom:.45mm solid #22272b;padding:.9mm 2mm .9mm 0}td{vertical-align:top;border-bottom:.2mm solid #cfd4d8;padding:1mm 2mm 1mm 0}th:last-child,td:last-child{padding-right:0}
table.many{font-size:8.1pt}table.short{width:auto;min-width:62mm}table.short th,table.short td{padding-right:10mm}
code{font:.88em "PT Mono",monospace;background:#eef0f2;border-radius:.6mm;padding:.1mm .8mm;overflow-wrap:anywhere}pre{font:8.6pt/1.4 "PT Mono",monospace;background:#eef0f2;border-radius:1.2mm;padding:2.4mm 3mm;margin:0 0 3mm;white-space:pre-wrap;break-inside:avoid}
a{color:#a85a00;text-decoration:none;overflow-wrap:anywhere}figure{margin:2mm 0 4mm;text-align:center;break-inside:avoid}figure img{max-width:128mm;max-height:96mm}figcaption{color:#6b737b;font-size:8.8pt;margin-top:1mm}
.ni{background:#ee7f00;color:#fff;font:700 .76em/1 "PT Sans";padding:.23em .25em .11em;border-radius:.8em;position:relative;top:-.05em;margin:0 .06em;white-space:nowrap}.ni.n1{padding:.23em .48em .11em}td.c{white-space:nowrap}td.c .ni{font-size:.86em}
table.wide{font-size:7.5pt;line-height:1.25}table.wide th,table.wide td{padding-right:1.4mm}tr.grp td{font-weight:700;color:#c25e00;border-bottom:.25mm solid #ee7f00;padding-top:1.6mm}
li.l{break-inside:auto;orphans:3;widows:3}
.row{display:flex;gap:6mm;align-items:flex-start;justify-content:center;margin:2.4mm 0 4mm;break-inside:avoid}.row figure{margin:0;flex:1 1 0}.row img{max-width:100%%;max-height:none;border:.2mm solid #cfd4d8;border-radius:1mm}.flash figure img{max-height:50mm}.flash .row{max-width:150mm;margin-left:auto;margin-right:auto}.flash .row img{max-height:none}
.toc{clear:both;margin:2mm 0 5mm;padding:3mm 4mm;background:#f5f6f7;border-radius:1.2mm;break-inside:avoid}.toc b{display:block;margin-bottom:1.2mm}.toc div{columns:2;column-gap:9mm;font-size:9.4pt}.toc a{display:flex;color:#22272b;gap:2mm;break-inside:avoid;margin-bottom:.7mm}
.toc a i{flex:1;border-bottom:.2mm dotted #9aa1a7;transform:translateY(-1mm)}.toc a.p{font-weight:700}.warn{border-left:1mm solid #ee7f00;background:#fff5ea;padding:1.8mm 2.6mm;margin:0 0 3mm;border-radius:0 1.2mm 1.2mm 0;break-inside:avoid}
"""
NUMS = r"\{#\w+\}(?:, \{#\w+\})*"                                                # клітинка, у якій лише номери
HEAD = {"uk": ["№", "Назва", "Файл", "К-сть", "На стіл", "Колір", "Шар, мм", "Стінки", "Заповнення", "Шов"], "en": ["No.", "Name", "File", "Qty", "On the bed", "Colour", "Layer, mm", "Walls", "Infill", "Seam"]}
HEADF = {"uk": ["№", "Що", "К-сть", "Куди", "Ключ, мм"], "en": ["No.", "What", "Qty", "Where", "Key, mm"]}
def rows(head, R): return ["| " + " | ".join(x) + " |" for x in [head, ["---"] * len(head)] + R]
def rd(f, lang): return open(os.path.join(MD, "%s.%s.md" % (f, lang)), encoding="utf-8").read()
def expand(s, lang, name):
    """підставити таблиці, назви й номери аркушів; {#ключ} лишається — його малює inline() або text()"""
    t, i = TAB[lang], int(lang == "en"); num = lambda x: re.sub(r"(?<=\d),(?=\d)", ".", x) if i else x; out = []
    for l in s.split("\n"):
        m = re.match(r"\{(kit|fast)(?: (\S+))?\}$", l)
        if not m: out.append(l); continue
        if m.group(1) == "fast": out += rows(HEADF[lang], [["{#%s}" % r[0], num("**%s**" % r[1] + (", " + r[2] if r[2] else "")), r[3], num(r[4]), num(r[5])] for r in t["fast"]]); continue
        a, R, on = m.group(2), [], False
        for r in t["kit"]:
            if isinstance(r, str):
                on = a == "*" or "`%s`" % a in r
                if a == "*": R.append(["§" + re.sub(r",? (?:аркуш|sheet) \{@\w+\}", "", r)] + [""] * 9)
            elif on: R.append(["{#%s}" % r[0]] + [num(x) for x in r[1:]])
        if not R: raise SystemExit("немає таблиці " + l)
        out += rows(HEAD[lang], R) if a == "*" else rows(HEAD[lang][:9], [r[:9] for r in R])
    s = "\n".join(out); G = t["sheets"]
    s = re.sub(r"\{@pages\}", str(t["pages"]), s); s = re.sub(r"\{@(\w+)(?::(\w+))?\}", lambda m: str(G[m.group(1)]) + ("–%d" % G[m.group(2)] if m.group(2) else ""), s)
    s = re.sub(r"\{=(\w+)\}", lambda m: (K.I[m.group(1)].en if i else K.I[m.group(1)].uk) if m.group(1) in K.I else K.Q[m.group(1)][i], s)
    for l in s.split("\n"):                                                       # номер у тексті стоїть за своєю назвою?
        for c in l.strip().strip("|").split(" | ") if l.startswith("|") else [l]:
            for m in re.finditer(r"\{#(\w+)\}", c):
                b = re.sub(r"\{#\w+\}|[*`]", "", c[:m.start()]).lower()[-70:]
                if not re.fullmatch(NUMS, c.strip()) and not re.search(K.STEM[m.group(1)][i], b): raise SystemExit("%s.%s: номер %s не після своєї назви: …%s" % (name, lang, m.group(1), c[max(0, m.start() - 70):m.end()]))
    return s
def badge(m): n = K.num(m.group(1)); return '<span class="ni%s">%d</span>' % (" n1" if n < 10 else "", n)
def inline(s, ref):
    for k, v in ref.items(): s = s.replace("{%s}" % k, v)
    keep = []
    def hold(x): keep.append(x); return "\x00%d\x00" % (len(keep) - 1)
    s = re.sub(r"`([^`]+)`", lambda m: hold("<code%s>%s</code>" % (' class="s"' if len(m.group(1)) < 30 else "", html.escape(m.group(1), False))), s)
    s = s.replace("\\*", hold("*")); s = html.escape(s, False)
    s = re.sub(r"(?<=\d) (?=(?:%|°C|мм²?|mm²?|см|cm|В|V|А|A|мА|mA|кОм|kΩ|мкФ|µF|Вт|W|Н|N|Н·м|N·m|МПа|MPa|г|g|год|h|хв|min|с|s|шт\.|pcs|₴|UAH)(?![\w²]))", "\u00a0", s); s = re.sub(r"(?<=[≈~±×Ø]) (?=\d)", "\u00a0", s)
    s = re.sub(r"(?<=\S) (?=[—→=] )|(?<==) (?=[±≈\d])", "\u00a0", s); s = re.sub(r"(?<=\S) (?=\{#)", "\u00a0", s); s = re.sub(r"(\{#\w+\}) (?=[—→] )", "\\1\u00a0", s); s = re.sub(r"\{#(\w+)\}", lambda m: hold(badge(m)), s)
    s = re.sub(r"(?<=[\dØ″])[ \u00a0]×[ \u00a0](?=[\dØ~])", "\u00a0×\u00a0", s); s = re.sub(r"(?<=\d)–(?=[\d+−])", "\u2060–\u2060", s); s = re.sub(r"(?<=[A-Z\d″])-(?=[A-Z\d])|(?<=\b[VLTГТ])-(?=\w)|(?<=\bWi)-(?=Fi)", "\u2060-\u2060", s)
    s = re.sub(r"\b((?:[Bb]racket|[Кк]ронштейн(?:и|а|у|ом|ів)?|[Аа]ркуш[а-яії]*|[Ss]heets?|інструкці[яїю]|частина|instruction|part|розділ[іу]?|section|DIN|ISO)) (?=[RL\d]\b|\d)", "\\1\u00a0", s)
    s = re.sub(r"https?://[^\s<>()]+[^\s<>().,;:]", lambda m: hold('<a href="%s">%s</a>' % (html.escape(html.unescape(m.group(0))), re.sub(r"^https?://(www\.)?", "", m.group(0)))), s)
    s = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", s)
    if "**" in s or "{" in s: raise SystemExit("не розібрано: " + s[:160])
    while "\x00" in s: s = re.sub("\x00(\\d+)\x00", lambda m: keep[int(m.group(1))], s)
    return s
def picture(name, lang):
    f = next((x for d in (SHOTS + "-en" if lang == "en" else SHOTS, os.path.join(H, "pics-" + lang), SHOTS) for x in (os.path.join(d, name + ".png"), os.path.join(d, name + ".jpg")) if os.path.exists(x)), None)
    if not f: raise SystemExit("немає картинки " + name)
    o = os.path.join(W, "%s-%s.jpg" % (name, lang))
    if not os.path.exists(o) or os.path.getmtime(o) < os.path.getmtime(f): subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "88", "-Z", "1500", f, "--out", o], check=True, stdout=subprocess.DEVNULL)
    return "file://" + o
def blocks(lines, lang, ref, heads, first):
    out, i, n = [], 0, len(lines); lead = first
    def items(i, ind):
        num = bool(re.match(r"\s*\d+\. ", lines[i])); o = ["<ol>" if num else "<ul>"]
        while i < n:
            m = re.match(r"(\s*)(- |\d+\. )(.*)", lines[i])
            if not m or len(m.group(1)) < ind: break
            if len(m.group(1)) > ind: s, i = items(i, len(m.group(1))); o[-1] = o[-1][:-5] + s + "</li>"; continue
            if bool(re.match(r"\d", m.group(2))) != num: break
            o.append("<li%s>%s</li>" % (' class="l"' if len(m.group(3)) > 430 else "", inline(m.group(3), ref))); i += 1
        return "".join(o) + ("</ol>" if num else "</ul>"), i
    while i < n:
        s = lines[i].rstrip()
        if not s: i += 1; continue
        if s.startswith("```"):
            j = i + 1
            while not lines[j].startswith("```"): j += 1
            out.append("<pre>%s</pre>" % html.escape("\n".join(lines[i + 1:j]), False)); i = j + 1; continue
        m = re.match(r"(#{1,3}) (.*)", s)
        if m:
            k = len(m.group(1)); a = "h%d" % (len(heads) + 1); t = inline(m.group(2), ref)
            if k < 3: heads.append((k, a, t))
            out.append('<h%d id="%s"%s>%s</h%d>' % (k, a, ' class="next"' if k == 1 and not first else "", t, k)); i += 1; continue
        if re.match(r"(!\[.*?\]\([\w-]+\)\s*){2,}$", s):
            f = re.findall(r"!\[(.*?)\]\(([\w-]+)\)", s); out.append('<div class="row">%s</div>' % "".join('<figure><img src="%s"><figcaption>%s</figcaption></figure>' % (picture(n, lang), inline(c, ref)) for c, n in f)); i += 1; continue
        m = re.match(r"!\[(.*?)\]\((.+?)\)$", s)
        if m: out.append('<figure><img src="%s"><figcaption>%s</figcaption></figure>' % (picture(m.group(2), lang), inline(m.group(1), ref))); i += 1; continue
        if s.startswith("|"):
            r = []
            while i < n and lines[i].startswith("|"): r.append([c.strip() for c in lines[i].strip().strip("|").split("|")]); i += 1
            if not all(re.fullmatch(r":?-+:?", c) for c in r[1]): raise SystemExit("таблиця без риски: " + s[:80])
            w = len(r[0]); bad = [x for x in r if len(x) != w]
            if bad: raise SystemExit("різна к-сть клітинок: " + " | ".join(bad[0])[:120])
            c = "wide" if w > 9 else "many" if w > 6 else "short" if w == 2 and max(len(x[0]) + len(x[1]) for x in r) < 44 else ""
            out.append('<table class="%s%s"><thead><tr>%s</tr></thead><tbody>%s</tbody></table>' % (c, " fit" if len(r) < 9 or c == "short" else "", "".join("<th%s>%s</th>" % (' class="n"' if len(x) < 12 else "", inline(x, ref)) for x in r[0]), "".join('<tr class="grp"><td colspan="%d">%s</td></tr>' % (w, inline(y[0][1:], ref)) if y[0].startswith("§") else "<tr>%s</tr>" % "".join("<td%s>%s</td>" % (' class="c"' if re.fullmatch(NUMS, x) else ' class="n"' if len(x) < 15 else "", inline(x, ref)) for x in y) for y in r[2:]))); continue
        if re.match(r"\s*(- |\d+\. )", s): t, i = items(i, len(s) - len(s.lstrip())); out.append(t); continue
        t = inline(s, ref); j = i + 1
        while j < n and not lines[j].strip(): j += 1
        nxt = j < n and len(s) < 150 and re.match(r"\s*(- |\d+\. |\||```)", lines[j])
        out.append('<p class="%s">%s</p>' % ("warn" if s.startswith("⚠") else "lead" if lead and len(out) == 1 else "keep" if nxt else "", t)); i += 1
    return out
def text(key, lang, ref, png="cad/png/"):
    s = expand(rd(key, lang), lang, key)
    n = lambda m: ", ".join(str(K.num(k)) for k in re.findall(r"#(\w+)", m.group(0)))
    s = re.sub(r"\| %s (?=\|)" % NUMS, lambda m: "| %s " % n(m), s); s = re.sub(r"\{#\w+\}(?:,? (?:і |та |and )?\{#\w+\})*", lambda m: "(%s)" % n(m), s); s = re.sub(r"(?m)^\| §(.*?) \|\s+\|", lambda m: "| | **%s** |" % m.group(1).replace("**", ""), s)
    for k, v in ref[lang].items(): s = s.replace("{%s}" % k, v)
    s = re.sub(r"(!\[.*?\]\()([\w-]+)\)", lambda m: m.group(1) + ("docs/instruktsii/pics-%s/" % lang if m.group(2).startswith("wiz-") else png) + m.group(2) + ".png)", s)
    if re.search(r"\{[A-Z]\}", s): raise SystemExit("лишилася позначка у " + key)
    return s
def chrome(htm, out, tag):
    for k in range(3):
        if os.path.exists(out): os.remove(out)
        subprocess.run(["nice", "-n", "15", CHROME, "--headless=new", "--disable-gpu", "--no-first-run", "--user-data-dir=%s/chrome-%s-%d" % (W, tag, k), "--no-pdf-header-footer", "--virtual-time-budget=8000", "--print-to-pdf=" + out, "file://" + htm], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=90)
        if os.path.exists(out) and b"%%EOF" in open(out, "rb").read()[-64:]: return
        time.sleep(1)
    raise SystemExit("Chrome не записав " + out)
def info(p): return json.loads(subprocess.run([os.path.join(W, "pdfinfo"), p], check=True, capture_output=True, text=True).stdout)
def make(key, lang, dst):
    files, uk, en, toc = DOCS[key]; name = uk if lang == "uk" else en; ref, t, heads, body = REF[lang], T[lang], [], []
    for k, f in enumerate(files): body += blocks(expand(rd(f, lang), lang, f).split("\n"), lang, ref, heads, k == 0)
    tag = "%s-%s" % (key, lang); htm = os.path.join(W, tag + ".html"); tmp = os.path.join(W, tag + ".pdf")
    css = CSS % dict(foot=re.sub(r"^\d\. ", "", name).replace('"', "'") + " · " + (t["iss"].replace("8", "8.2") + t["new"] if key in ("device", "flash") else t["iss"] + t["date"]))
    def write(pg):
        b = list(body)
        if key == "device":
            i = next(i for i, x in enumerate(b) if x.startswith("<figure")); f = b.pop(i).replace("<figure", '<figure class="side"', 1); b.insert(2, f)
        if toc:
            rows = "".join('<a href="#%s"%s><span>%s</span><i></i><span>%s</span></a>' % (a, ' class="p"' if k == 1 else "", re.sub(r"</?(b|code)\b[^>]*>", "", re.sub(r" \([^()]*<code[^>]*>[^()]*(\[\])?</code>[^()]*\)$", "", x)), pg.get(a, "0")) for k, a, x in heads[1:])
            at = next(i for i, x in enumerate(b) if x.startswith("<h2")); b.insert(at, '<div class="toc"><b>%s</b><div>%s</div></div>' % (t["toc"], rows))
        for g in ("code", "b", "a", "span"):
            if len(re.findall(r"<%s[ >]" % g, "".join(b))) != "".join(b).count("</%s>" % g): raise SystemExit("%s: незакритий тег <%s>" % (tag, g))
        open(htm, "w", encoding="utf-8").write('<!doctype html><html lang="%s"><meta charset="utf-8"><title>%s</title><style>%s</style><body class="%s">%s</body></html>' % (lang, html.escape(re.sub(r"^\d\. ", "", name)), css, key, "\n".join(b)))
    write({}); chrome(htm, tmp, tag); pages = {}
    if toc:
        flat = lambda x: re.sub(r"\s+", "", html.unescape(re.sub(r"<[^>]+>", "", x)))
        for _ in range(3):
            o = info(tmp); d = [p for p in o["links"]]
            if len(d) != len(heads) - 1 or d != sorted(d): raise SystemExit("%s: посилань у змісті %d, заголовків %d: %s" % (tag, len(d), len(heads) - 1, d))
            new = {a: p for (k, a, x), p in zip(heads[1:], d)}
            lost = [x for (k, a, x) in heads[1:] if flat(x) not in re.sub(r"\s+", "", o["text"][new[a] - 1])]
            if lost: raise SystemExit("%s: заголовка немає на своїй сторінці: %s" % (tag, lost))
            if new == pages: break
            pages = new; write(pages); chrome(htm, tmp, tag)
        else: raise SystemExit(tag + ": номери сторінок не зійшлися")
    n = info(tmp)["pages"]
    d = os.path.join(dst, lang, name + ".pdf"); os.makedirs(os.path.dirname(d), exist_ok=True); os.replace(tmp, d); return "%-9s %s  %2d стор.  %5.2f МБ  %s" % (key, lang, n, os.path.getsize(d) / 1e6, os.path.basename(d))
if __name__ == "__main__":
    if sys.argv[1] == "--md":
        for key, names in FILES.items():
            d = sys.argv[2]
            for lang, n in zip(("uk", "en"), names): open(os.path.join(d, n), "w", encoding="utf-8").write(text(key, lang, REFM)); print(os.path.join(d, n))
        sys.exit()
    dst = os.path.abspath(sys.argv[1]); keys = sys.argv[2:] or list(DOCS); src = os.path.join(W, "pdfinfo.m"); tool = os.path.join(W, "pdfinfo")
    if not os.path.exists(tool):
        open(src, "w").write("""// pdfinfo файл.pdf → {"pages": сторінок, "links": [куди ведуть внутрішні посилання], "text": [текст сторінок]}
#import <Foundation/Foundation.h>
#import <Quartz/Quartz.h>
int main(int c,const char**v){@autoreleasepool{ PDFDocument* d=[[PDFDocument alloc]initWithURL:[NSURL fileURLWithPath:@(v[1])]]; if(!d) return 1; NSMutableArray *a=[NSMutableArray array],*t=[NSMutableArray array];
 for(NSUInteger i=0;i<d.pageCount;i++){ PDFPage* p=[d pageAtIndex:i]; [t addObject:p.string?:@""]; for(PDFAnnotation* n in p.annotations){ PDFDestination* q=n.destination?:([n.action isKindOfClass:PDFActionGoTo.class]?((PDFActionGoTo*)n.action).destination:nil); if(q.page) [a addObject:@([d indexForPage:q.page]+1)]; } }
 NSData* j=[NSJSONSerialization dataWithJSONObject:@{@"pages":@(d.pageCount),@"links":a,@"text":t} options:0 error:nil]; fwrite(j.bytes,1,j.length,stdout); } return 0;}""")
        subprocess.run(["clang", "-fobjc-arc", "-O1", "-framework", "Foundation", "-framework", "Quartz", src, "-o", tool], check=True)
    with cf.ThreadPoolExecutor(4) as ex:
        for r in ex.map(lambda a: make(*a), [(k, l, dst) for k in keys for l in ("uk", "en")]): print(r)
