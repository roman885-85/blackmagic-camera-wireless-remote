// FZ-1 · блок управления, версия 3 — компактный, всё на пайке: 92 × 52 × 34 мм (v2 была 120 × 80 × 40).
// Внутри: макетка, вырезанная из 6 × 8 см (73,3 × 34 мм, 28 × 13 отверстий), на трёх стойках со вставками M3.
// На ней ВПАЯНЫ (без гнёзд — так на 9 мм ниже): Nano LGT8F328P на своих штырях (Type-C — в окне левого торца),
// 2 × TMC2209 V985 (повёрнуты: штыри вдоль платы; радиаторы не нужны — ток катушек 0,12–0,3 А), 2 × 100 мкФ 25 В.
// Под платой: самовосстанавливающийся предохранитель и SS34; сверху — резисторы R1–R5 лёжа (раскладка и все соединения —
// docs/board.png). MP1584 — на дне, на двустороннем скотче, под концом платы.
// nRF24 mini SMD — стоймя в пазах двух рёбер у задней стенки, 7 проводов впаяны в плату.
// Модуль Estardyn 1,3" OLED + EC11 + BACK/CONFIRM — на 4 стойках КРЫШКИ (крышка = лицевая панель), 9 проводов
// впаяны прямо в его штыри. GX12-4 × 2 — на правом торце (ФОКУС, ЗУМ), гнездо 5,5 × 2,1 и USB-C — на левом.
// Крепление снизу: гайка 1/4"-20 в дне (шаровая голова, хомут на ножку) и 2 вставки M3 (y = ±13): от проворота
// на хомуте (leg_clamp.scad) и для башмака на ручку клетки (handle_mount.scad).
// Сборка (порядок важен — так до каждого винта доходит отвёртка, а штыри разъёмов не мешают опустить плату):
//  1. Вставки M3: 4 — в угловые стойки (сверху), 3 — в стойки платы, 2 — в дно (снизу). Гайку 1/4" — в гнездо дна.
//  2. Плату собрать СНАРУЖИ (docs/board.png): резисторы, предохранитель и SS34, конденсаторы, Nano и драйверы на
//     штырях; соединения — проводом снизу; провода к MP1584 (4), nRF24 (7) и модулю OLED (9 × ~70 мм, чтобы крышку
//     можно было откинуть).
//  3. MP1584 — на скотч в дно; плату — на стойки, 3 × M3×6 ISO 7380 (шестигранник 2).
//  4. nRF24 — сверху в пазы рёбер (детали — к середине блока).
//  5. GX12 × 2 и гнездо питания — СНАРУЖИ в торцы (их выводы проходят над платой), гайки изнутри;
//     короткие провода от выводов к площадкам на краю платы — паяльником сверху.
//  6. Толкатели — в отверстия крышки изнутри; модуль — на стойки крышки, 4 × M3×6 (в пластик); припаять 9 проводов.
//  7. Крышку — на основание (провода сложить над Nano), 4 × M3×8 DIN 7991. Ручку — на вал энкодера.
// Печать: основание — дном на стол; крышка — ЛИЦОМ на стол, 0,6 мм графит, затем смена прутка на оранжевый
// (гравировка и кромка крышки — оранжевые); ручка — верхом на стол; толкатели — оранжевые. Подробно — ДРУК.md.
include <lib/style.scad>

part = "assembly";   // base | lid | knob | button | assembly | exploded | inside | board | plate | check
chk = 1;             // для part="check": 1 корпус∩электроника, 2 модуль OLED∩электроника, 3 модуль∩корпус,
                     // 4 ручка/толкатели, 5 доступ отвёртки, 6 плату можно опустить в основание сверху

// ---- корпус ----
L = 92; W = 52; H = 34;                // наружные размеры
R = 5; wall = 2.4; floor_t = 2.4; top_t = 2.5;
split = H - top_t;                     // 31,5: основание — коробка до 31,5, крышка — плита 2,5 со стойками модуля
IX = L / 2 - wall; IY = W / 2 - wall;  // внутренние полуразмеры 43,6 × 23,6
posts = [[41, 21], [-41, 21], [41, -21], [-41, -21]];   // угловые стойки (соосны скруглению стенок), вставки сверху
post_r = 3.5;

// ---- макетка: сетка 2,54, j — вдоль X, k — вдоль Y ----
gp = 2.54; gx0 = -38.59; gy0 = -15.24;
function gxy(j, k) = [gx0 + j * gp, gy0 + k * gp];
pcb = [73.3, 34]; pcb_o = [-43.3, -17];   // вырезать из 6 × 8 см: j −1…26, k 0…12
pcb_z = 9.5; pcb_t = 1.6; pcb_top = pcb_z + pcb_t;
pin_up = 2.5;                          // пластик штыревой линейки: платы Nano и драйверов — на 2,5 мм над макеткой
mod_z = pcb_top + pin_up;              // низ плат Nano и драйверов (13,6)
pcb_scr = [gxy(0, 12), gxy(26, 12), gxy(26, 0)];   // винты платы — в отверстиях сетки (рассверлить до 3,2)
pcb_sup = [[-IX - 0.5, -17], [3.1, 4]];   // упор без винта — полка от левой стенки под углом платы (x до −41,0, y −17…−13);
                                       // 27.12: был столбик Ø5 — на него попадала пайка вывода D13 (−38,6; −15,2)
tail = 1.0;                            // выводы под платой откусить до 1 мм

