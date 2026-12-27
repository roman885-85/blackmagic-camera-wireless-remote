#!/usr/bin/env python3
"""Надписи и рисунки для точных моделей (real/*.cpp): SVG → PNG с прозрачностью в ../tex. Запуск: python3 -B art.py [начало имени…]
   Рисует headless Chrome (tools/flash-wizard/test/chrome.py), сеть не нужна. Размеры — мм, z — точек на мм."""
import os, pathlib, sys, time
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H + "/../../../../tools/flash-wizard/test")
W, G = "#e9eaea", "#f0a830"; A = {}
def t(x, y, s, txt, c=W, w=500, a="middle", x2=""): return '<text x="%g" y="%g" font-size="%g" font-weight="%d" text-anchor="%s" fill="%s"%s>%s</text>' % (x, y, s, w, a, c, x2, txt)
def add(n, w, h, svg, z=60): A[n] = (w, h, z, svg)
# ---- камера
def logo(x, y, s): return t(x, y, s, 'Blackmagic<tspan fill="#8d8f91">design</tspan>', W, 300, "end") + "".join('<rect x="%g" y="%g" width="%g" height="%g" rx="%g" fill="none" stroke="%s" stroke-width="%g"/>' % (x + s * .28, y - s * 1.62 + i * s * .80, s * .66, s * .66, s * .17, G, s * .105) for i in range(3))
add("c-logo", 27.5, 8.6, logo(23.3, 5.3, 2.78))
add("c-function", 34, 1.9, '<path d="M.3 .25V.95H12.4M21.6 .95H33.7V.25" fill="none" stroke="%s" stroke-width=".14"/>' % W + t(17, 1.55, 1.5, "FUNCTION", x2=' letter-spacing=".08"'))
add("c-offon", 11, 1.9, t(2.7, 1.55, 1.5, "OFF") + t(8.4, 1.55, 1.5, "ON"))
for i in (1, 2, 3): add("c-dot%d" % i, 6, 2.4, "".join('<circle cx="%g" cy="1.2" r=".36" fill="%s"/>' % (3 + (k - (i - 1) / 2) * 1.45, W) for k in range(i)))
for n, s in (("wb", "WB"), ("s", "S"), ("iso", "ISO")): add("c-" + n, 5.4, 5.4, t(2.7, 3.38, 1.85, s, w=600), 110)
cam = '<g fill="none" stroke="%s" stroke-width=".26"><path d="M.9 1.5H1.9L2.3 1H3.5L3.9 1.5H4.4V3.7H.9Z" stroke-linejoin="round"/><circle cx="2.7" cy="2.6" r=".72"/></g>' % W
add("c-still", 5.1, 5.1, cam, 110); add("c-rec", 8, 8, '<circle cx="4" cy="4" r="1.75" fill="none" stroke="#e0263c" stroke-width=".52"/>', 90); add("c-recf", 5.4, 5.4, '<circle cx="2.7" cy="2.7" r="1.45" fill="none" stroke="#e0263c" stroke-width=".42"/>', 110)
import math
bl = "".join('<path d="M%g %gL%g %g" stroke="#131416" stroke-width=".17"/>' % (3 + .95 * math.cos(a), 1.8 + .95 * math.sin(a), 3 + .52 * math.cos(a + 1.35), 1.8 + .52 * math.sin(a + 1.35)) for a in [math.pi / 3 * k for k in range(6)])
add("c-iris", 6, 3.6, '<circle cx="3" cy="1.8" r="1.02" fill="%s"/><circle cx="3" cy="1.8" r=".42" fill="#131416"/>' % W + bl, 100)
add("c-focus", 6, 3.6, '<circle cx="3" cy="1.8" r="1.02" fill="none" stroke="%s" stroke-width=".2" stroke-dasharray="1.1 .5"/><path d="M3 1.2V2.4M2.4 1.8H3.6" stroke="%s" stroke-width=".22"/>' % (W, W), 100)
add("c-hfr", 6, 3.6, t(3, 2.38, 1.62, "HFR", w=600), 100)
add("c-zoom", 6, 3.6, '<g fill="none" stroke="%s" stroke-width=".22"><circle cx="2.85" cy="1.65" r=".88"/><path d="M3.5 2.3L4.1 2.9M2.85 1.25V2.05M2.45 1.65H3.25"/></g>' % W, 100)
add("c-menu", 6, 3.6, '<path d="M2.1 1.1H3.9M2.1 1.8H3.9M2.1 2.5H3.9" stroke="%s" stroke-width=".27"/>' % W, 100); add("c-play", 6, 3.6, '<path d="M2.45 1L3.95 1.8L2.45 2.6Z" fill="%s"/>' % W, 100)
add("c-mic", 3.6, 4.2, '<g fill="none" stroke="%s" stroke-width=".3"><rect x="1.15" y=".3" width="1.3" height="2.2" rx=".65" fill="%s"/><path d="M.6 1.7A1.2 1.35 0 0 0 3 1.7M1.8 3.05V3.7M1.1 3.75H2.5"/></g>' % (W, W), 80)
add("c-phones", 3.6, 3.6, '<path d="M.7 2.3V1.9A1.1 1.15 0 0 1 2.9 1.9V2.3" fill="none" stroke="%s" stroke-width=".28"/><rect x=".45" y="2" width=".62" height="1" rx=".25" fill="%s"/><rect x="2.53" y="2" width=".62" height="1" rx=".25" fill="%s"/>' % (W, W, W), 80)
add("c-hdmi", 9.6, 2.6, t(4.8, 1.95, 2.2, "HDMI", w=800, x2=' font-stretch="expanded" letter-spacing=".05"')); add("c-12v", 6.6, 2.4, '<circle cx="1.05" cy="1.2" r=".72" fill="%s"/><path d="M1.05 .8V1.6M.65 1.2H1.45" stroke="#26272a" stroke-width=".2"/>' % W + t(4.05, 1.82, 1.8, "12V", w=600)); add("c-usb", 5, 2.4, t(2.5, 1.82, 1.8, "USB", w=600)); add("c-audio", 11.4, 2.4, t(5.7, 1.82, 1.8, "AUDIO IN", w=600))
# ---- клетка и ручка: трафаретная надпись, строка на рычаге, стрелки у паза башмака
def tilta(c, k=1): return '<g fill="%s"%s><path d="M0 .2H4.7L4.3 1.45H2.95V4.8H1.7V1.45H.4Z"/><path d="M5.45 .2H6.7V4.8H5.45Z"/><path d="M7.45 .2H8.7V3.5L7.45 4.35Z"/><path d="M7.8 4.8L9.1 3.62H11.05L10.6 4.8Z"/><path d="M9.55 .2H14.75L14.3 1.45H13V4.8H11.75V1.45H9.95Z"/><path d="M15.1 4.8V2L16.35 1.15V2.4H18.6V3.55H16.35V4.8Z"/><path d="M15.45 1.4L17.1 .2H20.5L19.2 1.35H16.7Z"/><path d="M19.4 1.65L20.7 .5V4.8H19.4Z"/></g>' % (c, "" if k == 1 else ' transform="scale(%g)"' % k)
add("c-tilta", 21, 5, tilta("#5d5048"), 60)
add("c-tilta-w", 21, 5, tilta(W), 60)
add("c-forcage", 26, 2.1, '<text x="13" y="1.8" font-size="2.25" font-weight="700" text-anchor="middle" fill="%s" textLength="25.4" lengthAdjust="spacingAndGlyphs">FOR BMPCC 4K CAGE</text>' % W, 70)
add("c-arrows", 24, 37, '<g fill="%s"><path d="M18.95 6.3H19.28V31.2L20.7 31L19.05 35.7L18.95 31.4Z"/><path d="M5.05 6.3H4.72V31.2L3.3 31L4.95 35.7L5.05 31.4Z"/></g>' % W, 40)
def hexa(c):
    P = lambda *q: "M" + "L".join("%.2f %.2f" % (7 + u, 7 - v) for u, v in q) + "Z"; lo = [(-4.48, .85), (-3.2, 0), (-2.8, -.9), (-.95, -2.24), (-.95, -6.6), (-2.4, -4.7), (-2.4, -3.25), (-4.48, -1.7)]
    return '<path fill="%s" fill-rule="evenodd" d="%s"/>' % (c, P((0, 6.84), (4.48, 4.49), (4.48, 1.35), (1.5, -.55), (0, -2.13), (-1.5, -.55), (-4.48, 1.35), (-4.48, 4.49)) + P((-2.7, 4.6), (0, 5.83), (2.7, 4.6), (2.3, 2.47), (0, 1.68), (-2.3, 2.47)) + P(*lo) + P(*[(-u, v) for u, v in lo]))
