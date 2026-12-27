// Камера Blackmagic Pocket Cinema Camera 4K — модель для картинок, снята по фотографиям и габаритам корпуса (177,8 × 96 × 85,5 мм).
// Оси: X — к рукоятке (вправо от оператора), Y — вперёд, Z — вверх; 0 — ось объектива, y = 0 — привалочная плоскость байонета.
// Сборка: clang++ -O3 -march=haswell -ffast-math -std=c++17 camera.cpp -o camera && ./camera ../mesh/camera.fzm      (COARSE=2 — черновик, ONLY=имя — одна часть)
#include "sdf.h"
template <class F> v3 grd(v3 p, const F& f, D e = .15) { return norm({f(v3{p.x + e, p.y, p.z}) - f(v3{p.x - e, p.y, p.z}), f(v3{p.x, p.y + e, p.z}) - f(v3{p.x, p.y - e, p.z}), f(v3{p.x, p.y, p.z + e}) - f(v3{p.x, p.y, p.z - e})}); }
template <class F> v3 hit(v3 o, v3 n, const F& f) { n = norm(n); D t = 0; for (int i = 0; i < 600; i++) { D d = f(o - n * t); if (d < 1e-4) break; t += d * .6; } return o - n * t; }

// ---------------------------------------------------------------- корпус без деталей
static const Poly SIL({{-68.2, -47.3}, {20, -46.9}, {110.3, -47.7}, {110.4, 38.6}, {92, 42.3}, {67.7, 45.2}, {40, 46.4}, {0, 47}, {-42, 45.6}, {-67.8, 40.4}}, {9, 100, 6, 8, 25, 40, 60, 80, 40, 9});
static const Poly PLAN({{-68.2, -26}, {61.5, -26}, {65.0, -11}, {67.2, 2.5}, {71.5, 9.2}, {79, 11.6}, {90, 10.9}, {98.5, 6.8}, {102.6, -1.5}, {106, -18}, {108.7, -42}, {108.9, -54}, {104.5, -61.5}, {97, -64.5}, {84, -65.8}, {-68.2, -65.8}}, {7, 7, 20, 8, 6, 8, 10, 8, 10, 30, 30, 8, 8, 6, 4, 6});
static D backY(D z) { return -65.8 + .1376 * z; }
static v2 plan(v3 p) {                                                         // талия рукоятки спереди и наклон задней стенки
    D t = 19 - p.z, fy = t > 0 ? -.105 * t - 1.4 * sin(PI * clamp(t / 45, 0, 1)) : 0, ox = t > 0 ? .6 * sin(PI * clamp(t / 30, 0, 1)) - .028 * t : 0;
    return {p.x - ox * smooth(75, 106, p.x), p.y - fy * smooth(-45, 5, p.y) * smooth(58, 72, p.x) - .1376 * p.z * (1 - smooth(-56, -20, p.y))};
}
static D shell(v3 p) {
    D s = SIL({p.x, p.z}); if (s > 14) return s * .96; D g = PLAN(plan(p)); D d = Ir(g, s, 5);
    if (p.x > 52) d = Ir(d, (p.z - (40.6 - .303 * (p.y + 22) + 8 * (1 - smooth(54, 72, p.x)))) * .955, 4.5);
    return d * .96;
}
// горб с байонетом
static const Poly O1({{18.5, 41.3}, {40.6, 13}, {40.6, -16}, {17.8, -40.6}, {-18.5, -40.6}, {-40.9, -16}, {-40.9, 13}, {-16.3, 41.3}}, 8.5);
static const Poly O2({{21.5, 48.3}, {46, 16}, {46, -19}, {21, -46.5}, {-21, -46.5}, {-46, -19}, {-46, 16}, {-21.5, 48.3}}, 7.5);
static D noseO(v3 p) { D far = max(fabs(p.x) - 46, fabs(p.z) - 48.3); if (far > 9) return far * .9; D t = clamp((-3.1 - p.y) / 24, 0, 1), d = t <= 0 ? O1.ex({p.x, p.z}) : t >= 1 ? O2.ex({p.x, p.z}) : mix(O1.ex({p.x, p.z}), O2.ex({p.x, p.z}), t); d = Ic(d * .965, p.y + 3.1, 2.3); D r = hypot(p.x, p.z); { D w = r - 37.6, q = (w < 0 ? .16 : .20) * w; d = max(d, (p.y + 2.8 + sqrt(q * q + .09)) * .98); } return Ic(d, -50.6 - p.y, .8); }
static Fr VT[2] = {frame({29.2, -16.4, 35.6}, {.794, 0, .609}, {0, 1, 0}), frame({-29.2, -16.4, 35.6}, {-.794, 0, .609}, {0, 1, 0})};
static D nose(v3 p) {
    D d = noseO(p); if (d > 5) return d;
    for (int i = 0; i < 2; i++) { v3 q = VT[i](p); D sg = i ? -1 : 1, v = q.y * sg; if (fabs(q.x) > 14 || fabs(v) > 13) continue; D a = rbox2({q.x - .20 * v, v}, 8.3, 8.4, 1), rec = max(a, max(q.z - 6, -7.5 - q.z)); d = Sc(d, rec, .5);
        D u = q.x - .20 * v + .32 * q.z, k = clamp(floor(u / 4.3 + 2), 0, 3); D fin = fabs(u - (k - 1.5) * 4.3) - .72; d = min(d, Ir(max(fin * .94, a - .4), max(q.z + .9, -7.8 - q.z), .5)); }
    // стык верхней части горба с носом
    for (int s = -1; s <= 1; s += 2) { v2 a{s * 35.5, 31}, b{s * 21.8, 22}, e = b - a, q{p.x - a.x, p.z - a.y}; D l = len(e), h = fabs(e.x * q.y - e.y * q.x) / l, t = dot(e, q) / l; if (t > -10 && t < l + 2 && p.y > -11) d = S(d, max(max(h - .14, max(t - l, -8 - t)), max(-(d + .5), -9 - p.y))); }
    return d;
}
// решётки забора воздуха: ниши в передней стенке
static const Poly GA({{62.4, 12.6}, {59.8, 16.9}, {38, 19.9}, {38, -10.2}, {59.4, -6.4}, {62.8, -2}}, 1.6), GB({{-62, 13.4}, {-59.5, 16.8}, {-38, 19.6}, {-38, -9.6}, {-59.2, -5.8}, {-62.2, -2}}, 1.6);
static D grille(v3 p) { return p.x > 0 ? GA({p.x, p.z}) : GB({p.x, p.z}); }
static const Poly TAL({{-40.6, 41.0}, {-57.3, 40.7}, {-59.3, 35.6}, {-44, 35.6}}, 1.2), PLG({{-46, -37.2}, {-59.1, -37.2}, {-58.6, -41}, {-54.6, -43.3}, {-41, -43.3}, {-41.6, -41}}, 1.0);
// двери разъёмов на боку (y, z) и карман под палец за ними
static const Poly DOOR({{-38.1, 38.7}, {-43.6, 39.3}, {-55.9, 38.7}, {-59.0, 35.3}, {-59.0, 29.8}, {-54.6, 25.2}, {-54.9, 22.5}, {-59.3, -9.7}, {-60.5, -20.1}, {-66.6, -24.4}, {-67.6, -26.3}, {-67.2, -35.6}, {-63, -41.6}, {-45.1, -41.8}, {-36.2, -36.4}, {-33.4, -25.5}, {-33.0, -9.3}, {-33.8, 22.5}, {-34.9, 32.5}}, {4, 6, 4, 3, 3, 3, 6, 6, 5, 4, 2, 6, 7, 9, 8, 9, 40, 40, 9});
static const Poly PKT({{-55.4, 24.6}, {-59.6, 29.0}, {-61.4, 27}, {-66.0, -17}, {-65.0, -22.6}, {-61.0, -20.4}, {-59.9, -9.7}}, 1.4);
// тыл
static const Fr BK = frame({6.4, -65.8, 0}, {0, -.9907, .1363}, {1, 0, 0});
static const Poly BZ({{-64.6, 30.5}, {-57.5, 38.3}, {57.6, 38.3}, {64.6, 30.5}, {64.6, -31.5}, {57.6, -39.1}, {-57.5, -39.1}, {-64.6, -31.5}}, 4);
static const Poly PADC({{76.9, 35}, {78.4, 37.3}, {88.7, 37.3}, {90.6, 35}, {91, 30.5}, {97.3, 19.6}, {99.6, 19}, {99.6, -39.6}, {79.5, -39.6}, {78.2, -38.1}, {78.4, -35.8}, {88.7, -31.2}, {90.2, -28.4}, {90.2, 2.5}, {88.7, 4.8}, {79, 8.8}, {76.9, 10.5}}, 1.2);
struct Key { D x, z; const char* t; }; static const Key KEYS[6] = {{85.3, 21.4, "iris"}, {85.3, 13.9, "focus"}, {80.7, -1.6, "hfr"}, {80.7, -9.2, "zoom"}, {80.7, -16.8, "menu"}, {80.7, -24.6, "play"}};
static D keyBox(v3 q, const Key& k, D g) { return rbox2({q.x - (k.x - 6.4), q.y - k.z * 1.0095}, 4.75 + g, 2.6 + g, 1.1 + g); }
// резина рукоятки: развёртка вокруг оси (88, −22)
static D arc(v3 p) { return atan2(p.y + 22, p.x - 88) * 27; }
static D padA(v3 p) { return rbox2({arc(p) - 20.4, p.z + 10.95}, 39.4, 30.35, 3.5); }                 // передняя и боковая накладка
static D padB(v3 p) { D s = arc(p); if (s > 60) s -= 2 * PI * 27; return max(rbox2({s + 34, p.z + 10.4}, 12.6, 29.6, 2), 100.1 - p.x); }                            // дверца карт
static D rib(D a) { D t = tri(a); return smooth(.08, .80, t); }
// круглые кнопки: верх рукоятки, REC спереди
struct Btn { v3 o; D r, h; const char* t; }; static Fr BF[7]; static Btn BT[7] = {{{94.6, -18.9, 60}, 3.1, 1.0, "wb"}, {{85.4, -13.9, 60}, 3.1, 1.0, "s"}, {{75.8, -10.8, 60}, 3.1, 1.0, "iso"}, {{94.3, -3.1, 60}, 3.0, .9, "still"}, {{78.6, 2.2, 60}, 4.7, 1.8, "rec"}, {{49.9, 30, 33.5}, 3.2, .9, "recf"}, {{0, 0, 0}, 0, 0, ""}};
static Fr FP, SW, DL, LG[2], TP, WH; static bool rdy = false;
static void place() {
    for (int i = 0; i < 5; i++) { v3 h = hit(BT[i].o, {0, 0, 1}, shell); BF[i] = frame(h, grd(h, shell, .8), {1, 0, 0}); }
    { v3 h = hit(BT[5].o, {0, 1, 0}, shell); BF[5] = frame(h, {0, 1, 0}, {-1, 0, 0}); }
    v3 h = hit({73, -39.6, 70}, {.118, 0, .993}, shell); FP = frame(h, grd(h, shell, 3), {1, 0, 0}); h = hit({40.2, -39.6, 70}, {.06, 0, 1}, shell); SW = frame(h, grd(h, shell, 3), {1, 0, 0});
    h = hit({87, 40, 25.4}, {0, 1, 0}, shell); DL = frame(h, {0, 1, 0}, {-1, 0, 0}); WH = frame({87, h.y - 7.5, 25.4}, {0, 0, 1}, {1, 0, 0});
    h = hit({101.4, -45.4, 70}, {.3, 0, .95}, shell); LG[0] = frame(h, grd(h, shell, 2), {1, 0, 0}); h = hit({-51.6, -45.4, 70}, {0, 0, 1}, shell); LG[1] = frame(h, grd(h, shell, 2), {1, 0, 0});
    TP = frame({-1.7, -40.2, 48.3}, {0, 0, 1}, {1, 0, 0}); rdy = true;
}
static const Poly HEX({{12.3, 0}, {9.9, 7.0}, {-9.9, 7.0}, {-12.3, 0}, {-9.9, -7.0}, {9.9, -7.0}}, 1.6);
static D dish(v3 p) { v2 a{103.5, -12.5}, b{70, -3.2}, e = b - a; return ((p.x - a.x) * e.y - (p.y - a.y) * e.x) / len(e); }      // > 0 — перед линией «спуска»

