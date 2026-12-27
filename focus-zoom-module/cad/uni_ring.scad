// FZ-1 · универсальные кольца-шестерни UNI — по образцу PDMOVIE Universal Lens Follow Focus Gear Ring (гибкая
// зубчатая лента, замок без винтов), своё исполнение под шестерню FZ-1: модуль 0,8, ширина 6, межосевое — пазами кронштейна.
//
// Лента: снаружи зубья, внутри подушки с пропилами (лента гнётся по объективу), на начале — ЯЗЫК с тремя зубцами
// замка. Хвост ленты обходит объектив и ложится НА язык: зубцы входят в пропилы хвоста. Натяжение ленты прижимает
// хвост к языку, стенки зубцов радиальные — расцепляющей силы нет (у зубьев-на-зубьях она есть). Хвост режут по
// числу = Ø под лентой (пропил сразу за числом, со стороны конца); конец хвоста ложится на гладкую часть языка.
// Проставка +4 мм — гребёнка без зубьев: оборачивается по объективу первой, концы встык (стык — под замком ленты:
// шестерня туда не заходит); лента — поверх.
//   тонкое кольцо = лента (стенка 3); толстое = лента на проставке (стенка 7) — как пара 3 / 7 у подогнанных колец:
//   блок мотора толстого кольца идёт над тонким (раскладка — rail.scad, проверки с uni = true).
// Под ленту (и под проставку) — резина 1 мм, как под обычные кольца: она даёт натяг и выбирает шаг замка (2,4 мм).
// Зона замка (язык + подъём хвоста, ~27 мм по дуге) — не для шестерни: ставить напротив блока мотора, ход кольца
// ≤ ~300° (упоры в прошивке). Для бесконечного вращения (фокус «по проводу» без упоров) — подогнанные кольца.
//
// Печать — как в STL: лёжа на торце, C-образно, без поддержек. Зубья, подушки, зубцы замка и изгиб ленты — в плоскости
// слоя (самое прочное направление PETG); поперёк слоёв не нагружено ничего. Лента напечатана с радиусом больше рабочего:
// на объективе только догибается (кольцо «садится» натягом), пропилы при этом сужаются.
include <lib/gears.scad>
include <lib/style.scad>
use <pinion_28byj48.scad>

part = "band";   // band | spacer | plate | wrap | pair | joint | echo | check
D_use = 74;      // wrap / joint / check: Ø поверхности под лентой (объектив с резиной или проставка), мм
on_sp = false;   // wrap: лента на проставке (толстое кольцо); D_use — тогда Ø объектива с резиной
tail_x = 0;      // check: где конец хвоста на языке, мм от конца языка (0 — середина гладкой части)

