// Разъёмы, мотор и крепёж FZ-1: GX12-4 (гнездо, гайка, вилка), гнездо и вилка питания 5,5 × 2,1, мотор 28BYJ-48, винты, гайки, шайбы, вставка M3.
// Оси и размеры — как у макетов real_parts.scad, вид — по фотографиям таких же деталей. Запуск: hardware <имя> файл.fzm
#include "elec.h"
#include "tilta.h"
static const char* BX = "blackox";
// ---------------------------------------------------------------- GX12-4: ось +Z наружу, z = 0 — наружная плоскость стенки 2,4 мм
static void gx12_socket() {
    part("shell", "nickel", {-9, -9, -10.6}, {9, 9, 9.4}, .4, [](v3 p) {
        D r = hypot(p.x, p.y); D d = min(hexn(p, 15, .05, 2.05, .30), ext2(r - 7.15, p.z, .3, 2.35, .05, .12)); d = min(d, rod(p, 12, 1.0, 2.0, 9.2, .45)); d = S(d, max(5.35 - r, max(2.36 - p.z, p.z - 3.05))); d = min(d, rod(p, 11.9, 1.0, -10.4, .1, .4));
        d = Sr(d, max(r - 4.85, .7 - p.z), .02); d = Sr(d, (r - 5.25 - (p.z - 9.2)) * .7071, .03); D k = max(fabs(p.x) - .62, max(-p.y + 4.2, p.y - 5.1)); d = min(d, max(k, max(.6 - p.z, p.z - 8.3))); return Sr(d, max(r - 4.6, p.z - .5), .02); }, .06);
    part("core", "blackpl", {-5, -5, -13.6}, {5, 5, 2.8}, .3, [](v3 p) { D r = hypot(p.x, p.y); D d = ext2(r - 4.72, p.z, .4, 2.6, .02, .10); v2 q{fabs(p.x) - 1.768, fabs(p.y) - 1.768}; d = Sr(d, max(hypot(q.x, q.y) - .82, 2.3 - p.z), .05); return min(d, ext2(r - 4.68, p.z, -13.4, -9, .2, .02)); }, .07);
    part("pins", "silver", {-4, -4, -18.2}, {4, 4, 9}, .2, [](v3 p) { v2 w{fabs(p.x), fabs(p.y)}; v2 q = rot({w.x - 1.768, w.y - 1.768}, 45); D r = hypot(q.x, q.y); D a = max(r - .5, .8 - p.z); a = max(a, len(v3{q.x, q.y, max(0., p.z - 8.2)}) - .5); D b = ext(r - .92, fabs(p.z + 15.5) - 2.4, .06); b = Sr(b, max(r - .62, p.z + 15.3), .03); b = Sr(b, max(.35 - q.x, p.z + 15.9), .04); return min(a, b); }, .05);
}
static void gx12_nut() { part("nut", "nickel", {-8.4, -8.4, -.1}, {8.4, 8.4, 2.6}, .35, [](v3 p) { D d = hexn(p, 14, 0, 2.5, .28); D r = hypot(p.x, p.y); d = S(d, thread({p.x, p.y, p.z - 2.5}, 12, 1.0, 4, .35, 1)); return S(d, max((r - 6.35 + p.z) * .7071, -1 - p.z)); }, .06); }
// ромбическая накатка: пирамидки глубиной h, n штук по окружности, шаг по высоте такой же
static D knurl(v3 p, D R, D z0, D z1, int n, D h, D rim = .9) { D r = hypot(p.x, p.y), far = ext(r - R, max(z0 - p.z, p.z - z1), .2); if (far > .8 || r < R - 2) return far; D st = 2 * PI * R / n, u = atan2(p.y, p.x) * n / (2 * PI), v = p.z / st; D k = min(tri(u + v), tri(u - v)); D m = smooth(0, .25, min(p.z - z0 - rim, z1 - rim - p.z)); D e = R - h * m * (1 - k) - h * .5 * (1 - m); return ext2((r - e) * .78, p.z, z0, z1, .35, .35); }
static void gx12_plug() {                                                       // z = 0 — начало накидной гайки, кабель — к +Z, винты зажима — к −Y
    part("ring", "nickel", {-8, -8, -.1}, {8, 8, 9.8}, .35, [](v3 p) { D d = knurl(p, 7.8, 0, 9.6, 46, .36); D r = hypot(p.x, p.y); d = S(d, thread({p.x, p.y, -p.z}, 12.1, 1.0, 5, .5, 1)); return Sr(d, max(r - 5.9, 8.8 - p.z), .05); }, .07);
    part("body", "nickel", {-6.6, -6.6, 7}, {6.6, 6.6, 26}, .35, [](v3 p) { D r = hypot(p.x, p.y); D d = ext2(r - 6.2, p.z, 9.3, 10.7, .05, .25); d = min(d, ext2(r - 5.7, p.z, 7.3, 24.3, .1, .3)); D g = max(5.38 - r, fabs(p.z - 17.6) - .36); d = Sr(d, g, .12); d = Ir(min(d, max(r - 5.0, max(20 - p.z, p.z - 25.7))), max(p.z - 25.8, (r - 4.7 - (25.6 - p.z)) * .7071), .1); return S(d, r - 3.0); }, .07);
    part("clamp", "nickel", {-8, -4.6, 25}, {8, 4.6, 33}, .35, [](v3 p) {
        D r = hypot(p.x, p.y), ax = fabs(p.x); D d = ext(r - 4.5, fabs(p.z - 29) - 3.55, .35); v3 q{ax - 5.2, p.y, p.z - 29}; D er = ext(hypot(q.x, q.z) - 2.0, fabs(q.y) - 3.15, .3); er = min(er, box({ax - 4.1, p.y, q.z}, {1.5, 3.0, 1.9}, .3)); d = Ur(d, er, .35);
        D a6 = ngon2({p.x, p.y}, 6, 4.35); d = min(d, ext(a6, fabs(p.z - 31.3) - 1.2, .25)); d = Sr(d, r - 2.75, .15); return Sr(d, max(fabs(p.y) - .32, 2.7 - ax), .08); }, .07);
    part("screws", "nickel", {-7.5, -5.6, 27}, {7.5, 3.6, 31}, .25, [](v3 p) { v3 q{fabs(p.x) - 5.2, 0, 0}; D sx = p.x < 0 ? -1 : 1; v3 l{sx * q.x, p.z - 29, -p.y - 3.15}; return min(pan(l, 1.75, 1.15), rod({l.x, l.y, -p.y}, 2.0, .4, -3.4, 3.2, .1)); }, .05);
    part("core", "blackpl", {-5, -5, .5}, {5, 5, 8}, .3, [](v3 p) { D r = hypot(p.x, p.y); D d = ext2(r - 4.45, p.z, .6, 7.8, .2, .02); v2 q{fabs(p.x) - 1.768, fabs(p.y) - 1.768}; D h = hypot(q.x, q.y); d = Sr(d, max(h - .60, p.z - 7), .02); d = Sr(d, (h - .95 + (p.z - .6)) * .7071, .02); return Sr(d, max(fabs(p.x) - .78, 3.7 - p.y), .05); }, .07);
}
// ---------------------------------------------------------------- гнездо DC-099 (M8) и вилка 5,5 × 2,1
static void dc_jack() {
    part("shell", "nickel", {-5.5, -5.5, -11.6}, {5.5, 5.5, 1.7}, .3, [](v3 p) { D r = hypot(p.x, p.y); D d = ext2(r - 5.3, p.z, .05, 1.65, .04, .4); d = Sr(d, max(4.75 - fabs(p.x), max(fabs(p.y) - .8, .4 - p.z)), .05); d = min(d, rod(p, 8, .75, -11.4, .1, .3)); d = S(d, max(3.5 - r, max(-.75 - p.z, p.z - .05))); d = Sr(d, max(r - 2.95, -6 - p.z), .05); return Sr(d, (r - 3.35 - (p.z - 1.65)) * .7071, .04); }, .05);
    part("core", "blackpl", {-4.8, -4.8, -16}, {4.8, 4.8, 1.5}, .3, [](v3 p) { D r = hypot(p.x, p.y); D d = ext2(r - 2.92, p.z, -6, 1.2, .02, .06); d = S(d, max(r - 2.74, -4.6 - p.z)); D b = ext(r - 4.6, fabs(p.z + 13.55) - 2.25, .25); return min(d, Sr(b, max(fabs(p.y) - .3, 4.2 - fabs(p.x)), .05)); }, .06);
    part("pin", "brass2", {-1.1, -1.1, -5}, {1.1, 1.1, 1.4}, .2, [](v3 p) { D r = hypot(p.x, p.y); D d = max(r - 1.0, -4.9 - p.z); d = max(d, len(v3{p.x, p.y, max(0., p.z - .25)}) - 1.0); return Sr(d, max(fabs(p.x) - .11, -2.2 - p.z), .04); }, .05);
    part("lugs", "tin", {-3.6, -3.6, -20.6}, {3.6, 3.6, -15}, .2, [](v3 p) { D d = 1e9; for (D a : {0., 120., 240.}) { v2 q = rot({p.x, p.y}, a); D z = p.z + 17.9; D b = ext(rbox2({q.y, z}, 1.0, 2.5, .55), fabs(q.x - 2.85) - .20, .05); d = min(d, Sr(b, hypot(q.y, z + 1.1) - .5, .04)); } return d; }, .05);
}
static void dc_nut() { part("nut", "nickel", {-6.6, -6.6, -.1}, {6.6, 6.6, 2.1}, .3, [](v3 p) { D d = hexn(p, 11, 0, 2.0, .22); D r = hypot(p.x, p.y); d = S(d, thread({p.x, p.y, p.z - 2.0}, 8, .75, 3.5, .3, 1)); return S(d, max((r - 4.3 + p.z) * .7071, -1 - p.z)); }, .05); }
static void dc_plug() {
    part("body", "19191a", {-5.2, -5.2, -.1}, {5.2, 5.2, 23.2}, .3, [](v3 p) {
        D r = hypot(p.x, p.y), a = atan2(p.y, p.x); D rib = .34 * smooth(.25, .85, tri(a * 18 / (2 * PI))) * smooth(0, .6, min(p.z - 1.4, 11.6 - p.z)); D d = ext2((r - 4.55 - rib) * .85, p.z, 0, 14, .35, .8); D R = 4.4 - (clamp(p.z, 13, 23) - 14) * .20; D k = tri(p.z / 1.8 + .1); R -= .55 * smooth(.45, .75, k) * smooth(14.6, 15.2, p.z);
        D e = ext2((r - R) * .8, p.z, 12, 23, .1, .4); return Sr(min(d, e), max(r - 1.9, 22 - p.z), .15); }, .06);
}
// ---------------------------------------------------------------- 28BYJ-48: фланец z = 0, вал (0, 8), синяя крышка — к −Y
static void motor() {
    part("can", "bright", {-21.6, -15.2, -19.1}, {21.6, 15.2, 1.6}, .5, [](v3 p) {
        D r = hypot(p.x, p.y); D d = ext2(r - 14, p.z, -19, -1.0, .8, .10);
        D z = p.z; D lid = ext2(r - 13.8, z, -1.6, 0, .02, .42); v2 q{fabs(p.x), p.y}; D e = slot2(q, {0, 0}, {17.5, 0}, 3.5); D er = ext(max(e, 2.1 - hypot(q.x - 17.5, q.y)), fabs(z + .4) - .4, .10); d = min(d, min(lid, er));
        for (int i = 0; i < 6; i++) { v2 a = rot({p.x, p.y}, 20 + 60 * i); D t = box({a.x - 13.75, a.y, z + .72}, {.50, 1.5, .34}, .12); D n = max(box2({a.x - 14.0, fabs(a.y) - 1.85}, .7, .33), fabs(z + .75) - .42); d = min(Sr(d, n, .05), t); }
        for (v2 c : {v2{5.6, 2.2}, v2{-5.6, 2.2}, v2{0, -5.6}}) { D h = hypot(p.x - c.x, p.y - c.y); D rv = min(ext2(h - 1.3, z, -.2, .16, .01, .10), ext2(h - .72, z, -.2, .42, .01, .16)); d = Ur(d, rv, .06); d = Sr(d, len(v3{p.x - c.x, p.y - c.y, z - .62}) - .42, .04); }
        D h = hypot(p.x, p.y - 8); D bs = ext2(h - 4.5, z, -.2, 1.5, .01, .45); d = Ur(d, bs, .12); d = Sr(d, max(h - 3.25, 1.18 - z), .05); return d; }, .07);
    part("bush", "777a7e", {-3.4, 4.6, .8}, {3.4, 11.4, 1.6}, .25, [](v3 p) { D h = hypot(p.x, p.y - 8); return Sr(ext(h - 3.22, fabs(p.z - 1.1) - .33, .06), h - 2.56, .04); }, .05);
    part("shaft", "brass2", {-2.7, 5.3, .9}, {2.7, 10.7, 10.1}, .3, [](v3 p) { D h = hypot(p.x, p.y - 8); D d = ext2(h - 2.5, p.z, 1.0, 10.0, .02, .32); D f = max(1.5 - fabs(p.x), 3.95 - p.z); d = Sr(d, f, .06); return Sr(d, len(v3{p.x, p.y - 8, p.z - 10.35}) - .62, .05); }, .05);
    part("cover", "1f62c4", {-8, -17.8, -16.7}, {8, -9, -.6}, .4, [](v3 p) {
        D c = box({p.x, p.y + 13.6, p.z + 8.65}, {7.3, 3.4, 7.85}, .55); c = Ir(c, -(p.y + 16.3) * .951 - (p.z + 16.6) * .309, .3); c = min(c, box({p.x, p.y + 16.9, p.z + 7.6}, {6.6, .6, 4.8}, .3)); D cl = box({fabs(p.x) - 7.2, p.y + 13.7, p.z + 8.5}, {.40, 1.7, 4.5}, .15); c = min(c, cl); c = Sr(c, box({fabs(p.x) - 7.7, p.y + 13.7, p.z + 8.5}, {.35, .9, 2.4}, .1), .05);
        for (int i = 0; i < 4; i++) c = Sr(c, max(slot2({p.x - (i - 1.5) * 1.8, p.z}, {0, -2.95}, {0, 0}, .62), p.y + 15.4), .08); return Sr(c, max(hypot(p.x, p.y) - 14.02, -p.z - 17.5), .02); }, .08);
    quad("label", "m-motor.png?r=.42&coat=.3,.15", {0, 0, -19.03}, 25.6, 25.6, 0, true);
}
// ---------------------------------------------------------------- винты: верх головки +Z, стержень вниз; z = 0 — опорная плоскость (у потайных — верх головки)
static D sock(v3 q, D af, D h, D top) {                                          // шестигранное гнездо: призма, конус от сверла на дне, заходная фаска
    D a = ngon2({q.x, q.y}, 6, af / 2), r = hypot(q.x, q.y), zb = top - h; D s = max(a, zb - q.z); s = min(s, max((r - af * .47 - (q.z - zb) * 2) * .447, q.z - zb - .02)); return min(s, (r - af * .60 - (q.z - top)) * .7071); }
