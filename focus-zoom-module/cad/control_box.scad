// FZ-1 · блок управления, корпус версии 4 (27.12.2026): тонкая чёрная плита — оранжевая нить — ребристый корпус — круглый диск у ручки.
// Электроника та же, что в версии 3; меняется только корпус (детали 1–4) и появились оранжевая рамка и диск.
// ЦВЕТ: ни одна деталь не печатается двумя прутками. Оранжевое — отдельные сплошные детали: рамка (нить по борту вместе с буквами FZ-1,
// F, Z и знаками «назад» и «ОК» — один кусок 3,1 мм) и два сегмента-кнопки диска. Буквы входят в проёмы плиты изнутри.
// Внутри: макетка 73,3 × 34 (или заводская плата тех же размеров) на трёх стойках со вставками M3; на ней Nano LGT8F328P (USB-C — в окне левого
// торца), 2 × TMC2209, 2 × 100 мкФ; MP1584 — на дне на скотче; nRF24 mini — стоймя в пазах двух рёбер; модуль Estardyn 1,3" OLED + EC11 +
// две кнопки — на 4 стойках плиты. GX12-4 × 2 — на правом торце (F — фокус, Z — зум), питание 5,5 × 2,1 и USB-C — на левом.
// Крепление снизу: гайка 1/4"-20 в дне и 2 вставки M3 (y = ±13) — хомут на ножку (leg_clamp.scad) и башмак на ручку клетки (handle_mount.scad).
// Плита держится так: три зацепа (слева и по бортам) заходят под уступы основания сдвигом влево на 1,8 мм, справа — два потайных винта M3×25 (DIN 7991) СНИЗУ.
// Сборка:
//  1. Вставки M3: 3 — в стойки платы, 2 — в дно снизу, 2 — в бобышки плиты снизу. Гайку 1/4" — в гнездо дна.
//  2. Плату собрать снаружи, MP1584 — на скотч в дно, плату — на стойки (3 × M3×6), nRF24 — в пазы, разъёмы — снаружи в торцы, провода припаять.
//  3. Плиту — лицом на стол. Вложить рамку: буквы — в проёмы, заподлицо. В круглое окно — диск, в его прорези — два сегмента-кнопки.
//  4. Модуль OLED — экраном вниз на 4 стойки, 4 × M3×6: он держит и диск, и кнопки. Припаять 9 проводов.
//  5. Плиту опустить на основание, сдвинув на 2 мм вправо, и подвинуть влево до совпадения краёв; снизу — 2 × M3×25. Ручку — на вал.
// Печать: каждая деталь — одним цветом и без поддержек. Основание — дном на стол; плита — лицом на стол; рамка — плашмя, буквами вверх;
// сегменты — плоским низом; диск — верхом (узким краем) на стол; ручка — верхом на стол.
include <lib/style.scad>
include <lib/glyphs.scad>

part = "assembly";   // base | lid | frame | turret | button | knob | coupon | coupon_a | assembly | exploded | inside | board | plate | check
chk = 1;             // для part="check" — см. конец файла; каждая проверка должна дать пустой результат, кроме 9 (зацепы держат)
flute = 1;           // 1 — тонкие рёбра по борту, 0 — гладкий борт

// ======================= форма =======================
H = 31;                                     // лицо плиты
top_t = 2.0; fr_t = 1.2;                    // плита, оранжевая рамка
ZF = H - top_t; ZR = ZF - fr_t;             // 29 — низ плиты; 27,8 — верх борта основания
wall = 2.4; floor_t = 2.4;
A0 = 48; B0 = 26.3; NS = 5.2;               // полуоси борта у рамки и показатель суперэллипса
LA = 48.9; LB = 27.2;                       // плита: полуоси по самой широкой линии
EX = 46;                                    // плоские торцы с разъёмами
IXW = EX - wall;                            // 43,6 — внутренняя плоскость торца
Zc = 20; Rz = 21.53; Rx = 8.57;              // профиль борта: дуга, у дна 45°
function inset(z) = z >= Zc ? 0 : Rx * (1 - cos(asin((Zc - z) / Rz)));
function ax(z) = A0 - 0.66 * inset(z);
function by(z) = B0 - inset(z);
rib_p = 2.0; rib_d = 0.5; rib_z = 24.4;    // рёбра борта: шаг, глубина, верх

// суперэллипс: точки через равные промежутки по длине борта
function ur(t, n) = pow(pow(abs(cos(t)), n) + pow(abs(sin(t)), n), -1 / n);
_m = 1440;
_pt = [for (i = [0 : _m]) let(t = 360 * i / _m, r = ur(t, NS)) [A0 * r * cos(t), B0 * r * sin(t)]];
_ln = [for (i = 0, s = 0; i <= _m; s = s + (i < _m ? norm(_pt[i + 1] - _pt[i]) : 0), i = i + 1) [s, 360 * i / _m]];
PL = _ln[_m][0];
NR = 4 * round(PL / rib_p / 4); PPR = 8; NP = NR * PPR;
U = [for (i = [0 : NP - 1]) let(t = lookup(i / NP * PL, _ln), r = ur(t, NS)) [r * cos(t), r * sin(t)]];
function spw(v, p) = sign(v) * pow(abs(v), p);
function nrm(a, b, q) = let(g = [spw(q[0], NS - 1) / a, spw(q[1], NS - 1) / b]) g / norm(g);
function wave(i) = 1 - abs(sin(180 * (i % PPR) / PPR));
// кольцо точек сечения: полуоси a, b, рёбра глубиной d
function ring(a, b, z, d = 0) = [for (i = [0 : NP - 1]) let(q = U[i], n = d > 0 ? nrm(a, b, q) : [0, 0], w = d > 0 ? d * wave(i) : 0)
  [a * q[0] - n[0] * w, b * q[1] - n[1] * w, z]];