m = 0.8; zp = 18;           // модуль и шестерня мотора (как у колец)
w = 6;                      // ширина ленты = ширина шестерни мотора
// ---- лента ----
t_b = 1.2;                  // спинка (под впадинами зубьев)
h_p = 1.8;                  // подушки: стенка ленты h_p + t_b = 3
kerf = 1.3;                 // пропил между подушками — в него входит зубец замка 0,9 (по 0,2 зазора)
rnd = 0.3;                  // скругление углов подушек
dd = t_b / 2 + 1.25 * m;    // от середины спинки до делительной линии зубьев
function Rn(D) = D / 2 + h_p + t_b / 2;            // середина спинки на поверхности Ø D
d_mid = 69;                 // шаг зубьев точный на Ø 69 (середина 54…85; на краях ошибка ≤ 1 %)
p_n = PI * m * Rn(d_mid) / (Rn(d_mid) + dd);       // шаг зубьев по середине спинки (не меняется при изгибе)
// ---- замок: язык с зубцами ----
t_t = 0.8;                  // язык (на объективе — под хвостом); на столько хвост поднят над зубьями соседей
nb = 3;                     // зубцов замка
b_w = 0.9; b_h = 1.3;       // зубец: ширина, высота (пропил 1,3, глубина 1,8)
lead = 1.5;                 // заход: конец языка тоньше — хвост въезжает на язык
n_sup = 7;                  // гладкая часть языка за зубцами, шагов — сюда ложится конец хвоста
g_root = 0.8;               // косынка 45° язык — корень ленты
k_root = 4;                 // корень: первые 4 шага ленты сплошные (без пропилов), сверху — зубья
function Rt(D) = D / 2 + t_t / 2;                       // середина языка
function Rtail(D) = D / 2 + t_t + h_p + t_b / 2;        // середина спинки хвоста, лежащего на языке
p_b = p_n * Rt(d_mid) / Rtail(d_mid);    // шаг зубцов по середине языка = шаг пропилов хвоста (угловой) на Ø 69
L_t = lead + (nb + n_sup) * p_b + g_root;               // длина языка
x_min = lead + nb * p_b;                                // конец хвоста не ближе (закрыты все три зубца)
x_max = L_t - g_root - 0.3;                             // и не дальше (до косынки)
x_e = (x_min + x_max) / 2;                              // номинал — середина гладкой части
function uni_zone() = L_t + 2;                          // зона замка по дуге, мм (язык + подъём хвоста) — не для шестерни
// длина ленты (от корня до конца хвоста), при которой на Ø D конец хвоста — в x от конца языка
function Lb(D, x = x_e) = (2 * PI - L_t / Rt(D)) * Rn(D) + x * Rtail(D) / Rt(D) + 0.3;
function jcut(D) = round(Lb(D) / p_n);                  // пропил, по которому резать для Ø D
labels = [56, 59, 62, 65, 68, 71, 74, 77, 80];          // числа на ленте (Ø под лентой); конец без обрезки — 83
d_end = 83;
j_end = jcut(d_end);
// где конец хвоста (мм от конца языка), если ленту отрезать по пропилу j и надеть на Ø d
function x_at(j, d) = (j * p_n - 0.3 - (2 * PI - L_t / Rt(d)) * Rn(d)) * Rt(d) / Rtail(d);
function kerf_of(l) = l == d_end ? j_end : jcut(l);
// какое число выбрать для Ø d: конец хвоста ближе всего к середине гладкой части (запас в обе стороны)
function pick(d) = let(c = [for (l = concat(labels, [d_end])) let(x = x_at(kerf_of(l), d)) if (x >= x_min && x <= x_max)
  [abs(x - x_e), l]]) len(c) == 0 ? undef : let(b = min([for (e = c) e[0]])) [for (e = c) if (e[0] == b) e[1]][0];
// ---- печать ленты: C-кольцо, зубья — сектор целой шестерни z0 ----
function dg(x) = x * 180 / PI;
function pol(r, a) = r * [cos(a), sin(a)];
gap_p = 4;                                              // разрыв C между концом хвоста и концом языка
function _R0(R) = (j_end * p_n + L_t * R / (R - h_p - t_b / 2 + t_t / 2) + gap_p) / (2 * PI);
z0 = ceil(2 * PI * _R0(_R0(_R0(_R0(46)))) / p_n);
R0 = z0 * p_n / (2 * PI);                               // середина спинки на печати
m0 = 2 * (R0 + dd) / z0;                                // модуль на печати (после изгиба — 0,8 на Ø 69)
Ri0 = R0 - t_b / 2 - h_p;                               // внутренняя поверхность (подушки, низ языка)
Rt0 = Ri0 + t_t / 2;
ap = 360 / z0;                                          // угловой шаг зубьев на печати
aA = -90 + dg(gap_p / 2 / R0);                          // свободный конец языка
aS = aA + dg(L_t / Rt0);                                // корень ленты (начало зубьев)
aE = aS + j_end * ap;                                   // конец хвоста без обрезки
function has(v, x) = len([for (e = v) if (e == x) 1]) > 0;
merged = concat([for (d = labels) jcut(d) - 1], [j_end - 1]);   // пары подушек под числами — без пропила
kerfs = [for (j = [k_root : j_end - 1]) if (!has(merged, j)) j];
// ---- проставка +4 ----
sp_t = 4.0; sp_b = 1.2;     // толщина; спинка (снаружи — под ленту)
sp_k = 0.8; sp_pitch = 2.5; // пропилы
function Rsn(D) = D / 2 + sp_t - sp_b / 2;
sp_dmax = 74;               // на Ø 74 (объектив с резиной) концы сходятся с зазором 1 мм; меньше — отрезать
L_sp = 2 * PI * Rsn(sp_dmax) - 1;
Rs0 = (L_sp + 5) / (2 * PI);
Rsi0 = Rs0 - (sp_t - sp_b / 2);
aS2 = -90 + dg(2.5 / Rs0); aE2 = aS2 + dg(L_sp / Rs0);
n_sk = floor(L_sp / sp_pitch);

