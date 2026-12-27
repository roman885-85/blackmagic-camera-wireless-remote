// Модуль моста: плата LCDwiki E32R28T с экраном, радиомодуль nRF24L01+ mini, вилки 1,25 мм. Размеры — чертёж и 3D-модель изготовителя платы.
// Оси платы: x — от края с антенной (0) к USB-C (86), y — от края P3/P4 (0) к краю microSD (50), z = 0 — плоскость деталей, экран — вниз (до −5,6).
// Запуск: bridge <board|smd|radio|plug> файл.fzm
#include "sdf.h"
static D rep(D x, int n, D p) { D k = clamp(std::round(x / p + (n - 1) / 2.), 0, n - 1); return x - (k - (n - 1) / 2.) * p; }   // к ближайшему из n с шагом p вокруг нуля
// выводы «крыло чайки»: вдоль x, n на сторону; W — корпус, sp — до конца вывода, h — высота выхода
static D leadp(D y, D z, D W, D sp, D h, D th) { v2 r{y, z}; D f = min(.62, (sp - W / 2) * .5), t2 = th / 2; return min(slot2(r, {W / 2 - .3, h}, {W / 2 + .16, h}, t2), min(slot2(r, {W / 2 + .16, h}, {sp - f, t2 + .02}, t2), slot2(r, {sp - f, t2 + .02}, {sp, t2 + .02}, t2))); }
static D leads(v3 q, int n, D p, D W, D sp, D h, D w, D th = .18) { D x = rep(q.x, n, p), y = fabs(q.y); D d = ext(leadp(y, q.z, W, sp, h, th), fabs(x) - w / 2, .03); D s = box({x, y - sp + .2, q.z - .03}, {w / 2 + .10, .52, .05}, .045); return Ur(d, s, .12); }
static D pkg(v3 q, D L, D W, D H, D z0 = .1) { D m = z0 + (H - z0) * .5, a = fabs(q.z - m), t = .13, c = .9916; return Ir(Ir((fabs(q.x) - L / 2 + a * t) * c, (fabs(q.y) - W / 2 + a * t) * c, .08), max(z0 - q.z, q.z - H), .05); }
static D dimple(v3 q, v2 c, D r, D H) { return max(hypot(q.x - c.x, q.y - c.y) - r, H - .06 - q.z); }
static v3 bx(D l, D w, D z0, D z1) { return {l / 2, w / 2, (z1 - z0) / 2}; }