add("h-logo", 14, 14, hexa("#6a625b"), 60)
add("h-text", 16, 8, '<g transform="translate(.5 .5) scale(.73)">%s</g>' % tilta(W) + '<text x="8" y="7.1" font-size="2.15" font-weight="600" text-anchor="middle" fill="%s" textLength="14.6" lengthAdjust="spacingAndGlyphs">TOP HANDLE</text>' % W, 60)
# ---- объективы: надписи на оправах (развёртка по окружности) и на переднем кольце
AU = "#d8b26a"
HV = ' font-family="Helvetica Neue,Helvetica,Arial"'
def arc(R, C, s, size, a0, c=W, w=500, inner=False, x2=""):
    # надпись по окружности радиуса R вокруг центра C: середина на угле a0 (0 — вверху, по часовой), буквы верхом наружу
    L = 2 * math.pi * R; return '<path id="p%d" d="M%g %gA%g %g 0 1 1 %g %gA%g %g 0 1 1 %g %g" fill="none" transform="rotate(%g %g %g)"/><text font-size="%g" font-weight="%d" fill="%s" text-anchor="middle"%s><textPath href="#p%d" startOffset="50%%">%s</textPath></text>' % (int(R * 1000 + a0 * 7) % 99999, C, C + R, R, R, C, C - R, R, R, C, C + R, a0, C, C, size, w, c, x2 or HV, int(R * 1000 + a0 * 7) % 99999, s)
