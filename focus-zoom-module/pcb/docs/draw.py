# -*- coding: utf-8 -*-
# FZ-1 · креслення заводських плат → pcb/drawings/*.pdf (А4, обидві мови на аркуші). Схему в PDF робить tools/export.py svg.
#   python3 draw.py layout|fabrication|assembly|template 1|2
import os, sys
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [HERE, os.path.join(HERE, "../tools")]
import kicad as KC                                                                 # спершу: робоча папка шарів — з FZ_WORK
kind, n = sys.argv[1], int(sys.argv[2]); W = os.path.join(KC.WORK, "sheets", "%s-%d" % (kind, n)); os.makedirs(os.path.join(W, "img"), exist_ok=True)
os.environ.update(FZ_LANG="uk", FZ_BOTH="1", FZ_WORK=W, FZ_OUT=os.path.join(W, "img")); os.environ.pop("FZ_SRC", None)
import fig as G, sheets as S, fzdoc as F, fz1_design as Z
from fig import T, N, Plate, BRD
from fzdoc import text, page, table, card, ul, h2, h3, p, cap, warn, cols, num, INK, GREY, OR
SIDES = {1: T("одностороння", "single-sided"), 2: T("двостороння", "two-layer")}[n]
F.NM = ("FZ-1 PCB-%d v1 — %s" % (n, {"layout": "layout", "fabrication": "fabrication drawing", "assembly": "assembly drawing", "template": "1:1 template"}[kind]), "FZ-1 PCB-%d v1 · %s" % (n, SIDES), T("Дата", "Date"), T("Аркуш", "Sheet")); DATE = "27.12.2026"
UP = T("вигляд згори", "seen from above"); DN = T("вигляд знизу: плату перевернуто на себе через довгий край", "seen from below: the board turned towards you over its long edge")
c2 = lambda s: '<div class="cap" style="text-align:left;margin:.8mm 0 2.6mm">%s</div>' % F.rich(s)
MODEL = T("Перевірено лише на моделі: жодної плати ще не виготовлено.", "Checked in the model only: no board has been made yet.")


def layer(name, k=1.0, col=INK, neg=False, hole=False):
    """один шар, як його видно згори крізь плату (так він лежить у файлі)"""
    s = Plate(n, "top", k, look="bare"); s.u = ([G.edge("#fff")] if not neg else []) + [G.draw(n, name, col)]
    if hole: s.u += [G.dot(a["x"], a["y"], a["drill"] / 2, "#fff", GREY, .06) for a in BRD[n].pads if a["drill"]] + [G.dot(x, y, r / 2, "#fff", GREY, .06) for _, _, x, y, r in BRD[n].bare]
    return s


def ruler(L=100, k=1):                                                             # лінійка для перевірки масштабу після друку
    o = "".join('<path d="M%g 5V%g" stroke="%s" stroke-width=".15"/>' % (i, 5 - (3.4 if i % 10 == 0 else 2.4 if i % 5 == 0 else 1.5), INK) for i in range(L + 1)) + "".join(text(i, 8.2, str(i), 2.5, "middle") for i in range(0, L + 1, 10))
    return '<svg class="fig" width="%gmm" height="9mm" viewBox="-3 0 %g 9" style="margin:0"><path d="M0 5H%g" stroke="%s" stroke-width=".2"/>%s</svg>' % (L + 9, L + 9, L, INK, o)


