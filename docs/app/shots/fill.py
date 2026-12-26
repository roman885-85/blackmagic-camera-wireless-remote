# наповнити імітатор моста правдоподібними даними для знімків:  python3 fill.py 127.0.0.1:8931
import sys, struct, urllib.request, urllib.parse
H = "http://" + sys.argv[1]; assert H.startswith("http://127.0.0.1:")
def get(p, **q): return urllib.request.urlopen(H + p + ("?" + urllib.parse.urlencode(q) if q else ""), timeout=5).read()
def raw(cat, par, ty, data):
    b = bytes([255, 4 + len(data), 0, 0, cat, par, ty, 0]) + data; b += bytes(-len(b) % 4); urllib.request.urlopen(urllib.request.Request(H + "/api/raw", data=b.hex().encode(), method="POST"), timeout=5).read()
raw(9, 1, 1, bytes([1, 0, 0])); raw(9, 2, 2, struct.pack("<4h", 118, 0, 0, 0)); raw(12, 2, 5, b"12"); raw(12, 3, 1, bytes([3, 0]))
B = {0: [(-24, 3, 40, 1.5, 100, 2, 0), (0, 0, 35, 1.5, 100, 4, 0), (18, 2, 40, 1.5, 100, 2, 0)], 1: [(-40, 8, 25, 2, 100, 1, 0), (42, 6, 25, 2, 100, 1, 0)], 2: [(6, -2, 60, 1, 70, 3, 0), (6, 9, 30, 2, 100, 3, 0), (-12, 4, 45, 1, 80, 2, 0), (0, 0, 60, 1, 70, 0, 0)]}
for b, pts in B.items():
    get("/api/ptz/point", bank=b, op="clear")
    for p in pts: get("/api/ptz/point", bank=b, op="add", **dict(zip(("pan", "tilt", "speed", "accel", "smooth", "hold", "time"), p)))
for s, v in enumerate((0.28, 0.46, 0.71)): get("/api/camx", focus="set", v=v); get("/api/camx", focus="store", slot=s)
get("/api/camx", focus="set", v=0.46); get("/api/camx", focus="t", v=1.5)
for i, g in ((0, 7), (1, 3), (4, 5)): get("/api/camx", scene="save", i=i, groups=g)
print("заповнено")
