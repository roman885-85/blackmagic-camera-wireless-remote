# -*- coding: utf-8 -*-
# Файли GLB (glTF 2.0) без сторонніх бібліотек: прочитати, з'єднати дрібні шматки KiCad в одну сітку на деталь, додати власні сітки, записати.
# Осі glTF: x — як у коробки, y — вгору, z = −y коробки; одиниця — метр.
import array, json, struct
CT = {5121: "B", 5123: "H", 5125: "I", 5126: "f"}


def read(path):                                       # → [(назва, матеріал, вершини[f], нормалі[f], індекси[I])], матеріали; вузли без перетворень
    f = open(path, "rb").read(); assert f[:4] == b"glTF"; n = struct.unpack("<I", f[12:16])[0]; j = json.loads(f[20:20 + n].decode("utf-8")); b = memoryview(f)[28 + n:]; out = []

    def acc(i):
        a = j["accessors"][i]; v = j["bufferViews"][a["bufferView"]]; o = v.get("byteOffset", 0) + a.get("byteOffset", 0); k = {"SCALAR": 1, "VEC3": 3, "VEC4": 4}[a["type"]]; t = CT[a["componentType"]]; s = struct.calcsize(t) * k; st = v.get("byteStride", s); r = array.array(t)
        if st == s: r.frombytes(b[o:o + s * a["count"]])
        else:
            for q in range(a["count"]): r.frombytes(b[o + q * st:o + q * st + s])
        return r, k

    def mul(m, q): return [sum(m[c * 4 + r] * q[k * 4 + c] for c in range(4)) for k in range(4) for r in range(4)]      # стовпчиками

    def mat(nd):
        if "matrix" in nd: return nd["matrix"]
        x, y, z, w = nd.get("rotation", (0, 0, 0, 1)); s = nd.get("scale", (1, 1, 1)); t = nd.get("translation", (0, 0, 0))
        R = [1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w), 0, 2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w), 0, 2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y), 0, 0, 0, 0, 1]
        for c in range(3):
            for r in range(3): R[c * 4 + r] *= s[c]
        R[12:15] = t; return R

    def walk(i, M, up):
        nd = j["nodes"][i]; M = mul(M, mat(nd)); name = nd.get("name"); name = up if not name or name.startswith("=>") else name; idn = all(abs(a - b) < 1e-9 for a, b in zip(M, [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1])); by = {}
        for p in (j["meshes"][nd["mesh"]]["primitives"] if "mesh" in nd else []):
            assert p.get("mode", 4) == 4; P, N, I = by.setdefault(p.get("material"), (array.array("f"), array.array("f"), array.array("I"))); v, _ = acc(p["attributes"]["POSITION"]); q = len(P) // 3
            nn = acc(p["attributes"]["NORMAL"])[0] if "NORMAL" in p["attributes"] else array.array("f", [0.0]) * len(v)
            if not idn:
                v = array.array("f", [M[r] * v[k] + M[4 + r] * v[k + 1] + M[8 + r] * v[k + 2] + M[12 + r] for k in range(0, len(v), 3) for r in range(3)]); nn = array.array("f", [M[r] * nn[k] + M[4 + r] * nn[k + 1] + M[8 + r] * nn[k + 2] for k in range(0, len(nn), 3) for r in range(3)])
            P.extend(v); N.extend(nn); I.extend(array.array("I", [x + q for x in (acc(p["indices"])[0] if "indices" in p else range(len(v) // 3))]))
        for m, (P, N, I) in by.items(): out.append((name, m, P, N, I))
        for c in nd.get("children", []): walk(c, M, name)
    for r in j["scenes"][j.get("scene", 0)]["nodes"]: walk(r, [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1], None)
    return out, j.get("materials", [])


def material(name, rgb, metal=0.0, rough=0.6, alpha=1.0):
    m = {"name": name, "pbrMetallicRoughness": {"baseColorFactor": [round(((c / 255.0 + 0.055) / 1.055) ** 2.4 if c > 10 else c / 255.0 / 12.92, 5) for c in rgb] + [alpha], "metallicFactor": metal, "roughnessFactor": rough}, "doubleSided": True}
    if alpha < 1: m["alphaMode"] = "BLEND"
    return m


def write(path, items, mats, title, note):            # items: [(назва, [(матеріал, вершини, нормалі або None, індекси)])]
    b, views, accs, meshes, nodes = bytearray(), [], [], [], []

    def put(a, target, typ, ct, mm=None):
        while len(b) % 4: b.append(0)
        views.append({"buffer": 0, "byteOffset": len(b), "byteLength": len(a) * a.itemsize, "target": target}); b.extend(a.tobytes()); q = {"bufferView": len(views) - 1, "componentType": ct, "count": len(a) // {"SCALAR": 1, "VEC3": 3}[typ], "type": typ}
        if mm: q.update(mm)
        accs.append(q); return len(accs) - 1
    for name, prims in items:
        pr = []
        for m, P, N, I in prims:
            at = {"POSITION": put(P, 34962, "VEC3", 5126, {"min": [min(P[k::3]) for k in range(3)], "max": [max(P[k::3]) for k in range(3)]})}
            if N is not None: at["NORMAL"] = put(N, 34962, "VEC3", 5126)
            pr.append({"attributes": at, "indices": put(I, 34963, "SCALAR", 5125), "material": m, "mode": 4})
        meshes.append({"name": name, "primitives": pr}); nodes.append({"name": name, "mesh": len(meshes) - 1})
    while len(b) % 4: b.append(0)
    root = {"name": title, "children": list(range(len(nodes))), "extras": note}; nodes.append(root)
    j = {"asset": {"version": "2.0", "generator": "FZ-1 pcb/tools (KiCad 10)"}, "scene": 0, "scenes": [{"nodes": [len(nodes) - 1]}], "nodes": nodes, "meshes": meshes, "materials": mats, "accessors": accs, "bufferViews": views, "buffers": [{"byteLength": len(b)}]}
    s = json.dumps(j, ensure_ascii=False, separators=(",", ":")).encode("utf-8"); s += b" " * (-len(s) % 4)
    open(path, "wb").write(struct.pack("<4sII", b"glTF", 2, 28 + len(s) + len(b)) + struct.pack("<I4s", len(s), b"JSON") + s + struct.pack("<I4s", len(b), b"BIN\0") + bytes(b)); return sum(len(I) // 3 for _, pr in items for _, _, _, I in pr)