// ---- модули на плате ----
nano = [43.2, 17.8]; usbc = [7.35, 8.94, 3.26]; usb_over = 0.9;
nano_o = [gx0 - 3.81, gy0 + 7.62 - nano[1] / 2];   // угол платы Nano со стороны USB: штыри — ряды k 0 и 6, j 0…14
usb_y = gy0 + 7.62; usb_z = mod_z + pcb_t + usbc[2] / 2;
usb_hole = [13, 7.5];
tmc = [15.24, 20.32];                  // StepStick; штыри j 17…24, ряды через 12,7 мм (5 шагов)
tmc_k = [0, 7];                        // A (ЗУМ) — ряды k 0 / 5, B (ФОКУС) — k 7 / 12
function tmc_c(i) = [gx0 + 20.5 * gp, gy0 + (tmc_k[i] + 2.5) * gp];
caps = [[-19.54, 5.08], [-11.92, 5.08]]; cap_d = 6.3; cap_h = 11;   // 100 мкФ 25 В
ptc_o = [-38.6, 3.92]; ptc = [9, 7.4, 3.2];   // предохранитель 0,5 А (выводной, лёжа под платой, выводы — j4 k8/k10)
ss34_c = [-23.35, 5.08];               // SS34 (SMA) — под платой, между j5 и j7 ряда k8 (катод — к j7 = C1+)
res = [[3, 7, 11, "R1 47к"], [6, 10, 10, "R2 10к"], [11, 15, 10, "R3 10к"], [12, 16, 9, "R4 10к"], [12, 16, 8, "R5 1к"]];
                                       // резисторы 0,25 Вт лёжа сверху: столбцы j от–до, ряд k
mp_o = [21.4, -8.5]; mp = [22, 17]; tape = 1.0;   // MP1584 на скотче
nrf = [12, 18]; nrf_x = -16; nrf_y = 20.5; nrf_z = 11.5;   // nRF24 стоймя: плоскость y 20…21, детали к −Y, площадки внизу
nrf_eng = 0.8;                         // захват края платы nRF пазом рёбер

// ---- разъёмы ----
gx = [[9, "ФОКУС"], [-9, "ЗУМ"]]; gx_z = 17; gx_d = 12.2;   // правый торец (X+)
gx_k = [[8, 10], [2, 4]];              // площадки проводов GX12 на плате: j 25–26, ряды k (в стороне от винтов платы)
dc_y = 7.0; dc_z = 17.6; dc_d = 8.2;   // левый торец (X−): DC-099 5,5 × 2,1, резьба M8 (гнездо M11 — поставить 11.2);
                                       // 25.12: было 6,5 — гайка 11 мм задевала край платы Nano на 0,3 мм
lbl_z = 28;
// ---- крепление снизу ----
nut_af = 11.3; q_boss = [17, 8.0];     // гайка 1/4"-20 (7/16" = 11,1 под ключ, 5,6 толщина) в бобышке Ø17 × 8
m3_y = 13; m3_boss = [8, 7];           // вставки M3 снизу, бобышки Ø8 × 7

// ---- модуль Estardyn на крышке ----
mx = -3; my = 0;                       // центр платы модуля в координатах блока
mod = [64.5, 34.5]; mod_holes = [29.5, 14.5];
enc_h = 6.5;                           // корпус EC11 над платой — ЗАМЕРИТЬ (ниже — только зазор больше)
sw_h = 2.5; glass_h = 2.0;             // кнопки модуля (SMD 3 × 6 × 2,5 по фото), стекло OLED
mod_top = split - enc_h;               // верх платы модуля (25,0)
hood_l = enc_h - glass_h - 0.5;        // бленда окна — до 0,5 мм над стеклом
aa = [31.4, 16.7]; aa_c = [-11.0, 1.5];       // окно у стекла (видимое поле 29,4 × 14,7 + запас)
glass = [34.5, 23.0]; glass_c = [-10.9, -0.6];
win_draft = 30;
enc_c = [21.3, 0]; bush_d = 8.2;
btns = [[21.2, 12.2], [21.2, -11.9]];  // BACK (НАЗАД), CONFIRM (ОК)
btn_d = 4.6; btn_hole = 5.0; btn_up = 1.2;
knob_d = 15; knob_h = 15;
knob_hole = "D";                       // конец вала энкодера: "D" — с лыской (box-knob.stl);
                                       // "knurl" — с накаткой (box-knob-nakatka.stl: -D 'knob_hole="knurl"')
hdr_x0 = -19.9; hdr_y = 15.45;         // 9 выводов модуля: CON SDA SCL PSH TRA TRB BAK GND VCC
hdr_cut = 2.0;                         // штыри модуля укоротить до 2 мм — к ним припаять провода
csk_d = 6.6;                           // потай M3 DIN 7991 (головка Ø6)

function grow(d) = d * tan(win_draft);
module shell2d(off = 0) rrect([L - 2 * off, W - 2 * off], R - off);

// ======================= основание =======================
module nrf_posts() for (s = [0, 1]) {   // рёбра от задней стенки, пазы 1,3 мм под края платы nRF
  x0 = s == 0 ? nrf_x + nrf_eng - 3.6 : nrf_x + nrf[0] - nrf_eng;
  difference() {
    translate([x0, nrf_y - 2, 0]) cube([3.6, IY + 0.5 - (nrf_y - 2), split - 0.1]);
    translate([s == 0 ? nrf_x - 0.2 : nrf_x + nrf[0] - nrf_eng - 0.1, nrf_y - 0.65, nrf_z]) cube([nrf_eng + 0.3, 1.3, split]);
    translate([x0 - 1, nrf_y - 2.01, split - 2]) rotate([45, 0, 0]) cube([6, 3, 3]);   // заход платы — фаска
  }
}

