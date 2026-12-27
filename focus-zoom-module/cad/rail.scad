// FZ-1 · планка под клетку, кронштейны блоков мотора, кольца-шестерни на объективы.
// Оси: X — вправо (со стороны оператора, к рукоятке камеры), Y — вперёд по объективу, Z — вверх; 0 — ось объектива,
// y = 0 — передний торец дна клетки, байонет камеры — y ≈ 3.
//
// Клетка Tilta TA-T01-B — замер по 13 фото (27.12.2026, точность ±0,5 мм; СВЕРИТЬ пробником test_flange). Передний торец дна —
// СТУПЕНЬЮ: середина (|x| до ~18) — на y = 0, в ней 2 × M4 через 27,3 мм; бока отступают назад на 22,7 мм, в них пара 1/4"-20
// (+41,5 / −44,4) со штифтовыми отверстиями рядом. Торец всего 7,5 мм высотой. «Ласточкин хвост» под дном начинается с y −27,5.
// Сверху места нет (ручка, держатель SSD), справа — мост, слева — разъёмы камеры: планка уходит ВПЕРЁД ПОД объектив.
// До 27.12.2026 фланец был плоским, на одной плоскости y = 0: к паре 1/4" не доставали винты, держали только M4 — переделано.
// ОПОРА — два боковых блока: доходят до торца с парой 1/4", винт 1/4"-20 × 1/2" с шайбой M6 утоплен в открытый вверх карман и
// прижимает стенку 5 мм прямо к металлу (пазы ±3,2 мм). СЕРЕДИНА на 0,6 мм не доходит до клетки: ошибка замера не гнёт фланец;
// 2 × M4×10 потай DIN 7991 держат её от поворота вниз — ЗАКРУТИТЬ ДО ЛЁГКОГО УПОРА, щель не стягивать (её заполняют
// 8 мелких выступов 0,8 мм). Плечо между плоскостями 22,7 мм принимает опрокидывание. Головки M4 — ниже лица: перед фланцем может
// стоять кронштейн. Низ блоков и углы — скосы 45° от стола: печать без поддержек.
// Блоки мотора: кронштейн — пластина за крышкой блока (2 × M3×16 ПОТАЙ DIN 7991 через пазы кронштейна и крышку в задние
// стойки блока; пазы радиальные — блок двигают к объективу, пока шестерня не войдёт в зацепление с малым люфтом). Головки
// утоплены: у Olympus кронштейн зума стоит вплотную к фланцу, выступающая головка DIN 912 туда не помещалась.
// Лапа кронштейна — под блоком мотора, на боковине планки: 2 × M4×20 с шайбами в гайки M4 (26.12.2026, см. ниже «гнёзда»).
// На каждом объективе — один arm-r и один arm-l (развёрнутый блок берёт кронштейн другой стороны, повёрнутый на 180°).
//
// НА КАЖДОМ ОБЪЕКТИВЕ ДВА КОЛЬЦА — ЗУМ И ФОКУС — и два блока мотора: зум справа (−45°), фокус слева (−135°).
// Кольца цельные, без разреза и винтов: надеваются спереди объектива и держатся на резиновой ленте внутри
// (самоклеящаяся резина / велокамера, толщина — liner() ниже). Зубья без стыка, выступов нет — кольцо можно крутить
// без ограничений (фокус Lumix и Olympus «по проводу», упоров у него нет; фокус Nikon проскальзывает в конце хода).
// Правило: корпус блока мотора может идти над ЧУЖИМ кольцом, только если сам он выше его зубьев (зазор ≥ 1,5 мм).
// Поэтому у колец разная стенка (rim). Раскладка — lenses[] ниже, проверки — part="check", lens_i 0…2, chk 1…7.
// Размеры объективов — по фото с линейкой и паспортам (Nikon: кольцо ЗУМА ВПЕРЕДИ, фокус — ближе к камере).
//   Nikon 16-85 — оба блока обычные (шестернёй вперёд, кронштейн сзади); кольцо зума толстое: блок зума идёт над
//     кольцом фокуса. Переключатели A/M и VR — выставить ДО установки блока фокуса.
//   Lumix 35-100 (короткий) — оба блока развёрнуты (шестернёй к камере, кронштейн спереди); кольцо зума толстое: блок
//     зума идёт над кольцом фокуса; блоки выходят за перед объектива, но в кадр не попадают (chk 5), бленду не ставить.
//     Зум Lumix за отметкой 35 мм уходит в «парковку» (~40°) — ход ограничивается в прошивке.
//   Olympus 14-45 — оба блока обычные, кронштейн зума — вплотную к фланцу планки; кольцо фокуса толстое: блок фокуса
//     идёт над кольцом зума.
include <lib/gears.scad>
include <lib/style.scad>
use <motor_unit.scad>
use <uni_ring.scad>