module loft(sl) {                           // sl = [[a, b, z, d], …] снизу вверх
  m = len(sl); pts = [for (s = sl) each ring(s[0], s[1], s[2], s[3])];
  polyhedron(points = pts, convexity = 6, faces = concat(
    [[for (i = [0 : NP - 1]) i]], [[for (i = [NP - 1 : -1 : 0]) (m - 1) * NP + i]],
    [for (j = [0 : m - 2], i = [0 : NP - 1]) let(k = (i + 1) % NP) [j * NP + i, (j + 1) * NP + i, (j + 1) * NP + k]],
    [for (j = [0 : m - 2], i = [0 : NP - 1]) let(k = (i + 1) % NP) [j * NP + i, (j + 1) * NP + k, j * NP + k]]));
}
module plan(a, b, off = 0) offset(delta = off) polygon([for (i = [0 : 2 : NP - 1]) [a * U[i][0], b * U[i][1]]]);

// ---- макетка: сетка 2,54, j — вдоль X, k — вдоль Y ----
gp = 2.54; gx0 = -38.59; gy0 = -15.24;
function gxy(j, k) = [gx0 + j * gp, gy0 + k * gp];
pcb = [73.3, 34]; pcb_o = [-43.3, -17];   // вырезать из 6 × 8 см: j −1…26, k 0…12
pcb_z = 9.5; pcb_t = 1.6; pcb_top = pcb_z + pcb_t;
pin_up = 2.5;                          // пластик штыревой линейки: платы Nano и драйверов — на 2,5 мм над макеткой
mod_z = pcb_top + pin_up;              // низ плат Nano и драйверов (13,6)
pcb_scr = [gxy(0, 12), gxy(26, 12), gxy(26, 0)];   // винты платы — в отверстиях сетки (рассверлить до 3,2)
pcb_sup = [[-IXW - 0.5, -17], [3.1, 4]];   // упор без винта — полка от левой стенки под углом платы (x до −41,0, y −17…−13);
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
mp_o = [19.6, -8.5]; mp = [22, 17]; tape = 1.0;   // MP1584 на скотче
nrf = [12, 18]; nrf_x = -16; nrf_y = 20.5; nrf_z = 10.2;   // nRF24 стоймя: плоскость y 20…21, детали к −Y, площадки внизу
nrf_eng = 0.8;                         // захват края платы nRF пазом рёбер

// ---- разъёмы ----
gx = [9, -9]; gx_z = 17; gx_d = 12.2;   // правый торец (X+): F — фокус (y = 9), Z — зум (y = −9)
gx_k = [[8, 10], [2, 4]];              // площадки проводов GX12 на плате: j 25–26, ряды k (в стороне от винтов платы)
dc_y = 7.0; dc_z = 17.6; dc_d = 8.2;   // левый торец (X−): DC-099 5,5 × 2,1, резьба M8 (гнездо M11 — поставить 11.2);
                                       // 25.12: было 6,5 — гайка 11 мм задевала край платы Nano на 0,3 мм
lbl_z = 9.6;                            // подписи «USB» и «9–12 V» — под гнёздами
// ---- крепление снизу ----
nut_af = 11.3; q_boss = [17, 8.0];     // гайка 1/4"-20 (7/16" = 11,1 под ключ, 5,6 толщина) в бобышке Ø17 × 8
m3_y = 13; m3_boss = [8, 7];           // вставки M3 снизу, бобышки Ø8 × 7

// ---- модуль Estardyn на крышке ----
mx = -3; my = 0;                       // центр платы модуля в координатах блока
mod = [64.5, 34.5]; mod_holes = [29.5, 14.5];
enc_h = 6.5;                           // корпус EC11 над платой — ЗАМЕРИТЬ (ниже — только зазор больше)
sw_h = 2.5; glass_h = 2.1;             // кнопки модуля (SMD 3 × 6 × 2,5 по фото), стекло OLED
mod_top = 25;                          // верх платы модуля
aa = [31.4, 16.7]; aa_c = [-11.0, 1.5];       // окно у стекла (видимое поле 29,4 × 14,7 + запас)
glass = [34.5, 23.0]; glass_c = [-10.9, -0.6];
enc_c = [21.3, 0]; bush_d = 8.2;
btns = [[21.2, 12.2], [21.2, -11.9]];  // BACK (НАЗАД), CONFIRM (ОК)
knob_hole = "D";                       // конец вала энкодера: "D" — с лыской (box-knob.stl);
                                       // "knurl" — с накаткой (box-knob-nakatka.stl: -D 'knob_hole="knurl"')
hdr_x0 = -19.9; hdr_y = 15.45;         // 9 выводов модуля: CON SDA SCL PSH TRA TRB BAK GND VCC
hdr_cut = 2.0;                         // штыри модуля укоротить до 2 мм — к ним припаять провода
EC = [mx + enc_c[0], my + enc_c[1]];      // ось энкодера