module base() {
  difference() {
    union() {
      difference() {
        prism_ch(split, cb = 1.0, ct = 0.4) shell2d();
        translate([0, 0, floor_t]) linear_extrude(split) shell2d(wall);
      }
      for (p = posts) translate([p[0], p[1], 0]) cylinder(h = split, r = post_r, $fn = 40);
      for (p = pcb_scr) translate([p[0], p[1], 0]) cylinder(h = pcb_z, d = 6.5, $fn = 32);
      translate([pcb_sup[0][0], pcb_sup[0][1], 0]) cube([pcb_sup[1][0], pcb_sup[1][1], pcb_z]);
      cylinder(h = q_boss[1], d = q_boss[0], $fn = 48);
      for (s = [-1, 1]) translate([0, s * m3_y, 0]) cylinder(h = m3_boss[1], d = m3_boss[0], $fn = 32);
      nrf_posts();
    }
    for (p = posts) translate([p[0], p[1], split]) insert_hole(ins_depth, 0);
    for (p = pcb_scr) translate([p[0], p[1], pcb_z]) insert_hole(ins_depth, 0);
    translate([0, 0, floor_t]) cylinder(h = 10, d = nut_af / cos(30), $fn = 6);           // гайка 1/4" — сверху
    translate([0, 0, -1]) cylinder(h = floor_t + 2, d = 6.8, $fn = 32);
    translate([0, 0, -0.01]) cylinder(h = 0.61, d1 = 8, d2 = 6.8, $fn = 32);
    for (s = [-1, 1]) translate([0, s * m3_y, 0]) mirror([0, 0, 1]) insert_hole(ins_depth, 0);   // вставки M3 — снизу
    for (c = gx) translate([IX - 1, c[0], gx_z]) rotate([0, 90, 0]) cylinder(h = wall + 2, d = gx_d, $fn = 48);
    translate([-L / 2 - 1, dc_y, dc_z]) rotate([0, 90, 0]) cylinder(h = wall + 2, d = dc_d, $fn = 40);
    translate([-L / 2 - 1, usb_y, usb_z]) rotate([0, 90, 0]) linear_extrude(wall + 2) rrect([usb_hole[1], usb_hole[0]], 2.5);
    translate([-L / 2 - 0.01, usb_y, usb_z]) rotate([0, 90, 0])
      linear_extrude(0.8, scale = [usb_hole[1] / (usb_hole[1] + 1.6), usb_hole[0] / (usb_hole[0] + 1.6)])
        rrect([usb_hole[1] + 1.6, usb_hole[0] + 1.6], 3.3);
    for (c = gx) translate([L / 2 - 0.6, c[0], lbl_z]) rotate([90, 0, 90]) linear_extrude(0.7)
      text(c[1], size = 2.6, font = font_b, halign = "center", valign = "center");
    for (t = [["USB", usb_y], ["9–12 V", dc_y]]) translate([-L / 2 + 0.6, t[1], lbl_z]) rotate([90, 0, -90]) linear_extrude(0.7)
      text(t[0], size = 2.6, font = font_b, halign = "center", valign = "center");
    for (t = [["FZ-1", 6, -27, 7], ["BMPCC CONTROL", 2.8, -27, -1.5], ["9–12 V  0,5 A", 2.6, -27, -7.5],
              ["1/4\"-20", 2.6, 0, -7.2], ["M3", 2.6, 6.5, m3_y], ["M3", 2.6, 6.5, -m3_y]])   // читается снизу
      translate([t[2], t[3], -0.01]) linear_extrude(0.61) mirror([1, 0, 0])
        text(t[0], size = t[1], font = font_b, halign = "center", valign = "center");
  }
}

