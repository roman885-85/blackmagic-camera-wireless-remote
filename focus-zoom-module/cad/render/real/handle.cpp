// Верхняя ручка Tilta TA-QRTH на клетке — модель для картинок; размеры сняты с выправленных фотографий (боковой и передней), точность ≈0,5 мм.
// Внутри — оси клетки (X к рукоятке, Y вперёд, Z вверх), середина ручки X = 3; на выходе — оси FZ-1 (tilta.h).
// Сборка: clang++ -O3 -march=haswell -ffast-math -std=c++17 handle.cpp -o handle && ./handle ../mesh/handle.fzm
#include "tilta.h"
static const D XC = 3, TOP = 135.6, WU = 11.1, WL = 9.65, FL = 131.85, SL = 134.0;       // середина; верх; полуширина бруса и ножки; дно башмака; низ губ
static const Poly PU({{-114, TOP}, {24.4, TOP}, {34.9, 116.4}, {34.9, 115.4}, {15.4, 115.4}, {14.5, 106.8}, {13.3, 106.8}, {10.8, 110.8}, {4, 112}, {-60, 106}, {-114, 106}}, {1.2, 1.2, 3, .1, 1.2, .3, .3, 3, .1, .1, 1.2});
static const Poly PL({{38, 112.8}, {38, 88.4}, {8.4, 64.4}, {5.2, 61.3}, {-30.3, 61.3}, {-30.3, 71.4}, {-6.6, 71.4}, {10.6, 85.6}, {13.6, 89.6}, {13.6, 104}, {11.2, 110}, {4, 115}, {4, 121}, {30, 121}, {33.4, 118}}, {3.5, 2, .5, .1, 1, 1, 3, 4, 5, 9, 6, .1, .1, .1, .1});
static const Poly WIN({{-110.6, 131.0}, {-91.4, 131.0}, {-89.3, 127.4}, {-91.2, 124}, {-104.4, 116.8}, {-110.6, 116.8}}, 1.8);      // окно у заднего конца
static const Poly BEAN({{15.4, 111.6}, {33, 111.6}, {33, 106.6}, {28.8, 107.2}, {25.4, 108.2}, {22, 107.2}, {17.6, 106.2}, {15.4, 108}}, {1.5, 1.5, 2, 4, 5, 4, 2, 2});
static const D KY = 26.9;                                                       // ось барашка: Y = −26,9
static const v3 DN{0, .629, -.777}, DT{0, .777, .629};                          // нормаль нижней косой грани (вперёд-вниз) и направление вдоль неё
static std::vector<Hole> H;
static D zc(D y) { D w = mix(111.3, 115.05 + 1.25 * cos(2 * PI * (y + .1) / 25.3), smooth(-101, -87, y)); return y > 1 ? w - .11 * sq(y - 1) * mix(1, .4, clamp((y - 10) / 6, 0, 1)) : w; }          // волна под пальцы
static D ze(D y) { return y < -94 ? mix(119, 111.3, clamp((-94 - y) / 15, 0, 1)) : y > 0 ? mix(119, 110, clamp(y / 14, 0, 1)) : 119; }   // нижняя кромка боковой грани
static D body(v3 p) {
    p.x -= XC; D ax = fabs(p.x); v2 yz{p.y, p.z}; if (p.z < 60 || p.z > 137 || p.y < -116 || p.y > 40 || ax > 13) return max(max(60 - p.z, p.z - 137), max(max(-116 - p.y, p.y - 40), ax - 13)) + .3;
    D u = 1e9, l = 1e9;
    if (p.z > 102.5) {
        u = ext(PU(yz), ax - WU, .45); if (p.y < 16) u = Ir(u, (zc(p.y) - p.z) * .94, 1.4); u = Ir(u, (ax - WU + ze(p.y) - p.z) * .66, 1.2);
        D ch = max((144.6 - ax - p.z) * .70710678, (fabs(p.y + 44.5) - 41.5 - (p.z - 133.4) * .8) * .8); u = Sr(u, ch, .25);
        for (int e = 0; e < 2; e++) { D y0 = e ? max(p.y + 90.2, -118 - p.y) : max(-1.4 - p.y, p.y - 42); u = Sr(u, max(max(ax - 9.4, y0), max(FL - p.z, p.z - SL)), .12); u = Sr(u, max(max(ax - 6.6, y0 + 2.2), max(SL - .5 - p.z, p.z - 140)), .2); }
        D w = WIN(yz); if (p.y < -84) { D in = max(w, ax - 13); u = Sr(u, in, .45); D r = hypot(p.x, p.z - 122.95); u = Sr(u, max(r - 8.4, max(p.y + 106, -118 - p.y)), .4); u = Sr(u, max(r - 7.1, max(-94 - p.y, p.y + 86)), .3); }
    }
    if (p.z < 123) {
        l = ext(PL(yz), ax - WL, .5); D bt = max(ax, 0.) - WL + (63.4 - p.z); l = Ir(l, bt * .70710678, .3);                                                    // фаска по низу стопы
        D s = dot(v3{0, p.y - 3, p.z - 78.6}, DT), n = dot(v3{0, p.y - 3, p.z - 78.6}, DN); l = Sr(l, max(rbox2({p.x, s + .6}, 6.3, 10.2, 3), n - 7.6 + .06 * sq(p.x)), .8);   // углубление на задней косой грани
        l = Sr(l, slot2({p.x, s}, {0, -5.5}, {0, -1.5}, 2.6), .5);
        l = Sr(l, max(hypot(p.x, dot(v3{0, p.y - 27.2, p.z - 79.7}, DT)) - 6.4, fabs(dot(v3{0, p.y - 27.2, p.z - 79.7}, DN)) - 1.3), .25);
        D rh = hypot(p.y - 25.5, p.z - 98.2); l = Sr(l, rh - 7.8, .55); l = Sr(l, BEAN(yz), .5);
        l = Sr(l, max(cyl(v3{p.x, p.y + KY, p.z}, 3.4, 58, 74, .1), -5.), .3);
    }
    D d = Ur(u, l, .35);
    { D s = (p.y - 24.4) * .4798 - (p.z - TOP) * .8774, n = (p.y - 24.4) * .8774 + (p.z - TOP) * .4798; if (fabs(n) < 4) d = Sr(d, max(cbox2({p.x, s - 11.9}, 9.25, 8.75, 2.6), -.7 - n), .15); }   // гнездо под пластину
    return max(d, -cut({p.x + XC, p.y, p.z}, H));
}
static D plate(v3 p) { p.x -= XC; D s = (p.y - 24.4) * .4798 - (p.z - TOP) * .8774, n = (p.y - 24.4) * .8774 + (p.z - TOP) * .4798; D d = ext(cbox2({p.x, s - 11.9}, 9.1, 8.6, 2.5), max(n - .35, -.8 - n), .25); for (int i : {-1, 1}) for (int j : {-1, 1}) { D r = hypot(p.x - i * 6.6, s - 11.9 - j * 6.0); d = Sr(d, max(r - .55, .05 - n), .1); } return d; }
static D knob(v3 p) {                                                            // барашек: втулка с двумя крыльями, снизу круглый буртик
    v3 q = rz(v3{p.x - XC, p.y + KY, p.z}, 14); D r = hypot(q.x, q.y), ax = fabs(q.x);
    D w = max(fabs(q.y) - (2.9 + .16 * max(ax - 6, 0.)), len(v2{max(ax - 9.4, 0.), 0}) * 1. - 2.4); D o = smin(r - 7.7, w, 4.6);
    D d = ext2(o, q.z, 74.2, 85.3, .2, 1.1); d = Ur(d, ext2(r - 12.3, q.z, 72.2, 74.7, .35, .45), .55); d = Sr(d, max(r - 4.7, 79.6 - q.z), .6); d = Sr(d, max(hexsock({q.x, q.y}, 5), 76 - q.z), .15);
    d = Sr(d, max(hypot(q.y, q.z - 79.6) - 1.45, 7.5 - q.x), .25); for (D a : {52., 232.}) { v3 h = rz(q, a); d = Sr(d, max(hypot(h.x - 10.1, h.y) - 1.05, 70 - q.z), .2); } return d;
}
int main(int argc, char** argv) {
    const char* K = "2a2b2e"; const char* TN = "tilta"; const char* BK = "handblack";
    for (int s : {-1, 1}) { v3 n{D(s), 0, 0}; D x = XC + s * WU; H.push_back(M({x, 8.2, 125.6}, n, 3.2, 5)); H.push_back(T8({x, .3, 125.6}, n, 12)); H.push_back(M({x, -7.7, 125.6}, n, 3.2, 5)); int k = 0; for (D y : {-15.5, -28., -41., -54., -67., -80.}) H.push_back(k++ & 1 ? Q({x, y, 125.6}, n, 12) : T8({x, y, 125.6}, n, 12)); }
    { int k = 0; for (D y : {-15.5, -28., -41., -54., -67., -80.}) H.push_back(k++ & 1 ? Q({XC, y, TOP}, ZP, 12) : T8({XC, y, TOP}, ZP, 12)); }
    H.push_back(M({XC, 38, 109.9}, YP, 3.4, 8)); H.push_back(Q({XC, 38, 101.9}, YP, 14)); H.push_back(M({XC, 38, 94.4}, YP, 3.4, 8)); H.push_back({frame({XC, 21.4, FL}, ZP), 3.6, 0, 4, .1}); H.push_back({frame({XC + WU, 18.8, 128}, XP), 3.4, 0, 6, .3});
    cp("body", K, {-10, -116, 60}, {16, 40, 137}, .9, body, .2); cp("plate", TN, {-8, 22, 112}, {14, 38, 137}, .5, plate, .12); cp("knob", TN, {-11, -41, 71}, {17, -13, 87}, .6, knob, .15);
    cp("pin", "nickel", {0, 18, 129}, {6, 25, 137}, .25, [&](v3 p) { v3 q{p.x - XC, p.y - 21.4, p.z}; return cyl(q, 1.55, 129.4, 134.7, .5); }, .08);
    cp("sidescr", TN, {9.4, 15, 124}, {20, 23, 132}, .25, [&](v3 p) { v3 q{p.y - 18.8, p.z - 128, p.x - XC - WU}; D a = atan2(q.y, q.x), r = hypot(q.x, q.y); D k = (tri(a * 14 / (2 * PI) + q.z * .55) + tri(a * 14 / (2 * PI) - q.z * .55)) * .09; D d = min(ext2(r - 2.25 + k, q.z, 1.5, 3.9, .2, .3), cyl(q, 1.3, -4, 2, .1)); return Sr(d, max(fabs(q.x) - .35, 3.3 - q.z), .05); }, .07);
    // рычаг зажима: вороток на оси, перпендикулярной косой грани
    Fr f = frame({XC, 27.2, 79.7}, DN, {1, 0, 0}); D A = 180;
    cp("collar", BK, {-6, 17, 66}, {12, 44, 90}, .4, [&](v3 p) { v3 q = f(p); D r = hypot(q.x, q.y); D d = Ir(max(r - 5.9, max(-1.6 - q.z, q.z - 3.3)), (r - 5.9 + (q.z - .7) * 1.1) * .67, .3); return Ur(d, cyl(q, 3.5, -1, 5, .1), .4); }, .1);
    auto lev = [&](v3 p) { v3 q = f(p); v2 a = rot({q.x, q.y}, A - 90); D r = hypot(q.x, q.y); D c = ext2(r - 4.15, q.z, 3.1, 15.4, .5, .5); c = Sr(c, max(r - 3.35, 14.2 - q.z), .15); c = min(c, ext2(r - 3.1, q.z, 11, 14.9, .1, .3)); D t = clamp(a.x / 19, 0, 1), w = mix(3.9, 2.2, smooth(0, .6, t)) + .45 * smooth(.6, .95, t); D ar = ext(max(fabs(a.y) - w, max(-a.x, hypot(max(a.x - 16.6, 0.), a.y) - w)), fabs(q.z - 9.2 + 1.4 * t) - mix(3.8, 2.2, smooth(0, .8, t)), .9); D d = smin(c, ar, 1.6); return Sr(d, max(hexsock({q.x, q.y}, 2.5), 13 - q.z), .12); };
    cp("lever", BK, {-10, 14, 54}, {16, 50, 92}, .45, lev, .12);
    cp("lock", BK, {-6, 4, 60}, {12, 28, 76}, .45, [&](v3 p) { v3 q{p.x - XC, p.y - 14, p.z}; D d = ext2(rbox2({q.x, q.y}, 7.4, 8.2, 3.2), q.z, 61.35, 73.2, .4, .8); D n = dot(v3{0, p.y - 8.4, p.z - 64.4}, DN); d = max(d, .25 - n); return Sr(d, max(fabs(q.x) - 3.4, max(-q.y - 1, 60 - q.z)), .4); }, .12);
    cdec("logo", "h-logo.png?r=.5&m=.5", v3{XC, 24.4, TOP} + v3{0, .4798, -.8774} * 11.9 + v3{0, .8774, .4798} * .35, {-1, 0, 0}, {0, .8774, .4798}, 14, 14, plate, 4, 4);
    cdec("text", "h-text.png?r=.5", {XC - WU, 18.7, 124.2}, {0, -1, 0}, {-1, 0, 0}, 16, 8, body, 4, 4);
    save(argc > 1 ? argv[1] : "handle.fzm"); return 0;
}
