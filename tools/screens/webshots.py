#!/usr/bin/env python3
"""Знімки вебсторінки моста (docs/bridge/web) з імітатора, українською та англійською.
   python3 webshots.py [куди PNG]      NODE — node, якщо його немає в PATH.  Потрібен Google Chrome.
   Chrome бачить лише 127.0.0.1: решту адрес веде в глухий кут, щоб сторінка не знайшла справжній міст у мережі."""
import json, os, shutil, subprocess, sys, tempfile, time, urllib.request
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(os.path.dirname(H)); sys.path.insert(0, R + "/tools/flash-wizard/test")
from chrome import *
out = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else R + "/docs/bridge/web"; os.makedirs(out, exist_ok=True); NODE = os.environ.get("NODE") or shutil.which("node"); port = 8931
if not NODE: raise SystemExit("немає node: вкажіть NODE=/шлях/node")
def get(u): return urllib.request.urlopen("http://127.0.0.1:%d%s" % (port, u), timeout=5).read().decode()
U = "http://127.0.0.1:%d/?host=127.0.0.1:%d" % (port, port)
def click(p, *names):
    for n in names:
        if not p.eval("(()=>{const N=%s;const e=[...document.querySelectorAll('button,a,[role=tab]')].find(x=>x.offsetParent&&x.innerText.trim()===N);if(!e)return false;e.click();return true})()" % json.dumps(n)): raise SystemExit("немає кнопки " + n)
        time.sleep(.6)
m = subprocess.Popen(["nice", "-n", "15", NODE, R + "/clients/tools/mock-bridge.mjs", str(port)], env=dict(os.environ, TMPDIR=tempfile.mkdtemp(prefix="bmpcc-mock-")), stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
try:
    print(m.stdout.readline().decode().strip()); get("/api/mockfz?on=1")
    c = Chrome("--proxy-server=127.0.0.1:9", "--proxy-bypass-list=127.0.0.1", "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1")
    for lang, tabs in (("uk", [("dash", "Пульт"), ("ctl", "Управління"), ("sys", "Система"), ("mon", "Монітор")]), ("en", [("dash", None), ("ctl", None), ("sys", None), ("mon", None)])):
        p = Page(c, w=1180, h=760, lang=lang); p.go(U); time.sleep(1.5)
        p.eval("localStorage.setItem('bmpcc.lang', %s)" % json.dumps(json.dumps(lang))); p.go(U); time.sleep(2.5)
        if lang == "en":
            names = p.eval("[...document.querySelectorAll('button,a,[role=tab]')].map(e=>e.innerText.trim()).filter(Boolean).slice(0,14).join('|')").split("|")
            k = {"dash": 0, "ctl": 7, "sys": 8, "mon": 3}; base = next(i for i, x in enumerate(names) if x in ("EN",)) + 1; tabs = [(t, names[base + k[t]]) for t, _ in tabs]
        for t, n in tabs: click(p, n); time.sleep(.8); p.shot("%s/%s-%s.png" % (out, t, lang)); print(lang, t, n)
        e = [x for x in p.errors if "favicon" not in x]; assert not e, e[:3]
        q = Page(c, w=390, h=820, lang=lang, mobile=True); q.go(U); time.sleep(1); q.eval("localStorage.setItem('bmpcc.lang', %s)" % json.dumps(json.dumps(lang))); q.go(U); time.sleep(2.5); q.shot("%s/phone-%s.png" % (out, lang))
    c.close()
finally:
    m.terminate(); m.wait(5)
