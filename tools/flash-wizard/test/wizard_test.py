"""Проверка мастера в Chrome без окна: настоящие нажатия, подставной порт, имитаторы плат.
   python3 -B wizard_test.py <мастер.html> [номера или слова через запятую]
   Прошивки берутся из самого мастера; плат, кроме подставных, проверка не касается."""
import base64, http.server, json, socket, urllib.parse, os, re, sys, tempfile, threading, time, traceback
sys.dont_write_bytecode = True; H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H); import sim; from chrome import Chrome, Page
HTML = os.path.abspath(sys.argv[1]); ONLY = sys.argv[2] if len(sys.argv) > 2 else ""
DATA = json.loads(re.search(r'<script type="application/json" id="data">(.*?)</script>', open(HTML, encoding="utf-8").read(), re.S).group(1)); PRIV = DATA["private"]; MAC = DATA["bridge"].get("mac") or "24:6f:28:aa:bb:cc"
import gzip; un = lambda e: gzip.decompress(base64.b64decode(e["gz"])); T = tempfile.mkdtemp(prefix="wt-", dir=os.environ.get("CHROME_TMP")); A = T + "/"
for e in DATA["box"]: open(A + e["name"], "wb").write(un(e))
HEX = {e["fw"]: e["name"] for e in DATA["box"]}; FW1, FW2, FW3 = (sim.intel_hex(A + HEX[n]) for n in (1, 2, 3)); APPS = {1: FW1, 2: FW2, 3: FW3}; AVR = json.load(open(H + "/avrdude-6.3.json"))
BR = [un(f) for f in DATA["bridge"]["fw"]]; USB = [(f["at"], un(f)) for f in DATA["bridge"]["usb"]]; KEY = re.search(r'AP_PASSWORD\s*(?:=|\s)\s*"([^"]+)"', open(os.environ.get("BRIDGE_SRC", H + "/../../../src") + "/config.h", encoding="utf-8").read()).group(1) if PRIV else "test-password"
MOCK = open(H + "/mock.js", encoding="utf-8").read(); TIMES = "globalThis.WIZARD_TEST = {alien: 1500, banner: 2500, restart: 200, poll: 150, ready: 3000};"
C = Chrome(); TESTS = []
class _Last(threading.local):
    me = None
    def eval(s, js): return s.me.eval(js) if s.me else ""
LAST = _Last()
def test(name): return lambda f: TESTS.append((name, f)) or f
class W(Page):
    """Страница мастера с подставным портом."""
    def __init__(s, lang="uk", w=1100, h=1000, dark=False, serial=True, hash="", times=TIMES, html=None, tamper=""):
        LAST.me = s; super().__init__(C, w, h, dark, "uk-UA" if lang == "uk" else "en-GB"); s.lang = lang; s.b = {}; s.stop = {}; s.on["Runtime.bindingCalled"] = s.bind; s.call("Runtime.addBinding", name="__sim")
        s.call("Page.addScriptToEvaluateOnNewDocument", source=("" if serial else "globalThis.__noserial = true;") + times + MOCK + tamper); s.go("file://" + (html or HTML).replace("%", "%25").replace("#", "%23").replace(" ", "%20") + (hash and "#" + hash)); s.wait("document.querySelector('main h1')")
    def bind(s, p):
        m = json.loads(p["payload"]); b = s.b[m["id"]]
        if m["op"] == "data":
            d = base64.b64decode(m["b"]); k = s.stop.get(m["id"])
            if k and k(b): s.stop.pop(m["id"]); b.dead = True; s.cast("Runtime.evaluate", expression="__mock.ports[%r].unplug()" % m["id"]); return
            b.feed(d)
        elif m["op"] == "open": b.open(m["baud"])
        elif m["op"] == "sig": b.signals(m["dtr"], m["rts"])
        else: b.close()
    def board(s, id, make, vid=0x1a86):
        s.b[id] = make(lambda d: s.cast("Runtime.evaluate", expression="__rx(%r, %s)" % (id, "null" if d is None else json.dumps(base64.b64encode(d).decode())))); s.eval("__mock.add(%r, %d); __mock.pick = %r" % (id, vid, id)); return s.b[id]
    def do(s, act): s.click("[data-do=%s]" % act)
    def opt(s, group, val): s.click(".opt:has(input[name=%s][value=%s])" % (group, val))
    def h1(s, uk, en, sec=25): t = uk if s.lang == "uk" else en; s.wait("document.querySelector('main h1')?.textContent.includes(%s)" % json.dumps(t), sec)
    def text(s): return s.eval("document.querySelector('main').innerText")
    def has(s, uk, en): t = uk if s.lang == "uk" else en; assert t in s.text(), "нет «%s» в: %s" % (t, s.text()[:400])
    def box(s, job="fw0"): s.do("box"); s.opt("job", job); s.do("boxNext"); s.do("pick")
    def bridge(s, way="wifi", fw="b0"): s.do("bridge"); s.opt("way", way); s.opt("bridge", fw); s.do("brNext")