// ======================= 2D-элементы =======================
module ring_sector(r1, r2, a1, a2) {
  n = max(2, ceil(abs(a2 - a1)));
  polygon(concat([for (i = [0 : n]) pol(r2, a1 + (a2 - a1) * i / n)], [for (i = [n : -1 : 0]) pol(r1, a1 + (a2 - a1) * i / n)]));
}
// пропил: радиальная щель от внутренней поверхности до спинки, дно — полукруг (угол — слабое место)
module kerf2d(a, r_in, r_top, kw) rotate(a) {
  translate([r_in - 1, -kw / 2]) square([r_top - kw / 2 - r_in + 1, kw]);
  translate([r_top - kw / 2, 0]) circle(d = kw, $fn = 20);
}
// зубец замка в своей системе: X — по радиусу от верха языка r0; у корня — скосы 0,2, вершина — фаски 0,25
module blade2d(r0) polygon([[r0 - 0.05, -b_w / 2 - 0.2], [r0, -b_w / 2 - 0.2], [r0 + 0.2, -b_w / 2], [r0 + b_h - 0.25, -b_w / 2],
  [r0 + b_h, -b_w / 2 + 0.25], [r0 + b_h, b_w / 2 - 0.25], [r0 + b_h - 0.25, b_w / 2], [r0 + 0.2, b_w / 2], [r0, b_w / 2 + 0.2],
  [r0 - 0.05, b_w / 2 + 0.2]]);
// язык: от свободного конца a1 до корня a2 (по часовой от корня), низ — ri, середина — rt
module tongue_bar2d(ri, rt, a1, a2) difference() {       // полоса языка — без зубцов и косынки
  ring_sector(ri, ri + t_t, a1, a2 + 0.02);
  polygon([pol(ri + 0.5, a1 - 0.02), pol(ri + t_t + 0.2, a1 - 0.02), pol(ri + t_t + 0.2, a1 + dg(lead / rt))]);   // заход: на конце 0,5
}
module tongue2d(ri, rt, a1, a2) {
  tongue_bar2d(ri, rt, a1, a2);
  for (i = [0 : nb - 1]) rotate(a1 + dg((lead + (i + 0.5) * p_b) / rt)) blade2d(ri + t_t);
  polygon([pol(ri + t_t - 0.02, a2 + 0.01), pol(ri + t_t + g_root, a2 + 0.01), pol(ri + t_t - 0.02, a2 - dg(g_root / (ri + t_t)))]);
}
// лента (зубья + спинка + подушки) на радиусе rn (середина спинки) от a1 до a2; зубья — шестерня mm × zz, впадина на a1;
// пропилы — на впадинах с номерами kk (от a1)
module band_arc2d(rn, mm, zz, a1, a2, kk) {
  apz = 360 / zz;
  intersection() {
    rotate(a1 - apz / 2) gear_2d(mm, zz);
    ring_sector(rn - t_b / 2 - 0.01, rn + dd + 2 * mm, a1, a2);
  }
  offset(r = rnd) offset(delta = -rnd) difference() {
    ring_sector(rn - t_b / 2 - h_p, rn - t_b / 2 + 0.02, a1, a2);
    for (j = kk) kerf2d(a1 + j * apz, rn - t_b / 2 - h_p, rn - t_b / 2, kerf);
  }
}
module band2d() {             // лента на печати
  band_arc2d(R0, m0, z0, aS, aE, kerfs);
  tongue2d(Ri0, Rt0, aA, aS);
}
module spacer2d(ri, rn, a1, a2, kk) offset(r = 0.3) offset(delta = -0.3) difference() {
  ring_sector(ri, ri + sp_t, a1, a2);
  for (a = kk) kerf2d(a, ri, ri + sp_t - sp_b, sp_k);
}