part = "assembly";   // rail | test_flange | arm_r | arm_l | ring | ring_set | assembly | check | plate
lens_i = 0;          // 0 Nikon 16-85, 1 Lumix 35-100, 2 Olympus 14-45 — сцена, проверки и part="ring"
drv = 0;             // для part="ring": 0 — кольцо зума, 1 — кольцо фокуса
ring_id = 0;         // для part="ring": свой Ø отверстия кольца, мм (0 — из lenses[])
chk = 1;             // для part="check": 1 планка, 2 кронштейны, 3 блоки мотора, 4 блок с блоком, 5 поле зрения, 6 крепёж, 7 путь ключа
uni = false;         // true — вместо подогнанных колец универсальные UNI (uni_ring.scad): тонкое — лента на резине,
                     // толстое (где у подогнанного стенка 7+) — лента на проставке +4; блоки мотора — на их межосевом
uni_detail = false;  // для картинок: UNI подробно (лента, замок, проставка); в проверках — оболочка с запасом на замок

// ---- клетка Tilta TA-T01 и камера (z — от оси объектива; по фото и чертежам — сверить) ----
cam_bot = -47.8;                 // низ камеры = верх дна клетки
pl_bot = -55.3;                  // низ дна клетки у переднего торца
m4_x = 13.65; m4_z = -51.7;      // 2 × M4 в середине торца (y = 0)
qtr_x = [41.5, -44.4]; qtr_y = -22.7; qtr_z = -51.8;   // пара 1/4"-20 — на отступивших гранях
cage_xy = [[-59.5, -68.4], [57.9, -68.4], [57.9, -28.8], [51.8, -22.7], [26.8, -22.7], [20.1, -2.8], [17.3, 0], [-19.3, 0],
  [-22.1, -2.8], [-27.7, -22.7], [-59.5, -22.7]];     // контур дна сверху (cad/render/real/cage.cpp)
dov_z = [-61.7, -54.9]; dov_x = [-56.5, 38.5]; dov_y = [-70.3, -27.5];   // «ласточкин хвост» под дном клетки
m = 0.8; zp = 18;    // модуль и шестерня мотора

// ---- скосы 45° (см. НАВАНТАЖЕННЯ.md): внутренние углы под нагрузкой — косынками, наружные рёбра — фасками ----
ch_o = 1.0;                           // наружные рёбра
ch_b = 0.6;                           // рёбра на столе принтера («слоновья нога»)

// ---- планка ----
fl_w = 113; fl_t = 6; fl_top = -45;  // фланец: ширина, лицевая плоскость y = fl_t, верх
fl_wb = -66;                          // низ боковых граней (ниже — скосы 45° к столу)
fl_gap = 0.6; pip_h = 0.8;            // середина не доходит до клетки; выступы у M4 (сминаются)
m4_sl = 1.2; csk_h = 2.3; csk_r = 0.7;   // пазы M4: ход ±; глубина потайной фаски; утопление под лицо (головка — на 1,2 ниже)
qtr_c = 42.95; qtr_sl = 3.2;          // пазы 1/4": середина и ход ± (41,5 и 44,4 с запасом 1,7)
bl_x = 29.6; bl_w = 5;                // блоки: внутренняя грань; стенка под винтом 1/4" (12,7 − 1,6 − 5 = 6,1 мм в металле)
pk_w = 20.4; pk_z = -59.4; pk_c = 1;  // карман винта: ширина, дно, скосы углов
bm_y = -4; bm_z = -56.2;              // перемычка под дном клетки (на кручение): тыл и верх
g_top = 3; g_w = 14;                  // скос верх направляющей — фланец, только |x| ≤ 7: рядом головки M4, а у Olympus
                                      // кронштейн зума стоит вплотную к фланцу (поэтому и боковых скосов нет)
