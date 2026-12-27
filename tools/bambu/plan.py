# -*- coding: utf-8 -*-
# Що і як друкувати на принтерах Bambu Lab: деталі, їхні налаштування і розкладка по столах.
# Номери й назви деталей FZ-1 — з docs/sborka/parts.py, корпуса моста — з bridge-case/parts.py; тут їх не повторюємо.
import importlib.util, json, os
HERE = os.path.dirname(os.path.abspath(__file__)); B = os.path.abspath(os.path.join(HERE, "../.."))
FZ = os.path.join(B, "focus-zoom-module"); CASE = os.path.join(B, "bridge-case")


def _mod(name, path):
    s = importlib.util.spec_from_file_location(name, path); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); return m


GR, OR = 1, 2                                   # котушка 1 — графіт, 2 — помаранчевий
COLOUR = {GR: ("#33363B", "графіт", "graphite"), OR: ("#F07D00", "помаранчевий", "orange")}
FZS, FZR, BRS, OLD = os.path.join(FZ, "cad/stl"), os.path.join(FZ, "cad/stl/rings"), os.path.join(CASE, "cad/stl"), os.path.join(FZ, "cad/old-rail/stl")


def st(layer, walls, infill, pattern="gyroid", **k):
    d = dict(layer_height="%g" % layer, wall_loops="%d" % walls, sparse_infill_density="%d%%" % infill, sparse_infill_pattern="zig-zag" if infill == 100 else pattern,
             brim_type="no_brim", elefant_foot_compensation="0.1")
    d.update(k); return d


