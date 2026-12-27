// СТАРЫЙ ВАРИАНТ планки и кронштейнов (выпуск 2, 25.12.2026) — лежит рядом с новым ../rail.scad. Подходят только друг к другу.
// Чем хуже нового и что сделать, чтобы держал, — README.md в этой папке. Старое здесь — брусок с Т-пазами и кронштейны, они не менялись.
// ФЛАНЕЦ с 27.12.2026 — от новой планки (../rail.scad): прежний плоский 110 × 6 не доставал до пары 1/4" — передний торец дна
// клетки ступенчатый. Проба фланца — общая с новой планкой: ../stl/rail-test-flange.stl.
//
// FZ-1 · планка под клетку, кронштейны блоков мотора, кольца-шестерни на объективы.
// Оси: X — вправо (со стороны оператора, к рукоятке камеры), Y — вперёд по объективу, Z — вверх; 0 — ось объектива,
// y = 0 — передний торец дна клетки, байонет камеры — y ≈ 3.
//
// Клетка, фланец и чем он держится — в шапке ../rail.scad.
// Блоки мотора: кронштейн — пластина за крышкой блока (2 × M3×16 через пазы кронштейна и крышку в задние стойки
// блока; пазы радиальные — блок двигают к объективу, пока шестерня не войдёт в зацепление с малым люфтом).
// Лапа кронштейна — под блоком мотора, на боковине планки: 2 × M4×20 в гайки M4 в Т-пазу (гайки — с переднего торца).
// На каждом объективе — один arm-r и один arm-l (развёрнутый блок берёт кронштейн другой стороны, повёрнутый на 180°).
//
// НА КАЖДОМ ОБЪЕКТИВЕ ДВА КОЛЬЦА — ЗУМ И ФОКУС — и два блока мотора: зум справа (−45°), фокус слева (−135°).
// Кольца цельные, без разреза и винтов: надеваются спереди объектива и держатся на резиновой ленте внутри
// (самоклеящаяся резина / велокамера, толщина — liner() ниже). Зубья без стыка, выступов нет — кольцо можно крутить
// без ограничений (фокус Lumix и Olympus «по проводу», упоров у него нет; фокус Nikon проскальзывает в конце хода).
// Правило: корпус блока мотора может идти над ЧУЖИМ кольцом, только если сам он выше его зубьев (зазор ≥ 1,5 мм).
// Поэтому у колец разная стенка (rim). Раскладка — lenses[] ниже, проверки — part="check", lens_i 0…2, chk 1…5.
// Размеры объективов — по фото с линейкой и паспортам (Nikon: кольцо ЗУМА ВПЕРЕДИ, фокус — ближе к камере).
//   Nikon 16-85 — оба блока обычные (шестернёй вперёд, кронштейн сзади); кольцо зума толстое: блок зума идёт над
//     кольцом фокуса. Переключатели A/M и VR — выставить ДО установки блока фокуса.
//   Lumix 35-100 (короткий) — оба блока развёрнуты (шестернёй к камере, кронштейн спереди); кольцо зума толстое: блок
//     зума идёт над кольцом фокуса; блоки выходят за перед объектива, но в кадр не попадают (chk 5), бленду не ставить.
//     Зум Lumix за отметкой 35 мм уходит в «парковку» (~40°) — ход ограничивается в прошивке.
//   Olympus 14-45 — оба блока обычные, кронштейн зума — вплотную к фланцу планки; кольцо фокуса толстое: блок фокуса
//     идёт над кольцом зума.
include <../lib/gears.scad>
include <../lib/style.scad>
use <../rail.scad>        // отсюда: rail_part (из неё — фланец), rail_screws, rail_pips, cage_stub
use <../motor_unit.scad>
use <../uni_ring.scad>

part = "assembly";   // rail | arm_r | arm_l | ring | ring_set | assembly | check | plate
lens_i = 0;          // 0 Nikon 16-85, 1 Lumix 35-100, 2 Olympus 14-45 — сцена, проверки и part="ring"
drv = 0;             // для part="ring": 0 — кольцо зума, 1 — кольцо фокуса
ring_id = 0;         // для part="ring": свой Ø отверстия кольца, мм (0 — из lenses[])
chk = 1;             // для part="check": 1 планка, 2 кронштейны, 3 блоки мотора, 4 блок с блоком, 5 поле зрения
uni = false;         // true — вместо подогнанных колец универсальные UNI (uni_ring.scad): тонкое — лента на резине,
                     // толстое (где у подогнанного стенка 7+) — лента на проставке +4; блоки мотора — на их межосевом
