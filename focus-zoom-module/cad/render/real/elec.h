// Общее для электроники: выводы «крыло чайки», корпуса микросхем, чип-детали, линейки штырей, пайка, розетка USB-C, подстроечник.
// Все детали стоят на плоскости z = 0 своей платы, вывод деталей — вверх (+z). Размеры — мм.
#pragma once
#include "sdf.h"
#include <functional>
typedef std::function<D(v3)> F3;
typedef std::string str;
static D rep(D x, int n, D p) { D k = clamp(std::round(x / p + (n - 1) / 2.), 0, n - 1); return x - (k - (n - 1) / 2.) * p; }   // к ближайшему из n с шагом p вокруг нуля
static D leadp(D y, D z, D W, D sp, D h, D th) { v2 r{y, z}; D f = min(.62, (sp - W / 2) * .5), t2 = th / 2; return min(slot2(r, {W / 2 - .3, h}, {W / 2 + .16, h}, t2), min(slot2(r, {W / 2 + .16, h}, {sp - f, t2 + .02}, t2), slot2(r, {sp - f, t2 + .02}, {sp, t2 + .02}, t2))); }
static D leads(v3 q, int n, D p, D W, D sp, D h, D w, D th = .18) { D x = rep(q.x, n, p), y = fabs(q.y); D d = ext(leadp(y, q.z, W, sp, h, th), fabs(x) - w / 2, .03); D s = box({x, y - sp + .2, q.z - .03}, {w / 2 + .10, .52, .05}, .045); return Ur(d, s, .12); }
static D pkg(v3 q, D L, D W, D H, D z0 = .1) { D m = z0 + (H - z0) * .5, a = fabs(q.z - m), t = .13, c = .9916; return Ir(Ir((fabs(q.x) - L / 2 + a * t) * c, (fabs(q.y) - W / 2 + a * t) * c, .08), max(z0 - q.z, q.z - H), .05); }
static D dimple(v3 q, v2 c, D r, D H) { return max(hypot(q.x - c.x, q.y - c.y) - r, H - .06 - q.z); }

// чип-деталь: резистор (керамика + чёрный верх) или конденсатор
static void chip(const str& n, D L, D W, D H, D t, D px, D psx, D psy, bool res, const char* mat = nullptr) {
    auto tin = [=](v3 q) { D x = fabs(q.x); D T = box({x - L / 2 + t / 2, q.y, q.z - H / 2}, {t / 2 + .012, W / 2 + .012, H / 2 + .012}, .05); D P = box({x - px, q.y, q.z - .03}, {psx / 2 - .02, psy / 2 - .02, .04}, .03); return Ur(T, P, min(.34, H * .7)); };
    v3 lo{-px - psx / 2 - .1, -max(W, psy) / 2 - .1, -.05}, hi{px + psx / 2 + .1, max(W, psy) / 2 + .1, H + .1}; D c = min(.12, W / 7);
    part((n + ".tin").c_str(), "tin", lo, hi, c, tin, c / 4);
    part((n + ".body").c_str(), mat ? mat : res ? "alumina" : "mlcc", lo, hi, c, [=](v3 q) { return box({q.x, q.y, q.z - H / 2 - .01}, {L / 2 - t + .05, W / 2 - .01, H / 2 - .02}, res ? .01 : .05); }, c / 4);
    if (res) part((n + ".top").c_str(), "respaste", lo, hi, c, [=](v3 q) { return box({q.x, q.y, q.z - H + .005}, {L / 2 - t - .02, W / 2 - .03, .022}, .015); }, c / 6);
}
static void ic(const str& s, int k, D p, D L, D W, D H, D sp, D w) {
    v3 lo{-L / 2 - .3, -sp - .8, -.05}, hi{L / 2 + .3, sp + .8, H + .1};
    part((s + ".body").c_str(), "epoxy", lo, hi, .25, [=](v3 q) { return Sr(pkg(q, L, W, H), dimple(q, {-L / 2 + .75, -W / 2 + .75}, .34, H), .02); }, .05);
    part((s + ".tin").c_str(), "tin", lo, hi, .2, [=](v3 q) { return leads(q, k, p, W, sp, H * .5, w); }, .05);
}

