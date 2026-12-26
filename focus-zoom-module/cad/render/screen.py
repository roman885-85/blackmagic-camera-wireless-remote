# Экран блока FZ-1 — те же строки, шрифт 5×7 и полосы, что в firmware/FZ1/ui.cpp и oled.cpp (21 × 8 знаков, 128 × 64 точки)
import os, re
FW = os.environ.get("FZ_FW", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "firmware", "FZ1"))
_t = open(os.path.join(FW, "oled.cpp"), encoding="utf-8").read(); _b = _t[_t.index("FONT[] PROGMEM = {"):]; _b = _b[:_b.index("};")]
FONT = [int(x, 16) for x in re.findall(r"0x([0-9A-Fa-f]{2})", re.sub(r"//.*", "", _b))]
CYR = [int(x) for x in re.search(r"CYR\[32\] PROGMEM = \{([^}]*)\}", _t).group(1).split(",")]


def glyph(c):
    o = ord(c)
    if c in "\x01\x02\x03": return 84 + o
    if 97 <= o <= 122: o -= 32
    if 0x20 <= o <= 0x5F: return o - 0x20
    if 0x410 <= o <= 0x42F: return CYR[o - 0x410]
    if 0x430 <= o <= 0x44F: return CYR[o - 0x430]
    if c in "ІіЇїЄєҐґ": return {"І": 41, "Ї": 89, "Є": 88, "Ґ": 65}[c.upper()]          # как glyphOf() в oled.cpp
    return 31


def screen(rows):
    """rows — 8 строк: 'текст', ('текст', 'справа'), ('inv', 'текст', 'справа'), ('bar', 0…10000) или [(столбец, текст, инверсия)…] → 64 × 128 (0/1)"""
    px = [[0] * 128 for _ in range(64)]
    for r, q in enumerate(rows):
        if isinstance(q, tuple) and q[0] == "bar":
            f = q[1] * 122 // 10000
            for x in range(128):
                b = 0 if x < 2 or x > 125 else 0x7E if x in (2, 125) or x - 3 < f else 0x42
                for y in range(8): px[r * 8 + y][x] = b >> y & 1
            continue
        inv = isinstance(q, tuple) and q[0] == "inv"; cells = [(" ", inv)] * 21
        if isinstance(q, str): q = [(0, q, False)]
        elif isinstance(q, tuple): q = [(0, q[1 if inv else 0], inv)] + ([(21 - len(q[-1]), q[-1], inv)] if len(q) > (2 if inv else 1) else [])
        for c, s, i in q:
            for k, ch in enumerate(s):
                if c + k < 21: cells[c + k] = (ch, i)
        for k, (ch, i) in enumerate(cells):
            g = glyph(ch) * 5
            for x in range(6):
                b = FONT[g + x] if x < 5 else 0
                if i: b = ~b & 255
                for y in range(8): px[r * 8 + y][k * 6 + x] = b >> y & 1
    return px


