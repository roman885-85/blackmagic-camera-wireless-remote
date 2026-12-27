// Реалистичные модели: тела задаются функцией расстояния (SDF), сетка — адаптивный дуальный контур на октодереве.
// Рёбра получаются по-настоящему скруглёнными, нормали берутся из самой функции, поэтому блики не «ломаются».
// Модель = список частей: part("имя", "ключ материала", {от}, {до}, ячейка мм, функция(v3) → расстояние мм [, местная ячейка(v3)]).
// save("файл.fzm") — двоичная сетка, её читает fzlib.load(). Все размеры — мм.
#pragma once
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <memory>
#include <string>
#include <thread>
#include <vector>
using std::max; using std::min; using std::fabs; using std::hypot; using std::sqrt; using std::sin; using std::cos; using std::atan2; using std::floor;
typedef double D; const D PI = 3.14159265358979323846;
struct v2 { D x, y; };
struct v3 { D x, y, z; };
inline v2 operator+(v2 a, v2 b) { return {a.x + b.x, a.y + b.y}; } inline v2 operator-(v2 a, v2 b) { return {a.x - b.x, a.y - b.y}; } inline v2 operator*(v2 a, D k) { return {a.x * k, a.y * k}; }
inline v3 operator+(v3 a, v3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; } inline v3 operator-(v3 a, v3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; } inline v3 operator*(v3 a, D k) { return {a.x * k, a.y * k, a.z * k}; }
inline D dot(v2 a, v2 b) { return a.x * b.x + a.y * b.y; } inline D dot(v3 a, v3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
inline D len(v2 a) { return sqrt(dot(a, a)); } inline D len(v3 a) { return sqrt(dot(a, a)); } inline v3 cross(v3 a, v3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; } inline v3 norm(v3 a) { D l = len(a); return l > 0 ? a * (1 / l) : v3{0, 0, 1}; }
inline D clamp(D x, D a, D b) { return x < a ? a : x > b ? b : x; } inline D sq(D x) { return x * x; } inline D mix(D a, D b, D t) { return a + (b - a) * t; } inline D smooth(D a, D b, D x) { D t = clamp((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t); }
inline v2 rot(v2 p, D deg) { D a = deg * PI / 180, c = cos(a), s = sin(a); return {c * p.x + s * p.y, -s * p.x + c * p.y}; }      // точка в осях, повёрнутых на deg
inline v3 rx(v3 p, D a) { v2 q = rot({p.y, p.z}, a); return {p.x, q.x, q.y}; } inline v3 ry(v3 p, D a) { v2 q = rot({p.z, p.x}, a); return {q.y, p.y, q.x}; } inline v3 rz(v3 p, D a) { v2 q = rot({p.x, p.y}, a); return {q.x, q.y, p.z}; }
struct Fr { v3 o, x, y, z; v3 operator()(v3 p) const { v3 d = p - o; return {dot(d, x), dot(d, y), dot(d, z)}; } };                     // система координат: o — начало, z — ось
inline Fr frame(v3 o, v3 z, v3 x = {1, 0, 0}) { z = norm(z); if (fabs(dot(z, norm(x))) > .95) x = {0, 1, 0}; if (fabs(dot(z, x)) > .95) x = {0, 0, 1}; x = norm(x - z * dot(x, z)); return {o, x, cross(z, x), z}; }

// ---------------------------------------------------------------- плоские фигуры
inline D box2(v2 p, D hx, D hy) { D a = fabs(p.x) - hx, b = fabs(p.y) - hy; return min(max(a, b), 0.) + hypot(max(a, 0.), max(b, 0.)); }
inline D rbox2(v2 p, D hx, D hy, D r) { return box2(p, hx - r, hy - r) - r; }
inline D slot2(v2 p, v2 a, v2 b, D r) { v2 d = b - a, q = p - a; D t = clamp(dot(q, d) / max(dot(d, d), 1e-12), 0, 1); return len(q - d * t) - r; }
inline D cbox2(v2 p, D hx, D hy, D c) { D a = fabs(p.x) - hx, b = fabs(p.y) - hy; return max(max(a, b), (a + b + c) * .70710678); }        // со срезанными углами
inline D ngon2(v2 p, int n, D R) { D a = atan2(p.y, p.x), s = 2 * PI / n; a = a - s * floor(a / s + .5); D r = len(p); return r * cos(a) - R; }  // R — до грани
struct Poly {                                                                    // многоугольник; скругление углов — на этапе построения
    std::vector<v2> p; v2 lo{1e9, 1e9}, hi{-1e9, -1e9};
    Poly() {} Poly(std::vector<v2> q, D r = 0) { p = r > 0 ? round(q, std::vector<D>(q.size(), r)) : q; bb(); } Poly(std::vector<v2> q, std::vector<D> r) { p = round(q, r); bb(); }
    void bb() { for (auto& a : p) lo = {min(lo.x, a.x), min(lo.y, a.y)}, hi = {max(hi.x, a.x), max(hi.y, a.y)}; }
    static std::vector<v2> round(const std::vector<v2>& q, const std::vector<D>& R) {
        std::vector<v2> o; int n = q.size();
        for (int i = 0; i < n; i++) {
            v2 b = q[i], a = q[(i + n - 1) % n], c = q[(i + 1) % n]; D la = len(a - b), lc = len(c - b); v2 u = (a - b) * (1 / la), w = (c - b) * (1 / lc); D cs = clamp(dot(u, w), -1, 1), h = std::acos(cs) / 2, r = R[i % R.size()];
            if (r <= 0 || h > PI / 2 - .01) { o.push_back(b); continue; }
            D tl = r / std::tan(h), m = .499 * min(la, lc); if (tl > m) tl = m, r = tl * std::tan(h); v2 p0 = b + u * tl, p1 = b + w * tl; v2 bis = u + w; bis = bis * (1 / len(bis)); v2 ce = b + bis * (r / sin(h)); D sw = PI - 2 * h; int k = max(2, (int)std::ceil(sw / (r > 20 ? .02 : r > 5 ? .045 : .12)));
            v2 e0 = (p0 - ce) * (1 / r), e1 = (p1 - ce) * (1 / r); D al = atan2(e0.x * e1.y - e0.y * e1.x, dot(e0, e1));
            for (int j = 0; j <= k; j++) { D t = al * j / k; o.push_back(ce + v2{e0.x * cos(t) - e0.y * sin(t), e0.x * sin(t) + e0.y * cos(t)} * r); }
        }
        return o;
    }
    D operator()(v2 q) const {
        D bx = max(max(lo.x - q.x, q.x - hi.x), max(lo.y - q.y, q.y - hi.y)); if (bx > 6) return bx; return ex(q); }                // далеко — достаточно оценки снизу (на границе 6 мм значение прыгает: для смешивания контуров брать ex)
    D ex(v2 q) const {                                                            // точное расстояние в любой точке
        D d = 1e18; bool in = false; int n = p.size();
        for (int i = 0, j = n - 1; i < n; j = i++) { v2 e = p[j] - p[i], w = q - p[i]; D t = clamp(dot(w, e) / max(dot(e, e), 1e-12), 0, 1); v2 b = w - e * t; d = min(d, dot(b, b)); if ((p[i].y > q.y) != (p[j].y > q.y) && q.x < (p[j].x - p[i].x) * (q.y - p[i].y) / (p[j].y - p[i].y) + p[i].x) in = !in; }
        return in ? -sqrt(d) : sqrt(d);
    }
};
// ---------------------------------------------------------------- тела
inline D ext(D d, D h, D r) { D a = d + r, b = h + r; return min(max(a, b), 0.) + hypot(max(a, 0.), max(b, 0.)) - r; }                       // вытянутый контур d, h = |z|−половина; рёбра радиусом r
inline D extc(D d, D h, D c) { return max(max(d, h), (d + h + c) * .70710678); }                                                             // то же с фаской c
inline D ext2(D d, D z, D z0, D z1, D r0, D r1) { return z < (z0 + z1) / 2 ? ext(d, z0 - z, r0) : ext(d, z - z1, r1); }                        // разные радиусы снизу и сверху
inline D box(v3 p, v3 h, D r) { D a = fabs(p.x) - h.x + r, b = fabs(p.y) - h.y + r, c = fabs(p.z) - h.z + r; return min(max(a, max(b, c)), 0.) + sqrt(sq(max(a, 0.)) + sq(max(b, 0.)) + sq(max(c, 0.))) - r; }
inline D cyl(v3 p, D R, D z0, D z1, D r) { return ext(hypot(p.x, p.y) - R, max(z0 - p.z, p.z - z1), r); }
inline D capsule(v3 p, v3 a, v3 b, D r) { v3 d = b - a, q = p - a; D t = clamp(dot(q, d) / max(dot(d, d), 1e-12), 0, 1); return len(q - d * t) - r; }
inline D U(D a, D b) { return min(a, b); } inline D I(D a, D b) { return max(a, b); } inline D S(D a, D b) { return max(a, -b); }
inline D Ir(D a, D b, D r) { return min(-r, max(a, b)) + hypot(max(r + a, 0.), max(r + b, 0.)); } inline D Ur(D a, D b, D r) { return -Ir(-a, -b, r); } inline D Sr(D a, D b, D r) { return Ir(a, -b, r); }   // скруглённые
inline D Ic(D a, D b, D c) { return max(max(a, b), (a + b + c) * .70710678); } inline D Uc(D a, D b, D c) { return -Ic(-a, -b, c); } inline D Sc(D a, D b, D c) { return Ic(a, -b, c); }                    // с фаской
inline D smin(D a, D b, D k) { D h = max(k - fabs(a - b), 0.) / k; return min(a, b) - h * h * h * k / 6; } inline D smax(D a, D b, D k) { return -smin(-a, -b, k); }                                          // плавное слияние
inline D tri(D x) { x = x - floor(x); return x < .5 ? 2 * x : 2 - 2 * x; }
// отверстие с резьбой: ось z, вход z = 0, глубина h (в −z); d — наружный диаметр, p — шаг, cs — заходная фаска. Далеко от отверстия — грубая оценка
inline D thread(v3 q, D d, D pitch, D h, D cs = .5, D top = 1) {
    D r = hypot(q.x, q.y), far = max(r - d / 2 - cs, max(q.z - top, -h - q.z)); if (far > 1.2) return far;
    D dep = .62 * pitch * .85, t = tri(q.z / pitch - atan2(q.y, q.x) / (2 * PI)); t = clamp((t - .12) / .70, 0, 1); D hole = (r - (d / 2 - dep + dep * t)) * .62;
    D cone = (r - d / 2 - cs - q.z) * .70710678; hole = min(hole, max(cone, -q.z - cs - d)); return max(hole, max(q.z - top, -h - q.z));
}
inline D hole(v3 q, D d, D h, D cs = .3, D top = 1) { D r = hypot(q.x, q.y); return max(min(r - d / 2, (r - d / 2 - cs - q.z) * .70710678), max(q.z - top, -h - q.z)); }
// головка винта в осях: z = 0 — опорная плоскость, головка вверх; возвращает тело без стержня
inline D hexsock(v2 p, D s) { return ngon2(p, 6, s / 2); }
inline D phillips(v3 q, D L, D w, D dep) { D a = min(max(fabs(q.x) - L / 2 * clamp(1 + q.z / dep * .55, 0, 1), fabs(q.y) - w / 2 * (1 + q.z / dep * .25)), max(fabs(q.y) - L / 2 * clamp(1 + q.z / dep * .55, 0, 1), fabs(q.x) - w / 2 * (1 + q.z / dep * .25))); return max(a * .85, max(-dep - q.z, q.z - 1)); }

// ---------------------------------------------------------------- сетка
struct Mesh { std::string name, mat; std::vector<float> v, n; std::vector<int> t; std::vector<float> uv; std::string tex; };
struct Node { uint8_t leaf = 0, corners = 0; float size = 0; int idx = -1; v3 p{0, 0, 0}, n{0, 0, 0}; Node* c[8] = {}; };
static const int VM[8][3] = {{0, 0, 0}, {0, 0, 1}, {0, 1, 0}, {0, 1, 1}, {1, 0, 0}, {1, 0, 1}, {1, 1, 0}, {1, 1, 1}};
static const int EV[12][2] = {{0, 4}, {1, 5}, {2, 6}, {3, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 1}, {2, 3}, {4, 5}, {6, 7}};
static const int CF[12][3] = {{0, 4, 0}, {1, 5, 0}, {2, 6, 0}, {3, 7, 0}, {0, 2, 1}, {4, 6, 1}, {1, 3, 1}, {5, 7, 1}, {0, 1, 2}, {2, 3, 2}, {4, 5, 2}, {6, 7, 2}};
static const int CE[6][5] = {{0, 1, 2, 3, 0}, {4, 5, 6, 7, 0}, {0, 4, 1, 5, 1}, {2, 6, 3, 7, 1}, {0, 2, 4, 6, 2}, {1, 3, 5, 7, 2}};
static const int FF[3][4][3] = {{{4, 0, 0}, {5, 1, 0}, {6, 2, 0}, {7, 3, 0}}, {{2, 0, 1}, {6, 4, 1}, {3, 1, 1}, {7, 5, 1}}, {{1, 0, 2}, {3, 2, 2}, {5, 4, 2}, {7, 6, 2}}};
static const int FE[3][4][6] = {{{1, 4, 0, 5, 1, 1}, {1, 6, 2, 7, 3, 1}, {0, 4, 6, 0, 2, 2}, {0, 5, 7, 1, 3, 2}}, {{0, 2, 3, 0, 1, 0}, {0, 6, 7, 4, 5, 0}, {1, 2, 0, 6, 4, 2}, {1, 3, 1, 7, 5, 2}}, {{1, 1, 0, 3, 2, 0}, {1, 5, 4, 7, 6, 0}, {0, 1, 5, 0, 4, 1}, {0, 3, 7, 2, 6, 1}}};
static const int EE[3][2][5] = {{{3, 2, 1, 0, 0}, {7, 6, 5, 4, 0}}, {{5, 1, 4, 0, 1}, {7, 3, 6, 2, 1}}, {{6, 4, 2, 0, 2}, {7, 5, 3, 1, 2}}};
static const int PE[3][4] = {{3, 2, 1, 0}, {7, 5, 6, 4}, {11, 10, 9, 8}};
inline int NTHR() { const char* e = getenv("FZ_THREADS"); return e ? max(1, atoi(e)) : 12; }

// запас на «спешащие» функции (наклон больше 1: рельеф, плавные переходы): ячейка отбрасывается, только если поверхность дальше LIP её полудиагоналей
static D LIP = 1.6;
template <class F, class W> struct Mesher {
    const F& f; const W& want; D base, fine; std::vector<std::deque<Node>> arena;
    Mesher(const F& f_, const W& w_) : f(f_), want(w_) {}
    v3 grad(v3 p, D e) const { return norm({f(v3{p.x + e, p.y, p.z}) - f(v3{p.x - e, p.y, p.z}), f(v3{p.x, p.y + e, p.z}) - f(v3{p.x, p.y - e, p.z}), f(v3{p.x, p.y, p.z + e}) - f(v3{p.x, p.y, p.z - e})}); }
    // ячейка пересекает кромку или крутое скругление (нормали расходятся) → делим дальше, до fine
    bool curved(v3 o, D s) const {
        D fv[8]; int in = 0; for (int i = 0; i < 8; i++) { fv[i] = f(v3{o.x + s * VM[i][0], o.y + s * VM[i][1], o.z + s * VM[i][2]}); in += fv[i] < 0; }
        D ee = max(s * .02, 1e-3); v3 n0{0, 0, 0}; bool h = false;
        if (in == 0 || in == 8) { D m = 1e9; for (int i = 0; i < 8; i++) m = min(m, fabs(fv[i])); if (m > s * .25) return false; }
        for (int i = 0; i < 8; i++) { v3 q{o.x + s * VM[i][0], o.y + s * VM[i][1], o.z + s * VM[i][2]}; if (fabs(fv[i]) > s * 1.1) continue; v3 g = grad(q, ee); q = q - g * fv[i]; g = grad(q, ee); if (!h) n0 = g, h = true; else if (dot(g, n0) < .93) return true; }
        return false;
    }
    // can — ячейку ещё можно делить; again — внутри излом или поверхность прошла между углами: делить обязательно (иначе рваная кромка или дыра)
    Node* leaf(v3 o, D s, std::deque<Node>& A, bool can, bool& again) const {
        D fv[8], mn = 1e9; uint8_t cs = 0; for (int i = 0; i < 8; i++) { fv[i] = f(v3{o.x + s * VM[i][0], o.y + s * VM[i][1], o.z + s * VM[i][2]}); mn = min(mn, fabs(fv[i])); if (fv[i] < 0) cs |= 1 << i; }
        if (cs == 0 || cs == 255) { again = can && mn < s * .6; return nullptr; }
        D a[6] = {0, 0, 0, 0, 0, 0}, b[3] = {0, 0, 0}; v3 mp{0, 0, 0}; int k = 0; v3 ps[12], ns[12];
        for (int e = 0; e < 12; e++) {
            int i = EV[e][0], j = EV[e][1]; if (((cs >> i) & 1) == ((cs >> j) & 1)) continue;
            v3 pa{o.x + s * VM[i][0], o.y + s * VM[i][1], o.z + s * VM[i][2]}, pb{o.x + s * VM[j][0], o.y + s * VM[j][1], o.z + s * VM[j][2]}; D fa = fv[i], fb = fv[j], ta = 0, tb = 1, t = .5;
            for (int q = 0; q < 6; q++) { t = ta + (tb - ta) * clamp(fa / (fa - fb), .05, .95); v3 pm = pa + (pb - pa) * t; D fm = f(pm); if (fabs(fm) < 1e-5) break; if ((fm < 0) == (fa < 0)) ta = t, fa = fm; else tb = t, fb = fm; }
            v3 p = pa + (pb - pa) * t, n = grad(p, max(s * .02, 1e-3)); ps[k] = p; ns[k] = n; mp = mp + p; k++;
        }
        if (can) for (int i = 1; i < k; i++) for (int j = 0; j < i; j++) if (dot(ns[i], ns[j]) < .94) { again = true; return nullptr; }
        mp = mp * (1. / k);
        for (int i = 0; i < k; i++) { v3 n = ns[i]; D d = dot(n, ps[i] - mp); a[0] += n.x * n.x; a[1] += n.x * n.y; a[2] += n.x * n.z; a[3] += n.y * n.y; a[4] += n.y * n.z; a[5] += n.z * n.z; b[0] += n.x * d; b[1] += n.y * d; b[2] += n.z * d; }
        // собственные векторы 3×3 (Якоби), малые собственные числа отбрасываются — вершина встаёт на ребро или угол
        D m[3][3] = {{a[0], a[1], a[2]}, {a[1], a[3], a[4]}, {a[2], a[4], a[5]}}, V[3][3] = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int it = 0; it < 12; it++) { int p = 0, q = 1; if (fabs(m[0][2]) > fabs(m[p][q])) p = 0, q = 2; if (fabs(m[1][2]) > fabs(m[p][q])) p = 1, q = 2; if (fabs(m[p][q]) < 1e-9) break;
            D th = (m[q][q] - m[p][p]) / (2 * m[p][q]), t = (th >= 0 ? 1 : -1) / (fabs(th) + sqrt(th * th + 1)), c = 1 / sqrt(t * t + 1), sn = t * c;
            for (int i = 0; i < 3; i++) { D x = m[i][p], y = m[i][q]; m[i][p] = c * x - sn * y; m[i][q] = sn * x + c * y; } for (int i = 0; i < 3; i++) { D x = m[p][i], y = m[q][i]; m[p][i] = c * x - sn * y; m[q][i] = sn * x + c * y; }
            for (int i = 0; i < 3; i++) { D x = V[i][p], y = V[i][q]; V[i][p] = c * x - sn * y; V[i][q] = sn * x + c * y; } }
        D mx = max(m[0][0], max(m[1][1], m[2][2])); v3 x{0, 0, 0};
        for (int i = 0; i < 3; i++) if (m[i][i] > .08 * mx) { D w = (V[0][i] * b[0] + V[1][i] * b[1] + V[2][i] * b[2]) / m[i][i]; x = x + v3{V[0][i], V[1][i], V[2][i]} * w; }
        v3 p = mp + x; D g = .1 * s; if (p.x < o.x - g || p.y < o.y - g || p.z < o.z - g || p.x > o.x + s + g || p.y > o.y + s + g || p.z > o.z + s + g) p = mp;
        D ee = max(s * .02, 1e-3); for (int i = 0; i < 2; i++) { D d = f(p); if (fabs(d) > s) break; if (fabs(d) < 2e-4) break; p = p - grad(p, ee) * d; }
        A.emplace_back(); Node* n = &A.back(); n->leaf = 1; n->corners = cs; n->size = (float)s; n->p = p; n->n = grad(p, ee); return n;
    }
    Node* build(v3 o, D s, int lv, std::deque<Node>& A) const {
        v3 c{o.x + s / 2, o.y + s / 2, o.z + s / 2}; D fc = f(c); if (fabs(fc) > s * .8660254 * LIP) return nullptr;
        D wc = want(c, s); if (s <= wc * 1.0001) { bool can = s > min(fine, wc) * 1.0001, again = false; if (!can || !curved(o, s)) { Node* q = leaf(o, s, A, can, again); if (!again) return q; } }
        Node* ch[8]; bool any = false; for (int i = 0; i < 8; i++) { ch[i] = build({o.x + s / 2 * VM[i][0], o.y + s / 2 * VM[i][1], o.z + s / 2 * VM[i][2]}, s / 2, lv + 1, A); any |= ch[i] != nullptr; }
        if (!any) return nullptr;
        // слияние плоских (почти плоских) мест: нормали детей совпадают и точки лежат в одной плоскости
        if (s <= base * 16.01) {
            int k = 0; v3 mn{0, 0, 0}, mp{0, 0, 0}; bool ok = true; uint8_t cs = 0;
            for (int i = 0; i < 8 && ok; i++) if (ch[i]) { if (!ch[i]->leaf) ok = false; else { mn = mn + ch[i]->n; mp = mp + ch[i]->p; k++; } }
            if (ok && k >= 3) {
                mn = norm(mn); mp = mp * (1. / k); D ct = s > base * 4.01 ? .99996 : .9994, lim = min(.012, .02 * s); for (int i = 0; i < 8 && ok; i++) if (ch[i]) if (dot(ch[i]->n, mn) < ct || fabs(dot(ch[i]->p - mp, mn)) > lim) ok = false;
                if (ok) {
                    int in = 0; for (int i = 0; i < 8; i++) { v3 q{o.x + s * VM[i][0], o.y + s * VM[i][1], o.z + s * VM[i][2]}; bool neg = f(q) < 0; if (neg) cs |= 1 << i, in++; if (neg != (dot(q - mp, mn) < 0) && fabs(dot(q - mp, mn)) > .02 * s) ok = false; }
                    for (int j = 0; j < 8 && ok; j++) { v3 q{o.x + s * (.25 + .5 * VM[j][0]), o.y + s * (.25 + .5 * VM[j][1]), o.z + s * (.25 + .5 * VM[j][2])}; D e = dot(q - mp, mn); if (fabs(e) > .06 * s && (f(q) < 0) != (e < 0)) ok = false; }
                    if (ok && in > 0 && in < 8) { A.emplace_back(); Node* n = &A.back(); n->leaf = 1; n->corners = cs; n->size = (float)s; v3 q{clamp(mp.x, o.x, o.x + s), clamp(mp.y, o.y, o.y + s), clamp(mp.z, o.z, o.z + s)}; n->p = q - mn * f(q); n->n = grad(n->p, max(s * .01, 1e-3)); return n; }
                }
            }
        }
        A.emplace_back(); Node* n = &A.back(); n->size = (float)s; for (int i = 0; i < 8; i++) n->c[i] = ch[i]; return n;
    }
    // --- обход
    std::vector<int> T;
    void edgeOut(Node* n[4], int dir) { float mn = 1e30f; int mi = 0; bool flip = false, sc[4]; int id[4];
        for (int i = 0; i < 4; i++) { int e = PE[dir][i], c1 = EV[e][0], c2 = EV[e][1]; int m1 = (n[i]->corners >> c1) & 1, m2 = (n[i]->corners >> c2) & 1; if (n[i]->size < mn) mn = n[i]->size, mi = i, flip = m1 != 0; id[i] = n[i]->idx; sc[i] = m1 != m2; }
        if (!sc[mi]) return; auto tr = [&](int a, int b, int c) { if (id[a] != id[b] && id[b] != id[c] && id[a] != id[c]) T.push_back(id[a]), T.push_back(id[b]), T.push_back(id[c]); };
        // порядок 0-1-3-2 по кругу; диагональ — короче
        D d1 = len(n[0]->p - n[3]->p), d2 = len(n[1]->p - n[2]->p); if (d1 <= d2 * 1.02) { if (!flip) tr(0, 1, 3), tr(0, 3, 2); else tr(0, 3, 1), tr(0, 2, 3); } else { if (!flip) tr(0, 1, 2), tr(1, 3, 2); else tr(0, 2, 1), tr(1, 2, 3); } }
    void edgeP(Node* n[4], int dir) { if (!n[0] || !n[1] || !n[2] || !n[3]) return; if (n[0]->leaf && n[1]->leaf && n[2]->leaf && n[3]->leaf) { edgeOut(n, dir); return; }
        for (int i = 0; i < 2; i++) { Node* e[4]; for (int j = 0; j < 4; j++) e[j] = n[j]->leaf ? n[j] : n[j]->c[EE[dir][i][j]]; edgeP(e, EE[dir][i][4]); } }
    void faceP(Node* n[2], int dir) { if (!n[0] || !n[1]) return; if (n[0]->leaf && n[1]->leaf) return;
        for (int i = 0; i < 4; i++) { Node* g[2]; for (int j = 0; j < 2; j++) g[j] = n[j]->leaf ? n[j] : n[j]->c[FF[dir][i][j]]; faceP(g, FF[dir][i][2]); }
        static const int od[2][4] = {{0, 0, 1, 1}, {0, 1, 0, 1}};
        for (int i = 0; i < 4; i++) { Node* e[4]; const int* o = od[FE[dir][i][0]]; for (int j = 0; j < 4; j++) e[j] = n[o[j]]->leaf ? n[o[j]] : n[o[j]]->c[FE[dir][i][1 + j]]; edgeP(e, FE[dir][i][5]); } }
    void cellP(Node* n) { if (!n || n->leaf) return; for (int i = 0; i < 8; i++) cellP(n->c[i]);
        for (int i = 0; i < 12; i++) { Node* g[2] = {n->c[CF[i][0]], n->c[CF[i][1]]}; faceP(g, CF[i][2]); } for (int i = 0; i < 6; i++) { Node* e[4]; for (int j = 0; j < 4; j++) e[j] = n->c[CE[i][j]]; edgeP(e, CE[i][4]); } }
    void run(Mesh& M, v3 lo, v3 hi, D cell, D fine_) {
        base = cell; fine = fine_; D sz = max(hi.x - lo.x, max(hi.y - lo.y, hi.z - lo.z)) + 2 * cell; int lv = 0; D s = cell; while (s < sz) s *= 2, lv++; v3 o{(lo.x + hi.x) / 2 - s / 2 + .37 * cell, (lo.y + hi.y) / 2 - s / 2 + .41 * cell, (lo.z + hi.z) / 2 - s / 2 + .43 * cell};
        int bl = min(4, max(0, lv - 3)), N = 1 << bl; D bs = s / N; std::vector<Node*> B(N * N * N, nullptr); int th = NTHR(); arena.resize(th); std::atomic<int> nx(0); std::vector<std::thread> ts;
        auto work = [&](int t) { for (;;) { int i = nx++; if (i >= N * N * N) break; int x = i / N / N, y = i / N % N, z = i % N; v3 q{o.x + bs * x, o.y + bs * y, o.z + bs * z}; if (q.x > hi.x + cell || q.y > hi.y + cell || q.z > hi.z + cell || q.x + bs < lo.x - cell || q.y + bs < lo.y - cell || q.z + bs < lo.z - cell) continue; B[i] = build(q, bs, bl, arena[t]); } };
        for (int t = 0; t < th; t++) ts.emplace_back(work, t); for (auto& t : ts) t.join();
        for (int n = N; n > 1; n /= 2) { std::vector<Node*> C(n / 2 * (n / 2) * (n / 2), nullptr); for (int x = 0; x < n / 2; x++) for (int y = 0; y < n / 2; y++) for (int z = 0; z < n / 2; z++) { Node* ch[8]; bool any = false; for (int i = 0; i < 8; i++) { ch[i] = B[((2 * x + VM[i][0]) * n + 2 * y + VM[i][1]) * n + 2 * z + VM[i][2]]; any |= ch[i] != nullptr; }
                if (any) { arena[0].emplace_back(); Node* q = &arena[0].back(); for (int i = 0; i < 8; i++) q->c[i] = ch[i]; q->size = 1e9f; C[(x * (n / 2) + y) * (n / 2) + z] = q; } } B = C; }
        Node* root = B[0]; std::vector<Node*> L; std::vector<Node*> st; if (root) st.push_back(root); while (!st.empty()) { Node* n = st.back(); st.pop_back(); if (n->leaf) { n->idx = L.size(); L.push_back(n); } else for (int i = 0; i < 8; i++) if (n->c[i]) st.push_back(n->c[i]); }
        cellP(root); size_t nt = T.size() / 3; M.v.resize(L.size() * 3); for (size_t i = 0; i < L.size(); i++) M.v[3 * i] = L[i]->p.x, M.v[3 * i + 1] = L[i]->p.y, M.v[3 * i + 2] = L[i]->p.z;
        M.t = T; M.n.resize(nt * 9); nx = 0; ts.clear(); size_t bk = 4096;
        auto nw = [&]() { for (;;) { size_t a = (size_t)(nx++) * bk; if (a >= nt) break; for (size_t i = a; i < min(nt, a + bk); i++) { Node* q[3] = {L[T[3 * i]], L[T[3 * i + 1]], L[T[3 * i + 2]]}; v3 g = norm(cross(q[1]->p - q[0]->p, q[2]->p - q[0]->p)), ce = (q[0]->p + q[1]->p + q[2]->p) * (1. / 3);
                    D mn = min(q[0]->size, min(q[1]->size, q[2]->size)), mxs = max(q[0]->size, max(q[1]->size, q[2]->size)), ee = max(mn * .02, 1e-3); v3 gc = grad(ce, ee); if (dot(gc, g) < 0) { std::swap(q[1], q[2]); std::swap(M.t[3 * i + 1], M.t[3 * i + 2]); }
                    for (int k = 0; k < 3; k++) { v3 n = q[k]->n; if (mxs > mn * 1.5 || dot(n, gc) < .93) { v3 m = grad(q[k]->p + (ce - q[k]->p) * (dot(n, gc) < .8 ? .5 : .3), ee); n = dot(m, gc) > .80 ? m : gc; } M.n[9 * i + 3 * k] = n.x; M.n[9 * i + 3 * k + 1] = n.y; M.n[9 * i + 3 * k + 2] = n.z; } } } };
        for (int t = 0; t < th; t++) ts.emplace_back(nw); for (auto& t : ts) t.join();
    }
};
static std::vector<Mesh>& MODEL() { static std::vector<Mesh> m; return m; }
static bool SKIP(const std::string& n) { const char* e = getenv("ONLY"); if (!e) return false; std::string s = std::string(",") + e + ","; return s.find("," + n + ",") == std::string::npos; }
// fine — самая мелкая ячейка на кромках (0 → cell / 4)
template <class F, class W> void part(const char* name, const char* mat, v3 lo, v3 hi, D cell, const F& f, const W& want, D fine = 0) {
    if (SKIP(name)) return; auto t0 = std::chrono::steady_clock::now(); const char* q = getenv("COARSE"); D k = q ? atof(q) : 1; MODEL().emplace_back(); Mesh& M = MODEL().back(); M.name = name; M.mat = mat;
    // местная ячейка округляется до cell / 2^n
    auto w2 = [&](v3 c, D s) { D w = want(c, s) * k; return w >= cell * k ? cell * k : w; }; { Mesher<F, decltype(w2)> m(f, w2); m.run(M, lo, hi, cell * k, (fine > 0 ? fine : cell / 4) * k); }
    fprintf(stderr, "  %-16s %-8s %8zu тр  %.1f с\n", name, mat, M.t.size() / 3, std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count());
}
template <class F> void part(const char* name, const char* mat, v3 lo, v3 hi, D cell, const F& f, D fine = 0) { part(name, mat, lo, hi, cell, f, [=](v3, D) { return 1e9; }, fine); }
// наклейка/надпись: прямоугольник w × h с картинкой tex ложится на поверхность f вдоль −n; o — середина над поверхностью
template <class F> void decal(const char* name, const char* tex, v3 o, v3 ux, v3 n, D w, D h, const F& f, int nx = 40, int ny = 16, D off = .012, D reach = 12) {
    if (SKIP(name)) return; n = norm(n); ux = norm(ux - n * dot(ux, n)); v3 uy = cross(n, ux); MODEL().emplace_back(); Mesh& M = MODEL().back(); M.name = name; M.mat = "decal"; M.tex = tex;
    std::vector<v3> P, N; for (int j = 0; j <= ny; j++) for (int i = 0; i <= nx; i++) { v3 p = o + ux * (w * ((D)i / nx - .5)) + uy * (h * ((D)j / ny - .5)); D t = 0; for (int k = 0; k < 200 && t < reach; k++) { D d = f(p - n * t); if (d < 1e-3) break; t += d * .8; } p = p - n * t; D e = .02; v3 g = norm({f(v3{p.x + e, p.y, p.z}) - f(v3{p.x - e, p.y, p.z}), f(v3{p.x, p.y + e, p.z}) - f(v3{p.x, p.y - e, p.z}), f(v3{p.x, p.y, p.z + e}) - f(v3{p.x, p.y, p.z - e})}); P.push_back(p + g * off); N.push_back(g); }
    for (auto& p : P) M.v.push_back(p.x), M.v.push_back(p.y), M.v.push_back(p.z);
    auto tr = [&](int a, int b, int c) { for (int q : {a, b, c}) { M.t.push_back(q); M.n.push_back(N[q].x); M.n.push_back(N[q].y); M.n.push_back(N[q].z); int i = q % (nx + 1), j = q / (nx + 1); M.uv.push_back((float)i / nx); M.uv.push_back((float)j / ny); } };
    for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) { int a = j * (nx + 1) + i, b = a + 1, c = a + nx + 1, d = c + 1; tr(a, b, d); tr(a, d, c); }
}
inline void save(const char* path) {
    FILE* f = fopen(path, "wb"); if (!f) { perror(path); exit(1); } auto w = [&](const void* p, size_t n) { fwrite(p, 1, n, f); }; auto wi = [&](int32_t v) { w(&v, 4); }; auto ws = [&](const std::string& s) { wi(s.size()); w(s.data(), s.size()); }; size_t tt = 0;
    w("FZM1", 4); wi(MODEL().size());
    for (auto& M : MODEL()) { ws(M.name); ws(M.mat); ws(M.tex); wi(M.v.size() / 3); wi(M.t.size() / 3); wi(M.uv.size() ? 1 : 0); w(M.v.data(), M.v.size() * 4); w(M.t.data(), M.t.size() * 4); std::vector<int16_t> q(M.n.size()); for (size_t i = 0; i < q.size(); i++) q[i] = (int16_t)std::lround(clamp(M.n[i], -1, 1) * 32767); w(q.data(), q.size() * 2); if (M.uv.size()) w(M.uv.data(), M.uv.size() * 4); tt += M.t.size() / 3; }
    fclose(f); fprintf(stderr, "%s: частей %zu, треугольников %zu\n", path, MODEL().size(), tt);
}