# двоколірні деталі: суцільні шари з обох боків межі кольорів і під нею — інакше тонкий кольоровий шар програма заповнює сіткою
TWO = dict(interface_shells="1", bottom_shell_layers="6")
TOOTH = dict(wall_generator="arachne")           # дрібні зуби й тонкі язички: лінія змінної ширини
SOLID = dict(wall_generator="classic")           # шестерня мотора: з Arachne у зубах лишаються порожнини (друк 26.12.2026; за G-кодом 3,4 % проти 0,1 %)
FOOT = dict(brim_type="outer_only", brim_width="5")          # стоїть на п'ятці, меншій за монету: кайма потрібна з будь-якого пластику
# ключ: (деталь зі списку або None, назва, name, файл STL, колір або [(висота, колір)…] знизу вгору, налаштування)
P = {
    # ---- FZ-1
    "base": ("base", None, None, FZS + "/box-base.stl", GR, st(.2, 4, 40)),
    "lid": ("lid", None, None, FZS + "/box-lid.stl", [(.6, GR), (99, OR)], st(.2, 4, 30, **TWO)),
    "knob-n": ("knob", "накатка", "knurled", FZS + "/box-knob-nakatka.stl", GR, st(.16, 4, 40, **TOOTH)),
    "knob-l": ("knob", "лиска", "D-shaft", FZS + "/box-knob.stl", GR, st(.16, 4, 40, **TOOTH)),
    "button": ("button", None, None, FZS + "/box-button.stl", OR, st(.12, 4, 100, **TOOTH, **FOOT)),
    "cbase": ("cbase", None, None, FZS + "/clamp-base.stl", GR, st(.2, 4, 40)),
    "cjaw": ("cjaw", None, None, FZS + "/clamp-jaw.stl", GR, st(.2, 4, 40)),
    "shoe": ("shoe", None, None, FZS + "/handle-mount.stl", GR, st(.16, 4, 60, **FOOT)),
    "rail": ("rail", None, None, FZS + "/rail.stl", GR, st(.2, 5, 40)),
    "armr": ("armr", None, None, FZS + "/arm-r.stl", GR, st(.2, 5, 50)),
    "arml": ("arml", None, None, FZS + "/arm-l.stl", GR, st(.2, 5, 50)),
    "mbody": ("mbody", None, None, FZS + "/motor-body.stl", GR, st(.2, 4, 40)),
    "mcapz": ("capz", None, None, FZS + "/motor-cap-zoom.stl", [(.6, OR), (99, GR)], st(.2, 3, 25, **TWO)),
    "mcapf": ("capf", None, None, FZS + "/motor-cap-focus.stl", [(.6, OR), (99, GR)], st(.2, 3, 25, **TWO)),
    "pinion": ("pinion", None, None, FZS + "/pinion-28byj48-z18.stl", OR, st(.12, 4, 100, **SOLID)),
    "nz": ("ringz", "Nikon Ø72,5", "Nikon Ø72.5", FZR + "/nikon-zoom-id72.5-z111.stl", GR, st(.16, 4, 40, **TOOTH)),
    "nf": ("ringf", "Nikon Ø72,5", "Nikon Ø72.5", FZR + "/nikon-focus-id72.5-z101.stl", GR, st(.16, 4, 40, **TOOTH)),
    "lz": ("ringz", "Lumix Ø56", "Lumix Ø56", FZR + "/lumix-zoom-id56-z90.stl", GR, st(.16, 4, 40, **TOOTH)),
    "lf": ("ringf", "Lumix Ø56", "Lumix Ø56", FZR + "/lumix-focus-id56-z80.stl", GR, st(.16, 4, 40, **TOOTH)),
    "oz": ("ringz", "Olympus Ø72", "Olympus Ø72", FZR + "/oly-zoom-id72-z100.stl", GR, st(.16, 4, 40, **TOOTH)),
    "of": ("ringf", "Olympus Ø71,5", "Olympus Ø71.5", FZR + "/oly-focus-id71.5-z111.stl", GR, st(.16, 4, 40, **TOOTH)),
    "band": ("band", None, None, FZS + "/uni-band.stl", GR, st(.16, 4, 100, **TOOTH)),
    "spacer": ("spacer", None, None, FZS + "/uni-spacer.stl", GR, st(.16, 4, 100, **TOOTH)),
    "t-mesh": (None, "Пробник зубів", "Tooth test kit", FZS + "/test-mesh-kit.stl", GR, st(.16, 3, 100, **TOOTH)),
    "t-rail": (None, "Проба фланця планки (8)", "Rail (8) flange test", FZS + "/rail-test-flange.stl", GR, st(.2, 4, 30)),
    "t-motor": (None, "Проба корпусу мотора (11)", "Motor housing (11) test", FZS + "/motor-test-slice.stl", GR, st(.2, 4, 40)),
    # ---- старий варіант планки й кронштейнів (cad/old-rail): у планки — підпори лише в пазах (SUPPORT), решта без них
    "o-rail": ("rail", "старий варіант", "old version", OLD + "/old-rail.stl", GR, st(.2, 5, 40, enable_support="1", support_type="normal(manual)", support_on_build_plate_only="0")),
    "o-armr": ("armr", "старий варіант", "old version", OLD + "/old-arm-r.stl", GR, st(.2, 5, 50)),
    "o-arml": ("arml", "старий варіант", "old version", OLD + "/old-arm-l.stl", GR, st(.2, 5, 50)),
    # ---- корпус моста
    "B1": ("B1", None, None, BRS + "/B1-bridge-body.stl", [(.6, GR), (1.0, OR), (99, GR)], st(.2, 4, 40, **TWO)),
    "B2": ("B2", None, None, BRS + "/B2-bridge-lid.stl", OR, st(.2, 5, 50)),
    "B3": ("B3", None, None, BRS + "/B3-cage-template-spacer.stl", GR, st(.2, 4, 100)),
    "B4": ("B4", None, None, BRS + "/B4-cage-bracket.stl", OR, st(.2, 5, 60)),
    "B5": ("B5", None, None, BRS + "/B5-clamp-x2.stl", GR, st(.2, 5, 60)),
    "B6": ("B6", None, None, BRS + "/B6-knob.stl", OR, st(.2, 4, 40)),
    "B7": ("B7", None, None, BRS + "/B7-lid-no-swivel.stl", OR, st(.2, 5, 40)),
}
# кільця-шестерні під інші діаметри: в обох кілець одного об'єктива — однаковий зсув отвору, тому на столі вони парою
OTHER = [("n", "Nikon", "Nikon 16-85", "nikon", 33, [("−1", "71.5", 109, "71.5", 99), ("+1", "73.5", 112, "73.5", 102), ("+2", "74.5", 113, "74.5", 103)]),
         ("l", "Lumix", "Lumix 35-100", "lumix", 28, [("−1", "55", 89, "55", 79), ("+1", "57", 91, "57", 81), ("+2", "58", 93, "58", 83)]),
         ("o", "Olympus", "Olympus 14-45", "oly", 33, [("−1", "71", 99, "70.5", 109), ("+1", "73", 101, "72.5", 112), ("+2", "74", 103, "73.5", 113)])]
