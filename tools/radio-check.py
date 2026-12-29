#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Перевірка радіо моста й блока FZ-1 / Radio check of the bridge and the FZ-1 unit (bridge 2.2.19+, unit 3.1.2+)

  radio-check.py <адреса моста> beacon [4,3,2,1,0]        сила сигналу обох модулів, дБм: кожен на мить стає маячком Bluetooth, його чує ESP32 моста
  radio-check.py <адреса моста> points "82.0.4.4;…" [100] міст і блок разом переходять: канал . швидкість (0 = 1М, 1 = 2М, 2 = 250К) . потужність моста . потужність блока (0…4)
  radio-check.py <адреса моста> channels [швидкість] [потужність]   усі канали з кроком 5

Нічого не зберігається: блок сам вертається на свій канал. Не починати, коли камера пише або головою керують.
Норма, коли блок ближче за метр: маячок блока −30…−50 дБм; спроби на потужності 1 (−4 дБм) в обидва боки — понад 95 %.
"""
import json, os, sys, time, urllib.error, urllib.request

if len(sys.argv) < 3: sys.exit(__doc__)
HOST = "http://" + sys.argv[1].replace("http://", "").strip("/"); MODE = sys.argv[2]; ARG = sys.argv[3:]
RATE = ["1М", "2М", "250К"]; DBM = {4: "7 дБм", 3: "4 дБм", 2: "1 дБм", 1: "−4 дБм", 0: "−12 дБм"}

def get(path, limit=6):
    try: return json.load(urllib.request.urlopen(HOST + path, timeout=limit))
    except urllib.error.HTTPError as e: return {"ok": False, "error": e.read().decode()[:80]}

def busy():
    if get("/api/state").get("rec"): return "камера пише"
    p = get("/api/ptz")
    if p["move"]["active"] or p["prog"]["bank"] >= 0: return "голова їде"
    log = os.path.expanduser("~/Library/Logs/BMPCC Control/ptz.log")            # журнал програми на Mac: чи не керують пультом просто зараз
    if os.path.exists(log):
        last = [x for x in open(log, encoding="utf-8", errors="replace").read()[-60000:].split("\n") if x and "запит" not in x and "ONVIF" not in x]
        try:
            ago = time.time() - time.mktime(time.strptime(last[-1][:19], "%Y-%m-%d %H:%M:%S"))
            if ago < 15: return "пультом керували %.0f с тому" % ago
        except (ValueError, IndexError): pass
    return ""

def wait(limit):
    t = time.time(); a = {}
    while time.time() - t < limit:
        time.sleep(0.6); a = get("/api/ptz/air")
        if "air" in a and not a["air"]["busy"] and not a["ear"]["on"]: break
    return a

why = busy()
if why: sys.exit("не зараз: " + why)
if MODE == "beacon":
    print("сила маячків у приймачі ESP32 моста, дБм (скільки почуто; найслабший…найсильніший): 2402 / 2426 / 2480 МГц")
    for who, name in (("own", "міст"), ("unit", "блок")):
        for p in [int(x) for x in (ARG[0] if ARG else "4,3,2,1,0").split(",")]:
            ms = 1000 if who == "own" else 1500
            r = get("/api/ptz/air?beacon=%s&pwr=%d&ms=%d" % (who, p, ms))
            if not r.get("ok"): print(name, DBM[p], "відмова:", r.get("error")); time.sleep(1.5); continue
            time.sleep(ms / 1000 + 0.4); a = wait(6)
            print("%-5s %-8s" % (name, DBM[p]), "   ".join("%6.1f (%3d; %d…%d)" % (x[1], x[0], x[2], x[3]) if x[0] else "  не чути          " for x in a["ear"][who]), a["air"]["err"])
elif MODE in ("points", "channels"):
    if MODE == "channels":
        r = int(ARG[0]) if ARG else 0; p = int(ARG[1]) if len(ARG) > 1 else 4; n = 100
        pts = ";".join("%d.%d.%d.%d" % (c, r, p, p) for c in range(0, 126, 5))
    else: pts = ARG[0]; n = int(ARG[1]) if len(ARG) > 1 else 100
    r = get("/api/ptz/air?points=%s&n=%d" % (pts, n))
    if not r.get("ok"): sys.exit("відмова: %s" % r.get("error"))
    a = wait(75)["air"]
    if a["err"]: print("помилка:", a["err"])
    print("канал  МГц швидк. міст→блок | вдалих спроб | блок чує міст | міст чує відповідь | відповідей, сильніших за −64 дБм")
    for ch, rt, mine, its, tuned, sent, ok, half, mute, loud in a["points"]:
        if not sent: print("%5d %d %-5s не міряно" % (ch, 2400 + ch, RATE[rt])); continue
        lost = sent - ok; up = (ok + lost * half / (half + mute)) / sent if half + mute else (1 if not lost else None)
        print("%5d %d %-5s  %d → %d  | %3.0f %% (%d/%d) | %s | %s | %d%s" % (ch, 2400 + ch, RATE[rt], mine, its, 100 * ok / sent, ok, sent,
              "%3.0f %%" % (100 * up) if up is not None else "  ?  ", "%3.0f %%" % (100 * ok / (sent * up)) if up else "  ?  ", loud, "" if tuned else "  (блок не підтвердив перехід)"))
else: sys.exit(__doc__)
