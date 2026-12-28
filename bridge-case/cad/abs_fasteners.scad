// Корпус моста — друковане кріплення кронштейна B4 з ABS (замість гвинтів 1/4″, болта й гайки M6 і шайб M6).
// Самі кронштейн B4, затискачі B5 і ручка B6 не змінюються.
//   B21 гвинт 1/4″-20 — замість гвинта B10 і шайби B11, дві штуки; B22 болт — замість B12; B23 гайка — у ручку B6, замість B13; B24 шайба під ручку — замість B11.
// Гвинт і болт друкуються лежачи, на зрізаному боці: розтяг іде вздовж шарів. Гайка й шайба — плазом.
// Вісь кожної деталі — z: опорна площина головки z = 0, стрижень — у бік +z, головка — у бік −z; зріз — з боку −y.
include <bridge_case.scad>
include <abs_screw.scad>          // гвинт B21 — той самий, що деталь 64 приводу FZ-1; тут і різьба
part = "none";                          // bridge_case.scad сам нічого не малює
ap = "none";                            // screw | bolt | nut | washer — у положенні друку; screw_ … — у власних осях (знімки); set — на місці

// ---- болт повороту
b_r = 3.1; b_e = 2.36; b_l = 45.6;      // стрижень (отвори Ø6,6), зріз (трохи заходить у серцевину різьби — перший шар суцільний), довжина під головкою
b_t = 30.5;                             // звідси — різьба
t_p = 2; t_h = .72; t_c = .45; t_f = .55;                  // різьба болта й гайки: крок, висота, вершина, бік
bh = 9.85; bh_h = 4.7;                  // головка в шестигранне гніздо кронштейна (10,25 × 5)
// ---- гайка в ручку B6, шайба
n_a = 9.85; n_h = 9.4; n_c = .25; n_x = .24;                // під ключ, висота (гніздо 10,25 × 10); зазор у різьбі: по радіусу, по осі
w_d = 12; w_h = 1.6; w_i = 6.6;

module bolt() difference() {
  intersection() {
    union() {
      hull() { cyl2(bh, -.3, 0, .0); cyl2(bh, -bh_h, -.3, .0); }
      cyl(b_r + .16, b_r, -.01, .15); cyl(b_r, b_r, -.5, b_t - .6);
      cyl(b_r, b_r - t_h, b_t - .61, b_t + .3);
      intersection() { translate([0, 0, b_t - .6]) thread(b_r - t_h, t_h, t_c, t_f, b_l - b_t + .6, t_p); union() { cyl(b_r + .02, b_r + .02, b_t - .6, b_l - 1); cyl(b_r + .02, b_r - .95, b_l - 1.01, b_l); } }
    }
    flat(b_e, -20, 80);
  }
  foot(b_e, 0); foot(b_e, -bh_h); relief(b_e, b_r);
}
module cyl2(af, a, b, c) translate([0, 0, a]) intersection() {                                            // шестигранник з фаскою на кутах; дві грані — паралельно столу
  cylinder(d = af / cos(30), h = b - a, $fn = 6); cylinder(r1 = af / 2 + .35, r2 = af / 2 + .35 + (b - a) * 1.2, h = b - a, $fn = 96);
}
module nut(ph = 0) difference() {
  intersection() { cylinder(d = n_a / cos(30), h = n_h, $fn = 6); union() { cyl(n_a / 2 + .1, n_a / 2 + 1, 0, .9); cyl(9, 9, .89, n_h - .89); cyl(n_a / 2 + 1, n_a / 2 + .1, n_h - .9, n_h); } }
  translate([0, 0, -1]) rotate(ph) thread(b_r - t_h + n_c, t_h, t_c + n_x, t_f, n_h + 2, t_p);
  cyl(b_r + n_c + .15, b_r - t_h + n_c, -.01, 1.0); cyl(b_r - t_h + n_c, b_r + n_c + .15, n_h - 1.0, n_h + .01);
}
module washer() difference() { ext_ch(w_h, .2, .2, .1) circle(d = w_d, $fn = 96); translate([0, 0, -1]) cylinder(d = w_i, h = 9, $fn = 64); for (z = [0, w_h]) translate([0, 0, z]) rotate([z ? 180 : 0, 0, 0]) translate([0, 0, -.01]) cylinder(d1 = w_i + .6, d2 = w_i, h = .31, $fn = 64); }

// ---- на місці
nz = sh_h + 2 * hb + w_h + 3;           // низ гайки від опорної площини болта
nph = 360 * (nz - 1 - (b_t - .6)) / t_p;                   // різьба гайки — у фазі з болтом
module at_screws(p = 40.53) for (d = [0, p]) qpos(d) translate([0, 0, zf]) rotate(d ? 160 : -20) children();
module at_bolt() translate([xa, yt + hb + sh_h, zt]) rotate([90, 0, 0]) children();
module abs_set(p = 40.53) { at_screws(p) screw(); at_bolt() rotate(90) bolt(); at_knob() { translate([0, 0, -w_h]) washer(); translate([0, 0, 3]) nut(nph + 90); } }

if (ap == "screw") screw_print();
if (ap == "bolt") translate([bh_h, 0, b_e]) rotate([90, 0, 90]) bolt();
if (ap == "nut") nut();
if (ap == "washer") washer();
if (ap == "screw_") color("#1b1d20") screw();
if (ap == "bolt_") color("#1b1d20") bolt();
if (ap == "nut_") color("#1b1d20") nut();
if (ap == "washer_") color("#1b1d20") washer();
if (ap == "set") abs_set();
