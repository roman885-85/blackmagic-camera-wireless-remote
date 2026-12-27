// FZ-1 · моторный блок под 28BYJ-48 (переделанный в биполярный), ведёт TMC2209.
// Детали: корпус ×2, задняя крышка «ФОКУС» и «ЗУМ», шестерня ×2 (pinion_28byj48.scad).
// Печать (как в STL): корпус — лицом на стол; крышка — наружной стороной на стол; без поддержек. Отверстия в потолке гнёзд под
// головки начинаются ступенями (bridge_steps в lib/style.scad). С 27.12.2026 лицо корпуса — ровное, без выемки 1,6 мм под
// шестерню: её потолок до 26 мм печатался мостом в воздухе, а зазор и без неё есть — шестерня на 1,5 мм впереди лица (0,5 — при вале 9 мм).
// Сборка:
//  1. Вплавить 4 гайки M3: две в переднюю стенку изнутри (под ушки мотора), две в торцы стоек сзади.
//  2. Мотор: снять синюю крышку, разрезать перемычку обмоток (см. ЧИТАЙ.md), крышку — на место. Родные провода
//     укоротить до ~35 мм (красный не нужен). Кабель 4×0,2 входит СБОКУ — в паз наружной стенки у крышки (так он
//     сразу уходит от объектива и от камеры); оболочку снять ~8 мм за стенкой, на оболочку внутри — стяжку вплотную
//     к стенке (держит от выдёргивания), провода срастить гильзами с припоем (или пайка + термоусадка).
//  3. Мотор вставить сзади до упора ушками в переднюю стенку, 2 винта M3×6 через ушки; гильзы — в карман.
//  4. Крышка — 2 винта M3×8; на кронштейн — M3×16 потай (DIN 7991) через кронштейн и крышку (см. rail.scad).
//  5. Шестерню надеть на вал до упора вала в дно отверстия.
// Размеры мотора — по чертежу 28BYJ-48 5V (РКС Компоненти, rcscomponents.kiev.ua/datasheets/28byj-48-5v.pdf):
// банка Ø28 × 19, ушки 35 ± 0,2 / Ø4,2 / R3,5, бобышка Ø9 × 1,5, вал Ø5 с лысками 3 мм, 10 мм от фланца,
// смещение вала 8 мм; синяя крышка выводов 14,6 шириной, до 17 мм от оси, ~16,5 мм вдоль оси от фланца.
include <lib/gears.scad>
include <lib/style.scad>
include <lib/glyphs.scad>
use <pinion_28byj48.scad>

part = "assembly";   // body | cap_focus | cap_zoom | test_slice | assembly | exploded | plate | check

// --- 28BYJ-48 (типовой чертёж; сверить с вашим мотором) ---
can_d = 28; can_h = 19;
ear_c = 17.5; ear_r = 3.5; ear_t = 0.8; ear_hole = 4.2;
shaft_off = 8; boss_d = 9; boss_h = 1.5; shaft_len = 10;
cover_w = 14.6; cover_r = 17; cover_l = 16.5;   // синяя крышка выводов: ширина, край от оси банки, длина вдоль оси

// --- корпус ---
cl = 0.3;          // зазор банки на сторону
wall = 2.4;
FW = 7;            // передняя стенка: в ней вставки под ушки мотора
CD = 25;           // глубина полости за фланцем: банка 19,5 + место под пайку кабеля
cap_t = 4; lip_h = 2;
cb_t = 2.8;         // чёрная крышка; остальное до cap_t (1,2) — оранжевая вставка: лист во всю крышку + буква F или Z до лица
ac_in = 0.35; ac_cl = 0.2; mk_h = 8; mk_s = 2.2; mk = [0, -14.6];   // вставка утоплена от края; зазор буквы на сторону; буква и её место (ниже кронштейна)
bosses = [[20, 10], [-20, 10]];   // стойки-рёбра: винты крышки и крепление плеча (шаг 40 мм)
pocket_w = 19; pocket_y = -20.8;  // карман под синюю крышку и провода
cable_d = 4.5; cable_z = -25 + 3.2;   // кабель — сбоку, в паз наружной стенки у крышки
groove_z = -11;    // декоративная канавка по периметру
hub_hole = 12;     // проход ступицы шестерни
pin_face = 14.5;   // лицо шестерни от фланца мотора (при вале 10 мм)

module outer2d() hull() {
  circle(r = can_d / 2 + cl + wall, $fn = 96);
  for (s = [-1, 1]) translate([s * ear_c, 0]) circle(r = ear_r + 0.4 + 2.2, $fn = 48);
  for (p = bosses) translate(p) circle(r = ins_d / 2 + 2.6, $fn = 48);
  for (s = [-1, 1]) translate([s * (pocket_w / 2 - 0.8), pocket_y + 0.8]) circle(r = 3, $fn = 32);
}

module cavity2d() {
  circle(r = can_d / 2 + cl, $fn = 96);
  hull() for (s = [-1, 1]) translate([s * ear_c, 0]) circle(r = ear_r + 0.4, $fn = 32);
  translate([-pocket_w / 2, pocket_y]) square([pocket_w, -pocket_y - 8]);
}

