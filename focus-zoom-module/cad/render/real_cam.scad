// FZ-1 · подробные модели съёмочной техники вокруг привода — ТОЛЬКО для картинок (вид — по фото, габариты — как в rail.scad и
// overview.scad). Камера BMPCC 4K, клетка Tilta TA-T01-B, ручка TA-QRTH, объективы, голова, стойка.
// С 27.12.2026 в снимках вместо них точные модели real/*.cpp (размеры отличаются, голова выше на 37 мм); эти — для OFF=1 и check.scad.
// Оси rail.scad: X — вправо от оператора (к рукоятке), Y — вперёд по объективу, Z — вверх; 0 — ось объектива, y = 0 — торец дна клетки.
part = "camera"; $fn = 48;
cBody = "#1b1c1e"; cGrip = "#141517"; cCage = "#2a2b2e"; cPlate = "#8b8a86"; cLens = "#161718"; cRub = "#101112"; cGoldT = "#c9a45a"; cW = "#ecece8"; cGlass = "#0b0d18"; cGl2 = "#0b0d19"; cGl3 = "#0b0d1a"; cWin = "#0b0d17"; cIris = "#2c2d31";
cScr = "#07080a"; cMnt = "#9da0a4"; cRed = "#e2574c"; cHead = "#2e3034"; cHead2 = "#3c3e42"; cLogo = "#d98a2b"; cSt = "#303338"; cSt2 = "#202226"; cSteel = "#b4b7bc"; cGold = "#e0b050"; cBlk = "#232428";
fB = "Liberation Sans:style=Bold"; fR = "Liberation Sans"; fBI = "Liberation Sans:style=Bold Italic";

module xz(y, h) translate([0, y, 0]) rotate([90, 0, 0]) linear_extrude(h) children();        // контур (x, z), тело y−h … y
module fwd(p) translate(p) rotate([-90, 0, 0]) children();                                     // ось вперёд (+Y), «верх» текста — вниз
module face_f(p) translate(p) rotate([90, 0, 180]) children();                                 // надпись на грани, смотрящей вперёд (+Y)
module face_b(p) translate(p) rotate([90, 0, 0]) children();                                   // надпись на грани, смотрящей к оператору (−Y)
module rr(s, r) offset(r = r) offset(delta = -r) square(s, center = true);
module hexhole(af, h) translate([0, 0, -h]) cylinder(h = h + 0.1, d = af / cos(30), $fn = 6);
module capscrew(d = 3, dk = 5.5, k = 2) color(cBlk) difference() { hull() { cylinder(h = k - 0.3, d = dk, $fn = 32); cylinder(h = k, d = dk - 0.6, $fn = 32); } translate([0, 0, k]) hexhole(d * 0.8, k * 0.6); }
module phil(d = 3.4, c = cSteel) color(c) difference() { intersection() { cylinder(h = 1, d = d, $fn = 28); translate([0, 0, 1 - d * 0.9]) sphere(r = d * 0.9, $fn = 40); } for (a = [0, 90]) rotate(a) translate([0, 0, 1]) cube([d * 0.55, 0.5, 1], center = true); }
function cw(c) = len(search(c, " .,:il1|'-")) > 0 ? 0.46 : len(search(c, "mMWG∞О")) > 0 ? 1.12 : len(search(c, "ABCDEFHKNOPQRSTUVXYZ")) > 0 ? 0.98 : 0.80;
function cs(s, i) = i <= 0 ? 0 : cs(s, i - 1) + cw(s[i - 1]);
module arc_txt(s, r, y, size, c, a0 = 0, font = fB, sp = 1) color(c) let(t = cs(s, len(s))) for (i = [0 : len(s) - 1])   // по окружности, читается сверху от оператора
  rotate([0, a0 + ((cs(s, i) + cw(s[i]) / 2 - t / 2) * size * sp) / r * 180 / PI, 0]) translate([0, y, r]) linear_extrude(0.12) text(s[i], size = size, font = font, halign = "center", valign = "center");