static void chip(const std::string& n, D L, D W, D H, D t, D px, D psx, D psy, bool res) {
    auto tin = [=](v3 q) { D x = fabs(q.x); D T = box({x - L / 2 + t / 2, q.y, q.z - H / 2}, {t / 2 + .012, W / 2 + .012, H / 2 + .012}, .05); D P = box({x - px, q.y, q.z - .03}, {psx / 2 - .02, psy / 2 - .02, .04}, .03); return Ur(T, P, min(.34, H * .7)); };
    v3 lo{-px - psx / 2 - .1, -max(W, psy) / 2 - .1, -.05}, hi{px + psx / 2 + .1, max(W, psy) / 2 + .1, H + .1};
    part((n + ".tin").c_str(), "tin", lo, hi, .12, tin, .03);
    part((n + ".body").c_str(), res ? "alumina" : "mlcc", lo, hi, .12, [=](v3 q) { return box({q.x, q.y, q.z - H / 2 - .01}, {L / 2 - t + .05, W / 2 - .01, H / 2 - .02}, res ? .01 : .05); }, .03);
    if (res) part((n + ".top").c_str(), "respaste", lo, hi, .12, [=](v3 q) { return box({q.x, q.y, q.z - H + .005}, {L / 2 - t - .02, W / 2 - .03, .022}, .015); }, .02);
}
static void ic(const char* n, int k, D p, D L, D W, D H, D sp, D w) {
    std::string s = n; v3 lo{-L / 2 - .3, -sp - .8, -.05}, hi{L / 2 + .3, sp + .8, H + .1};
    part((s + ".body").c_str(), "epoxy", lo, hi, .25, [=](v3 q) { return Sr(pkg(q, L, W, H), dimple(q, {-L / 2 + .75, -W / 2 + .75}, .34, H), .02); }, .05); part((s + ".tin").c_str(), "tin", lo, hi, .2, [=](v3 q) { return leads(q, k, p, W, sp, H * .5, w); }, .05);
}
static void smd() {
    chip("R06", 1.6, .82, .45, .30, .85, .95, .95, true); chip("C06", 1.6, .85, .80, .30, .85, .95, .95, false); chip("C08", 2.0, 1.25, 1.0, .40, 1.05, 1.15, 1.4, false);
    ic("SOP8", 4, 1.27, 4.9, 3.9, 1.55, 3.02, .42); ic("SOP16", 8, 1.27, 9.9, 3.9, 1.57, 3.02, .42); ic("SSOP16", 8, .65, 4.98, 4.4, 1.1, 3.2, .24);
    v3 lo{-1.8, -2.2, -.05}, hi{1.8, 2.2, 1.3};
    for (int five = 0; five < 2; five++) { std::string s = five ? "SOT5" : "SOT3"; part((s + ".body").c_str(), "epoxy", lo, hi, .2, [=](v3 q) { return pkg(q, 2.9, five ? 1.6 : 1.3, 1.1); }, .05);
        part((s + ".tin").c_str(), "tin", lo, hi, .2, [=](v3 q) { D W = five ? 1.6 : 1.3, a = min(fabs(q.x - .95), fabs(q.x + .95)), b = fabs(q.x), x = q.y < 0 ? (five ? min(a, b) : a) : (five ? a : b), y = fabs(q.y), w = five ? .2 : .2; D d = ext(leadp(y, q.z, W, 1.4, .55, .15), x - w, .03), g = box({x, y - 1.25, q.z - .03}, {w + .1, .42, .05}, .045); return Ur(d, g, .1); }, .05); }
    part("SOD.body", "epoxy", lo, hi, .2, [](v3 q) { return pkg(q, 2.7, 1.6, 1.12); }, .05); part("SOD.band", "band", lo, hi, .15, [](v3 q) { return box({q.x + .95, q.y, q.z - 1.115}, {.16, .70, .012}, .008); }, .03);
    part("SOD.tin", "tin", lo, hi, .2, [](v3 q) { D x = fabs(q.x); D d = ext(leadp(x, q.z, 2.7, 1.85, .5, .16), fabs(q.y) - .3, .03), g = box({x - 1.7, q.y, q.z - .03}, {.5, .5, .05}, .045); return Ur(d, g, .12); }, .05);
    v3 l2{-2.8, -2.9, -.05}, h2{2.8, 2.9, 1.8};
    part("LED.body", "ledwhite", l2, h2, .3, [](v3 q) { D b = Ir(cbox2({q.x, q.y}, 2.5, 2.5, .15), max(.12 - q.z, q.z - 1.6), .08); D c = max(q.x + q.y - 0 > 0 ? -1e9 : (-q.x - q.y - 4.55) * .707, 1.35 - q.z); (void)c; b = S(b, max(hypot(q.x, q.y) - 2.02 - (q.z - .8) * .28, .75 - q.z)); return S(b, max((-q.x - q.y) * -1 - 0 > 1e9 ? 1e9 : (4.62 - (-q.x - q.y)) * .707, 1.2 - q.z)); }, .06);
    part("LED.frame", "tin", l2, h2, .25, [](v3 q) { D a = 1e9; for (int i = -1; i < 2; i++) a = min(a, box2({q.x - i * 1.25, q.y - .85}, .5, .75)), a = min(a, box2({q.x - i * 1.25, q.y + 1.05}, .5, .55)); a = max(a, hypot(q.x, q.y) - 2.1); D d = max(a, max(.6 - q.z, q.z - .78)); D x = rep(q.x, 3, 1.65), y = fabs(q.y); return min(d, min(ext(leadp(y, q.z, 5.0, 2.72, .7, .15), fabs(x) - .45, .03), box({x, y - 2.5, q.z - .03}, {.52, .5, .05}, .045))); }, .06);
    part("LED.dies", "die", l2, h2, .1, [](v3 q) { return box({rep(q.x, 3, 1.25), q.y - .45, q.z - .83}, {.13, .13, .05}, .01); }, .03);
    part("LED.sil", "silicone", l2, h2, .25, [](v3 q) { return max(hypot(q.x, q.y) - 2.18, max(1.42 - q.z, q.z - 1.52 + .02 * cos(q.x))); }, .1);
    v3 l3{-2, -3.3, -.05}, h3{2, 3.3, 2.7};
    part("TACT.base", "blackpl", l3, h3, .25, [](v3 q) { return box({q.x, q.y, q.z - .22}, {1.55, 2.05, .20}, .05); }, .06);
    part("TACT.cover", "can", l3, h3, .25, [](v3 q) { D b = Ir(cbox2({q.x, q.y}, 1.6, 2.1, .25), max(.36 - q.z, q.z - 1.7), .18); D st = rbox2({q.x, q.y}, 1.12, 1.56, .72); b = S(b, max(st, 1.3 - q.z)); for (int i = -1; i < 2; i += 2) for (int j = -1; j < 2; j += 2) b = min(b, cyl({q.x - i * 1.22, q.y - j * 1.72, q.z}, .22, 1.6, 1.78, .06)); return b; }, .06);
    part("TACT.stem", "stem", l3, h3, .25, [](v3 q) { return ext2(rbox2({q.x, q.y}, 1.06, 1.5, .68), q.z, 1.0, 2.5, .02, .16); }, .06);
    part("TACT.tin", "tin", l3, h3, .2, [](v3 q) { v3 a{fabs(q.x) - 1.1, fabs(q.y), q.z}; D l = box({a.x, a.y - 2.2, a.z - .13}, {.33, .45, .1}, .04), p = box({a.x, a.y - 2.45, a.z - .03}, {.40, .62, .045}, .04); return Ur(l, p, .12); }, .05);
}