// ======================= крепёж крышки: зацепы (сдвиг на sl влево) + 2 × M3×25 DIN 7991 снизу =======================
scr = [[33.7, 15.6], [33.7, -15.6]]; scr_r = 3.4; bos_r = 3.2; seat = 1.6; zc = 22.2; zb = 22.4;   // верх потайной головки DIN 7991 (конус 45° — печатается без мостов, вокруг него сплошной пластик); верх колонны (упор: дальше винт крышку не прогнёт); низ бобышки крышки
sl = 1.8; hg = 0.12;                        // сдвиг крышки при закрывании; зазор клина 45°
hz = 23.2; hx = 2.0; hy = [20.3, 23.7]; ht = 4.0;      // зацепы у бортов: низ уступа у его края, x уступа, y от-до, толщина зацепа
hzl = 24.6; hl = [-13.2, 0.2];              // зацеп слева: входит в выемку торцевой стенки над окном USB (внутрь ничего не выступает — плата опускается свободно)
module xz(y0, y1) translate([0, y1, 0]) rotate([90, 0, 0]) linear_extrude(y1 - y0) children();
module ledges() for (q = [0, 1]) mirror([0, q, 0]) {      // уступы у бортов, низ 45°
  translate([hx - 2.5, hy[0], 0]) cube([2.5, 6, hz + 1.4]);
  xz(hy[0], hy[0] + 6) polygon([[hx - .01, hz - 2.31], [hx + 2.3, hz], [hx + 2.3, hz + 1.4], [hx - .01, hz + 1.4]]);
}
module ledge_cut() xz(hl[0] - 0.4, hl[1] + 0.4) polygon([[-IXW + .01, hzl + .01], [-IXW - 1.4, hzl - 1.4], [-IXW - 1.4, hzl - 3.0], [-IXW + .01, hzl - 3.0]]);
// профиль зацепа: x = 0 — край уступа, выступ — в минус; k — высота края уступа; у корня — косынка 45°
module hook2d(t, k) polygon([[.3, k + .3 - hg * sqrt(2)], [-1.05, k - 1.05 - hg * sqrt(2)], [-1.05, k - 2.0], [-.05, k - 2.8], [.3 + t, k - 2.8], [.3 + t, ZF - 1.2], [1.5 + t, ZF], [1.5 + t, ZF + .2], [.3, ZF + .2]]);
module hooks() { xz(hl[0], hl[1]) translate([-IXW, 0]) hook2d(2.6, hzl);
  for (q = [0, 1]) mirror([0, q, 0]) xz(hy[0], hy[1]) translate([hx + 2.3, 0]) hook2d(ht, hz); }

// ======================= диск управления =======================
RT = 13.5; RH = 13.7; RL = 14.55; ze = 31.5; zt = 34.9; r1 = 10.3;   // край, отверстие плиты, замок; верх кромки, верх конуса
rb0 = 9.9; ab = 40; lift = 0.3; zbb = 27.65;                             // дуги-кнопки: внутренний радиус, половина угла, выступ над конусом, низ
kn_r = 8.0; kn_z = zt + 0.9; kn_h = 11.8;

module sector(a0, a1, r = 40) polygon(concat([[0, 0]], [for (i = [0 : 12]) let(t = a0 + (a1 - a0) * i / 12) [r * cos(t), r * sin(t)]]));
module arc2d(r0, r1, a0, a1, g = 0) offset(delta = g) offset(r = 0.5) offset(delta = -0.5) intersection() {
  difference() { circle(r = r1, $fn = 160); circle(r = r0, $fn = 160); } sector(a0, a1); }

// ======================= знаки: трафаретные буквы (lib/glyphs.scad) =======================
tx_h = 5.9; tx_s = 1.5; tx_g = 2.1; tx_c = [mx + aa_c[0], -17.4]; mk_cl = 0.2;   // «FZ-1»; зазор буквы в проёме на сторону
mk_x = 41.8; mk_h = 4.6; mk_s = 1.45;                                     // F и Z у гнёзд моторов
module marks2d(g = 0) offset(delta = g) {     // контур проёмов в плите; знаки рамки — на mk_cl уже
  translate(tx_c) gtext("FZ-1", tx_h, tx_s, 0.9, tx_g);
  translate([EC[0], 19.7]) for (k = [-1, 1]) hull() { translate([-0.95, 0]) circle(r = .75, $fn = 28); translate([0.95, k * 1.75]) circle(r = .75, $fn = 28); }   // «назад»
  translate([EC[0], -19.6]) circle(r = 1.6, $fn = 40);                       // «ОК»
  translate([mk_x, gx[0]]) gtext("F", mk_h, mk_s, 1, 0);
  translate([mk_x, gx[1]]) gtext("Z", mk_h, mk_s, 1, 0);
}