RINGS = []
for _k, _n, _full, _f, _d, _v in OTHER:
    for _s, _z, _zt, _fo, _ft in _v:
        for _q, _ref, _kind, _id, _t in (("z", "ringz", "zoom", _z, _zt), ("f", "ringf", "focus", _fo, _ft)): P[_k + _q + _s] = (_ref, "%s Ø%s" % (_n, _id.replace(".", ",")), "%s Ø%s" % (_n, _id), "%s/%s-%s-id%s-z%d.stl" % (FZR, _f, _kind, _id, _t), GR, st(.16, 4, 40, **TOOTH))
        RINGS.append(("Кільця %s, отвір %s мм" % (_full, _s), "Rings for %s, bore %s mm" % (_full, _s), [(_k + "z" + _s, -_d, -_d), (_k + "f" + _s, _d, _d)], None))
# виріб: (назва, name, [стіл: (назва, name, [(деталь, x, y)…], місце вежі або None)…]); x, y — центр деталі, мм від центра розкладки; на одному столі всі деталі — одного кольору або з однаковою зміною кольорів
SETS = {
    "FZ-1_usi-detali": ("FZ-1 — усі деталі", "FZ-1 — all parts", [
        ("Кришка блока", "Box lid", [("lid", 0, -24)], (-20, 14)),
        ("Кришки моторів", "Motor covers", [("mcapz", -28, -18), ("mcapf", 28, -18)], (-20, 14)),
        ("Основа блока і хомут", "Box base and clamp", [("base", 0, -24), ("cbase", -28, 28), ("cjaw", 28, 28)], None),
        ("Планка і кронштейни", "Rail and brackets", [("rail", -29, 0), ("armr", 58.5, -37), ("arml", 58.5, 37)], None),
        ("Корпуси моторів", "Motor housings", [("mbody", -28, 0), ("mbody", 28, 0)], None),
        ("Ручка енкодера (дві на вибір) і башмак", "Encoder knob (two to choose from) and shoe", [("knob-n", -30, 0), ("knob-l", -8, 0), ("shoe", 26, 0)], None),
        ("Штовхачі й шестерні моторів", "Plungers and motor pinions", [("button", -39, 0), ("button", -20, 0), ("pinion", 7, 0), ("pinion", 35, 0)], None),
        ("Кільця Nikon 16-85", "Rings for Nikon 16-85", [("nz", -32, -32), ("nf", 32, 32)], None),
        ("Кільця Lumix 35-100", "Rings for Lumix 35-100", [("lz", -27, -27), ("lf", 27, 27)], None),
        ("Кільця Olympus 14-45", "Rings for Olympus 14-45", [("oz", -32, -32), ("of", 32, 32)], None),
        ("Кільця UNI", "UNI rings", [("band", -36.5, -36.5), ("spacer", -36.5, -36.5), ("band", 36.5, 36.5)], None),
    ]),
    "FZ-1_inshi-kiltsia": ("FZ-1 — кільця під інші діаметри", "FZ-1 — rings for other diameters", RINGS),
    "FZ-1_probni-detali": ("FZ-1 — пробні деталі", "FZ-1 — test pieces", [
        ("Пробник зубів", "Tooth test kit", [("t-mesh", 0, 0)], None),
        ("Проби планки й корпусу мотора", "Rail and motor housing tests", [("t-rail", 0, -25), ("t-motor", 0, 30)], None),
    ]),
    "FZ-1_staryi-variant": ("FZ-1 — старий варіант планки й кронштейнів", "FZ-1 — old version of the rail and brackets", [
        ("Стара планка (підпори в пазах) і кронштейни", "Old rail (supports in the slots) and brackets", [("o-rail", -29, 0), ("o-armr", 58.5, -37), ("o-arml", 58.5, 37)], None),
    ]),
    "Korpus-mosta_usi-detali": ("Корпус моста — усі деталі", "Bridge case — all parts", [
        ("Шаблон-прокладка — друкувати першою", "Template spacer — print first", [("B3", 0, 0)], None),
        ("Корпус", "Body", [("B1", 0, -26)], (-20, 18)),
        ("Кришка з шийкою, кронштейн, ручка", "Lid with neck, bracket, knob", [("B2", 0, -32), ("B4", -36, 32), ("B6", 22, 32)], None),
        ("Затискачі", "Clamps", [("B5", -20, 0), ("B5", 20, 0)], None),
        ("Кришка без повороту — замість B2, B4, B5, B6", "Lid without swivel — instead of B2, B4, B5, B6", [("B7", 0, 0)], None),
    ]),
}