add("n-ad", 40, 4.4, t(20, 3.2, 2.7, "NIKON G – M4/3", w=500, x2=HV + ' letter-spacing=".16"'))
add("n-plate", 48, 15, t(5.6, 6.9, 3.5, "Nikon", AU, 800, x2=HV + ' font-style="italic"') + '<rect x="37.6" y="3.5" width="8.8" height="4.5" rx=".5" fill="%s"/>' % AU + t(42, 7.05, 3.7, "DX", "#17181a", 800, x2=HV + ' textLength="7" lengthAdjust="spacingAndGlyphs"')
    + '<path d="M9.6 9.7H38.6" stroke="%s" stroke-width=".34"/><path d="M1 9.7H9.4M38.8 9.7H47" stroke="%s" stroke-width=".7" stroke-dasharray="1 .32"/><path d="M24 8.6V10.6" stroke="%s" stroke-width=".34"/>' % (AU, AU, AU) + t(1, 13.7, 2.95, "AF-S NIKKOR 16-85mm 1:3.5-5.6G", AU, 600, "start", HV + ' textLength="39" lengthAdjust="spacingAndGlyphs"') + '<g transform="translate(40.6 10.9)"><rect x="0" y="0" width="6.4" height="3.1" rx=".35" fill="none" stroke="%s" stroke-width=".26"/></g>' % AU + t(43.8, 13.6, 2.7, "ED", AU, 700, x2=HV + ' textLength="5.2" lengthAdjust="spacingAndGlyphs"'))
