#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Підписи на картинках кейса (укр. / англ.): python3 -B labels.py <тека знімків scene.py> [картинка …]   → ../pics/uk/*.jpg, ../pics/en/*.jpg
   Точки — частки ширини й висоти знімка. Номери й назви деталей — лише з ../parts.py, ../../bridge-case/parts.py і focus-zoom-module/docs/sborka/parts.py.
   Малює headless Chrome (tools/flash-wizard/test/chrome.py), JPEG робить sips."""
import html, importlib.util, json, math, os, pathlib, re, subprocess, sys, tempfile, time
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); B = os.path.abspath(H + "/../.."); sys.path.insert(0, B + "/tools/flash-wizard/test")
def load(n, p): s = importlib.util.spec_from_file_location(n, p); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); return m
KS, BR, FZ = load("ks", B + "/storage-case/parts.py"), load("br", B + "/bridge-case/parts.py"), load("fz", B + "/focus-zoom-module/docs/sborka/parts.py"); L = {"uk": 0, "en": 1}
def nm(k, lang):
    """{K5}, {B4}, {8} → «Засувка (K5)»; {K5!} — лише номер"""
    v = KS.I.get(k) or BR.I.get(k) or FZ.BYN.get(int(k) if k.isdigit() else -1); assert v, k; return (v.uk, v.en)[L[lang]], str(v.n)
def words(t, lang): return re.sub(r"\{(\w+)(!?)\}", lambda m: nm(m.group(1), lang)[1] if m.group(2) else "%s (%s)" % nm(m.group(1), lang), t)
ZOOM = {"all": .8, "top1": .83, "top2": .83, "top3": .83}                                  # у скільки разів зменшити знімок: підписи лишаються великими
FS, INK, OR = 40, "#22272b", "#d96f00"
def wide(t, fs, bold=False): return sum(.70 if c in "ШЩМЖЮФшщмжюфmwMW—" else .64 if c.isupper() else .28 if c in " .,:;'’іїl|!()·" else .53 for c in t) * fs * (1.05 if bold else 1)
def wrap(t, w, fs, bold):
    o, l = [], ""
    for x in t.split(" "):
        if l and wide(l + " " + x, fs, bold) > w: o.append(l); l = x
        else: l = (l + " " + x).strip()
    return o + [l]
def text(x, y, t, fs=FS, w=400, a="start", c=INK): return '<text x="%.1f" y="%.1f" font-size="%g" font-weight="%d" text-anchor="%s" fill="%s">%s</text>' % (x, y, fs, w, a, c, html.escape(t, False))
def lead(x0, y0, x1, y1): return '<path d="M%.1f %.1fL%.1f %.1f" stroke="#fff" stroke-width="9" stroke-linecap="round"/><path d="M%.1f %.1fL%.1f %.1f" stroke="%s" stroke-width="3.4" stroke-linecap="round"/><circle cx="%.1f" cy="%.1f" r="7.5" fill="%s" stroke="#fff" stroke-width="3"/>' % (x0, y0, x1, y1, x0, y0, x1, y1, INK, x0, y0, INK)
def badge(x, y, n):
    w = max(58, wide(n, 34, True) + 34); return '<rect x="%.1f" y="%.1f" width="%.1f" height="58" rx="29" fill="%s" stroke="#fff" stroke-width="4"/>' % (x - w / 2, y - 29, w, INK) + text(x, y + 12, n, 34, 700, "middle", "#fff"), w
def arrow(x0, y0, x1, y1, r=11):
    a = math.atan2(y1 - y0, x1 - x0); h = 46; q = lambda d, s: (x1 - math.cos(a) * d - math.sin(a) * s, y1 - math.sin(a) * d + math.cos(a) * s); e = q(h * .8, 0); p = [(x1, y1), q(h, 27), q(h * .8, 0), q(h, -27)]
    s = " ".join("%.1f,%.1f" % z for z in p); return "".join('<path d="M%.1f %.1fL%.1f %.1f" stroke="%s" stroke-width="%d" stroke-linecap="round"/><polygon points="%s" fill="%s" stroke="%s" stroke-width="%d" stroke-linejoin="round"/>' % (x0, y0, *e, c, w, s, c, c, k) for c, w, k in (("#fff", r * 2 + 10, 14), (OR, r * 2 - 4, 3)))
# картинка: (поле ліворуч, поле праворуч, [(бік, висота напису 0…1, точка (x, y) або список, номер, назва, пояснення)], [стрілки (x0, y0, x1, y1, номер кроку)])
U = lambda uk, en: {"uk": uk, "en": en}; NO = U("", "")
PIC = {
    "all": (0, 900, [
        (1, .085, (.70, .070), "K4", U("{K4}", "{K4}"), U("{K6} ховається врівень із кришкою", "the {K6} folds flush with the lid")),
        (1, .330, (.72, .290), "K3", U("{K3}", "{K3}"), U("кільця, кабель USB, блок живлення моста, ключі, гвинти", "rings, USB cable, bridge power supply, hex keys, screws")),
        (1, .585, (.70, .555), "K2", U("{K2}", "{K2}"), U("блок керування з хомутом, міст, його кріплення, блок живлення 12 В", "control box with its clamp, bridge and its mount, 12 V power supply")),
        (1, .860, (.70, .850), "K1", U("{K1}", "{K1}"), U("планка з кронштейнами й моторами, кабелі", "rail with brackets and motors, cables")),
        (1, .725, (.40, .667), "K5", U("{K5} — три", "{K5} — three"), U("одна на кожен стик", "one for every joint"))], []),
    "top1": (640, 640, [
        (-1, .13, (.43, .30), "8", U("{8}", "{8}"), U("фланцем до напису", "flange towards the lettering")),
        (-1, .63, (.27, .635), "10", U("{10}", "{10}"), NO), (1, .60, (.70, .435), "9", U("{9}", "{9}"), NO),
        (-1, .40, (.30, .45), "11–14", U("Мотор «ФОКУС»", "FOCUS motor"), U("у корпусі, із шестернею", "in its housing, with pinion")), (1, .22, (.72, .30), "11–14", U("Мотор «ЗУМ»", "ZOOM motor"), U("у корпусі, із шестернею", "in its housing, with pinion")),
        (1, .84, (.60, .52), "", U("Кабелі моторів", "Motor cables"), U("бухтою під планкою, де був об’єктив", "coiled under the rail, where the lens was"))], []),
    "top2": (640, 640, [
        (-1, .10, (.27, .175), "B1 B2 B20", U("Міст у корпусі", "Bridge in its case"), U("на ребрі, екраном до стінки; {B4!} знято", "on edge, screen to the wall; {B4!} taken off")),
        (-1, .33, (.115, .45), "B4", U("{B4}", "{B4}"), NO), (-1, .52, (.235, .575), "5 6", U("Хомут", "Clamp"), U("лишається на блоці", "stays on the box")),
        (-1, .78, (.12, .73), "1–4", U("Блок керування", "Control box"), U("на довгому боці, ручкою до напису", "on its long side, knob towards the lettering")),
        (1, .13, (.40, .305), "7", U("{7}", "{7}"), NO), (1, .34, (.545, .37), "B6", U("{B6}", "{B6}"), NO), (1, .52, (.53, .54), "B5", U("{B5} — два", "{B5} — two"), NO),
        (1, .74, (.80, .66), "", U("Блок живлення 12 В", "12 V power supply"), U("до 45 × 90 × 60 мм, шнур — у куті", "up to 45 × 90 × 60 mm, cord in the corner"))], []),
    "top3": (640, 640, [
        (-1, .12, (.128, .42), "17", U("Стрічки UNI", "UNI bands"), U("дві, зімкнені, — на самий низ", "two, closed, at the very bottom")), (-1, .40, (.20, .52), "15 16", U("Кільця-шестерні", "Ring gears"), U("пари під ваші об’єктиви: ширші нижче, Lumix — зверху", "pairs for your lenses: the wide ones below, Lumix on top")),
        (-1, .78, (.20, .72), "", U("Шестигранні ключі", "Hex keys"), U("2; 2,5; 3; 4 мм", "2, 2.5, 3, 4 mm")),
        (1, .20, (.76, .42), "", U("Кабель USB", "USB cable"), U("для прошивання блока", "for flashing the box")), (1, .52, (.85, .72), "", U("Блок живлення 5 В", "5 V power supply"), U("для моста, з кабелем USB-C", "for the bridge, with a USB-C cable")),
        (1, .955, (.50, .866), "", U("Гвинти, гайки", "Screws, nuts"), U("запасні й зняті", "spare and removed ones"))], []),
    "open": (0, 760, [
        (1, .20, None, "", U("Відкрити", "To open"), U("1. Притиснути засувку до корпуса.\n2. Зсунути верх праворуч до упору — на 16\u00a0мм.\n3. Підняти.", "1. Press the latch towards the case.\n2. Slide the top to the right as far as it goes, 16\u00a0mm.\n3. Lift it.")),
        (1, .62, None, "", U("Закрити", "To close"), U("Поставити верх, зсунутий праворуч на 16\u00a0мм, і посунути ліворуч, доки засувка не клацне.", "Put the top on, shifted 16\u00a0mm to the right, and slide it left until the latch clicks."))], [(.30, .77, .385, .668, "1"), (.80, .50, .95, .50, "2"), (.52, .20, .52, .03, "3")]),
    "latch": (0, 0, [], [(.322, .466, .205, .80, "1"), (.76, .30, .93, .315, "2")]),
    "latchin": (0, 0, [], [(.665, .63, .665, .46, "")]),
    "handle": (0, 0, [], [(.03, .33, .17, .425, ""), (.99, .80, .87, .735, "")]),
}
TAG = {"handle": [("K6", .50, .19, .50, .27), ("K7", .16, .62, .22, .455), ("K7", .84, .60, .80, .72), ("K4", .15, .82, .235, .665), ("K5", .31, .93, .385, .80)], "latch": [("K5", .52, .12, .46, .46)], "latchin": [("K5", .20, .80, .40, .70), ("K4", .84, .80, .82, .62)]}
def body(n, src, lang):
    ml, mr, lab, arr = PIC[n]; j = json.load(open("%s/%s.json" % (src, n))); w, h = (round(j[k] * ZOOM.get(n, 1)) for k in "wh"); o = ['<image href="%s" x="%d" width="%d" height="%d"/>' % (pathlib.Path(src, n + ".png").resolve().as_uri(), ml, w, h)]
    if ml or mr: o.append('<defs><linearGradient id="a"><stop offset="0" stop-color="#fff"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient></defs><rect x="%d" width="150" height="%d" fill="url(#a)"/><rect x="%d" width="150" height="%d" fill="url(#a)" transform="rotate(180 %d %.1f)"/>' % (ml, h, ml + w - 150, h, ml + w - 75, h / 2) if ml else '<defs><linearGradient id="a"><stop offset="0" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#fff"/></linearGradient></defs><rect x="%d" width="150" height="%d" fill="url(#a)"/>' % (w - 150, h))
    for side, fy, at, num, t, sub in lab:
        t, sub = words(t[lang], lang), words(sub[lang], lang); t = re.sub(r" \((?:K|B)?\d+\)", "", t, count=1) if num and not num.count(" ") and "–" not in num else t; m = mr if side > 0 else ml; bw = 0; y = fy * h; X = ml + w + 26 if side > 0 else ml - 26
        room = m - 60; T1 = wrap(t, room - (max(58, wide(num, 34, True) + 34) + 18 if num else 0), 44, True); T2 = [l for q in sub.split("\n") for l in wrap(q, room, 38, False)] if sub else []; hh = 50 * len(T1) + 46 * len(T2); y0 = min(max(y - hh / 2, 8), h - hh - 12)
        if at: ax, ay = ml + at[0] * w, at[1] * h; o.append(lead(ax, ay, X + (-14 if side > 0 else 14), y0 + 30))
        if num: b, bw = badge(X + side * (max(58, wide(num, 34, True) + 34) / 2), y0 + 30, num); o.append(b); bw += 18
        for i, l in enumerate(T1): o.append(text(X + side * bw, y0 + 45 + 50 * i, l, 44, 700, "start" if side > 0 else "end"))
        for i, l in enumerate(T2): o.append(text(X, y0 + 45 + 50 * len(T1) + 46 * i - 4, l, 38, 400, "start" if side > 0 else "end", "#4a5259"))
    for x0, y0, x1, y1, s in arr:
        if n == "latch" and s == "1":                                                              # натиснути від себе: пляма від пальця, а не стрілка
            q = (ml + x0 * w, y0 * h, ml + x1 * w, y1 * h); o.append('<circle cx="%.1f" cy="%.1f" r="62" fill="#d96f00" fill-opacity=".34" stroke="#fff" stroke-width="7"/><circle cx="%.1f" cy="%.1f" r="30" fill="#fff" fill-opacity=".78"/>' % (q[:2] * 2) + '<path d="M%.1f %.1fL%.1f %.1f" stroke="#fff" stroke-width="7"/>' % (q[0] - 21, q[1] + 58, q[2] + 8, q[3] - 30)); x0, y0 = x1, y1
        else: o.append(arrow(ml + x0 * w, y0 * h, ml + x1 * w, y1 * h))
        if s: o.append('<circle cx="%.1f" cy="%.1f" r="34" fill="%s" stroke="#fff" stroke-width="5"/>' % (ml + x0 * w, y0 * h, OR) + text(ml + x0 * w, y0 * h + 14, s, 42, 700, "middle", "#fff"))
    for k, x, y, ax, ay in TAG.get(n, []): o.append(lead(ml + ax * w, ay * h, ml + x * w, y * h) + badge(ml + x * w, y * h, k)[0])
    return "".join(o), ml + w + mr, h
if __name__ == "__main__":
    from chrome import Chrome, Page
    src = os.path.abspath(sys.argv[1]); ch = Chrome("--force-color-profile=srgb", "--allow-file-access-from-files"); tmp = tempfile.mkdtemp(prefix="keis-"); pg = Page(ch, w=800, h=600)
    for lang in ("uk", "en"):
        d = "%s/../pics/%s" % (H, lang); os.makedirs(d, exist_ok=True)
        for n in sys.argv[2:] or PIC:
            s, w, h = body(n, src, lang); f = pathlib.Path(tmp, "l.html"); f.write_text('<!doctype html><meta charset=utf-8><style>body{margin:0;background:#fff}svg{display:block}</style><svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d" fill="none" font-family="PT Sans, sans-serif">%s</svg>' % (w, h, w, h, s), encoding="utf-8")
            pg.call("Emulation.setDeviceMetricsOverride", width=w, height=h, deviceScaleFactor=1, mobile=False); pg.go(f.as_uri()); time.sleep(.5); pg.shot(tmp + "/s.png"); subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "84", tmp + "/s.png", "--out", "%s/%s.jpg" % (d, n)], check=True, stdout=subprocess.DEVNULL); print(lang, n, w, h)
    for n, o in (("keis", "keis"), ("t1", "t1"), ("t2", "t2"), ("t3", "t3"), ("top1", "top1-0"), ("top2", "top2-0"), ("top3", "top3-0")):      # без підписів — спільні для обох мов
        if (not sys.argv[2:] or n in sys.argv[2:]) and os.path.exists("%s/%s.png" % (src, n)): subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "84", "%s/%s.png" % (src, n), "--out", "%s/../pics/%s.jpg" % (H, o)], check=True, stdout=subprocess.DEVNULL)
    pg.close(); ch.close()
