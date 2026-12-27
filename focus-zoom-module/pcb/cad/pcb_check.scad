// FZ-1 · заводські плати в коробці: перевірки зіткнень. Коробка, модулі, гнізда, кріплення — з робочого ../../cad/control_box.scad (там нічого не змінюється).
// Запуск усіх перевірок: python3 ../tools/check_cad.py       одна: openscad -D n=1 -D chk=1 pcb_check.scad
// Кожна перевірка — спільний об'єм двох тіл; має бути порожньо. ez — підйом плати на 0,02 мм, щоб не рахувати дотик до стовпчиків.
use <../../cad/control_box.scad>
include <boards.scad>
n = 2;              // 1 — одностороння, 2 — двостороння
chk = 0;            // 0 — показати все
dx = 0; dy = 0;     // зсув плати: запас на неточність
ez = 0.02;
gy = 0; tilt = 30;  // gy = 1 — у F1 вивідний MF-R050 (лише одностороння), нахилений на tilt градусів до задньої стінки
zb = 9.5; zt = 11.1; tail = 1.0;      // низ і верх плати; виводи знизу — не довші за 1 мм
thru = n == 1 ? thru1 : thru2; chip = n == 1 ? chip1 : chip2; smd = n == 1 ? smd1 : smd2; cap = n == 1 ? cap1 : cap2; jump = n == 1 ? jump1 : [];
$fn = 24;

module oval(w, h, e = 0) hull() { r = min(w, h) / 2; for (s = [-1, 1]) translate([s * max(0, (w - h) / 2), s * max(0, (h - w) / 2)]) circle(r = r + e); }
module at(p) translate([p[0], p[1], 0]) children();
module plate() color("#1c6b34") translate([0, 0, zb]) linear_extrude(zt - zb) difference() {
  translate([-42.3, -16]) offset(r = 1) square([71.3, 32]);
  for (h = holes) at(h) circle(d = 3.2); for (p = thru) at(p) circle(d = p[4]);
}
// пайка виводу знизу: конус від площадки до кінця виводу; у D13 маска лишає відкритою тільки праву половину
module joint(p, top) color("#c9ccd0") at(p) if (top) translate([0, 0, zt]) linear_extrude(0.8, scale = 0.45) oval(p[2], p[3]);
  else hull() { translate([0, 0, zb - 0.05]) linear_extrude(0.05) if (p[5] == "U1.D13") { intersection() { circle(d = p[2]); translate([-0.33, -2]) square(4); } circle(r = 0.62); } else oval(p[2], p[3]);
    translate([0, 0, zb - tail]) cylinder(h = 0.05, r = 0.35); }
module joints() { for (p = thru) joint(p, false); if (n == 2) for (p = thru) if (p[5][0] == "X" || p[5][0] == "C") joint(p, true); }
module chips() for (c = chip) color(c[7][0] == "R" ? "#222" : c[7][0] == "C" ? "#b89a74" : "#1a1a1a") at(c) translate([0, 0, c[6] > 0 ? zt : zb - c[5]]) rotate(c[2]) translate([-c[3] / 2, -c[4] / 2, 0]) cube([c[3], c[4], c[5]]);
module fillets() color("#c9ccd0") for (p = smd) at(p) translate([0, 0, p[5] > 0 ? zt : zb - 0.5]) rotate(p[4]) translate([-p[2] / 2, -p[3] / 2, 0]) cube([p[2], p[3], 0.5]);
module caps() color("#1e3a8a") for (c = cap) at(c) translate([0, 0, zt]) cylinder(h = 11, d = 6.3, $fn = 48);
module wire(a, b, d) hull() { translate(a) sphere(d = d); translate(b) sphere(d = d); }
module jumpers(od = 1.12) for (j = jump) color("#e8a317") { z = zt + od / 2 + 0.06; u = [j[2] - j[0], j[3] - j[1]] / norm([j[2] - j[0], j[3] - j[1]]);
  wire([j[0] + u[0] * 0.95, j[1] + u[1] * 0.95, z], [j[2] - u[0] * 0.95, j[3] - u[1] * 0.95, z], od); for (q = [[j[0], j[1]], [j[2], j[3]]]) translate([q[0], q[1], zb]) cylinder(h = z - zb + 0.3, d = 0.6);
  wire([j[0], j[1], z], [j[2], j[3], z], 0.6); }