// ================================================================ камера Blackmagic Pocket Cinema Camera 4K
body = [[106, -45.6], [110, -41], [110, 22], [105, 36], [92, 40.5], [58, 41.5], [42, 45.5], [30, 48.3], [-30, 48.3], [-44, 45], [-58, 41], [-66, 36], [-68, 30], [-68, -38], [-61, -46.5], [20, -47.7]];
module bprof(d = 0) offset(r = 3) offset(delta = -3 + d) polygon(body);
module body_shell() {
  hull() { xz(-9, 48) bprof(); xz(-4, 0.1) bprof(-6); xz(-73, 0.1) bprof(-3.5); }
  hull() { xz(-1.2, 12) polygon([[-20, 45], [20, 45], [35.5, 30], [40, 12], [40, -12], [33, -36], [22, -45.5], [-22, -45.5], [-33, -36], [-40, -12], [-40, 12], [-35.5, 30]]);   // «восьмиугольник» байонета
    xz(-0.1, 0.1) polygon([[-18, 42.5], [18, 42.5], [33, 28.5], [37, 11], [37, -11], [30.5, -34], [20.5, -43], [-20.5, -43], [-30.5, -34], [-37, -11], [-37, 11], [-33, 28.5]]); }
}
module grip_shell(d = 0) hull() { for (q = [[-44, -46.5], [14, -46], [34, -45]]) translate([0, 0, q[0]]) linear_extrude(0.1) offset(r = d) hull() { translate([80, 0]) circle(r = 12.8); translate([101, -5]) circle(r = 9); translate([99, -52]) circle(r = 10); translate([76, -44]) circle(r = 6); } }
module camera() {
  difference() {
    union() {
      color(cBody) { body_shell(); intersection() { hull() { grip_shell(0); translate([0, 0, 2.5]) grip_shell(-2.5); translate([0, 0, -2]) grip_shell(-1.5); } translate([60, -80, -47.7]) cube([60, 120, 90]); } }
      color(cGrip) intersection() { grip_shell(0.55); translate([66, -34, -41]) cube([60, 80, 60]); union() { for (k = [-60 : 1.9 : 90]) translate([90, 0, k]) rotate([0, 26, 0]) cube([90, 120, 1.15], center = true); translate([90, 0, -40.6]) cube([90, 120, 0.9], center = true); translate([90, 0, 18.6]) cube([90, 120, 0.9], center = true); } }
    }
    color(cBody) { fwd([0, -14, 0]) cylinder(h = 30, d = 41, $fn = 96);                                               // шахта байонета
      for (s = [[52.4, 7.5], [-51.4, 7]]) xz(4, 9) translate(s) polygon([[-9.5, 9], [-7, 13], [8, 13], [10, 10], [10, -8], [7, -12], [-6, -12], [-9.5, -8]]);        // ниши решёток
      xz(-71.4, 10) translate([6, -1]) rr([131, 78], 4);                                                                  // ниша экрана
      translate([-72, -57, 0]) xz2() rr2([33, 82], 6); }
  }
  // решётки забора воздуха: сетка
  for (s = [[52.4, 7.5], [-51.4, 7]]) { color("#101112") xz(-5.2, 0.6) translate(s) square([21, 27], center = true); color(cBody) xz(-3.4, 1.2) translate(s) difference() { polygon([[-9.5, 9], [-7, 13], [8, 13], [10, 10], [10, -8], [7, -12], [-6, -12], [-9.5, -8]]); for (i = [-7 : 7], j = [-9 : 9]) translate([i * 1.5 + (j % 2 == 0 ? 0 : 0.75), j * 1.3]) circle(d = 1.0, $fn = 6); } }
  // байонет MFT, матрица, контакты, кнопка снятия
  color(cMnt) fwd([0, -0.4, 0]) difference() { union() { cylinder(h = 3.4, d = 61, $fn = 120); } translate([0, 0, -1]) cylinder(h = 6, d = 39.6, $fn = 96); translate([0, 0, 3.1]) difference() { cylinder(h = 1, d = 45, $fn = 96); translate([0, 0, -1]) cylinder(h = 3, d = 44, $fn = 96); } }
  color("#0c0c0d") fwd([0, -13, 0]) difference() { cylinder(h = 14, d = 40.8, $fn = 96); translate([0, 0, 1]) cylinder(h = 14, d = 37.4, $fn = 96); translate([0, 0, -0.5]) linear_extrude(3) square([25, 19], center = true); } color(cGlass) xz(-12.4, 0.4) square([25, 19], center = true); color("#22383d") xz(-12.3, 0.1) square([18.96, 10.6], center = true);
  for (i = [0 : 10]) rotate([0, 180 - 26 + i * 5.2, 0]) translate([0, -1.2, 16.6]) rotate([-90, 0, 0]) color(cGold) { cylinder(h = 1.4, d = 1.3, $fn = 16); translate([0, 0, 1.4]) sphere(d = 1.3, $fn = 14); }
  for (sx = [-1, 1], sz = [-1, 1]) fwd([sx * 16, 2.8, sz * 21]) phil(4.2); color(cRed) fwd([24.6, 2.9, 9]) cylinder(h = 0.3, d = 2.6, $fn = 28); color(cMnt) fwd([-25.4, 2.9, 0]) cylinder(h = 0.9, d = 2.8, $fn = 28);
  color(cBody) hull() { fwd([-35, -2, 0]) translate([0, 0, 0]) linear_extrude(3.6) rr([7.5, 21], 2); fwd([-35, -2, 0]) linear_extrude(4.4) rr([5.5, 19], 1.5); } for (x = [-20.5, 20.5]) fwd([x, -0.6, 27.6]) capscrew(2, 3.4, 1.0);
  // кнопки, колесо, лампа, микрофоны, логотип
  translate([83, 5, 34.2]) rotate([-28, 0, 0]) { color(cBlk) linear_extrude(2.6) scale([1, 0.62]) circle(d = 10); color(cRed) translate([0, 0, 2.2]) linear_extrude(0.7) scale([1, 0.62]) difference() { circle(d = 8.6); circle(d = 6.4); } color(cBody) translate([0, 0, 2.2]) linear_extrude(0.9) scale([1, 0.62]) circle(d = 6.4); }
  translate([98, 1, 33.6]) rotate([-28, 0, 0]) { color(cBlk) linear_extrude(2.6) scale([1, 0.62]) circle(d = 8.4); color(cW) translate([0, 0, 2.6]) linear_extrude(0.06) scale([1, 0.7]) difference() { circle(d = 3.4); circle(d = 2.4); } }
  color("#0c0c0d") translate([88, 12.2, 25.6]) rotate([90, 0, 8]) translate([0, 0, -1]) linear_extrude(2) rr([16, 5], 1.6); color(cBlk) translate([88, 9.0, 25.6]) rotate([0, 90, 8]) difference() { cylinder(h = 13, d = 9.2, center = true); for (a = [0 : 20 : 340]) rotate(a) translate([4.7, 0, 0]) cube([0.9, 0.7, 14], center = true); }
  for (i = [0 : 2]) translate([64 + i * 11, -22 - i * 1.5, 40.6]) { color(cBlk) cylinder(h = 1.6, d = 7.2); color(cW) translate([0, 0, 1.6]) linear_extrude(0.05) text(["ISO", "S", "WB"][i], size = 1.8, font = fB, halign = "center", valign = "center"); }
  fwd([50, -5.8, 34.6]) { color(cBlk) cylinder(h = 1.4, d = 7.4); color("#5a0f0c") translate([0, 0, 0.4]) cylinder(h = 1.3, d = 5.0); } color("#c9ccd0") translate([-50, -7.4, 39.2]) rotate([90 - 40, 0, 180 + 6]) linear_extrude(1.2) offset(r = 1.2) polygon([[-7, -1.4], [7, -1.8], [6, 1.6], [-5, 1.8]]);
  translate([0, -9.4, 46.9]) rotate([18, 0, 180]) { color(cW) translate([1.5, 0, 0.3]) linear_extrude(0.9) text("Blackmagicdesign", size = 2.6, font = fR, halign = "center", valign = "center"); color(cLogo) for (k = [-1 : 1]) translate([-15.5, k * 1.9, 0.3]) linear_extrude(0.9) difference() { rr([1.7, 1.6], 0.3); rr([1.0, 0.9], 0.15); } }
  // тыльная сторона: экран 5", кнопки
  color(cBlk) hull() { xz(-70.5, 3) translate([6, -1]) rr([130, 77], 4); xz(-70.5, 5) translate([6, -1]) rr([128, 75], 3); } color(cScr) xz(-75.4, 0.35) translate([6, -1]) rr([124, 71], 1.5);
  for (q = [[88, 26, "HFR"], [88, 15, "MENU"], [88, -2, "ISO"], [88, -10, "IRIS"], [88, -18, "FOCUS"], [88, -26, "PLAY"]]) { color(cBlk) hull() { xz(-71.6, 2) translate([q[0], q[1]]) rr([10, 6], 1.4); xz(-71.6, 2.7) translate([q[0], q[1]]) rr([8.6, 4.8], 1.1); } color(cW) face_b([q[0], -74.26, q[1]]) linear_extrude(0.08) text(q[2], size = 1.5, font = fB, halign = "center", valign = "center"); }
  // левый бок: разъёмы под дверцами
  port_side();
}
module xz2() rotate([90, 0, 90]) children();                                   // контур (y, z) → тело вдоль +X
module rr2(s, r) translate([0, 0]) linear_extrude(6) translate([12, 0]) rr(s, r);
module port_side() translate([-66, 0, 0]) rotate([90, 0, -90]) {               // плоскость бока: x = −y камеры, y = z; +Z — наружу
  color("#0f1011") translate([45, 0, -0.2]) linear_extrude(0.4) rr([31, 80], 5);
  for (p = [[42.6, 31.5], [44, 19.5]]) translate([p[0], p[1], 0]) { color(cSteel) difference() { cylinder(h = 1.6, d = 8); translate([0, 0, -1]) cylinder(h = 5, d = 5.6); } color(cBlk) difference() { cylinder(h = 1.2, d = 6); translate([0, 0, 0.3]) cylinder(h = 3, d = 3.6); } }
  translate([46, 1.5, 0]) { color(cSteel) linear_extrude(1.4) difference() { rr([6.2, 15.6], 1); rr([5.2, 14.6], 0.7); } color(cBlk) translate([0.4, 0, 0]) linear_extrude(1.0) square([1.8, 12], center = true); }
  translate([37.5, -14, 0]) { color(cSteel) difference() { cylinder(h = 2, d = 10.4); translate([0, 0, 0.4]) cylinder(h = 4, d = 7.6); } color(cBlk) cylinder(h = 1.2, d = 7.6); color(cGold) for (s = [-1, 1]) translate([s * 1.5, 0, 0]) cylinder(h = 1.8, d = 1.1, $fn = 14); }
  translate([51, -16.5, 0]) { color(cSteel) linear_extrude(1.2) difference() { rr([3.4, 9.2], 1.6); rr([2.6, 8.4], 1.2); } color(cBlk) linear_extrude(0.9) square([0.8, 6.4], center = true); }
  translate([43, -29.4, 0]) { color(cSteel) difference() { cylinder(h = 2.4, d = 14.2); translate([0, 0, 0.4]) cylinder(h = 4, d = 11); } color(cBlk) cylinder(h = 1.4, d = 11); color(cGold) for (a = [30, 150, 270]) rotate(a) translate([2.6, 0, 0]) cylinder(h = 2, d = 1.2, $fn = 14); }
}