uni_detail = false;  // для картинок: UNI подробно (лента, замок, проставка); в проверках — оболочка с запасом на замок

m = 0.8; zp = 18;    // модуль и шестерня мотора

// ---- скосы 45° (см. НАВАНТАЖЕННЯ.md): внутренние углы под нагрузкой — косынками, наружные рёбра — фасками ----
ch_o = 1.0;                           // наружные рёбра
ch_b = 0.6;                           // рёбра на столе принтера («слоновья нога»)

// ---- планка ----
fl_t = 6;                             // лицевая плоскость фланца (y), от неё начинается брусок — как в ../rail.scad
qtr_c = 43.15; qtr_z = -51.3; qtr_sl = 4.25;   // выемка кронштейна у винта 1/4" прежнего фланца (деталь не меняем)
g_top = 3; g_w = 14;                  // скос верх направляющей — фланец, только |x| ≤ 7: рядом головки M4, а у Olympus
                                      // кронштейн зума стоит вплотную к фланцу (поэтому и боковых скосов нет)
bar_w = 30; bar_h = 14; bar_l = 104;  // направляющая (y 6…110)
bar_top = -61;                        // верх направляющей: над лапой кронштейна — блок мотора (выше нельзя)
ts_w = 4.5; ts_lip = 2.5; ts_ch = 7.6; ts_d = 4.0;   // Т-паз M4: щель, губа, канал под гайку (7 под ключ × 3,2)
ts_z = bar_top - bar_h / 2;

// ---- кронштейн (правый; левый — зеркальный) ----
th_r = -45;                           // блок мотора справа-снизу (слева — −135)
D_min = 38; D_max = 53;             // межосевое мотор — кольцо: пазы кронштейна покрывают этот ход
R_clear = 37.5;                       // кронштейн не ближе к оси (Nikon Ø72 + 1,5 мм)
arm_t = 6; boss_dx = 20; boss_dy = 10;   // задние стойки блока: ±20 поперёк, 10 к объективу от оси банки
foot_w = 14; foot_l = 20;             // лапа на боковине планки: 14 (поперёк) × 14 (высота) × 20 — во всю ширину пластины
g_arm = 1.2;                          // скос лапа — пластина: над ним — угол блока мотора (с 1,8 блок задевал с межосевого
                                      // 51,7; с 1,2 — проходит до ~52,8, дальше — верх лапы; пазы — до 53)
unit_back = 11.5 + 29;                // от плоскости шестерни до наружной плоскости крышки блока мотора

// ---- кольца-шестерни ----
// Ø отверстия = наибольший Ø объектива ПЕРЕД кольцом + 0,5 (кольцо надевается спереди);
// стенка rim — от отверстия до впадин зубьев; лента внутри = (Ø отверстия − Ø резины) / 2 + 0,2 на обжатие.
function ring_z(id, rim) = round(2 * (id / 2 + rim + 1.25 * m) / m);
function ring_D(id, rim) = m * (ring_z(id, rim) + zp) / 2;
function liner(id, grip) = (id - grip) / 2 + 0.2;
// UNI: под лентой (или под проставкой) резина uni_rub; хвост на языке замка поднят над зубьями на uni_bump
uni_rub = 1.0; uni_t = 3; uni_sp = 4.0; uni_bump = 0.8;
function uni_rim(r) = r[3] >= 7 ? uni_t + uni_sp : uni_t;
function uni_rp(r) = r[1] / 2 + uni_rub + uni_rim(r) + 1.25 * m;      // делительный радиус зубьев ленты
function drv_D(r) = uni ? uni_rp(r) + m * zp / 2 : ring_D(r[2], r[3]); // межосевое блока мотора