module fuse() if (gy == 1) color("#e8c547") translate([-19.6, 5.55, zt]) rotate([-tilt, 0, 0]) { translate([0, 0, 7.6]) rotate([90, 0, 0]) cylinder(h = 3.1, d = 7.9, center = true, $fn = 48); for (s = [-1, 1]) translate([s * 2.55, 0, -1]) cylinder(h = 6, d = 0.6); }
module modules() { nano_board(); for (i = [0, 1]) tmc_driver(i); }
module solo() { plate(); joints(); chips(); fillets(); caps(); jumpers(); fuse(); }        // сама плата з деталями
module all() translate([dx, dy, ez]) { solo(); modules(); }
module bits() translate([dx, dy, ez]) { joints(); chips(); fillets(); caps(); jumpers(); fuse(); modules(); }      // усе, крім самої плати
module up(h = 40) for (k = [0 : $children - 1]) hull() { children(k); translate([0, 0, h]) children(k); }      // слід тіла, що йде вгору

if (chk == 0) { color("#33363b", 0.35) base(); all(); mp1584(); nrf24_mini(); connectors(); hardware(0, false); }
if (chk == 1) intersection() { base(); all(); }                                             // основа: стінки, стовпчики, полиця, бобишки, ребра радіо, вікно USB
if (chk == 2) intersection() { union() { lid(); frame(); turret(); btns_placed(); knob_placed(); } all(); }     // кришка
if (chk == 3) intersection() { union() { mod_placed(); translate([-3, 0, 25]) oled_keepout(); } all(); }     // модуль OLED і зона його виводів із проводами
if (chk == 4) intersection() { connectors(); all(); }                                       // гнізда GX12 і живлення з гайками
if (chk == 5) { intersection() { mp1584(); all(); } intersection() { hardware(0, false); bits(); } }     // MP1584, гайка 1/4″, вставки, гвинти плати з головками
if (chk == 6) intersection() { nrf24_mini(); all(); }                                       // радіомодуль
if (chk == 7) intersection() { base(); translate([dx, dy, ez]) {                             // опускання згори: слід плати, деталей знизу і модулів
  up() plate(); for (p = thru) up() joint(p, false); for (c = chip) if (c[6] < 0) up() at(c) translate([0, 0, zb - c[5]]) rotate(c[2]) translate([-c[3] / 2, -c[4] / 2, 0]) cube([c[3], c[4], c[5]]);
  up() translate([-43.3, -16.52, 13.6]) cube([44.1, 17.8, 5]); for (y = [-8.89, 8.89]) up() translate([3.32, y - 7.62, 11.1]) cube([20.32, 15.24, 5]); up() caps(); up() jumpers(); } }
if (chk == 8) intersection() { for (h = holes) at(h) translate([0, 0, zt + 1.7]) cylinder(h = 21, d = 5); union() { all(); nrf24_mini(); base(); } }     // шестигранник Ø5 до гвинтів плати
if (chk == 9) intersection() { translate([0, 0, ez]) { jumpers(); caps(); fuse(); fillets(); chips(); } translate([0, 0, 0]) modules(); }            // деталі проти планок і плат модулів
if (chk == 10) intersection() { for (h = holes) at(h) { translate([0, 0, zt + 0.02]) cylinder(h = 1.7, d = 5.7); translate([0, 0, 2.4]) cylinder(h = zb - 2.42, d = 6.5); } translate([0, 0, 0]) { joints(); chips(); fillets(); caps(); jumpers(); modules(); } }   // головки гвинтів і стовпчики проти пайки