def nano(**k): k.setdefault("apps", APPS); k.setdefault("fl", FW1); return lambda o: sim.Nano(o, **k)
def esp(**k): k.setdefault("mac", MAC); return lambda o: sim.Esp32(o, **k)
def wrote(b, img): n = (len(img) + 127) // 128; assert bytes(b.fl[:len(img)]) == img, "в плате не та прошивка"; assert bytes(b.fl[len(img):n * 128]) == b"\xff" * (n * 128 - len(img)); assert b.written == n, (b.written, n)
def dump(img):
    """Полная копия памяти платы в .hex — вместе с загрузчиком (0x7800…), как её снимает avrdude"""
    o = []
    for a in range(0, len(img), 16): d = img[a:a + 16]; r = bytes([len(d), a >> 8, a & 255, 0]) + d; o.append(":" + (r + bytes([-sum(r) & 255])).hex().upper())
    return "\n".join(o + [":00000001FF"]) + "\n"
def file(name, data): p = "%s/%s" % (T, name); open(p, "wb" if isinstance(data, bytes) else "w").write(data); return p

# ------------------------------------------------------------ блок FZ-1
@test("блок: прошивка 2, украинский, команды те же, что у avrdude")
def _(lang="uk"):
    p = W(lang); b = p.board("n", nano()); p.box("fw1"); p.h1("Записати прошивку?", "Write the firmware?"); p.has("57600", "57600"); p.has("FZ1-fw2-2026-12-25.hex", "FZ1-fw2-2026-12-25.hex"); assert b.written == 0
    b.cmds.clear(); p.do("boxFlash"); p.h1("Готово: блок працює з прошивкою 2", "Done: the box runs firmware 2"); wrote(b, FW2); p.has("збереглися", "kept"); p.has("аркуш %d" % DATA["sheet"], "sheet %d" % DATA["sheet"])
    a = [c for c in AVR if c != "3020"]; m = [c.hex() for c in b.cmds if c.hex() != "3020"]; assert a == m, ("команды отличаются от avrdude", len(a), len(m), [(x, y) for x, y in zip(a, m) if x != y][:3]); return p
@test("блок: прошивка 2, английский")
def _(): return TESTS[0][1]("en")
@test("блок: прошивка 3 — что дальше")
def _():
    p = W("uk"); b = p.board("n", nano(nrf=1, oled=1)); p.box("fw0"); p.h1("Записати прошивку?", ""); p.has("потрібен міст 2.2.13", ""); p.do("boxFlash"); p.h1("Готово: блок працює з прошивкою 3", ""); wrote(b, FW3); p.has("2.2.13 або новішою", ""); p.has("«Пристрій» → «Оновлення»", ""); return p