MAIN = [[(0, "FZ-1", 0), (5, "РАДІО", 1), (16, "12.1В", 0)], [(0, "\x01ФОКУС", 0), (16, "42.5%", 0)], ("bar", 4250), "", [(1, "ЗУМ", 0), (16, "18.0%", 0)], ("bar", 1800), "КРОК РУЧКИ: СЕРЕДНІЙ", "ОК-МЕНЮ  НАЗАД-СТОП"]
MOVE = [[(0, "FZ-1", 0), (5, "РАДІО", 1), (16, "12.1В", 0)], [(1, "ФОКУС", 0), (16, "42.5%", 0)], ("bar", 4250), "", [(0, "\x01ЗУМ", 0), (12, "\x03", 0), (16, "63.7%", 0)], ("bar", 6370), "КРОК РУЧКИ: ВЕЛИКИЙ", "ОК-МЕНЮ  НАЗАД-СТОП"]
NOLIM = [[(0, "FZ-1", 0), (5, "РАДІО", 1), (16, "12.1В", 0)], [(0, "\x01ФОКУС", 0), (19, "+0", 0)], " МЕЖІ НЕ ЗАДАНО", "", [(1, "ЗУМ", 0), (19, "+0", 0)], " МЕЖІ НЕ ЗАДАНО", "КРОК РУЧКИ: СЕРЕДНІЙ", "ОК-МЕНЮ  НАЗАД-СТОП"]
USB = [[(0, "FZ-1", 0), (5, "БЕЗ РАДІО", 0), (18, "USB", 0)], [(0, "\x01ФОКУС", 0), (19, "+0", 0)], " МЕЖІ НЕ ЗАДАНО", "", [(1, "ЗУМ", 0), (19, "+0", 0)], " МЕЖІ НЕ ЗАДАНО", "НЕМАЄ ЖИВЛЕННЯ 9-12 В", "ОК-МЕНЮ  НАЗАД-СТОП"]
MENU1 = [("inv", "МЕНЮ"), ("inv", "МЕЖІ ФОКУСА"), "МЕЖІ ЗУМУ", ("ФОКУС НАПРЯМОК", "ПРЯМ."), ("ЗУМ НАПРЯМОК", "ПРЯМ."), ("ФОКУС ШВИДКІСТЬ", "500"), ("ЗУМ ШВИДКІСТЬ", "500"), ("ФОКУС СТРУМ", "124МА")]
MENU2 = [("inv", "МЕНЮ"), ("ЗУМ СТРУМ", "124МА"), ("РОЗГІН", "1500"), ("КРОК РУЧКИ", "СЕРЕДНІЙ"), ("РУЧКА НАПРЯМОК", "ПРЯМ."), ("РАДІО КАНАЛ", "10"), ("inv", "РАДІО ШВИДКІСТЬ", "250К"), ("ЯСКРАВІСТЬ", "7")]
MENU3 = [("inv", "МЕНЮ"), ("ЯСКРАВІСТЬ", "7"), ("ЕКРАН ПОВОРОТ", "НІ"), ("МОВА / LANGUAGE", "УКР"), "ПОЗИЦІЯ ПРАВИЛЬНА", "ІНФО", "СКИНУТИ НАЛАШТУВАННЯ", ("inv", "ВИХІД")]
LIM1 = [("inv", "МЕЖІ ФОКУСА"), "", "1. ОДИН КРАЙ", "ВЕДІТЬ КІЛЬЦЕ РУЧКОЮ", "ДО КРАЮ, НЕ ВПРИТУЛ", ("ПОЗИЦІЯ", "-312"), "ОК - ЗАПАМ'ЯТАТИ", "НАЗАД - СКАСУВАТИ"]
LIM2 = [("inv", "МЕЖІ ФОКУСА"), "", "2. ДРУГИЙ КРАЙ", "ВЕДІТЬ КІЛЬЦЕ РУЧКОЮ", "ДО КРАЮ, НЕ ВПРИТУЛ", ("ПОЗИЦІЯ", "+2874"), "ОК - ЗАПАМ'ЯТАТИ", "НАЗАД - СКАСУВАТИ"]
INFO = [("inv", "ІНФО"), "ПРОШИВКА FZ-1 V2", "ЖИВЛЕННЯ 12.1В", ("ДРАЙВЕР ЗУМУ:", "ОК"), ("ДРАЙВЕР ФОКУСА:", "ОК"), "РАДІО К10 250К", "АДР 425A4F4F4D", ("ПАКЕТІВ 1284", "V2")]
if os.environ.get("FZ_LANG") == "en":                                          # те же экраны, когда в меню «МОВА / LANGUAGE» выбрано ENG
    MAIN = [[(0, "FZ-1", 0), (5, "RADIO", 1), (16, "12.1V", 0)], [(0, "\x01FOCUS", 0), (16, "42.5%", 0)], ("bar", 4250), "", [(1, "ZOOM", 0), (16, "18.0%", 0)], ("bar", 1800), "KNOB STEP: MEDIUM", "OK-MENU  BACK-STOP"]
    MOVE = [[(0, "FZ-1", 0), (5, "RADIO", 1), (16, "12.1V", 0)], [(1, "FOCUS", 0), (16, "42.5%", 0)], ("bar", 4250), "", [(0, "\x01ZOOM", 0), (12, "\x03", 0), (16, "63.7%", 0)], ("bar", 6370), "KNOB STEP: COARSE", "OK-MENU  BACK-STOP"]
    NOLIM = [[(0, "FZ-1", 0), (5, "RADIO", 1), (16, "12.1V", 0)], [(0, "\x01FOCUS", 0), (19, "+0", 0)], " LIMITS NOT SET", "", [(1, "ZOOM", 0), (19, "+0", 0)], " LIMITS NOT SET", "KNOB STEP: MEDIUM", "OK-MENU  BACK-STOP"]
    USB = [[(0, "FZ-1", 0), (5, "NO RADIO", 0), (18, "USB", 0)], [(0, "\x01FOCUS", 0), (19, "+0", 0)], " LIMITS NOT SET", "", [(1, "ZOOM", 0), (19, "+0", 0)], " LIMITS NOT SET", "NO 9-12 V POWER", "OK-MENU  BACK-STOP"]
    MENU1 = [("inv", "MENU"), ("inv", "FOCUS LIMITS"), "ZOOM LIMITS", ("FOCUS DIRECTION", "FWD"), ("ZOOM DIRECTION", "FWD"), ("FOCUS SPEED", "500"), ("ZOOM SPEED", "500"), ("FOCUS CURRENT", "124MA")]
    MENU2 = [("inv", "MENU"), ("ZOOM CURRENT", "124MA"), ("ACCELERATION", "1500"), ("KNOB STEP", "MEDIUM"), ("KNOB DIRECTION", "FWD"), ("RADIO CHANNEL", "10"), ("inv", "RADIO RATE", "250K"), ("BRIGHTNESS", "7")]
    MENU3 = [("inv", "MENU"), ("BRIGHTNESS", "7"), ("SCREEN ROTATION", "NO"), ("МОВА / LANGUAGE", "ENG"), "POSITION IS CORRECT", "INFO", "RESET SETTINGS", ("inv", "EXIT")]
    LIM1 = [("inv", "FOCUS LIMITS"), "", "1. ONE END", "TURN RING WITH KNOB", "TO JUST BEFORE STOP", ("POSITION", "-312"), "OK - SAVE", "BACK - CANCEL"]
    LIM2 = [("inv", "FOCUS LIMITS"), "", "2. OTHER END", "TURN RING WITH KNOB", "TO JUST BEFORE STOP", ("POSITION", "+2874"), "OK - SAVE", "BACK - CANCEL"]
    INFO = [("inv", "INFO"), "FIRMWARE FZ-1 V2", "POWER 12.1V", ("ZOOM DRIVER:", "OK"), ("FOCUS DRIVER:", "OK"), "RADIO CH10 250K", "ADR 425A4F4F4D", ("PACKETS 1284", "V2")]


def svg(rows, w=256, bg="#05070c", fg="#cfe9ff"):
    px = screen(rows); o = []
    for y, l in enumerate(px):
        x = 0
        while x < 128:
            if l[x]:
                n = x
                while n < 128 and l[n]: n += 1
                o.append("M%d %dh%dv.9h-%dz" % (x, y, n - x, n - x)); x = n
            else: x += 1
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="-4 -4 136 72" width="%g" style="background:%s;border-radius:4px"><path d="%s" fill="%s"/></svg>' % (w, bg, "".join(o), fg)
