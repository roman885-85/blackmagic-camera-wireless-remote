#!/usr/bin/env python3
"""Усі столи файлу одним знімком — видно, що в ньому є: python3 -B overview.py <тека картинок tools/bambu/pics.py>  → pics/{uk,en}/all-<файл>.jpg
   Під кожним столом — назва і номери деталей; назви й номери — з tools/bambu/plan.py. Малює headless Chrome."""
import base64, collections, html, os, pathlib, sys, time
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); B = os.path.abspath(H + "/../.."); sys.path[:0] = [B + "/tools/flash-wizard/test", B + "/tools/bambu"]
import plan
from chrome import Chrome, Page
W, COLS = 2200, {"FZ-1_usi-detali": 4, "Korpus-mosta_usi-detali": 3}
CSS = '*{margin:0;box-sizing:border-box}body{width:%dpx;background:#fff;font:29px/1.2 "PT Sans";color:#22272b;padding:22px}.g{display:grid;gap:26px 22px}figure img{width:100%%;display:block}figcaption{display:flex;gap:12px;align-items:flex-start;margin-top:4px}b{background:#22272b;color:#fff;border-radius:9px;min-width:46px;text-align:center;padding:5px 9px 2px;font-size:30px;line-height:1}i{font-style:normal;background:#ee7f00;color:#fff;border-radius:99px;padding:3px 11px 0;font-weight:700;font-size:25px;white-space:nowrap}span{display:block}.n{display:flex;flex-wrap:wrap;gap:7px;margin-top:7px}.s{align-self:center;padding:0 24px;font-size:40px;line-height:1.3}.s strong{display:block;font-size:92px;line-height:1;color:#ee7f00}' % W
WORD = {"uk": ("деталей", "на %d столах", "Номери — ті самі, що на рисунках і в списках деталей."), "en": ("parts", "on %d plates", "The numbers are the same as in the drawings and parts lists.")}


def page(f, lang, src, cols):
    pl = plan.FILES[f][2]; nm = plan.names(); c = []; l = 0 if lang == "uk" else 1
    for n, p in enumerate(pl, 1):
        q = collections.Counter(nm[it[0]][0] for it in p[2]); t = "".join("<i>%s%s</i>" % (k, " ×%d" % v if v > 1 else "") for k, v in sorted(q.items(), key=lambda x: (len(x[0]), x[0])))
        c.append('<figure><img src="%s"><figcaption><b>%d</b><div><span>%s</span><div class="n">%s</div></div></figcaption></figure>' % (pathlib.Path("%s/%s-%d-doc.png" % (src, f, n)).as_uri(), n, html.escape(p[l]), t))
    a, b, d = WORD[lang]; q = sum(len(p[2]) for p in pl); a = a if lang == "en" else "деталь" if q % 10 == 1 and q % 100 != 11 else "деталі" if q % 10 in (2, 3, 4) and q % 100 not in (12, 13, 14) else a; c.append('<div class="s"><strong>%d</strong>%s<br>%s<p style="font-size:27px;color:#6b737b;margin-top:18px">%s</p></div>' % (sum(len(p[2]) for p in pl), a, b % len(pl), d))
    return '<!doctype html><meta charset="utf-8"><style>%s.g{grid-template-columns:repeat(%d,1fr)}</style><div class="g">%s</div>' % (CSS, cols, "".join(c))


if __name__ == "__main__":
    src = os.path.abspath(sys.argv[1]); ch = Chrome("--force-color-profile=srgb", "--allow-file-access-from-files"); tmp = os.path.join(os.environ.get("TMPDIR", "/tmp"), "bambu-overview.html")
    for f, cols in COLS.items():
        for lang in ("uk", "en"):
            open(tmp, "w", encoding="utf-8").write(page(f, lang, src, cols)); pg = Page(ch, W, 1200, lang=lang); pg.go(pathlib.Path(tmp).as_uri()); time.sleep(1.2)
            h = int(pg.ch.call("Runtime.evaluate", pg.sid, expression="document.documentElement.scrollHeight", returnByValue=True)["result"]["value"]); pg.ch.call("Emulation.setDeviceMetricsOverride", pg.sid, width=W, height=h, deviceScaleFactor=1, mobile=False); time.sleep(.4)
            d = pg.ch.call("Page.captureScreenshot", pg.sid, format="jpeg", quality=86, clip=dict(x=0, y=0, width=W, height=h, scale=1)); out = os.path.join(H, "pics", lang, "all-%s.jpg" % f.replace("_usi-detali", "")); open(out, "wb").write(base64.b64decode(d["data"])); pg.close(); print(out, W, h)
    ch.close()
