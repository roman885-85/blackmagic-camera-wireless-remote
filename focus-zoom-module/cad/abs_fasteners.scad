// FZ-1 — печатный крепёж из ABS для стыка «кронштейны 9 и 10 — планка 8» (вместо M4×20, гаек и шайб).
// Планка и кронштейны не меняются. Шпилька входит снаружи сквозь прорезь лапы и отверстие Ø4,6 планки, замок-гребёнка
// опускается сверху в два гнезда (через одно) и держит обе шпильки за шейки, круглая гайка в выемке лапы стягивает стык.
// Оси как в rail.scad: X вправо, Y вперёд вдоль объектива, Z вверх; детали описаны для правой стороны, ось шпильки — X.
include <rail.scad>
part = "none";                         // rail.scad сам ничего не рисует
ap = "all";                            // stud | nut | comb | key — в положении печати; joint… — на месте

xf = bar_w / 2 + 0.05 + foot_w - rec_d;      // дно выемки лапы: 25,05
// ---------------- шпилька ----------------
sr = 2.1;                              // радиус тела: сквозь отверстие Ø4,6, напечатанное лёжа
sb = -1.85; st_ = 2.0;                 // низ (на столе) и верх круглого тела
s_tip = 4.3;                           // конец; дно глухого отверстия — 4,0
s_sh = 6.8; s_nk = 10.3;               // шейка: от плеча до скоса
nk = 2.0; nk_r = 0.6;                  // толщина шейки (по Y); рёбра скруглены — при повороте в вилке не упираются
sq_l = 5.0; sq_t = 2.25; sq0 = 15.4; sq1 = 24.1;   // флажок в прорези лапы, в сторону свободной её части: шпилька не крутится (упор через ~5°)
th_p = 2; th_r = 2.9; th_h = 0.8; th_c = 0.45; th_f = 0.6;   // резьба: шаг, наружный радиус, высота, вершина, боковина
s_end = 30.3;                          // торец прячется в гайке
th_full = xf + 0.4;                    // отсюда резьба круглая сверху: в прорезь лапы не проходит
// ---------------- гайка ----------------
n_r = 4.5; n_l = 7.2; n_c = 0.25; n_a = 0.24;   // радиус (как у шайбы M4), длина, зазор в резьбе по радиусу и по оси (на обе боковины)
hx = 6.0; hx_d = 1.95;                 // шестигранное гнездо под ключ на торце: размер «под ключ» и глубина
hk = 5.7; hk_h = 1.6;                  // шестигранник ключа
// ---------------- замок-гребёнка ----------------
c_t = 3.2; c_w = 6.8;                  // толщина (гнездо 3,6) и ширина вилки (гнездо 7,3)
c_s = 2.45; c_b = 0.35;                // прорезь под шейку и выступы защёлки
c_z0 = -71.7; c_top = 2.4;             // низ ножек; высота перемычки над планкой
c_h = 4.6;                             // язычок к середине планки

// профиль однозаходной резьбы: r(доля шага); r0 — впадина, h — высота, cr — полка вершины, add — добавка по оси
function thr(u, r0, h, cr, fl) = let(d = min(u, 1 - u)) d <= cr / 2 ? r0 + h : d >= cr / 2 + fl ? r0 : r0 + h * (1 - (d - cr / 2) / fl);
module thread(r0, h, cr, fl, l, p = th_p, n = 96)
  linear_extrude(l, twist = -360 * l / p, slices = ceil(l / p * 48), convexity = 6)
    polygon([for (i = [0 : n - 1]) let(a = 360 * i / n, r = thr(i / n, r0, h, cr / p, fl / p)) r * [cos(a), sin(a)]]);