@test("блок: вернуть прошивку 1")
def _(): p = W("en"); b = p.board("n", nano(fl=FW2)); p.box("fw2"); p.h1("", "Write the firmware?"); assert "warn" not in p.eval("document.querySelector('main').innerHTML"); p.do("boxFlash"); p.h1("", "Done: the box runs firmware 1"); wrote(b, FW1 + b""); assert "LANGUAGE" not in p.text(); return p
@test("блок: только посмотреть")
def _(): p = W(); b = p.board("n", nano(nrf=1, oled=1, cfg="defaults")); p.box("look"); p.h1("У блоці прошивка 1", ""); p.has("відповідає", ""); p.has("заводські", ""); p.has("Нічого не записано", ""); assert b.written == 0 and "не знайдено" not in p.text(); return p
@test("блок: посмотреть пустой Nano")
def _(): p = W("en"); b = p.board("n", nano(fl=b"")); p.box("look"); p.h1("", "The Nano holds no FZ-1 firmware"); assert b.written == 0; p.do("box"); p.h1("", "FZ-1 box: what to do?"); return p
@test("блок: загрузчик на 115200")
def _(): p = W(); b = p.board("n", nano(speed=115200)); p.box("fw0"); p.h1("Записати прошивку?", ""); p.has("115200", ""); p.do("boxFlash"); p.h1("Готово: блок працює з прошивкою 3", ""); wrote(b, FW3); return p
@test("блок: плата молчит, потом отвечает")
def _():
    p = W(); b = p.board("n", nano(mute=True)); p.box("fw0"); t = time.time(); p.h1("Плата не відповідає", "", 40); p.t = time.time() - t; p.has("Нічого не записано", ""); assert b.written == 0; b.mute = False; p.do("boxCheck"); p.h1("Записати прошивку?", ""); return p
@test("блок: по ошибке подключён мост")
def _(): p = W(); b = p.board("e", esp(fl=dict(USB + [(0x10000, BR[0])]))); p.box("fw0"); p.h1("Це міст BMPCC, а не блок FZ-1", "", 40); p.has("Нічого не записано", ""); assert not b.writes; return p
@test("блок: порт занят, потом свободен")
def _(): p = W("en"); b = p.board("n", nano()); p.eval("__mock.ports.n.busy = true"); p.box("fw0"); p.h1("", "The port is busy"); p.has("", "Nothing was written"); p.eval("__mock.ports.n.busy = false"); p.do("retry"); p.h1("", "Connect the box"); p.do("pick"); p.h1("", "Write the firmware?"); return p
@test("блок: порт не выбран; показать все порты")
def _():
    p = W(); b = p.board("n", nano(), vid=0x9999); p.box("fw0"); p.wait("document.querySelector('main .warn')?.textContent.includes('Порт не вибрано')"); assert p.eval("document.querySelector('main details').open"); assert len(p.eval("__mock.log[0].filters")) == 4; p.do("pickAll"); p.h1("Записати прошивку?", ""); assert p.eval("__mock.log[1].filters") is None; return p
@test("блок: кабель выдернут посреди записи, повтор")
def _():
    p = W(); b = p.board("n", nano()); p.box("fw0"); p.h1("Записати прошивку?", ""); p.stop["n"] = lambda x: x.written > 60; p.do("boxFlash"); p.h1("Зв’язок із платою обірвався", ""); p.has("може лишитися половина прошивки", ""); half = bytes(b.fl); assert half != FW1 and b.written < 223
    b2 = p.board("n2", nano(fl=half)); p.do("retry"); p.do("pick"); p.h1("Записати прошивку?", ""); p.do("boxFlash"); p.h1("Готово: блок працює з прошивкою 3", ""); wrote(b2, FW3); return p
