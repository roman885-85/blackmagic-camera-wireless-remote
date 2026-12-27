// Поворотная голова Zifon YT-1500 Pro → mesh/head.fzm (оси FZ-1: лицом к объективу, верх площадки — z = -61,7).
// Размеры сняты с фотографии продавца (камера восстановлена по граням корпуса 110 × 110 мм, ошибка ≈0,8 мм; высота вышла 119,6 мм,
// в описании — 120). Свои оси головы: u — вправо, если смотреть спереди; v — вглубь; w — вверх от стола.
//   clang++ -O3 -march=haswell -ffast-math -std=c++17 -I . head.cpp -o head && FZ_THREADS=8 ./head ../mesh/head.fzm
#include "turn.h"
static const D HZ = -178.9, HY = -40, VA = -5.35, WA = 75.2;                                   // низ опорного диска, ось панорамы, ось наклона
static v3 fz(v3 p) { return {-p.x, HY - p.y, p.z + HZ}; }                                       // оси головы → FZ-1 (и обратно — та же формула)
static v3 inv(v3 p) { return {-p.x, HY - p.y, p.z - HZ}; }
template <class F> void hp(const char* n, const char* m, v3 lo, v3 hi, D cell, const F& f, D fine = 0) { part(n, m, v3{-hi.x, HY - hi.y, lo.z + HZ}, v3{-lo.x, HY - lo.y, hi.z + HZ}, cell, [&](v3 p) { return f(inv(p)); }, fine); }
template <class F> void hdec(const char* n, const char* tex, v3 o, v3 ux, v3 nn, D w, D h, const F& f, int nx = 40, int ny = 16) { decal(n, tex, fz(o), v3{-ux.x, -ux.y, ux.z}, v3{-nn.x, -nn.y, nn.z}, w, h, [&](v3 p) { return f(inv(p)); }, nx, ny, .02, 10); }
// точёная деталь: контур {вдоль оси, радиус}; ось направлена из точки o вдоль a (в осях головы)
static void turned(const char* n, const char* m, v3 o, v3 a, std::vector<v2> p, std::vector<D> r = {}, int seg = 192) {
    if (SKIP(n)) return; lathe(n, m, p, r, seg); Mesh& M = MODEL().back(); a = norm(a); v3 z = fabs(a.z) > .9 ? v3{1, 0, 0} : v3{0, 0, 1}; z = norm(z - a * dot(z, a)); v3 x = cross(a, z);
    auto R = [&](v3 q) { return x * q.x + a * q.y + z * q.z; };
    for (size_t i = 0; i < M.v.size(); i += 3) { v3 q = fz(o + R({M.v[i], M.v[i + 1], M.v[i + 2]})); M.v[i] = q.x; M.v[i + 1] = q.y; M.v[i + 2] = q.z; }
    for (size_t i = 0; i < M.n.size(); i += 3) { v3 q = R({M.n[i], M.n[i + 1], M.n[i + 2]}); M.n[i] = -q.x; M.n[i + 1] = -q.y; M.n[i + 2] = q.z; }
}
static D slab(D x, D a, D b) { return max(a - x, x - b); }
// ---------------------------------------------------------------- корпус: квадрат со скруглёнными углами, бока чуть выпуклые, фаски
static D side(v3 p) { D t = p.z - 41, H = 55.2 - .0052 * t * t * (t < 0 ? .55 : 1.1); return rbox2({p.x, p.y}, H, H, 20.7); }
static D drum(v3 p) {
    D v = p.y - VA, r = hypot(v, p.z - 43.7); D prof = Ir(max(fabs(v) - 41.15, 45 - p.z), r - 44.7, .25);
    D L = slab(p.x, -30.4, -4.3), R = slab(p.x, 5.8, 22.0), core = max(slab(p.x, -28, 21), Ir(max(fabs(v) - 34.6, 45 - p.z), r - 37.6, .4));
    D a = Ir(L, prof, .7), b = Ir(R, prof, .7), c = Ir(max(slab(p.x, -30.4, 28.6), -8.2 - p.y), prof, .7); D slot = max(slab(p.x, -4.3, 5.8), slab(p.z, 46, 200));   // за осью тот же паз
    c = Sr(c, slot, .5); return min(min(min(a, b), c), core);
}
// ниша панели мельче её рамки: надписи лежат на .03 выше стекла
static D body(v3 p) {
    D d = side(p), w = p.z; D c1 = (d * 4.58 + (w - 51) * 5.42) / 7.096, c2 = (d * 3.68 - (w - 18.03) * 4.58) / 5.875;
    D b = Ir(Ir(Ir(d, max(w - 55.58, 14.35 - w), .3), c1, .6), c2, .6);
    D hump = Ir(hypot(p.y - 4.85, w - 41.2) - 18.9, slab(p.x, 20, 40.5), .7); b = Ur(b, hump, .9); b = Ur(b, drum(p), .9);
    b = Sr(b, max(rbox2({p.x - 2, w - 29.05}, 34.5, 9.75, 3), max(-d - .35, p.y + 30)), .12);                                                                       // ниша передней панели
    b = Sr(b, max(rbox2({p.y + 21.6, w - 28.9}, 4.75, 1.85, 1.84), max(-d - 6, 30 - p.x)), .35);                                                                     // гнездо USB-C
    b = Sr(b, max(hypot(p.x - 37, p.y - 33) - 5.7, 53.9 - w), .25); return b;                                                                                        // уровень
}
// ---------------------------------------------------------------- скоба: лист 2,2 мм буквой «П», щёки сходятся к оси наклона
static const Poly& cheek() {
    static Poly P = [] { std::vector<v2> q; D R = 13.4; v2 A{-41.4, 87}, B{30.7, 87}; auto tang = [&](v2 a, int s) { D dx = VA - a.x, dy = WA - a.y, l = hypot(dx, dy), b = atan2(dy, dx), g = asin(R / l); D t = b + s * g + s * PI / 2; return atan2(sin(t), cos(t)); };
        D a0 = tang(A, -1), a1 = tang(B, 1); a0 += PI * 2; if (a1 < a0 - 2 * PI) a1 += 2 * PI; while (a0 > a1) a0 -= 2 * PI; for (int i = 0; i <= 40; i++) { D t = a0 + (a1 - a0) * i / 40; q.push_back({VA + R * cos(t), WA + R * sin(t)}); }
        q.push_back(B); q.push_back({30.7, 99}); q.push_back({-41.4, 99}); q.push_back(A); return Poly(q, 0.); }();
    return P;
}
static D bracket(v3 p) {
    D o = rbox2({p.x, p.z - 66.8}, 34.2, 30, 3), i = rbox2({p.x, p.z - 64.6}, 32, 30, .9); D s = Ir(max(o, -i), cheek().ex({p.y, p.z}), .28);
    s = Sr(s, hypot(p.x, p.y + 2) - 4.2, .2); return s;
}
// ---------------------------------------------------------------- прижим площадки (Arca), сама площадка
static D clampB(v3 p) {
    D z = p.z; D foot = Ir(rbox2({p.x + .4, p.y + 3.4}, 21, 26, 1.5), slab(z, 96.7, 99), .1); D fl = Ir(box2({p.x + 3.7, p.y + 3.3}, 20.4, 30.2), slab(z, 98.5, 103.6), .35);
    D stop = Ir(box2({p.x + 4.15, p.y + 31.4}, 20.85, 2.6), slab(z, 98.5, 108.0), .35); stop = Sr(stop, max(slab(p.x, -10.5, 3.0), 106.2 - z), .15);
    D q = p.x + 25; D lj = Ir(max(max(-q, q - 6.2), slab(z, 98.5, 112.2)), slab(p.y, -29, 27), .3); lj = Ir(lj, ((q - 6.0) + (z - 107.6) * .55) * .876, .25); lj = Ir(lj, (-q + (z - 110.4)) * .707, .25);
    return min(min(foot, fl), Ur(stop, lj, .3));
}
static D jaw(v3 p) {
    D z = p.z, q = 24.2 - p.x; D b = Ir(max(max(-q, q - 5.4), slab(z, 98.4, 112.4)), slab(p.y, -34, 27), .35); D dove = ((q - 5.2) + (z - 107.6) * .55) * .876; b = Ir(b, dove, .25); return Ir(b, (-q + (z - 110.2)) * .707, .25);
}
static D plate(v3 p) {
    v2 q{p.x, p.y - 1.6}; D z = p.z; D up = Ir(rbox2(q, 18.5, 31.6, 4), slab(z, 113.1, 116.6), .45); D neck = Ir(rbox2(q, 15.2, 31.0, 2), slab(z, 107, 113.4), .2); D low = max(rbox2(q, 17.6 - max(0., z - 108.4) * .55, 31.0, 1.5), slab(z, 104.2, 113)); low = Ir(low, 104.4 - z, .3);
    D end = Ir(rbox2({p.x, p.y + 28}, 17.2, 2, 1.2), slab(z, 104.2, 113.4), .3); D d = min(min(up, min(neck, low * .9)), end); D sl = slot2({p.x, p.y - 1.6}, {0, -15}, {0, 15}, 3.5); d = Sr(d, sl, .3); return d;
}
int main(int c, char** a) {
    // опорный диск: неподвижное основание, паз, фаска снизу
    turned("disc", "zifbody", {0, 0, 0}, {0, 0, 1}, {{0, 0}, {0, 46.8}, {2.3, 49.4}, {10.7, 49.4}, {10.7, 48.5}, {11.7, 48.5}, {11.7, 49.4}, {14.9, 49.4}, {14.9, 0}}, {0, .5, .5, .2, .1, .1, .2, .4, 0}, 256);
    turned("sole", "grip", {0, 0, -.05}, {0, 0, 1}, {{-.55, 12}, {-.55, 45.2}, {.2, 45.2}, {.2, 12}}, {.2}, 192);
    hp("body", "zifbody", {-57, -57, 13.5}, {57, 57, 90}, 1.0, body, .22);
    auto S1 = [](v3 p) { return side(p) + .30; };
    hp("panel", "zifpanel", {-34, -57, 18}, {38, -52, 40}, .7, [&](v3 p) { D d = side(p) + .33; return Ir(max(rbox2({p.x - 2, p.z - 29.05}, 34.42, 9.67, 2.95), -d - .8), d, .1); }, .2);
    hdec("front", "z-front.png?r=.42", {2, -55, 29}, {1, 0, 0}, {0, -1, 0}, 72, 22, S1, 48, 12); hdec("led", "z-led.png?emit=1.6", {27.8, -55, 30.85}, {1, 0, 0}, {0, -1, 0}, 14.4, 7.4, [](v3 p) { return side(p) + .26; }, 12, 6);
    hdec("mark", "z-side.png?r=.45", {55, -20.5, 28}, {0, 1, 0}, {1, 0, 0}, 33, 20, side, 32, 12);
    hp("usb", "can", {48, -27, 25.5}, {55, -16, 32.5}, .3, [](v3 p) { D q = rbox2({p.y + 21.6, p.z - 28.9}, 4.6, 1.72, 1.7); return Ir(max(q, -q - .32), slab(p.x, 48.5, 54.3), .05); }, .1);
    hp("tongue", "blackpl", {48, -26, 27.5}, {55, -17, 30.5}, .3, [](v3 p) { return Ir(rbox2({p.y + 21.6, p.z - 28.9}, 3.3, .36, .15), slab(p.x, 48.2, 53.6), .06); }, .1);
    turned("bub.o", "zifpanel", {37, 33, 54}, {0, 0, 1}, {{0, 4.6}, {1.75, 4.6}, {1.75, 5.65}, {0, 5.65}}, {.1, .15, .15, .1}, 96); turned("bub.g", "bubble", {37, 33, 54}, {0, 0, 1}, {{0, 0}, {1.2, 0}, {1.2, 4.55}, {0, 4.55}}, {}, 96);
    hdec("bub.t", "z-bub.png?r=.08&coat=1,.03", {37, 33, 55.2}, {1, 0, 0}, {0, 0, 1}, 9.2, 9.2, [](v3 p) { return p.z - 55.2; }, 2, 2);
    // скоба и болты оси наклона (по одному с каждой стороны)
    hp("bracket", "zifmet", {-35, -42.5, 61}, {35, 32, 97.5}, .8, bracket, .2);
    for (int s = 0; s < 2; s++) { v3 A{s ? -1. : 1., 0, 0}, o{s ? -34.2 : 34.2, VA, WA}; turned(s ? "bolt2" : "bolt1", "zifsteel", o, A, {{-.05, 0}, {-.05, 9.8}, {.5, 9.8}, {4.55, 7.95}, {5.0, 7.5}, {5.0, 2.95}, {4.75, 2.72}, {2.2, 2.72}, {2.2, 0}}, {0, 0, .12, .1, .1, .05, 0, 0, 0}, 192); }
    for (int s = 0; s < 2; s++) hp(s ? "hex2" : "hex1", "zifsteel", s ? v3{-39.3, VA - 4, WA - 4} : v3{35.6, VA - 4, WA - 4}, s ? v3{-35.6, VA + 4, WA + 4} : v3{39.3, VA + 4, WA + 4}, .3, [s](v3 p) { D x = (s ? -p.x : p.x) - 34.2, r = hypot(p.y - VA, p.z - WA); return max(Ir(r - 2.9, slab(x, 1.8, 4.72), .05), -ngon2({p.z - WA, p.y - VA}, 6, 2.36)); }, .08);
    // прижим, губка, площадка с резинками, винт-барашек с уровнем
    hp("clamp", "zifmet", {-26, -35, 96.4}, {20, 28, 113}, .7, clampB, .18); hp("jaw", "zifmet", {18, -35, 98}, {25, 28, 113}, .6, jaw, .18); hp("plate", "zifmet", {-19.5, -31, 104}, {19.5, 34.2, 117}, .7, plate, .18);
    static const D PD[6][3] = {{-11.2, -21, 0}, {11.2, -21, 0}, {-11.4, 1.6, 0}, {11.4, 1.6, 0}, {-11.2, 24, 0}, {11.2, 24, 0}};
    hp("pads", "grip", {-17.5, -28, 116.2}, {17.5, 32, 117.4}, .35, [](v3 p) { D d = 1e9; for (auto& q : PD) { v2 e{p.x - q[0], p.y - q[1]}; d = min(d, slot2(e, {0, -3.8}, {0, 3.8}, 3.4)); } D t = .12 * tri((p.x + p.y) / 1.3) + .12 * tri((p.x - p.y) / 1.3); return Ir(d, max(p.z - 117.05 - t, 116.4 - p.z), .15) * .8; }, .1);
    turned("neck", "zifknob", {24, .5, 103}, {1, 0, 0}, {{0, 0}, {0, 4.9}, {8, 4.9}, {8, 0}}, {0, .3, 0, 0}, 96);
    hp("knob", "zifknob", {30.8, -8.6, 93.9}, {48.2, 9.6, 112.1}, .5, [](v3 p) { D x = p.x - 31.2, y = p.y - .5, z = p.z - 103, r = hypot(y, z); D A = 2 * PI / 11, an = atan2(z, y); an -= A * floor(an / A + .5); v2 q{r * cos(an), r * sin(an)}; D b = Ir(r - 8.15, slab(x, 0, 16.5), .6);
        D land = Ir(Ir(q.x - 8.8, fabs(q.y) - 1.75, .25), slab(x, .5, 12.6), .3); land = max(land, 6 - q.x); D rg = Ir(r - 8.45, slab(x, 13.4, 15.9), .45); return Sr(min(Ur(b, land, .15), rg), max(r - 6.1, 15.4 - x), .2); }, .13);
    turned("kb.o", "zifpanel", {46.4, .5, 103}, {1, 0, 0}, {{0, 4.55}, {.75, 4.55}, {.75, 6.05}, {0, 6.05}}, {.1}, 96); turned("kb.g", "bubble", {46.4, .5, 103}, {1, 0, 0}, {{0, 0}, {.5, 0}, {.5, 4.5}, {0, 4.5}}, {}, 96);
    hdec("kb.t", "z-bub.png?r=.08&coat=1,.03", {46.9, .5, 103}, {0, 1, 0}, {1, 0, 0}, 9.0, 9.0, [](v3 p) { return p.x - 46.9; }, 2, 2);
    save(a[1]);
}
