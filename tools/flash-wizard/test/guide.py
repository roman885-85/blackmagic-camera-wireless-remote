"""Картинки майстра для інструкції 5: python3 guide.py <майстер.html>; SHOTS — куди (…/pics-uk, …/pics-en)"""
import os, sys; sys.argv = [sys.argv[0], sys.argv[1], "нічого-такого"]; exec(open(os.path.dirname(os.path.abspath(__file__)) + "/wizard_test.py", encoding="utf-8").read().split("todo = [")[0])
def one(l):
    O = os.environ["SHOTS"] + "/pics-%s/" % l; os.makedirs(O, exist_ok=True)
    p = W(l, w=900, h=400); p.shot(O + "wiz-start.png"); p = W(l, w=640, h=560); p.board("n", nano(nrf=1, oled=1)); p.do("box"); p.do("boxNext"); p.eval("document.querySelectorAll('main figure').forEach(f => { if (f.querySelector('img')) f.style.display = 'none'; })"); p.shot(O + "wiz-port.png"); p.do("pick")
    p.wait("[...document.querySelectorAll('main button')].some(b => b.dataset.do === 'boxFlash')"); p.do("boxFlash"); p.wait("document.querySelector('main h1.ok')", 60); time.sleep(.3); p.shot(O + "wiz-done.png"); print(l, p.errors)
th = [threading.Thread(target=one, args=(l,)) for l in ("uk", "en")]; [t.start() for t in th]; [t.join() for t in th]; C.close()
