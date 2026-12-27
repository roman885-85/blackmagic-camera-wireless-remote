// Три объектива, под которые рассчитан FZ-1, с переходниками — модели для картинок: Nikon AF-S DX 16-85, Lumix G Vario 35-100/4-5.6, Olympus Zuiko Digital 14-45.
// Положения и диаметры колец — те же, что в real_cam.scad (по ним рассчитан FZ-1); форма, рисунок резины и надписи — по фотографиям.
// Оси FZ-1: ось объектива — Y (вперёд), вверх Z, вправо от оператора X; байонет камеры — y = 3.
// Сборка: clang++ -O3 -march=haswell -ffast-math -std=c++17 lens.cpp -o lens && ./lens nikon ../mesh/nikon.fzm   (lumix, olympus)
#include "turn.h"
static D RR(v3 p) { return hypot(p.x, p.z); }
static D AA(v3 p) { return atan2(p.x, p.z); }                                                      // 0 — вверху, + к рукоятке
static D ring(v3 p, D y0, D y1, D d, D r0 = .3, D r1 = .3) { return ext2(RR(p) - d / 2, p.y, y0, y1, r0, r1); }
static D in_(v3 p, D d) { return d / 2 - RR(p); }                                                   // снаружи внутреннего диаметра
static D tube(v3 p, D y0, D y1, D d, D di, D r = .25) { return Ir(ring(p, y0, y1, d, r, r), in_(p, di), .15); }
// тело вращения: ломаная (y, радиус) со скруглениями
struct Rev { Poly q; D operator()(v3 p) const { return q.ex({p.y, RR(p)}); } };
// надпись, обёрнутая вокруг оси объектива: центр на угле a0 (градусы от верха, + к рукоятке), верх букв — вперёд
template <class F> void wrap(const char* name, const char* tex, D y, D a0, D w, D h, D R, const F& f, int nx = 60, int ny = 8, D off = .015, D reach = 3) {
    if (SKIP(name)) return; MODEL().emplace_back(); Mesh& M = MODEL().back(); M.name = name; M.mat = "decal"; M.tex = tex; std::vector<v3> P, N;
    for (int j = 0; j <= ny; j++) for (int i = 0; i <= nx; i++) { D a = a0 * PI / 180 + w * ((D)i / nx - .5) / R; v3 n{sin(a), 0, cos(a)}; v3 o = n * (R + reach / 2); o.y = y + h * ((D)j / ny - .5); D t = 0; for (int k = 0; k < 120 && t < reach; k++) { D d = f(o - n * t); if (d < 1e-3) break; t += d * .8; } N.push_back(n); P.push_back(o - n * (t - off)); }
    for (auto& p : P) M.v.push_back(p.x), M.v.push_back(p.y), M.v.push_back(p.z);
    auto tr = [&](int a, int b, int c) { for (int q : {a, b, c}) { M.t.push_back(q); M.n.push_back(N[q].x); M.n.push_back(N[q].y); M.n.push_back(N[q].z); M.uv.push_back((float)(q % (nx + 1)) / nx); M.uv.push_back((float)(q / (nx + 1)) / ny); } };
    for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) { int a = j * (nx + 1) + i, b = a + 1, c = a + nx + 1, d = c + 1; tr(a, b, d); tr(a, d, c); }
}
// линза: края на y, диаметр d; sf — стрела передней поверхности (+ наружу), sb — задней (+ вперёд), th — толщина по краю
static D lens_(v3 p, D y, D d, D sf, D sb, D th) {
    auto cap = [&](D y0, D s) { if (fabs(s) < .05) return p.y - y0; D Rs = (d * d / 4 + s * s) / (2 * s); D c = y0 + s - Rs; D l = len(v3{p.x, p.y - c, p.z}); return s > 0 ? l - Rs : -Rs - l; };
    return Ir(Ir(cap(y, sf), -cap(y - th, sb), .15), RR(p) - d / 2, .15);
}
// диафрагма: семь лепестков
static D iris(v3 p, D y, D d, D da) { D c = RR(p) - d / 2; D a = 1e9; for (int i = 0; i < 7; i++) { v2 q = rot({p.x, p.z}, i * 360. / 7); a = i ? max(a, q.x) : q.x; } a -= da / 2; D z = fabs(p.y - y) - .35; D sp = 1e9; for (int i = 0; i < 7; i++) { v2 q = rot({p.x, p.z}, i * 360. / 7 + 26); sp = min(sp, max(fabs(q.x - da / 2) - .06, -q.y)); } D b = max(max(c, z), -a); return Sr(b, max(sp, y + .2 - p.y), .03); }
struct Gl { D y, d, sf, sb, th; const char* m; };
static void glass(const std::vector<Gl>& g) { int i = 0; for (auto& l : g) { char n[12]; snprintf(n, 12, "gl%d", ++i); D m = l.d / 2 + .6; part(n, l.m, {-m, l.y - l.th - 6, -m}, {m, l.y + max(l.sf, 0.) + 1, m}, .9, [&](v3 p) { return lens_(p, l.y, l.d, l.sf, l.sb, l.th); }, .3); } }
// внутренняя труба с чернёными ступенями: видна спереди сквозь стекло; r0 → r1 на глубине L
static void cavity(D y1, D L, D Ro, D r0, D r1, int n) { std::vector<v2> p{{y1 - L - 1, Ro}, {y1, Ro}, {y1, r0}}; for (int i = 0; i < n; i++) { D a = y1 - L * (i + .62) / n, b = y1 - L * (i + 1.) / n, r = r0 + (r1 - r0) * i / n, q = r0 + (r1 - r0) * (i + 1.) / n; p.push_back({a, r}); p.push_back({a - .02, q - .25}); p.push_back({b, q}); } p.push_back({y1 - L - 1, r1}); lathe("cavity", "lensbaf", p, {}, 200); }
static void dot_(const char* n, D y, D a, D R, D d, const char* m, D slope = 0) { D A = a * PI / 180, cs = 1 / hypot(1, slope); v3 o{R * sin(A), y, R * cos(A)}; part(n, m, o - v3{3, 3, 3}, o + v3{3, 3, 3}, .25, [&](v3 p) { Fr f = frame(o, {sin(A) * cs, -slope * cs, cos(A) * cs}); v3 q = f(p); return cyl(q, d / 2, -1.2, .06, .04); }, .06); }
// резьба под светофильтр: ступеньки от y0 до y1, вершины на радиусе R
static void filterth(const char* mat, D y0, D y1, D R, D Ro) { std::vector<v2> p{{y0 - .6, Ro}, {y1 + .3, Ro}, {y1 + .3, R + .62}}; int n = (int)((y1 - y0) / .75); for (int i = 0; i < n; i++) { D y = y1 - i * .75; p.push_back({y - .05, R + .5}); p.push_back({y - .30, R + .03}); p.push_back({y - .42, R + .03}); p.push_back({y - .67, R + .5}); } p.push_back({y0 - .6, R + .5}); lathe("thread", mat, p, {}, 200); }
static const char *PL = "lensblk", *RB = "lensrub", *GLS = "lensgloss", *AN = "lensano", *MT = "camring";
static D dflt(const Nd& q, int) { return q.dep; }
static void ribs(const char* name, const char* mat, D y0, D y1, D d, int n, D w, D dp, D sl, D f, v2 c0, v2 c1, int k = 1) { gring(name, mat, d / 2, ribPat(n, d / 2, w, dp, sl, f), rows(y0, y1, d / 2, d / 2 - 4, c0, c1, k), dflt); }
// ================================================================ Nikon 16-85 + переходник F → MFT
static void nikon() {
    // переходник: чёрное анодирование, кольцо с накаткой, хромированные торцы
    lathe("ad.body", AN, {{5, 22}, {5, 31.6}, {6.2, 32.8}, {13.6, 32.8}, {14.2, 32.2}, {14.6, 32.2}, {14.6, 22}}, {0, .3, .4, .4, .2, .1, 0}); lathe("ad.body2", AN, {{21.9, 22}, {21.9, 32.2}, {22.5, 32.9}, {27.6, 32.9}, {28.6, 32.2}, {28.6, 22}}, {0, .2, .3, .4, .3, 0});
    ribs("ad.ring", AN, 14.75, 21.8, 66.4, 72, 1.55, .75, .12, .2, {.5, .5}, {.5, .5}); lathe("ad.m1", MT, {{3, 22}, {3, 31.5}, {5.2, 31.5}, {5.2, 22}}, {0, .25, .1, 0}); lathe("ad.m2", MT, {{28.4, 24}, {28.4, 31.8}, {30.3, 31.8}, {30.3, 24}}, {0, .25, .25, 0});
    auto cyl_ = [](D R) { return [R](v3 p) { return RR(p) - R; }; }; wrap("t.ad", "n-ad.png?r=.5", 9.9, 0, 40, 4.4, 32.8, cyl_(32.8), 60, 2); dot_("ad.dot", 25.4, 0, 32.9, 2, "dotred");
    // корпус: юбка у байонета и задняя часть с площадками переключателей слева
    auto rear = [](v3 p) { static const Rev rv{Poly({{30.3, 24}, {30.3, 30.2}, {31.2, 30.8}, {34.6, 32.6}, {38.4, 34.1}, {54.3, 34.6}, {55, 34.2}, {55, 24}}, {.1, .5, 1, 4, 3, .4, .3, .1})}; D b = rv(p); if (p.y < 34 || p.y > 57 || p.x > -8) return b;
        for (int i = 0; i < 3; i++) { D a = (-74 - 25.5 * i) * PI / 180; Fr f = frame({35.6 * sin(a), 45.4, 35.6 * cos(a)}, {sin(a), 0, cos(a)}, {cos(a), 0, -sin(a)}); v3 q = f(p); D pl = Ir(rbox2({q.x, q.y}, 7.4, 8.8, 1.2), max(q.z, -6 - q.z), .35); pl = Sr(pl, max(slot2({q.x + 1.2, q.y}, {0, -3.1}, {0, 3.1}, 2.4), -1.1 - q.z), .15); b = Ur(b, pl, .5); } return b; };
    part("rear", PL, {-38, 29, -36}, {36, 57, 36}, .8, rear, .16);
    for (int i = 0; i < 3; i++) { D a = (-74 - 25.5 * i) * PI / 180; v3 n{sin(a), 0, cos(a)}, ux{cos(a), 0, -sin(a)}, o{35.6 * n.x, 45.4, 35.6 * n.z}; Fr f = frame(o, n, ux); char nm[12], tx[32]; snprintf(nm, 12, "sw%d", i); snprintf(tx, 32, "n-sw%d.png?r=.5", i); D sg = i == 1 ? -1.2 : 1.2; part(nm, GLS, o - v3{8, 8, 8}, o + v3{8, 8, 8}, .35, [&](v3 p) { v3 q = f(p); q.x += 1.2; q.y -= sg; D d = ext(slot2({q.x, q.y}, {0, -1.7}, {0, 1.7}, 2.15), fabs(q.z + .2) - 1., .2); d = Sr(d, max(fabs(tri(q.y / 1.1) - .5) * .5 - .1, .4 - q.z), .05); return d; }, .08); decal((std::string("t.") + nm).c_str(), tx, o, ux, n, 14, 17, [&](v3 p) { return min(rear(p), 1e3); }, 8, 8, .02); }
    ribs("focus", RB, 55.3, 64.2, 72, 86, 1.45, .95, .16, .3, {1.3, 1.05}, {1.3, 1.05}, 4);
    auto win = [](v3 p) { static const Rev rv{Poly({{64.4, 24}, {64.4, 35.1}, {64.8, 35.5}, {66.9, 35.5}, {67.5, 35}, {83.6, 35}, {84.1, 34.7}, {84.1, 24}}, {.1, .2, .3, .3, .3, .4, .2, .1})}; D b = rv(p); if (p.y < 65 || p.y > 86) return b; D a = AA(p), s = a * 35, v = p.y - 75.6; D fr = fabs(rbox2({s, v}, 24.1, 7.5, 1.1)) - .13; b = Sr(b, max(fr, 34.7 - RR(p)), .06); for (int k : {-1, 1}) { D sp = (a - k * 62 * PI / 180) * 35; b = Sr(b, max(rbox2({sp, v}, 5.6, 6.9, 1), 34.6 - RR(p)), .15); } b = Sr(b, max(rbox2({s, v - 1.75}, 11.8, 3.35, .5), 33.9 - RR(p)), .1); return b; };
    part("window", PL, {-37, 63.8, -37}, {37, 84.8, 37}, .7, win, .12);
    part("glass", "lenswin", {-13, 70, 30}, {13, 82, 37}, .4, [](v3 p) { D s = AA(p) * 35; return Ir(rbox2({s, p.y - 77.35}, 11.6, 3.2, .5), max(RR(p) - 34.5, 33.2 - RR(p)), .12); }, .1); wrap("t.win", "n-win.png?r=.5", 77.35, 0, 23.2, 6.4, 34.5, cyl_(34.5), 30, 2, .02);
    wrap("t.plate", "n-plate.png?r=.32&m=.85", 75.6, 0, 48, 15, 35, cyl_(35), 60, 2, .02); part("vrp", PL, {-8, 40, 30}, {8, 50, 38}, .4, [](v3 p) { D s = AA(p) * 34.5; return Ir(rbox2({s, p.y - 45.2}, 5.8, 2.8, .6), max(RR(p) - 34.75, 33 - RR(p)), .15); }, .1); wrap("t.vr", "n-vr.png?r=.34&m=.8", 45.2, 0, 11.4, 5.4, 34.75, cyl_(34.75), 16, 2, .02);
    dot_("d1", 35.4, 0, 32.98, 1.5, "dotw", .39); dot_("d2", 83, 0, 34.95, 1.3, "dotw"); dot_("d3", 106.8, 0, 35.3, 1.4, "dotw");
    // кольцо зума: гладкий поясок с числами и резина — рёбра с тонкими прорезями
    lathe("zband", PL, {{84.35, 26}, {84.35, 35.1}, {84.8, 35.5}, {88.2, 35.5}, {88.2, 26}}, {0, .2, .3, .1, 0}); lathe("zband2", PL, {{103.9, 26}, {103.9, 35.4}, {105, 35.5}, {105.4, 35.1}, {105.4, 26}}, {0, .1, .3, .2, 0});
    { std::vector<D> mid; const D h = 15.9 / 4; for (int k = 1; k < 4; k++) { D y = 88.2 + h * k; for (D q : {-.28, -.13, .13, .28}) mid.push_back(y + q); } auto Y = rows(88.2, 104.1, 36, 32, {.8, .7}, {.8, .7}, 3, mid); gring("zoom", RB, 36, ribPat(63, 36, 1.9, .9, .14, .22), Y, [&](const Nd& q, int j) { D d = q.dep; D y = Y[j].x; for (int k = 1; k < 4; k++) if (fabs(y - 88.2 - h * k) < .2) d = max(d, .42); return d; }); }
    wrap("t.zoom", "n-zoom.png?r=.5", 86.35, -29, 44, 3.4, 35.5, cyl_(35.5), 80, 2);
    // перед: штык под бленду, ободок с резьбой под светофильтр 67 мм
    auto fr = [](v3 p) { static const Rev rv{Poly({{105.7, 27}, {105.7, 34.6}, {106.1, 35.2}, {108.3, 35.4}, {108.6, 34.7}, {109.5, 34.7}, {109.9, 35.4}, {114.5, 35.6}, {115.25, 35}, {115.25, 34.1}, {114.9, 33.8}, {109.8, 33.8}, {109.8, 27}}, {.1, .3, .4, .3, .1, .1, .3, .6, .25, .2, .1, .1, .1})}; D b = rv(p); if (fabs(p.y - 110.8) < 3) for (int k = 0; k < 3; k++) { D a = AA(p) - (30 + 120 * k) * PI / 180; a -= 2 * PI * floor(a / (2 * PI) + .5); D s = a * 35; b = Sr(b, max(max(fabs(s) - 13, fabs(p.y - 110.8) - .75), 34.8 - RR(p)), .12); } return b; };
    part("front", PL, {-37, 105.2, -37}, {37, 116, 37}, .7, fr, .12); filterth("lensbaf2", 110.4, 114.8, 33.2, 34.2);
    lathe("baf1", "lensbaf2", {{105, 25.4}, {105, 33.4}, {110, 33.4}, {110, 32.2}, {109.4, 31.4}, {109.4, 30.6}, {108.7, 30}, {108.7, 29.2}, {108, 28.6}, {108, 27.8}, {107.3, 27.2}, {107.3, 25.4}}, {0, 0, .3, .12, .1, .12, .1, .12, .1, .12, .1, .3});
    cavity(106.4, 27, 30, 26.6, 13, 9); part("iris", "lensiris", {-15, 78, -15}, {15, 81, 15}, .35, [](v3 p) { return iris(p, 79.6, 28, 11); }, .1);
    glass({{106.4, 51.6, 5.4, 2.2, 3.2, "lensgl1"}, {97.2, 41, 3.8, -2.2, 1.6, "lensgl2"}, {90.6, 34, 1.4, 3.6, 1.6, "lensgl3"}, {84, 27.6, 2.2, -1.2, 1.4, "lensgl4"}});
}
// ================================================================ Lumix 35-100/4-5.6 (выдвинут)
static void lumix() {
    lathe("mount", MT, {{3, 20}, {3, 25.7}, {4.7, 25.7}, {4.7, 20}}, {0, .25, .1, 0}); auto cyl_ = [](D R) { return [R](v3 p) { return RR(p) - R; }; };
    lathe("name", "lumblk", {{4.7, 20}, {4.7, 25.9}, {5.1, 26.25}, {14.6, 26.35}, {15, 26}, {15, 20}}, {0, .2, .3, .3, .2, 0}); wrap("t.name", "l-name.png?r=.4&m=.3", 9.4, 78, 62, 6, 26.3, cyl_(26.3), 90, 2, .03); dot_("d1", 9.4, 0, 26.3, 2, "dotw"); wrap("t.idx", "l-idx.png?r=.4&m=.3", 13.3, 0, 1, 2.4, 26.33, cyl_(26.33), 2, 1, .03);
    lathe("zband", "lumblk", {{15.25, 20}, {15.25, 26.6}, {15.6, 27.05}, {19.5, 27.4}, {19.5, 20}}, {0, .2, .3, .1, 0}); lathe("zband2", "lumblk", {{35.1, 20}, {35.1, 27.2}, {35.5, 27.2}, {36.2, 26.1}, {38.9, 26.1}, {38.9, 20}}, {0, .1, .2, .5, .1, 0});
    auto vee = [](int n, D R, D dp) { D P = 2 * PI * R / n; Pat p; p.n = n; p.k = {{0, dp, 0}, {P * .08, dp * .93, 0}, {P * .38, .03, 0}, {P * .44, 0, 0}, {P * .56, 0, 0}, {P * .62, .03, 0}, {P * .92, dp * .93, 0}}; return p; };
    gring("zoom", "lumrib", 27.75, vee(184, 27.75, .42), rows(19.5, 35.2, 27.75, 24, {.25, .2}, {.08, .08}), dflt, 20); wrap("t.zoom", "l-zoom.png?r=.45&m=.2", 17.4, 31.6, 40, 2.8, 27.22, [](v3 p) { return RR(p) - 27.05 - (p.y - 15.6) * .0897; }, 60, 2, .03);
    gring("focus", "lumrib", 27.75, vee(180, 27.75, .46), rows(39, 44.2, 27.75, 24, {.25, .2}, {2.1, .62}, 9), dflt, 20);
    lathe("fband", GLS, {{44, 20}, {44, 27.1}, {44.3, 27.2}, {46.6, 26.6}, {47.7, 25}, {47.9, 23.6}, {47.9, 20}}, {0, .1, .3, 1.1, .5, .2, 0});
    // выдвижная труба и передний блок
    lathe("tube", "lumblk", {{47.4, 18}, {47.4, 21.7}, {48.6, 21.7}, {48.6, 21.4}, {49.2, 21.4}, {49.2, 21.7}, {50.2, 21.7}, {50.2, 21.4}, {50.8, 21.4}, {50.8, 21.7}, {63.6, 21.7}, {63.6, 18}}, {0, .1});
    lathe("front", "lumblk", {{61.6, 18}, {61.6, 23.6}, {62.4, 24.4}, {64.2, 24.6}, {64.5, 24.1}, {65.3, 24.1}, {65.7, 24.7}, {69.2, 25}, {70, 24.4}, {70, 23.7}, {69.7, 23.4}, {66, 23.4}, {66, 18}}, {0, .5, .8, .2, .1, .1, .3, .8, .3, .2, .1, .1, 0}); filterth("lensbaf2", 66.6, 69.4, 22.8, 23.6); dot_("d2", 67.6, 0, 24.86, 1.2, "dotw");
    lathe("namer", "lensbaf2", {{62, 15.8}, {62, 23.2}, {66.2, 23.2}, {66.2, 17.4}, {65.7, 16.8}, {65.7, 15.8}}, {0, 0, .1, .4, .2, .3}); decal("t.ring", "l-ring.png?r=.5", {0, 66.2, 0}, {-1, 0, 0}, {0, 1, 0}, 44, 44, [](v3 p) { return p.y - 66.2; }, 1, 1, .02, 1);
    cavity(65.4, 22, 20, 16.6, 8.4, 8); part("iris", "lensiris", {-10, 44, -10}, {10, 47, 10}, .3, [](v3 p) { return iris(p, 45.4, 18, 7.5); }, .09); glass({{65.0, 31.6, 3.4, 1.0, 2.2, "lensgl1"}, {57.6, 25.6, 2.4, -1.6, 1.2, "lensgl2"}, {52.4, 21, 1.0, 2.4, 1.2, "lensgl4"}});
}
// ================================================================ Olympus 14-45 + переходник 4/3 → Micro 4/3
static void olympus() {
    auto cyl_ = [](D R) { return [R](v3 p) { return RR(p) - R; }; }; lathe("ad.body", AN, {{5, 22}, {5, 31}, {6.4, 32.3}, {11.1, 32.5}, {11.1, 22}}, {0, .3, .5, .1, 0}); lathe("ad.body2", AN, {{17.5, 22}, {17.5, 32.5}, {20.2, 32.3}, {20.8, 31.8}, {20.8, 22}}, {0, .1, .5, .3, 0}); ribs("ad.ring", AN, 11.05, 17.55, 65, 80, 1.35, .6, .1, .18, {.4, .4}, {.4, .4});
    lathe("ad.m1", MT, {{3, 22}, {3, 30.5}, {5.2, 30.5}, {5.2, 22}}, {0, .25, .1, 0}); lathe("ad.m2", MT, {{20.7, 24}, {20.7, 31.3}, {22.4, 31.3}, {22.4, 24}}, {0, .25, .25, 0}); wrap("t.ad", "o-ad.png?r=.5", 8.6, 0, 30, 3.4, 32.42, cyl_(32.42), 50, 2, .03); dot_("ad.dot", 19.2, -24, 32.35, 1.8, "dotred");
    lathe("rear", PL, {{22.45, 24}, {22.45, 31}, {23.4, 31.8}, {26.6, 33.5}, {33.2, 34.2}, {33.7, 33.9}, {33.7, 24}}, {0, .4, 1, 3, .4, .2, 0}); wrap("t.rear", "o-rear.png?r=.5", 30.2, -9, 27, 3, 34, [](v3 p) { return RR(p) - 33.5 - (p.y - 26.6) * .106; }, 40, 3, .03); dot_("d1", 30.2, 16, 33.88, 2.2, "dotred", .106);
    // резина зума: 36 гладких полос и карманы ступенями между ними
    { const int nr = 5; const D y0 = 34, y1 = 54.9, h = (y1 - y0 - 1.4) / nr, R = 35.8; std::vector<D> mid; for (int k = 0; k < nr; k++) for (D q : {.0, .03, .5, .95}) mid.push_back(y0 + .7 + h * (k + q)); mid.push_back(y1 - .70); mid.push_back(y1 - .67); D P = 2 * PI * R / 36, w = 4.1; Pat pt; pt.n = 36; pt.k = {{0, 0, 0}, {w * .02, .0, 0}, {w * .02 + .12, 1, 1}, {w * .5, 1, 1}, {w - .12, 1, 1}, {w, 0, 0}, {(P + w) / 2, 0, 0}};
      auto Y = rows(y0, y1, R, 31, {.5, .45}, {.5, .45}, 2, mid); gring("zoom", RB, R, pt, Y, [&](const Nd& q, int j) { if (!q.tag) return 0.; D v = (Y[j].x - y0 - .7) / h; if (v < -1e-6 || v > nr + 1e-6) return 0.; v -= floor(v + 1e-6); return v < .015 ? .06 : .08 + .64 * clamp((v - .03) / .92, 0, 1); }); }
    lathe("zband", PL, {{54.9, 26}, {54.9, 35.3}, {55.4, 35.4}, {61.4, 35.2}, {61.8, 34.9}, {61.8, 26}}, {0, .2, .3, .3, .2, 0}); wrap("t.zoom", "o-zoom.png?r=.5", 58.4, 2, 42, 3.4, 35.32, cyl_(35.32), 70, 2, .05);
    auto mid = [](v3 p) { static const Rev rv{Poly({{62.05, 24}, {62.05, 34.7}, {62.5, 35.05}, {74.8, 35.05}, {75.2, 34.8}, {75.2, 24}}, {.1, .2, .3, .3, .2, .1})}; D b = rv(p); D s = AA(p) * 35; return Sr(b, max(rbox2({s, p.y - 68.9}, 20.4, 5.5, 1.2), 34.55 - RR(p)), .1); }; part("mid", PL, {-37, 61.6, -37}, {37, 75.8, 37}, .7, mid, .13);
    auto pl = [](v3 p) { D s = AA(p) * 35; return Ir(rbox2({s, p.y - 68.9}, 20.1, 5.2, 1.0), max(RR(p) - 35.0, 34.3 - RR(p)), .12); }; part("plate", "lensplate", {-22, 62, 26}, {22, 76, 36.5}, .5, pl, .1); wrap("t.plate", "o-plate.png?r=.42", 68.9, 0, 40.2, 10.4, 35, cyl_(35), 60, 2, .02); wrap("t.idx", "o-idx.png?r=.5", 62.8, 0, 1.4, 1.6, 35.05, cyl_(35.05), 2, 1, .02);
    ribs("focus", RB, 75.4, 87.4, 71, 104, 1.2, .75, .14, .22, {.5, .45}, {.5, .45}, 2); lathe("shoulder", GLS, {{87.1, 24}, {87.1, 35}, {88.4, 35.2}, {91.6, 34}, {93.6, 30.6}, {93.8, 24}}, {0, .3, 1.4, 3, 1, 0});
    lathe("front", PL, {{93, 24}, {93, 29.6}, {94, 30.2}, {96.4, 30.3}, {96.7, 29.8}, {97.5, 29.8}, {97.8, 30.4}, {100.6, 30.5}, {101.4, 29.9}, {101.4, 29.5}, {101, 29.2}, {96.6, 29.2}, {96.6, 24}}, {0, .4, .6, .2, .1, .1, .3, .7, .3, .2, .1, .1, 0}); filterth("lensbaf2", 97.3, 100.8, 28.7, 29.4); dot_("d2", 99.2, 0, 30.4, 1.4, "dotw");
    lathe("namer", "lensbaf2", {{88, 17}, {88, 28.9}, {97, 28.9}, {97, 24.4}, {96.4, 23.9}, {96.4, 23.1}, {95.5, 22.7}, {95.5, 21.9}, {94.6, 21.5}, {94.6, 20.7}, {93.7, 20.3}, {93.7, 17}}, {0, 0, .1, .4, .12, .12, .12, .12, .12, .12, .12, .3}); decal("t.ring", "o-ring.png?r=.5", {0, 97, 0}, {-1, 0, 0}, {0, 1, 0}, 57, 57, [](v3 p) { return p.y - 97; }, 1, 1, .02, 1);
    cavity(93.7, 26, 25, 20.4, 9.5, 8); part("iris", "lensiris", {-12, 67, -12}, {12, 71, 12}, .3, [](v3 p) { return iris(p, 69, 21, 9); }, .09); glass({{92.6, 40.2, 5.6, 3.4, 1.8, "lensgl4"}, {84.8, 32, 1.6, 4.4, 1.4, "lensgl1"}, {77, 25.4, 2.6, -1.4, 1.4, "lensgl2"}});
}
int main(int argc, char** argv) { std::string w = argc > 1 ? argv[1] : "nikon"; if (w == "nikon") nikon(); else if (w == "lumix") lumix(); else olympus(); save(argc > 2 ? argv[2] : (w + ".fzm").c_str()); return 0; }