// ======================= основание =======================
_zs = concat([for (i = [0 : 24]) let(q = i / 24) Zc * q], [rib_z, rib_z + 0.8, ZR]);
module hull_out(d = rib_d) loft([for (z = _zs) [ax(z), by(z), z, flute == 0 || z > rib_z + 0.1 ? 0 : d]]);
module hull_core(e = 0.9) loft([for (z = _zs) [ax(z) - e, by(z) - e, z, 0]]);
module cavity() intersection() {
  loft([for (z = concat([for (i = [0 : 12]) floor_t + (Zc - floor_t) * i / 12], [40])) [ax(z) - wall, by(z) - wall, z, 0]]);
  translate([-IXW, -60, -1]) cube([2 * IXW, 120, 60]);
}
module faces() for (s = [0, 1]) mirror([s, 0, 0])       // плоские торцы под «козырьком» 45°
  rotate([90, 0, 0]) translate([0, 0, -60]) linear_extrude(120) polygon([[EX, -5], [EX, 25.9], [EX + 4, 29.9], [EX + 20, 29.9], [EX + 20, -5]]);
module nrf_posts() for (s = [0, 1]) {
  x0 = s == 0 ? nrf_x + nrf_eng - 3.6 : nrf_x + nrf[0] - nrf_eng;
  difference() {
    translate([x0, nrf_y - 2, 0]) cube([3.6, 8, ZR]);
    translate([s == 0 ? nrf_x - 0.2 : nrf_x + nrf[0] - nrf_eng - 0.1, nrf_y - 0.65, nrf_z]) cube([nrf_eng + 0.3, 1.3, 30]);
    translate([x0 - 1, nrf_y - 2.01, ZR - 2]) rotate([45, 0, 0]) cube([6, 3, 3]);
  }
}
module base() difference() {
  union() {
    difference() { hull_out(); cavity(); translate([-IXW, -17.3, 9.3]) cube([IXW + 30.4, 34.6, 30]); }
    intersection() {
      hull_core();
      union() {
        for (p = scr) { translate([p[0], p[1], 0]) cylinder(h = zc, r = scr_r, $fn = 40);
          translate([p[0] - 1.4, p[1] > 0 ? p[1] : -30, 0]) cube([2.8, 30 - abs(p[1]), zc]); }      // ребро к борту
        for (p = pcb_scr) translate([p[0], p[1], 0]) cylinder(h = pcb_z, d = 6.5, $fn = 32);
        translate([pcb_sup[0][0], pcb_sup[0][1], 0]) cube([pcb_sup[1][0], pcb_sup[1][1], pcb_z]);
        cylinder(h = q_boss[1], d = q_boss[0], $fn = 48);
        for (s = [-1, 1]) translate([0, s * m3_y, 0]) cylinder(h = m3_boss[1], d = m3_boss[0], $fn = 32);
        nrf_posts(); ledges();
      }
    }
  }
  faces();
  for (p = scr) translate([p[0], p[1], 0]) {
    translate([0, 0, -1]) cylinder(h = seat - 0.2 + 1, d = 6.4, $fn = 48);
    translate([0, 0, seat - 0.21]) cylinder(h = (6.4 - m3_clear) / 2 + 0.01, d1 = 6.42, d2 = m3_clear, $fn = 48);
    cylinder(h = 40, d = m3_clear, $fn = 28);
  }
  ledge_cut();
  for (y = gx) translate([26, y, gx_z]) rotate([0, 90, 0]) { cylinder(h = 9.8, r = 4.2, $fn = 40); translate([0, 0, 6.2]) cylinder(h = 3.4, r = 5.2, $fn = 48); translate([0, 0, 9.2]) cylinder(h = 9, r = 6.3, $fn = 48); }   // место задних частей GX12
  for (q = [0, 1]) mirror([0, q, 0]) { translate([26, 0, gx_z]) cube([9.3, gx[0] + 5.2, 12]); translate([26, 0, gx_z]) cube([11.4, gx[0] + 4.2, 12]); translate([35.2, 0, gx_z]) cube([2.2, gx[0] + 6.3, 12]); }   // колонны открыты внутрь: без нависаний
  for (p = pcb_scr) translate([p[0], p[1], pcb_z]) insert_hole(ins_depth, 0);
  translate([0, 0, floor_t]) cylinder(h = 10, d = nut_af / cos(30), $fn = 6);
  translate([0, 0, -1]) cylinder(h = floor_t + 2, d = 6.8, $fn = 32);
  translate([0, 0, -0.01]) cylinder(h = 0.61, d1 = 8, d2 = 6.8, $fn = 32);
  for (s = [-1, 1]) translate([0, s * m3_y, 0]) mirror([0, 0, 1]) insert_hole(ins_depth, 0);
  for (y = gx) translate([IXW - 1, y, gx_z]) rotate([0, 90, 0]) cylinder(h = wall + 2, d = gx_d, $fn = 64);
  for (y = gx) translate([IXW - 5, y, gx_z]) rotate([0, 90, 0]) cylinder(h = 5, r = 8.4, $fn = 48);
  translate([-EX - 1, dc_y, dc_z]) rotate([0, 90, 0]) cylinder(h = wall + 2, d = dc_d, $fn = 48);
  translate([-EX - 1, usb_y, usb_z]) rotate([0, 90, 0]) linear_extrude(wall + 2) rrect([usb_hole[1], usb_hole[0]], 2.5);
  for (t = [["USB", usb_y], ["9–12 V", dc_y + 0.4]]) translate([-EX - 0.01, t[1], lbl_z]) rotate([90, 0, 90]) mirror([1, 0, 0]) linear_extrude(0.61)
    text(t[0], size = 3.4, font = font_b, halign = "center", valign = "center");
  translate([-EX - 0.01, usb_y, usb_z]) rotate([0, 90, 0]) linear_extrude(0.8, scale = [usb_hole[1] / (usb_hole[1] + 1.6), usb_hole[0] / (usb_hole[0] + 1.6)])
    rrect([usb_hole[1] + 1.6, usb_hole[0] + 1.6], 3.3);
}