@test("блок: байт записался неверно, повтор")
def _(): p = W("en"); b = p.board("n", nano(flip=0x1234)); p.box("fw0"); p.h1("", "Write the firmware?"); p.do("boxFlash"); p.h1("", "The verification failed"); p.has("", "half of the firmware"); b.written = 0; p.do("retry"); p.do("pick"); p.h1("", "Write the firmware?"); p.do("boxFlash"); p.h1("", "Done: the box runs firmware 3"); wrote(b, FW3); return p
@test("блок: свой файл .hex, чужой файл, заводская копия")
def _():
    p = W(); b = p.board("n", nano()); p.do("box"); assert p.eval("document.querySelector('#file-job').hidden"); p.opt("job", "file"); p.do("boxNext"); p.h1("Блок FZ-1: що зробити?", ""); assert p.eval("document.activeElement.id") == "f-job"
    p.files("#f-job", file("photo.hex", "not a hex\n")); p.h1("Це не файл прошивки .hex", ""); p.do("retry"); p.files("#f-job", file("factory.hex", dump(FW1.ljust(0x7800, b"\xff") + bytes(range(256)) * 8))); p.h1("пише поверх завантажувача", ""); p.do("retry")
    p.files("#f-job", file("cut.hex", open(A + HEX[1]).read()[:5000])); p.h1("Це не файл прошивки .hex", ""); p.do("retry"); p.files("#f-job", A + HEX[1]); p.wait("document.querySelector('#file-job small')?.textContent.includes('FZ1-fw1')"); p.do("boxNext"); p.do("pick"); p.h1("Записати прошивку?", ""); p.do("boxFlash"); p.h1("Готово: блок працює з прошивкою 1", ""); wrote(b, FW1); return p
@test("блок: записано, но программа не отзывается")
def _(): p = W(); b = p.board("n", nano(apps={})); p.box("fw0"); p.h1("Записати прошивку?", ""); p.do("boxFlash"); p.h1("Записано, але блок не відгукнувся", ""); wrote(b, FW3); b.apps = APPS; p.do("boxTalk"); p.h1("Готово: блок працює з прошивкою 3", ""); return p
@test("блок: отозвалась не та прошивка")
def _(): p = W("en"); b = p.board("n", nano(wrong=7)); p.box("fw0"); p.h1("", "Write the firmware?"); p.do("boxFlash"); p.h1("", "Firmware 3 was expected, but the box reports 7"); return p
@test("блок: закрытие страницы во время записи")
def _():
    p = W(); b = p.board("n", nano()); p.box("fw0"); p.h1("Записати прошивку?", ""); p.do("boxFlash"); p.h1("Записую прошивку", ""); p.cast("Page.navigate", url="about:blank"); e = time.time() + 5
    while not p.dialogs and time.time() < e: time.sleep(.02)
    assert p.dialogs == ["beforeunload"], p.dialogs; p.h1("Готово: блок працює з прошивкою 3", ""); wrote(b, FW3); return p
@test("блок: смена языка на каждом шаге")
def _():
    p = W("uk"); b = p.board("n", nano()); sw = lambda l: (p.click("[data-lang=%s]" % l), setattr(p, "lang", l)); p.do("box"); p.opt("job", "fw2"); sw("en"); p.h1("", "FZ-1 box: what to do?"); assert p.eval("document.querySelector('[name=job]:checked').value") == "fw2"; p.do("boxNext"); sw("uk"); p.h1("Під’єднайте блок", ""); p.do("pick"); p.h1("Записати прошивку?", ""); sw("en"); p.h1("", "Write the firmware?")
    p.do("boxFlash"); p.h1("", "Writing the firmware"); sw("uk"); p.h1("Записую прошивку", ""); p.h1("Готово: блок працює з прошивкою 1", ""); assert p.eval("document.documentElement.lang") == "uk"; wrote(b, FW1); return p