add("n-win", 23.2, 6.4, t(1.9, 2.7, 2.1, "ft", "#e8c63a", 600, x2=HV) + t(1.9, 5.3, 2.1, "m", W, 600, x2=HV) + t(20.4, 2.6, 2.2, "5", "#e8c63a", 600, x2=HV) + t(20.2, 5.3, 2.2, "1.", W, 600, x2=HV) + '<path d="M9.4 4.2C9.4 3 11 3 11.8 4.2S14.2 5.4 14.2 4.2S12.6 3 11.8 4.2S9.4 5.4 9.4 4.2Z" fill="none" stroke="%s" stroke-width=".32"/>' % W, 80)
add("n-vr", 11.4, 5.4, '<rect x=".25" y=".25" width="10.9" height="4.9" rx=".5" fill="#121315" stroke="%s" stroke-width=".3"/>' % "#8d7748" + t(5.7, 4.1, 4, "VR", AU, 700, x2=HV + ' textLength="6.4" lengthAdjust="spacingAndGlyphs"'), 80)
def rt(x, y, s, txt, c=W, w=600): return t(x, y, s, txt, c, w, x2=HV + ' transform="rotate(90 %g %g)"' % (x, y))      # буквы верхом к верху объектива
def sw(a, b, k="", s=2.0, ya=4.7, yb=12.5):
    q = '<path d="M9.05 %gV7.3H8.35M9.05 %gV9.7H8.35" fill="none" stroke="%s" stroke-width=".2"/>' % (ya - 1.9, yb + 1.7, W)
    return rt(9.75, ya, s, a) + rt(9.75, yb, s, b) + (rt(9.75, 8.5, 1.8, k) if k else "") + q
add("n-sw0", 14, 17, sw("M/A", "M"), 50); add("n-sw1", 14, 17, sw("ON", "OFF", "VR", 2.0, 4.1, 13), 50); add("n-sw2", 14, 17, sw("NORMAL", "ACTIVE", "", 1.62, 4.6, 12.5), 50)
add("n-zoom", 44, 3.4, "".join(t(22 + (a + 29) * 35.5 * math.pi / 180, 2.75, 2.9, s, w=500, x2=HV) for s, a in (("16", 0), ("24", -13), ("35", -26), ("50", -39), ("70", -52), ("85", -58.8))))
add("l-name", 62, 6, t(3, 4.5, 4.4, "35-100", "#b9bbbd", 500, "start", HV + ' textLength="16" lengthAdjust="spacingAndGlyphs"') + t(23.5, 4.45, 3, "0.9m/3.0ft – ∞", "#a4a6a8", 500, "start", HV) + '<g transform="translate(47.5 4.5)" fill="#b9bbbd">' + t(0, 0, 3.9, "L", "#b9bbbd", 700, "start", HV) + t(2.3, 0, 3, "UMIX", "#b9bbbd", 700, "start", HV + ' letter-spacing=".12"') + '</g>')
add("l-zoom", 40, 2.8, "".join(t(x, 2.35, 2.5, n, "#c5c7c9", 500, x2=HV) for n, x in (("100", 5), ("70", 16), ("50", 26), ("35", 34))))
add("l-idx", 1, 2.4, '<rect x=".28" y=".2" width=".44" height="2" fill="#c5c7c9"/>')
add("l-ring", 44, 44, arc(18.6, 22, "LUMIX", 2.9, 0, w=600, x2=HV + ' letter-spacing=".12"') + arc(18.6, 22, "G VARIO 1:4.0-5.6/35-100 ASPH.  ∅46  MEGA O.I.S.", 2.1, 180, w=500, x2=HV + ' letter-spacing=".12"'), 40)
add("o-ad", 30, 3.4, t(15, 2.55, 2.3, "4/3 – MICRO 4/3", w=500, x2=HV + ' letter-spacing=".14"')); add("o-rear", 27, 3, t(13.5, 2.35, 2.35, "0.38m/1.3ft – ∞", "#9a9c9e", 500, x2=HV + ' letter-spacing=".1"'))
add("o-zoom", 42, 3.4, "".join(t(x, 2.75, 2.9, s, "#c2c4c6", 500, x2=HV) for s, x in (("14", 4.6), ("18", 11.4), ("25", 25), ("35", 34), ("45", 40))))
add("o-plate", 40.2, 10.4, '<rect x="1.1" y="1.1" width="21.6" height="8.2" rx=".9" fill="#141517"/><path d="M1.5 5.35H22.3V8.4a.55 .55 0 0 1 -.55 .55H2.05a.55 .55 0 0 1 -.55 -.55Z" fill="#c9ccce"/>' + t(11.9, 4.55, 3.1, "OLYMPUS", "#d3d6d8", 800, x2=HV + ' textLength="19.4" lengthAdjust="spacingAndGlyphs"') + t(11.9, 8.5, 3.2, "DIGITAL", "#141517", 700, x2=HV + ' font-style="italic" textLength="18.6" lengthAdjust="spacingAndGlyphs"') + t(31.4, 4.9, 3.3, "14-45mm", "#141517", 600, x2=HV) + t(31.4, 8.4, 2.5, "1:3.5-5.6", "#141517", 600, x2=HV))
add("o-idx", 1.4, 1.6, '<rect x=".45" y="0" width=".5" height="1.6" fill="#c2c4c6"/>', 60)
add("o-ring", 57, 57, arc(25.2, 28.5, "ZUIKO DIGITAL  14–45mm  1:3.5–5.6", 2.5, 0, "#c9cbcd", 500, x2=HV + ' letter-spacing=".2"') + arc(25.2, 28.5, "OLYMPUS", 2.7, -118, "#c9cbcd", 600, x2=HV + ' letter-spacing=".2"') + arc(25.2, 28.5, "∅58", 2.5, 112, "#c9cbcd", 500, x2=HV), 32)
# ---- голова Zifon YT-1500 Pro: передняя панель (72 × 22 мм), бок с USB-C (33 × 20), уровни, цифры индикатора
OR = "#f07a34"; ln = lambda d, s, c=OR: '<path d="%s" fill="none" stroke="%s" stroke-width="%g" stroke-linejoin="round"/>' % (d, c, s)
def zif(x, y, h):
    k = h / 3.2; P = lambda d, s: '<g transform="translate(%g %g) scale(%g)">%s</g>' % (x, y, k, ln(d, s))
    return P("M.1 .28H2.45L.18 2.92H2.6", .56) + P("M3.05 0V3.2", .5) + P("M4.15 3.2V.28H6.1M4.7 1.62H5.5", .5) + P("M6.75 .8H8.2Q8.75 .8 8.75 1.35V2.65Q8.75 3.0 8.2 3.0H7.05Q6.55 3.0 6.55 2.55V1.3Q6.55 .8 7.0 .8Z", .28) + P("M9.6 3.2V.8H11.2Q11.95 .8 11.95 1.55V3.2", .28) + '<circle cx="%g" cy="%g" r="%g" fill="none" stroke="%s" stroke-width="%g"/>' % (x + 13.55 * k, y + .55 * k, .82 * k, OR, .16 * k) + t(x + 13.55 * k, y + .95 * k, 1.1 * k, "R", OR, 700)