// ======================= объективы: кольца и блоки мотора =======================
// Профиль корпуса — по фото с масштабом и паспортам (точность ±1 мм; Ø резины — замерить штангенциркулем):
// [y от переднего торца клетки, длина, Ø, 1 = переходник]; байонет камеры — y 3, длина переходников: F → MFT 27,25,
// 4/3 → MFT (MMF-2/3) 19,42. Объектив — в самом коротком положении (Nikon на 16 мм, Lumix на 35 мм, Olympus на 14 мм).
// Привод: [что, Ø резины под кольцом, Ø отверстия кольца, стенка, ширина шестерни, yr — середина шестерни,
//          развёрнут (шестернёй к камере), угол]. Поле зрения: [y переда, радиус переднего стекла, фокусное наименьшее].
lenses = [
  ["NIKON 16-85 (переходник F → MFT)",
    [[3, 27.25, 66, 1], [30.25, 25, 68], [55.25, 9, 72], [64.25, 3, 71], [67.25, 17, 70], [84.25, 4, 71], [88.25, 16, 72],
     [104.25, 2, 71], [106.25, 9, 71.5]],
    [["ЗУМ", 72, 72.5, 7, 6, 96.25, false, -45], ["ФОКУС", 72, 72.5, 3, 6, 59.75, false, -135]], "NIKON", [115.25, 29, 16]],
  ["LUMIX 35-100",
    [[3, 12, 52.5], [15, 4.6, 54.8], [19.6, 15.7, 55.5], [35.3, 3.7, 53], [39, 5, 55.5], [44, 3.3, 54], [47.3, 16.7, 43.5],
     [64, 6, 50]],
    [["ЗУМ", 55.5, 56, 7, 6, 27.45, true, -45], ["ФОКУС", 55.5, 56, 3, 6, 41.5, true, -135]], "LUMIX", [70, 21, 35]],
  ["OLYMPUS 14-45 (переходник 4/3 → MFT)",
    [[3, 19.42, 65, 1], [22.42, 11, 68], [33.42, 1, 70], [34.42, 21, 71.4], [55.42, 2, 70], [57.42, 17, 70.1],
     [74.42, 1, 70], [75.42, 12, 70.8], [87.42, 5, 66], [92.42, 9, 61]],
    [["ЗУМ", 71.2, 72, 3, 6, 52.6, false, -45], ["ФОКУС", 70.8, 71.5, 7.5, 6, 81.42, false, -135]], "OLYMPUS",
    [101.4, 26, 14]],
];
LS = lenses[lens_i];

// ======================= планка =======================
module tbar_part(len = bar_l) {        // брусок с Т-пазами — от лица фланца вперёд
  zb = bar_top - bar_h;               // низ планки — на столе принтера
  difference() {
    intersection() {
      union() {
        translate([-bar_w / 2, fl_t / 2, zb]) ccube([bar_w, len + fl_t / 2, bar_h], ch_o);
        translate([-g_w / 2, fl_t, bar_top]) rotate([90, 0, 90]) gusset(g_top, g_w);                // скос верх — фланец
      }
      translate([-50, fl_t, zb - 1]) cube([100, len + 1, 60]);
    }
    for (s = [-1, 1]) {
      translate([s * (bar_w / 2 - ts_lip / 2), fl_t + len / 2 + 1, ts_z]) cube([ts_lip + 0.02, len + 2, ts_w], center = true);
      translate([s * (bar_w / 2 - ts_lip - ts_d / 2), fl_t + len / 2 + 1, ts_z]) cube([ts_d + 0.02, len + 2, ts_ch], center = true);
    }
    translate([0, fl_t + len + 0.01, ts_z]) rotate([90, 0, 0]) linear_extrude(0.61) mirror([1, 0, 0])
      text("FZ-1", size = 4, font = font_b, halign = "center", valign = "center");
    for (k = [0 : 10 : len - 10]) translate([-bar_w / 2 + 3, fl_t + 10 + k, bar_top - 0.4]) cube([3, 0.6, 0.5]);  // шкала 10 мм
  }
}
module rail_t(len = bar_l) {           // старая планка: фланец новой + свой брусок
  intersection() { rail_part(len); translate([-100, -60, -120]) cube([200, 60 + fl_t + 0.02, 120]); }
  tbar_part(len);
}

