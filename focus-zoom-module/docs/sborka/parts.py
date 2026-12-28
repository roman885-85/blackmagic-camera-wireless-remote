# -*- coding: utf-8 -*-
# FZ-1 · ЄДИНИЙ список деталей: номер і назва — тільки звідси. Аркуші, малі інструкції та каталог моделей беруть їх із цього файлу.
# Номер = місце в списку P. Нову деталь додавати В КІНЕЦЬ: інакше зсунуться номери на вже надрукованих аркушах і гравіювання на кронштейнах (R 9, L 10).
import os, re
LANG = os.environ.get("FZ_LANG", "uk"); L_ = 0 if LANG == "uk" else 1

GROUPS = {"p": ("Друковані деталі", "Printed parts"), "e": ("Електроніка й мотори", "Electronics and motors"), "f": ("Кріплення", "Fasteners"), "c": ("Кабелі й матеріали", "Cables and materials")}
# ключ, група, назва (укр., англ.), файл у комплекті або стандарт, скільки: у блоці керування / на один мотор / на планці / у хомуті / на башмаку / інше
P = [
    ("base", "p", "Основа блока", "Box base", "box-base_x1", dict(box=1)),
    ("lid", "p", "Кришка блока", "Box lid", "box-lid_x1", dict(box=1)),
    ("knob", "p", "Ручка енкодера", "Encoder knob", "box-knob-nakatka_x1 | box-knob-lyska_x1", dict(box=1)),
    ("button", "p", "Кнопка диска", "Dial button", "box-dial-button_x2", dict(box=2)),
    ("cbase", "p", "Основа хомута", "Clamp base", "clamp-base_x1", dict(clamp=1)),
    ("cjaw", "p", "Притиск хомута", "Clamp jaw", "clamp-jaw_x1", dict(clamp=1)),
    ("shoe", "p", "Башмак", "Shoe", "handle-mount_x1", dict(shoe=1)),
    ("rail", "p", "Планка", "Rail", "rail_x1", dict(rail=1)),
    ("armr", "p", "Кронштейн R", "Bracket R", "arm-r_x1", dict(rail=1)),
    ("arml", "p", "Кронштейн L", "Bracket L", "arm-l_x1", dict(rail=1)),
    ("mbody", "p", "Корпус мотора", "Motor housing", "motor-body_x2", dict(motor=1)),
    ("capz", "p", "Кришка мотора Z (зум)", "Motor cover Z (zoom)", "motor-cap-zoom_x1", dict(motor=.5)),
    ("capf", "p", "Кришка мотора F (фокус)", "Motor cover F (focus)", "motor-cap-focus_x1", dict(motor=.5)),
    ("pinion", "p", "Шестерня мотора", "Motor pinion", "pinion-28byj48-z18_x2", dict(motor=1)),
    ("ringz", "p", "Кільце-шестерня зуму", "Zoom ring gear", "nikon-zoom-…_x1 | lumix-zoom-…_x1 | oly-zoom-…_x1", dict(rail=1)),
    ("ringf", "p", "Кільце-шестерня фокуса", "Focus ring gear", "nikon-focus-…_x1 | lumix-focus-…_x1 | oly-focus-…_x1", dict(rail=1)),
    ("band", "p", "Стрічка UNI", "UNI band", "uni-band_x2", dict(uni=2)),
    ("spacer", "p", "Проставка UNI", "UNI spacer", "uni-spacer_x1", dict(uni=1)),

    ("board", "e", "Плата", "Board", "", dict(box=1)),
    ("nano", "e", "Nano", "Nano", "LGT8F328P, USB-C", dict(box=1)),
    ("tmc", "e", "Драйвер TMC2209", "TMC2209 driver", "V985", dict(box=2)),
    ("mp", "e", "Модуль MP1584", "MP1584 module", "", dict(box=1)),
    ("nrf", "e", "Радіомодуль nRF24", "nRF24 radio module", "nRF24L01+ mini", dict(box=1)),
    ("oled", "e", "Модуль OLED", "OLED module", "РКС 210991 | RKS 210991", dict(box=1)),
    ("dc", "e", "Гніздо живлення", "Power socket", "5,5 × 2,1 | 5.5 × 2.1", dict(box=1)),
    ("gx", "e", "Гніздо GX12-4", "GX12-4 socket", "", dict(box=2)),
    ("plug", "e", "Вилка GX12-4", "GX12-4 plug", "", dict(motor=1)),
    ("motor", "e", "Мотор 28BYJ-48", "28BYJ-48 motor", "5 В | 5 V", dict(motor=1)),

    ("ins", "f", "Вставка M3", "M3 insert", "", dict(box=7, motor=4)),
    ("m3x6b", "f", "Гвинт M3 × 6 напівкруглий", "M3 × 6 button-head screw", "ISO 7380", dict(box=3)),
    ("m3x6", "f", "Гвинт M3 × 6 циліндричний", "M3 × 6 cap screw", "DIN 912", dict(box=4, motor=2)),
    ("m3x8c", "f", "Гвинт M3 × 8 потайний", "M3 × 8 countersunk screw", "DIN 7991", dict(shoe=2)),
    ("m3x8", "f", "Гвинт M3 × 8 циліндричний", "M3 × 8 cap screw", "DIN 912", dict(motor=2, clamp=1)),
    ("m3x16", "f", "Гвинт M3 × 16 потайний", "M3 × 16 countersunk screw", "DIN 7991", dict(rail=4)),
    ("m4x10", "f", "Гвинт M4 × 10 потайний", "M4 × 10 countersunk screw", "DIN 7991", dict(rail=2)),
    ("m4x20", "f", "Гвинт M4 × 20", "M4 × 20 screw", "DIN 912", dict(rail=4)),
    ("nm4", "f", "Гайка M4", "M4 nut", "DIN 934", dict(rail=4)),
    ("m5", "f", "Гвинт M5", "M5 screw", "DIN 912", dict(clamp=2)),
    ("nm5", "f", "Гайка M5", "M5 nut", "DIN 934", dict(clamp=2)),
    ("qlow", "f", "Гвинт 1/4″ планки", "1/4″ rail screw", "1/4″-20 × 1/2″", dict(rail=2)),
    ("w6", "f", "Шайба M6", "M6 washer", "", dict(rail=2)),
    ("qcl", "f", "Гвинт 1/4″ хомута", "1/4″ clamp screw", "1/4″-20 × 1/2″", dict(clamp=1)),
    ("nq", "f", "Гайка 1/4″", "1/4″ nut", "1/4″-20", dict(box=1)),

    ("czoom", "c", "Кабель ЗУМ", "ZOOM cable", "4 × 0,2 мм² | 4 × 0.2 mm²", dict(motor=.5)),
    ("cfoc", "c", "Кабель ФОКУС", "FOCUS cable", "4 × 0,2 мм² | 4 × 0.2 mm²", dict(motor=.5)),
    ("cpwr", "c", "Кабель живлення", "Power cable", "9–12 В | 9–12 V", dict(box=1)),
    ("tie", "c", "Стяжка 2,5 мм", "Cable tie 2.5 mm", "", dict(motor=1)),
    ("shrink", "c", "Термоусадка", "Heat-shrink tube", "", dict(motor=4)),
    ("foam", "c", "Спінений скотч", "Foam tape", "", dict(box=1)),
    ("rub", "c", "Листова гума", "Sheet rubber", "0,5–2 мм | 0.5–2 mm", dict(clamp=4)),
    ("rubw", "c", "Гумова шайба", "Rubber washer", "Ø24 × 1", dict(clamp=1)),

    # додано 26.12.2026 — у кінець, щоб номери 1–51 лишилися ті самі
    ("w4", "f", "Шайба M4", "M4 washer", "DIN 125, Ø9 × 0,8 | DIN 125, Ø9 × 0.8", dict(rail=4)),
    # додано 27.12.2026: заводська плата замість макетної (№ 19), одна з двох на вибір — документ 8, папка pcb
    ("pcb2", "e", "Плата заводська двостороння", "Factory board, two-layer", "", dict(alt=1)),
    ("pcb1", "e", "Плата заводська одностороння", "Factory board, single-sided", "", dict(alt=1)),
    # додано 27.12.2026, випуск 7: новий корпус блока; усе помаранчеве — окремі суцільні деталі
    ("frame", "p", "Рамка блока", "Box frame", "box-frame_x1", dict(box=1)),
    ("dial", "p", "Диск керування", "Control dial", "box-dial_x1", dict(box=1)),
    ("insz", "p", "Вставка Z (зум)", "Insert Z (zoom)", "motor-insert-z_x1", dict(motor=.5)),
    ("insf", "p", "Вставка F (фокус)", "Insert F (focus)", "motor-insert-f_x1", dict(motor=.5)),
    ("m3x25", "f", "Гвинт M3 × 25 потайний", "M3 × 25 countersunk screw", "DIN 7991", dict(box=2)),
    # додано 28.12.2026: друковане кріплення кронштейнів (ABS) — замість гвинтів, гайок і шайб M4, на вибір — документ 10
    ("astud", "p", "Шпилька кронштейна", "Bracket stud", "arm-stud_x4", dict(alt=4)),
    ("anut", "p", "Гайка шпильки", "Stud nut", "arm-nut_x4", dict(alt=4)),
    ("acomb", "p", "Замок-гребінка", "Lock comb", "arm-lock_x2", dict(alt=2)),
    ("akey", "p", "Ключ гайок", "Nut key", "arm-key_x1", dict(alt=1)),
    # і решта кріплення, більшого за M3: гвинти 1/4″, гайка 1/4″, гвинти й гайки M5 — теж на вибір
    ("pscr", "p", "Гвинт друкований", "Printed screw", "printed-screw_x3", dict(alt=3)),
    ("pnut", "p", "Гайка блока", "Box nut", "box-nut_x1", dict(alt=1)),
    ("pbolt", "p", "Болт хомута", "Clamp bolt", "clamp-bolt-37_x2 | clamp-bolt-44_x2 | clamp-bolt-52_x2", dict(alt=2)),
    ("pcnut", "p", "Гайка хомута", "Clamp nut", "clamp-nut_x2", dict(alt=2)),
]
# без номера: дрібні деталі плати (їхнє ім'я — позначення на схемі), вузли, ваша техніка
Q = {
    "f1": ("Запобіжник F1", "Fuse F1"), "d1": ("Діод D1", "Diode D1"), "c12": ("Конденсатори C1, C2", "Capacitors C1, C2"), "c1": ("Конденсатор C1", "Capacitor C1"), "c34": ("Конденсатори C3, C4", "Capacitors C3, C4"), "r15": ("Резистори R1–R5", "Resistors R1–R5"),
    "ubox": ("Блок керування", "Control box"), "uz": ("Блок мотора ЗУМ", "ZOOM motor unit"), "uf": ("Блок мотора ФОКУС", "FOCUS motor unit"), "uclamp": ("Хомут", "Clamp"),
    "camera": ("Камера BMPCC 4K", "BMPCC 4K camera"), "cage": ("Клітка Tilta TA-T01-B", "Tilta TA-T01-B cage"), "handle": ("Ручка клітки TA-QRTH", "TA-QRTH cage handle"), "lens": ("Об’єктив", "Lens"), "head": ("Голова Zifon YT-1500 Pro", "Zifon YT-1500 Pro head"), "leg": ("Ніжка стійки", "Stand leg"), "stand": ("Стійка", "Stand"),
}