static void s_cap(D d, D L, D dk, D k, D af, D pt) {
    part("s", BX, {-dk / 2 - .1, -dk / 2 - .1, -L - .1}, {dk / 2 + .1, dk / 2 + .1, k + .1}, dk > 7 ? .35 : .25, [=](v3 p) { D r = hypot(p.x, p.y), a = atan2(p.y, p.x); int n = (int)std::round(PI * dk / .56); D kn = .10 * (1 - tri(a * n / (2 * PI))) * smooth(0, .3, min(p.z - k * .10, k - .45 - p.z)); D h = ext2((r - dk / 2 + kn) * .9, p.z, 0, k, .12, .30); h = Sr(h, sock(p, af, k * .58, k), .04); D b = rod(p, d, pt, -L, .1, .28); b = min(b, max(r - d / 2, max(-d * .28 - p.z, p.z - .1))); return min(h, b); }, .045);
}
static void s_button(D d, D L, D dk, D k, D af, D pt) {
    part("s", BX, {-dk / 2 - .1, -dk / 2 - .1, -L - .1}, {dk / 2 + .1, dk / 2 + .1, k + .1}, .3, [=](v3 p) { D r = hypot(p.x, p.y), Rs = (dk * dk / 4 + k * k) / (2 * k); D h = Ir(max(r - dk / 2, len(v3{p.x, p.y, p.z + Rs - k}) - Rs), max(-p.z, p.z - k * .955), .10); h = Sr(h, sock(p, af, k * .62, k), .04); D b = rod(p, d, pt, -L, .1, .28); b = min(b, max(r - d / 2, max(-d * .2 - p.z, p.z - .1))); return min(h, b); }, .045);
}
static void s_csk(D d, D L, D dk, D af, D pt) {
    D k = (dk - d) / 2; part("s", BX, {-dk / 2 - .1, -dk / 2 - .1, -L - .1}, {dk / 2 + .1, dk / 2 + .1, .1}, .25, [=](v3 p) { D r = hypot(p.x, p.y); D h = Ir(max(p.z, r - dk / 2), (r - dk / 2 - .12 - p.z) * .7071, .05); h = max(h, -k - .2 - p.z); h = Sr(h, sock(p, af, k * .72, 0), .03); return min(h, rod(p, d, pt, -L, -k + .3, .28)); }, .04);
}
static void nutm(D d, D af, D h, D pt) { D R = af * .62; part("nut", "steel", {-R, -R, -.1}, {R, R, h + .1}, .3, [=](v3 p) { D b = hexn(p, af, 0, h, .22), r = hypot(p.x, p.y); b = S(b, thread({p.x, p.y, p.z - h}, d, pt, h + 2, .32, 1)); return S(b, max((r - d / 2 - .32 + p.z) * .7071, -1 - p.z)); }, .05); }
static void washer(const char* m, D R, D r0, D h) { part("w", m, {-R - .1, -R - .1, -.1}, {R + .1, R + .1, h + .1}, .3, [=](v3 p) { D r = hypot(p.x, p.y); return ext2(max(r - R, r0 - r), p.z, 0, h, .03, min(.22, h * .28)); }, .05); }
static void strip_m4() {                                                          // сталева смужка 7 × 3 × 20 з двома різьбами M4 через 6 мм (старий варіант планки): вісь різьб — Z, z = 0…3
    part("strip", "steel", {-3.6, -10.1, -.1}, {3.6, 10.1, 3.1}, .3, [](v3 p) { D b = box({p.x, p.y, p.z - 1.5}, {3.5, 10, 1.5}, .22); b += .006 * sin(p.y * 31 + sin(p.x * 3) * 2); for (int s = -1; s < 2; s += 2) { v3 q{p.x, p.y - s * 3, p.z - 3}; D r = hypot(q.x, q.y); b = S(b, thread(q, 4, .7, 6, .32, 1)); b = S(b, max((r - 2.32 + q.z) * .7071, -1 - q.z)); } return b; }, .05);
}
static void insert_m3() {                                                        // z = 0…5,7: два пояска косой накатки в разные стороны
    part("ins", "brass2", {-2.5, -2.5, -.1}, {2.5, 2.5, 5.8}, .25, [](v3 p) { D r = hypot(p.x, p.y), a = atan2(p.y, p.x); D d = ext(r - 2.02, fabs(p.z - 2.85) - 2.85, .12); for (int i = 0; i < 2; i++) { D z = p.z - (i ? 4.35 : 1.4), t = tri(a * 20 / (2 * PI) + (i ? -1 : 1) * z * .20); D e = ext((r - 2.30 + .26 * (1 - t)) * .8, fabs(z) - 1.05, .16); d = min(d, e); } d = S(d, thread({p.x, p.y, p.z - 5.7}, 3, .5, 7, .3, 1)); return S(d, max((r - 1.8 + p.z) * .7071, -1 - p.z)); }, .04);
}
static void splice() { part("s", "141416", {-1.4, -1.4, -.6}, {1.4, 1.4, 9.6}, .2, [](v3 p) { D r = hypot(p.x, p.y); D R = 1.13 + .06 * sin(p.z * 2.1) * exp(-sq((p.z - 4.5) / 3)) - .22 * smooth(1.2, 0, p.z) - .22 * smooth(7.8, 9, p.z); return ext((r - R) * .9, fabs(p.z - 4.5) - 4.9, .1); }, .06); }
static void tape() { part("t", "e9e9e4", {-.2, -.2, -.1}, {22.2, 17.2, 1.1}, .5, [](v3 p) { return box({p.x - 11, p.y - 8.5, p.z - .5}, {11 + .05 * sin(p.y * 3) , 8.5 + .05 * sin(p.x * 2.6), .5}, .12); }, .1); }
int main(int n, char** a) {
    str m = n > 1 ? a[1] : ""; if (n < 3) { fprintf(stderr, "hardware <имя> файл.fzm\n"); return 1; }
    if (m == "gx12_socket") gx12_socket(); else if (m == "gx12_nut") gx12_nut(); else if (m == "gx12_plug") gx12_plug(); else if (m == "dc_jack") dc_jack(); else if (m == "dc_nut") dc_nut(); else if (m == "dc_plug") dc_plug(); else if (m == "motor") motor(); else if (m == "splice") splice(); else if (m == "tape") tape();
    else if (m == "m3x6_btn") s_button(3, 6, 5.7, 1.65, 2, .5); else if (m == "m3x8_csk") s_csk(3, 8, 6, 2, .5); else if (m == "m3x25_csk") s_csk(3, 25, 6, 2, .5); else if (m == "m3x6_cap") s_cap(3, 6, 5.5, 3, 2.5, .5); else if (m == "m3x8_cap") s_cap(3, 8, 5.5, 3, 2.5, .5); else if (m == "m3x16_csk") s_csk(3, 16, 6, 2, .5); else if (m == "m3x16_cap") s_cap(3, 16, 5.5, 3, 2.5, .5);
    else if (m == "m4x10_csk") s_csk(4, 10, 8, 2.5, .7); else if (m == "m4x20_cap") s_cap(4, 20, 7, 4, 3, .7); else if (m == "m5x45_cap") s_cap(5, 45, 8.5, 5, 4, .8); else if (m == "q20_low") s_button(6.35, 12.7, 11.4, 3.3, 4, 1.27); else if (m == "q20_cap") s_cap(6.35, 12.7, 9.5, 6.35, 4.8, 1.27);
    else if (m == "nut_m4") nutm(4, 7, 3.2, .7); else if (m == "nut_m5") nutm(5, 8, 4.0, .8); else if (m == "nut_q") nutm(6.35, 11.1, 5.5, 1.27); else if (m == "washer_m6") washer("steel", 6, 3.2, 1.6); else if (m == "washer_m4") washer("steel", 4.5, 2.15, .8); else if (m == "washer_rub") washer("19191a", 12, 3.3, 1.0); else if (m == "insert_m3") insert_m3(); else if (m == "strip_m4") strip_m4();
    else { fprintf(stderr, "нет модели %s\n", m.c_str()); return 1; }
    save(a[2]);
}