if kind == "layout":
    a = [str(Plate(n, "top", 2)), c2("**%s, 2:1** — %s" % (T("Верх", "Top"), UP)), str(Plate(n, "bottom", 2)), c2("**%s, 2:1** — %s" % (T("Низ", "Bottom"), DN))]
    b = h2(T("Кола за кольорами", "Nets by colour")) + '<div style="font-size:2.7mm;line-height:1.25;margin-bottom:3mm">%s</div>' % "".join('<div style="display:grid;grid-template-columns:9mm 1fr;align-items:center;margin-bottom:.8mm"><span style="display:block;width:7mm;height:1.7mm;border-radius:1mm;background:%s"></span><span>%s</span></div>' % (c, F.esc(T(uk, en))) for c, _, uk, en in G.GRP)
    q = {2: [T("Світло-сіре — мідна заливка, з’єднана з мінусом (GND) з обох боків", "Light grey — copper pour joined to minus (GND) on both sides"), T("Малі сірі кружечки — перехідні отвори, що зшивають обидві заливки", "Small grey circles — vias stitching the two pours together"), T("Білі кільця — виводи модулів, які нікуди не під’єднані", "White rings — module pins that are not connected")],
         1: [T("Мідь — лише знизу; згори тільки написи, деталі й перемички W1–W5", "Copper is on the bottom only; the top carries the marking, parts and wire links W1–W5"), T("Світло-сіре — мідна заливка, з’єднана з мінусом (GND)", "Light grey — copper pour joined to minus (GND)"), T("Білі кільця — виводи модулів, які нікуди не під’єднані", "White rings — module pins that are not connected")]}[n]
    page(T("Розкладка плати, 2:1", "Board layout, 2:1"), cols("146.6mm 1fr", "".join(a), b + ul(q) + p(MODEL), gap=7), key="l1")
    L = [("F.Cu", "мідь згори", "top copper"), ("B.Cu", "мідь знизу", "bottom copper"), ("F.Mask", "вікна в масці згори", "top mask openings"), ("B.Mask", "вікна в масці знизу", "bottom mask openings"), ("F.SilkS", "написи згори", "top marking"), ("B.SilkS", "написи знизу", "bottom marking")]
    L = [q for q in L if n == 2 or q[0] not in ("F.Cu", "F.Mask")]; d = ["<div>%s%s</div>" % (layer(k), c2("**%s**" % T(uk, en))) for k, uk, en in L]; s = Plate(n, "top", 1, look="bare"); s.u = [G.edge("#fff")] + [G.dot(a["x"], a["y"], a["drill"] / 2, "#fff", INK, .1) for a in BRD[n].pads if a["drill"]] + [G.dot(x, y, r / 2, "#fff", INK, .1) for _, _, x, y, r in BRD[n].bare] + ([G.dot(v[0][0], v[0][1], v[2] / 2, "#fff", INK, .08) for v in G.routed(2)[1]] if n == 2 else [])
    d.append("<div>%s%s</div>" % (s, c2("**%s**" % T("контур і отвори", "outline and holes"))))
    page(T("Шари плати, 1:1", "Board layers, 1:1"), '<div style="display:grid;grid-template-columns:repeat(3,73.3mm);gap:3mm 12mm">%s</div>' % "".join(d) + '<div style="margin-top:4mm">%s</div>' % ruler() + p(T("Лінійка — 100 мм: якщо після друку вона довша чи коротша, друкуйте без масштабування («Фактичний розмір», 100 %).", "The ruler is 100 mm long: if it prints longer or shorter, print without scaling (“Actual size”, 100 %).")),
         T("Усі шари показано так, як вони лежать у файлах: згори крізь плату. Тому написи знизу тут дзеркальні.", "All layers are shown as they lie in the files: from above, through the board. That is why the bottom marking is mirrored here."), key="l2")

elif kind == "fabrication":
    page(T("Креслення для виготовлення", "Fabrication drawing"), S.fab_body(n), key="f1")