static D body(v3 p) {
    D s = shell(p), n = nose(p), d = min(s, n); if (d > 4 || d < -13) return d;
    if (s < 8 && s > -13) {
        if (p.y > -34 && fabs(p.x) > 36 && fabs(p.x) < 70 && p.z < 24 && p.z > -14) s = Sc(s, ext(grille(p), fabs(p.y + 26) - 4.8, .6), 1.1);
        if (p.y > -30 && p.x < -36) { s = S(s, max(TAL({p.x, p.z}) - .1, -26.55 - p.y)); s = S(s, max(fabs(PLG({p.x, p.z})) - .13, -26.7 - p.y)); }
        if (p.x < -58 && p.y < -28) { D q = DOOR({p.y, p.z}); s = S(s, max(fabs(q) - .22, -(s + 1.3))); if (q < 0) s = S(s, max(min(fabs(p.z - 13.2), fabs(p.z + 9.8)) - .16, -(s + .9))); s = Sr(s, max(max(PKT({p.y, p.z}), -(s + 3.6)), p.x + 61), .6); }
        if (p.y < -52) { v3 q = BK(p); if (q.z > -8) { D z = BZ({q.x, q.y}); s = Sc(s, max(z - .45, max(q.z - 9, -3.4 - q.z)), .4); for (auto& k : KEYS) { D kb = keyBox(q, k, .28); if (kb < 3) s = Sc(s, max(kb, max(q.z - 5, -1.6 - q.z)), .35); } if (p.x > 74) { D c = PADC({p.x, p.z}); s = S(s, max(c - .12, -(s + .7))); } } }
        if (p.x > 60) { D a = padA(p), b = padB(p); if (p.x > 99 || p.y > -40) s = S(s, max(a - .14, -(s + .8))); s = S(s, max(b - .14, -(s + .8)));
            if (p.y > -26 && p.z > 20) { D q = dish(p); s = max(s, -100.); if (q > 0) s = s + .75 * smooth(0, 2.4, q) * (1 - smooth(0, 3, 27.5 - p.z)); } }
        if (p.z > 18 && p.x > 24) { for (int i = 0; i < 6; i++) { v3 q = BF[i](p); if (fabs(q.z) > 9 || hypot(q.x, q.y) > 9) continue; s = Sc(s, cyl(q, BT[i].r + .32, -2.2, 8, 0), i == 4 ? .9 : .7); }
            v3 q = FP(p); if (fabs(q.z) < 9) s = S(s, max(cbox2({q.x, q.y}, 18.6, 4.9, 2.2), max(q.z - 6, -1.1 - q.z))); q = SW(p); if (fabs(q.z) < 9) s = S(s, max(cbox2({q.x, q.y}, 7.2, 4.4, 1.8), max(q.z - 6, -3.2 - q.z)));
            q = DL(p); if (fabs(q.z) < 9) s = Sc(s, max(rbox2({q.x, q.y}, 7.4, 1.95, 1.2), max(q.z - 6, -4 - q.z)), 1.3);
            D m = min(slot2({p.x, p.y}, {30.6, -52.6}, {33.2, -52.6}, .75), slot2({p.x, p.y}, {36, -52.6}, {38.6, -52.6}, .75)); if (m < 3) s = S(s, max(m, 44 - p.z)); }
        if (p.z > 25) for (int i = 0; i < 2; i++) { v3 q = LG[i](p); if (fabs(q.z) < 12 && fabs(q.x) < 9 && fabs(q.y) < 13) s = Sc(s, max(rbox2({q.x, q.y}, i ? 5.0 : 3.7, 8.2, 2.4), max(q.z - 9, (i ? -6 : -4.6) - q.z)), .8); }
        s = S(s, max(fabs(p.y + 48 + (45 - p.z) * .08) - .13, max(-(s + .5), min(p.x - 95, 20 - p.z))));                                            // стык половин корпуса
        for (int k = 0; k < 2; k++) if (p.x > 57 && p.y > -47) s = S(s, max(max(fabs(p.z - (k ? -41.9 : 20.0)) - .13, -(s + .5)), max(60 - p.x, -44 - p.y)));
    }
    if (n < 6 && s < 6) s = S(s, max(max(fabs(n - .3) - .55, -(s + 1.6)), min(-40 - p.y, 40 - p.z)));                                                        // тень-зазор вокруг горба
    d = min(s, n);
    { v3 q = TP(p); D h = HEX({q.x, q.y}); if (h < 5 && fabs(q.z) < 9) { d = min(d, Ic(h, max(q.z - 1.0, -3 - q.z), .45)); d = S(d, cyl(q, 4.75, -.6, 5, 0)); d = S(d, cyl(q, 3.3, -8, 5, 0)); } }
    if (p.y > -45 && hypot(p.x, p.z) < 32) d = max(d, -max(hypot(p.x, p.z) - 23.8, -26 - p.y));                                                         // шахта байонета
    if (p.z < -40 && fabs(p.x) < 26) d = min(d, box(p - v3{-.2, -55, -46.6}, {22.6, 12, 1.5}, .4));
    return d;
}
// расстояние до ближайшей канавки или стыка — чтобы сетка их не пропускала
static D lines(v3 p) {
    D e = fabs(p.y + 48 + (45 - p.z) * .08); if (p.x > 60 && p.y > -44) e = min(e, min(fabs(p.z + 41.9), fabs(p.z - 20)));
    if (p.x < -58 && p.y < -28) { D q = DOOR({p.y, p.z}); e = min(e, fabs(q)); if (q < 0) e = min(e, min(fabs(p.z - 13.2), fabs(p.z + 9.8))); }
    if (p.y > -30 && p.x < -36) e = min(e, fabs(PLG({p.x, p.z})));
    if (p.x > 60) { if (p.x > 99 || p.y > -40) e = min(e, fabs(padA(p))); e = min(e, fabs(padB(p))); }
    if (p.y < -52 && p.x > 74) e = min(e, fabs(PADC({p.x, p.z})));
    if (p.y > -9 && fabs(p.x) > 19) for (int s = -1; s <= 1; s += 2) { v2 a{s * 35.5, 31}, b{s * 21.8, 22}, d = b - a, q{p.x - a.x, p.z - a.y}; D l = len(d), t = dot(d, q) / l; if (t > -9 && t < l + 1) e = min(e, fabs(d.x * q.y - d.y * q.x) / l); }
    return e;
}
int main(int c, char** v) {
    place(); v3 lo{-74, -82, -52}, hi{116, 16, 54}; auto MB = [](const char* s) { return s; };
    part("body", "cambody", lo, hi, .75, body, [](v3 p, D s) { return lines(p) < s * .87 + .13 ? .19 : 1e9; }, .19);
    // ---- решётки: сетка из ткани металла с шестигранной раскладкой отверстий
    auto mesh = [](v3 p) { D g = grille(p), n = noseO(p); if (g > 2) return g; D top = -27.4 - 2.6 * (1 - smooth(-4.2, -.6, g) * 1.0 > 0 ? smooth(-4.2, -.6, g) : 0); D d = max(fabs(p.y - top + .25) - .25, max(g - .5, -.5 - n)) * .75;
        if (d > 1) return d; D X = p.x / 1.36, Z = p.z / 1.178; D j = floor(Z + .5), e = 1e9; for (int a = -1; a <= 1; a++) { D zz = j + a, of = std::fmod(fabs(zz), 2) > .5 ? .5 : 0, x0 = floor(X - of + .5) + of; e = min(e, hypot((X - x0) * 1.36, (Z - zz) * 1.178)); } return max(d, max(.49 - e, max(g + .9, .7 - n))); };
    part("mesh", "camgrid", {-64, -33, -12}, {64, -25, 21}, .34, mesh, [](v3 p, D s) { return grille(p) < 1 + s ? .34 : 1e9; }, .11);
    part("mesh.back", "camdark", {-64, -33, -12}, {64, -29, 21}, .8, [](v3 p) { return max(max(grille(p) + .1, .2 - noseO(p)), fabs(p.y + 30.6) - .2); });
    // ---- резина
    auto rubA = [](v3 p) { D s = shell(p); if (fabs(s) > 3) return fabs(s) - 1.6; D a = padA(p) + .22, z = p.z - .60 * arc(p) - 1.3 * sin(arc(p) / 11), h = .02 + .55 * rib(z / 1.95) * smooth(0, -1.6, a); return Ir(max(s - h, -(s + 1.1)) * .82, a * .85, .3); };
    LIP = 2.8; part("grip", "camrub", {66, -42, -43}, {112, 16, 21}, .5, rubA, .26);
    auto rubB = [](v3 p) { D s = shell(p); if (fabs(s) > 3) return fabs(s) - 1.6; D b = padB(p) + .22, a = arc(p); if (a > 60) a -= 2 * PI * 27; D z = p.z - .74 * a, cl = rbox2({p.y + 51, p.z + 7}, 4.2, 14, 1.2); D m = smooth(0, -1.4, b) * (p.x > 104 ? smooth(.2, 1.2, cl) : 1), h = .02 + .5 * rib(z / 1.95) * m; if (p.x > 104) h -= .45 * smooth(.4, -.4, cl); return Ir(max(s - h, -(s + 1.1)) * .82, b * .8, .3); };
    part("carddoor", "camrub", {98, -74, -43}, {112, -36, 21}, .5, rubB, .26);
    auto rubC = [](v3 p) { D s = shell(p); if (fabs(s) > 3) return fabs(s) - 1.6; v3 q = BK(p); D a = PADC({p.x, p.z}) + .2, cl = 1e9; for (int i = 0; i < 2; i++) cl = min(cl, keyBox(q, KEYS[i], 1.5)); D z = p.z - .84 * p.x, h = .02 + .5 * rib(z / 2.05) * smooth(0, -1.2, a) * smooth(0, 1, cl); D kb = 1e9; for (int i = 0; i < 2; i++) kb = min(kb, keyBox(q, KEYS[i], .3)); return max(Ir(max(s - h, -(s + 1.1)) * .82, a, .3), -kb); };
    part("thumb", "camrub", {75, -76, -42}, {101, -56, 40}, .5, rubC, .26); LIP = 1.6;
    // ---- тыльный экран
    auto bez = [](v3 p) { v3 q = BK(p); D z = BZ({q.x, q.y}), o = rbox2({q.x + .75, q.y + .3}, 57.85, 33.9, 3.2) - .72 * (q.z - .3); return Sr(Ic(z, max(q.z - 3.3, -3 - q.z), 1.4), o * .81, .5); };
    part("bezel", "cambezel", {-62, -80, -42}, {74, -54, 42}, 1.1, bez, .24);
    auto gls = [](v3 p) { v3 q = BK(p); return ext(rbox2({q.x + .75, q.y + .3}, 58.4, 34.4, 3), fabs(q.z + .2) - .5, .1); }; part("lcd", "glassblk", {-56, -76, -38}, {68, -56, 38}, 1.6, gls, .2);
    v3 O = BK.o + BK.x * .1 + BK.y * -.65 + BK.z * 4; decal("lcd.pic", "c-lcd.png?emit=1.15&r=.12&coat=1,.03", O, BK.x, BK.z, 111.0, 62.4, gls, 2, 2, .02, 9);
    for (auto& k : KEYS) { auto f = [&](v3 p) { v3 q = BK(p); return ext(keyBox(q, k, 0), max(q.z - 1.35, -1.5 - q.z), .5); }; v3 o = BK.o + BK.x * (k.x - 6.4) + BK.y * (k.z * 1.0095), h{5.6, 4, 4}; part((std::string("key.") + k.t).c_str(), "cambtn", o - h, o + h, .4, f, .1); decal((std::string("k.") + k.t).c_str(), (std::string("c-") + k.t + ".png?r=.5").c_str(), o + BK.z * 3, BK.x, BK.z, 6, 3.6, f, 2, 2); }
    // ---- круглые кнопки
    for (int i = 0; i < 6; i++) { D r = BT[i].r, h = BT[i].h; auto f = [=](v3 p) { v3 q = BF[i](p); D R = (r * r + h * h) / (2 * h) * 1.15, sp = len(v3{q.x, q.y, q.z - (h - R)}) - R; return Ir(hypot(q.x, q.y) - r, max(sp, -2 - q.z), .3); }; v3 o = BF[i].o, b{r + 3, r + 3, r + 3}; part((std::string("btn.") + BT[i].t).c_str(), "camgloss", o - b, o + b, .34, f, .09);
        decal((std::string("b.") + BT[i].t).c_str(), (std::string("c-") + BT[i].t + ".png?r=.35").c_str(), o + BF[i].z * 5, BF[i].x, BF[i].z, r * 1.7, r * 1.7, f, 12, 12); }
    // ---- панель FUNCTION, переключатель, колесо, петли ремня
    auto fpl = [](v3 p) { v3 q = FP(p); D d = Ic(cbox2({q.x, q.y}, 18.4, 4.7, 2.1), max(q.z - .25, -1 - q.z), .3); for (int k = -1; k <= 1; k++) d = S(d, max(rbox2({q.x - k * 12.05, q.y}, 5.25, 2.95, .8), -.8 - q.z)); return d; }; part("fn.plate", "camdark", {52, -48, 38}, {94, -31, 50}, .7, fpl, .15);
    for (int k = -1; k <= 1; k++) { auto f = [=](v3 p) { v3 q = FP(p); return ext(rbox2({q.x - k * 12.05, q.y}, 5.0, 2.7, .7), max(q.z - 1.7, -.7 - q.z), .5); }; v3 o = FP.o + FP.x * (k * 12.05), b{7, 5, 4}; part(k < 0 ? "fn.1" : k ? "fn.3" : "fn.2", "cambtn", o - b, o + b, .4, f, .1); decal(k < 0 ? "f.1" : k ? "f.3" : "f.2", k < 0 ? "c-dot1.png" : k ? "c-dot3.png" : "c-dot2.png", o + FP.z * 4, FP.x, FP.z, 6, 2.4, f, 2, 2); }
    auto swp = [](v3 p) { v3 q = SW(p); D d = Ic(cbox2({q.x, q.y}, 7.0, 4.2, 1.7), max(q.z - .2, -1 - q.z), .3); return S(d, max(rbox2({q.x, q.y}, 5.4, 2.4, .8), -3 - q.z)); }; part("sw.plate", "camgloss", {30, -46, 42}, {50, -33, 50}, .5, swp, .1);
    part("sw.knob", "cambtn", {30, -46, 42}, {50, -33, 50}, .4, [](v3 p) { v3 q = SW(p); return min(ext(rbox2({q.x - 1.6, q.y}, 1.3, 2.1, .5), max(q.z - 1.5, -3 - q.z), .35), max(rbox2({q.x, q.y}, 5.3, 2.3, .7), fabs(q.z + 2.2) - .3)); }, .1);
    part("dial", "cambtn", {77, -8, 23}, {97, 14, 28}, .34, [](v3 p) { v3 q = WH(p); D r = hypot(q.x, q.y), a = atan2(q.y, q.x) / (2 * PI) * 34; return Ir(r - 8.2 - .42 * smooth(.25, .75, tri(a)), fabs(q.z) - 1.5, .3); }, .09);
    for (int i = 0; i < 2; i++) { auto f = [=](v3 p) { v3 q = LG[i](p); return min(capsule(q, {0, -9, -1.4}, {0, 9, -1.4}, 1.25), max(rbox2({q.x, q.y}, i ? 5.1 : 3.8, 8.3, 2.4), fabs(q.z + (i ? 6 : 4.6)) - .3)); }; v3 o = LG[i].o, b{9, 12, 9}; part(i ? "lug.l" : "lug.r", "cambtn", o - b, o + b, .5, f, .12); }
    // ---- лампа записи, гнездо 1/4" сверху
    part("tally", "camgloss", {-61, -28, 34}, {-39, -25, 43}, .5, [](v3 p) { return Ir(TAL({p.x, p.z}) + .12, max(p.y + 26.15, -27.5 - p.y), .15); }, .1);
    part("tally.red", "camred", {-57, -27, 36}, {-45, -25, 41}, .4, [](v3 p) { return ext(slot2({p.x, p.z}, {-46.8, 38.55}, {-54.2, 38.35}, .95), max(p.y + 26.02, -27 - p.y), .1); }, .1);
    part("quarter", "nickel", {-7, -46, 40}, {4, -34, 51}, .3, [](v3 p) { v3 q = TP(p); D d = Ic(hypot(q.x, q.y) - 4.6, max(q.z - .9, -7.5 - q.z), .35); return max(d, -thread({q.x, q.y, q.z - .9}, 6.35, 1.27, 8, .5)); }, .08);
    // ---- байонет MFT, контакты, матрица
    auto rad = [](v3 p) { return hypot(p.x, p.z); };
    auto ring = [=](v3 p) { D r = rad(p), a = atan2(p.z, p.x) * 180 / PI, in = 20.7 - r; struct G { D c, h; }; for (G g : {G{44, 38.5}, G{143, 26.6}, G{264.6, 39.2}}) { D q = (fabs(std::remainder(a - g.c, 360.)) - g.h) * PI / 180 * r; in = max(in, -max(q, r - 23.0)); }
        D d = Ic(max(r - 29.57, in), max(p.y, -3.6 - p.y), .35); for (int i = 0; i < 4; i++) { v3 q{p.x - (i & 1 ? -15.7 : 15.7), p.z - (i & 2 ? -20.6 : 20.7), p.y}; if (hypot(q.x, q.y) < 4) d = max(d, -hole(q, 5.2, 1.5, .2)); } { v3 q{p.x + 25.1, p.z, p.y}; d = max(d, -hole(q, 2.4, 3, .1)); } return d; };
    part("mount", "camring", {-31, -5, -31}, {31, 1, 31}, .7, ring, .14);
    for (int i = 0; i < 4; i++) { v3 o{i & 1 ? -15.7 : 15.7, 0, i & 2 ? -20.6 : 20.7}; auto f = [=](v3 p) { v3 q{p.x - o.x, p.z - o.z, p.y}; return max(Ic(hypot(q.x, q.y) - 2.45, max(q.z + .1, -1.6 - q.z), .5), -max(hexsock({q.x, q.y}, 2), -1.2 - q.z)); }; part((std::string("mscrew") + char('1' + i)).c_str(), "steel", o - v3{4, 3, 4}, o + v3{4, 2, 4}, .24, f, .06); }
    part("lockpin", "steel", {-27, -3, -2}, {-23, 2, 2}, .2, [](v3 p) { v3 q{p.x + 25.1, p.z, p.y}; return cyl(q, 1.05, -2, .9, .5); }, .06);
    { auto f = [](v3 p) { v3 q{p.x - 24.3, p.z - 9.1, p.y}; return max(len(v3{q.x, q.y, q.z + .7}) - 1.25, -.4 - q.z); }; part("reddot", "camreddot", {22, -1, 7}, {27, 1, 11}, .2, f, .06); }
    auto well = [=](v3 p) { D r = rad(p), d = max(r - 23.7, max(p.y + 4.2, -25 - p.y)); D bore = r - 13.6 - .5 * tri(p.y / 1.4) - clamp((p.y + 9) * .5, 0, 3); d = max(d, -max(bore, -20 - p.y) * .8); if (p.z < 0) { D a = atan2(p.x, -p.z) * 180 / PI, seg = max(fabs(r - 16.4) - 1.9, (fabs(a) - 52) * .28); d = min(d, Ir(seg, max(p.y + 2.2, -10 - p.y), .3)); } return d; };
    part("well", "camdark2", {-25, -26, -25}, {25, -1, 25}, .8, well, .22);
    for (int i = 0; i < 11; i++) { D a = (-47 + 9.4 * i) * PI / 180; v3 o{16.4 * sin(a), -2.3, -16.4 * cos(a)}; part((std::string("contact") + char('a' + i)).c_str(), "gold", o - v3{1.5, 1.5, 1.5}, o + v3{1.5, 2, 1.5}, .2, [=](v3 p) { v3 q{p.x - o.x, p.z - o.z, p.y - o.y}; return cyl(q, .62, -1, 1.0, .55); }, .06); }
    for (int i = 0; i < 4; i++) { v3 o{i & 1 ? -18.4 : 18.4, -4.2, 0}; if (i & 2) o = {i & 1 ? -16.1 : 15.9, -4.2, -9.2}; part((std::string("wscrew") + char('1' + i)).c_str(), "cambtn", o - v3{3, 2, 3}, o + v3{3, 2, 3}, .24, [=](v3 p) { v3 q{p.x - o.x, p.z - o.z, p.y - o.y}; D d = Ic(hypot(q.x, q.y) - 1.55, max(q.z - .55, -1.5 - q.z), .3); return max(d, -phillips({q.x, q.y, q.z - .55}, 1.7, .42, .8)); }, .06); }
    part("sensor", "camsensor", {-12, -21, -9}, {12, -18, 9}, .5, [](v3 p) { return box(p - v3{0, -19.6, 0}, {10.1, .3, 7.2}, .05); }, .1); decal("sensor.pic", "c-sensor.png?r=.08&coat=1,.03", {0, -15, 0}, {-1, 0, 0}, {0, 1, 0}, 26, 20, [](v3 p) { return p.y + 19.2; }, 2, 2, .02, 8); part("sensor.f", "camdark2", {-16, -21, -12}, {16, -18, 12}, .6, [](v3 p) { return max(box(p - v3{0, -19.9, 0}, {15, .5, 11}, .1), -box(p - v3{0, -19.4, 0}, {10.3, 1, 7.4}, .1)); }, .12);
    part("release", "cambtn", {-39, -8, -13}, {-28, 2, 13}, .5, [=](v3 p) { D b = rbox2({p.x + 33.6, p.z}, 3.9, 10.2, 1.5); return Ir(max(b, 30.1 - rad(p)), max(p.y + .9, -7 - p.y), .7); }, .12);
    for (int s = -1; s <= 1; s += 2) { v3 o{s * 20.5, -5.5, 27.6}; part(s < 0 ? "hex.l" : "hex.r", "cambtn", o - v3{3, 2, 3}, o + v3{3, 3, 3}, .24, [=](v3 p) { v3 q{p.x - o.x, p.z - o.z, p.y - o.y}; return max(cyl(q, 1.7, -1.5, 1.6, .25), -max(hexsock({q.x, q.y}, 1.5), .2 - q.z)); }, .06); }
    // ---- надписи
    decal("logo.top", "c-logo.png?r=.5", {-1.2, -15.2, 60}, {-1, 0, 0}, {0, .26, .965}, 27.5, 8.6, noseO, 24, 12, .02, 20); decal("logo.back", "c-logo.png?r=.5", {0, -75, 45.5}, {1, 0, 0}, {0, -.82, .57}, 19.6, 6.1, shell, 20, 8, .02, 26);
    decal("t.function", "c-function.png?r=.5", FP.o + FP.y * -6.6 + FP.z * 6, FP.x, FP.z, 34, 1.9, shell, 20, 2); decal("t.offon", "c-offon.png?r=.5", SW.o + SW.y * -6 + SW.z * 6, SW.x, SW.z, 11, 1.9, shell, 8, 2);
    struct L { const char* n; D y, z, w, h; }; for (L l : {L{"c-mic", -47.0, 28.6, 3.6, 4.2}, L{"c-phones", -47.0, 19.4, 3.6, 3.6}, L{"c-hdmi", -47.0, 1.7, 9.6, 2.6}, L{"c-12v", -42.6, -18.4, 6.6, 2.4}, L{"c-usb", -52.6, -18.4, 5.0, 2.4}, L{"c-audio", -51.8, -29.4, 11.4, 2.4}}) decal((std::string("d.") + l.n).c_str(), (std::string(l.n) + ".png?r=.5").c_str(), {-76, l.y, l.z}, {0, -1, 0}, {-1, 0, 0}, l.w, l.h, shell, 4, 4, .03, 20);
    save(v[1]);
}
