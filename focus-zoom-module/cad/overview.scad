// FZ-1 · общий вид — ЭСКИЗ. Камера, клетка, ручка, голова и стойка — условные формы; объектив Nikon 16-85 — по
// размерам с фото (как в rail.scad); детали FZ-1 — настоящие модели: планка, кронштейны, кольца-шестерни и блоки
// мотора (rail.scad), блок управления (control_box.scad) на ножке стойки в хомуте (leg_clamp.scad) или — вариант —
// на ручке клетки в башмаке (handle_mount.scad). Верх клетки (ручка, держатель SSD) FZ-1 не занимает.
// Размеры головы и стойки здесь условные; точные модели техники — render/real/*.cpp, снимки с ними — render/scenes.py.
// Оси: X — вправо (со стороны оператора), Y — вперёд по объективу, Z — вверх; мм.
// Ось объектива: x = lx, z = 0; y = 0 — передний торец клетки (как y = 0 в rail.scad).
use <control_box.scad>
use <rail.scad>
use <leg_clamp.scad>
use <handle_mount.scad>

show = "scene";     // scene | handle (блок на ручке) | echo (метки для подписей — docs/make_overview.py)
$fn = 48;

lx = -21;                         // ось объектива: на 21 мм левее середины корпуса (чертёж BMPCC 4K)
cam = [178, 47, 96];              // корпус камеры (условно): ширина, глубина, высота
cage_t = 8;
// Nikon 16-85 на переходнике F → MFT (y 3…30,25): [y, длина, Ø] — как lenses[0] в rail.scad
nikon = [[30.25, 25, 68], [55.25, 9, 72], [64.25, 3, 71], [67.25, 17, 70], [84.25, 4, 71], [88.25, 16, 72],
         [104.25, 2, 71], [106.25, 9, 71.5]];
// блоки мотора — как в rail.scad, lenses[0]: оба обычные (шестернёй вперёд), зум справа (−45°), фокус слева (−135°)
th_z = -45; yr_z = 96.25; D_z = ring_D(72.5, 7);
th_f = -135; yr_f = 59.75; D_f = ring_D(72.5, 3);

function rotx(p, a) = [p.x, p.y * cos(a) - p.z * sin(a), p.y * sin(a) + p.z * cos(a)];
function roty(p, a) = [p.x * cos(a) + p.z * sin(a), p.y, -p.x * sin(a) + p.z * cos(a)];
// точка блока мотора (его координаты: ось банки — Z, шестерня — +Z) → мир; так же, как unit_at() в rail.scad
function u2w(p, th, D, yr, rev) = rev
  ? [lx + (D + 8) * cos(th), yr + 11.5, (D + 8) * sin(th)] + roty(rotx(p, 90), -th - 90)
  : [lx + (D + 8) * cos(th), yr - 11.5, (D + 8) * sin(th)] + roty(rotx(p, -90), 90 - th);

module rbox(p0, p1, r) hull() for (x = [p0.x + r, p1.x - r], y = [p0.y + r, p1.y - r], z = [p0.z + r, p1.z - r])
  translate([x, y, z]) sphere(r = r, $fn = 16);

