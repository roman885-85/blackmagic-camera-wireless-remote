// FZ-1 · хомут блока управления на ножку стойки (штатива). Верх клетки занят — блок висит на ножке.
// Две щеки с V-пазом 120° обжимают круглую ножку Ø16…35 мм двумя винтами M5 (гайки M5 — в пазах основы).
// Блок — на основу винтом 1/4"-20 × 1/2" (12,7 мм) в гайку 1/4" в дне блока; винт вставляется со стороны V-паза
// ДО установки на ножку. Длинная сторона блока — поперёк ножки: так блок стоит ровно при любом наклоне ножки,
// экран смотрит от ножки и чуть вверх (на угол наклона ножки, ~20°).
// Печать: обе щеки — тыльной стороной на стол, паз вверх; PETG, 4 стенки, 40 %; без поддержек.
// Сборка: 1. Гайки M5 — в боковые пазы основы. 2. Винт 1/4" — в основу со стороны паза, блок — на винт (резиновая
// шайба между ними — ОБЯЗАТЕЛЬНО: без неё винт выходит из гайки на 0,65 мм и дотягивается до паек под платой; нет шайбы —
// шайбу M6 под головку винта), затянуть: длинная сторона блока — вдоль основы. 3. В пазы щёк — полоски резины 1–2 мм (клей).
// 4. Щёки на ножку, винты M5 — через прижим в гайки основы, затянуть поровну.
// Винты M5 по Ø ножки: Ø16–19 — M5×30; Ø20–23 — M5×35; Ø24–27 — M5×40; Ø28–32 — M5×45; Ø33–35 — M5×50.
// Вместо M5 — печатные болт 66 и гайка 67 (abs_screws.scad): Ø16–21 — 37 мм; Ø22–27 — 44 мм; Ø28–35 — 52 мм (с резиной 1–2 мм).
// 28.12.2026: щека 50 → 54 мм, винты 18,5 → 20,5 мм от середины. Раньше ножка толще Ø31 мм упиралась в винты.
// Нагрузки и печать (НАВАНТАЖЕННЯ.md): щёки гнутся между винтами M5 — изгиб вдоль слоёв (тыл на столе), отверстия
// винтов — по оси Z, затяжка сжимает слои. Прижим — 8 мм под дном паза; гайки M5 — под 5 мм пластика.
include <lib/style.scad>
use <control_box.scad>

part = "assembly";   // base | jaw | assembly | with_box | plate
leg_d = 28;          // для картинки: Ø ножки

jw = 54; jl = 40;    // щека: поперёк ножки, вдоль ножки
h_v = 7;             // глубина V-паза 120° от плоскости щеки
tb = 12; tf = 8;     // от тыльной стороны до дна паза: основа, прижим (прижим работает на изгиб — 8 мм)
sx = 20.5;           // винты от середины: ножка Ø35 (17,5) + болт Ø5,1 (2,55) + зазор 0,45
m5 = 5.5; m5_nut = 8.1; m5_nut_h = 4.3; m5_head = 10.5;
nut_cov = 5;         // над гайкой M5 (к пазу) — 5 мм пластика: винт тянет гайку именно сюда
v_flat = 0.8;        // дно V-паза срезано на 0,8 мм: нет острого надреза, ножка его не касается
m3_y = 13;           // винт M3×8 от проворота блока — во вставку в дне блока (их там две, y = ±13)
q_head = 16; q_hole = 6.6;   // винт 1/4": головка (любая до Ø15) и стержень

function vdist(d) = d / 2 / sin(60);           // от оси ножки до дна паза
function gap(d) = 2 * (vdist(d) - h_v);        // зазор между щеками на ножке Ø d

module v2d(t) polygon([[-jw / 2 - 1, t + h_v + 0.01], [-h_v / tan(30), t + h_v + 0.01], [-v_flat / tan(30), t + v_flat],
                       [v_flat / tan(30), t + v_flat], [h_v / tan(30), t + h_v + 0.01],
                       [jw / 2 + 1, t + h_v + 0.01], [jw / 2 + 1, t + h_v + 5], [-jw / 2 - 1, t + h_v + 5]]);
