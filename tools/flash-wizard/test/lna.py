import sys, os, threading, http.server, json; sys.dont_write_bytecode = True; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from chrome import *
class Q(http.server.BaseHTTPRequestHandler):
    def log_message(q, *a): pass
    def do_GET(q): b = b'{"ble":"x","recording":false}'; q.send_response(200); q.send_header("Access-Control-Allow-Origin", "*"); q.send_header("Content-Type", "text/html" if q.path == "/p" else "application/json"); q.send_header("Content-Length", str(len(b))); q.end_headers(); q.wfile.write(b)
h = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Q); h2 = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Q)
for x in (h, h2): threading.Thread(target=x.serve_forever, daemon=True).start()
u = "http://127.0.0.1:%d/api/status" % h.server_port; T = os.environ["CHROME_TMP"] + "/e.html"; open(T, "w").write("<h1>x</h1>")
def one(space, page):
    c = Chrome("--ip-address-space-overrides=127.0.0.1:%d=%s,127.0.0.1:%d=public" % (h.server_port, space, h2.server_port)); p = Page(c); p.go(page); r = p.eval("fetch(%r).then(r => r.text(), e => 'ОТКАЗ ' + e.message)" % u); r2 = p.eval("navigator.permissions.query({name: 'local-network-access'}).then(r => r.state, e => e.message)"); print("%-8s %-30s %s | разрешение: %s | %s" % (space, page[:30], r, r2, [e[:160] for e in p.errors])); c.close()
th = [threading.Thread(target=one, args=a) for a in (("local", "file://" + T), ("private", "file://" + T), ("loopback", "file://" + T), ("local", "http://127.0.0.1:%d/p" % h2.server_port))]; [t.start() for t in th]; [t.join() for t in th]