bar_w = 30; bar_h = 14; bar_l = 104;  // направляющая (y 6…110)
bar_top = -61;                        // верх направляющей: над лапой кронштейна — блок мотора (выше нельзя)
// Гнёзда гаек M4 — с 26.12.2026 вместо Т-пазов. Верхние губы Т-пазов печатались в воздухе по всей длине, гайке не за что
// было держаться, а два винта лапы стояли в 6 мм друг от друга, где две гайки не помещаются: кронштейны отпадали.
// Теперь у каждой гайки своё гнездо, открытое вверх (печатается без нависаний): гайка стоит на ребре между стенками 7,3 мм
// и не проворачивается, винт тянет её к СПЛОШНОЙ стенке 5 мм — стенка и лапа кронштейна просто сжаты.
np_y0 = 24; np_dy = 10; np_n = 9;     // середина гнезда № 1 (от передней грани клетки), шаг, сколько гнёзд с каждой стороны
np_w = 7.3; np_t = 3.6;               // гнездо: вдоль планки (гайка 7 под ключ), поперёк (гайка 3,2)
np_wall = 5;                          // сплошная стенка между гайкой и лапой кронштейна
np_h = 11;                            // глубина: гайка на дне — её отверстие против отверстия в стенке
np_d = 4.6;                           // отверстие под винт M4 (заходит в середину планки: место кончику винта)
ts_z = bar_top - bar_h / 2;           // ось винтов M4 × 20
function np_y(k) = np_y0 + k * np_dy;

// ---- кронштейн (правый; левый — зеркальный) ----
th_r = -45;                           // блок мотора справа-снизу (слева — −135)
D_min = 38; D_max = 53;             // межосевое мотор — кольцо: пазы кронштейна покрывают этот ход
R_clear = 37.5;                       // кронштейн не ближе к оси (Nikon Ø72 + 1,5 мм)
arm_t = 6; boss_dx = 20; boss_dy = 10;   // задние стойки блока: ±20 поперёк, 10 к объективу от оси банки
// лапа на боковине планки: 14 (поперёк) × 14 (высота), два прореза через 20 мм; ход прореза чуть больше шага гнёзд, поэтому
// кронштейн встаёт в ЛЮБОМ месте планки, а винты всегда попадают в два гнезда через одно (№ 1 и 3, 2 и 4 …)
foot_w = 14; f_y1 = 12.8; f_sl = 10.2; f_dy = 20;   // первый винт — от тыла пластины; ход прореза; между винтами
foot_l = f_y1 + f_sl + f_dy + 2.3 + 3.5;             // 48,8
rec_h = 9.6; rec_d = 4;               // выемка под шайбы Ø9 и головки: M4×20 = шайба 0,8 + лапа 10 + стенка 5 + гайка 3,2 + 1
lip_x = 10.5; lip_t = 3;              // полка лапы на верх планки: кронштейн висит на ней ещё без винтов и не сползает вниз
csk3 = 1.7;                           // V-фаска пазов M3: головка DIN 7991 Ø6 — на 0,4 ниже лица
D_csk = 38.8;                         // V-фаска — отсюда (наименьшее нужное межосевое — кольцо фокуса Lumix −1); с 38 между ней и дугой
                                      // R_clear оставалось 0,3 мм, и с фаской края первые слои там не печатались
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
// контур фланца (плоскость XZ): боковые грани, ниже — скосы 45° до стола; наружные углы R3
module flange2d() {
  zb = bar_top - bar_h; xb = fl_w / 2 - (fl_wb - zb);
  offset(r = 3) offset(delta = -3)
    polygon([[-fl_w / 2, fl_top], [fl_w / 2, fl_top], [fl_w / 2, fl_wb], [xb, zb], [-xb, zb], [-fl_w / 2, fl_wb]]);
}
module rail_pips() for (s = [-1, 1]) translate([s * m4_x - 8, -pip_h, m4_z - 5]) cube([16, pip_h, 10]);   // место сминаемых выступов
module slot_y(x, z, d, sl, y0, h) translate([x, y0, z]) rotate([-90, 0, 0])   // паз вдоль X, отверстие — вдоль Y
  hull() for (dx = [-sl, sl]) translate([dx, 0, 0]) cylinder(h = h, d = d, $fn = 32);
