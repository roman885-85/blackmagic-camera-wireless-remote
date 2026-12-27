// Модули и детали электроники FZ-1: Nano LGT8F328P Type-C, TMC2209 V985, MP1584, экран Estardyn 1,3″ с энкодером, макетка, выводные и SMD-детали.
// Оси и посадочные размеры — как у макетов real_parts.scad (на них проверены пересечения), вид — по фотографиям таких же модулей.
// Запуск: modules <имя> файл.fzm; имена — в main(). Рисунки плат и маркировка — boards.py (tex/*.png).
#include "elec.h"
#include <map>
// ---------------------------------------------------------------- прототипы: деталь строится один раз, на плату ставится сколько угодно копий; одинаковый материал сливается в одну часть
static std::map<str, std::vector<Mesh>> LIB;
static void proto(const str& k, const std::function<void()>& f) { size_t n = MODEL().size(); f(); auto& L = LIB[k]; L.assign(std::make_move_iterator(MODEL().begin() + n), std::make_move_iterator(MODEL().end())); MODEL().resize(n); }
static void put(const str& k, const str& into, v3 o, D a = 0, bool under = false) {
    auto it = LIB.find(k); if (it == LIB.end()) { fprintf(stderr, "нет прототипа %s\n", k.c_str()); exit(1); } D c = cos(a * PI / 180), s = sin(a * PI / 180);
    auto R = [&](D x, D y, D z) { v3 p{x, y, z}; if (under) p = {p.x, -p.y, -p.z}; return v3{c * p.x - s * p.y, s * p.x + c * p.y, p.z}; };
    for (auto& m : it->second) {
        str nm = into + "." + m.mat + (m.tex.size() ? "." + m.tex.substr(0, m.tex.find('.')) : ""); int q = -1; for (size_t i = 0; i < MODEL().size(); i++) if (MODEL()[i].name == nm) q = (int)i;
        if (q < 0) { MODEL().emplace_back(); q = (int)MODEL().size() - 1; MODEL()[q].name = nm; MODEL()[q].mat = m.mat; MODEL()[q].tex = m.tex; } Mesh& M = MODEL()[q]; int b = (int)M.v.size() / 3;
        for (size_t i = 0; i < m.v.size(); i += 3) { v3 p = R(m.v[i], m.v[i + 1], m.v[i + 2]) + o; M.v.insert(M.v.end(), {(float)p.x, (float)p.y, (float)p.z}); } for (int t : m.t) M.t.push_back(t + b);
        for (size_t i = 0; i < m.n.size(); i += 3) { v3 p = R(m.n[i], m.n[i + 1], m.n[i + 2]); M.n.insert(M.n.end(), {(float)p.x, (float)p.y, (float)p.z}); } M.uv.insert(M.uv.end(), m.uv.begin(), m.uv.end());
    }
}
// надпись вокруг вертикальной оси: радиус R(z), углы a0…a1 (градусы, против часовой, если смотреть сверху)
static void wrap(const str& name, const str& tex, const std::function<D(D)>& R, D z0, D z1, D a0, D a1, int nz = 24, int na = 96) {
    MODEL().emplace_back(); Mesh& M = MODEL().back(); M.name = name; M.mat = "decal"; M.tex = tex; std::vector<v3> N;
    for (int j = 0; j <= nz; j++) for (int i = 0; i <= na; i++) { D z = mix(z0, z1, (D)j / nz), a = mix(a0, a1, (D)i / na) * PI / 180, r = R(z) + .01, k = (R(z + .02) - R(z - .02)) / .04; M.v.insert(M.v.end(), {(float)(r * cos(a)), (float)(r * sin(a)), (float)z}); N.push_back(norm({cos(a), sin(a), -k})); }
    for (int j = 0; j < nz; j++) for (int i = 0; i < na; i++) { int a = j * (na + 1) + i, b = a + 1, c = a + na + 1, d = c + 1; for (int q : {a, b, d, a, d, c}) { M.t.push_back(q); M.n.insert(M.n.end(), {(float)N[q].x, (float)N[q].y, (float)N[q].z}); M.uv.insert(M.uv.end(), {(float)(q % (na + 1)) / na, (float)(q / (na + 1)) / nz}); } }
}
static void PART(const str& n, const char* m, v3 lo, v3 hi, D c, const F3& f, D e) { part(n.c_str(), m, lo, hi, c, f, e); }

