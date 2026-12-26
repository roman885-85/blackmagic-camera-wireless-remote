import os, sys; sys.argv = [sys.argv[0], sys.argv[1], "нічого-такого"]; exec(open(os.path.dirname(os.path.abspath(__file__)) + "/wizard_test.py", encoding="utf-8").read().split("todo = [")[0])
O = os.environ["SHOTS"] + "/"; J = []
def a(): # світла, широка, українська
    p = W("uk"); p.shot(O + "a1.png"); b = p.board("n", nano()); p.do("box"); p.shot(O + "a2.png"); p.do("boxNext"); p.shot(O + "a3.png"); p.do("pick"); p.h1("Записати прошивку?", ""); p.shot(O + "a4.png"); p.do("boxFlash"); p.h1("Записую", ""); p.wait("document.querySelector('#bar')?.value > .4"); p.shot(O + "a5.png"); p.h1("Готово", ""); p.shot(O + "a6.png")
def b(): # темна, вузька, англійська
    p = W("en", w=390, h=844, dark=True); p.shot(O + "b1.png"); b = p.board("n", nano()); p.do("box"); p.shot(O + "b2.png"); p.do("boxNext"); p.eval("__mock.cancel = true"); p.do("pick"); p.wait("document.querySelector('main .warn')"); p.shot(O + "b3.png"); p.eval("__mock.cancel = false"); p.do("pick"); p.h1("", "Write the firmware?"); p.shot(O + "b4.png"); p.do("start"); p.do("bridge"); p.shot(O + "b5.png")
def c(): # міст
    s = Bridge(); p = W("uk"); p.do("bridge"); p.shot(O + "c1.png"); p.do("brNext"); p.shot(O + "c2.png"); host(p, s.at); p.do("wifiFind"); p.h1("Міст на", ""); p.shot(O + "c3.png"); p.do("start"); p.board("e", esp(mac="24:6f:28:01:02:03")); p.bridge("usb"); p.shot(O + "c4.png"); p.do("pick"); p.h1("Це не ваш" if PRIV else "Записати", ""); p.shot(O + "c5.png"); p.do("espCancel"); p.wait("document.querySelector('.big')"); p.eval("__mock.ports.e.gone = true"); p.bridge("usb"); p.do("pick"); p.h1("Порт зайнятий", ""); p.shot(O + "c6.png")
def d(): p = W("uk", serial=False, dark=True); p.shot(O + "d1.png"); p.do("bridge"); p.do("brNext"); host(p, "127.0.0.1:1"); p.do("wifiFind"); p.h1("Міст не відповідає", ""); p.click("footer summary"); p.shot(O + "d2.png")
th = [threading.Thread(target=f) for f in (a, b, c, d)]; [t.start() for t in th]; [t.join() for t in th]; C.close()