// боковой блок в плане (XY), сторона +X: у фланца шире — скос 45° во внутренний угол
module block2d() polygon([[bl_x - 3.4, fl_t - 1], [bl_x - 3.4, bm_y - 1], [bl_x, bm_y - 4.4], [bl_x, qtr_y], [fl_w / 2, qtr_y], [fl_w / 2, fl_t - 1]]);
module rail_part(len = bar_l) {
  zb = bar_top - bar_h;               // низ планки — на столе принтера
  difference() {
    union() {
      translate([0, fl_t, 0]) rotate([90, 0, 0]) ext_ch(fl_t - fl_gap, ch_o, ch_o) flange2d();      // фланец (тыл — y 0,6)
      for (s = [0, 1]) mirror([s, 0, 0]) translate([0, 0, zb]) ext_ch(fl_top - zb, ch_b, ch_o) block2d();   // опорные блоки
      rotate([90, 0, 90]) translate([0, 0, -bl_x]) linear_extrude(2 * bl_x)                         // перемычка под дном клетки
        polygon([[fl_t - 1, bm_z], [bm_y + 1, bm_z], [bm_y, bm_z - 1], [bm_y, zb + 5 - bm_y], [0, zb + 5], [0, zb + ch_b], [ch_b, zb], [fl_t - 1, zb]]);
      for (s = [-1, 1], x = [-5, 2.55], z = [-2.85, 2.85]) translate([s * (m4_x + x), fl_gap + 0.01, m4_z + z])
        rotate([90, 0, 0]) cylinder(h = pip_h + 0.01, d1 = 2.2, d2 = 0.6, $fn = 24);                // выступы, которые сминает M4
      translate([-bar_w / 2, fl_t / 2, zb]) ccube([bar_w, len + fl_t / 2, bar_h], ch_o);              // направляющая (корень — в фланце)
      translate([-g_w / 2, fl_t, bar_top]) rotate([90, 0, 90]) gusset(g_top, g_w);                // скос верх — фланец
    }
    for (s = [-1, 1]) {
      slot_y(s * m4_x, m4_z, 4.5, m4_sl, -2, fl_t + 3);                                             // M4 потай, паз ±1,2
      translate([s * m4_x, fl_t - csk_r - csk_h, m4_z]) rotate([-90, 0, 0]) hull() for (dx = [-m4_sl, m4_sl]) translate([dx, 0, 0]) {
        cylinder(h = csk_h, d1 = 4.5, d2 = 4.5 + 2 * csk_h, $fn = 32); translate([0, 0, csk_h - 0.01]) cylinder(h = csk_r + 1, d = 4.5 + 2 * csk_h, $fn = 32); }
      slot_y(s * qtr_c, qtr_z, 6.6, qtr_sl, qtr_y - 1, bl_w + 2);                                   // 1/4"-20, паз ±3,2
      translate([s * qtr_c, 0, 0]) pocket();                                                        // карман винта: открыт вперёд и вверх
    }
    for (s = [-1, 1]) translate([s * fl_w / 2, qtr_y - 1, fl_wb]) rotate([-90, 0, 0])                // нижние углы блоков — скосы 45°
      linear_extrude(-qtr_y + 1 + fl_t - 1) polygon([[s * 0.01, -0.01], [s * 0.01, 20], [-s * (fl_wb - zb + 11), 20], [-s * (fl_wb - zb), fl_wb - zb]]);
    translate([-fl_w / 2 - 1, 0, 0]) rotate([90, 0, 90]) linear_extrude(fl_w + 2)                   // низ блоков — скос 45° от стола назад
      polygon([[qtr_y - 1, zb - 1], [-8.5 + 1, zb - 1], [-8.5, zb], [qtr_y - 1, zb - 8.5 - qtr_y + 1]]);
    for (k = [0 : np_n - 1]) if (np_y(k) + np_w / 2 + 2 <= fl_t + len) {                             // гнёзда гаек M4
      for (s = [-1, 1]) translate([s * (bar_w / 2 - np_wall - np_t / 2), np_y(k), 0]) {
        translate([0, 0, bar_top - np_h + np_h / 2 + 0.5]) cube([np_t, np_w, np_h + 1], center = true);
        hull() for (e = [0, 0.6]) translate([0, 0, bar_top - 0.6 + e]) linear_extrude(0.01) square([np_t + 2 * e, np_w + 2 * e], center = true);
        translate([s * (np_wall + np_t / 2 + 1), 0, ts_z]) rotate([0, -90 * s, 0]) cylinder(h = 1 + np_wall + np_t + 2.4, d = np_d, $fn = 32);
      }
      translate([0, np_y(k), bar_top - 0.6]) linear_extrude(0.61) text(str(k + 1), size = 5.5, font = font_b, halign = "center", valign = "center");
    }
    translate([0, fl_t + len + 0.01, ts_z]) rotate([90, 0, 0]) linear_extrude(0.61) mirror([1, 0, 0])
      text("FZ-1", size = 4, font = font_b, halign = "center", valign = "center");
  }
}