class Item:
    def __init__(s, n, k, g, uk, en, f, use):
        s.n, s.key, s.g, s.uk, s.en, s.use = n, k, g, uk, en, use; s.name = (uk, en)[L_]; a = f.split(" | ")
        s.files = a if g == "p" else []; s.std = "" if g == "p" else a[-1] if L_ and len(a) > 1 else a[0]
    @property
    def total(s): return sum(v * (2 if k == "motor" else 1) for k, v in s.use.items())


I = {r[0]: Item(i + 1, *r) for i, r in enumerate(P)}; BYN = {v.n: v for v in I.values()}
name = lambda k: I[k].name if k in I else Q[k][L_]
num = lambda k: I[k].n if k in I else None

# ім'я деталі на знімку (cad/render) → ключі, якими її дозволено підписати. Інший підпис зупинить складання документа.
SNAP = [(re.compile("^(?:%s)$" % a), b.split()) for a, b in (
    ("base", "base ubox"), ("lid", "lid"), ("knob2?", "knob"), (r"button\d", "button"), ("frame", "frame"), ("dial", "dial"), ("z_ins|insz", "insz uz"), ("f_ins|insf", "insf uf"), ("cbase|cb", "cbase uclamp"), ("cjaw|cj", "cjaw uclamp"), ("shoe", "shoe"), ("rail|rt", "rail"), ("armr", "armr"), ("arml", "arml"), ("band|tongue|ub_[a-z]", "band"), ("us_[a-z]", "spacer"),
    ("body", "mbody"), ("z_body", "mbody uz"), ("f_body", "mbody uf"), ("cap", "capz capf"), ("capi", "insz insf"), ("capiz", "insz"), ("capif", "insf"), ("z_cap|capz", "capz uz"), ("f_cap|capf", "capf uf"), (r"(?:[zf]_)?pinion|pin-?\d+", "pinion"), ("rz|ring_.z", "ringz"), ("rf|ring_.f", "ringf"), ("ring", "ringz ringf"), ("ub.*|z_uni1|band|tongue", "band"), ("us.*", "spacer"),
    ("perfboard", "board"), ("pcb", "pcb1 pcb2"), ("nano", "nano"), ("tmc_[zf]", "tmc"), ("mp1584", "mp"), ("nrf", "nrf"), ("oled|screen", "oled"), ("dc(?:_nut)?", "dc"), ("gx_[zf](?:_nut)?", "gx"), ("plug_[zf]", "plug"), ("plug_dc", "cpwr"), ("(?:[zf]_)?motor", "motor"),
    (r"astud\d?", "astud"), (r"anut\d?", "anut"), ("acomb", "acomb"), ("akey", "akey"), (r"pscr\d?", "pscr"), ("pnut", "pnut"), (r"pbolt\d*", "pbolt"), (r"pcnut\d?", "pcnut"), ("ins.*", "ins"), ("m3x6_btn", "m3x6b"), ("m3x6_cap", "m3x6"), ("m3x8_csk", "m3x8c"), ("m3x8_cap", "m3x8"), ("m3x16_csk", "m3x16"), ("m4x10_csk", "m4x10"), ("m4x20_cap", "m4x20"), ("nut_m4", "nm4"), (r"m5x\d+_cap", "m5"), ("nut_m5", "nm5"), ("q20_low", "qlow"), ("washer_m6", "w6"), ("washer_m4", "w4"), (r"[zf]_m4w\d", "w4"), ("q20_cap", "qcl"), (r"scr_pcb\d", "m3x6b"), (r"scr_mod\d|ear\d?", "m3x6"), (r"scr_lid\d", "m3x25"), (r"m3sh\d", "m3x8c"), (r"cscr\d|m3cl", "m3x8"), (r"[zf]_m3l\d", "m3x16"), (r"m4c\d", "m4x10"), (r"[zf]_m4f\d", "m4x20"), (r"[zf]_m4n\d", "nm4"), (r"m5s\d", "m5"), (r"m5n\d", "nm5"), (r"q\d", "qlow"), (r"qw\d", "w6"), ("q_cl", "qcl"), ("nut_q", "nq"),
    ("c_zoom|z_cable", "czoom"), ("c_foc|f_cable", "cfoc"), ("cable", "czoom cfoc"), ("c_pwr", "cpwr"), (r"tie\d|(?:[zf]_)?zip", "tie"), (r"(?:[zf]_)?spl\d", "shrink"), ("tape", "foam"), (r"strip.*|rub-?\d+", "rub"), ("rubw", "rubw"),
    ("f1", "f1"), ("d1", "d1"), ("c1", "c12 c1"), ("c2", "c12"), ("c[34]", "c34"), (r"r\d", "r15"), ("camera", "camera"), ("cage", "cage"), ("handle", "handle"), (r"lens(?:-?\d+)?", "lens"), ("head", "head"), ("stand", "leg stand"), ("leg", "leg"))]