elif kind == "assembly":
    def btab(rs):
        o = [q for q in S.grouped(n) if set(r for r in BRD[n].parts if r in Z.PARTS and Z.PARTS[r][5] == q[4].split(" ")[-1]) & set(rs)]; return table([T("Позначення", "Ref."), T("К-сть", "Qty"), T("Значення", "Value"), T("Що це", "What it is")], [("**%s**" % q[0], str(q[1]), q[2], q[3]) for q in o], [26, 20, 40, 74], "sm")
    big = lambda fig, c, tab, notes: str(fig) + cap("**3,4:1**, " + c) + cols("160mm 1fr", tab, ul(notes), gap=7)
    note = [T("Смужка на корпусі D1 (катод) — з боку риски на платі", "Band on D1 (cathode) — on the side of the bar printed on the board"), T("Плюс C1 і C2 — у квадратну площадку, біла смуга на корпусі — мінус", "Plus of C1 and C2 goes to the square pad, the light stripe on the case is minus"), T("F1, резистори й керамічні конденсатори полярності не мають", "F1, resistors and ceramic capacitors have no polarity")]
    if n == 2: page(T("Складання: деталі згори", "Assembly: parts on the top"), big(S.parts_fig(2, "top", 3.4), "%s. %s" % (UP, T("Знизу деталей немає", "There are no parts on the bottom")), btab(list(BRD[2].parts)), note), key="a1")
    else:
        w = S.refs(1, "Jumper"); page(T("Складання: деталі знизу", "Assembly: parts on the bottom"), big(S.parts_fig(1, "bottom", 3.4), DN, btab(S.refs(1, *S.SMD)), [note[0], note[2], T("F1 — тут або вивідний MF-R050 згори, у ті самі площадки", "F1 — here, or the leaded MF-R050 from the top in the same pads")]), key="a1")
        page(T("Складання: перемички, C1, C2", "Assembly: wire links, C1, C2"), big(S.parts_fig(1, "top", 3.4), UP, table([T("Перемичка", "Link"), T("Коло", "Net"), T("Між отворами, мм", "Between holes, mm")], [("**%s**" % r, BRD[1].net[(r, "1")], S.N1(((BRD[1].parts[r]["to"][0] - BRD[1].parts[r]["x"]) ** 2 + (BRD[1].parts[r]["to"][1] - BRD[1].parts[r]["y"]) ** 2) ** .5)) for r in w], [40, 50, 70], "sm"), [T("Одножильний дріт 0,6 мм в ізоляції; ставити до модулів", "Solid insulated wire 0.6 mm; fit before the modules"), note[1]]), key="a2")
    page(T("Складання: модулі й місця проводів", "Assembly: modules and wire pads"), str(S.wires_fig(n, 2.5)) + cap("**2,5:1**, %s. %s" % (UP, T("Помаранчеві рамки — площадки для проводів; назва кожної надрукована на платі", "Orange frames — wire pads; the name of each is printed on the board"))) + '<div style="height:2mm"></div>' + S.wire_table(n, [47, 56, 98, 40, 33], "sm xs"), key="a3")

