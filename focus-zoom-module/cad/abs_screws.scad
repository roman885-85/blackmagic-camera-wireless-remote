// FZ-1 — друковане кріплення з ABS, друга частина: гвинт і гайка з різьбою 1/4″-20, болт і гайка хомута.
// Планка 8, хомут і дно блока не змінюються: деталі стають на місце сталевих.
//   64 гвинт друкований — замість гвинтів 1/4″ планки (без шайби M6) і хомута; той самий, що B21 корпуса моста (lib/abs_screw.scad)
//   65 гайка блока — у гніздо дна блока замість гайки 1/4″; у неї йде і друкований, і сталевий гвинт 1/4″
//   66 болт хомута, 67 гайка хомута — замість гвинтів і гайок M5; три довжини — за товщиною ніжки
// Гвинти M3, M4 × 10 і вставки M3 — лише металеві: різьбу з таким кроком сопло 0,4 не друкує.
// Гвинт і болти друкуються лежачи, на зрізаному боці: розтяг іде вздовж шарів. Гайки — віссю вгору. Вісь — z, як у lib/abs_screw.scad.
include <lib/abs_screw.scad>
ap = "none";                            // screw | qnut | bolt | cnut — у положенні друку
bl = 37;                                // болт хомута: 37 | 44 | 52

// ---- 65 гайка блока: гніздо 11,3 під ключ × 5,6
q_a = 10.95; q_h = 5.5;
q_r = 2.68; q_t = .67; q_c = .2; q_f = .387;               // різьба 1/4″-20 із запасом 0,1–0,2 на друк
// ---- 66 болт хомута: отвори Ø5,5, цеківка Ø10,5 × 3; гніздо — під той самий шестигранник 4 мм, що й у гвинта M5
c_r = 2.55; c_e = 2.0;                  // стрижень; зріз трохи заходить у серцевину різьби — перший шар суцільний
c_p = 1.5; c_t = .5; c_c = .35; c_f = .3; c_tl = 16;        // різьба: крок, висота, вершина, бік; довжина від кінця
ch_r = 5.0; ch_h = 5.6;                 // головка
// ---- 67 гайка хомута: боковий паз 8,3 × 4,3, вісь за 4,7 від дна паза
k_w = 8.0; k_l = 9.0; k_h = 4.1; k_c = .2; k_x = .2;      // зазор у різьбі: по радіусу, по осі

module qnut() difference() {
  intersection() { cylinder(d = q_a / cos(30), h = q_h, $fn = 6); hull() { cyl(5.75, 6.2, 0, .45); cyl(6.2, 5.75, q_h - .45, q_h); } }
  translate([0, 0, -1]) thread(q_r, q_t, q_c, q_f, q_h + 2, u_p);
  cyl(3.5, q_r, -.01, .7); cyl(q_r, 3.5, q_h - .7, q_h + .01);
}
module cbolt(l = bl) { st = l - c_tl; difference() {
  intersection() {
    union() {
      hull() { cyl(ch_r - .25, ch_r, -.25, 0); cyl(ch_r, ch_r, -2, -.25); cyl(ch_r - .9, ch_r - .3, -ch_h, -ch_h + .7); }
      cyl(c_r + .2, c_r, -.01, .2); cyl(c_r, c_r, -.5, st - 1.5); cyl(c_r, c_r - c_t, st - 1.51, st + .1);
      intersection() { translate([0, 0, st - .5]) thread(c_r - c_t, c_t, c_c, c_f, c_tl + .5, c_p); union() { cyl(c_r + .02, c_r + .02, st - .5, l - .8); cyl(c_r + .02, c_r - .78, l - .81, l); } }
    }
    flat(c_e, -20, 80);
  }
  foot(c_e, 0); foot(c_e, -ch_h);
  translate([0, hx_u, -ch_h - .01]) { cylinder(d = hx / cos(30), h = hx_d, $fn = 6); cylinder(d1 = hx / cos(30) + .6, d2 = hx / cos(30), h = .3, $fn = 6); }
  relief(c_e, c_r);
  for (a = [18 : 36 : 342]) rotate(a) translate([ch_r + .2, 0, -ch_h - 1]) cylinder(r = .55, h = ch_h - 1.6, $fn = 24);
} }
module cnut() difference() {
  hull() { translate([0, 0, k_h / 2]) cube([k_l, k_w - .9, k_h - .6], center = true); translate([0, 0, k_h / 2]) cube([k_l - .9, k_w, k_h - .6], center = true); translate([0, 0, k_h / 2]) cube([k_l - .9, k_w - .9, k_h], center = true); }
  translate([0, 0, -1]) thread(c_r - c_t + k_c, c_t, c_c + k_x, c_f, k_h + 2, c_p);
  cyl(c_r + k_c + .1, c_r - c_t + k_c, -.01, .6); cyl(c_r - c_t + k_c, c_r + k_c + .1, k_h - .6, k_h + .01);
}
if (ap == "screw") screw_print();
if (ap == "qnut") qnut();
if (ap == "bolt") translate([ch_h, 0, c_e]) rotate([90, 0, 90]) cbolt();
if (ap == "cnut") cnut();