module body() {
  difference() {
    translate([0, 0, -CD]) prism_ch(CD + FW, cb = 1.0, ct = 1.2) outer2d();
    translate([0, 0, -CD - 1]) linear_extrude(CD + 1) cavity2d();
    translate([0, shaft_off, -1]) cylinder(h = FW + 2, d = hub_hole, $fn = 64);
    translate([0, 0, -1]) cylinder(h = 1.6, d = 18, $fn = 64);      // 0,6 мм под заклёпки осей на лице мотора (25.12)
    translate([0, shaft_off, FW - 0.6]) cylinder(h = 0.61, d1 = hub_hole, d2 = hub_hole + 1.2, $fn = 64);   // фаска на столе
    for (s = [-1, 1]) translate([s * ear_c, 0, 0]) mirror([0, 0, 1]) insert_hole(ins_depth, 0);
    for (p = bosses) translate([p[0], p[1], -CD]) mirror([0, 0, 1]) insert_hole(ins_depth, 3);
    translate([0, pocket_y + 1, 0]) rotate([90, 0, 0]) linear_extrude(6) hull() {       // паз под кабель, открыт к крышке
      translate([0, cable_z]) circle(d = cable_d + 0.4, $fn = 32); translate([-(cable_d + 0.4) / 2, -CD - 1]) square([cable_d + 0.4, 1]);
    }
    for (i = [0 : 2]) translate([0, 0, groove_z + i * 0.2]) linear_extrude(i < 2 ? 0.201 : 0.8) difference() {   // канавка 1,2 × 0,6;
      offset(r = 3) outer2d(); offset(delta = -0.2 * (i + 1)) outer2d();                                         // потолок при печати — скос 45°
    }
  }
}

// Пластина крышки: фаска наружного края 1,2 (угол со стороны лапы иначе задел бы скос кронштейна), а у гнёзд головок край в плане
// на 0,5 от полного — с полной фаской от стенки гнезда в первом слое оставалось 0,3 мм, и принтер её пропускал (27.12.2026).
module cap_plate() hull() {
  linear_extrude(0.01) { offset(delta = -1.2) outer2d(); for (p = bosses) translate(p) circle(r = ins_d / 2 + 2.6 - 0.5, $fn = 48); }
  translate([0, 0, 1.2]) linear_extrude(cb_t - 1.2) outer2d();
}
module lip2d() intersection() {   // губа — три отрезка (верх и нижние углы): между ними вставка цельная, у кабеля и стяжки — пусто
  difference() { offset(delta = -0.25) cavity2d(); offset(delta = -1.85) cavity2d(); }
  union() { translate([-6.5, 8]) square([13, 12]); for (s = [0, 1]) mirror([s, 0]) translate([6.3, -22]) square([6, 10]); }
}
module mark2d(l, d = 0) translate(mk) mirror([1, 0]) offset(delta = d) gtext(l, mk_h, mk_s, 1, 0);
module cap(l) {              // чёрная часть: наружная сторона на z=0 (так и печатать)
  difference() {
    union() { cap_plate(); translate([0, 0, cb_t - 0.01]) linear_extrude(cap_t - cb_t + lip_h) lip2d(); }
    for (p = bosses) translate([p[0], p[1], -1]) {
      cylinder(h = cap_t + 2, d = m3_clear, $fn = 24);
      cylinder(h = 1 + 1.6, d = m3_head_d, $fn = 32);
      translate([0, 0, 1 + 1.6]) bridge_steps(m3_clear) circle(d = m3_head_d, $fn = 32);
    }
    translate([0, 0, -0.01]) linear_extrude(cb_t + 1) mark2d(l);
    for (i = [0 : 2]) translate([0, 0, cb_t - 0.3 + i * 0.1]) linear_extrude(1) mark2d(l, 0.1 * (i + 1));   // заход буквы
  }
}
module cap_accent(l) {       // оранжевая вставка; z — как у крышки; печатать листом (z = cap_t) на стол
  translate([0, 0, cb_t]) linear_extrude(cap_t - cb_t) difference() {
    offset(delta = -ac_in) outer2d();
    for (p = bosses) translate(p) circle(d = 3.6, $fn = 32);
    offset(delta = 0.25) lip2d();
  }
  translate([0, 0, 0.3]) linear_extrude(cb_t - 0.29) mark2d(l, -ac_cl);
  translate([0, 0, 0.1]) linear_extrude(0.21) mark2d(l, -ac_cl - 0.15);     // верх буквы на 0,1 ниже лица, край снят
}