// ======================= кронштейн (правый, канонический: пластина y 0..6, лапа y 0..48,8 — под блок мотора) =======================
// карман винта 1/4" (ось X = 0): от лица фланца до стенки 5 мм, дно и углы — со скосами
module pocket() {
  y0 = qtr_y + bl_w; w = pk_w / 2; e = pk_c;
  hull() {
    translate([-w, y0 + e, pk_z + e]) cube([2 * w, fl_t - y0 + 1, 30]);
    translate([-w + e, y0, pk_z + e]) cube([2 * w - 2 * e, fl_t - y0 + 1, 30]);
    translate([-w + e, y0 + e, pk_z]) cube([2 * w - 2 * e, fl_t - y0 + 1, 30]);
  }
}
module arm2d(th = th_r) {
  u = [cos(th), sin(th)]; v = [-sin(th), cos(th)];
  difference() {
    hull() {
      for (k = [-1, 1], D = [D_min, D_max]) translate((D - 2) * u + k * boss_dx * v) circle(r = 6.5, $fn = 40);
      translate([bar_w / 2 + 0.05, bar_top - bar_h]) square([foot_w, bar_h]);
    }
    circle(r = R_clear, $fn = 160);
    translate([-bar_w / 2 - 0.4, bar_top - bar_h - 20]) square([bar_w + 0.45, bar_h + 20 + 0.4]);
    hull() for (dx = [-4.25, 4.25]) translate([43.15 + dx, -51.3]) circle(r = 7, $fn = 40);        // выемка от прежнего фланца (винты 1/4"
                                                                                                    // теперь утоплены) — деталь не меняем
    for (k = [-1, 1]) hull() for (D = [D_min, D_max]) translate((D - 2) * u + k * boss_dx * v) circle(d = 3.4, $fn = 32);
  }
}
// Печать — пластиной на стол (y = 0 внизу), лапа вверх: изгиб пластины от блока мотора идёт вдоль слоёв.
// Поперёк слоёв нагружен только корень лапы (слой y = 6) — поэтому лапа во всю ширину пластины (14 × 14 мм), выемка под
// шайбы начинается на 2 мм дальше корня, скос 1,2 мм от лапы к пластине (больше не даёт угол блока мотора над ним);
// внутренние углы контура скруглены R1,5, рёбра — с фасками. Сечение лапы по высоте печати постоянное — без поддержек.
module arm_geo() {
  x0 = bar_w / 2 + 0.05;               // 0,05 — только для проверки пересечений; в жизни лапа прижата к планке
  u = [cos(th_r), sin(th_r)]; v = [-sin(th_r), cos(th_r)];
  difference() {
    union() {
      translate([0, arm_t, 0]) rotate([90, 0, 0]) ext_ch(arm_t, ch_o, ch_b) fillet2d(1.5) arm2d();
      translate([x0, 0, bar_top - bar_h]) ccube([foot_w, foot_l, bar_h], 0.8);                     // лапа (от y = 0)
      translate([x0 + 0.8, arm_t, bar_top]) rotate([90, 0, 90]) gusset(g_arm, foot_w - 1.6);        // скос лапа — пластина
      for (k = [-1, 1]) translate([0, ch_b + 0.01, 0]) rotate([90, 0, 0]) linear_extrude(ch_b + 0.01)   // шейка у конца V-фаски — без
        intersection() { fillet2d(1.5) arm2d(); translate((D_csk - 2) * u + k * boss_dx * v) circle(r = 5.4, $fn = 40); }   // фаски края
      translate([0, foot_l, 0]) rotate([90, 0, 0]) ext_ch(foot_l - arm_t / 2, 0.8, 0)               // полка на верх планки
        polygon([[lip_x, bar_top + 0.1], [x0 - 0.7, bar_top + 0.1], [x0, bar_top - 0.6], [x0 + 8, bar_top - 1.2],
          [x0 + 8, bar_top], [x0 + 8 - lip_t, bar_top + lip_t], [lip_x + 0.6, bar_top + lip_t], [lip_x, bar_top + lip_t - 0.6]]);
    }
    for (i = [0, 1]) hull() for (d = [0, f_sl]) translate([x0 - 1, f_y1 + i * f_dy + d, ts_z]) rotate([0, 90, 0])
      cylinder(h = foot_w + 2, d = np_d, $fn = 32);                                                 // 2 × M4×20 в гайки планки
    translate([x0 + foot_w - rec_d, f_y1 - 4.8, ts_z - rec_h / 2]) cube([rec_d + 1, foot_l, rec_h]);  // выемка под шайбы и головки
    for (k = [-1, 1]) hull() for (D = [D_csk, D_max]) let(p = (D - 2) * u + k * boss_dx * v)        // пазы M3 — под потайные головки
      translate([p.x, -0.01, p.y]) rotate([-90, 0, 0]) cylinder(h = csk3 + 0.01, d1 = 3.4 + 2 * csk3, d2 = 3.4, $fn = 32);
  }
}
// надписи на тыле пластины (читаются сзади): номер детали и сторона, шкала межосевого у обоих пазов — через 2 мм, цифры 42, 46, 50:
// у Olympus (зум) и Nikon (фокус) к винтам M3 на месте не подлезть, блок мотора ставят по шкале заранее (D — в таблице объектива)
module arm_marks(s, num, let_) translate([0, 0.5, 0]) rotate([90, 0, 0]) linear_extrude(0.52) {
  u = [s * cos(th_r), sin(th_r)]; v = [-s * sin(th_r), cos(th_r)];
  translate([s * 22, -68.4]) text(num, size = 6.5, font = font_b, halign = "center", valign = "center");
  translate([s * 23.5, -58.8]) text(let_, size = 6.5, font = font_b, halign = "center", valign = "center");
  for (k = [-1, 1], D = [38 : 2 : 52]) let(big = D == 42 || D == 46 || D == 50, a = boss_dx - csk3 - 1.7 - 0.6, l = big ? 2.6 : 1.7) {
    hull() for (q = [a - 0.3, a - l + 0.3]) translate((D - 2) * u + k * q * v) circle(d = 0.6, $fn = 12);
    if (big) translate((D - 2) * u + k * (a - l - 3.1) * v) rotate(s * 45) text(str(D), size = 3.2, font = font_b, halign = "center", valign = "center");
  }
}
module arm_part() difference() { arm_geo(); arm_marks(1, "9", "R"); }
module arm_l_part() difference() { mirror([1, 0, 0]) arm_geo(); arm_marks(-1, "10", "L"); }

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
module cage_stub() {                  // дно клетки и камера — упрощённо, размеры — с точных моделей (cad/render/real)
  color("#a9adb3") {
    translate([0, 0, pl_bot]) linear_extrude(cam_bot - pl_bot) polygon(cage_xy);                   // дно клетки: ступенчатый торец
    translate([dov_x[0], dov_y[0], dov_z[0]]) cube([dov_x[1] - dov_x[0], dov_y[1] - dov_y[0], dov_z[1] - dov_z[0]]);
  }
  color("#8d9198") {
    translate([-68, -76, cam_bot]) cube([178, 52.6, 96]);                                          // корпус камеры (перед — y −23,4)
    translate([-28.5, 0, 0]) rotate([90, 0, 90]) linear_extrude(57)                               // выступ байонета (внизу)
      polygon([[-24, -46], [-18.6, -45.5], [-14.1, -44.5], [-10.4, -43.5], [-5.9, -42.5], [-2.4, -41.5], [-0.1, -37.5], [-0.1, 30], [-24, 30]]);
    translate([70, -24, cam_bot]) cube([40, 38, 80]);                                              // рукоятка (до y 14)
    translate([0, -3, 0]) rotate([-90, 0, 0]) cylinder(h = 6, d = 58, $fn = 64);                  // байонет
  }
}
// винты планки (для картинки и проверки chk 2): M4 потай — ниже лица; 1/4"-20 × 1/2" — НИЗКАЯ головка (полукруглая / плоская
// «фото» Ø11–12 × ≤ 3,5) с шайбой М6 — в карманах боковых блоков
module rail_screws() color("#2b2d31") {
  for (s = [-1, 1]) translate([s * m4_x, fl_t - csk_r - 0.5, m4_z]) rotate([90, 0, 0]) { cylinder(h = 2.2, d1 = 7.7, d2 = 3.6, $fn = 24); cylinder(h = 10, d = 3.8, $fn = 24); }
  for (x = qtr_x) translate([x, qtr_y + bl_w + 0.02, qtr_z]) rotate([-90, 0, 0]) {
    cylinder(h = 1.6, d = 12, $fn = 32); translate([0, 0, 1.6]) cylinder(h = 3.5, d1 = 11.4, d2 = 8, $fn = 32); translate([0, 0, 1.6 - 12.7]) cylinder(h = 12.7, d = 6.3, $fn = 32);
  }
}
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
// крепёж кронштейна по его приводу r (для картинок и проверок 6, 7): винт M4×20 DIN 912, шайба DIN 125, гайка DIN 934, M3×16 DIN 7991
function arm_y(r) = r[6] ? r[5] + unit_back + arm_t + 0.05 : r[5] - unit_back - arm_t - 0.05;   // тыл пластины
function arm_dir(r) = r[6] ? -1 : 1;                                                            // куда идёт лапа
function arm_side(r) = r[7] > -90 ? 1 : -1;
function arm_k(r) = [for (k = [0 : np_n - 1]) let(q = arm_dir(r) * (np_y(k) - arm_y(r))) if (q >= f_y1 && q <= f_y1 + f_sl) k][0];
module m4_at(r, what = 0) let(s = arm_side(r), x1 = bar_w / 2 + 0.07 + foot_w - rec_d)           // what: 0 всё, 1 винты, 2 гайки, 3 шайбы, 4 путь ключа
  for (i = [0, 1]) translate([0, np_y(arm_k(r) + 2 * i * arm_dir(r)), ts_z]) mirror([s < 0 ? 1 : 0, 0, 0]) rotate([0, 90, 0]) {
    if (what == 0 || what == 3) translate([0, 0, x1]) difference() { cylinder(h = 0.8, d = 9, $fn = 48); translate([0, 0, -1]) cylinder(h = 3, d = 4.3, $fn = 32); }
    if (what == 0 || what == 1) translate([0, 0, x1 + 0.8]) { cylinder(h = 4, d = 7, $fn = 40); translate([0, 0, -20]) cylinder(h = 20.01, d = 4, $fn = 32); }
    if (what == 0 || what == 2) translate([-0.05, 0, bar_w / 2 - np_wall - 3.21]) difference() { cylinder(h = 3.2, d = 7 / cos(30), $fn = 6); translate([0, 0, -1]) cylinder(h = 6, d = 4.2, $fn = 32); }
    if (what == 4) translate([0, 0, x1 + 2.3]) cylinder(h = 20, d = 3.6, $fn = 24);     // короткое плечо Г-ключа 3 мм (ISO 2936: 20 мм)
  }