// ======================= детали (печать) =======================
// Полоса языка — полной ширины от самого стола и до верха (27.12.2026). С фаской, как у остальной ленты, в первом слое от неё
// оставалось 0,4 мм — меньше ширины линии: принтер этот слой пропускал, и язык начинался в воздухе («плаваюча консоль» в Bambu Studio).
module band() difference() {
  union() {
    ext_ch(w, 0.2, 0.4) band2d();
    linear_extrude(w) tongue_bar2d(Ri0, Rt0, aA, aS + dg(0.6 / Ri0));      // на 0,6 мм заходит в сплошной корень
  }
  rl = Ri0 + (h_p + t_b) / 2;
  for (d = concat(labels, [d_end])) let(j = d == d_end ? j_end : jcut(d))       // число — перед пропилом, по которому резать
    translate([0, 0, w]) rotate(aS + (j - 1) * ap - 90) translate([0, rl]) engrave(str(d), 1.9, 0.4);
  translate([0, 0, w]) rotate(aS + k_root / 2 * ap - 90) translate([0, rl]) engrave("UNI", 1.8, 0.4);
}
module spacer() difference() {
  ext_ch(w, 0.2, 0.4) spacer2d(Rsi0, Rs0, aS2, aE2, [for (j = [3 : n_sk - 1]) aS2 + dg(j * sp_pitch / Rs0)]);
  translate([0, 0, w]) rotate(aS2 + dg(1.5 * sp_pitch / Rs0) - 90) translate([0, Rsi0 + sp_t / 2]) engrave("+4", 2.2, 0.4);
}

// ======================= на объективе (картинки, проверка замка) =======================
// D — Ø поверхности под лентой; a0 — угол конца языка (начало зоны замка)
module band_use2d(D, a0, x = x_e) {
  rn = Rn(D); ri = D / 2; rt = Rt(D); rtl = Rtail(D);
  at = dg(L_t / rt);
  zu = round(2 * (rn + dd) / m); mu = 2 * (rn + dd) / zu;              // для картинки — целое число зубьев
  tongue2d(ri, rt, a0, a0 + at);
  band_arc2d(rn, mu, zu, a0 + at, a0 + 360, [for (j = [k_root : zu]) if (a0 + at + j * 360 / zu < a0 + 359) j]);
  tail2d(D, a0, x, true);
}
// хвост на языке: пропилы — на зубцах (средний зубец — точно в пропиле, остальные — с настоящим шагом пропилов хвоста)
module tail2d(D, a0, x = x_e, teeth = false, lift = 0) {   // lift — только для проверки: касание граней не считать
  rt = Rt(D); rtl = Rtail(D);
  ab = a0 + dg((lead + 1.5 * p_b) / rt);              // средний зубец замка
  akp = dg(p_n / rtl);                                // угловой шаг пропилов хвоста
  a2 = a0 + dg(x / rt);                               // конец хвоста
  intersection() {
    union() {
      offset(r = rnd) offset(delta = -rnd) difference() {
        ring_sector(D / 2 + t_t + lift, rtl - t_b / 2 + 0.02, a0 - 3, a2);
        for (k = [-3 : 12]) kerf2d(ab + k * akp, D / 2 + t_t, rtl - t_b / 2, kerf);
      }
      if (teeth) let(zt = round(360 / akp), mt = 2 * (rtl + dd) / zt) intersection() {
        rotate(ab) gear_2d(mt, zt);
        ring_sector(rtl - t_b / 2 - 0.01, rtl + dd + 2 * mt, a0 - 3, a2);
      }
      else ring_sector(rtl - t_b / 2 - 0.01, rtl + t_b / 2, a0 - 3, a2);
    }
    ring_sector(0, 200, a0 - 3, a2);
  }
}
module spacer_use2d(D, a0) let(rn = Rsn(D), apk = dg(sp_pitch / rn))
  spacer2d(D / 2, rn, a0, a0 + 359.5 - dg(1 / rn), [for (k = [1 : floor(358 / apk)]) a0 + k * apk]);

