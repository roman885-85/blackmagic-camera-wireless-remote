// Пробник: как ваш принтер печатает зацепление модуля 0,8 и посадку на вал 28BYJ-48.
// Планка с осями, большая шестерня 80 зубьев (как кольцо объектива), малая 18 зубьев (как на моторе).
// Большая — на центральную ось; малую переставлять по трём осям: «0» — расчётное межосевое 39,2 мм,
// «-.15» — ближе на 0,15 мм, «+.15» — дальше на 0,15 мм. Нужно найти ось, где пара крутится легко и почти без люфта.
// Отверстия A / B / C — посадка на вал 28BYJ-48 (A — туже, C — свободнее), проверить, когда будут моторы.
include <lib/gears.scad>

part = "all";      // all | plate | gear | pinion | assembly

m = 0.8; z1 = 18; z2 = 80; w = 6; bl = 0.1;
a = gear_center_dist(m, z1, z2);   // 39,2 мм
offs = [-0.15, 0, 0.15];
angs = [-30, 0, 30];
labels = ["-.15", "0", "+.15"];
peg_d = 5.0; bore = 5.35; t = 3; boss = 1;
dfit = [[5.05, 3.0], [5.15, 3.1], [5.25, 3.2]];
dlab = ["A", "B", "C"];

function peg(i) = [(a + offs[i]) * cos(angs[i]), (a + offs[i]) * sin(angs[i])];

module plate() {
  difference() {
    union() {
      linear_extrude(t) hull() {
        circle(r = 10, $fn = 64);
        for (i = [0:2]) rotate(angs[i]) translate([a + offs[i] + 14, 0]) circle(r = 8, $fn = 48);
      }
      for (p = concat([[0, 0]], [for (i = [0:2]) peg(i)])) translate(p) {
        cylinder(h = t + boss, d = 9, $fn = 48);                                    // шайба под шестернёй
        cylinder(h = t + boss + w + 0.6, d = peg_d, $fn = 48);                      // ось
        translate([0, 0, t + boss + w + 0.6]) cylinder(h = 0.6, d1 = peg_d, d2 = peg_d - 1.2, $fn = 48);
      }
    }
    for (i = [0:2]) rotate(angs[i]) translate([a + offs[i] + 14, 0, t - 0.6])
      linear_extrude(1) rotate(-angs[i]) text(labels[i], size = 3.5, halign = "center", valign = "center");
    for (i = [0:2]) rotate(angs[i]) translate([20, 0, -1])
      linear_extrude(t + 2) dshaft_2d(dfit[i][0], dfit[i][1]);
    for (i = [0:2]) rotate(angs[i]) translate([27, 0, t - 0.6])
      linear_extrude(1) rotate(-angs[i]) text(dlab[i], size = 3.5, halign = "center", valign = "center");
  }
}

module big_gear() {
  difference() {
    gear(m, z2, w, bl = bl, bore = bore);
    translate([0, 0, -1]) linear_extrude(w + 2) difference() {
      circle(r = gear_root_d(m, z2) / 2 - 3.5, $fn = 96);   // обод 3,5 мм под впадинами
      circle(r = 8, $fn = 48);
      for (i = [0:4]) rotate(i * 72) translate([0, -3]) square([40, 6]);
    }
  }
}

module small_gear() { gear(m, z1, w, bl = bl, bore = bore); }

if (part == "plate") plate();
if (part == "gear") big_gear();
if (part == "pinion") small_gear();
if (part == "all") {                     // всё на один стол принтера (~145 × 90 мм)
  plate();
  translate([100, 0, 0]) big_gear();
  translate([100, 46, 0]) small_gear();
}
if (part == "assembly") {                // как собрать: большая на центр, малая на ось «0»
  color("lightgray") plate();
  color("orange") translate([0, 0, t + boss]) rotate(180 / z2) big_gear();
  color("steelblue") translate(concat(peg(1), [t + boss])) rotate(180) small_gear();
}