// ======================= оранжевая рамка =======================
module frame2d() difference() {
  plan(A0 - 0.35, B0 - 0.35);
  difference() {
    intersection() { plan(A0 - wall, B0 - wall); square([2 * IXW, 80], center = true); }
    translate([tx_c[0] - 12.5, -26]) square([25, 13.2]);                    // FZ-1
    translate([EC[0] - 3.4, 16.4]) square([6.8, 10]); translate([EC[0] - 3.4, -26.4]) square([6.8, 10]);
    translate([38.6, -13]) square([8, 26]);
  }
  for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1]]) circle(r = 3.3, $fn = 32);
  translate(EC) circle(r = RL + 0.5, $fn = 96);
}
module frame() { translate([0, 0, ZR]) linear_extrude(fr_t) frame2d(); translate([0, 0, ZR + 0.01]) linear_extrude(H - 0.1 - ZR) marks2d(-mk_cl); }

// ======================= плита-лицо =======================
module lid() difference() {
  union() {
    loft([[LA - 1.25, LB - 1.25, ZF, 0], [LA, LB, H - 0.65, 0], [LA - 0.55, LB - 0.55, H, 0]]);
    for (sx = [-1, 1], sy = [-1, 1]) difference() {
      translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top]) cylinder(h = ZF - mod_top + 0.01, r = 3.0, $fn = 32);
      translate([mx + glass_c[0], my + glass_c[1], 20]) linear_extrude(20) offset(r = 0.4) square(glass, center = true);
    }
    intersection() {
      union() { for (p = scr) translate([p[0], p[1], zb]) cylinder(h = ZF - zb + 0.01, r = bos_r, $fn = 40); hooks(); }
      translate([0, 0, 20]) linear_extrude(20) plan(A0 - 1.2, B0 - 1.2);
    }
    translate([mx + aa_c[0], my + aa_c[1], 27.4]) linear_extrude(ZF - 27.4 + 0.01) offset(r = 1.2) rrect(aa, 1.2);
  }
  // окно экрана: стенка 1,1 мм, выше — скос; к оператору (−Y) шире
  translate([mx + aa_c[0], my + aa_c[1], 0]) {
    translate([0, 0, 20]) linear_extrude(20) rrect(aa, 1.2);
    hull() { translate([0, 0, H - 1.0]) linear_extrude(0.01) rrect(aa, 1.2); translate([0, -0.35, H + 0.001]) linear_extrude(0.01) rrect([aa[0] + 1.7, aa[1] + 2.4], 2.0); }
    hull() { translate([0, 0, 28.2]) linear_extrude(0.01) rrect(aa, 1.2); translate([0, -1.4, H + 0.001]) linear_extrude(0.01) rrect([aa[0], aa[1] + 2.8], 2.0); }
  }
  translate([EC[0], EC[1], 0]) { translate([0, 0, 20]) cylinder(h = 20, r = RH, $fn = 160);
    translate([0, 0, ZF - 0.01]) cylinder(h = RL + 0.2 - RH + 0.01, r1 = RL + 0.2, r2 = RH, $fn = 160); }
  for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top - 0.01]) cylinder(h = 4.9, d = 2.7, $fn = 24);
  for (p = scr) translate([p[0], p[1], zb]) mirror([0, 0, 1]) insert_hole(ins_depth, 0);
  translate([0, 0, ZF - 1]) linear_extrude(top_t + 2) marks2d(0);
  for (i = [1 : 3]) translate([0, 0, ZF - 1]) linear_extrude(1 + 0.2 * i) marks2d(0.1 * (4 - i));      // изнутри заход для знаков: 0,3 на 0,6 высоты
}

