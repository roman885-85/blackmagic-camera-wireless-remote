# -*- coding: utf-8 -*-
# FZ-1 · складання всієї документації в один PDF:  [FZ_LANG=uk|en] [FZ_OUT=<папка знімків>] python3 build.py <підсумок.pdf> [dpi аркушів для перегляду]
# FZ_ONLY=a9_abs FZ_DATE=29.12.2026 — окремо інструкція 10 «Друковане кріплення»
# джерело аркушів — українське; англійський випуск — ті самі аркуші із заміною рядків за en.txt (en.py); номери й назви деталей — тільки з parts.py
import sys, os, subprocess, time
sys.dont_write_bytecode = True; D = os.path.dirname(os.path.abspath(__file__)); L = os.environ.setdefault("FZ_LANG", "uk"); W = os.environ.setdefault("FZ_WORK", "/tmp/fz1-sborka-" + L); sys.path.insert(0, D)
if L == "en":
    import en
    os.environ["FZ_SRC"] = D; os.environ["FZ_DOCS"] = en.make(D, W + "/listy-" + L); sys.path.insert(0, W + "/listy-" + L)
import fzdoc
MODS = "a1_general a1b_order a2_box a3_board a4_wiring a5_motor a6_mech a7_make a8_start".split()
for m in os.environ.get("FZ_ONLY", " ".join(MODS)).split(): __import__(m)
# порядок аркушів — порядок роботи
ORDER = "toc all sb on_leg on_handle block dims dims2 | order measure print_set print_tab buy screws | board_top board_pow board_sig board_tab board_sol wiring | box_sb box_sec box_lay box_fix box_lid box_st1 box_st2 box_st3 | conn motor_sb motor_cut motor_st | rail_sb rail_fl rail_jt nikon lumix oly rings uni | clamp shoe | on menu limits trouble".replace("|", "").split()
K = {q["key"]: q for q in fzdoc.PAGES if q["key"]}; miss = set(ORDER) ^ set(K)
if miss and "FZ_ONLY" not in os.environ: raise SystemExit("порядок аркушів: зайві або пропущені ключі: %s" % " ".join(sorted(miss)))
fzdoc.PAGES[:] = [q for q in fzdoc.PAGES if not q["key"]] + [K[k] for k in ORDER if k in K] + [q for q in fzdoc.PAGES if q["key"] and q["key"] not in ORDER]
out = os.path.abspath(sys.argv[1]); os.makedirs(fzdoc.W, exist_ok=True); h = fzdoc.W + "/FZ-1.html"; t = time.time(); fzdoc.write(h, os.environ.get("FZ_DATE") or {"uk": "29.12.2026", "en": "29 Dec 2026"}[L]); r = fzdoc.check(h)
bad = [l for l in r.split("\n") if "ВЫЛЕЗЛО" in l or "не сработала" in l]; print("\n".join(bad) or "нічого не вилізло"); print("вільно внизу, мм:", " ".join(l.split(": низ ")[1].split(" ")[0] for l in r.split("\n") if ": низ " in l))
print("\n".join("УВАГА: " + w for w in fzdoc.WARN) or "зауважень до підписів немає")
if "FZ_ONLY" not in os.environ:                                                # номери аркушів і таблиці — для малих інструкцій
    import json; json.dump(dict(fzdoc.DATA, sheets={q["key"]: i + 1 for i, q in enumerate(fzdoc.PAGES) if q["key"]}, pages=len(fzdoc.PAGES)), open(D + "/tablytsi-%s.json" % L, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
fzdoc.pdf(h, out); print("%d аркушів, %.1f МБ, %.0f с" % (len(fzdoc.PAGES), os.path.getsize(out) / 1e6, time.time() - t)); print("ключі:", " ".join("%s=%d" % (q["key"], i + 1) for i, q in enumerate(fzdoc.PAGES) if q["key"]))
if len(sys.argv) > 2:                                                           # аркуші картинками — програмою pdfpages (збирається сама)
    pp = fzdoc.W + "/pdfpages"; os.makedirs(fzdoc.W + "/pg", exist_ok=True)
    if not os.path.exists(pp): subprocess.run(["clang", "-O2", "-fobjc-arc", fzdoc.D + "/pdfpages.m", "-framework", "Foundation", "-framework", "CoreGraphics", "-framework", "ImageIO", "-o", pp], check=True)
    subprocess.run([pp, out, fzdoc.W + "/pg/all", sys.argv[2]], check=True, stdout=subprocess.DEVNULL)