# ------------------------------------------------------------ мост по Wi-Fi
class Bridge:
    """HTTP-сервер моста: ответы как в src/web_ui.cpp."""
    def __init__(s, rec=False, key=KEY, mode="ok", ver=None):
        s.rec, s.key, s.mode, s.got, s.asked, s.down, s.ver, s.trial = rec, key, mode, None, [], 0, ver, 0; me = s
        class Q(http.server.BaseHTTPRequestHandler):
            def log_message(q, *a): pass
            def rep(q, c, o):
                b = json.dumps(o).encode(); q.send_response(c); q.send_header("Content-Type", "application/json"); q.send_header("Access-Control-Allow-Origin", "*"); q.send_header("Content-Length", str(len(b))); q.send_header("Connection", "close"); q.end_headers(); q.wfile.write(b)
            def do_OPTIONS(q): me.asked.append("OPTIONS"); q.send_response(204); q.send_header("Access-Control-Allow-Origin", "*"); q.end_headers()
            def do_GET(q):
                me.asked.append(q.path)
                if time.time() < me.down: q.close_connection = True; q.connection.close(); return
                if q.path == "/api/version": q.rep(200, {"ok": True, "version": me.ver, "trial": time.time() < me.trial}) if me.ver else q.rep(404, {}); return
                q.rep(200, {"hello": 1} if me.mode == "other" else {"ble": "connected", "recording": me.rec, "cam": "BMPCC 4K"})
            def do_POST(q):
                me.asked.append(q.path); n = int(q.headers["Content-Length"])
                if me.mode == "drop": q.rfile.read(200000); q.connection.close(); return
                b = q.rfile.read(n)
                u = urllib.parse.urlparse(q.path)
                if u.path != "/update" or urllib.parse.parse_qs(u.query).get("key") != [me.key]: return q.rep(403, {"ok": False, "error": "key required"})
                if me.mode in ("moving", "fz_busy"): return q.rep(409, {"ok": False, "error": me.mode})
                if me.mode == "bad": return q.rep(500, {"ok": False, "error": "flash end failed"})
                bd = re.search(r"boundary=(\S+)", q.headers["Content-Type"]).group(1).encode(); h, d = b.split(b"\r\n\r\n", 1); assert b'name="firmware"' in h; me.got = d[:d.rindex(b"\r\n--" + bd)]; q.rep(200, {"ok": True, "rebooting": True}); me.down = time.time() + (999 if me.mode == "dead" else .5); v = re.search(rb"@BMPCC-BRIDGE:([\w.-]+):", me.got); me.trial = me.down + 1.5
                if me.mode != "rollback": me.ver = v.group(1).decode() if v else None
        s.h = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Q); s.at = "127.0.0.1:%d" % s.h.server_port; threading.Thread(target=s.h.serve_forever, daemon=True).start()
def host(p, a, key=None):
    p.eval("(() => { const h = document.querySelector('#host'); h.value = ''; h.focus(); })()"); p.call("Input.insertText", text=a)
    if not PRIV: p.eval("(() => { const h = document.querySelector('#key'); h.value = ''; h.focus(); })()"); p.call("Input.insertText", text=key or KEY)
@test("мост, Wi-Fi: последняя прошивка, украинский")
def _(lang="uk", fw=0):
    s = Bridge(); p = W(lang); p.bridge("wifi", "b%d" % fw); p.h1("Знайдіть міст у мережі", "Find the bridge in the network"); assert p.eval("document.querySelector('#host').value") == DATA["bridge"]["host"]; assert bool(p.eval("!!document.querySelector('#key')")) == (not PRIV)
    host(p, s.at); p.do("wifiFind"); p.h1("Міст на зв’язку. Прошити?", "The bridge answers. Flash it?"); p.has("під’єднана, запис не йде", "connected, not recording"); assert s.got is None; p.do("wifiFlash"); p.h1("Готово: міст знову на зв’язку", "Done: the bridge is back"); assert s.got == BR[fw], (len(s.got or b""), len(BR[fw])); assert "OPTIONS" not in s.asked; return p
if len(BR) > 1:
    @test("мост, Wi-Fi: предыдущая прошивка, английский")
    def _(): return dict(TESTS)["мост, Wi-Fi: последняя прошивка, украинский"]("en", 1)
@test("мост, Wi-Fi: камера пишет")
def _(): s = Bridge(rec=True); p = W(); p.bridge(); host(p, s.at); p.do("wifiFind"); p.h1("Камера пише. Прошивати не можна", ""); assert not p.eval("!!document.querySelector('[data-do=wifiFlash]')"); s.rec = False; p.do("wifi"); p.do("wifiFind"); p.h1("Міст на зв’язку", ""); s.rec = True; p.do("wifiFlash"); p.h1("Камера пише. Прошивати не можна", ""); assert s.got is None and not any("update" in a for a in s.asked); return p
@test("мост, Wi-Fi: нет ответа, чужое устройство, плохой адрес, Enter")
def _():
    s = Bridge(mode="other"); p = W("en"); p.bridge(); k = socket.socket(); k.bind(("127.0.0.1", 0)); no = "127.0.0.1:%d" % k.getsockname()[1]; k.close(); host(p, no); p.do("wifiFind"); p.h1("", "The bridge does not answer"); p.has("", no); assert "Nothing was written" not in p.text(); p.do("retry"); host(p, s.at); p.do("wifiFind"); p.h1("", "This is not the BMPCC bridge"); p.do("retry"); host(p, "що завгодно"); p.do("wifiFind"); p.h1("", "Check the address"); p.do("retry"); s.mode = "ok"
    host(p, "http://" + s.at + "/"); p.key("Enter", vk=13, text="\r"); p.h1("", "The bridge answers"); return p