# кронштейн на знімку: z_arm / f_arm — під мотор ЗУМ / ФОКУС; який із двох файлів там стоїть — залежить від об'єктива (cad/render/fzrig.py, arm())
def allowed(shot, part):
    if part in ("z_arm", "f_arm"): return [{"z": "arml", "f": "armr"}[part[0]] if "lumix" in shot else {"z": "armr", "f": "arml"}[part[0]]]
    r = [b for a, b in SNAP if a.match(part)]; assert r, "невідома деталь знімка: %s (%s)" % (part, shot); return r[0]


# слова, одне з яких має стояти перед номером у тексті (початок слова, малими літерами): укр. / англ.
STEM = {
    "base": ("основ", "base"), "lid": ("кришк|кришок|кришц", "lid"), "knob": ("ручк|ручок|ручц", "knob"), "button": ("кнопк|кнопок|кнопц", "button"), "frame": ("рамк|рамок|рамц", "frame"), "dial": ("диск", "dial"), "insz": ("вставк|вставок|вставц", "insert"), "insf": ("вставк|вставок|вставц", "insert"), "m3x25": ("m3 × 25", "m3 × 25"), "cbase": ("основ", "base"), "cjaw": ("притиск", "jaw"), "shoe": ("башмак", "shoe"), "rail": ("планк|планц", "rail"), "armr": ("кронштейн", "bracket"), "arml": ("кронштейн", "bracket"),
    "mbody": ("корпус", "housing"), "capz": ("кришк|кришок|кришц", "cover"), "capf": ("кришк|кришок|кришц", "cover"), "pinion": ("шестерн", "pinion"), "ringz": ("кільц|кілец", "ring"), "ringf": ("кільц|кілец", "ring"), "band": ("стрічк|стрічок|стрічц", "band"), "spacer": ("проставк|проставок|проставц", "spacer"),
    "board": ("плат", "board"), "nano": ("nano", "nano"), "tmc": ("драйвер", "driver"), "mp": ("mp1584", "mp1584"), "nrf": ("радіомодул", "radio module"), "oled": ("oled", "oled"), "dc": ("гнізд", "socket"), "gx": ("гнізд|gx12", "socket|gx12"), "plug": ("вилк|вилок|вилц", "plug"), "motor": ("мотор", "motor"),
    "ins": ("вставк|вставок|вставц", "insert"), "m3x6b": ("m3 × 6", "m3 × 6"), "m3x6": ("m3 × 6", "m3 × 6"), "m3x8c": ("m3 × 8", "m3 × 8"), "m3x8": ("m3 × 8", "m3 × 8"), "m3x16": ("m3 × 16", "m3 × 16"), "m4x10": ("m4 × 10", "m4 × 10"), "m4x20": ("m4 × 20", "m4 × 20"), "nm4": ("гайк|гайок|гайц", "nut"), "m5": ("m5", "m5"), "nm5": ("гайк|гайок|гайц", "nut"),
    "qlow": ("1/4″", "1/4″"), "w6": ("шайб", "washer"), "qcl": ("1/4″", "1/4″"), "nq": ("гайк|гайок|гайц", "nut"), "czoom": ("кабел", "cable"), "cfoc": ("кабел", "cable"), "cpwr": ("кабел", "cable"), "tie": ("стяжк|стяжок|стяжц", "tie"), "shrink": ("термоусад", "heat-shrink"), "foam": ("скотч", "tape"), "rub": ("гум", "rubber"), "rubw": ("шайб", "washer"), "w4": ("шайб", "washer"), "pcb2": ("плат", "board"), "pcb1": ("плат", "board"),
    "astud": ("шпильк|шпильок|шпильц", "stud"), "anut": ("гайк|гайок|гайц", "nut"), "acomb": ("замк|замок|замц|гребін", "comb"), "akey": ("ключ", "key"),
    "pscr": ("гвинт", "screw"), "pnut": ("гайк|гайок|гайц", "nut"), "pbolt": ("болт", "bolt"), "pcnut": ("гайк|гайок|гайц", "nut")}
assert set(STEM) == set(I)
def stem_ok(k, before): return bool(re.search(STEM[k][L_], before.lower()))


if __name__ == "__main__":
    for v in I.values(): print("%2d  %-9s %-30s %-28s %g  %s" % (v.n, v.key, v.uk, v.en, v.total, " | ".join(v.files) or v.std))
