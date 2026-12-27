# -*- coding: utf-8 -*-
# Що і як друкувати на принтерах Bambu Lab: деталі, їхні налаштування і розкладка по столах.
# Номери й назви деталей FZ-1 — з docs/sborka/parts.py, корпуса моста — з bridge-case/parts.py; тут їх не повторюємо.
import importlib.util, os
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
# ключ: (деталь зі списку або None, назва, name, файл STL, колір або [(висота, колір)…] знизу вгору, налаштування)
P = {
    # ---- FZ-1
    "base": ("base", None, None, FZS + "/box-base.stl", GR, st(.2, 4, 40)),
    "lid": ("lid", None, None, FZS + "/box-lid.stl", [(.6, GR), (99, OR)], st(.2, 4, 30, **TWO)),
    "knob-n": ("knob", "накатка", "knurled", FZS + "/box-knob-nakatka.stl", GR, st(.16, 4, 40, **TOOTH)),
    "knob-l": ("knob", "лиска", "D-shaft", FZS + "/box-knob.stl", GR, st(.16, 4, 40, **TOOTH)),
    "button": ("button", None, None, FZS + "/box-button.stl", OR, st(.12, 4, 100, **TOOTH)),
    "cbase": ("cbase", None, None, FZS + "/clamp-base.stl", GR, st(.2, 4, 40)),
    "cjaw": ("cjaw", None, None, FZS + "/clamp-jaw.stl", GR, st(.2, 4, 40)),
    "shoe": ("shoe", None, None, FZS + "/handle-mount.stl", GR, st(.16, 4, 60, brim_type="outer_only", brim_width="5")),
    "rail": ("rail", None, None, FZS + "/rail.stl", GR, st(.2, 5, 40)),
    "armr": ("armr", None, None, FZS + "/arm-r.stl", GR, st(.2, 5, 50)),
    "arml": ("arml", None, None, FZS + "/arm-l.stl", GR, st(.2, 5, 50)),
    "mbody": ("mbody", None, None, FZS + "/motor-body.stl", GR, st(.2, 4, 40)),
    "mcapz": ("capz", None, None, FZS + "/motor-cap-zoom.stl", [(.6, OR), (99, GR)], st(.2, 3, 25, **TWO)),
    "mcapf": ("capf", None, None, FZS + "/motor-cap-focus.stl", [(.6, OR), (99, GR)], st(.2, 3, 25, **TWO)),
    "pinion": ("pinion", None, None, FZS + "/pinion-28byj48-z18.stl", OR, st(.12, 4, 100, **TOOTH)),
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
# файл: (назва, name, [стіл: (назва, name, [(деталь, x, y[, поворот°])…], місце вежі або None)…]); x, y — центр деталі, мм від центра розкладки
FILES = {
    "FZ-1_usi-detali_AMS": ("FZ-1 — усі деталі", "FZ-1 — all parts", [
        ("Кришка блока (2 кольори)", "Box lid (2 colours)", [("lid", 0, -24)], (-20, 14)),
        ("Кришки моторів (2 кольори)", "Motor covers (2 colours)", [("mcapz", -28, -18), ("mcapf", 28, -18)], (-20, 14)),
        ("Основа блока і хомут", "Box base and clamp", [("base", 0, -24), ("cbase", -28, 28), ("cjaw", 28, 28)], None),
        ("Планка і кронштейни", "Rail and brackets", [("rail", -29, 0), ("armr", 58.5, -37), ("arml", 58.5, 37)], None),
        ("Корпуси моторів", "Motor housings", [("mbody", -28, 0), ("mbody", 28, 0)], None),
        ("Ручка енкодера (дві на вибір) і башмак", "Encoder knob (two to choose from) and shoe", [("knob-n", -30, 0), ("knob-l", -8, 0), ("shoe", 26, 0)], None),
        ("Штовхачі й шестерні моторів", "Plungers and motor pinions", [("button", -30, 0), ("button", -13, 0), ("pinion", 8, 0), ("pinion", 32, 0)], None),
        ("Кільця Nikon 16-85", "Rings for Nikon 16-85", [("nz", -32, -32), ("nf", 32, 32)], None),
        ("Кільця Lumix 35-100", "Rings for Lumix 35-100", [("lz", -27, -27), ("lf", 27, 27)], None),
        ("Кільця Olympus 14-45", "Rings for Olympus 14-45", [("oz", -32, -32), ("of", 32, 32)], None),
        ("Кільця UNI", "UNI rings", [("band", -36.5, -36.5), ("spacer", -36.5, -36.5), ("band", 36.5, 36.5)], None),
    ]),
    "FZ-1_inshi-kiltsia": ("FZ-1 — кільця під інші діаметри", "FZ-1 — rings for other diameters", RINGS),
    "FZ-1_probni-detali": ("FZ-1 — пробні деталі", "FZ-1 — test pieces", [
        ("Пробник зубів", "Tooth test kit", [("t-mesh", 0, 0)], None),
        ("Проби планки й корпусу мотора", "Rail and motor housing tests", [("t-rail", 0, -24), ("t-motor", 0, 28)], None),
    ]),
    "FZ-1_staryi-variant": ("FZ-1 — старий варіант планки й кронштейнів", "FZ-1 — old version of the rail and brackets", [
        ("Стара планка (підпори в пазах) і кронштейни", "Old rail (supports in the slots) and brackets", [("o-rail", -29, 0), ("o-armr", 58.5, -37), ("o-arml", 58.5, 37)], None),
    ]),
    "Korpus-mosta_usi-detali_AMS": ("Корпус моста — усі деталі", "Bridge case — all parts", [
        ("Шаблон-прокладка — друкувати першою", "Template spacer — print first", [("B3", 0, 0)], None),
        ("Корпус (2 кольори)", "Body (2 colours)", [("B1", 0, -26)], (-20, 18)),
        ("Кришка з шийкою, кронштейн, ручка", "Lid with neck, bracket, knob", [("B2", 0, -32), ("B4", -36, 32), ("B6", 22, 32)], None),
        ("Затискачі", "Clamps", [("B5", -20, 0), ("B5", 20, 0)], None),
        ("Кришка без повороту — замість B2, B4, B5, B6", "Lid without swivel — instead of B2, B4, B5, B6", [("B7", 0, 0)], None),
    ]),
}


def two(items): return any(isinstance(P[it[0]][4], list) for it in items)          # на столі є двоколірна деталь


# без AMS: одна котушка за раз, на висоті зміни кольору принтер сам стає на паузу — міняєте пластик руками й продовжуєте
for _k in ("FZ-1_usi-detali_AMS", "Korpus-mosta_usi-detali_AMS"):
    _t, _e, _p = FILES[_k]; FILES[_k[:-3] + "bez-AMS"] = (_t + " (без AMS: пауза для заміни пластику)", _e + " (no AMS: pause to swap filament)", [(a, b, [(q[0], q[1], 0) for q in c] if two(c) else c, None) for a, b, c, _ in _p])
FILES = {k: FILES[k] for k in ("FZ-1_usi-detali_AMS", "FZ-1_usi-detali_bez-AMS", "FZ-1_inshi-kiltsia", "FZ-1_probni-detali", "FZ-1_staryi-variant", "Korpus-mosta_usi-detali_AMS", "Korpus-mosta_usi-detali_bez-AMS")}
PAUSE = {k for k in FILES if k.endswith("_bez-AMS")}
# де дозволено підпори: блоки (x0, y0, z0, x1, y1, z1) в осях STL деталі — «support enforcer», решта деталі друкується без них
SUPPORT = {"o-rail": [(-15.4, 6.4, 2.6, -8, 110, 11.4), (8, 6.4, 2.6, 15.4, 110, 11.4)]}
# програма попереджає «floating cantilever» (деталь висить), хоча підпор не треба: чому — для людини, що друкує
KNOWN = {
    "mbody": ("місток 27 мм над вікном у лицьовій грані: лінії спираються на обидва краї", "a 27 mm bridge over the window in the front face: its lines rest on both edges"),
    "t-motor": ("той самий місток, що й у корпусі мотора", "the same bridge as in the motor housing"),
    "band": ("тонкий язичок 0,8 мм стоїть на столі по всій висоті", "the thin 0.8 mm tongue stands on the plate over its full height"),
}

# Пластики. PETG — основний; для решти змінюється лише те, чого вимагає пластик:
#   scale  — масштаб деталей по X і Y: ABS та ASA, остигаючи, сідають приблизно на пів відсотка. Поправка в самій деталі, а не в налаштуваннях котушки: коли в програмі обирають свій пластик, поле «Усадка» стає 100 % і поправка зникла б
#   brim   — кайма навколо деталей, що тримає кути на столі (BRIM: деталь → ширина, мм); зубчасті деталі друкуються без неї, інакше довелося б зрізати пластик із зубів
#   infill — найбільше заповнення, %: Bambu радить для ABS та ASA не більше 50, щоб деталь менше стягувало; суцільні дрібні деталі лишаються суцільними
#   spread — у скільки разів розсунути деталі на столі, щоб кайми не зійшлися
PLASTIC = {
    "PETG": dict(scale=1.0, spread=1.0, brim=False, infill=100),
    "ABS": dict(scale=1.005, spread=1.2, brim=True, infill=50),
    "ASA": dict(scale=1.005, spread=1.2, brim=True, infill=50),
    "PLA": dict(scale=1.0, spread=1.0, brim=False, infill=100),
}
BRIM = dict({k: "5" for k in ("base", "lid", "cbase", "cjaw", "armr", "arml", "o-armr", "o-arml", "mbody", "t-motor", "mcapz", "mcapf", "B1", "B3", "B4", "B5")}, **{k: "8" for k in ("rail", "o-rail", "t-rail", "B2", "B7")})      # 8 мм — деталям, довшим за 110 мм


def par(k, plastic="PETG"):
    """налаштування деталі k для цього пластику"""
    d = dict(P[k][5]); q = PLASTIC[plastic]; n = int(d["sparse_infill_density"][:-1])
    if q["infill"] < n < 100: d["sparse_infill_density"] = "%d%%" % q["infill"]
    if q["brim"] and k in BRIM: d.update(brim_type="outer_only", brim_width=BRIM[k])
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