module camera() {
  color("#2b2c2f") {
    rbox([-cam[0] / 2, -cam[1], -cam[2] / 2], [cam[0] / 2, 0, cam[2] / 2], 6);
    rbox([cam[0] / 2 - 40, -cam[1], -cam[2] / 2], [cam[0] / 2, 13, cam[2] / 2 - 8], 9);   // рукоятка (до y 13)
  }
  color("#0e0f11") translate([-cam[0] / 2 + 10, -cam[1] - 0.6, -cam[2] / 2 + 10]) cube([128, 1, 74]);   // экран 5"
  color("#8a8d91") translate([lx, -3, 0]) rotate([-90, 0, 0]) difference() {
    cylinder(h = 6, d = 62); translate([0, 0, -1]) cylinder(h = 8, d = 44);
  }
}
module lens_nikon() {
  color("#b9bcc0") translate([lx, 3, 0]) rotate([-90, 0, 0]) cylinder(h = 27.25, d = 66);       // переходник
  for (s = nikon) color(s[2] >= 72 ? "#101113" : "#1d1e21") translate([lx, s[0], 0]) rotate([-90, 0, 0]) cylinder(h = s[1], d = s[2]);
  color("#22344a") translate([lx, 115.0, 0]) rotate([-90, 0, 0]) cylinder(h = 0.3, d = 58);       // стекло
}
module cage() color("#62666d") {   // передний торец — y = 0; снизу — «ласточкин хвост» площадки (z −57,4…−61,7)
  difference() {
    translate([-cam[0] / 2 - cage_t, -cam[1] + 2, -cam[2] / 2 - cage_t]) cube([cam[0] + 2 * cage_t, cam[1] - 2, cam[2] + 2 * cage_t]);
    translate([-cam[0] / 2 - 0.01, -cam[1] - 1, -cam[2] / 2 - 0.01]) cube([cam[0] + 0.02, cam[1] + 2, cam[2] + 0.02]);
    translate([-cam[0] / 2 - cage_t - 1, -cam[1] + 9, -cam[2] / 2 + 8]) cube([cam[0] + 2 * cage_t + 2, cam[1] - 20, cam[2] - 16]);
    for (x = [-70 : 20 : 70]) translate([x, -20, -cam[2] / 2 - cage_t - 1]) cylinder(h = cam[2] + 2 * cage_t + 2, d = 6.5, $fn = 16);
  }
  translate([lx - 56.7, -cam[1] + 2, -61.7]) cube([95.3, cam[1] - 2, 5.8]);
}
// ручка Tilta TA-QRTH (условно): 143 × 19, верх — на 71 мм над клеткой, приёмники холодного башмака на концах
hx = lx + 21; hy0 = -95; hl = 143; ztop = cam[2] / 2 + cage_t + 71;
module handle() color("#3a3c40") {
  translate([hx - 9.5, hy0, ztop - 16]) cube([19, hl, 16]);
  for (y = [hy0 + 8, hy0 + hl - 30]) translate([hx - 9.5, y, cam[2] / 2 + cage_t]) cube([19, 22, 71 - 15]);
  translate([hx - 22, hy0 + 20, cam[2] / 2 + cage_t]) cube([44, hl - 40, 8]);                     // зажим на клетке
}

// ---- голова Zifon YT-1500 Pro и стойка (штатив) — условно ----
head_y = -40;                                   // ось поворота головы
z0 = -61.7;                                     // верх площадки головы = низ «ласточкиного хвоста»
sp_z = z0 - 16 - 22 - 42;                       // низ основания головы = верх «паука» стойки
module head() color("#3b3c3f") {
  translate([lx - 45, head_y - 26, z0 - 16]) cube([90, 52, 16]);
  translate([lx, head_y, z0 - 16 - 22]) cylinder(h = 22, d = 52);
  translate([lx, head_y, sp_z]) cylinder(h = 42, d = 92, $fn = 96);
}
leg_az = [90, 210, 330]; leg_sp = 22;           // азимуты ножек, наклон ножек от вертикали
leg_r0 = 42; leg_d = 28; leg_len = 270;
leg_top = sp_z - 16;
box_leg = 330; box_s = 150;                     // блок FZ-1 — на ножке сзади справа, 150 мм ниже верха ножки
function ltop(az) = [lx + leg_r0 * cos(az), head_y + leg_r0 * sin(az), leg_top];
function ldir(az) = [sin(leg_sp) * cos(az), sin(leg_sp) * sin(az), -cos(leg_sp)];   // вниз по ножке
function lout(az) = [cos(leg_sp) * cos(az), cos(leg_sp) * sin(az), sin(leg_sp)];     // от ножки наружу (и вверх)
function ltan(az) = [-sin(az), cos(az), 0];                                          // поперёк ножки, горизонтально
module stand() color("#2a2b2e") {
  translate([lx, head_y, sp_z - 26]) cylinder(h = 26, d = 104, $fn = 96);          // «паук»
  for (az = leg_az) translate(ltop(az)) rotate([0, 0, az]) rotate([0, -leg_sp, 0]) {
    translate([-9, -16, -6]) cube([22, 32, 22]);                                    // шарнир ножки
    translate([0, 0, -leg_len]) cylinder(h = leg_len, d = leg_d, $fn = 48);
  }
}
// система ножки с блоком: X — поперёк ножки, Y — вверх по ножке, Z — наружу; 0 — на оси ножки у хомута
LP = ltop(box_leg) + box_s * ldir(box_leg); LX = ltan(box_leg); LY = -ldir(box_leg); LZ = lout(box_leg);
zb = z_back(leg_d) + 1;                          // дно блока над осью ножки (резиновая шайба 1 мм)
function lf(p) = LP + p.x * LX + p.y * LY + p.z * LZ;
function bf(p) = lf([p.x, p.y, p.z + zb]);       // точка блока (его координаты) → мир
module in_leg() multmatrix([[LX.x, LY.x, LZ.x, LP.x], [LX.y, LY.y, LZ.y, LP.y], [LX.z, LY.z, LZ.z, LP.z], [0, 0, 0, 1]]) children();