// ======================= крышка = лицевая панель (лицо — z = H; печать лицом на стол) =======================
module lid() {
  dz = top_t + hood_l;
  difference() {
    union() {
      translate([0, 0, split]) prism_ch(top_t, cb = 0.4, ct = 0.8) shell2d();
      translate([mx + aa_c[0], my + aa_c[1], H]) hull() {                       // бленда окна
        translate([0, 0, -dz]) linear_extrude(0.01) offset(r = 1.2) rrect(aa, 1);
        translate([0, 0, -top_t]) linear_extrude(0.01) offset(r = 1.2 + grow(hood_l)) rrect(aa, 1);
      }
      for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top]) difference() {
        cylinder(h = enc_h + 0.01, d = 6.0, $fn = 32);                          // стойки модуля
        // стекло OLED подходит к левому нижнему отверстию на 2,75 мм — стойку подрезать с зазором 0,4
        translate([glass_c[0] - sx * mod_holes[0], glass_c[1] - sy * mod_holes[1], -1])
          linear_extrude(enc_h + 2) offset(r = 0.4) square(glass, center = true);
      }
      translate([nrf_x + 3, nrf_y - 1.5, nrf_z + nrf[1] + 0.5])                 // упор: nRF не выпадет из пазов
        cube([6, 3, split - nrf_z - nrf[1] - 0.5 + 0.01]);
    }
    translate([mx + aa_c[0], my + aa_c[1], H]) {                                 // окно экрана с уклоном 30°
      hull() {
        translate([0, 0, -dz]) linear_extrude(0.01) rrect(aa, 1);
        translate([0, 0, 0.5]) linear_extrude(0.01) offset(r = grow(dz + 0.5)) rrect(aa, 1);
      }
      translate([0, 0, -dz - 1]) linear_extrude(1.02) rrect(aa, 1);
    }
    translate([mx + enc_c[0], my + enc_c[1], split - 1]) cylinder(h = top_t + 2, d = bush_d, $fn = 40);
    for (b = btns) translate([mx + b[0], my + b[1], 0]) {
      translate([0, 0, split - 1]) cylinder(h = top_t + 2, d = btn_hole, $fn = 32);
      translate([0, 0, split - 0.01]) cylinder(h = 1.01, d1 = btn_hole + 2, d2 = btn_hole, $fn = 32);
    }
    for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top - 0.01])
      cylinder(h = 5.5, d = 2.7, $fn = 24);                                     // M3×6 в пластик, без вставок
    for (p = posts) translate([p[0], p[1], split - 1]) {                        // M3×8 DIN 7991 в угловые стойки
      cylinder(h = top_t + 2, d = m3_clear, $fn = 24);
      translate([0, 0, 1 + top_t - (csk_d - m3_clear) / 2]) cylinder(h = (csk_d - m3_clear) / 2 + 0.01, d1 = m3_clear, d2 = csk_d, $fn = 32);
    }
    translate([0, 0, H]) {
      translate([mx + aa_c[0] - aa[0] / 2 - grow(dz), -16.5, 0]) engrave("FZ-1", 5, halign = "left");
      translate([mx + btns[0][0] + 3.6, btns[0][1], 0]) engrave("НАЗАД", 2.5, halign = "left");
      translate([mx + btns[1][0] + 3.6, btns[1][1], 0]) engrave("ОК", 2.5, halign = "left");
      translate([mx + aa_c[0] + aa[0] / 2 + grow(dz) - 1, -16.5, 0]) engrave("BMPCC", 2.4, halign = "right");
    }
  }
}

module button() {                      // z = 0 — лицо крышки
  bot = -top_t - enc_h + sw_h + 0.2;
  r = btn_d / 2; rh = btn_hole / 2;
  z_cs = -top_t + 1.0;
  z_f = z_cs - 0.2 - (3.6 - rh);
  union() {
    hull() {
      translate([0, 0, z_cs]) cylinder(h = btn_up - z_cs - 0.4, r = r, $fn = 40);
      translate([0, 0, z_cs]) cylinder(h = btn_up - z_cs, r = r - 0.4, $fn = 40);
    }
    translate([0, 0, z_f]) cylinder(h = z_cs - z_f + 0.01, r1 = 3.6, r2 = r, $fn = 40);
    translate([0, 0, z_f - 0.4]) cylinder(h = 0.41, r = 3.6, $fn = 40);
    translate([0, 0, bot]) cylinder(h = z_f - 0.4 - bot + 0.01, d = 3.6, $fn = 32);
  }
}

module knob() {
  rec = knob_hole == "knurl" ? 3 : 4;  // выемка под втулку; у накатки мельче — на 1 мм больше захват вала
  difference() {
    union() {
      cylinder(h = knob_h - 1.0, d = knob_d, $fn = 96);
      translate([0, 0, knob_h - 1.0]) cylinder(h = 1.0, d1 = knob_d, d2 = knob_d - 2, $fn = 96);
    }
    for (i = [0 : 19]) rotate(i * 18) translate([knob_d / 2 + 0.25, 0, 1.5]) cylinder(h = knob_h, d = 1.5, $fn = 12);
    translate([0, 0, -1]) cylinder(h = rec + 1, d = 11.5, $fn = 48);
    translate([0, 0, rec - 0.01]) linear_extrude(knob_h - rec - 1.2) {
      if (knob_hole == "D") intersection() { circle(d = 6.1, $fn = 40); translate([-4, -4]) square([8, 5.55]); }
      else if (knob_hole == "knurl") difference() {   // Ø6,2 с шестью рёбрами до Ø5,65: накатка вала врезается в рёбра
        circle(d = 6.2, $fn = 60);
        for (i = [0 : 5]) rotate(i * 60) translate([3.125, 0]) circle(d = 0.6, $fn = 16);
      }
      else circle(d = 5.85, $fn = 40);
    }
    if (knob_hole == "knurl") translate([0, 0, rec - 0.02]) cylinder(h = 0.8, d1 = 7.2, d2 = 6.2, $fn = 48);   // заход на вал
    translate([0, knob_d / 4 + 0.5, knob_h]) cube([1.2, knob_d / 2 - 2, 1.2], center = true);
  }
}

