# -*- coding: utf-8 -*-
# Що і як друкувати на принтерах Bambu Lab: деталі, їхні налаштування і розкладка по столах.
# Номери й назви деталей FZ-1 — з docs/sborka/parts.py, корпуса моста — з bridge-case/parts.py, кейса — зі storage-case/parts.py; тут їх не повторюємо.
import importlib.util, json, os
HERE = os.path.dirname(os.path.abspath(__file__)); B = os.path.abspath(os.path.join(HERE, "../.."))
FZ = os.path.join(B, "focus-zoom-module"); CASE = os.path.join(B, "bridge-case"); KEIS = os.path.join(B, "storage-case")


def _mod(name, path):
    s = importlib.util.spec_from_file_location(name, path); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); return m


GR, OR = 1, 2                                   # чорні (графітові) і помаранчеві деталі; кожна деталь — ОДНОГО кольору
COLOUR = {GR: ("#33363B", "чорний", "black"), OR: ("#F07D00", "помаранчевий", "orange")}
FZS, FZR, BRS, OLD = os.path.join(FZ, "cad/stl"), os.path.join(FZ, "cad/stl/rings"), os.path.join(CASE, "cad/stl"), os.path.join(FZ, "cad/old-rail/stl")


def st(layer, walls, infill, pattern="gyroid", **k):
    d = dict(layer_height="%g" % layer, wall_loops="%d" % walls, sparse_infill_density="%d%%" % infill, sparse_infill_pattern="zig-zag" if infill == 100 else pattern,
             brim_type="no_brim", elefant_foot_compensation="0.1")
    d.update(k); return d