// ======================= диск (турель) =======================
module bodyR(r0, r1, z0, z1, f = 160) translate([0, 0, z0]) cylinder(h = z1 - z0, r1 = r0, r2 = r1, $fn = f);
module cone_out(e = 0, dz = 0) rotate_extrude($fn = 200) polygon([[0, 24], [RT - e, 24], [RT - e, ze - .35 + dz], [RT - .35 - e, ze + dz], [r1 + .3 - e, zt - .32 + dz], [r1 - .05 - e, zt + dz], [0, zt + dz]]);
module slot2d(g = 0) offset(delta = g) offset(r = .4) offset(delta = -.4) difference() { sector(90 - ab, 90 + ab, 30); circle(r = rb0, $fn = 160); }
module turret() translate([EC[0], EC[1], 0]) difference() {
  union() {
    intersection() { cone_out(); translate([0, 0, 28]) cylinder(h = 20, r = 30); }
    bodyR(RL, RT - .05, ZF, ZF + RL - RT + .05); bodyR(RL, RL, 26.3, ZF);
    intersection() { bodyR(RL, RL, mod_top + 0.02, ZF); for (q = [-1, 1]) translate([7.4, q * 9.2 - 2.2, 20]) cube([4, 4.4, 20]); }
  }
  translate([0, 0, 20]) linear_extrude(11.7) offset(r = .4) square(12.7 - .8, center = true);
  hull() { translate([0, 0, 31.69]) linear_extrude(.01) offset(r = .4) square(12.7 - .8, center = true); translate([0, 0, 34.0]) cylinder(h = .01, d = bush_d, $fn = 48); }
  translate([-1.8, -9, 20]) cube([3.6, 18, 6.6]); translate([mx + 12.3 - EC[0] - .5, 6.5, 20]) cube([4.2, 4.2, 7.0]); for (q = [-1, 1]) translate([q * 8.4 - 2.4, -7.2, 20]) cube([4.8, 14.4, 6.8]);
  translate([0, 0, 20]) cylinder(h = 20, d = bush_d, $fn = 48);
  for (q = [0, 1]) mirror([0, q, 0]) {
    translate([0, 0, 20]) linear_extrude(20) slot2d(.2);
    translate([0, 0, 20]) linear_extrude(9.5) sector(90 - ab - 8, 90 + ab + 8);
  }
  for (q = [-1, 1]) translate([mx + mod_holes[0] - EC[0], q * mod_holes[1], 20]) cylinder(h = 20, r = 3.2, $fn = 32);
}
module button() union() {                                                     // верхняя (НАЗАД); нижняя — та же деталь, повёрнутая на 180°
  intersection() { cone_out(0, lift); translate([0, 0, zbb]) linear_extrude(20) slot2d(); }
  intersection() { union() { bodyR(RL - .1, RL - .1, zbb, ZF - .2); bodyR(RL - .1, RT - .5, ZF - .2, ZF - .2 + RL - .1 - RT + .5); }
    translate([0, 0, 20]) linear_extrude(20) difference() { sector(90 - 16, 90 + 16); circle(r = 12, $fn = 96); } }
  translate([0, 0, zbb]) linear_extrude(29.25 - zbb) intersection() { difference() { circle(r = 12, $fn = 96); circle(r = 8.75, $fn = 96); } sector(90 - 24, 90 + 24); }
}
module btns_placed(z = 0) { translate([EC[0], 0, z]) button(); translate([EC[0], 0, z]) rotate(180) button(); }