// ======================= покупные детали (макеты для проверок и картинок) =======================
module oled_module(back = true) {      // центр платы, z = 0 — верх платы (сторона экрана)
  color("#1f4f9e") translate([0, 0, -1.6]) linear_extrude(1.6) difference() {
    rrect(mod, 2);
    for (sx = [-1, 1], sy = [-1, 1]) translate([sx * mod_holes[0], sy * mod_holes[1]]) circle(d = 3.2, $fn = 20);
  }
  color("#0b0b0b") translate([glass_c[0] - glass[0] / 2, glass_c[1] - glass[1] / 2, 0]) cube([glass[0], glass[1], glass_h]);
  color("#c8c8c8") translate([enc_c[0], enc_c[1], 0]) {
    translate([-6, -6, 0]) cube([12, 12, enc_h]);
    cylinder(h = enc_h + 5, d = 7, $fn = 32);
    linear_extrude(enc_h + 15) intersection() { circle(d = 6, $fn = 32); translate([-4, -4]) square([8, 5.5]); }
  }
  color("#eeeeee") for (b = btns) translate([b[0] - 3, b[1] - 1.75, 0]) cube([6, 3.5, sw_h]);
  color("#222") translate([10.1, 14.6, 0]) cube([2.9, 1.6, 1.1]);
  color("#2a4fd0") translate([12.3, 7.0, 0]) cube([3.2, 3.2, 1.6]);
  if (back) {
    color("#9a9a9a") {                                                    // выводы энкодера на обороте
      for (s = [-1, 1]) translate([enc_c[0] + s * 6.4 - 0.5, enc_c[1] - 1.5, -1.6 - 3]) cube([1, 3, 3]);
      for (i = [0 : 2]) translate([enc_c[0] - 2.9 + i * 2.5, enc_c[1] - 7.9, -1.6 - 2.5]) cube([0.8, 0.8, 2.5]);
    }
    color("#c58a2a") translate([-17, -17.2, -1.6 - 0.6]) cube([12, 2.5, 0.6]);   // шлейф OLED
    color("#202124") translate([hdr_x0 - 1.27, hdr_y - 1.25, -1.6 - 2.5]) cube([9 * 2.54, 2.5, 2.5]);   // пластик штырей
    color("#d6b65a") for (i = [0 : 8]) translate([hdr_x0 + i * 2.54, hdr_y, -1.6 - 2.5 - hdr_cut]) cylinder(h = hdr_cut, d = 1, $fn = 8);
  }
}
// что торчит из оборота модуля (выводы энкодера, шлейф, штыри с пайкой проводов) — зона без электроники
module oled_keepout() {
  translate([hdr_x0 - 1.5, hdr_y - 1.6, -1.6 - 2.5 - hdr_cut - 2.5]) cube([23.4, 3.2, 2.5 + hdr_cut + 2.5]);
  translate([enc_c[0] - 7.5, enc_c[1] - 8.5, -1.6 - 3.5]) cube([15, 15, 3.5]);
  translate([-17.5, -17.25, -1.6 - 1]) cube([13, 3, 1]);
}

module pin_strip(n, along_x = true) color("#202124")    // пластик штыревой линейки на макетке, начало — первый штырь
  if (along_x) translate([-1.27, -1.25, pcb_top]) cube([n * gp, 2.5, pin_up]);
  else translate([-1.25, -1.27, pcb_top]) cube([2.5, n * gp, pin_up]);

module nano_board() {
  translate([nano_o[0], nano_o[1], mod_z]) {
    color("#5e2b97") cube([nano[0], nano[1], pcb_t]);
    color("#111") translate([20, nano[1] / 2 - 3.5, pcb_t]) cube([7, 7, 1.4]);
    color("#111") translate([7.5, nano[1] / 2 - 2, pcb_t]) cube([10, 4, 1.6]);
    color("#d0d0d0") translate([33, 2, pcb_t]) cube([4, 3, 1.5]);
    color("#c9cdd2") translate([-usb_over, nano[1] / 2 - usbc[1] / 2, pcb_t]) cube([usbc[0], usbc[1], usbc[2]]);
  }
  for (k = [0, 6]) let(p = gxy(0, k)) translate([p[0], p[1], 0]) pin_strip(15);
}

module tmc_driver(i) {
  c = tmc_c(i);
  translate([c[0], c[1], 0]) {
    for (r = [-1, 1]) translate([-3.5 * gp, r * 2.5 * gp, 0]) pin_strip(8);
    translate([-tmc[1] / 2, -tmc[0] / 2, mod_z]) color("#151515") cube([tmc[1], tmc[0], pcb_t]);
    color("#2b2b2b") translate([-3, -3, mod_z + pcb_t]) cube([6, 6, 0.6]);                      // площадка теплоотвода
    color("#e8e8e8") translate([tmc[1] / 2 - 4.5, -tmc[0] / 2 + 0.6, mod_z + pcb_t]) cube([3, 3, 1.5]);   // подстроечник
    color("#8a8a8a") for (x = [-6, -3.5, 4]) translate([x, 4, mod_z + pcb_t]) cube([1.6, 0.8, 0.6]);
  }
}

module mp1584() translate([mp_o[0], mp_o[1], floor_t]) {
  color("#f2f2f2") cube([mp[0], mp[1], tape]);
  translate([0, 0, tape]) {
    color("#1565c0") cube([mp[0], mp[1], 1.6]);
    color("#3a3a3a") translate([8, 5, 1.6]) cube([7, 7, 3]);              // дроссель
    color("#1d1d1d") translate([2.5, 6, 1.6]) cube([3, 4, 1.2]);
    color("#2a6cd6") translate([17, 1.5, 1.6]) cube([3.5, 3.5, 2]);       // подстроечник
  }
}

module nrf24_mini() translate([nrf_x, nrf_y - 0.5, nrf_z]) {   // стоймя: плоскость XZ, детали к −Y, площадки внизу
  color("#141414") cube([nrf[0], 1.0, nrf[1]]);
  color("#d6b65a") translate([1.5, 0.99, nrf[1] - 6]) cube([9, 0.02, 5]);
  color("#262626") translate([3.5, -0.9, 4]) cube([4, 0.9, 4]);
  color("#c9c9c9") translate([7.8, -0.8, 7.5]) cube([3.2, 0.8, 2.5]);
  color("#d6b65a") for (i = [0 : 7]) translate([1.55 + i * 1.27, -0.05, -0.01]) cube([0.7, 1.1, 1.2]);
}