def z_front():
    X, Y = lambda u: u + 34, lambda w: 40 - w; c = lambda u, w, r, s: '<circle cx="%g" cy="%g" r="%g" fill="none" stroke="%s" stroke-width="%g"/>' % (X(u), Y(w), r, OR, s)
    o = zif(X(-30), Y(32.7), 3.2) + c(-8.9, 30.8, 4.1, .32) + ln("M%g %gA2.75 2.75 0 1 0 %g %g" % (X(-8.9) - 1.45, Y(30.8) - 2.34, X(-8.9) + 1.45, Y(30.8) - 2.34), .32) + ln("M%g %gV%g" % (X(-8.9), Y(34.0), Y(30.9)), .32)
    for u, s in ((2.2, "M%g %gH%g" % (X(1.25), Y(28.6), X(3.15))), (13.0, "M%g %gH%gM%g %gV%g" % (X(11.65), Y(28.5), X(14.35), X(13), Y(29.8), Y(27.2)))): o += c(u, 30.8, 4.1, .3) + t(X(u), Y(30.9), 3.05, "CH", OR, 400, x2=' font-family="Helvetica Neue"') + ln(s, .52)
    return o + '<rect x="%g" y="%g" width="15.6" height="8.5" rx="1.1" fill="#0b0b0d" stroke="%s" stroke-width=".6"/>' % (X(20.0), Y(35.1), OR) + '<text x="%g" y="%g" font-size="3.35" font-weight="400" fill="%s" textLength="51" lengthAdjust="spacingAndGlyphs" font-family="Helvetica Neue">YT-1500pro REMOTE PAN TILT</text>' % (X(-21.7), Y(21.15), OR)
