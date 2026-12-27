// Мелочи для снимков моста: электролитический конденсатор Ø5 × 11 (вісь z, 0 — дно корпуса, 11 — бік выводов). OFF → mesh/, цвета — ключи материалов fzlib.
use <../../focus-zoom-module/cad/render/real_parts.scad>
part = "ecap5"; $fn = 64;   // ecap5 | m6x45 | nut_m6
module ecap5(d = 5, h = 11) {
  color("#1c2f6b") difference() { rotate_extrude() polygon([[0, 0.35], [1.9, 0.35], [1.9, 0], [2.2, 0], [2.42, .2], [2.5, .5], [2.5, h - 1.9], [2.32, h - 1.65], [2.32, h - 1.25], [2.5, h - 1], [2.5, h - .3], [2.3, h], [2.0, h], [0, h]]); translate([0, 0, 1]) rotate(150) translate([2.47, -.9, 0]) cube([1, 1.8, 7.2]); }
  color("#c9cfdc") translate([0, 0, 1]) rotate(150) intersection() { translate([2.2, -.9, 0]) cube([1, 1.8, 7.2]); cylinder(r = 2.5, h = 8); }
  color("#141517") translate([0, 0, h - .35]) cylinder(d = 4, h = .45);
}
if (part == "ecap5") ecap5();
// болт M6 × 45 із шестигранною головкою (DIN 933): z = 0 — опорна площина, головка вгору, стержень униз; гайка M6 (DIN 934): 0…5
module m6x45() color("#c4c9cf") { hexp(10, 4, .5); translate([0, 0, -45]) thread(6, 45.05, 1.0); }
if (part == "m6x45") m6x45();
if (part == "nut_m6") nutm(6, 10, 5);