@test("мост, Wi-Fi: пароль не принят")
def _(): s = Bridge(key="other"); p = W(); p.bridge(); host(p, s.at); p.do("wifiFind"); p.h1("Міст на зв’язку", ""); p.do("wifiFlash"); p.h1("Міст не прийняв пароль", ""); assert KEY not in p.text(); return p
@test("мост, Wi-Fi: отказ, обрыв, не вернулся")
def _():
    s = Bridge(mode="bad"); p = W("en"); p.bridge(); host(p, s.at); p.do("wifiFind"); p.h1("", "The bridge answers"); p.do("wifiFlash"); p.h1("", "The bridge refused"); p.has("", "flash end failed"); s.mode = "drop"; p.do("retry"); p.do("wifiFind"); p.h1("", "The bridge answers"); p.do("wifiFlash"); p.h1("", "The transfer broke off"); s.mode = "dead"; p.do("retry"); p.do("wifiFind"); p.h1("", "The bridge answers"); p.do("wifiFlash"); p.h1("", "The bridge has not come back yet"); return p

@test("мост, Wi-Fi: новый мост занят, потом принял и проверил себя")
def _():
    s = Bridge(mode="moving", ver="2.2.13"); p = W(); p.bridge(); host(p, s.at); p.do("wifiFind"); p.h1("Міст на зв’язку", ""); p.do("wifiFlash"); p.h1("Зараз міст не прийме прошивку", ""); p.has("Голова рухається", ""); assert s.got is None; s.mode = "fz_busy"; p.do("retry"); p.do("wifiFind"); p.h1("Міст на зв’язку", ""); p.do("wifiFlash"); p.h1("Зараз міст не прийме прошивку", ""); p.has("оновлює блок FZ-1", "")
    s.mode = "ok"; p.do("retry"); p.do("wifiFind"); p.h1("Міст на зв’язку", ""); p.do("wifiFlash"); p.h1("Міст перевіряє нову прошивку", ""); p.h1("Готово: міст знову на зв’язку", ""); assert time.time() > s.trial; p.has(DATA["bridge"]["fw"][0]["title"][0].split()[0], ""); p.has("«Пристрій» → «Оновлення»", ""); return p
@test("мост, Wi-Fi: новая не запустилась, мост вернул прежнюю")
def _(): s = Bridge(mode="rollback", ver="2.2.12"); p = W("en"); p.bridge(); host(p, s.at); p.do("wifiFind"); p.h1("", "The bridge answers"); p.do("wifiFlash"); p.h1("", "The bridge went back to its previous firmware"); p.has("", "The bridge works"); return p

# ------------------------------------------------------------ мост по USB
def bridge_in(b, img): return all(bytes(b.fl[a:a + len(d)]) == d for a, d in USB + [(0x10000, img)]) and bytes(b.fl[0x9000:0xe000]) == NVS
NVS = bytes((i * 31 + 7) & 255 for i in range(0x5000))
@test("мост, USB: запись, настройки целы")
def _(lang="uk"):
    p = W(lang); b = p.board("e", esp(fl={0x9000: NVS}, breaks=True)); p.bridge("usb"); p.h1("Під’єднайте міст кабелем", "Connect the bridge by cable"); p.do("pick"); p.h1("Записати прошивку?", "Write the firmware?"); p.has(MAC, MAC)
    if PRIV: p.has("це ваш міст", "this is your bridge")
    assert not b.writes; p.do("espFlash"); p.h1("Готово: міст запустився", "Done: the bridge has started", 90); assert bridge_in(b, BR[0]); assert [w[0] for w in b.writes] == [0x1000, 0x8000, 0xe000, 0x10000] and 0xd0 not in b.ops; assert not p.eval("__mock.ports.e.on"); return p
