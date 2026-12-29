#!/usr/bin/env python3
"""Інструкція моста BMPCC українською та англійською: md/bridge.*.md → PDF (A4) або .md із картинками для репозиторію.
   python3 mdpdf.py <куди PDF>                 (…/uk, …/en)
   python3 mdpdf.py --md <папка>               (bridge.uk.md, bridge.en.md, pics/uk, pics/en)
   Картинки: shots/ — екран моста (tools/screens/make.sh), web/ — вебсторінка (tools/screens/webshots.py), pics/ і pics-en/ — креслення (draw/draw.py); інші теки — SHOTS, WEB.
   Для PDF потрібні macOS, Google Chrome і шрифти PT Sans / PT Mono (є в macOS); --md працює всюди.
   Вміє: # ## ###, абзаци, списки (вкладені), таблиці, блок коду, кілька ![підпис](картинка =ширина в мм) в одному рядку, жирне, `код`, адреси, \\*"""
import concurrent.futures as cf, html, importlib.util, json, os, re, shutil, subprocess, sys, time
H = os.path.dirname(os.path.abspath(__file__)); MD = os.path.join(H, "md"); W = os.environ.get("FZ_WORK", "/tmp/bmpcc-bridge-instruktsiya"); os.makedirs(W, exist_ok=True)
SHOTS, WEB = os.environ.get("SHOTS", os.path.join(H, "shots")), os.environ.get("WEB", os.path.join(H, "web")); PLAIN = ("chain", "wiring")
STEM = "bridge"                                                          # інструкція до програми (../app/mdpdf.py) бере цей файл і підставляє своє
CHROME = os.environ.get("CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
NAME = {"uk": "6. Міст BMPCC — інструкція", "en": "6. BMPCC bridge — user guide"}
REF = {"uk": {"F": "«FZ-1 і міст — прошивання» (інструкція 5)", "L": "«Друк на Bambu Lab» (інструкція 9)"}, "en": {"F": "“FZ-1 and the bridge — flashing” (instruction 5)", "L": "“Printing on Bambu Lab” (instruction 9)"}}
T = {"uk": dict(toc="Зміст", iss="випуск 8.1 від ", date="29.12.2026"), "en": dict(toc="Contents", iss="issue 8.1 of ", date="29 Dec 2026")}
CASE = os.path.join(H, "..", "..", "bridge-case")                        # корпус моста: знімки «case/…», номери й назви деталей {B1}, таблиці «%bcase print», «%bcase buy» — усе з bridge-case/parts.py
CSS = """
@page{size:A4;margin:15mm 16mm 17mm 17mm;@bottom-left{content:"%(foot)s";font:8pt "PT Sans";color:#6b737b}@bottom-right{content:counter(page) " / " counter(pages);font:8pt "PT Sans";color:#6b737b}}
*{box-sizing:border-box}html{-webkit-print-color-adjust:exact}body{margin:0;font:10pt/1.42 "PT Sans",sans-serif;color:#22272b}
h1{font-size:20pt;line-height:1.15;margin:0 0 3mm;padding:1mm 0 1mm 4.5mm;border-left:1.6mm solid #ee7f00;break-after:avoid}h1.next{break-before:page}
h2{font-size:13pt;line-height:1.2;margin:7mm 0 2mm;break-after:avoid}h3{font-size:11pt;margin:4.5mm 0 1.4mm;break-after:avoid}
p{margin:0 0 2.2mm;orphans:3;widows:3}p.keep{break-after:avoid}td.n{white-space:nowrap}td code,code.s,th.n{white-space:nowrap}table.fit{break-inside:avoid}p.lead{font-size:10.6pt;color:#4a5259;margin-bottom:3mm}ul,ol{margin:0 0 2.6mm;padding-left:5.6mm}li{margin:0 0 1.1mm;break-inside:avoid-page}li>ul,li>ol{margin:1mm 0 1mm}
ul>li::marker{color:#ee7f00}ol>li::marker{color:#c96b00;font-weight:700}
table{border-collapse:collapse;width:100%%;margin:1mm 0 3.6mm;font-size:8.9pt;line-height:1.3}thead{display:table-header-group}tr{break-inside:avoid}tr.grp{break-after:avoid}
th{text-align:left;vertical-align:bottom;font-weight:700;border-bottom:.45mm solid #22272b;padding:.9mm 2mm .9mm 0}td{vertical-align:top;border-bottom:.2mm solid #cfd4d8;padding:1mm 2mm 1mm 0}th:last-child,td:last-child{padding-right:0}
table.many{font-size:8.1pt}table.short{width:auto;min-width:62mm}table.short th,table.short td{padding-right:10mm}
code{font:.88em "PT Mono",monospace;background:#eef0f2;border-radius:.6mm;padding:.1mm .8mm;overflow-wrap:anywhere}pre{font:8.6pt/1.4 "PT Mono",monospace;background:#eef0f2;border-radius:1.2mm;padding:2.4mm 3mm;margin:0 0 3mm;white-space:pre-wrap;break-inside:avoid}
a{color:#a85a00;text-decoration:none;overflow-wrap:anywhere}figure{margin:2mm 0 4mm;text-align:center;break-inside:avoid}figure img{max-width:128mm;max-height:96mm}figcaption{color:#6b737b;font-size:8.8pt;margin-top:1mm}
.ni{background:#ee7f00;color:#fff;font:700 .76em/1 "PT Sans";padding:.23em .25em .11em;border-radius:.8em;position:relative;top:-.05em;margin:0 .06em;white-space:nowrap}.ni.n1{padding:.23em .48em .11em}td.c{white-space:nowrap}td.c .ni{font-size:.86em}
table.wide{font-size:7.5pt;line-height:1.25}table.wide th,table.wide td{padding-right:1.4mm}tr.grp td{font-weight:700;color:#c25e00;border-bottom:.25mm solid #ee7f00;padding-top:1.6mm}
li.l{break-inside:auto;orphans:3;widows:3}
.toc{clear:both;margin:2mm 0 5mm;padding:3mm 4mm;background:#f5f6f7;border-radius:1.2mm;break-inside:avoid}.toc b{display:block;margin-bottom:1.2mm}.toc div{columns:2;column-gap:9mm;font-size:9.4pt}.toc a{display:flex;color:#22272b;gap:2mm;break-inside:avoid;margin-bottom:.7mm}
.toc a i{flex:1;border-bottom:.2mm dotted #9aa1a7;transform:translateY(-1mm)}.toc a.p{font-weight:700}.warn{border-left:1mm solid #ee7f00;background:#fff5ea;padding:1.8mm 2.6mm;margin:0 0 3mm;border-radius:0 1.2mm 1.2mm 0;break-inside:avoid}
.row{display:flex;gap:5mm;align-items:flex-end;justify-content:center;margin:2.4mm 0 4mm;break-inside:avoid}.row figure{margin:0;flex:0 1 auto}.row img{width:100%%;max-width:none;max-height:none;display:block}.row figcaption{line-height:1.25}img.scr{border:.3mm solid #2b3036;border-radius:1.4mm}img.pg{border:.2mm solid #cfd4d8;border-radius:1mm}
"""
def inline(s, ref):
    for k, v in ref.items(): s = s.replace("{%s}" % k, v)
    keep = []
    def hold(x): keep.append(x); return "\x00%d\x00" % (len(keep) - 1)
    s = re.sub(r"`([^`]+)`", lambda m: hold("<code%s>%s</code>" % (' class="s"' if len(m.group(1)) < 30 else "", html.escape(m.group(1), False))), s)
    s = s.replace("\\*", hold("*")); s = html.escape(s, False)
    s = re.sub(r"(?<=\d) (?=(?:%|°C|мм²?|mm²?|см|cm|В|V|А|A|мА|mA|кОм|kΩ|мкФ|µF|Вт|W|Н|N|Н·м|N·m|МПа|MPa|г|g|год|h|хв|min|с|s|шт\.|pcs|₴|UAH)(?![\w²]))", "\u00a0", s); s = re.sub(r"(?<=[≈~±×Ø]) (?=\d)", "\u00a0", s)
    s = re.sub(r"(?<=\S) (?=[—→=] )|(?<==) (?=[±≈\d])", "\u00a0", s)
    s = re.sub(r"(?<=[\dØ″])[ \u00a0]×[ \u00a0](?=[\dØ~])", "\u00a0×\u00a0", s); s = re.sub(r"(?<=\d)–(?=[\d+−])", "\u2060–\u2060", s); s = re.sub(r"(?<=[A-Z\d″])-(?=[A-Z\d])|(?<=\b[VLTГТ])-(?=\w)|(?<=\bWi)-(?=Fi)", "\u2060-\u2060", s)
    s = re.sub(r"\b((?:[Bb]racket|[Кк]ронштейн(?:и|а|у|ом|ів)?|[Аа]ркуш[а-яії]*|[Ss]heets?|інструкці[яїю]|частина|instruction|part|розділ[іу]?|section|DIN|ISO)) (?=[RL\d]\b|\d)", "\\1\u00a0", s)
    s = re.sub(r"https?://[^\s<>()]+[^\s<>().,;:]", lambda m: hold('<a href="%s">%s</a>' % (html.escape(html.unescape(m.group(0))), m.group(0))), s)
    s = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", s)
    if "**" in s or "{" in s: raise SystemExit("не розібрано: " + s[:160])
    while "\x00" in s: s = re.sub("\x00(\\d+)\x00", lambda m: keep[int(m.group(1))], s)
    return s
def flat(n): return n.replace("/", "-")
def path(name, lang):
    if name.startswith("case/"): f = next((x for x in (os.path.join(CASE, "pics", l, name[5:] + ".jpg") for l in (lang, "uk")) if os.path.exists(x)), name); return f if os.path.exists(f) else sys.exit("немає картинки " + f)
    if name.startswith("web/"): f = os.path.join(WEB, name[4:] + "-%s.png" % lang)
    elif name in PLAIN: f = next((x for d in ("pics-en" if lang == "en" else "pics", "pics") for e in (".png", ".jpg") for x in [os.path.join(H, d, name + e)] if os.path.exists(x)), name)
    else: f = os.path.join(SHOTS, "%s-%s.png" % (name, lang))
    if not os.path.exists(f): raise SystemExit("немає картинки " + f)
    return f
def picture(name, lang): return "file://" + path(name, lang).replace("%", "%25").replace(" ", "%20").replace("#", "%23")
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
        if re.match(r"(!\[.*?\]\([^)]+\)\s*)+$", s):
            f = re.findall(r"!\[(.*?)\]\((\S+?)(?: =(\d+))?\)", s); w = [int(x[2] or 0) for x in f]; w = [x or min(84, (176 - 5 * (len(f) - 1)) // len(f)) for x in w]
            out.append('<div class="row">%s</div>' % "".join('<figure style="width:%dmm"><img class="%s" src="%s"><figcaption>%s</figcaption></figure>' % (k, "pg" if n.startswith("web/") else "" if n in PLAIN or n.startswith("case/") else "scr", picture(n, lang), inline(c, ref)) for (c, n, _), k in zip(f, w))); i += 1; continue
        if s.startswith("|"):
            r = []
            while i < n and lines[i].startswith("|"): r.append([c.strip() for c in lines[i].strip().strip("|").split("|")]); i += 1
            if not all(re.fullmatch(r":?-+:?", c) for c in r[1]): raise SystemExit("таблиця без риски: " + s[:80])
            w = len(r[0]); bad = [x for x in r if len(x) != w]
            if bad: raise SystemExit("різна к-сть клітинок: " + " | ".join(bad[0])[:120])
            c = "wide" if w > 9 else "many" if w > 6 else "short" if w == 2 and max(len(x[0]) + len(x[1]) for x in r) < 44 else ""
            out.append('<table class="%s%s"><thead><tr>%s</tr></thead><tbody>%s</tbody></table>' % (c, " fit" if len(r) < 9 or c == "short" else "", "".join("<th%s>%s</th>" % (' class="n"' if len(x) < 12 else "", inline(x, ref)) for x in r[0]), "".join('<tr class="grp"><td colspan="%d">%s</td></tr>' % (w, inline(y[0][1:], ref)) if y[0].startswith("§") else "<tr>%s</tr>" % "".join("<td%s>%s</td>" % (' class="n"' if len(x) < 15 else "", inline(x, ref)) for x in y) for y in r[2:]))); continue
        if re.match(r"\s*(- |\d+\. )", s): t, i = items(i, len(s) - len(s.lstrip())); out.append(t); continue
        t = inline(s, ref); j = i + 1
        while j < n and not lines[j].strip(): j += 1
        nxt = j < n and len(s) < 150 and re.match(r"\s*(- |\d+\. |\||```)", lines[j])
        out.append('<p class="%s">%s</p>' % ("warn" if s.startswith("⚠") else "lead" if lead and len(out) == 1 else "keep" if nxt else "", t)); i += 1
    return out
def rd(lang): return bcase(open(os.path.join(MD, "%s.%s.md" % (STEM, lang)), encoding="utf-8").read(), lang)
def bcase(s, lang):
    """корпус моста: {B1} → «Корпус (B1)», «%bcase print» — таблиця друку, «%bcase buy» — що ще потрібно"""
    if not re.search(r"\{B\d+\}|%bcase", s): return s
    def load(n, p): q = importlib.util.spec_from_file_location(n, p); x = importlib.util.module_from_spec(q); q.loader.exec_module(x); return x
    sys.dont_write_bytecode = True; bp = load("bridge_parts", os.path.join(CASE, "parts.py")); k = 0 if lang == "uk" else 1; nm = lambda v: (v.uk, v.en)[k]; o = []
    for l in s.split("\n"):
        if l == "%bcase print":
            pl = load("bambu_plan", os.path.join(CASE, "..", "tools", "bambu", "plan.py")); o += [("| № | Деталь | Скільки | Колір | Стінок | Заповнення | На столі |", "| No. | Part | Qty | Colour | Walls | Infill | On the bed |")[k], "|" + "---|" * 7]
            for v in bp.I.values():
                if v.g != "p": continue
                c, st = pl.P[v.n][4:6]; cl = pl.COLOUR[c][1 + k]; o.append("| %s | %s | %d | %s | %s | %s | %s |" % (v.n, nm(v), v.swivel or v.fixed, cl, st["wall_loops"], st["sparse_infill_density"].replace("%", " %" if lang == "uk" else "%"), bp.BED[v.n][k]))
        elif l == "%bcase buy":
            o += [("| № | Що | Яке саме | З поворотом | Без повороту |", "| No. | Item | Which one | With swivel | Without swivel |")[k], "|" + "---|" * 5]
            for g in ("f", "e"): o.append("| §%s | | | | |" % bp.GROUPS[g][k]); o += ["| %s | %s | %s | %s | %s |" % (v.n, nm(v), (v.a, v.b)[k], v.swivel or "—", v.fixed or "—") for v in bp.I.values() if v.g == g]
        elif l == "%bcase opt":                                                                                                                     # друковане кріплення: що замість чого
            o += [("| № | Деталь | З поворотом | Без повороту | Замість чого | На столі |", "| No. | Part | With swivel | Without swivel | Replaces | On the bed |")[k], "|" + "---|" * 6]
            o += ["| %s | %s | %s | %s | %s | %s |" % (v.n, nm(v), v.swivel or "—", v.fixed or "—", ", ".join("%s (%s)" % (nm(bp.I[q]), q) for q in bp.INSTEAD[v.n]), bp.BED[v.n][k]) for v in bp.I.values() if v.g == "o"]
        else: o.append(re.sub(r"\{(B\d+)\}", lambda m: "%s (%s)" % (nm(bp.I[m.group(1)]), m.group(1)), l))
    return "\n".join(o)
def text(lang, dst):
    """.md для репозиторію: картинки — у pics/<мова>/, кілька в рядку — таблицею"""
    s = rd(lang); d = os.path.join(dst, "pics", lang); os.makedirs(d, exist_ok=True); o = []
    for k, v in REF[lang].items(): s = s.replace("{%s}" % k, v)
    for l in s.split("\n"):
        f = re.findall(r"!\[(.*?)\]\((\S+?)(?: =(\d+))?\)", l)
        if not f: o.append(l); continue
        for c, n, _ in f: shutil.copyfile(path(n, lang), os.path.join(d, flat(n) + os.path.splitext(path(n, lang))[1]))
        im = ["![%s](pics/%s/%s)" % (c, lang, flat(n) + os.path.splitext(path(n, lang))[1]) for c, n, _ in f]
        if len(f) == 1: o += [im[0], "", "*%s*" % f[0][0]]
        else: o += ["| " + " | ".join(im) + " |", "|" + ":---:|" * len(f), "| " + " | ".join(c for c, _, _ in f) + " |"]
    return "\n".join(o)
def chrome(htm, out, tag):
    for k in range(3):
        if os.path.exists(out): os.remove(out)
        subprocess.run(["nice", "-n", "15", CHROME, "--headless=new", "--disable-gpu", "--no-first-run", "--user-data-dir=%s/chrome-%s-%d" % (W, tag, k), "--no-pdf-header-footer", "--virtual-time-budget=8000", "--print-to-pdf=" + out, "file://" + htm], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=90)
        if os.path.exists(out) and b"%%EOF" in open(out, "rb").read()[-64:]: return
        time.sleep(1)
    raise SystemExit("Chrome не записав " + out)
def info(p): return json.loads(subprocess.run([os.path.join(W, "pdfinfo"), p], check=True, capture_output=True, text=True).stdout)
def make(lang, dst):
    name, ref, t, heads = NAME[lang], REF[lang], T[lang], []; body = blocks(rd(lang).split("\n"), lang, ref, heads, True)
    tag = STEM + "-" + lang; htm = os.path.join(W, tag + ".html"); tmp = os.path.join(W, tag + ".pdf"); css = CSS % dict(foot=re.sub(r"^\d+\. ", "", name) + " · " + t["iss"] + t["date"])
    css += "h1{font-size:15.5pt;margin:8mm 0 2.6mm}h1:first-child{font-size:20pt;margin:0 0 3mm}h2{font-size:12pt;margin:5mm 0 1.8mm}"
    def write(pg):
        rows = "".join('<a href="#%s"><span>%s</span><i></i><span>%s</span></a>' % (a, re.sub(r"</?(b|code)\b[^>]*>", "", x), pg.get(a, "0")) for k, a, x in heads[1:] if k == 1); b = list(body)
        at = [i for i, x in enumerate(b) if x.startswith("<h1")][1]; b.insert(at, '<div class="toc"><b>%s</b><div>%s</div></div>' % (t["toc"], rows))
        for g in ("code", "b", "a", "span"):
            if len(re.findall(r"<%s[ >]" % g, "".join(b))) != "".join(b).count("</%s>" % g): raise SystemExit("%s: незакритий тег <%s>" % (tag, g))
        open(htm, "w", encoding="utf-8").write('<!doctype html><html lang="%s"><meta charset="utf-8"><title>%s</title><style>%s</style><body>%s</body></html>' % (lang, html.escape(re.sub(r"^\d+\. ", "", name)), css, "\n".join(b)))
    write({}); chrome(htm, tmp, tag); pages, H1 = {}, [h for h in heads[1:] if h[0] == 1]
    for _ in range(3):
        d = info(tmp)["links"]
        if len(d) != len(H1) or d != sorted(d): raise SystemExit("%s: посилань у змісті %d, розділів %d: %s" % (tag, len(d), len(H1), d))
        new = {a: p for (k, a, x), p in zip(H1, d)}
        if new == pages: break
        pages = new; write(pages); chrome(htm, tmp, tag)
    else: raise SystemExit(tag + ": номери сторінок не зійшлися")
    n = info(tmp)["pages"]; d = os.path.join(dst, lang, name + ".pdf"); os.makedirs(os.path.dirname(d), exist_ok=True); os.replace(tmp, d); return "%s  %2d стор.  %5.2f МБ  %s" % (lang, n, os.path.getsize(d) / 1e6, os.path.basename(d))
def main():
    if sys.argv[1] == "--md":
        for lang in ("uk", "en"): p = os.path.join(sys.argv[2], "%s.%s.md" % (STEM, lang)); x = text(lang, sys.argv[2]); open(p, "w", encoding="utf-8").write(x); print(p)
        sys.exit()
    dst = os.path.abspath(sys.argv[1]); src = os.path.join(W, "pdfinfo.m"); tool = os.path.join(W, "pdfinfo")
    if not os.path.exists(tool):
        open(src, "w").write("""// pdfinfo файл.pdf → {"pages": сторінок, "links": [куди ведуть внутрішні посилання], "text": [текст сторінок]}
#import <Foundation/Foundation.h>
#import <Quartz/Quartz.h>
int main(int c,const char**v){@autoreleasepool{ PDFDocument* d=[[PDFDocument alloc]initWithURL:[NSURL fileURLWithPath:@(v[1])]]; if(!d) return 1; NSMutableArray *a=[NSMutableArray array],*t=[NSMutableArray array];
 for(NSUInteger i=0;i<d.pageCount;i++){ PDFPage* p=[d pageAtIndex:i]; [t addObject:p.string?:@""]; for(PDFAnnotation* n in p.annotations){ PDFDestination* q=n.destination?:([n.action isKindOfClass:PDFActionGoTo.class]?((PDFActionGoTo*)n.action).destination:nil); if(q.page) [a addObject:@([d indexForPage:q.page]+1)]; } }
 NSData* j=[NSJSONSerialization dataWithJSONObject:@{@"pages":@(d.pageCount),@"links":a,@"text":t} options:0 error:nil]; fwrite(j.bytes,1,j.length,stdout); } return 0;}""")
        subprocess.run(["clang", "-fobjc-arc", "-O1", "-framework", "Foundation", "-framework", "Quartz", src, "-o", tool], check=True)
    with cf.ThreadPoolExecutor(2) as ex:
        for r in ex.map(lambda l: make(l, dst), ("uk", "en")): print(r)
if __name__ == "__main__": main()
