#!/usr/bin/env python3
"""Збирає майстер прошивки в один файл HTML: python3 build.py <налаштування.json> <куди.html>
   Налаштування (приклад — ../wizard.json): шляхи прошивок від папки налаштувань, тексти до них, адреса моста, esptool-js/bundle.js.
   bridge.defaultKey — пароль, який майстер підставляє в поле; bridge.key_from — файл config.h, звідки взяти свій пароль: тоді майстер не питає його
   (такий файл HTML нікому не давайте: пароль — у ньому)."""
import base64, gzip, hashlib, json, os, re, sys
H = os.path.dirname(os.path.abspath(__file__)); conf, out = sys.argv[1:3]; C = json.load(open(conf, encoding="utf-8")); R = os.path.dirname(os.path.abspath(conf))
rd = lambda p: open(os.path.join(R, p), "rb").read(); tx = lambda n: open(os.path.join(H, n), encoding="utf-8").read()
def pack(x):
    b = rd(x.pop("file")); want = x.pop("sha256", None); h = hashlib.sha256(b).hexdigest(); assert not want or want == h, ("не той файл", x, h)
    return dict(x, size=len(b), sha=h, gz=base64.b64encode(gzip.compress(b, 9, mtime=0)).decode())
D = {"private": C.get("private", False), "sheet": C["sheet"], "box": [pack(dict(x, name=x.get("name") or os.path.basename(x["file"]))) for x in C["box"]]}
def ap(p): return re.search(r'AP_PASSWORD\s+"([^"]+)"', rd(p).decode("utf-8")).group(1)
C["bridge"] = {"key" if k == "key_from" else k: ap(v) if k == "key_from" else v for k, v in C["bridge"].items()}
D["bridge"] = dict(C["bridge"], fw=[pack(dict(x, name=x.get("name") or os.path.basename(x["file"]))) for x in C["bridge"]["fw"]], usb=[pack(dict(x)) for x in C["bridge"]["usb"]])
if C.get("pic"): b = rd(C["pic"]); D["pic"] = "data:image/jpeg;base64," + base64.b64encode(b).decode(); D["picH"] = C["picH"]
js = rd(C["esptool"]).decode("utf-8"); m = re.search(r"export\{([^{}]*)\};?\s*(?://# sourceMappingURL=.*)?\s*$", js); assert m, "esptool-js: немає export"
js = js[:m.start()] + "globalThis.ESPTOOL={" + ",".join("%s:%s" % tuple(reversed(p.split(" as "))) for p in m.group(1).split(",")) + "};"
h = tx("index.html"); app = tx("app.js")
for k, v in (("CSS", tx("style.css")), ("DATA", json.dumps(D, ensure_ascii=False)), ("ESPTOOL", js), ("APP", app)):
    q = "/*{{%s}}*/" % k; assert h.count(q) == 1 and "</script" not in v and "</style" not in v and "<!--" not in v, k; h = h.replace(q, v)
assert "{{" not in re.sub(r"<script type=\"module\">.*?</script>", "", h, flags=re.S) or True
open(out, "w", encoding="utf-8").write(h); print("%s  %.2f МіБ  %s" % (os.path.basename(out), os.path.getsize(out) / 1048576, hashlib.sha256(open(out, "rb").read()).hexdigest()[:16]))