add("z-front", 72, 22, z_front(), 40)
def seg7(x, y, s, d):      # цифра 3,0 × 5,2 мм из семи сегментов
    h = lambda a, b: "M%g %gl.32 -.32H%gl.32 .32l-.32 .32H%gZ" % (x + a + .1, y + b, x + a + 2.0, x + a + .42); v = lambda a, b: "M%g %gl.32 .32V%gl-.32 .32l-.32 -.32V%gZ" % (x + a, y + b + .1, y + b + 2.05, y + b + .42)
    q = {"a": h(.3, .32), "g": h(.3, 2.62), "d": h(.3, 4.92), "f": v(.3, .32), "b": v(2.72, .32), "e": v(.3, 2.62), "c": v(2.72, 2.62)}
    return "".join('<path d="%s" fill="%s"/>' % (q[k], s) for k in {"0": "abcdef", "8": "abcdefg", "1": "bc", "2": "abged"}[d])
add("z-led", 14.4, 7.4, "".join(seg7(1.3 + i * 4.1, 1.1, "#ffffff", c) for i, c in enumerate("000")), 70)
def z_side():
    X, Y = lambda v: v + 37, lambda w: 38 - w; o = ln("M%g .15Q%g .3 %g 2.4V%gQ%g %g %g %g" % (X(-7.0), X(-3.2), X(-3.2), Y(22.2), X(-3.2), Y(19.8), X(-6.2), Y(19.6)), .16, "#0a0a0b")
    o += t(X(-20.7), Y(33.55), 2.15, "DCIN5V2A", OR, 400, x2=' textLength="11" lengthAdjust="spacingAndGlyphs"') + '<rect x="%g" y="%g" width="10.6" height="4.9" rx="2.4" fill="none" stroke="%s" stroke-width=".42"/>' % (X(-21.6) - 5.3, Y(28.9) - 2.45, OR) + '<circle cx="%g" cy="%g" r="1.3" fill="none" stroke="%s" stroke-width=".5"/>' % (X(-33.8), Y(28.6), OR)
    ce = lambda x, y, e: ln("M%g %gA1.12 1.12 0 1 0 %g %g" % (x + 1.0, y - 1.0, x + 1.0, y + 1.0) + ("M%g %gH%g" % (x - 1.05, y, x + .8) if e else ""), .36)
    o += ce(X(-33.6), Y(24.3), 0) + ce(X(-31.4), Y(24.3), 1) + ln("M%g %gV%gM%g %gH%gM%g %gH%g" % (X(-27.9), Y(23.2), Y(25.5), X(-27.9), Y(25.4), X(-26.3), X(-27.9), Y(24.4), X(-26.5)), .36) + ln("M%g %gA1.05 1.05 0 1 0 %g %g" % (X(-24.5), Y(25.0), X(-24.5), Y(23.5)), .36)
    o += '<ellipse cx="%g" cy="%g" rx="3" ry="1.6" fill="%s"/>' % (X(-19.35), Y(24.3), OR) + t(X(-19.35), Y(23.62), 1.85, "RoHS", "#1a1b1d", 600) + t(X(-12.4), Y(24.45), 1.75, "UK", OR, 800) + t(X(-12.4), Y(22.85), 1.75, "CA", OR, 800)
    o += ln("M%g %gH%gM%g %gL%g %gH%gL%g %gM%g %gL%g %gM%g %gL%g %gM%g %gH%g" % (X(-8.1), Y(25.4), X(-6.0), X(-7.9), Y(25.3), X(-7.7), Y(23.5), X(-6.4), X(-6.2), Y(25.3), X(-8.4), Y(25.8), X(-5.7), Y(23.2), X(-5.7), Y(25.8), X(-8.4), Y(23.2), X(-8.2), Y(22.7), X(-5.9)), .22)
    return o + t(X(-20.3), Y(20.35), 1.95, "MADE IN CHINA", OR, 400, x2=' textLength="18.5" lengthAdjust="spacingAndGlyphs"')
