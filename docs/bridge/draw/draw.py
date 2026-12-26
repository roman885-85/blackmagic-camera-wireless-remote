#!/usr/bin/env python3
"""Креслення для інструкції моста: схема зв’язку (укр. / англ.) і світлий варіант схеми підключення радіомодуля.
   python3 draw.py [<wiring-nrf24.svg> <тека pics> <тека pics-en>]   (типово — clients/web/wiring-nrf24.svg, ../pics, ../pics-en; потрібен Google Chrome)"""
import os, pathlib, re, sys, time
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H + "/../../../tools/flash-wizard/test")
from chrome import *
a = sys.argv[1:] or [H + "/../../../clients/web/wiring-nrf24.svg", H + "/../pics", H + "/../pics-en"]; src, uk, en = a[0], pathlib.Path(a[1]), pathlib.Path(a[2])
# ---- радіомодуль: темна схема з вебсторінки → світла, для друку
s = open(src, encoding="utf-8").read()
s = re.sub(r"<!--.*?-->", "", s, flags=re.S)
for a, b in {"#101318": "#ffffff", "#1d2129": "#f3f4f6", "#3a4150": "#9aa1a7", "#2b313d": "#dfe3e7", "#4a5262": "#9aa1a7", "#c9ced8": "#5a636b", "#5d6575": "#9aa1a7", "#8d95a5": "#6b737b",
             "#0b0c0f": "#eceff2", "#1a1c21": "#c9ced3", "#2c3038": "#9aa1a7", "#e9ecf1": "#22272b"}.items(): s = s.replace(a, b)
wiring = s
# ---- схема зв’язку
def chain(L):
    def box(x, y, w, h, t, sub, main=False):
        o = '<rect x="%d" y="%d" width="%d" height="%d" rx="9" fill="%s" stroke="%s" stroke-width="%s"/>' % (x, y, w, h, "#fff5ea" if main else "#f5f6f7", "#ee7f00" if main else "#9aa1a7", 2.4 if main else 1.4)
        o += '<text x="%d" y="%d" font-size="17" font-weight="700" text-anchor="middle">%s</text>' % (x + w / 2, y + 27 + (0 if sub else (h - 40) / 2), t)
        for i, l in enumerate(sub): o += '<text x="%d" y="%d" font-size="12.6" fill="#4a5259" text-anchor="middle">%s</text>' % (x + w / 2, y + 48 + i * 17, l)
        return o
    def link(x1, y1, x2, y2, t, c, sub="", dy=-9, dash=""):
        o = '<path d="M%d %d L%d %d" stroke="%s" stroke-width="3" fill="none" marker-end="url(#a%s)" marker-start="url(#b%s)" %s/>' % (x1, y1, x2, y2, c, c[1:], c[1:], dash)
        mx, my = (x1 + x2) / 2, (y1 + y2) / 2
        o += '<text x="%d" y="%d" font-size="13.4" font-weight="700" fill="%s" text-anchor="middle">%s</text>' % (mx, my + dy, c, t)
        if sub: o += '<text x="%d" y="%d" font-size="12" fill="#4a5259" text-anchor="middle">%s</text>' % (mx, my + dy + 29, sub)
        return o
    def side(x, y, t, c, sub):
        return '<text x="%d" y="%d" font-size="13.4" font-weight="700" fill="%s">%s</text><text x="%d" y="%d" font-size="12" fill="#4a5259">%s</text>' % (x, y, c, t, x, y + 17, sub)
    blue, green, viol, grey = "#1f6fd1", "#2a8f57", "#7a4fc0", "#6b737b"
    mk = "".join('<marker id="a%s" viewBox="0 0 9 9" markerWidth="4.6" markerHeight="4.6" refX="7.5" refY="4.5" orient="auto"><path d="M0 0 L9 4.5 L0 9 z" fill="%s"/></marker><marker id="b%s" viewBox="0 0 9 9" markerWidth="4.6" markerHeight="4.6" refX="1.5" refY="4.5" orient="auto"><path d="M9 0 L0 4.5 L9 9 z" fill="%s"/></marker>' % (c[1:], c, c[1:], c) for c in (blue, green, viol, grey))
    o = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 900 388" font-family="PT Sans, sans-serif" fill="#22272b"><defs>%s</defs><rect width="900" height="388" fill="#fff"/>' % mk
    o += box(20, 122, 200, 86, L["cam"], L["cam2"]) + box(342, 112, 206, 106, L["br"], L["br2"], True)
    o += box(664, 12, 216, 78, L["kc"], L["kc2"]) + box(664, 134, 216, 62, L["pc"], L["pc2"]) + box(664, 226, 216, 62, L["web"], L["web2"])
    o += link(226, 165, 336, 165, "Bluetooth", blue, L["ble"]) + link(554, 165, 658, 165, "Wi-Fi", green) + link(554, 206, 658, 246, "Wi-Fi", green, "", 26)
    o += link(772, 96, 772, 128, "", grey) + '<text x="784" y="117" font-size="12.6" fill="#4a5259">%s</text>' % L["net"]
    o += box(186, 300, 206, 74, L["head"], L["head2"]) + box(428, 300, 206, 74, L["fz"], L["fz2"])
    o += link(404, 224, 318, 294, "", viol) + link(484, 224, 516, 294, "", viol) + side(214, 250, L["nrf"], viol, L["nrf2"])
    o += "</svg>"; return o
UK = dict(cam="Камера", cam2=["Blackmagic Pocket 4K", "та інші з Bluetooth"], br="Міст", br2=["плата ESP32 з екраном,", "стоїть біля камери,", "працює сама й для інших"], pc="Програма BMPCC Control", pc2=["Mac, Windows, Android"], web="Браузер", web2=["http://bmpcc.local"],
          ble="0,5–2 м", head="Поворотна голова", head2=["Zifon YT1500Pro"], fz="Блок FZ-1", fz2=["крутить кільця об’єктива"], nrf="Радіо nRF24", nrf2="потрібен модуль", kc="Пульт Fomako KC608", kc2=["працює через програму", "на комп’ютері"], net="мережа")
EN = dict(cam="Camera", cam2=["Blackmagic Pocket 4K", "and others with Bluetooth"], br="Bridge", br2=["ESP32 board with a screen,", "sits next to the camera,", "works alone or for others"], pc="BMPCC Control app", pc2=["Mac, Windows, Android"], web="Browser", web2=["http://bmpcc.local"],
          ble="0.5–2 m", head="Pan-tilt head", head2=["Zifon YT1500Pro"], fz="FZ-1 box", fz2=["turns the lens rings"], nrf="nRF24 radio", nrf2="needs the module", kc="Fomako KC608 controller", kc2=["works through the app", "on the computer"], net="network")
c = Chrome()
def png(svg, w, h, out):
    f = pathlib.Path(c.dir) / "d.html"; f.write_text("<!doctype html><meta charset=utf-8><style>body{margin:0}svg{display:block;width:%dpx;height:%dpx}</style>%s" % (w, h, svg), encoding="utf-8")
    p = Page(c, w=w, h=h); p.go("file://%s" % f); time.sleep(.6); p.shot(str(out)); print(out)
png(wiring, 1520, 720, uk / "wiring.png")
png(chain(UK), 1800, 776, uk / "chain.png"); png(chain(EN), 1800, 776, en / "chain.png")
c.close()