// ---------------------------------------------------------------- SMD
static void smd() {
    proto("R06", [] { chip("a", 1.6, .82, .45, .30, .85, .95, .86, true); }); proto("C06", [] { chip("a", 1.6, .85, .80, .32, .85, .95, .92, false); });
    proto("R04", [] { chip("a", 1.0, .50, .35, .22, .52, .62, .58, true); }); proto("C04", [] { chip("a", 1.0, .52, .50, .24, .52, .62, .60, false); });
    proto("L06", [] { chip("a", 1.6, .80, .62, .30, .85, .95, .92, false, "ledwhite"); }); proto("C12", [] { chip("a", 3.2, 1.6, 1.4, .50, 1.62, 1.45, 1.75, false); }); proto("R12", [] { chip("a", 3.2, 1.6, .55, .46, 1.62, 1.35, 1.75, true); });
    proto("SOP8", [] { ic("a", 4, 1.27, 4.9, 3.9, 1.55, 3.02, .42); }); proto("SOP16", [] { ic("a", 8, 1.27, 9.9, 3.9, 1.57, 3.02, .42); });
    proto("Q32", [] { v3 lo{-5, -5, -.05}, hi{5, 5, 1.6};
        part("body", "epoxy", lo, hi, .3, [](v3 q) { return Sr(pkg(q, 7, 7, 1.45), dimple(q, {-2.7, -2.7}, .42, 1.45), .02); }, .06);
        part("tin", "tin", lo, hi, .2, [](v3 q) { v3 r = fabs(q.x) > fabs(q.y) ? v3{q.y, q.x, q.z} : q; return leads(r, 8, .8, 7, 4.5, .72, .34, .15); }, .05); });
    proto("QFN", [] { v3 lo{-2.8, -2.8, -.05}, hi{2.8, 2.8, 1};
        part("body", "epoxy", lo, hi, .25, [](v3 q) { D b = Ir(box2({q.x, q.y}, 2.5, 2.5), max(.02 - q.z, q.z - .85), .03); return S(b, max(hypot(q.x + 1.9, q.y - 1.9) - .25, .8 - q.z)); }, .05);
        part("tin", "tin", lo, hi, .12, [](v3 q) { D a = fabs(q.x), b = fabs(q.y), m = max(a, b), n = a > b ? q.y : q.x; return box({m - 2.6, rep(n, 7, .5), q.z - .1}, {.18, .13, .10}, .04); }, .04); });
    proto("S89", [] { v3 lo{-2.6, -2.7, -.05}, hi{2.6, 2.7, 1.7}; part("body", "epoxy", lo, hi, .25, [](v3 q) { return pkg(q, 4.5, 2.5, 1.5); }, .05);
        part("tin", "tin", lo, hi, .2, [](v3 q) { D x = rep(q.x, 3, 1.5); D a = box({x, q.y + 1.62, q.z - .2}, {.22, .62, .19}, .04), g = box({x, q.y + 1.85, q.z - .02}, {.34, .62, .05}, .045), b = box({q.x, q.y - 1.55, q.z - .2}, {.85, .62, .19}, .04), h = box({q.x, q.y - 1.7, q.z - .02}, {1.05, .80, .05}, .045); return min(Ur(a, g, .14), Ur(b, h, .16)); }, .05); });
    proto("S23", [] { v3 lo{-1.7, -2.1, -.05}, hi{1.7, 2.1, 1.3}; part("body", "epoxy", lo, hi, .2, [](v3 q) { return pkg(q, 2.9, 1.5, 1.1); }, .05);
        part("tin", "tin", lo, hi, .2, [](v3 q) { D a = min(fabs(q.x - .95), fabs(q.x + .95)), x = q.y < 0 ? a : fabs(q.x), y = fabs(q.y); D d = ext(leadp(y, q.z, 1.5, 1.4, .55, .15), x - .2, .03), g = box({x, y - 1.25, q.z - .03}, {.3, .42, .05}, .045); return Ur(d, g, .1); }, .05); });
    proto("SOD", [] { v3 lo{-2.4, -1, -.05}, hi{2.4, 1, 1.3}; part("body", "epoxy", lo, hi, .2, [](v3 q) { return pkg(q, 2.7, 1.6, 1.12); }, .05); part("band", "band", lo, hi, .15, [](v3 q) { return box({q.x + .95, q.y, q.z - 1.115}, {.16, .70, .012}, .008); }, .03);
        part("tin", "tin", lo, hi, .2, [](v3 q) { D x = fabs(q.x); D d = ext(leadp(x, q.z, 2.7, 1.85, .5, .16), fabs(q.y) - .3, .03), g = box({x - 1.7, q.y, q.z - .03}, {.5, .5, .05}, .045); return Ur(d, g, .12); }, .05); });
    // кварц 3,2 × 2,5: керамика, золотой шов, крышка
    proto("X16", [] { v3 lo{-1.8, -1.5, -.05}, hi{1.8, 1.5, 1}; part("base", "alumina", lo, hi, .25, [](v3 q) { return box({q.x, q.y, q.z - .20}, {1.6, 1.25, .19}, .03); }, .05); part("seam", "gold", lo, hi, .2, [](v3 q) { return ext(rbox2({q.x, q.y}, 1.52, 1.17, .22), fabs(q.z - .42) - .04, .02); }, .04);
        part("lid", "nickel", lo, hi, .2, [](v3 q) { return ext2(rbox2({q.x, q.y}, 1.36, 1.01, .3), q.z, .44, .78, .01, .11); }, .05); quad("m", "m-16m.png?r=.5&m=.4", {0, 0, .78}, 2.4, 1.5); });
    // кнопка сброса: рамка 2,9 × 3,8, круглый толкатель Ø1,9, выводы по концам
    proto("BTN", [] { v3 lo{-1.9, -3, -.05}, hi{1.9, 3, 2}; part("base", "blackpl", lo, hi, .25, [](v3 q) { return box({q.x, q.y, q.z - .42}, {1.36, 1.80, .40}, .05); }, .06);
        part("cover", "nickel", lo, hi, .25, [](v3 q) { D b = Ir(cbox2({q.x, q.y}, 1.45, 1.90, .32), max(.5 - q.z, q.z - 1.22), .12); return Sr(b, hypot(q.x, q.y) - 1.10, .05); }, .05); part("stem", "btnstem", lo, hi, .2, [](v3 q) { return ext2(hypot(q.x, q.y) - .98, q.z, .6, 1.62, .02, .14); }, .05);
        part("tin", "tin", lo, hi, .2, [](v3 q) { D y = fabs(q.y); D l = box({q.x, y - 2.12, q.z - .22}, {.95, .36, .2}, .06), g = box({q.x, y - 2.2, q.z - .02}, {1.1, .6, .05}, .045); return Ur(l, g, .16); }, .05); });
    // диод SMA (SS34)
    proto("SMA", [] { v3 lo{-3.4, -1.6, -.05}, hi{3.4, 1.6, 2.5}; part("body", "epoxy", lo, hi, .3, [](v3 q) { return pkg(q, 4.3, 2.65, 2.25, .12); }, .06); part("band", "band", lo, hi, .15, [](v3 q) { return box({q.x + 1.45, q.y, q.z - 2.245}, {.26, 1.10, .012}, .008); }, .04); quad("m", "m-ss34.png?r=.6", {.42, 0, 2.25}, 2.6, 1.3);
        part("tin", "tin", lo, hi, .2, [](v3 q) { D x = fabs(q.x); D v = box({x - 2.26, q.y, q.z - .62}, {.09, .72, .62}, .05), f = box({x - 1.95, q.y, q.z - .10}, {.42, .72, .09}, .04), g = box({x - 2.25, q.y, q.z - .02}, {.82, .92, .05}, .045); return Ur(min(v, f), g, .22); }, .05); });
}
// линейка k штырей вдоль x: пластик под платой, штыри вниз до z0, сверху — блестящая пайка с кончиком штыря
static void hdrs(const str& n, D cx, D cy, int k, D tp, D z0, const char* pl, D pr = .84, D ph = .62) {
    D e = k * 1.27 + .3; auto Q = [=](v3 p, D z) { return v3{rep(p.x - cx, k, 2.54), p.y - cy, p.z - z}; };
    PART(n + ".pl", pl, (v3{cx - e, cy - 1.5, -2.6}), (v3{cx + e, cy + 1.5, .1}), .3, [=](v3 p) { v3 q = Q(p, 0); return ext(cbox2({q.x, q.y}, 1.28, 1.25, .46), fabs(q.z + 1.26) - 1.24, .05); }, .07);
    PART(n + ".pin", "goldpin", (v3{cx - e, cy - .6, z0 - .1}), (v3{cx + e, cy + .6, -2.3}), .2, [=](v3 p) { return pinSq(Q(p, 0), z0, -2.4); }, .06);
    PART(n + ".top", "tin", (v3{cx - e, cy - 1.1, tp - .1}), (v3{cx + e, cy + 1.1, tp + 1.4}), .16, [=](v3 p) { v3 q = Q(p, tp); return min(max(blob(q, pr, ph, .37), -.06 - q.z), pinSq(q, -.6, 1.25, .30, .17)); }, .05);
}
// ---------------------------------------------------------------- Nano: угол платы 0,0, USB — к −x, низ платы z = 0
static void nano() {
    smd(); const D Z = 1.6;
    part("pcb", "nano-pcb", {-.1, -.1, -.1}, {43.3, 17.9, 1.7}, .6, [](v3 p) { D d = ext(rbox2({p.x - 21.6, p.y - 8.9}, 21.6, 8.9, .4), fabs(p.z - .8) - .8, .04); D x = rep(p.x - 21.59, 17, 2.54), y = fabs(p.y - 8.9) - 7.62; D h = hypot(x, y) - (fabs(p.x - 21.59) > 19 ? .75 : .5), g = hypot(p.x - 41.91, rep(p.y - 8.9, 5, 2.54)) - .5; return Sr(d, min(h, g), .03); }, .07);
    hdrs("a", 21.59, 1.28, 15, Z, -5.1, "blackpl"); hdrs("d", 21.59, 16.52, 15, Z, -5.1, "blackpl"); usbc("usb", -.9, 8.9, Z, Z);
    auto P = [&](const char* k, D x, D y, D a = 0) { put(k, "c", {x, y, Z}, a); };
    P("SOP16", 12.5, 8.6, 180); quad("m1", "m-ch340.png?r=.6", {12.6, 8.6, Z + 1.57}, 8.0, 2.9, 180); P("Q32", 23.8, 8.9, 135); quad("m2", "m-lgt.png?r=.6", {23.7, 8.9, Z + 1.45}, 5.4, 4.0, 135); P("S89", 38.2, 9.0); quad("m3", "m-reg.png?r=.6", {38.2, 9.0, Z + 1.5}, 3.4, 1.6); P("BTN", 34.2, 8.75); P("X16", 30.75, 12.9);
    P("L06", 38.6, 13.25); P("R06", 38.6, 12.1); P("L06", 12.4, 4.1); P("R06", 9.7, 4.1); for (D x : {39.9, 38.3}) P("C06", x, 4.55, 90); for (D x : {36.75, 35.6}) P("R04", x, 4.6, 90); for (D y : {10.75, 9.65, 8.55, 7.45}) P("R06", 31.25, y);
    P("C06", 33.2, 12.9, 90); P("C06", 28.3, 12.9, 90); P("C06", 18.7, 4.5, 90); for (D y : {4.25, 3.55}) P("C04", 16.4, y); P("C06", 13.9, 12.7); P("SOD", 9.7, 13.1);
}
// ---------------------------------------------------------------- TMC2209 V985: центр платы 0,0, низ z = 0; микросхема снизу, сверху — площадка теплоотвода
static void tmc() {
    smd(); const D Z = 1.6; static const v2 G[3] = {{9.1, 4.1}, {6.65, 2.65}, {9.1, 1.43}};
    part("pcb", "tmc-pcb", {-10.3, -7.8, -.1}, {10.3, 7.8, 1.7}, .5, [](v3 p) { D d = ext(rbox2({p.x, p.y}, 10.16, 7.62, .12), fabs(p.z - .8) - .8, .04); D h = hypot(rep(p.x, 8, 2.54), fabs(p.y) - 6.35) - .5; for (v2 g : G) h = min(h, hypot(p.x - g.x, p.y - g.y) - .53); return Sr(d, h, .03); }, .06);
    part("ring", "gold", {5, 0, -.05}, {10.3, 5.3, 1.65}, .12, [](v3 p) { D h = 1e9; for (v2 g : G) { D r = hypot(p.x - g.x, p.y - g.y); h = min(h, max(r - .55, .50 - r)); } return max(h, fabs(p.z - .8) - .82); }, .05);
    hdrs("y", 0, 6.35, 8, Z, -5.1, "hdryel", .86, .66); hdrs("k", 0, -6.35, 8, Z, -5.1, "blackpl", .86, .66); trim("pot", frame({7.6, -2.7, Z}, {0, 0, 1}), .86);
    auto P = [&](const char* k, D x, D y, D a = 0) { put(k, "c", {x, y, 0}, a, true); };
    P("QFN", -.5, .1); quad("m", "m-tmc.png?r=.6", {-.5, .1, -.85}, 4.2, 3.4, 0, true); P("R12", -5.6, -3.75); P("R12", 4.6, -3.75); for (D y : {-2.4, -1.2, 0.}) P("C06", 7.9, y); for (D y : {3.4, 2.1, .8}) P("C06", -5.6, y); for (D x : {-2.6, .9}) P("R06", x, 4.2); P("C06", 4.25, 3.4); P("R06", 4.25, 1.9); P("R06", -8.3, -.6, 90); P("C06", -8.3, 2.6, 90);
}
// ---------------------------------------------------------------- MP1584: угол платы 0,0, 22 × 17; вход — левый край, выход — правый
static void mp1584() {
    smd(); const D Z = 1.6; auto H = [](v2 p) { D a = 1e9; for (D x : {1.5, 20.5}) for (D y : {1.5, 4.05, 12.95, 15.5}) a = min(a, hypot(p.x - x, p.y - y)); return a; };
    part("pcb", "mp-pcb", {-.1, -.1, -.1}, {22.1, 17.1, 1.7}, .5, [=](v3 p) { return Sr(ext(rbox2({p.x - 11, p.y - 8.5}, 11, 8.5, .15), fabs(p.z - .8) - .8, .04), H({p.x, p.y}) - .5, .03); }, .06);
    part("pth", "tin", {0, 0, -.05}, {22, 17, 1.65}, .2, [=](v3 p) { D r = H({p.x, p.y}); return max(max(r - .53, .47 - r), fabs(p.z - .8) - .81); }, .06);
    part("joint", "tin", {0, 0, 1.5}, {22, 17, 2.6}, .2, [=](v3 p) { v3 q{min(fabs(p.x - 1.5), fabs(p.x - 20.5)), min(fabs(p.y - 1.5), fabs(p.y - 15.5)), p.z - Z}; return max(blob(q, 1.02, .62, .42), -.05 - q.z); }, .05);
    const v3 O{15.7, 7.7, Z};
    part("coil", "ferr", O - v3{4, 4, .1}, O + v3{4, 4, 3.4}, .35, [=](v3 p) { v3 q = p - O; D d = ext2(cbox2({q.x, q.y}, 3.35, 3.35, 1.05), q.z, .1, 3.05, .08, .22); return d; }, .08); quad("m", "m-4r7.png?r=.7", O + v3{0, 0, 3.05}, 4.8, 2.4);
    part("coil.t", "tin", O - v3{4, 4.6, .1}, O + v3{4, 4.6, 3}, .25, [=](v3 p) { v3 q = p - O; D y = fabs(q.y); D v = box({q.x, y - 3.42, q.z - .75}, {1.25, .10, .72}, .06), g = box({q.x, y - 3.5, q.z - .02}, {1.5, .62, .05}, .045); return Ur(v, g, .26); }, .06);
    auto P = [&](const char* k, D x, D y, D a = 0) { put(k, "c", {x, y, Z}, a); };
    P("SOP8", 8.2, 9.9, 180); quad("m1", "m-mp1584.png?r=.6", {8.2, 9.9, Z + 1.55}, 4.2, 2.6); P("SMA", 8.1, 3.4); trim("pot", frame({16.2, 14.35, Z}, {0, 0, 1}, {0, 1, 0}), .86); P("C12", 20.7, 8.5, 90); P("C12", 2.9, 8.5, 90);
    P("R06", 12.3, 15.0, 90); P("R06", 10.9, 15.0, 90); P("C06", 9.4, 15.0, 90); P("C06", 7.9, 15.0, 90); P("C06", 5.3, 15.0, 90); P("R06", 4.4, 5.4, 90);
}
// ---------------------------------------------------------------- экран Estardyn: центр платы 0,0, верх платы z = 0
static void oled() {
    smd(); static const v2 MHo{29.5, 14.5}; static Poly NT({{-20.4, -17.6}, {-17.5, -15.0}, {-2.8, -15.0}, {.1, -17.6}}); const D GX = -10.9, GY = -.6;
    part("pcb", "oled-pcb", {-32.4, -17.4, -1.7}, {32.4, 17.4, .1}, .7, [](v3 p) { D d = max(rbox2({p.x, p.y}, 32.25, 17.25, 2.0), -NT({p.x, p.y})); d = ext(d, fabs(p.z + .8) - .8, .04); D h = min(hypot(fabs(p.x) - MHo.x, fabs(p.y) - MHo.y) - 1.6, hypot(rep(p.x + 9.74, 9, 2.54), p.y - 15.45) - .46); return Sr(d, h, .03); }, .08);
    part("pth", "tin", {-32, -17, -1.66}, {32, 17, .06}, .3, [](v3 p) { D r = hypot(fabs(p.x) - MHo.x, fabs(p.y) - MHo.y); return max(max(r - 1.63, 1.57 - r), fabs(p.z + .8) - .82); }, .08);
    // стекло: нижняя пластина, верхняя с поляризатором, внизу — кристалл контроллера и шлейф
    auto gl = [=](v3 p) { return box({p.x - GX, p.y - GY, p.z - .98}, {17.25, 11.5, .36}, .03); }; part("foam", "blackpl", {GX - 17, GY - 11, -.05}, {GX + 17, GY + 11, .7}, .5, [=](v3 p) { return box({p.x - GX, p.y - GY, p.z - .32}, {16.6, 10.9, .32}, .02); }, .1); part("glass", "oledback", {GX - 17.4, GY - 11.6, .5}, {GX + 17.4, GY + 11.6, 1.5}, .5, gl, .08);
    part("film", "oledfilm", {GX - 17.2, GY - 7.4, 1.2}, {GX + 17.2, GY + 11.6, 2.2}, .5, [=](v3 p) { return box({p.x - GX, p.y - GY - 2.0, p.z - 1.72}, {17.05, 9.3, .40}, .04); }, .08);
    part("drv", "camgloss", {GX - 7, GY - 11, 1.2}, {GX + 7, GY - 8, 1.8}, .3, [=](v3 p) { return box({p.x - GX, p.y - GY + 9.4, p.z - 1.42}, {6.4, .72, .14}, .02); }, .06);
    part("flex", "flex", {GX - 6, -17.2, -2.3}, {GX + 6, -10, 1.8}, .3, [=](v3 p) { v2 q{p.y, p.z}; D t = .07; D a = min(slot2(q, {-11.0, 1.42}, {-14.6, 1.42}, t), min(slot2(q, {-14.6, 1.42}, {-15.75, .7}, t), min(slot2(q, {-15.75, .7}, {-15.95, -.5}, t), min(slot2(q, {-15.95, -.5}, {-15.6, -1.5}, t), min(slot2(q, {-15.6, -1.5}, {-14.7, -1.86}, t), slot2(q, {-14.7, -1.86}, {-11.0, -1.86}, t)))))); return Ir(a, fabs(p.x - GX) - 5.5, .02); }, .05);
    part("tape", "foamblk", {GX - 6, -16.4, 1.3}, {GX + 6, -10, 1.8}, .3, [=](v3 p) { v2 q{p.y, p.z}; D a = min(slot2(q, {-10.9, 1.56}, {-14.55, 1.56}, .06), slot2(q, {-14.55, 1.56}, {-15.7, .84}, .06)); return Ir(a, fabs(p.x - GX) - 4.6, .02); }, .06);
    // энкодер EC11: корпус с лапами, втулка, вал с накаткой и прорезью
    const D EX = 21.3; auto E = [=](v3 p) { return v3{p.x - EX, p.y, p.z}; };
    part("enc.pl", "blackpl", {EX - 7, -7, -.05}, {EX + 7, 7, 1.9}, .4, [=](v3 p) { v3 q = E(p); return box({q.x, q.y, q.z - .9}, {6.15, 5.6, .85}, .1); }, .1);
    part("enc.case", "encmet", {EX - 6.3, -8.6, -.05}, {EX + 6.3, 8.6, 5}, .4, [=](v3 p) { v3 q = E(p); D d = Ir(cbox2({q.x, q.y}, 6.0, 6.0, .35), max(1.55 - q.z, q.z - 4.45), .38); d = min(d, box({q.x, fabs(q.y) - 5.93, q.z - 2.6}, {1.35, .12, 1.7}, .08)); d = Ur(d, box({q.x, fabs(q.y) - 6.9, q.z - 1.0}, {1.3, 1.05, .14}, .08), .25);
        d = min(d, box({q.x, fabs(q.y) - 7.65, q.z - .55}, {1.3, .14, .52}, .08)); for (D s : {-1., 1.}) d = Sr(d, max(box2({q.x - s * 4.3, fabs(q.y) - 4.6}, .5, .35), 4.2 - q.z), .06); return Sr(d, max(hypot(q.x, q.y) - 3.75, 4.3 - q.z), .05); }, .08);
    part("enc.bush", "steel", {EX - 4.2, -4.2, 4}, {EX + 4.2, 4.2, 10.4}, .3, [=](v3 p) { v3 q = E(p); D r = hypot(q.x, q.y); D d = min(ext2(r - 3.7, q.z, 4.2, 6.2, .02, .15), ext2(r - 3.45, q.z, 5.5, 10.1, .1, .35)); return Sr(d, max(r - 3.02, 8.6 - q.z), .1); }, .07);
    part("enc.shaft", "encshaft", {EX - 3.3, -3.3, 8}, {EX + 3.3, 3.3, 20.2}, .3, [=](v3 p) { v3 q = E(p); D r = hypot(q.x, q.y), a = atan2(q.y, q.x); D w = tri(a * 18 / (2 * PI)); D R = 2.62 + .36 * smooth(.12, .62, w); D k = Ir((r - R) * .8, max(12.8 - q.z, q.z - 20.0), .12); k = max(k, (r - 3.0 + (q.z - 20.0) + .45) * .7071); D s = min(k, max(r - 2.92, max(8.2 - q.z, q.z - 12.9))); return Sr(s, max(fabs(q.y) - .5, 13.6 - q.z), .06); }, .06);
    part("enc.tin", "tin", {EX - 10.4, -8.6, -.05}, {EX + 10.4, 8.6, 1.2}, .25, [=](v3 p) { v3 q = E(p); D x = fabs(q.x); D pd = box({x - 8.0, fabs(q.y) - 5.3, q.z - .02}, {1.62, 1.45, .06}, .05); D yy = q.x < 0 ? min(fabs(q.y - 2.6), fabs(q.y + 2.2)) : min(fabs(q.y - 2.8), min(fabs(q.y - .4), fabs(q.y + 2.0))); D l = box({x - 7.3, yy, q.z - .28}, {1.45, .36, .11}, .05), g = box({x - 8.2, yy, q.z - .03}, {.85, .55, .06}, .05); D t = box({q.x, fabs(q.y) - 7.9, q.z - .02}, {1.7, 1.0, .06}, .05); return min(min(pd, Ur(l, g, .2)), t); }, .06);
    // кнопки BACK и CONFIRM: рамка 4,7 × 2,9, прямоугольный толкатель, выводы вдоль x
    proto("KEY", [] { v3 lo{-4.4, -1.8, -.05}, hi{4.4, 1.8, 2.7}; part("base", "blackpl", lo, hi, .25, [](v3 q) { return box({q.x, q.y, q.z - .5}, {2.25, 1.38, .5}, .05); }, .06); part("cover", "nickel", lo, hi, .25, [](v3 q) { D b = Ir(cbox2({q.x, q.y}, 2.38, 1.48, .22), max(.5 - q.z, q.z - 1.72), .16); return Sr(b, max(rbox2({q.x, q.y}, 1.66, .92, .3), 1.2 - q.z), .05); }, .06);
        part("stem", "keystem", lo, hi, .2, [](v3 q) { return ext2(rbox2({q.x, q.y}, 1.5, .78, .25), q.z, 1.0, 2.5, .02, .14); }, .05); part("tin", "tin", lo, hi, .2, [](v3 q) { D x = fabs(q.x); D l = ext(min(slot2({x, q.z}, {2.3, .75}, {2.7, .70}, .09), min(slot2({x, q.z}, {2.7, .70}, {3.0, .13}, .09), slot2({x, q.z}, {3.0, .13}, {3.75, .13}, .09))), fabs(q.y) - .55, .04), g = box({x - 3.45, q.y, q.z - .03}, {.75, .75, .06}, .05); return Ur(l, g, .18); }, .05); });
    put("KEY", "k", {21.2, 12.2, 0}); put("KEY", "k", {21.2, -11.9, 0}); auto P = [&](const char* k, D x, D y, D a = 0) { put(k, "c", {x, y, 0}, a); };
    for (int i = 0; i < 14; i++) P(i % 3 == 1 ? "R06" : "C06", 8.5, 10.6 - i * 1.57); for (int i = 0; i < 5; i++) P(i & 1 ? "R06" : "C06", -29.6, 4.4 - i * 1.6); P("S23", 11.9, 14.0, 0); for (D x : {6.9, 8.6, 14.9, 16.5}) P("C06", x, 14.5, 90); for (v2 q : {v2{13.4, 10.8}, v2{13.4, 9.2}, v2{13.4, -10.6}, v2{13.4, -12.3}}) P("R06", q.x, q.y);
    // гребёнка: пластик и штыри с обратной стороны, пайка — на лицевой
    PART(str("h.pl"), "blackpl", (v3{-21.5, 14, -4.3}), (v3{2, 17, -1.5}), .3, [](v3 p) { return ext(cbox2({rep(p.x + 9.74, 9, 2.54), p.y - 15.45}, 1.28, 1.25, .46), fabs(p.z + 2.86) - 1.24, .05); }, .07); PART(str("h.pin"), "goldpin", (v3{-21.5, 14.8, -6.3}), (v3{2, 16.1, -4}), .2, [](v3 p) { return pinSq({rep(p.x + 9.74, 9, 2.54), p.y - 15.45, p.z}, -6.1, -4.0); }, .06);
    PART(str("h.top"), "tin", (v3{-21.5, 14.2, -.1}), (v3{2, 16.7, 1.4}), .16, [](v3 p) { v3 q{rep(p.x + 9.74, 9, 2.54), p.y - 15.45, p.z}; return min(max(blob(q, .84, .62, .37), -.06 - q.z), pinSq(q, -.6, 1.15, .30, .17)); }, .05);
}
// ---------------------------------------------------------------- макетка 28 × 13, верх z = 0
static void perfboard() {
    const D GX0 = -38.59, GY0 = -15.24; static const v2 SC[3] = {{-38.59, 15.24}, {27.45, 15.24}, {27.45, -15.24}};
    part("pcb", "perf-pcb", {-43.4, -17.1, -1.7}, {30.1, 17.1, .1}, .6, [=](v3 p) { D d = ext(box2({p.x + 6.65, p.y}, 36.65, 17), fabs(p.z + .8) - .8, .04); D h = hypot(rep(p.x - GX0 - 12.5 * 2.54, 28, 2.54), rep(p.y, 13, 2.54)) - .5; for (v2 s : SC) h = min(h, hypot(p.x - s.x, p.y - s.y) - 1.6); return Sr(d, h, .04); }, .09); (void)GY0;
}
// ---------------------------------------------------------------- выводные детали
static void resistor(const char* c1, const char* c2, const char* c3, const char* c4) {     // лежит вдоль x от 0 до 10,16; плата z = 0
    const D zc = 1.24, m = 5.08; auto B = [=](v3 p) { v3 q{p.x - m, p.y, p.z - zc}; D r = hypot(q.y, q.z), x = fabs(q.x); D e = (sqrt(sq(r / 1.22) + sq((x - 2.35) / .92)) - 1) * .92; return smin(e, max(r - .93, x - 2.6), .55); };
    part("body", "resbody", {1.6, -1.3, -.1}, {8.6, 1.3, 2.6}, .2, B, .06); const D xs[4] = {-2.35, -1.05, -.25, 2.35}, hw[4] = {.30, .27, .27, .30}; const char* cs[4] = {c1, c2, c3, c4};
    for (int i = 0; i < 4; i++) { str n = str("b") + char('1' + i); D x0 = m + xs[i], h = hw[i]; PART(n, cs[i], (v3{x0 - h - .1, -1.35, -.1}), (v3{x0 + h + .1, 1.35, 2.6}), .15, [=](v3 p) { return max(B(p) - .014, fabs(p.x - x0) - h); }, .05); }
    part("lead", "tin", {-.4, -.4, -2.7}, {10.6, .4, 1.7}, .2, [=](v3 p) { D x = fabs(p.x - m); v3 q{x, p.y, p.z}; D b = .7; D a = min(capsule(q, {3.0, 0, zc}, {m - b, 0, zc}, .28), capsule(q, {m, 0, zc - b}, {m, 0, -2.4}, .28)); v2 t{q.x - (m - b), q.z - (zc - b)}; D arc = t.x > 0 && t.y > 0 ? hypot(hypot(t.x, t.y) - b, p.y) - .28 : 1e9; return min(a, arc); }, .06);
    part("sol", "tin", {-1.1, -1.1, -.05}, {11.3, 1.1, .9}, .2, [=](v3 p) { v3 q{fabs(p.x - m) - m, p.y, p.z}; return max(cone(q, .82, .55, .30), -.04 - q.z); }, .06);
}
static D capR(D z) { D r = 3.15; r -= .28 * exp(-sq((z - 1.55) / .32)); if (z < .55) r -= .35 * sq((.55 - z) / .55); if (z > 10.15) r -= .55 * sq((z - 10.15) / .55); return r; }
static void ecap() {                                                            // 100 мкФ 25 В, Ø6,3 × 11: рукав, желобок, крышка с насечкой
    part("sleeve", "capslv", {-3.3, -3.3, 0}, {3.3, 3.3, 11}, .3, [](v3 p) { D r = hypot(p.x, p.y), z = clamp(p.z, .1, 10.7); D d = Ir((r - capR(z)) * .8, max(.08 - p.z, p.z - 10.72), .1); return Sr(d, max(r - 2.45, 10.45 - p.z), .08); }, .08);
    part("top", "capalu", {-2.7, -2.7, 9.6}, {2.7, 2.7, 11}, .25, [](v3 p) { D r = hypot(p.x, p.y); D d = ext2(r - 2.55, p.z, 9.8, 10.62, .02, .18); D k = 1e9; for (D a : {90., 210., 330.}) { v2 q = rot({p.x, p.y}, a); k = min(k, max(fabs(q.y) - .09, max(-q.x - .05, q.x - 1.75))); } return Sr(d, max(k, 10.52 - p.z), .03); }, .05);
    part("rub", "blackpl", {-2.9, -2.9, -.05}, {2.9, 2.9, .5}, .3, [](v3 p) { return cyl(p, 2.72, 0, .4, .1); }, .08); part("lead", "tin", {-2, -.5, -2.7}, {2, .5, .1}, .2, [](v3 p) { return capsule({fabs(p.x) - 1.27, p.y, p.z}, {0, 0, .1}, {0, 0, -2.4}, .26); }, .06);
    wrap("print", "m-ecap.png?r=.34&coat=.3,.2", [](D z) { return capR(z); }, .62, 10.05, 0, 360);
}
static void ptc() {                                                             // MF-R050 лёжа под платой: угол 0,0, верх z = 0; выводы — вправо
    part("body", "ptcyel", {-.2, -.2, -3.4}, {7.6, 7.7, .1}, .3, [](v3 p) { v3 q{p.x - 3.6, p.y - 3.7, p.z + 1.6}; D r = hypot(q.x, q.y); D d = Ir(r - 3.65, fabs(q.z) - 1.5, 1.15); return smin(d, box({q.x - 3.3, fabs(q.y) - 1.9, q.z - .3}, {.7, .45, .55}, .3), .6); }, .08); quad("m", "m-r050.png?r=.6", {3.45, 3.7, -3.1}, 4.6, 1.8, 180, true);
    part("lead", "tin", {5.6, 0, -2}, {9.9, 7.5, .1}, .2, [](v3 p) { v3 q{p.x, fabs(p.y - 3.7), p.z}; return min(capsule(q, {6.2, 1.9, -1.3}, {7.4, 2.05, -1.25}, .27), min(capsule(q, {7.4, 2.05, -1.25}, {8.5, 2.54, -1.1}, .27), capsule(q, {8.5, 2.54, -1.1}, {9.6, 2.54, -1.05}, .27))); }, .06);
}
static void one(const char* k) { smd(); put(k, "c", {0, 0, 0}); }
#include "radio.h"
static void nrf24() { smd(); radio(); for (auto& q : RADIO_C) put(q.res ? "R04" : "C04", "c", {q.x, q.y, 1.0}, q.a); }
int main(int n, char** a) {
    str m = n > 1 ? a[1] : ""; if (n < 3) { fprintf(stderr, "modules <имя> файл.fzm\n"); return 1; }
    const char *bn = "6b3a1a", *bk = "151516", *og = "e0701a", *yl = "f2c81a", *vt = "6a3fa0", *rd = "c3241c", *gd = "c79a3a";
    if (m == "nrf24") nrf24(); else if (m == "nano") nano(); else if (m == "tmc") tmc(); else if (m == "mp1584") mp1584(); else if (m == "oled") oled(); else if (m == "perfboard") perfboard(); else if (m == "r47k") resistor(yl, vt, og, gd); else if (m == "r10k") resistor(bn, bk, og, gd); else if (m == "r1k") resistor(bn, bk, rd, gd);
    else if (m == "ecap") ecap(); else if (m == "ptc") ptc(); else if (m == "ss34") one("SMA"); else if (m == "c1206") one("C12"); else if (m == "r1206") one("R12"); else if (m == "c0805") { chip("a", 2.0, 1.25, .95, .40, 1.05, 1.15, 1.4, false); } else if (m == "f1812") { chip("a", 4.5, 3.2, 1.0, .75, 2.2, 1.9, 3.4, false, "ptcgrn"); }
    else { fprintf(stderr, "нет модели %s\n", m.c_str()); return 1; }
    save(a[2]);
}