add("z-side", 33, 20, z_side(), 60)
def z_bub(): return '<defs><radialGradient id="g" cx=".42" cy=".36" r=".75"><stop offset="0" stop-color="#d9f07a"/><stop offset=".6" stop-color="#b3dc3e"/><stop offset="1" stop-color="#7fae1f"/></radialGradient><radialGradient id="b" cx=".4" cy=".35" r=".7"><stop offset="0" stop-color="#f7ffd8"/><stop offset=".7" stop-color="#d3ee86"/><stop offset="1" stop-color="#8fbb30"/></radialGradient></defs><circle cx="5" cy="5" r="4.9" fill="url(#g)"/><circle cx="5" cy="5" r="2.35" fill="none" stroke="#22310a" stroke-width=".2"/><circle cx="5.35" cy="4.7" r="1.6" fill="url(#b)" stroke="#5f8a17" stroke-width=".14"/>'
add("z-bub", 10, 10, z_bub(), 60)
# экран камеры: интерфейс поверх условной сцены (лучи прожекторов, без людей)
def lcd(w=111.0, h=62.4):
    o = '<defs><radialGradient id="g" cx=".5" cy=".42" r=".75"><stop offset="0" stop-color="#7a4a2a"/><stop offset=".45" stop-color="#3a2030"/><stop offset="1" stop-color="#0a0a16"/></radialGradient><linearGradient id="b" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffe2a8" stop-opacity=".85"/><stop offset="1" stop-color="#ffb35a" stop-opacity="0"/></linearGradient><linearGradient id="c" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#9ab8ff" stop-opacity=".8"/><stop offset="1" stop-color="#5a7bff" stop-opacity="0"/></linearGradient><filter id="f"><feGaussianBlur stdDeviation=".7"/></filter><filter id="k"><feGaussianBlur stdDeviation="1.6"/></filter></defs><rect width="%g" height="%g" fill="url(#g)"/>' % (w, h)
    for x, a, c in ((14, 16, "b"), (30, 9, "c"), (46, 3, "b"), (65, -3, "b"), (81, -9, "c"), (97, -16, "b")): o += '<path d="M%g 2L%g 47H%gZ" fill="url(#%s)" filter="url(#k)"/><circle cx="%g" cy="3" r="1.1" fill="#fff8e6" filter="url(#f)"/>' % (x, x + a - 7, x + a + 7, c, x)
    o += '<path d="M0 44L18 41H93L111 44V62.4H0Z" fill="#120d12"/><path d="M0 44L18 41H93L111 44" fill="none" stroke="#c98a4a" stroke-width=".35" opacity=".7"/>'
    o += '<g fill="#0b080c"><rect x="50.5" y="28" width="10" height="17" rx=".6"/><path d="M49.5 26.5H61.5L60.5 29H50.5Z"/><path d="M57 26.5L59.4 22.6L59.9 22.9L58 26.5Z"/><rect x="24" y="35" width="1" height="12"/><rect x="21" y="34" width="7" height=".9"/><rect x="80" y="30" width="11" height="13" rx=".7"/><circle cx="85.5" cy="34" r="2.1" fill="#1d171d"/><circle cx="85.5" cy="39.4" r="2.7" fill="#1d171d"/></g>'
    f = lambda x, a, b, c="#f1f1f1": t(x, 3.4, 1.5, a, "#c9c9c9", 500, "start", ' letter-spacing=".08"') + t(x, 6.1, 2.35, b, c, 600, "start")
    o += f(10, "FPS", "30") + f(22, "SHUTTER", "180°") + f(35, "IRIS", "f4.5") + f(72.5, "ISO", "800") + f(81, "WB", "3200K") + f(91, "TINT", "0") + t(56, 5.6, 4.2, "00:12:47:05", "#f1f1f1", 600, x2=' letter-spacing=".1"')
    o += '<g fill="none" stroke="#f1f1f1" stroke-width=".28"><path d="M3 2.6V1.9H4M6 1.9H7V2.6M7 5.1V5.8H6M4 5.8H3V5.1"/><rect x="98.5" y="2.3" width="4.6" height="2.9" rx=".5"/><path d="M106 2.4H109.4M106 3.8H109.4M106 5.2H109.4"/></g><rect x="98.9" y="2.7" width="3.3" height="2.1" fill="#f1f1f1"/><circle cx="35.5" cy="56" r="2.9" fill="none" stroke="#f1f1f1" stroke-width=".3"/><circle cx="35.5" cy="56" r="1.45" fill="#e8322e"/>'
    o += '<rect x="2.6" y="51.6" width="19.5" height="8" fill="#000" opacity=".45"/><path d="M3 59.3L4 57L5.4 54.2L7 55.6L9 57.2L11 56.2L13 57.6L15.4 58.2L18 57.9L21.6 59.3Z" fill="#c9c9c9" opacity=".75"/>'
    for i, (a, b, c) in enumerate((("1  CFast", "1:42:10", .22), ("2  SD", "No Card", 0), ("3  USB-C", "3:55:40", .12))): x = 45 + i * 12.6; o += t(x, 53.2, 1.6, a, "#e3e3e3", 500, "start") + '<rect x="%g" y="54.2" width="9" height=".9" rx=".45" fill="#777"/><rect x="%g" y="54.2" width="%g" height=".9" rx=".45" fill="#f1f1f1"/>' % (x, x, 9 * c) + t(x, 58, 2.1, b, "#f1f1f1", 600, "start")
    for i, k in ((0, .62), (1, .56)): y = 53.6 + i * 2.2; o += '<rect x="87.5" y="%g" width="20.5" height="1.35" fill="#1c4a22"/><rect x="87.5" y="%g" width="%g" height="1.35" fill="#37d14a"/><rect x="101" y="%g" width="4" height="1.35" fill="#7a6a1c"/><rect x="105" y="%g" width="3" height="1.35" fill="#6a1f20"/>' % (y, y, 20.5 * k, y, y)
    return o