// ---- тело вдоль X ----
module xcyl(r, a, b, fn = 64) translate([a, 0, 0]) rotate([0, 90, 0]) cylinder(r = r, h = b - a, $fn = fn);
module xcone(r1, r2, a, b, fn = 64) translate([a, 0, 0]) rotate([0, 90, 0]) cylinder(r1 = r1, r2 = r2, h = b - a, $fn = fn);
module stud() {
  intersection() {
    union() {
      translate([s_sh - 0.5, 0, 0]) rotate([90, 0, 90]) linear_extrude(s_nk - s_sh + 1.5)                 // шейка
        offset(r = nk_r, $fn = 32) offset(delta = -nk_r) translate([-nk / 2, sb - 0.2]) square([nk, st_ - sb + 0.2]);
      for (k = [-1, 1]) scale([1, k, 1]) translate([0, 0, sb + 0.4]) linear_extrude(st_ - sb - 0.8)      // галтель «плечо — шейка»
        polygon([[s_sh - 0.1, 0.5], [s_sh + 0.2, 0.5], [s_sh + 0.2, nk / 2], [s_sh, nk / 2 + 0.2], [s_sh - 0.1, nk / 2 + 0.2]]);
      difference() {
        union() { xcone(sr - 0.8, sr, s_tip, s_tip + 0.8); xcyl(sr, s_tip + 0.79, sq1); }
        for (k = [-1, 1]) scale([1, k, 1]) translate([0, 0, -5]) linear_extrude(10) offset(r = 0.25, $fn = 24) offset(delta = -0.25)   // проточка
          polygon([[s_sh, 0.2], [s_nk, 0.2], [s_nk, nk / 2], [s_nk + 2.6, nk / 2 + 2.6], [s_nk + 2.6, 5], [s_sh, 5]]);
      }
      translate([0, 0, sb]) linear_extrude(sq_t - sb) offset(r = 0.3, $fn = 24) offset(delta = -0.3)
        polygon([[sq0 - 1.5, -0.3], [sq1 + 0.1, -0.3], [sq1 + 0.1, 1.2], [sq1 - 0.2, sq_l], [sq0 + 2.6, sq_l], [sq0, 1.6], [sq0 - 1.5, 0.9]]);
      intersection() {
        translate([sq1 - 0.2, 0, 0]) rotate([0, 90, 0]) thread(th_r - th_h, th_h, th_c, th_f, s_end - sq1 + 0.2);
        union() {                      // заход; до дна выемки — без зубьев, чтобы шпилька доходила до самых концов прорези
          xcyl(th_r - th_h + 0.02, sq1 - 0.2, s_end - 0.8); xcone(th_r - th_h, th_r + 0.05, xf + 0.1, xf + 0.7); xcyl(th_r + 0.05, xf + 0.69, s_end - 0.8);
          xcone(th_r + 0.05, th_r - 0.85, s_end - 0.81, s_end);
        }
      }
    }
    union() {                          // снизу плоско (стол), сверху плоско до дна выемки, дальше резьба круглая
      translate([0, -9, sb]) cube([sq0 + 0.3, 18, st_ - sb]);
      translate([sq0, -9, sb]) cube([th_full - sq0, 18, sq_t - sb]);
      translate([th_full - 0.01, -9, sb]) cube([20, 18, 9]);
    }
    translate([0, 0, sb]) rotate([90, 0, 90]) linear_extrude(60) polygon([[-9 , 9], [-9, 0.3], [-3, 0.3], [-2.4, 0], [9, 0], [9, 9]]);
  }
}
module nut() difference() {
  union() { xcone(n_r - 0.25, n_r, xf, xf + 0.25, 96); xcyl(n_r, xf + 0.249, xf + n_l - 0.35, 96); xcone(n_r, n_r - 0.35, xf + n_l - 0.351, xf + n_l, 96); }
  for (a = [0 : 22.5 : 359]) rotate([a, 0, 0]) translate([xf + rec_d - 0.6, 0, n_r + 0.25]) rotate([0, 90, 0]) cylinder(r = 0.6, h = 9, $fn = 20);   // накатка под пальцы
  translate([sq1 - 0.2, 0, 0]) rotate([0, 90, 0]) thread(th_r - th_h + n_c, th_h, th_c + n_a, th_f, n_l + 3);   // та же фаза, что у шпильки
  xcone(th_r + n_c + 0.1, th_r - th_h + n_c, xf - 0.01, xf + 0.95, 96);
  translate([xf + n_l - hx_d, 0, 0]) rotate([0, 90, 0]) cylinder(d = hx / cos(30), h = 9, $fn = 6);
  translate([xf + n_l - 0.25, 0, 0]) rotate([0, 90, 0]) cylinder(d1 = hx / cos(30), d2 = (hx + 0.6) / cos(30), h = 0.3, $fn = 6);
}
module comb2d() {                      // плоскость Y–Z, вилки у y = 0 и y = 20
  for (y = [0, f_dy]) translate([y, 0]) difference() {
    polygon([[-c_w / 2, bar_top + 0.5], [c_w / 2, bar_top + 0.5], [c_w / 2, c_z0 + 0.9], [c_w / 2 - 0.9, c_z0], [-c_w / 2 + 0.9, c_z0], [-c_w / 2, c_z0 + 0.9]]);
    difference() {
      union() {
        translate([-c_s / 2, c_z0 - 1]) square([c_s, bar_top - 0.6 - c_z0 + 1 - c_s / 2]);
        translate([0, bar_top - 0.6 - c_s / 2]) circle(d = c_s, $fn = 40);
        polygon([[-c_s / 2 - 0.8, c_z0 - 0.01], [c_s / 2 + 0.8, c_z0 - 0.01], [0, c_z0 + 2.0]]);
      }
      for (k = [-1, 1]) scale([k, 1]) polygon([[c_s / 2 + 1, ts_z - 2.1], [c_s / 2, ts_z - 2.1], [c_s / 2 - c_b, ts_z - 2.3], [c_s / 2 - c_b, ts_z - 2.5], [c_s / 2, ts_z - 2.9], [c_s / 2 + 1, ts_z - 2.9]]);
    }
  }
  translate([-c_w / 2, bar_top]) offset(r = 0.8, $fn = 32) offset(delta = -0.8) square([f_dy + c_w, c_top]);
  for (y = [0, f_dy]) translate([y - c_w / 2, bar_top - 0.3]) square([c_w, 1.2]);
}
module comb() translate([10, 0, 0]) mirror([1, 0, 0]) {     // от стенки гнезда |x| = 10 к середине планки
  difference() {
    rotate([90, 0, 90]) linear_extrude(c_t) comb2d();
    for (s = [0, 1]) translate([s * c_t, -50, c_z0]) rotate([0, 45, 0]) cube([0.9, 120, 0.9], center = true);   // концы ножек со скосом
  }
  translate([0, f_dy / 2, bar_top]) rotate([90, 0, 90]) linear_extrude(c_t + c_h) hull() for (k = [-1, 1]) translate([k * 6, 0]) {   // язычок
    translate([0, 1.55]) circle(r = 0.85, $fn = 32); translate([-0.85, 0.9]) square([1.7, 0.4]); }
}
module comb_part() comb();
module key() {                         // плоский ключ: шестигранник в гнездо гайки, короткий рычаг 16 мм, конец — лопатка под язычок замка
  x0 = xf + n_l + 0.1; t = 2.4;
  difference() {
    union() {
      translate([x0, 0, 0]) rotate([90, 0, 90]) linear_extrude(t) offset(r = -2, $fn = 48) offset(delta = 2) { circle(r = 4.5, $fn = 72); hull() { circle(r = 2.4, $fn = 40); translate([0, -16]) circle(r = 3.0, $fn = 48); } }
      hull() for (d = [[0, 0.7], [0.35, 0]]) translate([x0 - hk_h + d[0], 0, 0]) rotate([0, 90, 0]) cylinder(d = (hk - d[1]) / cos(30), h = hk_h - d[0] + 0.1, $fn = 6);
    }
    translate([0, 9, 0]) rotate([90, 0, 0]) linear_extrude(18) polygon([[x0 - 9, -10.5], [x0, -10.5], [x0 + t - 0.6, -18], [x0 + t - 0.6, -30], [x0 - 9, -30]]);
  }
}
// ---- на месте: s — сторона, y — ось первой шпильки, k — куда идёт лапа
module at(s, y) translate([0, y, ts_z]) rotate(s > 0 ? 0 : 180) children();
if (ap == "stud") translate([-s_tip, 0, -sb]) stud();
if (ap == "nut") rotate([0, -90, 0]) translate([-xf, 0, 0]) nut();
if (ap == "comb") rotate([0, 90, 0]) translate([-10, -f_dy / 2, 66]) comb();
if (ap == "key") rotate([0, 90, 0]) translate([-(xf + n_l + 0.1 + 2.4), 0, 8]) key();
if (ap == "all") { translate([0, 0, ts_z]) { stud(); nut(); } comb(); translate([0, 0, ts_z]) key(); }
