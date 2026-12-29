# -*- coding: utf-8 -*-
# Час і пластик кожного стола — зі звітів перевірки (check.py): python3 -B times.py [--add] <тека звітів> [тека …] → times.json
# {файл: {стіл: {принтер: [хвилини, грами]}}}; набір під інший пластик має ключ «X1C_ABS». --add — доповнити готовий times.json, а не скласти заново
import glob, json, os, sys
import plan, presets
if __name__ == "__main__":
    OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "times.json"); a = sys.argv[1:]; add = "--add" in a; r = json.load(open(OUT, encoding="utf-8")) if add else {}; KEYS = [k + plan.tail(t) for k in presets.PRINTERS for t in plan.PLASTIC]
    for d in a:
        if d == "--add": continue
        for f in sorted(glob.glob(os.path.join(d, "**", "*.json"), recursive=True)):
            b = os.path.basename(f)[:-5]; fk = max((x for x in plan.FILES if b.startswith(x + "_")), key=len, default=""); k = b[len(fk) + 1:-len(plan.issue(fk)) - 1] if fk and b.endswith("_" + plan.issue(fk)) else None; k = k if k in KEYS else None; j = json.load(open(f, encoding="utf-8")) if k else {}
            if not k or "plates" not in j: continue
            assert not j["bad"], "%s: %s" % (f, j["bad"])
            for q in j["plates"]: r.setdefault(fk, {}).setdefault(str(q["plate"]), {})[k] = [round(q["time"] / 60), round(q["grams"]["1"], 1)]
    ABS = {k + plan.tail("ABS") for k in plan.FAMILY if k not in presets.OPEN}                       # ABS — на всіх закритих принтерах, ASA і PLA — лише X1C
    for f in r:
        need = set(plan.ONLY.get(f, presets.PRINTERS)) | ABS
        for p in r[f]: assert need <= set(r[f][p]), "%s, стіл %s: немає %s" % (f, p, need - set(r[f][p]))
    kinds = {f: [set(k for k in r[f][p] if k not in presets.PRINTERS) for p in r[f]] for f in r}; assert all(x == v[0] for v in kinds.values() for x in v) and all(v[0] == kinds[next(iter(kinds))][0] for f, v in kinds.items() if f not in plan.ONLY), "набір під інший пластик неповний: %s" % kinds
    json.dump(r, open(OUT, "w", encoding="utf-8"), ensure_ascii=False, indent=1, sort_keys=True); print("файлів %d, столів %d: %s" % (len(r), sum(len(v) for v in r.values()), "; ".join("%s — %d наборів" % (f, len(r[f]["1"])) for f in sorted(r))))