module caps(l) { cap(l); cap_accent(l); }
module motor_28byj48() {     // для проверки посадки и картинок
  color("silver") {
    translate([0, 0, -can_h]) cylinder(h = can_h, d = can_d, $fn = 96);
    translate([0, 0, -ear_t]) linear_extrude(ear_t) difference() {
      hull() for (s = [-1, 1]) translate([s * ear_c, 0]) circle(r = ear_r, $fn = 32);
      for (s = [-1, 1]) translate([s * ear_c, 0]) circle(d = ear_hole, $fn = 24);
    }
    translate([0, shaft_off, 0]) cylinder(h = boss_h, d = boss_d, $fn = 48);
    translate([0, shaft_off, 0]) cylinder(h = shaft_len - 6, d = 5, $fn = 32);
    translate([0, shaft_off, shaft_len - 6]) linear_extrude(6) dshaft_2d(5, 3);
  }
  color("#2a6cd6") translate([-cover_w / 2, -cover_r, -cover_l]) cube([cover_w, cover_r - 11, cover_l - ear_t]);
}

// провода: 4 родных (красный срезан) из торца синей крышки → гильзы в кармане → кабель 4×0,2 сбоку, через паз стенки
module wiring(tail = 25) {
  cols = ["#1e5bd8", "#e86aa6", "#f2c919", "#f08a24"];   // синий, розовый, жёлтый, оранжевый
  for (i = [0 : 3]) let(x = -4.5 + i * 3) {
    color(cols[i]) for (seg = [[[x * 0.6, -cover_r - 0.7, -3], [x, -18.6, -4.5]], [[x, -18.6, -4.5], [x, -18.6, -7]],
                               [[x, -18.6, -16], [x * 0.35, -16.6, cable_z + 1.3]]])
      hull() for (p = seg) translate(p) sphere(d = 1.2, $fn = 10);
    color("#d5d9de") translate([x, -18.6, -16]) cylinder(h = 9, d = 2.3, $fn = 16);       // гильза с припоем
  }
  color("#1b1b1b") translate([0, -16.8, cable_z]) rotate([90, 0, 0]) cylinder(h = 23.2 - 16.8 + tail, d = cable_d, $fn = 24);
  color("#ececec") translate([0, -17.2, cable_z]) rotate([90, 0, 0]) {     // стяжка 2,5 мм с замком — вплотную к стенке
    difference() { cylinder(h = 2.5, d = cable_d + 1.4, $fn = 24); translate([0, 0, -1]) cylinder(h = 5, d = cable_d - 0.2, $fn = 24); }
    translate([cable_d / 2 - 0.2, -2.1, 0]) cube([3.2, 4.2, 2.5]);
  }
}

module pinion_placed() translate([0, shaft_off, pin_face]) mirror([0, 0, 1]) pinion_28byj48();

module unit(label = "F", ex = 0, motor = true) {   // ex — разнос для «взрыв-схемы», мм
  color("#33363b") body();
  translate([0, 0, -CD - cap_t - 2.4 * ex]) {     // чёрная крышка и оранжевая вставка — две детали
    color("#1d1f22") translate([0, 0, -0.5 * ex]) cap(label); color("#f07d00") cap_accent(label);
  }
  if (motor) translate([0, 0, -1.4 * ex]) { motor_28byj48(); if (ex == 0) wiring(); }
  color("#f07d00") translate([0, 0, 0.8 * ex]) pinion_placed();
}

if (part == "body") translate([0, 0, FW]) mirror([0, 0, 1]) body();
if (part == "cap_focus") cap("F");
if (part == "cap_zoom") cap("Z");
if (part == "acc_focus") translate([0, 0, cap_t]) mirror([0, 0, 1]) mirror([1, 0, 0]) cap_accent("F");
if (part == "acc_zoom") translate([0, 0, cap_t]) mirror([0, 0, 1]) mirror([1, 0, 0]) cap_accent("Z");
if (part == "test_slice") intersection() {      // пробник 12 мм: посадка фланца, ушки, вставки, проход вала
  translate([0, 0, FW]) mirror([0, 0, 1]) body();
  translate([-40, -40, 0]) cube([80, 80, 12]);
}
if (part == "assembly") rotate([90, 0, 0]) unit("F");          // ось мотора лежит, как на риге
if (part == "plate") {                           // как класть на стол принтера (корпус и шестерня — по 2 шт.)
  color("#33363b") translate([0, 0, FW]) mirror([0, 0, 1]) body();
  for (i = [0, 1]) translate([56 + i * 54, 0, 0]) { l = i == 0 ? "F" : "Z"; color("#1d1f22") cap(l); color("#f07d00") translate([0, -50, cap_t]) rotate([180, 0, 0]) cap_accent(l); }
  color("#f07d00") translate([0, -40, 0]) pinion_28byj48();
}
if (part == "exploded") rotate([90, 0, 0]) unit("F", ex = 22);
if (part == "check") {                           // пересечения — должно быть пусто (ушки прижаты к стенке: мотор −0,05)
  intersection() { body(); union() { translate([0, 0, -0.05]) motor_28byj48(); pinion_placed(); } }
  intersection() { translate([0, 0, -CD - cap_t]) caps("F"); motor_28byj48(); }
  intersection() { union() { body(); translate([0, 0, -CD - cap_t]) caps("F"); } wiring(); }
  intersection() { motor_28byj48(); wiring(); }
  for (l = ["F", "Z"]) translate([0, 0, l == "F" ? 0 : -100]) intersection() { cap(l); cap_accent(l); }
}