// ---- штыри 2,54: линейка из n вдоль x вокруг нуля; плата модуля z = 0…tp, пластик под ней, хвост до z0, сверху — конус пайки и кончик штыря
static D pinSq(v3 q, D z0, D z1, D s = .32, D ch = .16) { D a = max(fabs(q.x), fabs(q.y)), c = (fabs(q.x) + fabs(q.y)) * .7071; D side = max(a - s, c - s * 1.34); D t = min(q.z - z0, z1 - q.z); return max(max(side, -t), (a - s + ch - t) * .7071); }
static D cone(v3 q, D r, D h, D rp = .36) { D rr = hypot(q.x, q.y), z = clamp(q.z / h, 0, 1), R = rp + (r - rp) * pow(1 - z, 2.3); return max((rr - R) * .55, max(-q.z - .02, q.z - h)); }
// каплевидная пайка: выпуклая у платы, шейка — к штырю (как на модулях, паянных на заводе)
static D blob(v3 q, D r, D h, D rp = .34) { D rr = hypot(q.x, q.y); D e = (sqrt(sq(rr / r) + sq(q.z / h)) - 1) * min(r, h) * .8; return smin(e, max(rr - rp, q.z - h * 1.25), .25); }

// розетка USB-C: устье — к −x, x0 — плоскость устья, середина по y = 0, стоит на z = 0 (хвосты корпуса сквозь плату толщиной tp)
static void usbc(const str& n, D x0, D yc, D zb, D tp) {
    auto B = [=](v3 p) { return v3{86.37 - (p.x - x0), p.y - yc, p.z - zb}; }; v3 lo{x0 - .1, yc - 5.4, zb - tp - .5}, hi{x0 + 8.6, yc + 5.4, zb + 3.4};
    auto st = [](v3 p, D g) { return rbox2({p.y, p.z - 1.67}, 4.47 - g, 1.58 - g, 1.56 - g); };
    part((n + ".shell").c_str(), "nickel", lo, hi, .3, [=](v3 w) { v3 p = B(w); D o = Ir(st(p, 0), max(78.9 - p.x, p.x - 86.37), .07); D i = max(st(p, .30), 80.2 - p.x); D s = Sr(o, i, .06);
        s = S(s, max(fabs(fabs(p.y) - 1.95) - .62, max(p.x - 80.1, 2.6 - p.z))); s = min(s, box({p.x - 79.75, fabs(p.y) - 1.95, p.z - 3.02}, {.55, .40, .10}, .04));                                  // язычки сверху у выводов
        s = smax(s, -(hypot(hypot(p.x - 81.6, fabs(p.y) - 1.75), (p.z - 3.42) * 1.2) - .42), .06);                                                                                                     // две точки сварки
        for (int j = -1; j < 2; j += 2) for (D x : {79.9, 84.2}) s = min(s, box({p.x - x, p.y - j * 4.42, p.z + tp / 2 - .1}, {x < 81 ? .75 : .6, .15, tp / 2 + .55}, .06)); return s; }, .06);
    part((n + ".core").c_str(), "blackpl", lo, hi, .3, [=](v3 w) { v3 p = B(w); D b = max(st(p, .32), max(79.1 - p.x, p.x - 80.8)); D t = Ir(rbox2({p.y, p.z - 1.67}, 3.34, .35, .2), p.x - 85.3, .1); return min(b, max(t, 79 - p.x)); }, .07);
    part((n + ".gold").c_str(), "gold", lo, hi, .15, [=](v3 w) { v3 p = B(w); D y = rep(p.y, 12, .5); return box({p.x - 83.2, y, fabs(p.z - 1.67) - .35}, {1.9, .125, .03}, .015); }, .05);
    part((n + ".tin").c_str(), "tin", lo, hi, .15, [=](v3 w) { v3 p = B(w); D y = rep(p.y, 12, .5); D l = box({p.x - 78.75, y, p.z - .10}, {.5, .10, .08}, .03), g = box({p.x - 78.6, y, p.z - .02}, {.6, .13, .04}, .03); D r = Ur(l, g, .06);
        for (int j = -1; j < 2; j += 2) for (D x : {79.9, 84.2}) { v3 q{p.x - x, p.y - j * 4.42, p.z}; D m = x < 81 ? 1.0 : .85; r = min(r, max(sqrt(sq(q.x / m) + sq(q.y / .52) + sq(q.z / .55)) - 1, -q.z) * .45); r = min(r, max(sqrt(sq(q.x / m) + sq(q.y / .52) + sq((q.z + tp) / .5)) - 1, q.z + tp) * .45); } return r; }, .05);
}
// подстроечный резистор 3 × 3,4: ротор с крестом и сквозным отверстием, рамка-держатель, выводы: два — к −x, один — к +x
static void trim(const str& n, Fr f, D k = 1) {
    v3 o = f.o; v3 lo = o - v3{3, 3, .2}, hi = o + v3{3, 3, 2.4}; auto L = [=](v3 p) { v3 q = f(p); return q * (1 / k); };
    part((n + ".base").c_str(), "alumina", lo, hi, .25, [=](v3 p) { v3 q = L(p); return box({q.x, q.y, q.z - .42}, {1.62, 1.45, .32}, .06) * k; }, .05);
    part((n + ".frame").c_str(), "nickel", lo, hi, .2, [=](v3 p) { v3 q = L(p); D r = hypot(q.x, q.y); D top = ext(max(rbox2({q.x, q.y}, 1.45, 1.42, .35), r - 1.75), fabs(q.z - 1.05) - .09, .04); top = S(top, r - 1.02); D leg = 1e9;
        for (int i = 0; i < 4; i++) { v2 a = rot({q.x, q.y}, 45 + 90 * i); leg = min(leg, box({a.x - 1.62, a.y, q.z - .62}, {.09, .42, .44}, .04)); }
        D sd = box({fabs(q.x) - 1.78, q.y, q.z - .5}, {.10, .62, .46}, .05); return min(min(top, leg), sd) * k; }, .05);
    part((n + ".rotor").c_str(), "steel", lo, hi, .2, [=](v3 p) { v3 q = L(p); D r = hypot(q.x, q.y); D d = ext2(r - 1.27, q.z, .72, 1.42, .03, .10); D cr = min(max(fabs(q.x) - 1.05, fabs(q.y) - .17), max(fabs(q.y) - 1.05, fabs(q.x) - .17)); d = Sr(d, max(cr, 1.12 - q.z), .04); d = Sr(d, max(r - .60, 1.20 - q.z), .05); return Sr(d, r - .30, .05) * k; }, .05);
    part((n + ".tin").c_str(), "tin", lo, hi, .2, [=](v3 p) { v3 q = L(p); D a = box({q.x + 1.95, fabs(q.y) - .95, q.z - .12}, {.52, .38, .11}, .05), b = box({q.x - 1.95, q.y, q.z - .12}, {.52, .72, .11}, .05); D g = min(box({q.x + 2.0, fabs(q.y) - .95, q.z - .02}, {.66, .50, .05}, .045), box({q.x - 2.0, q.y, q.z - .02}, {.66, .86, .05}, .045)); return Ur(min(a, b), g, .14) * k; }, .05);
}
// шестигранник с фаской под ключ s, высота z0…z1
static D hexn(v3 q, D s, D z0, D z1, D ch = .35) { D a = ngon2({q.y, q.x}, 6, s / 2), r = hypot(q.x, q.y) - s / 2 / cos(PI / 6) + .02; D t = min(q.z - z0, z1 - q.z); return max(Ir(a, max(z0 - q.z, q.z - z1), .05), (r + ch * 1.7 - t * 1.7) * .507); }
// наружная метрическая резьба: стержень d от z0 до z1, фаска ch на обоих концах (0 — нет)
static D rod(v3 q, D d, D p, D z0, D z1, D ch = .35) { D r = hypot(q.x, q.y), far = max(r - d / 2, max(z0 - q.z, q.z - z1)); if (far > 1.0) return far; D dep = .61 * p, t = tri(q.z / p - atan2(q.y, q.x) / (2 * PI)); t = clamp((t - .10) / .78, 0, 1); D b = (r - (d / 2 - dep * (1 - t))) * .64; D e = max(z0 - q.z, q.z - z1); b = max(b, e); if (ch > 0) b = max(b, (r - d / 2 + ch + e) * .7071); return b; }
// надпись на горизонтальной плоскости: лицо вверх (dn — вниз)
static void quad(const str& name, const str& tex, v3 o, D w, D h, D a = 0, bool dn = false) {
    MODEL().emplace_back(); Mesh& M = MODEL().back(); M.name = name; M.mat = "decal"; M.tex = tex; v3 n{0, 0, dn ? -1. : 1.}, u{cos(a * PI / 180), sin(a * PI / 180), 0}, v = cross(n, u); o = o + n * .008;
    for (v2 q : {v2{-1, -1}, v2{1, -1}, v2{1, 1}, v2{-1, 1}}) { v3 p = o + u * (q.x * w / 2) + v * (q.y * h / 2); M.v.insert(M.v.end(), {(float)p.x, (float)p.y, (float)p.z}); }
    static const float U[4][2] = {{0, 0}, {1, 0}, {1, 1}, {0, 1}}; for (int t : {0, 1, 2, 0, 2, 3}) { M.t.push_back(t); M.n.insert(M.n.end(), {(float)n.x, (float)n.y, (float)n.z}); M.uv.insert(M.uv.end(), {U[t][0], U[t][1]}); }
}