elif kind == "template":
    assert n == 1; X = 18
    def sheet(neg):
        def one():
            s = layer("B.Cu", 1, "#fff" if neg else "#000", neg); s.u = (['<rect x="-3" y="-3" width="%g" height="%g" fill="#000"/>' % (G.BW + 6, G.BH + 6)] if neg else []) + s.u[(0 if neg else 1):] + [G.dot(a["x"], a["y"], .25, "#000" if neg else "#fff") for a in BRD[1].pads if a["drill"]] + [G.dot(x, y, .3, "#fff" if neg else "#000") for _, _, x, y, r in BRD[1].bare] + [G.dot(h[1], h[2], .3, "#fff" if neg else "#000") for h in Z.HOLES]
            a = 1.5; k = "#fff" if neg else "#000"; s.u.append('<path d="%s" stroke="%s" stroke-width=".25" fill="none"/>' % ("".join("M%g %gh%gM%g %gv%g" % (x, y, u * a * -1, x, y, v * a * -1) for x, y, u, v in ((0, 0, 1, 1), (G.BW, 0, -1, 1), (0, G.BH, 1, -1), (G.BW, G.BH, -1, -1))), k)); s.pad = (4, 4, 4, 4); s.W, s.H = G.BW + 8, G.BH + 8
            m = text(0, 0, "FZ-1 PCB-1 v1 · " + "низ / bottom", 2.6, "middle", 700); return '<div>%s<svg class="fig" width="81.3mm" height="5mm" viewBox="0 0 81.3 5"><g transform="translate(40.65 3.4) scale(-1 1)">%s</g></svg></div>' % (s, m)
        return '<div style="display:flex;gap:14mm;margin:2mm 0 5mm">%s%s</div>' % (one(), one()) + ruler()
    how = T("Напис під платою на папері дзеркальний — так і має бути: на міді він читатиметься правильно.", "The caption under the board is mirrored on paper — that is right: on the copper it reads correctly.")
    sc = T("Друкуйте без масштабування («Фактичний розмір», 100 %) і зміряйте лінійку: рівно 100 мм.", "Print without scaling (“Actual size”, 100 %) and measure the ruler: exactly 100 mm.")
    page(T("Шаблон 1:1 — перенесення тонера", "1:1 template — toner transfer"), sheet(False) + cols("1fr 1fr", h3(T("Як користуватися", "How to use it")) + ul([sc, T("Лазерний принтер, найбільша щільність тонера; папір — тонером до міді.", "Laser printer, darkest setting; lay the paper toner side down on the copper."), how]), h3(T("Після травлення", "After etching")) + ul([T("Білі крапки в площадках — місця для свердла: 0,8, 1,0 і 1,2 мм; кріплення — 3,2 мм (креслення для виготовлення, таблиця отворів).", "White dots in the pads mark the drill centres: 0.8, 1.0 and 1.2 mm; mounting holes 3.2 mm (fabrication drawing, hole table)."), T("Чорні крапки без площадки — теж отвори: вивід VIN Nano і три отвори кріплення; їх висвердлюють разом із крапкою.", "Black dots without a pad are holes too: the VIN pin of the Nano and the three mounting holes; the dot is drilled away.")])),
         T("Мідь одностороння, чорне лишається міддю. Дві однакові копії на випадок невдалого відбитка.", "Single-sided copper, black stays copper. Two identical copies in case one print fails."), key="t1")
    page(T("Шаблон 1:1 — негатив", "1:1 template — negative"), sheet(True) + ul([sc, T("Друкувати на прозорій плівці; для плівкового (негативного) фоторезисту: прозоре лишається міддю.", "Print on transparent film; for dry-film (negative) photoresist: clear areas stay copper."), T("Плівку класти тонером до фоторезисту. ", "Lay the film toner side down on the resist. ") if not G.BOTH else T("Плівку класти тонером до фоторезисту.", "Lay the film toner side down on the resist."), how]), T("Для фоторезисту: те саме зображення, кольори навпаки.", "For photoresist: the same image with the colours reversed."), key="t2")
    a = Plate(1, "top", 1, look="silk"); a.u = [G.edge("#fff"), G.silk(1, "top", INK, 0)] + [G.dot(q["x"], q["y"], .3, "#fff", INK, .1) for q in BRD[1].pads if q["drill"]] + [G.dot(x, y, .3, "#fff", INK, .1) for _, _, x, y, r in BRD[1].bare]
    b = Plate(1, "bottom", 1, look="silk"); b.u = [G.edge("#fff"), G.silk(1, "bottom", INK, 0)] + [G.dot(q["x"], q["y"], .3, "#fff", INK, .1) for q in BRD[1].pads if q["drill"]] + [G.dot(x, y, .3, "#fff", INK, .1) for _, _, x, y, r in BRD[1].bare]
    page(T("Наклейка з написами, 1:1", "Marking sticker, 1:1"), '<div style="display:flex;gap:14mm;margin:3mm 0 5mm"><div>%s%s</div><div>%s%s</div></div>' % (a, c2("**%s**" % T("верх — наклеїти на бік без міді", "top — glue onto the side without copper")), b, c2("**%s**" % T("низ — лише для підглядання під час паяння", "bottom — only to look at while soldering"))) + ruler() + ul([sc, T("Верхню наклейку приклеїти після обрізання й до свердління, рівно по краях плати: проти світла її кружечки мають лягти на площадки.", "Glue the top sticker on after cutting and before drilling, flush with the board edges: held against the light, its circles must lie on the pads."), T("Свердлити з боку міді, по білих крапках у площадках.", "Drill from the copper side, at the white dots in the pads."), T("Папір навколо отворів не заважає: згори на цій платі нічого не паяють.", "Paper around the holes does no harm: nothing is soldered on the top of this board.")]), key="t3")

h = os.path.join(W, "sheet.html"); F.write(h, DATE); r = F.check(h); print("%s %d:" % (kind, n), r.strip().replace("\n", " | "))
D = os.path.join(KC.PCB, "drawings"); os.makedirs(D, exist_ok=True); out = os.path.join(D, "%s-%s.pdf" % (G.NAME[n], "template-1to1" if kind == "template" else kind)); F.pdf(h, out)
for w in F.WARN: print("   УВАГА:", w)
if "ВЫЛЕЗЛО" in r or F.WARN: sys.exit(1)