// GX12-4 панельное гнездо: ось +X, x = 0 — наружная плоскость стенки (фланец и гайка — в 0,05 мм от стенки)
module gx12_socket() rotate([0, 90, 0]) {
  color("#a7abb1") translate([0, 0, 0.05]) cylinder(h = 2, d = 15, $fn = 6);
  color("#c9cdd2") difference() { translate([0, 0, 0.05]) cylinder(h = 9, d = 12, $fn = 48);
    translate([0, 0, 2]) cylinder(h = 9, d = 9.4, $fn = 48); }
  color("#1b1c1e") translate([0, 0, 1]) cylinder(h = 6.5, d = 9.3, $fn = 48);
  color("#d9b65a") for (a = [45 : 90 : 315]) rotate(a) translate([2.5, 0, 7]) cylinder(h = 1.5, d = 1, $fn = 12);
  color("#c9cdd2") translate([0, 0, -wall - 8]) cylinder(h = 8 + wall + 0.06, d = 11.8, $fn = 48);
  color("#a7abb1") translate([0, 0, -wall - 2.55]) cylinder(h = 2.5, d = 14 / cos(30), $fn = 6);
  color("#1b1c1e") translate([0, 0, -wall - 11]) cylinder(h = 3, d = 9.4, $fn = 48);
  color("#d9b65a") for (a = [45 : 90 : 315]) rotate(a) translate([2.5, 0, -wall - 16]) cylinder(h = 5, d = 1.6, $fn = 12);
}
module dc_jack() rotate([0, 90, 0]) {   // DC-099 5,5 × 2,1, резьба M8 — ось +X; ставится на левый торец зеркально
  color("#a7abb1") translate([0, 0, 0.05]) difference() { cylinder(h = 1.6, d = 10.5, $fn = 48);
    translate([0, 0, 0.5]) cylinder(h = 2, d = 5.6, $fn = 32); }
  color("#d9b65a") translate([0, 0, 0.05]) cylinder(h = 1.3, d = 2, $fn = 16);
  color("#c9cdd2") translate([0, 0, -wall - 9]) cylinder(h = 9 + wall + 0.06, d = 7.9, $fn = 40);
  color("#a7abb1") translate([0, 0, -wall - 2.05]) cylinder(h = 2, d = 11 / cos(30), $fn = 6);
  color("#1b1c1e") translate([0, 0, -wall - 14]) cylinder(h = 5, d = 9.5, $fn = 40);
  color("#d9b65a") for (a = [0, 120, 240]) rotate(a) translate([2.8, -0.5, -wall - 19]) cube([1.2, 1, 5]);
}

module perfboard(holes = false) color("#2e7d32") translate([0, 0, pcb_z]) linear_extrude(pcb_t) difference() {
  translate(pcb_o) square(pcb);
  for (p = pcb_scr) translate(p) circle(d = 3.2, $fn = 20);
  if (holes) for (j = [-1 : 26], k = [0 : 12]) translate(gxy(j, k)) circle(d = 1.0, $fn = 8);
}
module under_parts() {                 // под платой
  color("#e8c547") translate([ptc_o[0], ptc_o[1], pcb_z - ptc[2]]) cube(ptc);
  color("#1a1a1a") translate([ss34_c[0] - 2.15, ss34_c[1] - 1.3, pcb_z - 2.3]) cube([4.3, 2.6, 2.3]);
}
module resistors() for (r = res) let(a = gxy(r[0], r[2]), b = gxy(r[1], r[2]), m = (a + b) / 2) {
  color("#d9c7a0") translate([m[0] - 3, m[1], pcb_top + 1.15]) rotate([0, 90, 0]) cylinder(h = 6, d = 2.2, $fn = 16);
  color("#b8bcc2") for (q = [a, b]) hull() {
    translate([q[0], q[1], pcb_top]) cylinder(h = 1.15, d = 0.6, $fn = 8);
    translate([q[0] + (q[0] < m[0] ? 0.3 : -0.3), q[1], pcb_top + 1.15]) cylinder(h = 0.1, d = 0.6, $fn = 8);
  }
  color("#b8bcc2") translate([min(a[0], b[0]), m[1], pcb_top + 1.15]) rotate([0, 90, 0]) cylinder(h = abs(b[0] - a[0]), d = 0.6, $fn = 8);
}
module board_parts() {                 // всё, что впаяно в плату (без проводов)
  nano_board();
  for (i = [0, 1]) tmc_driver(i);
  for (c = caps) translate([c[0], c[1], pcb_top]) { color("#1e3a8a") cylinder(h = cap_h, d = cap_d, $fn = 32);
    color("#c0c0c0") translate([0, 0, cap_h - 0.01]) cylinder(h = 0.01, d = cap_d - 1, $fn = 32); }
  under_parts();
  resistors();
}
module board(holes = false) { perfboard(holes); board_parts(); }

module connectors() {
  for (c = gx) translate([L / 2, c[0], gx_z]) gx12_socket();
  translate([-L / 2, dc_y, dc_z]) mirror([1, 0, 0]) dc_jack();
}
module electronics() { board(); mp1584(); connectors(); nrf24_mini(); }

// провода — только для картинок
module wire(pts, d = 1.2, c = "#1b1b1b") color(c) for (i = [0 : len(pts) - 2])
  hull() { translate(pts[i]) sphere(d = d, $fn = 8); translate(pts[i + 1]) sphere(d = d, $fn = 8); }