module m3_at(r) let(D = drv_D(r), s = arm_side(r), u = [s * cos(th_r), sin(th_r)], v = [-s * sin(th_r), cos(th_r)], y0 = arm_y(r), q = arm_dir(r))
  for (k = [-1, 1]) let(p = (D - 2) * u + k * boss_dx * v) translate([p.x, y0 + q * 0.36, p.y]) rotate([-90 * q, 0, 0])
    { cylinder(h = 1.5, d1 = 6, d2 = 3, $fn = 32); cylinder(h = 16, d = 2.99, $fn = 24); }
module fz_hw() for (r = LS[2]) { m4_at(r); m3_at(r); }
module unit_of(r) unit_at(r[7], drv_D(r), r[5], r[6], r[0]);
module arm_of(r) arm_at(r[7] > -90, r[5], r[6]);

module fz_units() for (r = LS[2]) unit_of(r);
module fz_arms() for (r = LS[2]) arm_of(r);
module fz_rings(lbl = false) for (r = LS[2]) ring_at(r, lbl ? ring_label(LS, r, r[2]) : "");

module fz_kit() {                     // всё FZ-1 у объектива: планка, кронштейны, кольца, блоки мотора, винты кронштейнов
  color("#33363b") rail_part();
  rail_screws();
  color("#3d4046") fz_arms();
  fz_rings(true);
  fz_units();
  color("#2b2d31") fz_hw();
}
module scene() { cage_stub(); lens(); fz_kit(); }

