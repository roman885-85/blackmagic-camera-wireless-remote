#!/usr/bin/env python3
"""Чи є кожен напис у лапках з інструкції моста в коді: у прошивці, на вебсторінці, у програмі або в майстрі.  python3 check_labels.py"""
import glob, os, re, sys
H = os.path.dirname(os.path.abspath(__file__)); B = os.path.dirname(os.path.dirname(H)); UI = B + "/clients/app/shared/src/ua/bmpcc/control/ui/"
files = glob.glob(B + "/src/*.cpp") + glob.glob(B + "/src/*.h") + [B + "/clients/web/i18n.js", B + "/clients/web/ui.js", UI + "Strings.kt", UI + "Help.kt", B + "/tools/flash-wizard/src/app.js"]
n = lambda x: re.sub(r"\s+", " ", x.replace("\u2019", "'").replace("\u2011", "-").replace("\u2026", "...").replace("\\n", " ")).lower()
src = n("\n".join(open(f, encoding="utf-8", errors="replace").read() for f in files)); bad = 0
for l, rx in (("uk", r"«([^»]+)»"), ("en", r"“([^”]+)”")):
    miss = [q for q in dict.fromkeys(re.findall(rx, open(H + "/md/bridge.%s.md" % l, encoding="utf-8").read())) if n(q) not in src]; print(l, "немає в коді:", miss or "—"); bad += len(miss)