// ======================= кронштейн (правый, канонический: пластина y 0..6, лапа y 0..20 — под блок мотора) =======================
module arm2d(th = th_r) {
  u = [cos(th), sin(th)]; v = [-sin(th), cos(th)];
  difference() {
    hull() {
      for (k = [-1, 1], D = [D_min, D_max]) translate((D - 2) * u + k * boss_dx * v) circle(r = 6.5, $fn = 40);
      translate([bar_w / 2 + 0.05, bar_top - bar_h]) square([foot_w, bar_h]);
    }
    circle(r = R_clear, $fn = 160);
    translate([-bar_w / 2 - 0.4, bar_top - bar_h - 20]) square([bar_w + 0.45, bar_h + 20 + 0.4]);
    hull() for (dx = [-qtr_sl, qtr_sl]) translate([qtr_c + dx, qtr_z]) circle(r = 7, $fn = 40);   // выемка: винт 1/4" фланца
    for (k = [-1, 1]) hull() for (D = [D_min, D_max]) translate((D - 2) * u + k * boss_dx * v) circle(d = 3.4, $fn = 24);
  }
}
// Печать — пластиной на стол (y = 0 внизу), лапа вверх: изгиб пластины от блока мотора идёт вдоль слоёв.
// Поперёк слоёв нагружен только корень лапы (слой y = 6) — поэтому лапа во всю ширину пластины (14 × 14 мм, было 6 × 14)
// и скос 1,2 мм от лапы к пластине (больше не даёт угол блока мотора над ним); внутренние углы контура скруглены R1,5, рёбра — с фасками.
module arm_part() {
  x0 = bar_w / 2 + 0.05;               // 0,05 — только для проверки пересечений; в жизни лапа прижата к планке
  difference() {
    union() {
      translate([0, arm_t, 0]) rotate([90, 0, 0]) ext_ch(arm_t, ch_o, ch_b) fillet2d(1.5) arm2d();
      translate([x0, 0, bar_top - bar_h]) ccube([foot_w, foot_l, bar_h], 0.8);                     // лапа (от y = 0)
      translate([x0 + 0.8, arm_t, bar_top]) rotate([90, 0, 90]) gusset(g_arm, foot_w - 1.6);        // скос лапа — пластина
      translate([x0 - ts_lip + 0.3, 0, ts_z - 2.1]) cube([ts_lip - 0.3, foot_l, 4.2]);             // шпонка в щель Т-паза
    }
    for (y = [arm_t + 4, foot_l - 4]) {
      translate([x0 - ts_lip - 1, y, ts_z]) rotate([0, 90, 0]) cylinder(h = foot_w + ts_lip + 2, d = 4.5, $fn = 24);   // 2 × M4×20 в гайки Т-паза
      // шпонка у отверстий прервана и над ними снова выходит под 45° (27.12.2026): отверстие шире шпонки, и её края начинались в воздухе
      translate([0, 0, ts_z - 2.5]) linear_extrude(5) polygon([[x0 - 0.001, y - 1.6], [x0 - ts_lip - 1, y - 1.6], [x0 - ts_lip - 1, y + 0.6 + ts_lip + 1], [x0 - 0.001, y + 0.6]]);
    }
  }
}
module arm_l_part() mirror([1, 0, 0]) arm_part();

// ======================= кольцо-шестерня (ось — Z, от z = 0 до w; надпись — на торце z = w) =======================
function _cum(v, i) = i <= 0 ? 0 : _cum(v, i - 1) + v[i - 1];
module arc_text(s, r, size) {          // по дуге снизу (−Y), читается со стороны торца
  adv = [for (i = [0 : len(s) - 1]) (s[i] == " " || s[i] == "." || s[i] == "·") ? 0.4 * size : 0.74 * size];
  tot = _cum(adv, len(s));
  for (i = [0 : len(s) - 1]) let(c = _cum(adv, i) + adv[i] / 2 - tot / 2)
    rotate(c / r * 180 / PI) translate([0, -r]) text(s[i], size = size, font = font_b, halign = "center", valign = "center");
}
tch = 0.4;                             // фаска на вершинах зубьев с обоих торцов: «слоновья нога» не мешает зацеплению
module ring_gear(id, w, rim, label = "") {
  z = ring_z(id, rim); rr = m * z / 2 - 1.25 * m;
  difference() {
    gear(m, z, w, ch = tch);
    translate([0, 0, -1]) cylinder(h = w + 2, d = id, $fn = 240);
    for (s = [0, 1]) translate([0, 0, s * w]) mirror([0, 0, s]) translate([0, 0, -0.01])
      cylinder(h = 0.61, d1 = id + 1.2, d2 = id, $fn = 240);                       // фаски отверстия
    if (label != "") translate([0, 0, w - 0.6]) linear_extrude(1) arc_text(label, (id / 2 + rr) / 2, min(2.2, rim - 0.9));
  }
}
function ring_label(L, r, id) = str(L[3], " · ", r[0], " · Ø", id, " · Z", ring_z(id, r[3]));