static D pcbOut(v2 p) { static Poly P({{0, 0}, {86, 0}, {86, 50}, {0, 50}, {0, 35.7}, {6.7, 35.7}, {6.7, 15.7}, {0, 15.7}}, std::vector<D>{3.5, 3.5, 3.5, 3.5, 1.0, .5, .5, 1.0}); return P(p); }
static D holes4(v2 p) { return hypot(fabs(p.x - 43) - 39, fabs(p.y - 25) - 21); }
// розетка 1,25 мм «набок»: a — вдоль контактов от середины, b — внутрь платы от лицевой плоскости, z — вверх
static void side(const char* n, D cx, D y0, int s, int k) {
    D W = 3.0 + 1.25 * (k - 1); auto L = [=](v3 p) { return v3{s * (p.x - cx), s * (p.y - y0), p.z}; }; D e = W / 2 + 1.9; v3 a{cx - e, s > 0 ? y0 - .2 : y0 - 5.6, -.05}, b{cx + e, s > 0 ? y0 + 5.6 : y0 + .2, 3.6}; std::string m = n;
    part((m + ".shell").c_str(), "nylon", a, b, .3, [=](v3 p) { v3 q = L(p); D x = fabs(q.x); D o = box({q.x, q.y - 2.1, q.z - 1.75}, {W / 2, 2.1, 1.65}, .10); D c = max(rbox2({q.x, q.z - 1.72}, W / 2 - .55, 1.12, .12), q.y - 3.45); o = Sr(o, c, .06);
        o = S(o, max(fabs(x - (k > 2 ? 1.55 : .75)) - .22, max(q.y - 1.7, 1.7 - q.z)));                                    // прорези сверху под рёбра вилки
        o = S(o, max(fabs(x - (k > 2 ? .95 : .3)) - .42, max(q.y - 1.6, q.z - 1.2)));                                    // окна снизу
        o = S(o, max(fabs(x - W / 2) - .16, max(fabs(q.y - 1.55) - .75, 1.95 - q.z)));                                     // выемки под боковые лапки
        return S(o, max(fabs(x - W / 2 + .25) - .4, max(q.y - .28, fabs(q.z - 1.72) - .7))); }, .06);
    part((m + ".pins").c_str(), "tin", a, b, .2, [=](v3 p) { v3 q = L(p); D x = rep(q.x, k, 1.25); D pin = box({x, q.y - 2.6, q.z - 1.55}, {.16, 1.7, .16}, .05); D tl = ext(min(slot2({q.y, q.z}, {4.1, 1.55}, {4.42, 1.40}, .1), min(slot2({q.y, q.z}, {4.42, 1.40}, {4.62, .14}, .1), slot2({q.y, q.z}, {4.62, .14}, {5.1, .12}, .1))), fabs(x) - .16, .03); D g = box({x, q.y - 4.95, q.z - .03}, {.26, .55, .05}, .045); return min(pin, Ur(tl, g, .12)); }, .05);
    part((m + ".nails").c_str(), "tin", a, b, .25, [=](v3 p) { v3 q = L(p); D x = fabs(q.x) - W / 2; D f = box({x - .82, q.y - 1.8, q.z - .14}, {.80, 1.30, .11}, .06), v = box({x - .09, q.y - 1.8, q.z - .95}, {.11, 1.15, .92}, .05), h = box({x - .0, q.y - 1.55, q.z - 1.9}, {.2, .62, .10}, .05); D g = box({x - .85, q.y - 2.0, q.z - .02}, {.98, 1.52, .05}, .045); return min(Ur(min(f, v), g, .16), h); }, .06);
}
static void board() {
    part("pcb", "pcb", {0, 0, -1.6}, {86, 50, 0}, .7, [](v3 p) { D d = pcbOut({p.x, p.y}); d = max(d, 1.6 - holes4({p.x, p.y})); return ext(d, fabs(p.z + .8) - .8, .05); }, .06);
    part("pth", "tin", {1, 1, -1.7}, {85, 49, .1}, .25, [](v3 p) { D r = holes4({p.x, p.y}); return max(max(r - 1.63, 1.57 - r), fabs(p.z + .8) - .82); }, .08);
    part("foam", "foam", {9, 1, -2.1}, {68, 49, -1.6}, .5, [](v3 p) { return box({p.x - 38.78, fabs(p.y - 25) - 18.8, p.z + 1.85}, {29, 5, .25}, .03); }, .12);
    part("lcd.frame", "lcdframe", {8, -.1, -4.5}, {78, 50.1, -2}, .5, [](v3 p) { D d = box({p.x - 43, p.y - 25, p.z + 2.68}, {34.6, 25, .60}, .12); return S(d, box({fabs(p.x - 43) - 20, fabs(p.y - 25) - 25, p.z + 2.68}, {4, .12, .28}, .02)); }, .08);
    part("lcd.cell", "lcdcell", {8, -.1, -4.5}, {78, 50.1, -2}, .5, [](v3 p) { D a = box({p.x - 43, p.y - 25, p.z + 3.84}, {34.35, 24.75, .56}, .03); return a; }, .08);
    auto glass = [](v3 p) { return Ic(rbox2({p.x - 43, p.y - 25.05}, 34.4, 24.85, .35), fabs(p.z + 5) - .6, .12); }; part("touch", "touch", {8, 0, -5.7}, {78, 50.1, -4.3}, .5, glass, .08);
    decal("screen", "screen.png?emit=1.15&r=.10&coat=1,.03", {40.1, 25, -6}, {1, 0, 0}, {0, 0, -1}, 57.6, 43.2, glass, 2, 2, .006);
    // ---- ESP32-WROOM-32E
    auto cast = [](v3 p) { D a = hypot(rep(p.x - 16.085, 14, 1.27), fabs(p.y - 25.7) - 9), b = hypot(p.x - 25.8, rep(p.y - 25.685, 10, 1.27)); return min(a, b); };
    part("esp.pcb", "esp-pcb", {.2, 16, 0}, {26, 35, .9}, .4, [=](v3 p) { return ext(max(box2({p.x - 13.05, p.y - 25.7}, 12.75, 9), .26 - cast(p)), fabs(p.z - .46) - .40, .03); }, .06);
    part("esp.tin", "tin", {.2, 15.6, -.05}, {27, 35.8, .95}, .2, [=](v3 p) { D k = cast(p); D sh = max(max(k - .29, .23 - k), fabs(p.z - .47) - .41); D x = rep(p.x - 16.085, 14, 1.27), y = fabs(p.y - 25.7) - 9; D b1 = max(sqrt(sq(x / .40) + sq((y - .08) / .52) + sq(p.z / .52)) - 1, -p.z) * .38; D u = p.x - 25.8, v = rep(p.y - 25.685, 10, 1.27); D b2 = max(sqrt(sq(v / .40) + sq((u - .08) / .52) + sq(p.z / .52)) - 1, -p.z) * .38; return min(sh, smin(min(b1, b2), 1e6, .1)); }, .05);
    auto can = [](v3 p) { v2 q{p.x - 15.95, p.y - 25.7}; D d = ext2(rbox2(q, 8.8, 7.9, .55), p.z, .88, 3.2, .02, .32); D g = max(fabs(fabs(q.x) - 8.25) - .035, 7.4 - fabs(q.y)); d = S(d, max(g, 2.6 - p.z > 0 ? -1 : p.z - 2.6)); d = S(d, max(hypot(q.x - 7.2, q.y + 6.2) - .32, 3.05 - p.z)); return d; };
    part("esp.can", "can", {7, 17.6, .8}, {25, 33.8, 3.3}, .4, can, .07); decal("esp.mark", "m-esp.png?r=.55&m=.4", {15.2, 25.6, 4}, {0, 1, 0}, {0, 0, 1}, 11.0, 10.6, can, 4, 4, .008);
    side("P4", 18.235, .51, 1, 4); side("P3", 34.465, .51, 1, 4); side("UART", 51.265, 49.5, -1, 4); side("BAT", 62.275, 46.92, -1, 2);
    // ---- SPEAKER: вертикальная розетка на 2
    v3 a{45.5, .4, -.05}, b{54, 6, 4.8}; D sx = 49.635, sy = 2.59;
    part("SPK.shell", "nylon", a, b, .3, [=](v3 p) { v2 q{p.x - sx, p.y - sy}; D o = ext(rbox2(q, 2.12, 1.8, .15), fabs(p.z - 2.4) - 2.3, .10); o = Sr(o, max(rbox2(q, 1.55, 1.25, .1), 1.1 - p.z), .06); o = S(o, max(fabs(q.x) - .5, max(q.y + 1.2, 2.2 - p.z))); return S(o, max(fabs(fabs(q.x) - 2.0) - .2, max(fabs(q.y) - .6, 1.6 - p.z))); }, .06);
    part("SPK.pins", "tin", a, b, .2, [=](v3 p) { D x = rep(p.x - sx, 2, 1.25), y = p.y - sy; D n = box({x, y, p.z - 2.4}, {.16, .16, 1.45}, .05); D t = box({x, y - 2.1, p.z - .13}, {.16, .65, .10}, .04), g = box({x, y - 2.35, p.z - .03}, {.26, .55, .05}, .045), f = box({fabs(p.x - sx) - 2.95, y, p.z - .14}, {.85, 1.2, .11}, .05), v = box({fabs(p.x - sx) - 2.22, y, p.z - .95}, {.11, 1.0, .92}, .05), g2 = box({fabs(p.x - sx) - 3.1, y, p.z - .03}, {.9, 1.42, .05}, .045); return min(n, min(Ur(t, g, .1), Ur(min(f, v), g2, .15))); }, .06);
    // ---- microSD
    v3 c{28, 31.4, -.05}, d{43.6, 48, 2.0};
    part("sd.can", "steel", c, d, .35, [](v3 p) { D o = box({p.x - 35.8, p.y - 40.05, p.z - .92}, {7.18, 7.43, .93}, .16), i = box({p.x - 35.8, p.y - 40.4, p.z - .80}, {7.03, 7.5, .90}, .10); D s = S(o, i); v2 q{p.x, p.y};
        D c1 = max(rbox2({q.x - 29.6, q.y - 40.7}, 1.4, 3.5, .3), 1.0 - p.z); D tg = max(min(box2({q.x - 29.9, q.y - 42.4}, .38, 1.95), rbox2({q.x - 29.9, q.y - 40.2}, .62, .45, .15)), -1e9); s = S(s, max(c1, -tg)); s = S(s, max(box2({q.x - 28.4, q.y - 45.8}, .42, 1.6), 1.0 - p.z));
        D c2 = max(box2({q.x - 32.45, q.y - 36.5}, .55, 2.4), -box2({q.x - 32.15, q.y - 36.5}, .40, 2.1)); s = S(s, max(c2, 1.0 - p.z)); s = S(s, max(rbox2({q.x - 42.4, q.y - 37.0}, .75, 2.4, .2), 1.0 - p.z));
        s = S(s, max(len(v2{(q.x - 35.8) / 9., (q.y - 50.0) / 2.9}) - 1, 1.0 - p.z) * 2.0);                                                              // дуга у входа карты
        D em = min(rbox2({q.x - 33.8, q.y - 42.6}, .55, 1.05, .3), rbox2({q.x - 40.3, q.y - 42.6}, .55, 1.05, .3)); em = min(em, min(rbox2({q.x - 34.7, q.y - 35.6}, .5, .5, .25), rbox2({q.x - 40.3, q.y - 35.6}, .5, .5, .25))); return smin(s, max(em + .12, fabs(p.z - 1.85) - .07), .10); }, .07);
    part("sd.pl", "blackpl", c, d, .4, [](v3 p) { D b = box({p.x - 35.8, p.y - 39.6, p.z - .55}, {6.9, 6.9, .50}, .05); return S(b, max(box2({p.x - 36.3, p.y - 41}, 5.4, 5.0), .55 - p.z)); }, .1);
    part("sd.tin", "tin", c, d, .2, [](v3 p) { D x = clamp(std::round((p.x - 33.6) / 1.1), 0, 8) * 1.1 + 33.6; D l = box({p.x - x, p.y - 32.45, p.z - .12}, {.2, .75, .09}, .04), g = box({p.x - x, p.y - 32.3, p.z - .02}, {.32, .62, .05}, .045); D r = Ur(l, g, .1); for (v2 k : {v2{28.55, 33.4}, v2{28.35, 43.0}, v2{43.45, 33.4}, v2{43.45, 43.0}}) r = min(r, Ur(box({p.x - k.x, p.y - k.y, p.z - .3}, {.25, .55, .32}, .06), box({p.x - k.x, p.y - k.y, p.z - .02}, {.62, .78, .06}, .05), .25)); return r; }, .06);
    // ---- USB-C
    v3 e{77.9, 19.6, -1.2}, f{86.5, 30.4, 3.4}; auto st = [](v3 p, D g) { return rbox2({p.y - 25, p.z - 1.67}, 4.47 - g, 1.58 - g, 1.56 - g); };
    part("usb.shell", "nickel", e, f, .3, [=](v3 p) { D o = Ir(st(p, 0), max(78.9 - p.x, p.x - 86.37), .07); D i = max(st(p, .30), 80.2 - p.x); D s = Sr(o, i, .06); s = S(s, max(fabs(fabs(p.y - 25) - 1.95) - .55, max(p.x - 79.3, 2.6 - p.z))); s = S(s, max(fabs(p.y - 25) - .02, max(1.5 - p.z > 0 ? -1. : p.z - 1.5, 79 - p.x)));
        for (int j = -1; j < 2; j += 2) for (D x : {79.6, 83.8}) s = min(s, box({p.x - x, p.y - 25 - j * 4.42, p.z - .15}, {x < 81 ? .75 : .6, .15, 1.05}, .06)); return s; }, .06);
    part("usb.core", "blackpl", e, f, .3, [=](v3 p) { D b = max(st(p, .32), max(79.1 - p.x, p.x - 80.8)); D t = Ir(rbox2({p.y - 25, p.z - 1.67}, 3.34, .35, .2), p.x - 85.3, .1); return min(b, max(t, 79 - p.x)); }, .07);
    part("usb.gold", "gold", e, f, .15, [](v3 p) { D y = rep(p.y - 25, 12, .5); return box({p.x - 83.2, y, fabs(p.z - 1.67) - .35}, {1.9, .125, .03}, .015); }, .05);
    part("usb.tin", "tin", e, f, .15, [](v3 p) { D y = rep(p.y - 25, 12, .5); D l = box({p.x - 78.75, y, p.z - .10}, {.5, .10, .08}, .03), g = box({p.x - 78.6, y, p.z - .02}, {.6, .13, .04}, .03); D r = Ur(l, g, .06); for (int j = -1; j < 2; j += 2) for (D x : {79.6, 83.8}) { v3 q{p.x - x, p.y - 25 - j * 4.42, p.z}; D m = x < 81 ? 1.0 : .85; r = min(r, max(sqrt(sq(q.x / m) + sq(q.y / .52) + sq(q.z / .55)) - 1, -q.z) * .45); r = min(r, max(sqrt(sq(q.x / m) + sq(q.y / .52) + sq((q.z + 1.6) / .5)) - 1, q.z + 1.6) * .45); } return r; }, .05);
}
// радиомодуль 12 × 18 × 1: контакты y = 0, антенна вверху, детали на +z
#include "radio.h"
// вилка 1,25 мм на 4 контакта: b = 0 — передняя грань (входит в розетку), провода уходят в −b… здесь −y; середина по высоте z = 0
static void plug() {
    v3 lo{-3.2, -5.6, -1.4}, hi{3.2, .1, 1.4};
    part("body", "nylon", lo, hi, .3, [](v3 p) { D x = rep(p.x, 4, 1.25); D b = box({p.x, p.y + 2.6, p.z}, {2.62, 2.6, 1.02}, .10); b = min(b, box({p.x, p.y + 3.9, p.z}, {2.85, 1.3, 1.12}, .12)); b = min(b, box({fabs(p.x) - 1.55, p.y + 1.6, p.z - .95}, {.18, 1.6, .22}, .05)); b = S(b, box({x, p.y + 5.0, p.z}, {.50, .9, .62}, .1)); b = S(b, box({x, p.y + 2.6, p.z + 1.0}, {.36, 1.1, .35}, .05)); return S(b, box({x, p.y, p.z}, {.22, .8, .22}, .03)); }, .06);
    part("crimp", "tin", lo, hi, .15, [](v3 p) { D x = rep(p.x, 4, 1.25); D b = box({x, p.y + 2.6, p.z + .28}, {.30, 1.5, .28}, .08); return S(b, box({x, p.y + 1.6, p.z + .28}, {.17, 1.0, .17}, .04)); }, .05);
}
int main(int n, char** a) { std::string m = a[1]; if (m == "board") board(); else if (m == "smd") smd(); else if (m == "radio") radio(); else plug(); save(a[2]); }
