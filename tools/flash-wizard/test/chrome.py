"""Chrome без вікна через DevTools: маленький клієнт без зовнішніх бібліотек."""
import base64, itertools, json, os, socket, struct, subprocess, tempfile, threading, time
APP = os.environ.get("CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
class WS:
    def __init__(s, host, port, path):
        s.k = socket.create_connection((host, port)); s.k.sendall(("GET %s HTTP/1.1\r\nHost: %s:%d\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n\r\n" % (path, host, port, base64.b64encode(os.urandom(16)).decode())).encode())
        b = b""
        while b"\r\n\r\n" not in b: b += s.k.recv(4096)
        assert b" 101 " in b.split(b"\r\n")[0], b; s.b = bytearray(b.split(b"\r\n\r\n", 1)[1]); s.l = threading.Lock()
    def send(s, t, op=1):
        d = t.encode() if isinstance(t, str) else t; n = len(d); m = os.urandom(4); h = bytes([0x80 | op]) + (bytes([0x80 | n]) if n < 126 else b"\xfe" + struct.pack(">H", n) if n < 65536 else b"\xff" + struct.pack(">Q", n)) + m
        x = int.from_bytes(d, "big") ^ int.from_bytes((m * (n // 4 + 1))[:n], "big") if n else 0
        with s.l: s.k.sendall(h + (x.to_bytes(n, "big") if n else b""))
    def need(s, n):
        while len(s.b) < n:
            c = s.k.recv(1 << 20)
            if not c: raise EOFError
            s.b += c
        r = bytes(s.b[:n]); del s.b[:n]; return r
    def recv(s):
        out = b""
        while True:
            a, b = s.need(2); n = b & 127; n = struct.unpack(">H", s.need(2))[0] if n == 126 else struct.unpack(">Q", s.need(8))[0] if n == 127 else n; d = s.need(n)
            if a & 15 == 8: raise EOFError
            if a & 15 == 9: s.send(d, 10); continue
            if a & 15 == 10: continue
            out += d
            if a & 0x80: return out.decode()
class Chrome:
    def __init__(s, *flags):
        s.dir = tempfile.mkdtemp(prefix="chr-", dir=os.environ.get("CHROME_TMP")); s.p = subprocess.Popen(["nice", "-n", "15", APP, "--headless=new", "--user-data-dir=" + s.dir, "--remote-debugging-port=0", "--disable-gpu", "--no-first-run", "--no-default-browser-check", "--disable-background-networking", "--disable-component-update", "--disable-sync", "--disable-extensions", "--mute-audio", "--use-mock-keychain", "--password-store=basic", *flags, "about:blank"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        f = s.dir + "/DevToolsActivePort"; e = time.time() + 30
        while not (os.path.exists(f) and open(f).read().count("\n") >= 1): time.sleep(.05); assert time.time() < e, "Chrome не запустився"
        port, path = open(f).read().split("\n")[:2]; s.ws = WS("127.0.0.1", int(port), path); s.n = itertools.count(1); s.r = {}; s.pages = {}; s.c = threading.Condition(); threading.Thread(target=s.loop, daemon=True).start()
    def loop(s):
        try:
            while True:
                m = json.loads(s.ws.recv())
                if "id" in m:
                    with s.c:
                        if m["id"] in s.r: s.r[m["id"]] = m; s.c.notify_all()
                elif m.get("sessionId") in s.pages: s.pages[m["sessionId"]].event(m["method"], m["params"])
        except (EOFError, OSError): pass
    def cast(s, method, params, sid=None): i = next(s.n); s.ws.send(json.dumps(dict({"id": i, "method": method, "params": params}, **({"sessionId": sid} if sid else {}))))
    def call(s, method, sid=None, **params):
        i = next(s.n)
        with s.c: s.r[i] = None
        s.ws.send(json.dumps(dict({"id": i, "method": method, "params": params}, **({"sessionId": sid} if sid else {})))); e = time.time() + 60
        with s.c:
            while s.r[i] is None: assert s.c.wait(max(.01, e - time.time())), "немає відповіді на " + method
            m = s.r.pop(i)
        assert "error" not in m, (method, m.get("error")); return m["result"]
    def close(s):
        try: s.cast("Browser.close", {})
        except OSError: pass
        try: s.p.wait(10)
        except subprocess.TimeoutExpired: s.p.terminate()
class Page:
    def __init__(s, chrome, w=1100, h=1000, dark=False, lang=None, mobile=False):
        s.ch = chrome; ctx = chrome.call("Target.createBrowserContext")["browserContextId"]; t = chrome.call("Target.createTarget", url="about:blank", browserContextId=ctx)["targetId"]; s.ctx = ctx
        s.sid = chrome.call("Target.attachToTarget", targetId=t, flatten=True)["sessionId"]; chrome.pages[s.sid] = s; s.on = {}; s.errors = []; s.dialogs = []
        for d in ("Page", "Runtime", "Log", "DOM"): s.call(d + ".enable")
        s.call("Emulation.setDeviceMetricsOverride", width=w, height=h, deviceScaleFactor=1, mobile=mobile); s.call("Emulation.setEmulatedMedia", features=[{"name": "prefers-color-scheme", "value": "dark" if dark else "light"}])
        if lang: s.call("Emulation.setUserAgentOverride", userAgent=s.eval("navigator.userAgent").replace("Headless", ""), acceptLanguage=lang)
    def call(s, m, **p): return s.ch.call(m, s.sid, **p)
    def cast(s, m, **p): s.ch.cast(m, p, s.sid)
    def event(s, m, p):
        if m == "Runtime.exceptionThrown": d = p["exceptionDetails"]; s.errors.append(d.get("exception", {}).get("description") or d["text"])
        elif m == "Runtime.consoleAPICalled" and p["type"] == "error": s.errors.append("console: " + " ".join(str(a.get("value", a.get("description"))) for a in p["args"]))
        elif m == "Log.entryAdded" and p["entry"]["level"] == "error": s.errors.append("log: %s %s" % (p["entry"]["text"], p["entry"].get("url", "")))
        elif m == "Page.javascriptDialogOpening": s.dialogs.append(p["type"]); s.cast("Page.handleJavaScriptDialog", accept=False)
        if m in s.on: s.on[m](p)
    def eval(s, js, wait=True):
        r = s.call("Runtime.evaluate", expression=js, awaitPromise=wait, returnByValue=True)
        assert "exceptionDetails" not in r, (js[:100], r["exceptionDetails"].get("exception", {}).get("description")); return r["result"].get("value")
    def go(s, url): s.call("Page.navigate", url=url); s.wait("document.readyState === 'complete'")
    def wait(s, js, sec=20):
        e = time.time() + sec
        while time.time() < e:
            try:
                v = s.eval("!!(%s)" % js)
                if v: return v
            except AssertionError as x:
                if "context" not in str(x) and "null" not in str(x): raise
            time.sleep(.04)
        raise AssertionError("не дочекалися: %s | на сторінці: %s" % (js[:120], (s.eval("document.querySelector('main')?.innerText") or "")[:300]))
    def click(s, sel):
        p = s.eval("""(() => { const e = typeof %s === 'string' ? document.querySelector(%s) : null; if (!e) return 'немає елемента'; if (e.disabled) return 'вимкнено'; e.scrollIntoView({block: 'center', behavior: 'instant'}); const r = e.getBoundingClientRect(), x = r.x + r.width / 2, y = r.y + r.height / 2, t = document.elementFromPoint(x, y); return e === t || e.contains(t) || t?.contains(e) ? [x, y] : 'перекрито: ' + t?.outerHTML.slice(0, 80); })()""" % (json.dumps(sel), json.dumps(sel)))
        assert isinstance(p, list), (sel, p)
        for t in ("mousePressed", "mouseReleased"): s.call("Input.dispatchMouseEvent", type=t, x=p[0], y=p[1], button="left", clickCount=1)
    def files(s, sel, *paths): s.call("DOM.setFileInputFiles", files=list(paths), objectId=s.call("Runtime.evaluate", expression="document.querySelector(%s)" % json.dumps(sel))["result"]["objectId"])
    def key(s, key, code=None, vk=0, text=None):
        for t in ("keyDown", "keyUp"): s.call("Input.dispatchKeyEvent", type=t, key=key, code=code or key, windowsVirtualKeyCode=vk, **({"text": text} if text and t == "keyDown" else {}))
    def shot(s, path, full=True):
        h = s.eval("Math.ceil(document.documentElement.scrollHeight)"); w = s.eval("innerWidth"); r = s.call("Page.captureScreenshot", format="png", captureBeyondViewport=full, **({"clip": {"x": 0, "y": 0, "width": w, "height": h, "scale": 1}} if full else {})); open(path, "wb").write(base64.b64decode(r["data"]))
    def close(s): s.ch.pages.pop(s.sid, None); s.ch.cast("Target.disposeBrowserContext", {"browserContextId": s.ctx})