// ======================= сцена =======================
module lens() for (s = LS[1]) color(len(s) > 3 ? "#b9bcc0" : "#7a7f87")   // объектив условно (на картинках светлее)
  translate([0, s[0], 0]) rotate([-90, 0, 0]) cylinder(h = s[1], d = s[2], $fn = 96);
// блок мотора: th — угол, D — межосевое, yr — плоскость шестерни, rev — шестерней к камере
module unit_at(th, D, yr, rev, label) {
  if (!rev) translate([(D + 8) * cos(th), yr - 11.5, (D + 8) * sin(th)]) rotate([0, 90 - th, 0]) rotate([-90, 0, 0]) unit(label);
  else translate([(D + 8) * cos(th), yr + 11.5, (D + 8) * sin(th)]) rotate([0, -th - 90, 0]) rotate([90, 0, 0]) unit(label);
}
// кронштейн к блоку: справа (th −45) или слева (−135), обычный (сзади блока) или развёрнутый (спереди)
module arm_at(right, yr, rev) {
  if (!rev) translate([0, yr - unit_back - arm_t - 0.05, 0]) { if (right) arm_part(); else arm_l_part(); }
  else translate([0, yr + unit_back + arm_t + 0.05, 0]) rotate(180) { if (right) arm_l_part(); else arm_part(); }
}
module ring_at(r, lbl = "") color("#3a3d42") translate([0, r[5] - r[4] / 2, 0]) rotate([-90, 0, 0]) {
  if (!uni) ring_gear(r[2], r[4], r[3], lbl);
  else if (!uni_detail) difference() {        // оболочка UNI: от резины до вершин зубьев + подъём хвоста на замке
    cylinder(h = r[4], r = uni_rp(r) + m + uni_bump, $fn = 160);
    translate([0, 0, -1]) cylinder(h = r[4] + 2, d = r[1], $fn = 160);
  }
  else let(Dr = r[1] + 2 * uni_rub, th = uni_rim(r) > uni_t, Db = th ? Dr + 2 * uni_sp : Dr,
           az = 360 * uni_zone() / (PI * Db), a0 = 180 - r[7] - az / 2) {   // замок — напротив блока мотора
    linear_extrude(r[4]) band_use2d(Db, a0);
    if (th) color("#5d6168") linear_extrude(r[4]) spacer_use2d(Dr, a0 + az / 2);   // стык проставки — под замком
    color("#1c1d1f") difference() { cylinder(h = r[4], d = Dr, $fn = 160); translate([0, 0, -1]) cylinder(h = r[4] + 2, d = r[1], $fn = 160); }
  }
}
module hardware_at(th, D, yr, rev) {  // винты M3×16 кронштейна (для картинки)
  u = [cos(th), sin(th)]; v = [-sin(th), cos(th)];
  y0 = rev ? yr + unit_back + arm_t + 3 : yr - unit_back - arm_t - 3;
  for (k = [-1, 1]) let(p = (D - 2) * u + k * boss_dx * v)
    color("#2b2d31") translate([p.x, y0, p.y]) rotate([90, 0, 0]) cylinder(h = 3, d = 5.5, center = true, $fn = 24);
}
module unit_of(r) unit_at(r[7], drv_D(r), r[5], r[6], r[0]);
module arm_of(r) arm_at(r[7] > -90, r[5], r[6]);

module fz_units() for (r = LS[2]) unit_of(r);
module fz_arms() for (r = LS[2]) arm_of(r);
module fz_rings(lbl = false) for (r = LS[2]) ring_at(r, lbl ? ring_label(LS, r, r[2]) : "");

module fz_kit() {                     // всё FZ-1 у объектива: планка, кронштейны, кольца, блоки мотора, винты кронштейнов
  color("#33363b") rail_t();
  rail_screws();
  color("#3d4046") fz_arms();
  fz_rings(true);
  fz_units();
  for (r = LS[2]) hardware_at(r[7], drv_D(r), r[5], r[6]);
}
module scene() { cage_stub(); lens(); fz_kit(); }

