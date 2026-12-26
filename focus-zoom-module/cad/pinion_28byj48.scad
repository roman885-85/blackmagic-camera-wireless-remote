// Шестерня на вал 28BYJ-48: 18 зубьев, модуль 0,8, зуб 6 мм, ступица Ø10 × 5,5.
// Глухое отверстие с лысками 7 мм со стороны ступицы: шестерню надевают до упора вала в дно,
// тогда зубья стоят на 0,5–1,5 мм впереди корпуса мотора (вал 9–10 мм) и не трут его.
// Печать как в STL: зубьями на стол, ступица вверх, без поддержек.
include <lib/gears.scad>

pz = 18; pm = 0.8; pw = 6; pbl = 0.1;
hub_d = 10; hub_l = 5.5;
hole_l = 7; lead = 1.0;            // глубина отверстия; первый 1 мм — круглый (там вал без лысок)
shaft_d = 5.15; shaft_flat = 3.1;  // по пробнику: A 5,05×3,0 / B 5,15×3,1 / C 5,25×3,2

module pinion_28byj48() {
  difference() {
    union() {
      gear(pm, pz, pw, bl = pbl);
      translate([0, 0, pw - 0.01]) cylinder(h = hub_l, d = hub_d, $fn = 64);
    }
    translate([0, 0, pw + hub_l - hole_l]) linear_extrude(hole_l + 1) dshaft_2d(shaft_d, shaft_flat);
    translate([0, 0, pw + hub_l - lead]) cylinder(h = lead + 1, d = shaft_d + 0.1, $fn = 48);
    translate([0, 0, pw + hub_l - 0.5]) cylinder(h = 0.51, d1 = shaft_d - 0.1, d2 = shaft_d + 0.9, $fn = 48);
  }
}

pinion_28byj48();