// ================================================================ клетка Tilta TA-T01-B
module hol(p, d = 5, h = 30, ax = [0, 0, 0]) translate(p) rotate(ax) cylinder(h = h, d = d, center = true, $fn = 24);
module cage() {
  color(cCage) {
    difference() {                                                              // дно с блоком опоры объектива и «ласточкиным хвостом»
      union() {
        translate([-77, -85, -54.9]) linear_extrude(7.2) offset(r = 4) offset(delta = -4) polygon([[0, 0], [196, 0], [196, 60], [180, 85], [0, 85]]);
        translate([-21.5, -12, -57]) cube([43, 12, 6.9]);
        translate([0, 0, 0]) rotate([90, 0, 0]) translate([0, 0, 0]) linear_extrude(85) polygon([[-56.7, -57.4], [-52.4, -61.7], [34.3, -61.7], [38.6, -57.4], [34.6, -54.8], [-52.7, -54.8]]);
      }
      for (x = [-14, 14]) hol([x, 0, -53.3], 4.3, 22, [90, 0, 0]); for (x = [41.4, -44.9]) { hol([x, 0, -51.3], 5.9, 26, [90, 0, 0]); hol([x + 7.5 * sign(x), 0, -51.3], 3.7, 14, [90, 0, 0]); }
      for (x = [-60 : 15 : 105]) if (abs(x - 45) > 3) hol([x, -18, -50], 5.2); for (x = [58 : 15 : 110]) hol([x, -66, -50], 5.2); translate([64, -58, -60]) linear_extrude(20) translate([17, 14]) rr([34, 14], 4); translate([-70, -76, -48.2]) cube([170, 66, 3]);
    }
    difference() {                                                              // верхняя пластина
      union() { translate([-72, -66, 49.2]) linear_extrude(6) offset(r = 3) offset(delta = -3) polygon([[0, 6], [16, 0], [150, 0], [186, 12], [186, 40], [150, 50], [112, 58], [36, 58], [22, 52], [0, 50]]); translate([-27, -50, 55]) linear_extrude(2.6) rr2d([54, 40], 3, [27, 20]); }
      for (x = [-60 : 12 : 100], y = [-54, -42, -30, -18]) if (abs(x) > 28 && !(x > 60 && y == -18)) hol([x, y, 52], (x / 12) % 2 == 0 ? 4.4 : 5.9);
      translate([-9.3, -60, 55.4]) cube([18.6, 44, 6]); translate([48, -66, 48]) linear_extrude(12) translate([20, 8]) rr([26, 7], 3); hol([-20, -42, 52], 5.9); hol([20, -42, 52], 5.9); hol([-20, -22, 52], 5.9); hol([20, -22, 52], 5.9);
    }
    for (s = [-1, 1]) translate([s * 11.4 - 2.1, -50, 57.4]) cube([4.2, 40, 1.8]);                                              // губы холодного башмака
    difference() {                                                              // бок со стороны разъёмов: рама с вырезом
      union() { cagebar([[-73, -14, -52], [-73, -14, 40], [-60, -20, 52.2]], 8, 14); cagebar([[-73, -70, -52], [-73, -70, 40], [-60, -58, 52.2]], 8, 14); hull() { translate([-77, -77, -54.9]) cube([8, 70, 8]); translate([-77, -72, -44]) cube([8, 60, 2]); } hull() { translate([-77, -74, 38]) cube([8, 64, 3]); translate([-64, -66, 49.2]) cube([4, 52, 6]); } }
      for (z = [-34 : 11 : 34]) { hol([-73, -14, z], 5.2, 20, [0, 90, 0]); hol([-73, -70, z], 4.3, 20, [0, 90, 0]); } hol([-66, -42, 46], 5.9, 30, [0, 135, 0]);
    }
    difference() {                                                              // бок со стороны рукоятки: узкая стойка сзади
      union() { cagebar([[115, -70, -52], [115, -70, 34], [100, -56, 52.2]], 8, 16); translate([111, -80, -54.9]) cube([8, 34, 12]); }
      for (z = [-34 : 11 : 26]) hol([115, -70, z], 5.2, 20, [0, 90, 0]);
    }
  }
  color(cPlate) difference() { hull() { translate([-26, -9, 48.4]) cube([52, 5, 8.6]); translate([-22, -9, 57]) cube([44, 3, 1.6]); } } color("#1d1d1c") face_f([0, -4.05, 52.6]) linear_extrude(0.12) text("TILTA", size = 5.2, font = fB, halign = "center", valign = "center", spacing = 1.15);
  for (p = [[-73, -14, 45], [-73, -70, 45]]) translate([-77.2, p[1], 42]) rotate([0, -90, 0]) capscrew(4, 7, 2.4); translate([119.2, -70, 38]) rotate([0, 90, 0]) capscrew(4, 7, 2.4);
}
module rr2d(s, r, c) translate(c) rr(s, r);
module cagebar(p, tx, ty) for (i = [0 : len(p) - 2]) hull() for (q = [p[i], p[i + 1]]) translate(q) cube([tx, ty, 6], center = true);