c_band = "#2f3236"; c_sp = "#5d6168"; c_lens = "#9da2a8"; c_rub = "#1c1d1f";
module wrap(D, sp = false) {          // D — Ø объектива с резиной; sp — толстое кольцо (на проставке)
  Db = sp ? D + 2 * sp_t : D;
  at = dg(L_t / Rt(Db)); zu = round(2 * (Rn(Db) + dd) / m); apz = 360 / zu;
  a00 = 90 - at / 2; t0 = a00 + at - apz / 2 - 270;
  a0 = a00 - (t0 - apz * floor(t0 / apz));               // зона замка — сверху; снизу против шестерни — зуб ленты
  color(c_lens) translate([0, 0, -12]) cylinder(h = w + 11.6, d = D - 2, $fn = 120);       // торец — чуть ниже ленты (её видно)
  color(c_rub) translate([0, 0, -1]) linear_extrude(w + 0.8) difference() { circle(d = D, $fn = 120); circle(d = D - 2.1, $fn = 120); }
  if (sp) color(c_sp) linear_extrude(w) spacer_use2d(D, a0 + at / 2);   // стык проставки — под замком (шестерня туда не заходит)
  color(c_band) linear_extrude(w) band_use2d(Db, a0);
  Dm = Rn(Db) + dd + m * zp / 2;                          // шестерня мотора — снизу, напротив замка (впадина — к ленте)
  color("#e0702a") translate(pol(Dm, -90)) rotate(90 + 180 / zp) pinion_28byj48();
}

// ======================= вывод =======================
if (part == "band") band();
if (part == "spacer") spacer();
if (part == "plate") { color(c_band) band(); color(c_sp) spacer(); }   // проставка печатается внутри ленты (зазор ~3,5 мм)
if (part == "wrap") wrap(D_use, on_sp);
if (part == "pair") {                                   // картинка: тонкое и толстое кольцо на одном Ø (с резиной)
  translate([-48, 0, 0]) wrap(D_use, false);
  translate([50, 0, 0]) wrap(D_use, true);
}
if (part == "joint") let(a0 = 90 - dg(L_t / Rt(D_use)) / 2, at = dg(L_t / Rt(D_use))) {   // картинка замка: язык — оранжевый
  color(c_lens) translate([0, 0, -1]) cylinder(h = w + 0.6, d = D_use, $fn = 160);
  color(c_band) linear_extrude(w) difference() { band_use2d(D_use, a0); tongue2d(D_use / 2, Rt(D_use), a0, a0 + at); }
  color("#e0702a") linear_extrude(w) tongue2d(D_use / 2, Rt(D_use), a0, a0 + at);
}
if (part == "echo") {
  echo(p_n = p_n, p_b = p_b, L_t = L_t, x_min = x_min, x_e = x_e, x_max = x_max, zone_mm = L_t + 2);
  echo(z0 = z0, R0 = R0, m0 = m0, print_od = 2 * (R0 + dd + m0), print_gap = (360 - (aE - aA)) / 360 * 2 * PI * R0,
       inner_r = Ri0, band_len = j_end * p_n, j_end = j_end);
  for (d = concat(labels, [d_end])) let(j = kerf_of(d),
      ok = [for (i = [500 : 880]) if (x_at(j, i / 10) >= x_min && x_at(j, i / 10) <= x_max) i / 10],
      best = [for (i = [500 : 880]) if (pick(i / 10) == d) i / 10])
    echo(label = d, kerf = j, x_at_d = x_at(j, d), fits_from = min(ok), fits_to = max(ok),
         best_from = min(best), best_to = max(best));
  for (d = [54, 69, 85]) echo(D = d, pitch_err_pct = (p_n * (Rn(d) + dd) / Rn(d) / (PI * m) - 1) * 100,
       strain_pct = t_b / 2 * (1 / Rn(d) - 1 / R0) * 100, kerf_close = p_n * (t_b / 2 + h_p) * (1 / Rn(d) - 1 / R0),
       blade_offset_per_pitch = (dg(p_b / Rt(d)) - dg(p_n / Rtail(d))) * PI / 180 * (d / 2 + t_t + b_h / 2));
  echo(spacer_len = L_sp, Rs0 = Rs0, spacer_od = 2 * (Rs0 + sp_b / 2), spacer_kerfs = n_sk - 3,
       spacer_strain_pct_d45 = sp_b / 2 * (1 / Rsn(45) - 1 / Rs0) * 100, nest_gap = Ri0 - (Rs0 + sp_b / 2));
}
// проверки (пусто = «Current top level object is empty»):
//   check — зубцы языка не задевают подушки хвоста (D_use 54…85, tail_x — конец хвоста от x_min до x_max)
if (part == "check") let(a0 = 90) intersection() {
  linear_extrude(w) tongue2d(D_use / 2, Rt(D_use), a0, a0 + dg(L_t / Rt(D_use)));
  linear_extrude(w) tail2d(D_use, a0, tail_x > 0 ? tail_x : x_e, lift = 0.01);
}