RL = LS[2][drv];
if (part == "rail") translate([0, 0, -(bar_top - bar_h)]) rail_t();                 // печать: низом на стол
if (part == "arm_r") rotate([90, 0, 0]) arm_part();                                     // пластиной на стол, лапа вверх
if (part == "arm_l") rotate([90, 0, 0]) arm_l_part();
if (part == "ring") let(id = ring_id > 0 ? ring_id : RL[2]) ring_gear(id, RL[4], RL[3], ring_label(LS, RL, id));
if (part == "assembly") scene();
if (part == "ring_set") for (i = [0 : 2], j = [0, 1]) let(L = lenses[i], r = L[2][j])   // для картинки: столбец — объектив
  translate([i * 100, -j * 100, 0]) color("#3a3d42") ring_gear(r[2], r[4], r[3], ring_label(L, r, r[2]));
if (part == "plate") {
  color("#33363b") translate([0, 0, -(bar_top - bar_h)]) rail_t();
  color("#3d4046") for (s = [0, 1]) translate([s == 0 ? 30 : 150, 30, 0]) rotate([90, 0, 0])
    { if (s == 0) arm_part(); else arm_l_part(); }
}
if (part == "echo") for (r = LS[2]) echo(lens = LS[3], drive = r[0], id = r[2], rim = r[3], z = ring_z(r[2], r[3]),
  D = ring_D(r[2], r[3]), tip_r = m * ring_z(r[2], r[3]) / 2 + m, unit_inner_r = ring_D(r[2], r[3]) - 8.7,
  liner = liner(r[2], r[1]), ratio = ring_z(r[2], r[3]) / zp);
if (part == "echo" && uni) for (r = LS[2]) echo(lens = LS[3], drive = r[0], uni_rim = uni_rim(r), band_on_d = r[1] + 2 * uni_rub +
  (uni_rim(r) > uni_t ? 2 * uni_sp : 0), D = drv_D(r), in_slots = drv_D(r) >= D_min && drv_D(r) <= D_max, tip_r = uni_rp(r) + m,
  unit_inner_r = drv_D(r) - 8.7);

// проверки: всё должно быть пусто («Current top level object is empty»)
module mesh_zone() for (r = LS[2])   // зубья пары в зацеплении — по ширине шестерни (само зацепление — test_mesh)
  translate([drv_D(r) * cos(r[7]), r[5], drv_D(r) * sin(r[7])]) rotate([-90, 0, 0])
    cylinder(h = r[4] + 0.02, r = 9.5, center = true, $fn = 48);
module fov() let(f = LS[4]) hull() {           // поле зрения: от переднего стекла — пирамида кадра 18,96 × 10 (4K DCI)
  translate([0, f[0], 0]) rotate([-90, 0, 0]) cylinder(h = 0.01, r = f[1], $fn = 96);
  translate([0, f[0] + 200, 0]) cube([2 * (f[1] + 200 * 9.48 / f[2]), 0.01, 2 * (f[1] + 200 * 5 / f[2])], center = true);
}
if (part == "check" && chk == 1) intersection() { rail_t(); union() { fz_arms(); fz_units(); fz_rings(); lens(); } }
if (part == "check" && chk == 2) {
  intersection() { fz_arms(); union() { fz_units(); fz_rings(); lens(); } }
  intersection() { rail_screws(); union() { fz_arms(); fz_units(); } }
  intersection() { translate([0, 0.02, 0]) rail_t(); difference() { cage_stub(); rail_pips(); } }   // блоки прижаты к клетке (y −22,7)
  intersection() { rail_t(); rail_screws(); }
}
if (part == "check" && chk == 3) {
  intersection() { fz_units(); lens(); }
  difference() { intersection() { fz_units(); fz_rings(); } mesh_zone(); }
  intersection() { cage_stub(); union() { fz_units(); fz_arms(); fz_rings(); } }
}
if (part == "check" && chk == 4) {
  intersection() { unit_of(LS[2][0]); unit_of(LS[2][1]); }
  intersection() { arm_of(LS[2][0]); arm_of(LS[2][1]); }
}
if (part == "check" && chk == 5) intersection() { fov(); union() { fz_units(); fz_arms(); rail_t(); } }