// ================================================================ ручка Tilta TA-QRTH: верх — z 127,3, y −95…48, ось x = 21; приёмники холодного башмака — на концах
module handle() translate([21, 0, 0]) {
  zt = 48.3 + 8 + 71;
  color(cCage) {
    difference() { union() { hull() for (y = [-83, 36]) translate([0, y, zt - 8]) rotate([0, 90, 0]) cylinder(h = 15, d = 13, center = true); for (y = [-95, 26]) translate([-9.5, y, zt - 13]) cube([19, 22, 9]); translate([-11, -95, zt - 5]) cube([22, 22, 5]); translate([-11, 26, zt - 5]) cube([22, 22, 5]); }
      for (y = [-95, 26]) { translate([-9.3, y - 1, zt - 4]) cube([18.6, y < 0 ? 24 : 24, 2.2]); translate([-6.25, y - 1, zt - 4]) cube([12.5, 24, 6]); } for (y = [-62 : 13 : 18]) hol([0, y, zt - 8], y % 2 == 0 ? 5.2 : 6, 30); for (y = [-55 : 13 : 14]) hol([0, y, zt - 8], 4, 30, [0, 90, 0]); }
    difference() { hull() { translate([-8, -14, zt - 14]) cube([16, 20, 2]); translate([-8, -20, zt - 54]) cube([16, 18, 2]); } for (k = [0 : 2]) hol([0, -6 - k * 2.4, zt - 24 - k * 11], 7, 30, [0, 90, 0]); }
    hull() { translate([-8, -20, zt - 54]) cube([16, 18, 2]); translate([-13, -40, zt - 66]) cube([26, 42, 3]); } difference() { translate([-22, -48, 57.6]) cube([44, 56, 8]); hol([0, -40, 60], 6); }
  }
  color(cPlate) { translate([8.2, -10, zt - 40]) cube([0.8, 0.1, 0.1]); translate([-9.9, -48, zt - 11.2]) cube([19.8, 52, 6.4]); } color("#1d1d1c") translate([10.05, -22, zt - 8]) rotate([90, 0, 90]) linear_extrude(0.1) text("TILTA", size = 3.6, font = fB, halign = "center", valign = "center", spacing = 1.2);
  translate([22, -20, 61.6]) rotate([0, 90, 0]) { color(cBlk) cylinder(h = 5, d = 8); translate([0, 0, 3]) color(cCage) hull() { cylinder(h = 4, d = 9); translate([-22, 6, 1]) cylinder(h = 3, d = 5); } }
}

