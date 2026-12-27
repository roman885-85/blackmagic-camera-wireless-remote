// Штатив (обобщённый, не конкретная марка) → mesh/stand.fzm, оси FZ-1.
// Ножки — труба Ø28 под хомут FZ-1; наклон 22°, шарниры на радиусе 42 мм, как в чертежах (fzrig.py: LEG, SPZ, LSP).
//   clang++ -O3 -march=haswell -ffast-math -std=c++17 -I . stand.cpp -o stand && FZ_THREADS=8 ./stand ../mesh/stand.fzm
#include "turn.h"
static const D SZ = -178.9, SY = -40, HR = 42, HD = -16, LS = 22 * PI / 180;                    // верх площадки, ось; радиус и высота шарнира ножки; наклон
struct Tf { v3 x, y, z, o; v3 r(v3 q) const { return x * q.x + y * q.y + z * q.z; } v3 operator()(v3 q) const { return o + r(q); } };
static void moved(Mesh& M, const Tf& t) {
    for (size_t i = 0; i < M.v.size(); i += 3) { v3 q = t({M.v[i], M.v[i + 1], M.v[i + 2]}); M.v[i] = q.x; M.v[i + 1] = q.y; M.v[i + 2] = q.z; }
    for (size_t i = 0; i < M.n.size(); i += 3) { v3 q = t.r({M.n[i], M.n[i + 1], M.n[i + 2]}); M.n[i] = q.x; M.n[i + 1] = q.y; M.n[i + 2] = q.z; }
}
static const Tf UP{{1, 0, 0}, {0, 0, 1}, {0, -1, 0}, {0, 0, 0}};                                 // точёная деталь: ось Y → Z (вверх)
static void turned(const char* n, const char* m, std::vector<v2> p, std::vector<D> r = {}, int seg = 160) { if (SKIP(n)) return; lathe(n, m, p, r, seg); moved(MODEL().back(), UP); }
static D slab(D x, D a, D b) { return max(a - x, x - b); }
static const Tf CR{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}, {0, SY, SZ}};                                // оси штатива → FZ-1
static Tf leg(D az) { D a = az * PI / 180, s = sin(LS), c = cos(LS); v3 R{cos(a), sin(a), 0}, T{-sin(a), cos(a), 0}, Z{-s * R.x, -s * R.y, c}; return {cross(T, Z), T, Z, v3{HR * R.x, SY + HR * R.y, SZ + HD}}; }
// ---------------------------------------------------------------- «паук»: ступица и три вилки под шарниры
static D crown(v3 p) {
    D r = hypot(p.x, p.y), z = p.z; D b = Ir(r - 27, slab(z, -40, -8), 2.2);
    for (int k = 0; k < 3; k++) {
        D a = (90 + 120 * k) * PI / 180; v3 q{p.x * cos(a) + p.y * sin(a), -p.x * sin(a) + p.y * cos(a), z};
        D pr = Ur(hypot(q.x - HR, z - HD) - 11.2, Ir(max(4 - q.x, q.x - HR), max(z + 5.2 + (HR - q.x) * .03, -z - 29 - (q.x - HR) * .42), 1.5), 5); D arm = Ir(pr, fabs(q.y) - 16.6, 1.6);
        D slot = Ir(fabs(q.y) - 9.6, 27.5 - q.x, 2.5); arm = Sr(arm, slot, .6); b = Ur(b, arm, 3.2); }
    for (int k = 0; k < 3; k++) { D a = (30 + 120 * k) * PI / 180; v3 q{p.x * cos(a) + p.y * sin(a), -p.x * sin(a) + p.y * cos(a), z}; b = Sr(b, max(rbox2({q.y, z + 25}, 8.5, 9.5, 3), 24.2 - q.x), .8); }          // облегчение между вилками
    return Sr(b, r - 13.4, .6);
}
// ---------------------------------------------------------------- плечо ножки (свои оси: z — вверх вдоль ножки, x — наружу, y — ось шарнира)
static D shoulder(v3 p) {
    D z = p.z, r = hypot(p.x, p.y); D ey = Ir(hypot(p.x, z) - 10, fabs(p.y) - 9.2, .8), web = Ir(max(fabs(p.x) - 9.4, slab(z, -24, 0)), fabs(p.y) - 9.2, .8); D sl = Ir(r - 17.2, slab(z, -38, -14.5), 2.2);
    D s = Ur(min(ey, web), sl, 3); D bs = Ir(max(slab(p.x, -24.5, -10), slab(z, -35.5, -20.5)), fabs(p.y) - 7.5, 1.6); s = Ur(s, bs, 1.4); s = Sr(s, max(max(fabs(p.y) - .8, p.x + 8), z + 17), .15);
    s = Sr(s, max(hypot(p.x + 20.4, z + 28) - 4.8, 5.2 - p.y), .2); s = Sr(s, max(r - 14.05, z + 18), .3); return s;
}
int main(int c, char** a) {
    size_t i0 = MODEL().size();
    turned("plate", "anod", {{-7.5, 0}, {-7.5, 24}, {-6.4, 30}, {-.8, 31}, {-.8, 0}}, {0, .6, .8, .6, 0}, 256); turned("rubber", "grip", {{-1.2, 14}, {0, 14}, {0, 28.6}, {-1.2, 28.6}}, {0, .4, .4, 0}, 192);
    turned("neck", "anod", {{-9, 0}, {-9, 19}, {-7, 19}, {-7, 0}}, {}, 128); part("crown", "castblk", {-60, -60, -46}, {60, 60, -3.5}, .9, crown, .22);
    turned("column", "legtube", {{-88, 0}, {-88, 13.2}, {-30, 13.2}, {-30, 0}}, {}, 160); turned("cap", "castblk", {{-97, 0}, {-97, 12.6}, {-86, 14.8}, {-84, 14.8}, {-84, 0}}, {0, 1.6, .8, .5, 0}, 160);
    part("hook", "zifsteel", {-9, -3, -114}, {9, 3, -95}, .5, [](v3 p) { D q = hypot(p.x, p.z + 103.5) - 6.2; return min(hypot(q, p.y) - 1.35, Ir(hypot(p.x, p.y) - 2.4, slab(p.z, -98.6, -95.5), .4)); }, .18);
    part("lock", "zifknob", {-14, -14, 0}, {14, 14, 26}, .5, [](v3 p) { D an = atan2(p.y, p.x), r = hypot(p.x, p.y); D R = 9.6 + .75 * cos(6 * an); D k = Ir((r - R) * .93, slab(p.z, 5, 17), 1.4); return Ur(k, Ir(r - 5.2, slab(p.z, .2, 8), .4), 1.2); }, .16);
    { Mesh& M = MODEL().back(); D b = 30 * PI / 180; v3 n{cos(b), sin(b), 0}; moved(M, {{-sin(b), cos(b), 0}, {0, 0, 1}, n, n * 23.4 + v3{0, 0, -25}}); }
    turned("bub.o", "zifpanel", {{0, 5}, {1.6, 5}, {1.6, 6.4}, {0, 6.4}}, {.1, .2, .2, .1}, 96); turned("bub.g", "bubble", {{0, 0}, {1.1, 0}, {1.1, 5}, {0, 5}}, {}, 96); decal("bub.t", "z-bub.png?r=.08&coat=1,.03", {0, 0, 1.1}, {1, 0, 0}, {0, 0, 1}, 10, 10, [](v3 p) { return p.z - 1.1; }, 2, 2);
    for (size_t k = MODEL().size() - 3; k < MODEL().size(); k++) moved(MODEL()[k], {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}, {27.5 * cos(150 * PI / 180) * 1.32, 27.5 * sin(150 * PI / 180) * 1.32, -9.6}});
    if (getenv("NOBUB")) MODEL().resize(MODEL().size() - 3);
    for (size_t k = i0; k < MODEL().size(); k++) moved(MODEL()[k], CR);
    // ножка: плечо, упор угла, труба, два поворотных зажима, резиновая пятка — одна на три положения
    size_t l0 = MODEL().size(); std::vector<Mesh> L;
    part("shoulder", "castblk", {-26, -18.5, -40}, {18.5, 18.5, 11.5}, .8, shoulder, .2);
    part("latch", "zifsteel", {8.4, -8, -13}, {15.5, 8, 5.5}, .45, [](v3 p) { D d = Ir(max(slab(p.x, 9.2, 11.6), slab(p.z, -11.5, 3)), fabs(p.y) - 6.8, .5); return Ur(d, Ir(max(slab(p.x, 9.2, 14.6), slab(p.z, 1.2, 4.4)), fabs(p.y) - 6.8, .7), .8); }, .15);
    turned("tube", "legtube", {{-304, 0}, {-304, 14}, {-30, 14}, {-30, 0}}, {}, 224);
    turned("ring1", "anod", {{-300, 13}, {-300, 16.2}, {-291.5, 16.2}, {-290, 14.8}, {-290, 13}}, {0, .3, .5, .4, 0}, 192);
    gring("lock1", "grip", 17.4, ribPat(28, 17.4, 2.5, 1.0, .35, .3), rows(-322, -300.4, 17.4, 12, {1.4, 1.2}, {1.4, 1.2}, 3), [](const Nd& q, int) { return q.dep; }); moved(MODEL().back(), UP);
    turned("ring2", "anod", {{-330.5, 11}, {-330.5, 14.4}, {-323.4, 14.4}, {-322.2, 13.4}, {-322.2, 11}}, {0, .3, .5, .4, 0}, 192);
    gring("lock2", "grip", 15.6, ribPat(25, 15.6, 2.5, 1.0, .35, .3), rows(-352, -330.9, 15.6, 10, {1.4, 1.2}, {1.4, 1.2}, 3), [](const Nd& q, int) { return q.dep; }); moved(MODEL().back(), UP);
    turned("tube3", "legtube", {{-362, 0}, {-362, 9.6}, {-350, 9.6}, {-350, 0}}, {}, 160); turned("foot", "grip", {{-389, 0}, {-388.2, 6}, {-383, 11.8}, {-377, 13.2}, {-363, 11.6}, {-358, 11.0}, {-358, 0}}, {0, 3, 4, 3, 1.2, .8, 0}, 192);
    for (int s = 0; s < 2; s++) { char n[16]; snprintf(n, 16, "bolt%d", s); turned(n, "zifsteel", {{16.4, 0}, {16.4, 6.6}, {17.9, 6.6}, {18.6, 5.9}, {18.6, 2.35}, {16.9, 2.35}, {16.9, 0}}, {0, .1, .25, .25, .15, 0, 0}, 96); moved(MODEL().back(), s ? Tf{{-1, 0, 0}, {0, 0, 1}, {0, 1, 0}, {0, 0, 0}} : Tf{{1, 0, 0}, {0, 0, 1}, {0, -1, 0}, {0, 0, 0}}); }
    turned("m5", "steel", {{0, 0}, {0, 4.25}, {4.6, 4.25}, {5, 3.8}, {5, 2.1}, {2.6, 2.1}, {2.6, 0}}, {0, 0, .2, .2, .1, 0, 0}, 96); moved(MODEL().back(), {{1, 0, 0}, {0, 0, -1}, {0, 1, 0}, {-20.4, 5.3, -28}});
    for (size_t k = l0; k < MODEL().size(); k++) L.push_back(MODEL()[k]);
    MODEL().resize(l0); for (int k = 0; k < 3; k++) { D az = 90 + 120 * k; Tf t = leg(az); for (auto& M : L) { Mesh Q = M; char n[40]; snprintf(n, 40, "leg%d.%s", (int)az, M.name.c_str()); Q.name = n; moved(Q, t); MODEL().push_back(Q); } }
    save(a[1]);
}