// вилки кабелей на разъёмах блока v3: GX12 — правый торец (x 46), питание — левый (x −46)
gx_y = [9, -9]; dc_y = 6.5;                      // ФОКУС, ЗУМ; 9–12 V — как в control_box.scad
module gx12_plug(y) color("#a9adb2") translate([48.1, y, 17]) rotate([0, 90, 0]) {
  cylinder(h = 10, d = 15.5, $fn = 24); translate([0, 0, 10]) cylinder(h = 20, d = 11); translate([0, 0, 30]) cylinder(h = 10, d = 6.5);
}
module dc_plug() color("#2a2b2e") translate([-47.7, dc_y, 17.6]) rotate([0, -90, 0]) {
  cylinder(h = 22, d = 9); translate([0, 0, 22]) cylinder(h = 8, d = 5);
}
module plugs() { gx12_plug(gx_y[0]); gx12_plug(gx_y[1]); dc_plug(); }
module cable(pts, d = 4.5) color("#141414") for (i = [0 : len(pts) - 2])
  hull() { translate(pts[i]) sphere(d = d, $fn = 12); translate(pts[i + 1]) sphere(d = d, $fn = 12); }

// кабели: из бока блока мотора (паз у крышки) — к низу планки, назад, вниз мимо головы (петля на поворот),
// по ножке — к разъёмам блока. Питание — вниз по ножке.
ez = u2w([0, -48, -21.8], th_z, D_z, yr_z, false);
ef = u2w([0, -48, -21.8], th_f, D_f, yr_f, false);
down = [[lx + 40, -4, -97], [lx + 54, -18, -106], [lx + 62, -34, -116], [lx + 64, -50, -128],   // мимо головы, петля
        [lx + 60, -62, -142], ltop(box_leg) + 18 * lout(box_leg) + [0, 0, -6]];
leg_run = [lf([20, 120, 4]), lf([22, 72, 8])];
function uturn(y, k) = [bf([96 + k, y + 26 + k, 17.5]), bf([104 + k, y + 12, 17]), bf([98, y + 2, 17]), bf([88, y, 17])];
c_zoom = concat([ez, ez + [10, -8, -14], [lx + 34, 40, -84], [lx + 28, 10, -86]], down, leg_run, uturn(gx_y[1], 0));
c_foc = concat([ef, ef + [-10, -8, -14], [lx - 26, 14, -88], [lx + 22, 13, -89]], [for (p = down) p + [3, 4, -1]],
               [for (p = leg_run) p + LX * 3 + LZ * 3], uturn(gx_y[0], 6));