def seq(items):
    """кольори стола знизу вгору: [графіт], [помаранчевий], [графіт, помаранчевий]…"""
    s = {tuple(c for _, c in P[it[0]][4]) if isinstance(P[it[0]][4], list) else (P[it[0]][4],) for it in items}; assert len(s) == 1, items; return s.pop()


def two(items): return len(seq(items)) > 1                       # на столі двоколірні деталі


# Як друкувати. Програма мусить знати рівно стільки котушок, скільки їх стоїть у принтері: зайва в проєкті — і друк не відправити.
#   one   — одна котушка, один колір: головні файли, лежать просто в теці принтера
#   pause — одна котушка за раз, два кольори: принтер сам стає на паузу, пластик міняють руками
#   ams   — дві котушки в AMS
# Файли з двома кольорами — в окремій теці (SUB), щоб не відкрити їх помилково.
SUB = "2-kolory"; FILES, MODE = {}, {}
for _k in ("FZ-1_usi-detali", "FZ-1_inshi-kiltsia", "FZ-1_probni-detali", "FZ-1_staryi-variant", "Korpus-mosta_usi-detali"):
    _t, _e, _p = SETS[_k]; _w = _k.endswith("_usi-detali"); _c = [(a, b, [(q[0], q[1], 0) for q in c] if two(c) else c, None) for a, b, c, _ in _p]      # без вежі деталь стоїть посередині стола
    _n = _k + ("_bez-AMS" if _w else ""); FILES[_n] = (_t + (" · одна котушка, без AMS" if _w else ""), _e + (" · one spool, no AMS" if _w else ""), _c); MODE[_n] = "one"
for _k in ("FZ-1_usi-detali", "Korpus-mosta_usi-detali"):
    _t, _e, _p = SETS[_k]; _n = _k + "_bez-AMS_2-kolory"; MODE[_n] = "pause"
    FILES[_n] = (_t + " · два кольори без AMS, з паузою", _e + " · two colours without AMS, with a pause", [(a + " · " + " → ".join(COLOUR[i][1] for i in seq(c)), b + " · " + " → ".join(COLOUR[i][2] for i in seq(c)), d, None) for (a, b, c, _), (_, _, d, _) in zip(_p, FILES[_k + "_bez-AMS"][2])])
    FILES[_k + "_AMS"] = (_t + " · два кольори, AMS", _e + " · two colours, AMS", [(a + (" (2 кольори)" if two(c) else ""), b + (" (2 colours)" if two(c) else ""), c, d) for a, b, c, d in _p]); MODE[_k + "_AMS"] = "ams"


def sub(f): return "" if MODE[f] == "one" else SUB               # тека файлу всередині теки принтера


def colours(f): return [GR, OR] if MODE[f] == "ams" else [GR]     # котушки проєкту


def pic(f, i):
    """з якого файлу картинка стола i файлу f: своя — лише коли стіл виглядає інакше, ніж у файлі AMS (один колір замість двох або без вежі)"""
    a = f.replace("_bez-AMS_2-kolory", "_AMS").replace("_bez-AMS", "_AMS"); c = seq(FILES[f][2][i][2]); return a if len(c) == 1 and (MODE[f] == "pause" or c == (GR,)) else f