oled_cols = ["#e53935", "#8e24aa", "#3949ab", "#00897b", "#7cb342", "#fdd835", "#fb8c00", "#212121", "#d32f2f"];
module wires() {
  zt = mod_top - 1.6 - 2.5 - hdr_cut;    // концы штырей модуля
  for (i = [0 : 8]) let(x = mx + hdr_x0 + i * 2.54, p = gxy(round((x - gx0) / gp), 12))
    wire([[x, my + hdr_y, zt + 0.5], [x, my + hdr_y - 0.5, zt - 2], [p[0], p[1] - 0.5, pcb_top + 2.5], [p[0], p[1], pcb_top + 0.3]],
         0.9, oled_cols[i]);
  for (i = [0 : 6]) let(p = gxy(9 + i, 11))
    wire([[nrf_x + 1.9 + i * 1.27, nrf_y - 0.6, nrf_z + 0.4], [nrf_x + 1.9 + i * 1.27, nrf_y - 2.5, pcb_top + 1.2],
          [p[0], p[1] + 1.5, pcb_top + 1.2], [p[0], p[1], pcb_top + 0.3]], 0.6, "#6d6d6d");
  for (n = [0, 1], i = [0 : 3]) let(c = gx[n], a = 45 + 90 * i, yy = c[0] + 2.5 * cos(a), zz = gx_z + 2.5 * sin(a),
                                    p = gxy(i < 2 ? 26 : 25, gx_k[n][i % 2]))
    wire([[IX - 15.8, yy, zz], [IX - 17, yy, zz], [p[0] + 0.8, p[1], pcb_top + 3], [p[0], p[1], pcb_top + 0.3]], 0.9,
         ["#f08a24", "#e86aa6", "#f2c919", "#1e5bd8"][i]);   // контакты 1–4: 1A, 1B, 2A, 2B
  for (i = [0, 1]) let(p = gxy(5, 9 + i))
    wire([[-IX + 16.6, dc_y + (i - 0.5) * 3.4, dc_z - 2], [-IX + 17.5, dc_y + (i - 0.5) * 3.4, pcb_top + 4],
          [p[0], p[1], pcb_top + 2], [p[0], p[1], pcb_top + 0.3]], 1.2, i == 0 ? "#b71c1c" : "#212121");
  // MP1584: вход (IN−, IN+) — к j24 k3 / k9, выход (OUT−, OUT+) — к j25 / j26 ряда k6 (снизу платы)
  for (i = [0 : 3]) let(x = mp_o[0] + (i < 2 ? 1.5 : mp[0] - 1.5), y = mp_o[1] + (i % 2 == 0 ? 1.5 : mp[1] - 1.5),
                       p = [gxy(24, 3), gxy(24, 9), gxy(25, 6), gxy(26, 6)][i])
    wire([[x, y, floor_t + tape + 1.7], [x, y, floor_t + tape + 4], [p[0] + (i < 2 ? 0 : 3), p[1], pcb_z - 1.5],
          [p[0], p[1], pcb_z - 0.3]], 0.8, i % 2 == 0 ? "#212121" : "#b71c1c");
}

// крепёж — для картинок и проверок
module screw(len, hd = 5.5, hh = 3, d = 3) {   // головкой вниз от z = 0, стержень вверх
  color("#2b2d31") { translate([0, 0, -hh]) cylinder(h = hh, d = hd, $fn = 24); cylinder(h = len, d = d, $fn = 16); }
}
module csk_screw(len) color("#2b2d31") {        // потай: верх головки — z = 0, стержень вниз
  translate([0, 0, -1.65]) cylinder(h = 1.65, d1 = 3, d2 = 6, $fn = 24); translate([0, 0, -len]) cylinder(h = len, d = 3, $fn = 16);
}
module insert(h = 5.7) color("#c9a227") cylinder(h = h, d = 4.6, $fn = 20);
module hardware(ex = 0, top = true) {
  for (p = pcb_scr) {
    translate([p[0], p[1], pcb_z - 5.9]) insert();
    translate([p[0], p[1], pcb_top + 0.9 * ex]) rotate([180, 0, 0]) screw(6, 5.7, 1.65);
  }
  for (p = posts) translate([p[0], p[1], split - 5.9 + 0.8 * ex]) insert();
  for (s = [-1, 1]) translate([0, s * m3_y, 0.2 - 0.6 * ex]) insert();
  color("#9ea3a8") translate([0, 0, floor_t + 0.05 + 0.4 * ex]) difference() {
    cylinder(h = 5.5, d = 11.1 / cos(30), $fn = 6); translate([0, 0, -1]) cylinder(h = 8, d = 6.35, $fn = 24);
  }
  if (top) {
    for (p = posts) translate([p[0], p[1], H + 2.0 * ex]) csk_screw(8);
    for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top - 1.6 + 0.75 * ex]) screw(6);
  }
}

module mod_placed(back = true) translate([mx, my, mod_top]) oled_module(back);
module knob_placed(e = 0) translate([mx + enc_c[0], my + enc_c[1], H + 1.0 + e]) knob();
module btns_placed(e = 0) for (b = btns) translate([mx + b[0], my + b[1], H + e]) button();