c_pwr = [bf([-78, dc_y, 17.6]), bf([-90, 2, 15]), bf([-92, -14, 10]), lf([-34, -56, 8]), lf([-22, -100, 4]),
         lf([-20, -150, 4])];

module scene() {
  camera(); cage(); lens_nikon(); head(); stand();
  translate([lx, 0, 0]) fz_kit();
  in_leg() {
    clamp_on_leg(leg_d, 0);
    translate([0, 0, zb]) { box(); plugs(); }
  }
  cable(c_zoom); cable(c_foc); cable(c_pwr, 3.5);
}
// вариант: блок на заднем башмаке ручки (длинной стороной поперёк ручки, экран — к оператору)
hb = [hx, hy0 + 14, ztop];
module scene_handle() {
  camera(); cage(); lens_nikon(); head(); handle();
  translate([lx, 0, 0]) fz_kit();
  translate(hb) {
    translate([0, 0, 3.9]) color("#33363b") mount();
    translate([0, 0, 3.9 + 4]) { box(); plugs(); }
  }
}

// метки для подписей (номера — как в docs/make_overview.py): 0–13 вид спереди, 14–29 вид оператора
marks = [
  lf([24, 100, 6]),                                // 0 кабели — вниз по ножке к блоку
  [lx + 74, -48, -132],                            // 1 петля кабелей у головы
  [lx + 28, 10, -86],                              // 2 кабели под планкой
  u2w([0, -15, 7.2], th_f, D_f, yr_f, false),      // 3 мотор фокуса (лицо корпуса у шестерни)
  u2w([24, 0, -12], th_z, D_z, yr_z, false),       // 4 мотор зума (бок корпуса)
  [lx + 40, yr_f, 16],                             // 5 кольцо фокуса, правый бок
  [lx + 43, yr_z, 16],                             // 6 кольцо зума, правый бок
  [lx - 6, 110.1, -68],                            // 7 планка, передний торец («FZ-1»)
  [lx + 34, yr_z - 43.5, -40],                     // 8 кронштейн зума (пластина за блоком)
  [cam[0] / 2 + cage_t, -5, 25],                   // 9 клетка, правый бок
  [lx + 32.5, head_y + 26, -104],                  // 10 голова
  [69, 13, 0],                                     // 11 камера (рукоятка)
  [lx + 27, 16, 18],                               // 12 переходник F → MFT
  ltop(90) + 34 * ldir(90) + [6, 0, 0],            // 13 стойка (передняя ножка)
  bf([-14, 1.5, 34.5]),                            // 14 экран блока
  bf([18.3, 0, 50]),                               // 15 ручка
  bf([18.2, 12.2, 35.5]),                          // 16 кнопка НАЗАД
  bf([18.2, -11.9, 35.5]),                         // 17 кнопка ОК
  bf([62, gx_y[0], 17]),                           // 18 вилка ФОКУС
  bf([-60, dc_y, 17.6]),                           // 19 гнездо питания
  lf([-22, -90, 4]),                               // 20 кабель питания
  lf([22, 96, 7]),                                 // 21 кабели к моторам по ножке
  [-15, -cam[1] - 0.6, -1],                        // 22 экран камеры
  [cam[0] / 2 + cage_t, -41.5, 0],                 // 23 клетка
  bf([-40, -22, 33]),                              // 24 блок FZ-1 (угол лицевой стороны)
  lf([-25, 0, z_back(leg_d) - 8]),                 // 25 хомут — основа
  lf([0, -60, 0]),                                 // 26 ножка стойки
  [lx + 74, -48, -132],                            // 27 петля кабелей
  [lx + 46, head_y, -114],                         // 28 голова
  lf([-25, 0, -z_back(leg_d) + 5]),                // 29 хомут — прижим
];

if (show == "scene") scene();
if (show == "handle") scene_handle();
if (show == "echo") echo(marks = marks);