# Колір — окремими суцільними деталями (27.12.2026: перший друк двома прутками в одній деталі вийшов блідим — один помаранчевий шар
# лежав у повітрі, а одразу за ним чорний). Помаранчеве: заповнення 100 %, шар 0,16 — від 7 шарів у найтоншому місці.
INLAY = dict(wall_generator="arachne")           # вставки з літерами: штрих 1,1 мм — суцільний, лінія змінної ширини
TOOTH = dict(wall_generator="arachne")           # дрібні зуби й тонкі язички: лінія змінної ширини
SOLID = dict(wall_generator="classic")           # шестерня мотора: з Arachne у зубах лишаються порожнини (друк 26.12.2026; за G-кодом 3,4 % проти 0,1 %)
FOOT = dict(brim_type="outer_only", brim_width="5")          # стоїть на п'ятці, меншій за монету: кайма потрібна з будь-якого пластику
# ключ: (деталь зі списку або None, назва, name, файл STL, колір, налаштування)
P = {
    # ---- FZ-1
    "base": ("base", None, None, FZS + "/box-base.stl", GR, st(.2, 4, 40)),
    "lid": ("lid", None, None, FZS + "/box-lid.stl", GR, st(.2, 4, 100)),
    "frame": ("frame", None, None, FZS + "/box-frame.stl", OR, st(.16, 4, 100, **INLAY)),
    "dial": ("dial", None, None, FZS + "/box-dial.stl", GR, st(.12, 4, 100)),
    "knob-n": ("knob", "накатка", "knurled", FZS + "/box-knob-nakatka.stl", GR, st(.16, 4, 40, **TOOTH)),
    "knob-l": ("knob", "лиска", "D-shaft", FZS + "/box-knob.stl", GR, st(.16, 4, 40, **TOOTH)),
    "button": ("button", None, None, FZS + "/box-dial-button.stl", OR, st(.12, 4, 100)),
    "cbase": ("cbase", None, None, FZS + "/clamp-base.stl", GR, st(.2, 4, 40)),
    "cjaw": ("cjaw", None, None, FZS + "/clamp-jaw.stl", GR, st(.2, 4, 40)),
    "shoe": ("shoe", None, None, FZS + "/handle-mount.stl", GR, st(.16, 4, 60, **FOOT)),
    "rail": ("rail", None, None, FZS + "/rail.stl", GR, st(.2, 5, 40)),
    "armr": ("armr", None, None, FZS + "/arm-r.stl", GR, st(.2, 5, 50)),
    "arml": ("arml", None, None, FZS + "/arm-l.stl", GR, st(.2, 5, 50)),
    "mbody": ("mbody", None, None, FZS + "/motor-body.stl", GR, st(.2, 4, 40)),
    "mcapz": ("capz", None, None, FZS + "/motor-cap-zoom.stl", GR, st(.2, 4, 100)),
    "mcapf": ("capf", None, None, FZS + "/motor-cap-focus.stl", GR, st(.2, 4, 100)),
    "insz": ("insz", None, None, FZS + "/motor-insert-z.stl", OR, st(.16, 4, 100, **INLAY)),
    "insf": ("insf", None, None, FZS + "/motor-insert-f.stl", OR, st(.16, 4, 100, **INLAY)),
    "pinion": ("pinion", None, None, FZS + "/pinion-28byj48-z18.stl", OR, st(.12, 4, 100, **SOLID)),
    "nz": ("ringz", "Nikon Ø72,5", "Nikon Ø72.5", FZR + "/nikon-zoom-id72.5-z111.stl", GR, st(.16, 4, 40, **TOOTH)),
    "nf": ("ringf", "Nikon Ø72,5", "Nikon Ø72.5", FZR + "/nikon-focus-id72.5-z101.stl", GR, st(.16, 4, 40, **TOOTH)),
    "lz": ("ringz", "Lumix Ø56", "Lumix Ø56", FZR + "/lumix-zoom-id56-z90.stl", GR, st(.16, 4, 40, **TOOTH)),
    "lf": ("ringf", "Lumix Ø56", "Lumix Ø56", FZR + "/lumix-focus-id56-z80.stl", GR, st(.16, 4, 40, **TOOTH)),
    "oz": ("ringz", "Olympus Ø72", "Olympus Ø72", FZR + "/oly-zoom-id72-z100.stl", GR, st(.16, 4, 40, **TOOTH)),
    "of": ("ringf", "Olympus Ø71,5", "Olympus Ø71.5", FZR + "/oly-focus-id71.5-z111.stl", GR, st(.16, 4, 40, **TOOTH)),
    "band": ("band", None, None, FZS + "/uni-band.stl", GR, st(.16, 4, 100, **TOOTH)),
    "spacer": ("spacer", None, None, FZS + "/uni-spacer.stl", GR, st(.16, 4, 100, **TOOTH)),
    "t-let": (None, "Проба літер (пластинка)", "Lettering test (plate)", FZS + "/test-letters-plate.stl", GR, st(.2, 4, 100)),
    "t-ins": (None, "Проба літер (вставка)", "Lettering test (insert)", FZS + "/test-letters-insert.stl", OR, st(.16, 4, 100, **INLAY)),
    "t-mesh": (None, "Пробник зубів", "Tooth test kit", FZS + "/test-mesh-kit.stl", GR, st(.16, 3, 100, **TOOTH)),
    "t-rail": (None, "Проба фланця планки (8)", "Rail (8) flange test", FZS + "/rail-test-flange.stl", GR, st(.2, 4, 30)),
    "t-motor": (None, "Проба корпусу мотора (11)", "Motor housing (11) test", FZS + "/motor-test-slice.stl", GR, st(.2, 4, 40)),
    # ---- старий варіант планки й кронштейнів (cad/old-rail): у планки — підпори лише в пазах (SUPPORT), решта без них
    "o-rail": ("rail", "старий варіант", "old version", OLD + "/old-rail.stl", GR, st(.2, 5, 40, enable_support="1", support_type="normal(manual)", support_on_build_plate_only="0")),
    "o-armr": ("armr", "старий варіант", "old version", OLD + "/old-arm-r.stl", GR, st(.2, 5, 50)),
    "o-arml": ("arml", "старий варіант", "old version", OLD + "/old-arm-l.stl", GR, st(.2, 5, 50)),
    # ---- корпус моста
    "B1": ("B1", None, None, BRS + "/B1-bridge-body.stl", GR, st(.2, 4, 40)),
    "B2": ("B2", None, None, BRS + "/B2-bridge-lid.stl", OR, st(.2, 5, 50)),
    "B3": ("B3", None, None, BRS + "/B3-cage-template-spacer.stl", GR, st(.2, 4, 100)),
    "B4": ("B4", None, None, BRS + "/B4-cage-bracket.stl", OR, st(.2, 5, 60)),
    "B5": ("B5", None, None, BRS + "/B5-clamp-x2.stl", GR, st(.2, 5, 60)),
    "B6": ("B6", None, None, BRS + "/B6-knob.stl", OR, st(.2, 4, 40)),
    "B20": ("B20", None, None, BRS + "/B20-face-insert.stl", OR, st(.16, 4, 100, **INLAY)),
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
        RINGS.append(("Чорне — кільця %s, отвір %s мм" % (_full, _s), "Black — rings for %s, bore %s mm" % (_full, _s), [(_k + "z" + _s, -_d, -_d), (_k + "f" + _s, _d, _d)]))
# виріб: (назва, name, [стіл: (назва, name, [(деталь, x, y)…])…]); x, y — центр деталі, мм від центра розкладки; на одному столі всі деталі — одного кольору або з однаковою зміною кольорів
P.update({          # друковане кріплення FZ-1: замість гвинтів, гайок і шайб M4 на кронштейнах; гвинтів 1/4″ на планці й хомуті; гайки 1/4″ блока; гвинтів і гайок M5 хомута
    "astud": ("astud", None, None, FZS + "/arm-stud.stl", GR, st(.12, 5, 100, **TOOTH)),
    "anut": ("anut", None, None, FZS + "/arm-nut.stl", GR, st(.12, 5, 100, **TOOTH)),
    "acomb": ("acomb", None, None, FZS + "/arm-lock.stl", GR, st(.12, 5, 100, **TOOTH)),
    "akey": ("akey", None, None, FZS + "/arm-key.stl", GR, st(.12, 5, 100, **TOOTH)),
    "pscr": ("pscr", None, None, FZS + "/printed-screw.stl", GR, st(.12, 5, 100, **TOOTH)),
    "pnut": ("pnut", None, None, FZS + "/box-nut.stl", GR, st(.12, 5, 100, **TOOTH)),
    **{"pbolt%d" % n: ("pbolt", "%d мм" % n, "%d mm" % n, FZS + "/clamp-bolt-%d.stl" % n, GR, st(.12, 5, 100, **TOOTH)) for n in (37, 44, 52)},
    "pcnut": ("pcnut", None, None, FZS + "/clamp-nut.stl", GR, st(.12, 5, 100, **TOOTH)),
})
P.update({          # друковане кріплення кронштейна моста: замість гвинтів 1/4″, болта, гайки й шайб M6
    "B21": ("B21", None, None, BRS + "/B21-printed-screw-x2.stl", GR, st(.12, 5, 100, **TOOTH)),
    "B22": ("B22", None, None, BRS + "/B22-printed-bolt.stl", GR, st(.12, 5, 100, **TOOTH)),
    "B23": ("B23", None, None, BRS + "/B23-printed-nut.stl", GR, st(.12, 5, 100, **TOOTH)),
    "B24": ("B24", None, None, BRS + "/B24-printed-washer.stl", GR, st(.12, 5, 100, **TOOTH)),
})
KS = os.path.join(KEIS, "cad/stl")
P.update({          # кейс для зберігання комплекту
    "K1": ("K1", None, None, KS + "/K1-motor-tray.stl", GR, st(.2, 4, 25)),
    "K2": ("K2", None, None, KS + "/K2-box-bridge-tray.stl", GR, st(.2, 4, 25)),
    "K3": ("K3", None, None, KS + "/K3-ring-tray.stl", GR, st(.2, 4, 25)),
    "K4": ("K4", None, None, KS + "/K4-case-lid.stl", GR, st(.2, 4, 25)),
    "K5": ("K5", None, None, KS + "/K5-latch-x3.stl", OR, st(.16, 5, 100, **TOOTH)),
    "K6": ("K6", None, None, KS + "/K6-carry-handle.stl", OR, st(.2, 5, 40)),
    "K7": ("K7", None, None, KS + "/K7-handle-pin-x2.stl", OR, st(.12, 5, 100, **TOOTH)),
})
SETS = {
    "FZ-1_usi-detali": ("FZ-1 — усі деталі", "FZ-1 — all parts", [
        ("Чорне — кришка блока, диск, ручки (дві на вибір), кришки моторів", "Black — box lid, dial, knobs (two to choose from), motor covers", [("lid", -30, -46), ("dial", 40, -58), ("knob-n", 34, -30), ("knob-l", 58, -30), ("mcapz", -36, 26), ("mcapf", 30, 26)]),
        ("Чорне — основа блока", "Black — box base", [("base", 0, 0)]),
        ("Чорне — хомут і башмак", "Black — clamp and shoe", [("cbase", -30, 0), ("cjaw", 30, 0), ("shoe", 0, 40)]),
        ("Чорне — планка і кронштейни", "Black — rail and brackets", [("rail", -29, 0), ("armr", 58.5, -37), ("arml", 58.5, 37)]),
        ("Чорне — корпуси моторів", "Black — motor housings", [("mbody", -28, 0), ("mbody", 28, 0)]),
        ("Чорне — кільця Nikon 16-85", "Black — rings for Nikon 16-85", [("nz", -32, -32), ("nf", 32, 32)]),
        ("Чорне — кільця Lumix 35-100", "Black — rings for Lumix 35-100", [("lz", -27, -27), ("lf", 27, 27)]),
        ("Чорне — кільця Olympus 14-45", "Black — rings for Olympus 14-45", [("oz", -32, -32), ("of", 32, 32)]),
        ("Чорне — кільця UNI", "Black — UNI rings", [("band", -36.5, -36.5), ("spacer", -36.5, -36.5), ("band", 36.5, 36.5)]),
        ("ПОМАРАНЧЕВЕ — рамка блока, кнопки диска, вставки кришок", "ORANGE — box frame, dial buttons, cover inserts", [("frame", -4, -28), ("button", 64, -38), ("button", 64, -20), ("insz", -30, 34), ("insf", 28, 34)]),
        ("ПОМАРАНЧЕВЕ — шестерні моторів", "ORANGE — motor pinions", [("pinion", -14, 0), ("pinion", 14, 0)]),
    ]),
    "FZ-1_inshi-kiltsia": ("FZ-1 — кільця під інші діаметри", "FZ-1 — rings for other diameters", RINGS),
    "FZ-1_probni-detali": ("FZ-1 — пробні деталі", "FZ-1 — test pieces", [
        ("Чорне — проба літер (пластинка)", "Black — lettering test (plate)", [("t-let", 0, 0)]),
        ("ПОМАРАНЧЕВЕ — проба літер (вставка)", "ORANGE — lettering test (insert)", [("t-ins", 0, 0)]),
        ("Чорне — пробник зубів", "Black — tooth test kit", [("t-mesh", 0, 0)]),
        ("Чорне — проби планки й корпусу мотора", "Black — rail and motor housing tests", [("t-rail", 0, -25), ("t-motor", 0, 30)]),
    ]),
    "FZ-1_staryi-variant": ("FZ-1 — старий варіант планки й кронштейнів", "FZ-1 — old version of the rail and brackets", [
        ("Чорне — стара планка (підпори в пазах) і кронштейни", "Black — old rail (supports in the slots) and brackets", [("o-rail", -29, 0), ("o-armr", 58.5, -37), ("o-arml", 58.5, 37)]),
    ]),
    "Korpus-mosta_usi-detali": ("Корпус моста — усі деталі", "Bridge case — all parts", [
        ("Чорне — шаблон-прокладка (друкувати першою)", "Black — template spacer (print first)", [("B3", 0, 0)]),
        ("Чорне — корпус", "Black — body", [("B1", 0, 0)]),
        ("Чорне — затискачі", "Black — clamps", [("B5", -20, 0), ("B5", 20, 0)]),
        ("ПОМАРАНЧЕВЕ — вставка лиця", "ORANGE — face insert", [("B20", 0, 0)]),
        ("ПОМАРАНЧЕВЕ — кришка з шийкою, кронштейн, ручка", "ORANGE — lid with neck, bracket, knob", [("B2", 0, -32), ("B4", -36, 32), ("B6", 22, 32)]),
        ("ПОМАРАНЧЕВЕ — кришка без повороту (замість B2, B4, B5, B6)", "ORANGE — lid without swivel (instead of B2, B4, B5, B6)", [("B7", 0, 0)]),
    ]),
    "FZ-1-i-mist_kriplennia": ("FZ-1 і корпус моста — друковане кріплення", "FZ-1 and bridge case — printed fasteners", [
        ("Чорне — кронштейни FZ-1. Шпильки, гайки, замки, ключі (із запасом)", "Black — FZ-1 brackets. Studs, nuts, lock combs, keys (with spares)",
         [("astud", x, y) for y in (-38, -20, -2) for x in (-20, 20)] + [("anut", x, 16) for x in (-45, -27, -9, 9, 27, 45)] + [("acomb", x, 42) for x in (-42, -18, 6)] + [("akey", 36, 34), ("akey", 36, 52)]),
        ("Чорне — планка, хомут і блок FZ-1. Гвинти, болти трьох довжин, гайки", "Black — FZ-1 rail, clamp and box. Screws, bolts in three lengths, nuts",
         [("pscr", x, -30) for x in (-39, -13, 13, 39)] + [("pbolt%d" % n, x, y) for y in (-8, 10) for n, x in ((37, -54), (44, 0), (52, 58))] + [("pnut", -42, 30), ("pnut", -20, 30), ("pcnut", 4, 30), ("pcnut", 22, 30), ("pcnut", 40, 30)]),
        ("Чорне — кронштейн корпуса моста. Гвинти, болти, гайки, шайби (із запасом)", "Black — bridge case bracket. Screws, bolts, nuts, washers (with spares)",
         [("B22", -32, -23), ("B22", 32, -23)] + [("B21", x, 0) for x in (-39, -13, 13, 39)] + [("B23", -33, 22), ("B23", -11, 22), ("B24", 11, 22), ("B24", 33, 22)]),
    ]),
    "Keis_usi-detali": ("Кейс для зберігання — усі деталі", "Storage case — all parts", [
        ("Чорне — кришка кейса", "Black — case lid", [("K4", 0, 0)]),
        ("Чорне — лоток кілець", "Black — ring tray", [("K3", 0, 0)]),
        ("Чорне — лоток блока й моста", "Black — control box and bridge tray", [("K2", 0, 0)]),
        ("Чорне — лоток моторів", "Black — motor tray", [("K1", 0, 0)]),
        ("ПОМАРАНЧЕВЕ — ручка, осі, засувки (одна засувка й одна вісь запасні)", "ORANGE — carry handle, pins, latches (one spare latch and one spare pin)",
         [("K6", 0, 26)] + [("K5", x, y) for y in (-16, -28) for x in (-28, 28)] + [("K7", x, -40) for x in (-46, 0, 46)]),
    ]),
}


def colour(items):
    """колір стола: на одному столі — деталі лише одного кольору"""
    c = {P[it[0]][4] for it in items}; assert len(c) == 1, items; return c.pop()


# Файл — увесь виріб і ОДНА котушка в проєкті: програма мусить знати рівно стільки котушок, скільки їх стоїть у принтері. Спершу йдуть чорні столи,
# в кінці — помаранчеві: котушку міняють між друками, а не посеред деталі. Паузи й AMS не потрібні.
FILES = SETS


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
HOT = dict({k: (4, 30) for k in ("base", "mbody", "t-motor", "B1")}, **{k: (5, 100) for k in ("lid", "mcapz", "mcapf")}, B7=(5, 40), K1=(4, 25), K2=(4, 25), K3=(4, 25), K4=(4, 30), K6=(5, 40), **{k: (5, 30) for k in ("rail", "o-rail", "t-rail")}, **{k: (5, 50) for k in ("armr", "arml", "o-armr", "o-arml", "cbase", "cjaw", "shoe", "B2", "B4", "B5")})
BRIM = dict({k: "8" for k in HOT}, B3="8", pinion="5", astud="4", anut="3", acomb="4", akey="4", pscr="4", pnut="3", pbolt37="5", pbolt44="5", pbolt52="5", pcnut="3", B21="4", B22="5", B23="3", B24="3", K5="4", K7="4")          # кайма для ABS та ASA, мм


def par(k, plastic="PETG"):
    """налаштування деталі k для цього пластику"""
    d = dict(P[k][5])
    if PLASTIC[plastic]["hot"]:
        if k in HOT: d.update(wall_loops="%d" % HOT[k][0], sparse_infill_density="%d%%" % HOT[k][1])
        if k in BRIM: d.update(brim_type="outer_only", brim_width=BRIM[k])
        elif P[k][3].startswith(FZR): d.update(brim_type="inner_only", brim_width="5")          # кільця: кайма лише в отворі, зуби чисті
        if "wall_generator" in d: d.update(SLOW)                                                # деталі із зубами — як «ABS 0.12 шестерні», решта — «ABS 0.20 корпуси»
    return d


ISSUE = "v7"                                                            # випуск — у кінці назви файлу, щоб не сплутати зі старими
ISSUES = {"Korpus-mosta_usi-detali": "v8", "FZ-1_usi-detali": "v8", "FZ-1-i-mist_kriplennia": "v9", "Keis_usi-detali": "v1"}          # v8: корпус моста — нові літери на B1 і B20; FZ-1 — ширший хомут (для ніжок до Ø35); кріплення — гніздо під ключ далі від плоского боку головки
FAMILY = ("X1C", "X1", "X1E", "X2D", "P1S", "P2S", "P3C", "A1", "A1-mini", "A2L", "P1P")      # для яких принтерів готуємо файли: X1 Carbon і схожі, серія A; решту з presets.PRINTERS можна зробити самому (make.py)
ONLY = {"Keis_usi-detali": FAMILY}                                       # цих файлів для інших принтерів немає зовсім
KINDS = {"Keis_usi-detali": ("PETG", "ABS")}                              # лише під ці пластики; решта файлів — під усі
def has(f, printer, plastic): return printer in ONLY.get(f, (printer,)) and plastic in KINDS.get(f, (plastic,))
def issue(f): return ISSUES.get(f, ISSUE)
def fname(f, printer, plastic): return "%s_%s%s_%s.3mf" % (f, printer, tail(plastic), issue(f))
def tail(plastic): return "" if plastic == "PETG" else "_" + plastic          # у назві файлу; PETG — без позначки


def names():
    """ключ деталі → (номер, назва, name)"""
    fz = _mod("fzparts", os.path.join(FZ, "docs/sborka/parts.py")); br = _mod("brparts", os.path.join(CASE, "parts.py")); ks = _mod("ksparts", os.path.join(KEIS, "parts.py")); out = {}
    for k, (ref, uk, en, *_r) in P.items():
        if ref is None: out[k] = ("", uk, en); continue
        if ref in br.N: n, u, e = br.N[ref]
        elif ref in ks.N: n, u, e = ks.N[ref]
        else: v = fz.I[ref]; n, u, e = str(v.n), v.uk, v.en
        out[k] = (n, u + (", " + uk if uk else ""), e + (", " + en if en else ""))
    return out