// ================================================================ объективы
module seg(y, l, d, c = cLens) color(c) fwd([0, y, 0]) hull() { translate([0, 0, 0.25]) cylinder(h = l - 0.5, d = d, $fn = 160); cylinder(h = l, d = d - 0.5, $fn = 160); }
module cone(y, l, d1, d2, c = cLens) color(c) fwd([0, y, 0]) cylinder(h = l, d1 = d1, d2 = d2, $fn = 160);
module ribs(y, l, d, n, dp = 0.7, duty = 0.55, c = cRub) color(c) fwd([0, y, 0]) { cylinder(h = l, d = d - 2 * dp, $fn = 160); for (i = [0 : n - 1]) rotate(i * 360 / n) translate([d / 2 - dp, 0, 0]) hull() { translate([-0.3, -PI * d / n * duty / 2, 0.3]) cube([0.1, PI * d / n * duty, l - 0.6]); translate([dp - 0.12, -PI * d / n * duty / 2 + 0.2, 0.5]) cube([0.1, PI * d / n * duty - 0.4, l - 1.0]); } }
module blocks(y, l, d, n, rows, dp = 0.9) for (k = [0 : rows - 1]) ribs(y + k * l / rows + 0.15, l / rows - 0.3, d, n, dp, 0.80);
// передний узел объектива: резьба под фильтр, кольцо с надписью, прижимное кольцо, три линзы в глубине, ступенчатая бленда, лепестки диафрагмы
module ring_txt(s, R, y, size, c = cW, a0 = 0, sp = 1) color(c) let(t = cs(s, len(s)), w = t * size * 0.0 + 1) translate([0, y, 0]) rotate([90, 0, 180]) for (i = [0 : len(s) - 1]) let(a = (cs(s, i) + cw(s[i]) / 2 - t / 2) * size * sp * 180 / PI / R + a0) rotate(-a) translate([0, R - size * 0.36, 0]) linear_extrude(0.07) text(s[i], size = size, font = fB, halign = "center");
module meniscus(d, sf, sb, th) { rf = (d * d / 4 + sf * sf) / (2 * sf); rb = (d * d / 4 + sb * sb) / (2 * sb); difference() { intersection() { translate([0, 0, sf - rf]) sphere(r = rf, $fn = 220); translate([0, 0, -th]) cylinder(h = th + sf + 1, d = d, $fn = 160); } translate([0, 0, -th + sb - rb]) sphere(r = rb, $fn = 160); } }
module cavity(y, dg, L) color(cRub) fwd([0, y - L, 0]) { n = 11; for (k = [0 : n - 1]) translate([0, 0, L * k / n]) cylinder(h = L / n * 0.55 + 0.01, d = dg * (0.52 + 0.46 * k / (n - 1)) + 1.0, $fn = 120); for (k = [0 : n - 1]) translate([0, 0, L * k / n]) cylinder(h = L / n + 0.01, d = dg * (0.52 + 0.46 * k / (n - 1)), $fn = 120); }
module optics(y, d, df, dg, lab, sz, L = 27) {
  yn = y - 4.6;                                          // плоскость кольца с надписью
  color(cLens) fwd([0, y - 8, 0]) difference() { hull() { cylinder(h = 7.6, d = d, $fn = 200); cylinder(h = 8, d = d - 0.8, $fn = 200); } translate([0, 0, 3.4]) cylinder(h = 9, d = df - 0.9, $fn = 200); translate([0, 0, -1]) cylinder(h = 9, d = dg + 1.2, $fn = 160); for (k = [0 : 4]) translate([0, 0, 4.2 + k * 0.75]) cylinder(h = 0.36, d = df + 0.2, $fn = 160); translate([0, 0, 7.55]) cylinder(h = 1, d1 = df - 0.9, d2 = df + 0.8, $fn = 160); }
  color(cRub) fwd([0, yn - 1.2, 0]) difference() { cylinder(h = 1.2, d = df - 1.0, $fn = 200); translate([0, 0, -1]) cylinder(h = 4, d = dg + 3.0, $fn = 160); }
  color(cLens) fwd([0, yn - 1.4, 0]) difference() { union() { cylinder(h = 1.7, d = dg + 2.8, $fn = 160); translate([0, 0, 1.69]) cylinder(h = 0.35, d1 = dg + 2.8, d2 = dg + 2.0, $fn = 160); } translate([0, 0, -1]) cylinder(h = 5, d1 = dg - 1.0, d2 = dg - 0.6, $fn = 160); translate([0, 0, 1.3]) cylinder(h = 2, d1 = dg - 0.6, d2 = dg + 1.8, $fn = 160); for (a = [90, 270]) rotate(a) translate([dg / 2 + 1.2, 0, 2.2]) cube([2.4, 1.5, 1.6], center = true); }
  ring_txt(lab, (df + dg + 2) / 4 - 0.1, yn, sz);
  fwd([0, yn - 1.0, 0]) { color(cGlass) meniscus(dg, dg * 0.085, dg * 0.045, 2.2); translate([0, 0, -L * 0.36]) color(cGl2) meniscus(dg * 0.80, dg * 0.10, dg * 0.03, 2.0); translate([0, 0, -L * 0.70]) color(cGl3) meniscus(dg * 0.62, dg * 0.05, dg * 0.09, 1.6); }
  color(cIris) fwd([0, yn - L + 1.2, 0]) difference() { cylinder(h = 0.5, d = dg * 0.56, $fn = 80); for (k = [0 : 6]) rotate(k * 360 / 7) translate([0, 0, 0.36]) rotate([0, 0, 24]) translate([0, dg * 0.10, 0]) cube([dg * 0.3, 0.12, 1]); translate([0, 0, -1]) cylinder(h = 3, d = dg * 0.30, $fn = 7); }
}
module bored(y, dg, L = 27) difference() { union() children(); cavity(y - 5.4, dg, L); color(cRub) fwd([0, y - 7.9, 0]) cylinder(h = 20, d = 200); }
module adapter(y, l, d, t) { color(cMnt) fwd([0, y, 0]) cylinder(h = 2.2, d = d - 2, $fn = 120); seg(y + 2.2, l * 0.35, d); ribs(y + 2.2 + l * 0.35, l * 0.25, d, 60, 0.5); seg(y + 2.2 + l * 0.6, l * 0.4 - 4, d); color(cMnt) fwd([0, y + l - 1.8, 0]) cylinder(h = 1.8, d = d - 1, $fn = 120); arc_txt(t, d / 2 - 0.02, y + 2.2 + l * 0.18, 3, cW, 0, fB); color(cRed) translate([0, y + l - 3, d / 2 - 0.4]) sphere(d = 1.8, $fn = 20); }
module nikon() {
  adapter(3, 27.25, 66, "NIKON F → MFT"); optics(115.25, 71.5, 67, 50, "Nikon  DX  AF-S NIKKOR 16-85mm 1:3.5-5.6G ED   VR  SWM  IF  Aspherical   Ø67", 2.35); bored(115.25, 50) { cone(30.25, 4, 61, 68); seg(34.25, 21, 68); ribs(55.25, 9, 72, 96, 0.9, 0.58); seg(64.25, 3, 71); seg(67.25, 17, 70); seg(84.25, 4, 71); blocks(88.25, 16, 72, 60, 5); seg(104.25, 2, 71); seg(106.25, 3, 71.5); seg(109.4, 2.2, 70.6); }
  for (i = [0 : 5]) arc_txt(["16", "24", "35", "50", "70", "85"][i], 35.48, 86.2, 2.7, cW, [0, -13, -26, -39, -52, -58.5][i], fB); color(cW) { translate([0, 82.4, 34.97]) cylinder(h = 0.12, d = 1.3, $fn = 20); translate([0, 105.4, 35.4]) cylinder(h = 0.2, d = 1.4, $fn = 20); }
  arc_txt("Nikon", 35, 77.6, 3.3, cGoldT, -25, fBI); arc_txt("AF-S NIKKOR 16-85mm 1:3.5-5.6G ED", 35, 70.2, 2.0, cGoldT, 0, fB, 0.98); color(cGoldT) rotate([0, 25, 0]) translate([0, 77.6, 34.9]) linear_extrude(0.22) difference() { rr([8.6, 5.6], 0.6); text("DX", size = 3.3, font = fB, halign = "center", valign = "center"); }
  color(cWin) intersection() { fwd([0, 73.8, 0]) difference() { cylinder(h = 7.6, d = 70.4, $fn = 160); translate([0, 0, -1]) cylinder(h = 10, d = 68, $fn = 120); } translate([-10, 60, 20]) cube([20, 30, 30]); } arc_txt("5  ∞  1.", 35.2, 77.6, 2.4, cW, 0, fR); color(cGoldT) rotate([0, 0, 0]) intersection() { fwd([0, 72.0, 0]) difference() { cylinder(h = 0.45, d = 70.3, $fn = 160); translate([0, 0, -1]) cylinder(h = 3, d = 69.6, $fn = 120); } translate([-24, 60, 10]) cube([48, 30, 40]); }
  translate([0, 44, 33.9]) { color(cBlk) linear_extrude(0.5) rr([13, 6.4], 0.8); color(cGoldT) translate([0, 0, 0.5]) linear_extrude(0.1) text("VR", size = 3.8, font = fB, halign = "center", valign = "center"); } color(cW) translate([0, 33.4, 32.9]) sphere(d = 1.4, $fn = 18);
  for (q = [[41, "M/A — M"], [49, "VR  ON — OFF"]]) rotate([0, -68, 0]) translate([0, q[0], 33.2]) { color(cBlk) linear_extrude(1.4) rr([15, 6], 1); color("#3c3e42") translate([-2.6, -0.6, 1.4]) linear_extrude(1.2) rr([4, 3.4], 0.5); color(cW) translate([0, 2.1, 1.4]) linear_extrude(0.06) text(q[1], size = 1.3, font = fB, halign = "center", valign = "center"); }
}
module lumix() {
  optics(70, 50, 46, 32, "LUMIX G VARIO 1:4.0-5.6/35-100 ASPH.   MEGA O.I.S.   Ø46", 1.9, 20); bored(70, 32, 20) { color(cMnt) fwd([0, 3, 0]) cylinder(h = 1.6, d = 51, $fn = 120); seg(4.6, 10.4, 52.5); seg(15, 4.6, 54.8, "#3c3e42"); ribs(19.6, 15.7, 55.5, 72, 0.7, 0.62); seg(35.3, 3.7, 53); ribs(39, 5, 55.5, 110, 0.55, 0.55); seg(44, 3.3, 54); cone(47.3, 16.7, 43.5, 43.2); seg(64, 2.6, 50); }
  for (i = [0 : 4]) arc_txt(["35", "45", "60", "80", "100"][i], 26.48, 37.2, 2.2, cW, [-10, 8, 24, 38, 52][i], fB); arc_txt("LUMIX G VARIO  1:4.0-5.6/35-100", 26.2, 9.6, 2.2, cW, 0, fB); color(cRed) translate([0, 6.2, 25.9]) sphere(d = 1.6, $fn = 18);
}
module olympus() {
  adapter(3, 19.42, 65, "4/3 → MICRO 4/3"); optics(101.4, 61, 58, 42, "OLYMPUS DIGITAL   ZUIKO DIGITAL 14-45mm 1:3.5-5.6   Ø58", 2.1, 24); bored(101.4, 42, 24) { cone(22.42, 4, 64, 68); seg(26.42, 7, 68); seg(33.42, 1, 70); blocks(34.42, 21, 71.4, 66, 7, 0.8); seg(55.42, 2, 70); seg(57.42, 17, 70.1); seg(74.42, 1, 70); ribs(75.42, 12, 70.8, 100, 0.8, 0.55); seg(87.42, 5, 66); seg(92.42, 4, 61); }
  for (i = [0 : 4]) arc_txt(["14", "18", "25", "35", "45"][i], 35.02, 60.4, 2.7, cW, [-28, -14, 2, 18, 32][i], fB); arc_txt("OLYMPUS", 35.03, 69.6, 3.4, cW, 0, fB); arc_txt("ZUIKO DIGITAL 14-45mm 1:3.5-5.6", 35.03, 64.8, 1.9, cW, 0, fR); color(cPlate) fwd([0, 73.0, 0]) cylinder(h = 0.9, d = 70.3, $fn = 160);
}