@test("мост, USB: новая плата, английский")
def _():
    p = W("en"); b = p.board("e", esp(mac="24:6f:28:01:02:03")); p.bridge("usb"); p.do("pick")
    if PRIV: p.h1("", "This is not your bridge. Write anyway?"); assert p.eval("document.querySelector('[data-do=espFlash]').disabled"); p.click("#sure"); p.wait("!document.querySelector('[data-do=espFlash]').disabled")
    p.h1("", "Write"); p.has("", "24:6f:28:01:02:03"); p.do("espFlash"); p.h1("", "Done: the bridge has started", 90); return p
@test("мост, USB: другая плата ESP32-S3")
def _(): p = W(); b = p.board("e", esp(chip=9)); p.bridge("usb"); p.do("pick"); p.h1("Це інша плата", ""); p.has("ESP32-S3", ""); assert not b.writes and not p.eval("__mock.ports.e.on"); return p
@test("мост, USB: по ошибке подключён блок FZ-1")
def _(): p = W("en"); b = p.board("n", nano()); p.bridge("usb"); t = time.time(); p.do("pick"); p.h1("", "This is the FZ-1 box, not the bridge", 60); p.t = time.time() - t; assert b.written == 0; return p
@test("мост, USB: плата без автозагрузки, кнопка BOOT")
def _(): p = W(); b = p.board("e", esp(needs_button=True)); p.bridge("usb"); p.do("pick"); p.h1("Плата ESP32 не відповідає", "", 60); p.has("BOOT", ""); b.button = False; p.do("espCheck"); p.h1("Записати прошивку?", ""); p.do("espCancel"); p.h1("Що прошити?", ""); assert not b.writes and not p.eval("__mock.ports.e.on"); return p
@test("мост, USB: кабель выдернут посреди записи, повтор")
def _():
    p = W(); b = p.board("e", esp(fl={0x9000: NVS})); p.bridge("usb"); p.do("pick"); p.h1("Записати прошивку?", ""); p.stop["e"] = lambda x: sum(w[1] for w in x.writes) > 500000; p.do("espFlash"); p.h1("Зв’язок із платою обірвався", "", 60); p.has("може лишитися половина прошивки", ""); p.first = p.eval("document.querySelector('h1').textContent")
    b2 = p.board("e2", esp(fl={0: bytes(b.fl[:0x200000])})); p.do("retry"); p.do("pick"); p.h1("Записати прошивку?", ""); p.do("espFlash"); p.h1("Готово: міст запустився", "", 90); assert bridge_in(b2, BR[0]); return p
@test("мост, USB: сумма не сошлась")
def _(): p = W("en"); b = p.board("e", esp(bad_md5=True)); p.bridge("usb"); p.do("pick"); p.h1("", "Write the firmware?"); p.do("espFlash"); p.h1("", "The verification failed", 60); p.has("", "half of the firmware"); return p
@test("мост, USB: порт занят; записано, но не отозвался")
def _():
    p = W(); b = p.board("e", esp(ready=99)); p.eval("__mock.ports.e.busy = true"); p.bridge("usb"); p.do("pick"); p.h1("Порт зайнятий", ""); p.eval("__mock.ports.e.busy = false"); p.do("retry"); p.do("pick"); p.h1("Записати прошивку?", ""); p.do("espFlash"); p.h1("Записано, але міст не відгукнувся", "", 60); return p