add("c-lcd", 111.0, 62.4, lcd(), 16)
# матрица: рамка с золотыми выводами и переливающееся поле
add("c-sensor", 26, 20, '<defs><linearGradient id="a" x1="0" y1="0" x2="1" y2=".25"><stop offset="0" stop-color="#3a2230"/><stop offset=".35" stop-color="#4a2a2e"/><stop offset=".62" stop-color="#26382c"/><stop offset="1" stop-color="#2f4a2f"/></linearGradient></defs><rect x="1" y=".6" width="24" height="18.8" fill="#101013"/><rect x="2.7" y="2.9" width="20.6" height="14.6" fill="#15151a" stroke="#7a6a3a" stroke-width=".12"/><rect x="2.9" y="3.1" width="20.2" height="14.2" fill="url(#a)"/>' + "".join('<rect x="%.2f" y="%g" width=".12" height=".55" fill="#d9b45a"/>' % (3.2 + i * .3, y) for i in range(66) for y in (1.5, 18.2)) , 40)
if __name__ == "__main__":
    from chrome import *
    ch = Chrome(); pg = Page(ch, w=800, h=600); pg.call("Emulation.setDefaultBackgroundColorOverride", color=dict(r=0, g=0, b=0, a=0)); os.makedirs(H + "/../tex", exist_ok=True); n = 0
    for k, (w, h, z, x) in A.items():
        if len(sys.argv) > 1 and not any(k.startswith(a) for a in sys.argv[1:]): continue
        f = pathlib.Path(ch.dir) / "a.html"; f.write_text('<!doctype html><meta charset=utf-8><style>html,body{margin:0;background:transparent}svg{display:block}text{font-family:"Avenir Next",Helvetica,Arial,sans-serif}</style><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %g %g" width="%d" height="%d">%s</svg>' % (w, h, round(w * z), round(h * z), x), encoding="utf-8")
        pg.call("Emulation.setDeviceMetricsOverride", width=round(w * z), height=round(h * z), deviceScaleFactor=1, mobile=False); pg.go("file://%s" % f); time.sleep(.12); pg.shot("%s/../tex/%s.png" % (H, k)); n += 1
    pg.close(); ch.close(); print("рисунков:", n)