# де дозволено підпори: блоки (x0, y0, z0, x1, y1, z1) в осях STL деталі — «support enforcer», решта деталі друкується без них
SUPPORT = {"o-rail": [(-15.4, 6.4, 2.6, -8, 110, 11.4), (8, 6.4, 2.6, 15.4, 110, 11.4)]}
# Пластики. PETG — основний; для решти змінюється лише те, чого вимагає пластик:
#   scale  — масштаб деталей по X і Y: ABS та ASA, остигаючи, сідають приблизно на пів відсотка. Поправка в самій деталі, а не в налаштуваннях котушки: коли в програмі обирають свій пластик, поле «Усадка» стає 100 % і поправка зникла б
#   spread — у скільки разів розсунути деталі на столі, щоб кайми не зійшлися
#   hot    — ABS та ASA: стінки, заповнення, кайма й швидкості — за профілем, яким 26.12.2026 на X1 Carbon без відривів надруковано корпус мотора, планку, кронштейни й шестерню (own/X1C-ABS.json)
PLASTIC = {
    "PETG": dict(scale=1.0, spread=1.0, hot=False),
    "ABS": dict(scale=1.005, spread=1.2, hot=True),
    "ASA": dict(scale=1.005, spread=1.2, hot=True),
    "PLA": dict(scale=1.0, spread=1.0, hot=False),
}
OWN = json.load(open(os.path.join(HERE, "own/X1C-ABS.json"), encoding="utf-8"))["process"]; _g, _h = OWN["ABS 0.12 шестерні"], OWN["ABS 0.20 корпуси"]
SLOW = dict({k: ",".join(v) for k, v in _g.items() if k.endswith("_speed") and v != _h[k]}, seam_position="aligned")      # зуби: повільніше, шов — у западині між зубами, а не на задньому зубі
# деталь → (стінки, заповнення %) для ABS та ASA: корпуси 4 і 30, кришки 5 і 40, планка 5 і 30, кронштейни й затискачі 5 і 50
HOT = dict({k: (4, 30) for k in ("base", "mbody", "t-motor", "B1")}, **{k: (5, 40) for k in ("lid", "mcapz", "mcapf", "B7")}, **{k: (5, 30) for k in ("rail", "o-rail", "t-rail")}, **{k: (5, 50) for k in ("armr", "arml", "o-armr", "o-arml", "cbase", "cjaw", "shoe", "B2", "B4", "B5")})
BRIM = dict({k: "8" for k in HOT}, B3="8", pinion="8")          # кайма для ABS та ASA, мм


def par(k, plastic="PETG", mode="ams"):
    """налаштування деталі k для цього пластику"""
    d = {a: b for a, b in P[k][5].items() if mode != "one" or a not in TWO}          # меж кольорів у файлі на одну котушку немає
    if PLASTIC[plastic]["hot"]:
        if k in HOT: d.update(wall_loops="%d" % HOT[k][0], sparse_infill_density="%d%%" % HOT[k][1])
        if k in BRIM: d.update(brim_type="outer_only", brim_width=BRIM[k])
        elif P[k][3].startswith(FZR): d.update(brim_type="inner_only", brim_width="5")          # кільця: кайма лише в отворі, зуби чисті
        if "wall_generator" in d: d.update(SLOW)                                                # деталі із зубами — як «ABS 0.12 шестерні», решта — «ABS 0.20 корпуси»
    return d


def tail(plastic): return "" if plastic == "PETG" else "_" + plastic          # у назві файлу; PETG — без позначки


def names():
    """ключ деталі → (номер, назва, name)"""
    fz = _mod("fzparts", os.path.join(FZ, "docs/sborka/parts.py")); br = _mod("brparts", os.path.join(CASE, "parts.py")); out = {}
    for k, (ref, uk, en, *_r) in P.items():
        if ref is None: out[k] = ("", uk, en); continue
        if ref in br.N: n, u, e = br.N[ref]
        else: v = fz.I[ref]; n, u, e = str(v.n), v.uk, v.en
        out[k] = (n, u + (", " + uk if uk else ""), e + (", " + en if en else ""))
    return out