RL = LS[2][drv];
if (part == "rail") translate([0, 0, -(bar_top - bar_h)]) rail_part();                 // печать: низом на стол
if (part == "test_flange") translate([0, 0, -(bar_top - bar_h)]) rail_part(25);        // пробник крепления: фланец и гнездо № 1
if (part == "arm_r") rotate([90, 0, 0]) arm_part();                                     // пластиной на стол, лапа вверх
if (part == "arm_l") rotate([90, 0, 0]) arm_l_part();
if (part == "ring") let(id = ring_id > 0 ? ring_id : RL[2]) ring_gear(id, RL[4], RL[3], ring_label(LS, RL, id));
if (part == "assembly") scene();
if (part == "ring_set") for (i = [0 : 2], j = [0, 1]) let(L = lenses[i], r = L[2][j])   // для картинки: столбец — объектив
  translate([i * 100, -j * 100, 0]) color("#3a3d42") ring_gear(r[2], r[4], r[3], ring_label(L, r, r[2]));
if (part == "plate") {
  color("#33363b") translate([0, 0, -(bar_top - bar_h)]) rail_part();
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
if (part == "check" && chk == 1) intersection() { rail_part(); union() { fz_arms(); fz_units(); fz_rings(); lens(); } }
if (part == "check" && chk == 2) {
  intersection() { fz_arms(); union() { fz_units(); fz_rings(); lens(); } }
  intersection() { rail_screws(); union() { fz_arms(); fz_units(); } }
  intersection() { translate([0, 0.02, 0]) rail_part(); difference() { cage_stub(); rail_pips(); } }   // блоки прижаты к клетке (y −22,7)
  intersection() { rail_part(); rail_screws(); }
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
if (part == "check" && chk == 5) intersection() { fov(); union() { fz_units(); fz_arms(); rail_part(); } }
// 6 — крепёж кронштейнов против ВСЕХ деталей и друг друга; 7 — путь ключа к винтам M4×20 (с 26.12.2026: раньше крепёж не проверялся)
if (part == "check" && chk == 6) {
  intersection() { for (r = LS[2]) m4_at(r); union() { rail_part(); fz_arms(); fz_units(); fz_rings(); lens(); rail_screws(); cage_stub(); } }
  intersection() { for (r = LS[2]) m3_at(r); union() { rail_part(); fz_arms(); fz_rings(); lens(); rail_screws(); cage_stub(); } }
  intersection() { m4_at(LS[2][0]); m4_at(LS[2][1]); }
  intersection() { for (r = LS[2]) m4_at(r); for (r = LS[2]) m3_at(r); }
}
if (part == "check" && chk == 7) intersection() { for (r = LS[2]) m4_at(r, 4); union() { fz_arms(); fz_units(); fz_rings(); rail_part(); } }
if (part == "echo") for (r = LS[2]) let(k = arm_k(r), q = arm_dir(r) * (np_y(k) - arm_y(r))) echo(lens = LS[3], drive = r[0], side = arm_side(r) > 0 ? "right" : "left",
  arm = arm_side(r) * arm_dir(r) > 0 ? "R (9)" : "L (10)", back_y = arm_y(r), pockets = [k + 1, k + 1 + 2 * arm_dir(r)], from_back = q, spare = [q - f_y1, f_y1 + f_sl - q]);
