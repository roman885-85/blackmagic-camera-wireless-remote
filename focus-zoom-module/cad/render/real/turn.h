// Точные сетки для точёных деталей и колец с рисунком: дешевле и чище, чем сетка по функции расстояния (sdf.h).
//   lathe(имя, материал, {{y, r}, …}, {радиусы скруглений}, сегментов) — тело вращения вокруг оси Y по замкнутому контуру;
//   gring(имя, материал, углы, {{y, предельный радиус}, …}, r(i, j)) — кольцо: сетка «угол × ряд», точки стоят на изломах рисунка;
//   Pat — рисунок по окружности: n шагов, в каждом одинаковые узлы {мм от середины шага, глубина, метка}.
#pragma once
#include "sdf.h"
// нормали в углах треугольников: сглаживаются только грани, расходящиеся меньше чем на crease градусов
static void facet(Mesh& M, D crease = 33) {
    size_t nt = M.t.size() / 3, nv = M.v.size() / 3; std::vector<v3> F(nt); std::vector<std::vector<int>> at(nv); D cc = cos(crease * PI / 180);
    auto P = [&](int i) { return v3{M.v[3 * i], M.v[3 * i + 1], M.v[3 * i + 2]}; };
    std::vector<int> T; for (size_t k = 0; k < nt; k++) { int a = M.t[3 * k], b = M.t[3 * k + 1], c = M.t[3 * k + 2]; if (len(cross(P(b) - P(a), P(c) - P(a))) > 1e-9) T.insert(T.end(), {a, b, c}); }
    M.t.swap(T); nt = M.t.size() / 3; F.resize(nt); for (size_t k = 0; k < nt; k++) { v3 a = P(M.t[3 * k]), b = P(M.t[3 * k + 1]), c = P(M.t[3 * k + 2]); F[k] = norm(cross(b - a, c - a)); for (int q = 0; q < 3; q++) at[M.t[3 * k + q]].push_back((int)k); }
    M.n.clear(); M.n.reserve(nt * 9); for (size_t k = 0; k < nt; k++) for (int q = 0; q < 3; q++) { v3 s{0, 0, 0}; int i = M.t[3 * k + q]; for (int g : at[i]) if (dot(F[g], F[k]) > cc) { v3 o = P(i); int w = M.t[3 * g] == i ? 0 : M.t[3 * g + 1] == i ? 1 : 2; v3 a = norm(P(M.t[3 * g + (w + 1) % 3]) - o), b = norm(P(M.t[3 * g + (w + 2) % 3]) - o); s = s + F[g] * acos(clamp(dot(a, b), -1, 1)); } s = norm(s); M.n.push_back(s.x); M.n.push_back(s.y); M.n.push_back(s.z); }
}
static Mesh& newmesh(const char* name, const char* mat) { MODEL().emplace_back(); Mesh& M = MODEL().back(); M.name = name; M.mat = mat; return M; }
static void vert(Mesh& M, v3 p) { M.v.push_back(p.x); M.v.push_back(p.y); M.v.push_back(p.z); }
static v3 polar(D r, D y, D a) { return {r * sin(a), y, r * cos(a)}; }
// сетка колец rows × seg (замкнута по обоим направлениям или только по углу); наружная сторона — по знаку площади контура
static void weave(Mesh& M, int rows, int seg, bool loop, bool flip) { for (int j = 0; j < rows - (loop ? 0 : 1); j++) for (int i = 0; i < seg; i++) { int a = j * seg + i, b = j * seg + (i + 1) % seg, c = ((j + 1) % rows) * seg + i, d = ((j + 1) % rows) * seg + (i + 1) % seg; if (flip) M.t.insert(M.t.end(), {a, b, d, a, d, c}); else M.t.insert(M.t.end(), {a, d, b, a, c, d}); } }
static std::vector<v2> fillet(const std::vector<v2>& p, const std::vector<D>& r, D step = 11) {
    std::vector<v2> o; int n = (int)p.size(); for (int i = 0; i < n; i++) { v2 a = p[(i + n - 1) % n], b = p[i], c = p[(i + 1) % n]; D rr = r.empty() ? 0 : r[min(i, (int)r.size() - 1)]; v2 u{a.x - b.x, a.y - b.y}, w{c.x - b.x, c.y - b.y}; D lu = hypot(u.x, u.y), lw = hypot(w.x, w.y); u = {u.x / lu, u.y / lu}; w = {w.x / lw, w.y / lw}; D th = acos(clamp(u.x * w.x + u.y * w.y, -1, 1));
        if (rr < 1e-3 || th > PI - .02) { o.push_back(b); continue; } D t = min(rr / tan(th / 2), .49 * min(lu, lw)); rr = t * tan(th / 2); D cr = u.x * w.y - u.y * w.x; v2 bis{u.x + w.x, u.y + w.y}; D lb = hypot(bis.x, bis.y); v2 ce{b.x + bis.x / lb * rr / sin(th / 2), b.y + bis.y / lb * rr / sin(th / 2)}; v2 s{b.x + u.x * t - ce.x, b.y + u.y * t - ce.y}; D tot = PI - th; int k = max(2, (int)ceil(tot * 180 / PI / step)); for (int q = 0; q <= k; q++) { D g = (cr > 0 ? -1 : 1) * tot * q / k; o.push_back({ce.x + s.x * cos(g) - s.y * sin(g), ce.y + s.x * sin(g) + s.y * cos(g)}); } }
    return o;
}
static void lathe(const char* name, const char* mat, std::vector<v2> p, std::vector<D> r = {}, int seg = 256) {
    if (SKIP(name)) return; Mesh& M = newmesh(name, mat); p = fillet(p, r); D A = 0; int n = (int)p.size(); for (int i = 0; i < n; i++) { v2 a = p[i], b = p[(i + 1) % n]; A += a.x * b.y - b.x * a.y; }
    for (auto& q : p) for (int i = 0; i < seg; i++) vert(M, polar(q.y, q.x, 2 * PI * i / seg)); weave(M, n, seg, true, A < 0); facet(M);
}
struct Nd { D s, dep; int tag; };                                                              // узел рисунка: мм от начала шага, глубина, метка
struct Pat { int n; std::vector<Nd> k; };
static void gring(const char* name, const char* mat, D R, const Pat& P, const std::vector<v2>& Y, const std::function<D(const Nd&, int)>& dep, D crease = 33) {
    if (SKIP(name)) return; Mesh& M = newmesh(name, mat); int m = (int)P.k.size(), seg = P.n * m; for (int j = 0; j < (int)Y.size(); j++) for (int i = 0; i < seg; i++) { const Nd& q = P.k[i % m]; D a = 2 * PI * (i / m) / P.n + q.s / R; vert(M, polar(min(R - dep(q, j), Y[j].y), Y[j].x, a)); }
    weave(M, (int)Y.size(), seg, true, false); facet(M, crease);
}
// ребро: верх шириной w со скруглением f, наклон стенки sl, дно
static Pat ribPat(int n, D R, D w, D dp, D sl, D f) { D P = 2 * PI * R / n; Pat p; p.n = n; D a = (P - w) / 2; D g = min(f, dp * .4); p.k = {{0, dp, 0}, {a - sl - g, dp, 0}, {a - sl - g * .3, dp - g * .3, 0}, {a - sl, dp - g, 0}, {a, g, 1}, {a + g * .3, g * .3, 1}, {a + g, 0, 1}, {P / 2, 0, 1}, {P - a - g, 0, 1}, {P - a - g * .3, g * .3, 1}, {P - a, g, 1}, {P - a + sl, dp - g, 0}, {P - a + sl + g * .3, dp - g * .3, 0}, {P - a + sl + g, dp, 0}}; return p; }
// ряды кольца: торцы с фаской c0 / c1 (вдоль оси × по радиусу), k промежуточных рядов на фаске
static std::vector<v2> rows(D y0, D y1, D R, D rin, v2 c0, v2 c1, int k = 1, std::vector<D> mid = {}) { std::vector<v2> Y{{y0, rin}}; for (int i = 0; i <= k; i++) Y.push_back({y0 + c0.x * i / k, R - c0.y * (k - i) / k}); D e = .12; if (mid.empty() || mid[0] > y0 + c0.x + 2 * e) Y.push_back({y0 + c0.x + e, R}); for (D y : mid) Y.push_back({y, R}); if (mid.empty() || mid.back() < y1 - c1.x - 2 * e) Y.push_back({y1 - c1.x - e, R}); for (int i = 0; i <= k; i++) Y.push_back({y1 - c1.x * (k - i) / k, R - c1.y * i / k}); Y.push_back({y1, rin}); return Y; }
