# -*- coding: utf-8 -*-
# Час і пластик кожного стола — зі звітів перевірки (check.py): python3 -B times.py <тека звітів> [тека …] → times.json
# {файл: {стіл: {принтер: [хвилини, грами котушки 1, грами котушки 2]}}}; набір під інший пластик має ключ «X1C_ABS»
import glob, json, os, sys
import plan, presets
if __name__ == "__main__":
    r = {}; KEYS = [k + plan.tail(t) for k in presets.PRINTERS for t in plan.PLASTIC]
    for d in sys.argv[1:]:
        for f in sorted(glob.glob(os.path.join(d, "**", "*.json"), recursive=True)):
            k = next((p for p in KEYS if os.path.basename(f).endswith("_%s.json" % p)), None); j = json.load(open(f, encoding="utf-8")) if k else None
            if not k or "plates" not in j: continue
            assert not j["bad"], "%s: %s" % (f, j["bad"])
            for q in j["plates"]: r.setdefault(os.path.basename(f)[:-len("_%s.json" % k)], {}).setdefault(str(q["plate"]), {})[k] = [round(q["time"] / 60), round(q["grams"].get("1", 0), 1), round(q["grams"].get("2", 0), 1)]
    for f in r:
        for p in r[f]: assert set(presets.PRINTERS) <= set(r[f][p]), "%s, стіл %s: немає %s" % (f, p, set(presets.PRINTERS) - set(r[f][p]))
    kinds = [set(k for k in r[f][p] if k not in presets.PRINTERS) for f in r for p in r[f]]; assert all(k == kinds[0] for k in kinds), "набір під інший пластик неповний: %s" % kinds
    json.dump(r, open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "times.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1, sort_keys=True); print("файлів %d, столів %d, інші пластики: %s" % (len(r), sum(len(v) for v in r.values()), ", ".join(sorted(kinds[0])) or "—"))