@test("мост: свой файл .bin, чужой файл")
def _():
    s = Bridge(); p = W(); p.do("bridge"); p.opt("bridge", "file"); p.do("brNext"); assert p.eval("document.activeElement.id") == "f-bridge"; p.files("#f-bridge", file("x.bin", b"\x00" * 200000)); p.h1("Це не прошивка моста", ""); p.do("retry"); own = b"\xe9" + os.urandom(300000); p.files("#f-bridge", file("own.bin", own)); p.wait("document.querySelector('#file-bridge small')?.textContent.includes('own.bin')"); p.do("brNext"); host(p, s.at); p.do("wifiFind"); p.h1("Міст на зв’язку", ""); p.has("own.bin", ""); p.do("wifiFlash"); p.h1("Готово: міст знову на зв’язку", ""); assert s.got == own; return p

# ------------------------------------------------------------ страница
@test("браузер без USB")
def _(): s = Bridge(); p = W("uk", serial=False); p.has("Цей браузер не працює з USB", ""); assert p.eval("document.querySelector('[data-do=box]').disabled"); p.bridge("wifi"); host(p, s.at); p.do("wifiFind"); p.h1("Міст на зв’язку", ""); return p
@test("вложенные прошивки целы; испорченный файл")
def _():
    import hashlib; 
    for f in DATA["box"] + DATA["bridge"]["fw"] + DATA["bridge"]["usb"]: assert hashlib.sha256(un(f)).hexdigest() == f["sha"] and len(un(f)) == f["size"]
    assert sim.intel_hex(file("a.hex", un(DATA["box"][0]).decode())) == FW3 and sim.intel_hex(file("b.hex", un(DATA["box"][1]).decode())) == FW2 and sim.intel_hex(file("c.hex", un(DATA["box"][2]).decode())) == FW1
    t = open(HTML, encoding="utf-8").read(); t = t.replace(DATA["box"][0]["sha"], "0" * 64); p = W(html=file("bad.html", t)); b = p.board("n", nano()); p.box("fw0"); p.h1("Записати прошивку?", ""); p.do("boxFlash"); p.h1("Файл майстра пошкоджено", ""); assert b.written == 0; return p
@test("журнал, адрес #en, язык системы")
def _():
    p = W("uk", hash="en"); p.lang = "en"; p.h1("", "What do you want to flash?"); q = W("en"); q.h1("", "What do you want to flash?"); q.close(); b = p.board("n", nano()); p.box("look"); p.h1("", "The box holds firmware 1"); assert "FZ-1 fw1 cfg ok" in p.eval("document.querySelector('#log').textContent") and p.eval("document.querySelectorAll('main h1').length") == 1; return p
SHOTS = os.environ.get("SHOTS")
def run(name, f):
    t = time.time()
    try:
        p = f(); p.errors = [e for e in p.errors if "Failed to load resource" not in e]; assert not p.errors, "ошибки на странице: %s" % p.errors[:3]; assert p.eval("document.documentElement.scrollWidth <= innerWidth + 1"), "горизонтальная прокрутка"
        if SHOTS: p.shot("%s/%02d.png" % (SHOTS, [n for n, _ in TESTS].index(name)))
        x = getattr(p, "first", "") or ("%.0f с" % p.t if hasattr(p, "t") else ""); p.close(); return True, "%.1f с  %s" % (time.time() - t, x)
    except Exception as e: return False, "".join(traceback.format_exception_only(type(e), e))[:900] + traceback.format_exc()[-300:] + "\nжурнал: " + (LAST.eval("document.querySelector('#log')?.textContent") or "")[-1500:]
todo = [(i, n, f) for i, (n, f) in enumerate(TESTS) if not ONLY or any(k == str(i) if k.isdigit() else k in n for k in ONLY.split(","))]; res = {}; it = iter(todo); lk = threading.Lock()
def worker():
    while True:
        with lk: x = next(it, None)
        if not x: return
        res[x[0]] = run(x[1], x[2])
th = [threading.Thread(target=worker) for _ in range(6)]; [t.start() for t in th]; [t.join() for t in th]; C.close()
for i, n, _ in todo: print("%2d %s %s   %s" % (i, "OK " if res[i][0] else "НЕТ", n, res[i][1]))
print("итого: %d из %d" % (sum(r[0] for r in res.values()), len(todo))); sys.exit(0 if all(r[0] for r in res.values()) else 1)