// ================================================================ голова Zifon YT-1500 Pro и стойка — условно по габаритам overview.scad (ось поворота x 0, y −40)
z0 = -61.7; sp_z = z0 - 80;
module head() translate([0, -40, 0]) {
  color(cHead) { hull() { translate([-45, -26, z0 - 16]) linear_extrude(12) offset(r = 5) offset(delta = -5) square([90, 52]); translate([-43, -24, z0 - 16]) linear_extrude(15) offset(r = 5) offset(delta = -5) square([86, 48]); }
    translate([0, 0, sp_z]) hull() { translate([0, 0, 1.5]) cylinder(h = 36, d = 92, $fn = 120); cylinder(h = 42, d = 86, $fn = 120); } }
  color(cHead2) { translate([0, 0, z0 - 38]) cylinder(h = 23, d = 52, $fn = 96); for (s = [-1, 1]) translate([s * 31, 0, z0 - 8]) rotate([0, 90, 0]) cylinder(h = 32, d = 34, center = true, $fn = 72); } color("#101112") translate([0, 0, sp_z + 26]) cylinder(h = 1.4, d = 92.3, $fn = 120);
  color(cSt2) { translate([-30, -22, z0 - 1.2]) linear_extrude(1.2) rr2d([60, 44], 3, [30, 22]); for (s = [-1, 1]) translate([s * 47.6, 0, z0 - 8]) rotate([0, s * 90, 0]) cylinder(h = 3, d = 22, $fn = 60); translate([0, 0, z0 - 26]) for (a = [0 : 12 : 348]) rotate(a) translate([26, 0, 0]) cylinder(h = 6, d = 1.4, $fn = 8, center = true); }
  color(cScr) rotate(-90) translate([45.6, 0, sp_z + 13]) rotate([90, 0, 90]) linear_extrude(0.9) rr([22, 11], 1.5); color(cW) for (k = [-1, 1]) rotate(-90 + k * 24) translate([46.05, 0, sp_z + 13]) rotate([90, 0, 90]) linear_extrude(0.12) difference() { circle(d = 6); circle(d = 5); } color(cW) rotate(-90) translate([46.05, 0, sp_z + 34]) rotate([90, 0, 90]) linear_extrude(0.12) text("ZIFON", size = 4, font = fB, halign = "center", valign = "center", spacing = 1.2);
}
leg_az = [90, 210, 330]; leg_sp = 22; leg_top = sp_z - 16;
module stand(L = 270) translate([0, -40, 0]) {
  color(cSt) translate([0, 0, sp_z - 26]) hull() { translate([0, 0, 2]) cylinder(h = 20, d = 104, $fn = 120); cylinder(h = 26, d = 96, $fn = 120); } color(cSt2) translate([0, 0, sp_z - 9]) cylinder(h = 4, d = 105, $fn = 120);
  for (az = leg_az) rotate(az) translate([42, 0, leg_top]) rotate([0, -leg_sp, 0]) {
    color(cSt2) hull() { translate([-9, -16, -6]) cube([22, 32, 18]); translate([-6, -14, 10]) cube([16, 28, 6]); } color(cSteel) translate([2, 0, 4]) rotate([90, 0, 0]) cylinder(h = 36, d = 7, center = true, $fn = 32);
    color(cSt) translate([0, 0, -L]) cylinder(h = L, d = 28, $fn = 72); color(cSt2) { translate([0, 0, -26]) cylinder(h = 20, d = 31, $fn = 72); translate([0, 0, -L]) cylinder(h = 8, d = 28.6, $fn = 72); }
  }
}
module ssd() translate([-46, -62, 57.4]) { color(cHead2) hull() { translate([0, 4, 0]) cube([14, 40, 10]); translate([1, 5, 0]) cube([12, 38, 11]); } }

if (part == "camera") camera(); if (part == "cage") cage(); if (part == "handle") handle(); if (part == "nikon") nikon(); if (part == "lumix") lumix(); if (part == "olympus") olympus(); if (part == "head") head(); if (part == "stand") stand();