module lid_two_color() {               // 0,6 мм от лица — графит, остальное — оранжевый (смена прутка); 0,59 — чтобы дно букв (0,6) целиком было оранжевым
  color("#1d1f22") intersection() { lid(); translate([-60, -40, H - 0.59]) cube([120, 80, 1]); }
  color("#f07d00") difference() { lid(); translate([-60, -40, H - 0.59]) cube([120, 80, 1]); }
}
module paint() color("#e9e9e9") {
  for (c = gx) translate([L / 2 - 0.55, c[0], lbl_z]) rotate([90, 0, 90]) linear_extrude(0.05)
    text(c[1], size = 2.6, font = font_b, halign = "center", valign = "center");
  for (t = [["USB", usb_y], ["9–12 V", dc_y]]) translate([-L / 2 + 0.55, t[1], lbl_z]) rotate([90, 0, -90]) linear_extrude(0.05)
    text(t[0], size = 2.6, font = font_b, halign = "center", valign = "center");
}
module screen_ui() {
  color("white") translate([aa_c[0] - 14.2, aa_c[1], glass_h + 0.01]) linear_extrude(0.05) {
    translate([0, 5.0]) text("FOCUS  42%", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
    translate([0, 1.6]) text("ZOOM   18%", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
    translate([0, -1.8]) text("NIKON 16-85", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
    translate([0, -5.2]) text("CH10  12.1V", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
  }
}

module box(ex = 0, inside = false, hw = false) {
  color("#33363b") base();
  paint();
  translate([0, 0, 0]) connectors();
  if (inside) { translate([0, 0, 0.6 * ex]) { board(); nrf24_mini(); } mp1584(); if (ex == 0) wires(); }
  if (hw) hardware(ex);
  translate([0, 0, 1.6 * ex]) lid_two_color();
  color("#f07d00") btns_placed(1.9 * ex);
  translate([0, 0, 1.2 * ex]) { mod_placed(); translate([mx, my, mod_top]) screen_ui(); }
  color("#26282c") knob_placed(2.4 * ex);
}

if (part == "base") base();
if (part == "lid") translate([0, 0, H]) rotate([180, 0, 0]) lid();
if (part == "knob") translate([0, 0, knob_h]) rotate([180, 0, 0]) knob();
if (part == "button") translate([0, 0, btn_up]) rotate([180, 0, 0]) button();
if (part == "assembly") box();
if (part == "exploded") box(ex = 22, inside = true, hw = true);
if (part == "inside") { color("#33363b") base(); paint(); connectors(); board(); mp1584(); nrf24_mini(); wires(); hardware(0, false); }
if (part == "board") { board(true); wires(); nrf24_mini(); mp1584(); connectors(); }
if (part == "plate") {
  color("#33363b") base();
  translate([0, -62, H]) rotate([180, 0, 0]) lid_two_color();
  color("#26282c") translate([62, 0, knob_h]) rotate([180, 0, 0]) knob();
  color("#f07d00") for (i = [0, 1]) translate([60 + i * 10, -22, btn_up]) rotate([180, 0, 0]) button();
}
// проверки: каждая должна дать пустой результат (0,05 мм — не считать касания)
module housing() { base(); lid(); btns_placed(); knob_placed(); }
if (part == "check" && chk == 1) intersection() { housing(); translate([0, 0, 0.05]) electronics(); }
if (part == "check" && chk == 2) intersection() {
  union() { mod_placed(); translate([mx, my, mod_top]) oled_keepout(); }
  translate([0, 0, -0.05]) electronics();
}
if (part == "check" && chk == 3) intersection() {
  union() { base(); lid(); }
  translate([0, 0, -0.05]) union() { mod_placed(); translate([mx, my, mod_top]) oled_keepout(); }
}
if (part == "check" && chk == 4) {
  intersection() { knob_placed(); union() { btns_placed(); lid(); } }
  intersection() { btns_placed(); lid(); }
}
if (part == "check" && chk == 5) {
  // шестигранник/отвёртка Ø5 к винтам платы (сверху; плата уже с деталями, разъёмов ещё нет): основание, детали, nRF
  intersection() {
    for (p = pcb_scr) translate([p[0], p[1], pcb_top + 1.7]) cylinder(h = split - pcb_top, d = 5, $fn = 24);
    union() { base(); board_parts(); nrf24_mini(); }
  }
  // отвёртка Ø5 к винтам модуля (крышка вверх дном, снизу модуля): крышка и модуль
  intersection() {
    for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top - 1.6 - 3.2 - 30])
      cylinder(h = 30, d = 5, $fn = 24);
    union() { lid(); mod_placed(); }
  }
}
if (part == "check" && chk == 6) {   // плату с деталями опускают сверху (разъёмов ещё нет): след движения ∩ основание
  intersection() {
    union() {
      hull() for (dz = [0, 40]) translate([0, 0, dz]) perfboard();
      hull() for (dz = [0, 40]) translate([0, 0, dz]) under_parts();
      for (c = caps) translate([c[0], c[1], pcb_top]) cylinder(h = cap_h + 40, d = cap_d, $fn = 32);
      hull() for (dz = [0, 40]) translate([0, 0, dz]) translate([nano_o[0] - usb_over, nano_o[1], mod_z]) cube([nano[0] + usb_over, nano[1], 5]);
      for (i = [0, 1]) let(c = tmc_c(i)) translate([c[0] - tmc[1] / 2, c[1] - tmc[0] / 2, pcb_top]) cube([tmc[1], tmc[0], 45]);
    }
    translate([0, 0, -0.05]) base();
  }
  intersection() { hull() for (dz = [0, 40]) translate([0, 0, dz]) mp1584(); translate([0, 0, -0.05]) base(); }
}