// ======================= ручка =======================
KN = 48;
module knob(hole = knob_hole) {                                                               // z = 0 — низ
  rec = 0.8;
  function rr(z) = kn_r - 0.3 * z / kn_h;
  n = KN * 8; zs = [[0, -0.5, 0], [0.5, 0, 0], [1.1, 0, 0], [1.5, 0, .4], [kn_h - 2.3, 0, .4], [kn_h - 1.9, 0, 0], [kn_h - .9, 0, 0], [kn_h, -.9, 0]];
  difference() {
    polyhedron(convexity = 6, points = [for (s = zs, i = [0 : n - 1]) let(a = 360 * i / n, r = rr(s[0]) + s[1] - s[2] * (1 - abs(sin(180 * (i % 8) / 8)))) [r * cos(a), r * sin(a), s[0]]],
      faces = concat([[for (i = [0 : n - 1]) i]], [[for (i = [n - 1 : -1 : 0]) (len(zs) - 1) * n + i]],
        [for (j = [0 : len(zs) - 2], i = [0 : n - 1]) let(k = (i + 1) % n) [j * n + i, (j + 1) * n + i, (j + 1) * n + k]], [for (j = [0 : len(zs) - 2], i = [0 : n - 1]) let(k = (i + 1) % n) [j * n + i, (j + 1) * n + k, j * n + k]]));
    translate([0, 0, -1]) cylinder(h = rec + 1, d = 11.5, $fn = 64);
    translate([0, 0, rec - 0.01]) linear_extrude(kn_h - rec - 1.4) {
      if (hole == "D") intersection() { circle(d = 6.1, $fn = 40); translate([-4, -4]) square([8, 5.55]); }
      else difference() { circle(d = 6.2, $fn = 60); for (i = [0 : 5]) rotate(i * 60) translate([3.125, 0]) circle(d = 0.6, $fn = 16); }
    }
    translate([0, 0, rec - 0.02]) cylinder(h = 0.8, d1 = 7.2, d2 = 6.2, $fn = 48);
  }
}
module knob_placed(z = 0, hole = knob_hole) translate([EC[0], EC[1], kn_z + z]) knob(hole);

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
  color("#a7abb1") translate([0, 0, 0.05]) rotate(30) cylinder(h = 2, d = 15 / cos(30), $fn = 6);   // грани — вверх и вниз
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
  for (y = gx) translate([EX, y, gx_z]) gx12_socket();
  translate([-EX, dc_y, dc_z]) mirror([1, 0, 0]) dc_jack();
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
  for (n = [0, 1], i = [0 : 3]) let(a = 45 + 90 * i, yy = gx[n] + 2.5 * cos(a), zz = gx_z + 2.5 * sin(a),
                                    p = gxy(i < 2 ? 26 : 25, gx_k[n][i % 2]))
    wire([[IXW - 15.8, yy, zz], [IXW - 17, yy, zz], [p[0] + 0.8, p[1], pcb_top + 3], [p[0], p[1], pcb_top + 0.3]], 0.9,
         ["#f08a24", "#e86aa6", "#f2c919", "#1e5bd8"][i]);   // контакты 1–4: 1A, 1B, 2A, 2B
  for (i = [0, 1]) let(p = gxy(5, 9 + i))
    wire([[-IXW + 16.6, dc_y + (i - 0.5) * 3.4, dc_z - 2], [-IXW + 17.5, dc_y + (i - 0.5) * 3.4, pcb_top + 4],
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
module insert(h = 5.7) color("#c9a227") cylinder(h = h, d = 4.6, $fn = 20);
module csk(len, d = 3) color("#2b2d31") { cylinder(h = 1.5, d1 = 6, d2 = d, $fn = 32); cylinder(h = len, d = d, $fn = 16); }      // потайной: от z = 0 (верх головки) вверх
module hardware(ex = 0, top = true) {
  for (p = pcb_scr) {
    translate([p[0], p[1], pcb_z - 5.9]) insert();
    translate([p[0], p[1], pcb_top + 0.9 * ex]) rotate([180, 0, 0]) screw(6, 5.7, 1.65);
  }
  for (s = [-1, 1]) translate([0, s * m3_y, 0.2 - 0.6 * ex]) insert();
  color("#9ea3a8") translate([0, 0, floor_t + 0.05 + 0.4 * ex]) difference() {
    cylinder(h = 5.5, d = 11.1 / cos(30), $fn = 6); translate([0, 0, -1]) cylinder(h = 8, d = 6.35, $fn = 24);
  }
  if (top) {
    for (p = scr) { translate([p[0], p[1], zb + 0.1 + 1.6 * ex]) insert(); translate([p[0], p[1], seat - 1.2 * ex]) csk(25); }
    for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top - 1.6 + 0.75 * ex]) screw(6);
  }
}
module mod_placed(back = true) translate([mx, my, mod_top]) oled_module(back);
module screen_ui() {
  color("white") translate([aa_c[0] - 14.2, aa_c[1], glass_h + 0.01]) linear_extrude(0.05) {
    translate([0, 5.0]) text("FOCUS  42%", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
    translate([0, 1.6]) text("ZOOM   18%", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
    translate([0, -1.8]) text("NIKON 16-85", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
    translate([0, -5.2]) text("CH10  12.1V", size = 2.5, font = "Liberation Mono:style=Bold", valign = "center");
  }
}

module paint() color("#e9e9e4") for (t = [["USB", usb_y], ["9–12 V", dc_y + 0.4]]) translate([-EX + 0.55, t[1], lbl_z]) rotate([90, 0, 90]) mirror([1, 0, 0]) linear_extrude(0.05)   // краска в углублённых подписях — только для картинок
    text(t[0], size = 3.4, font = font_b, halign = "center", valign = "center");
module coupon(a = false) {           // проба зазора букв: та же плита 2 мм и та же рамка, что в блоке
  if (a) { linear_extrude(fr_t) rrect([29, 11], 1.5); translate([0, 0, .01]) linear_extrude(fr_t + top_t - .1) offset(delta = -mk_cl) gtext("FZ-1", tx_h, tx_s, 0.9, tx_g); }
  else mirror([0, 1, 0]) difference() { linear_extrude(top_t) rrect([31, 13], 2.5); translate([0, 0, -1]) linear_extrude(top_t + 2) gtext("FZ-1", tx_h, tx_s, 0.9, tx_g);
    for (i = [1 : 3]) translate([0, 0, top_t - 0.2 * i]) linear_extrude(1) offset(delta = 0.1 * (4 - i)) gtext("FZ-1", tx_h, tx_s, 0.9, tx_g); }
}
module lid_unit(e = 0) { color(BL) lid(); color(OR) translate([0, 0, -.5 * e]) frame(); color(BL) translate([0, 0, .8 * e]) turret(); color(OR) btns_placed(1.4 * e); }
module box(ex = 0, inside = false, hw = false) {
  color(GR) base();
  connectors();
  if (inside) { translate([0, 0, 0.6 * ex]) { board(); nrf24_mini(); } mp1584(); if (ex == 0) wires(); }
  if (hw) hardware(ex);
  translate([0, 0, 1.6 * ex]) lid_unit(ex);
  translate([0, 0, 0.9 * ex]) { mod_placed(); translate([mx, my, mod_top]) screen_ui(); }
  color(GR) knob_placed(4 * ex);
}
GR = "#33363b"; BL = "#1d1f22"; OR = "#f07d00";
if (part == "base") base();
if (part == "lid") translate([0, 0, H]) rotate([180, 0, 0]) lid();
if (part == "frame") translate([0, 0, -ZR]) frame();
if (part == "turret") translate([0, 0, zt]) rotate([180, 0, 0]) translate([-EC[0], 0, 0]) turret();
if (part == "button") translate([0, 0, -zbb]) button();
if (part == "knob") translate([0, 0, kn_h]) rotate([180, 0, 0]) knob();
if (part == "coupon") coupon();
if (part == "coupon_a") coupon(true);
if (part == "assembly") box();
if (part == "exploded") box(ex = 22, inside = true, hw = true);
if (part == "inside") { color(GR) base(); connectors(); board(); mp1584(); nrf24_mini(); wires(); hardware(0, false); }
if (part == "board") { board(true); wires(); nrf24_mini(); mp1584(); connectors(); }
if (part == "plate") {
  color(GR) base(); color(BL) translate([0, -64, H]) rotate([180, 0, 0]) lid(); color(OR) translate([0, 64, -ZR]) frame();
  color(BL) translate([75, 0, zt]) rotate([180, 0, 0]) translate([-EC[0], 0, 0]) turret(); color(GR) translate([75, -32, kn_h]) rotate([180, 0, 0]) knob();
  color(OR) for (i = [0, 1]) translate([75 + i * 26, 28, -zbb]) button();
}

// ======================= проверки =======================
module moved() { lid(); frame(); turret(); btns_placed(); translate([0, 0, -.02]) { mod_placed(); translate([mx, my, mod_top]) oled_keepout(); } }   // всё, что опускают вместе с плитой
module fixed() { base(); electronics(); }
module sweep6() {                    // след платы и MP1584, когда их опускают сверху
  hull() for (dz = [0, 40]) translate([0, 0, dz]) perfboard();
  hull() for (dz = [0, 40]) translate([0, 0, dz]) under_parts();
  for (c = caps) translate([c[0], c[1], pcb_top]) cylinder(h = cap_h + 40, d = cap_d, $fn = 32);
  hull() for (dz = [0, 40]) translate([0, 0, dz]) translate([nano_o[0] - usb_over, nano_o[1], mod_z]) cube([nano[0] + usb_over, nano[1], 5]);
  for (i = [0, 1]) let(c = tmc_c(i)) translate([c[0] - tmc[1] / 2, c[1] - tmc[0] / 2, pcb_top]) cube([tmc[1], tmc[0], 45]);
  hull() for (dz = [0, 40]) translate([0, 0, dz]) mp1584();
}
if (part == "check") {
  if (chk == 1) intersection() { union() { base(); lid(); frame(); turret(); btns_placed(); knob_placed(); } translate([0, 0, 0.05]) electronics(); }   // корпус и электроника
  if (chk == 2) intersection() { union() { mod_placed(); translate([mx, my, mod_top]) oled_keepout(); } translate([0, 0, -0.05]) electronics(); }      // модуль OLED и электроника
  if (chk == 3) intersection() { union() { base(); lid(); frame(); turret(); btns_placed(); } translate([0, 0, -0.05]) union() { mod_placed(); translate([mx, my, mod_top]) oled_keepout(); } }
  if (chk == 4) { intersection() { knob_placed(); union() { lid(); turret(); btns_placed(); } } translate([0, 0, 80]) intersection() { knob_placed(-0.8); union() { lid(); turret(); btns_placed(); } } }   // ручка: стоит и нажата
  if (chk == 5) {                    // отвёртка Ø5: винты платы сверху, винты модуля снизу плиты; ключ к винтам M3×25 — снизу
    intersection() { for (p = pcb_scr) translate([p[0], p[1], pcb_top + 1.7]) cylinder(h = 30, d = 5, $fn = 24); union() { base(); board_parts(); nrf24_mini(); } }
    translate([0, 0, 80]) intersection() { for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * mod_holes[0], my + sy * mod_holes[1], mod_top - 1.6 - 3.2 - 30]) cylinder(h = 30, d = 5, $fn = 24); union() { lid(); frame(); mod_placed(); } }
    translate([0, 0, 160]) intersection() { for (p = scr) translate([p[0], p[1], -40]) cylinder(h = 40 + seat - 0.05, d = 6, $fn = 24); base(); }
  }
  if (chk == 6) intersection() { sweep6(); translate([0, 0, -0.05]) base(); }      // плату и MP1584 опускают сверху
  if (chk == 7) {                    // детали корпуса между собой: только зазоры
    intersection() { base(); translate([0, 0, .02]) union() { lid(); frame(); turret(); } }
    translate([0, 0, 80]) intersection() { translate([0, 0, .01]) lid(); translate([0, 0, 0]) union() { frame(); translate([0, 0, -.02]) turret(); btns_placed(-.02); } }
    translate([0, 0, 160]) intersection() { frame(); union() { turret(); btns_placed(); } }
    translate([0, 0, 240]) intersection() { translate([0, 0, .02]) turret(); btns_placed(); }
  }
  if (chk == 8) intersection() {     // закрывание: опустить со сдвигом вправо, потом влево
    union() { for (dz = [.6, 1.5, 3, 4.5, 6, 8, 10, 13, 17]) translate([sl, 0, dz]) moved(); for (dx = [0 : .3 : sl]) translate([dx, 0, .03]) moved(); }
    translate([0, 0, -.03]) fixed();
  }
  if (chk == 9) intersection() { translate([0, 0, .5]) hooks(); base(); }           // НЕ пусто: три зацепа держат плиту
  if (chk == 10) {                   // винты M3×25: стержень свободен, в плите — вставка
    intersection() { for (p = scr) translate([p[0], p[1], seat]) cylinder(h = 25, d = 3, $fn = 24); union() { base(); electronics(); mod_placed(); } }
    translate([0, 0, 80]) intersection() { for (p = scr) translate([p[0], p[1], seat - 0.02]) csk(25); base(); }
    translate([0, 0, 160]) intersection() { for (p = scr) translate([p[0], p[1], seat + 0.02]) cylinder(h = 25, d = 2.4, $fn = 24); lid(); }      // не упирается в дно отверстия
  }
  if (chk == 11) intersection() { btns_placed(-.45); union() { translate([0, 0, -.45]) lid(); turret(); frame(); translate([mx, my, mod_top - 1.6]) linear_extrude(1.6) rrect(mod, 2); } }   // ход кнопки 0,45
}