module jaw_body(t) difference() {
  translate([-jw / 2, -jl / 2, 0]) rotate([90, 0, 90]) linear_extrude(jw) difference() {   // профиль — в плоскости YZ
    translate([0, 0]) offset(r = 2) offset(delta = -2) square([jl, t + h_v]);
  }
  translate([0, jl / 2 + 1, 0]) rotate([90, 0, 0]) linear_extrude(jl + 2) v2d(t);
}
module jaw_base() difference() {               // основа: к блоку (тыл z = 0), паз вверх
  jaw_body(tb);
  for (s = [-1, 1]) translate([s * sx, 0, 0]) {
    translate([0, 0, -1]) cylinder(h = tb + h_v + 2, d = m5, $fn = 32);
    translate([s * ((jw / 2 + 1 - sx) - 4.7) / 2, 0, tb + h_v - nut_cov - m5_nut_h / 2])            // гайка M5 — сбоку
      cube([jw / 2 + 1 - sx + 4.7, m5_nut + 0.2, m5_nut_h], center = true);
    translate([0, 0, tb + h_v - nut_cov]) bridge_steps(m5) square([40, m5_nut + 0.2], center = true);   // потолок паза: мосты поперёк
  }
  translate([0, 0, -1]) cylinder(h = 6, d = q_hole, $fn = 32);                  // винт 1/4" в блок
  translate([0, 0, 4]) cylinder(h = tb + h_v, d = q_head, $fn = 48);              // его головка — ниже дна паза
  translate([0, 0, -0.01]) cylinder(h = 0.6, d1 = q_hole + 1.2, d2 = q_hole, $fn = 32);
  translate([0, m3_y, -1]) cylinder(h = 6, d = m3_clear, $fn = 24);                // винт M3 от проворота блока
  translate([0, m3_y, 4]) cylinder(h = tb + h_v, d = 6.5, $fn = 32);                // его головка
  translate([jw / 2 - 0.6, 0, 5]) rotate([90, 0, 90]) linear_extrude(1)
    text("FZ-1", size = 5, font = font_b, halign = "center", valign = "center");
}
module jaw_front() difference() {              // прижим: тыл z = 0 (наружу), паз вверх
  jaw_body(tf);
  for (s = [-1, 1]) translate([s * sx, 0, 0]) {
    translate([0, 0, -1]) cylinder(h = tf + h_v + 2, d = m5, $fn = 32);
    translate([0, 0, -0.01]) cylinder(h = 3.01, d = m5_head, $fn = 40);
    translate([0, 0, 3]) bridge_steps(m5) circle(d = m5_head, $fn = 40);
  }
  translate([0, 12, -0.01]) linear_extrude(0.61) mirror([1, 0, 0])
    text("FZ-1 · Ø16–35", size = 4, font = font_b, halign = "center", valign = "center");
}

// сборка: ось ножки — Y, блок — в сторону +Z; тыл основы — z_back(d)
function z_back(d) = vdist(d) + tb;
module clamp_on_leg(d = leg_d, leg_len = 160, screws = true) {
  color("#33363b") translate([0, 0, z_back(d)]) rotate([0, 180, 0]) jaw_base();
  color("#3d4046") translate([0, 0, -vdist(d) - tf]) jaw_front();
  if (screws) color("#2b2d31") for (s = [-1, 1]) {
    translate([s * sx, 0, -vdist(d) - tf + 3 - 5]) cylinder(h = 5, d = 8.5, $fn = 24);               // головка M5
    translate([s * sx, 0, -vdist(d) - tf + 3]) cylinder(h = gap(d) + tf + h_v - 3 + 10, d = 5, $fn = 16);
  }
  if (leg_len > 0) color("#1c1d20") translate([0, -leg_len / 2, 0]) rotate([-90, 0, 0]) cylinder(h = leg_len, d = d, $fn = 64);
}

// разнесённый вид для инструкции (ось ножки — Y, блок — +Z)
module m5_screw(l) color("#2b2d31") { translate([0, 0, -5]) cylinder(h = 5, d = 8.5, $fn = 24); cylinder(h = l, d = 5, $fn = 16); }
module m5_nut_m() color("#8a8d93") cylinder(h = m5_nut_h, d = m5_nut / cos(30), $fn = 6);
module q_screw() color("#8a8d93") { cylinder(h = 4, d = 13, $fn = 32); translate([0, 0, 4]) cylinder(h = 12.7, d = 6.35, $fn = 24); }
module clamp_exploded(d = leg_d, e = 32) {
  color("#1c1d20") translate([0, -70, 0]) rotate([-90, 0, 0]) cylinder(h = 140, d = d, $fn = 64);
  color("#3d4046") translate([0, 0, -vdist(d) - tf - e]) jaw_front();
  for (s = [-1, 1]) translate([s * sx, 0, -vdist(d) - tf - e - 24]) m5_screw(40);
  color("#33363b") translate([0, 0, z_back(d) + e]) rotate([0, 180, 0]) jaw_base();
  for (s = [-1, 1]) translate([s * (jw / 2 + 14), 0, z_back(d) + e - (tb + h_v - nut_cov)]) m5_nut_m();
  translate([0, 0, d / 2 + 6]) q_screw();
  color("#1d1f22") translate([0, 0, z_back(d) + e + 8]) cylinder(h = 1, d = 24, $fn = 48);
  translate([0, 0, z_back(d) + e + 18]) box();
}

if (part == "exploded") clamp_exploded();
if (part == "base") jaw_base();
if (part == "jaw") jaw_front();
if (part == "assembly") clamp_on_leg();
if (part == "with_box") rotate([90, 0, 0]) {    // для картинки: ножка вертикально, блок к зрителю
  clamp_on_leg(leg_d, 240);
  translate([0, 0, z_back(leg_d) + 1]) { box(); color("#1d1f22") translate([0, 0, -1]) cylinder(h = 1, d = 24, $fn = 48); }
}
if (part == "plate") { color("#33363b") jaw_base(); color("#3d4046") translate([0, jl + 10, 0]) jaw_front(); }
if (part == "check") for (d = [16, 35]) echo(leg = d, gap = gap(d));
