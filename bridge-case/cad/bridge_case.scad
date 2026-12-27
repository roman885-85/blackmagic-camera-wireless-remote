// Корпус моста BMPCC (плата LCDwiki E32R28T «2.8" ESP32-32E» + радіомодуль nRF24L01+ mini) з поворотним кріпленням на клітку Tilta TA-T01-B.
//   B1 корпус (body) — екраном на стіл; B2 кришка з шийкою (lid) — зовнішнім боком на стіл; B3 шаблон-прокладка (test) — надрукувати першою, приміряти
//   до отворів клітки, потім вона лишається прокладкою 1,2 мм; B4 кронштейн на клітку (bracket) — спинкою на стіл; B5 затискач (clamp), дві однакові
//   штуки — плоским боком на стіл; B6 ручка (knob) — дном на стіл. B7 кришка без повороту (lid_fixed) — замість B2, B4, B5 і B6, якщо поворот не потрібен.
//   Усе друкується без підтримок. Порядок збирання — docs/bridge, розділ «Корпус моста».
// Осі: x — уздовж плати (0 — край з антеною ESP32, 86 — край з USB-C); y — упоперек (0 — край із роз’ємами P3/P4, 50 — край із microSD);
//      z — від лицьової площини корпуса (0) углиб, до клітки. Дивлячись на екран: x — праворуч, y — униз.
// Місце на клітці: права (з боку рукоятки) стійка, ряд отворів 1/4″. Корпус стоїть ПОПЕРЕДУ стійки, USB-C — від неї:
//   · дверцята карт пам’яті (вони одразу позаду стійки, відкидаються праворуч) відчиняються, картки виймаються;
//   · антена ESP32 — далеко від металу стійки, антена радіомодуля — на вільному кінці;
//   · гвинти 1/4″ — зовні: щоб зняти міст, досить послабити ручку B6, корпус не розбирають.
// Поворотний вузол: кронштейн B4 має полицю з болтом M6 (вісь повороту — вертикальна). На болт надіто два затискачі B5, між ними — шийка Ø20 кришки B2
// (вісь нахилу — уздовж корпуса). Одна ручка B6 притискає все разом: послабив — екран повертається і нахиляється, затягнув — стоїть.
// Шийка має канавку, затискачі — ребра: навіть із послабленою ручкою корпус не випаде, доки ручку не відкрутити на 3 мм.
//   поворот: 0° — екран праворуч (корпус уздовж камери), 90° — екран назад, до оператора; нахил — до 40° в обидва боки.
//   Вільно (перевірено на моделі): поворот 0…110° з будь-яким нахилом; 120° — з нахилом не глибше −20°; −10° — з нахилом до +35°. Далі заважають дверцята карт і правий мотор FZ-1.
// Розміри плати — з креслення виробника (size.pdf) і його ж 3D-моделі; отвори клітки — за фотографіями (±0,5 мм): спершу шаблон (test).
include <style.scad>
include <glyphs.scad>
part = "assembly";   // body | accent | lid | test | bracket | clamp | knob | lid_fixed | body_ | accent_ | lid_ | bracket_ | clamp_ | knob_ | lid_fixed_ | assembly | explode | check | board
chk = 1;
yaw = 0; tilt = 0;    // кути для складання і перевірок
label = true;        // напис на лицьовому боці
$fn = 48;

// ---- плата
L = 86; W = 50; pcb = 1.6; hole = [[4, 4], [4, 46], [82, 4], [82, 46]];
glass = 4.0;                                    // скло над передньою площиною плати
lcd = [[11.3, 3.4], [68.9, 46.6]];              // робоче поле екрана
// ---- корпус
t = 2.4; c = 0.4;                               // стінка; зазор навколо плати
bz = 2.4; gg = 0.35;                            // лицьова стінка; зазор між нею і склом (рамка не має тиснути на сенсор)
ch = 8.0;                                       // канал для проводів і радіомодуля над платою
zp = bz + gg + glass;                           // передня площина плати
zb = zp + pcb;                                  // задня площина плати
zl = zb + 6.2;                                  // внутрішня площина кришки
lt = 3.0; zo = zl + lt;                         // товщина кришки; зовнішня площина кришки
X0 = -c - t; X1 = L + c + t; Y0 = -ch - t; Y1 = W + c + t; R = 6; Ri = 3.6;
cx = (X0 + X1) / 2; cy = (Y0 + Y1) / 2;
win = 0.4;                                      // вікно ширше за робоче поле екрана на
usb = [25, zb + 1.625]; usb_o = [13.4, 7.8];    // центр USB-C (y, z); отвір під корпус вилки
// ---- кольорова вставка (суцільна помаранчева деталь: рамка навколо екрана + напис); заходить у корпус зсередини
sk = 1.2;                                       // чорна стінка перед вставкою; сама вставка sk…bz + літери до лиця
wl = 0.8;                                       // видима помаранчева лінія навколо екрана (скіс 45°)
fcl = 0.2;                                      // зазор навколо вставки і літер, на бік
gk = 0.78; lb_h = 6.0; lb_s = 1.3; lb_q = 0.75; lb_g = 1.35;   // напис: ширина літер, висота, штрих, (lb_q — лише для О і Ф), просвіт
lb = [8.9 + gtw("BMPCC BRIDGE", lb_h, lb_s, lb_g) / 2, -4.65];                            // центр напису (лівий край — на одній лінії з краєм вікна)
ins_h = 5.8;                                    // глибина гнізда вставки M3 (вставка до 5 мм; кінець гвинта M3 × 16 — на 0,4 мм вище дна): до лиця 0,95 мм
// ---- радіомодуль nRF24L01+ mini: плата 12 × 18 × 1, стоїть на довгому ребрі в каналі, антеною до краю з USB
nr = [12, 18, 1.0]; nx = 65.6; ny = -5.6;       // початок (бік контактів) і середня площина плати модуля
// ---- фланець на клітку
ft = 6.0; zf = zo - ft;                         // товщина фланця; його видимий бік
lean = 7.37;                                    // нахил ряду отворів 1/4″ на стійці клітки (крок отворів 10,13 мм, їх п’ять)
q0 = [-9.3, 1.1];                               // верхній отвір ряду в осях корпуса
q_clear = 6.9; q_w = 12.6;                      // прохід гвинта 1/4″; місце під шайбу M6 (Ø12)
q_slot = [30, 41.2];                            // нижній гвинт — у паз: від 30 до 41 мм від верхнього (підійде 4-й або 5-й отвір)
band = 2.0; by = [-3.4, 45.8];                  // потовщення кришки під задньою стінкою корпуса (місце найбільшого згину)

// ---- поворотний вузол (осі кронштейна = осі корпуса B7; корпус із шийкою стоїть на SH далі вперед)
rs = 10; zt = zo - rs * sin(45);                // шийка Ø20; вісь нахилу: зріз шийки лежить на столі під час друку, звис — не більше 45°
yt = 13.5; hb = 13.5;                           // вісь нахилу по висоті; половина висоти пари затискачів
lg = 7; xl = X0 - .3 - lg;                      // вухо кришки за задньою стінкою корпуса; його зовнішня площина
xs = xl - 17.7; xa = 15; SH = xa - xs;          // вісь повороту в осях корпуса; в осях кронштейна
rc = 1.5;                                       // скіс у корені шийки (найбільший згин) і такий самий — у горлі затискачів
bolt = 6.6; hexw = 10.25;                       // прохід болта M6; гніздо під шестигранник M6 (10 мм)
sh_t = 10; sh_h = 5;                            // полиця; товщина полиці над головкою болта

module outline(o = 0) translate([cx, cy]) rrect([X1 - X0 + 2 * o, Y1 - Y0 + 2 * o], R + o);
module inner(o = 0) translate([cx, cy]) rrect([X1 - X0 - 2 * t + 2 * o, Y1 - Y0 - 2 * t + 2 * o], Ri + o);
module qpos(d) translate(q0 + d * [-sin(lean), cos(lean)]) children();
module qslot(d) hull() { qpos(q_slot[0]) circle(d = d); qpos(q_slot[1]) circle(d = d); }
function fx(y) = q0[0] - 8 / cos(lean) - (y - q0[1]) * tan(lean);          // задній край фланця паралельний стійці
module flange2d() offset(r = 4) offset(delta = -4) polygon([[X0 + 16, Y0], [fx(Y0), Y0], [fx(Y1), Y1], [X0 + 16, Y1]]);

// ================= B1 корпус
module vents(y, xs) for (x = xs) translate([x, y, zp - 1.4]) hull() { translate([-1, -t, 1]) cube([2, 3 * t, 5.4]); translate([-.05, -t, 0]) cube([.1, 3 * t, 7.4]); }
w0 = [lcd[0][0] - win, lcd[0][1] - win]; w1 = [lcd[1][0] + win, lcd[1][1] + win];     // вікно над робочим полем екрана
module sq(a, b) translate(a) square(b - a);
module label2d(d = 0) if (label) translate(lb) mirror([0, 1]) offset(delta = d) gtext("BMPCC BRIDGE", lb_h, lb_s, lb_q, lb_g);
module strips2d() difference() { offset(delta = -.45) offset(delta = .45) label2d(); label2d(); }                                       // вузькі чорні місця всередині літер M, R, G
module hull4(z0, z1, d) for (i = [0 : 2]) translate([0, 0, z0 + (z1 - z0) * i / 3]) linear_extrude((z1 - z0) / 3 + .01) offset(delta = d * (i + 1) / 3) children();   // розширення догори сходинками
module accent2d() difference() {                // контур вставки: рамка + планка напису, з’єднані по краях (між ними — ребро корпуса)
  offset(r = .6, $fn = 24) offset(delta = -.6) union() { sq([7, -.2], [w1[0] + 3.6, 49.7]); sq([6.85, -7.75], [63.35, -1.4]); sq([6.85, -4], [9, 2]); sq([60.6, -4], [63.35, 2]); }
  for (h = hole) translate(h) circle(r = 5.0);
}
module crush() for (p = concat([for (x = [12 : 12 : 60]) [x, -7.75 - fcl, 0]], [for (y = [14, 25, 36]) [7 - fcl, y, 90]], [for (y = [14, 25, 36]) [w1[0] + 3.6 + fcl, y, 90]], [for (x = [14, 40, 66]) [x, 49.7 + fcl, 0]]))
  translate([p[0], p[1], sk - 1]) cylinder(r = .3, h = 4, $fn = 16);                       // натиск: вставка тримається, доки корпус не закрито
module accent() {                               // B-вставка: z = 0 — лице корпуса; друкується спинкою (z = bz) на стіл
  difference() { translate([0, 0, sk]) linear_extrude(bz - sk) accent2d();
    hull() { translate([w0[0] - wl, w0[1] - wl, sk - .01]) cube([w1[0] - w0[0] + 2 * wl, w1[1] - w0[1] + 2 * wl, .01]); translate([w0[0], w0[1], sk + wl]) cube([w1[0] - w0[0], w1[1] - w0[1], .01]); }
    translate([w0[0], w0[1], 0]) cube([w1[0] - w0[0], w1[1] - w0[1], 9]); }
  translate([0, 0, .3]) linear_extrude(sk - .29) label2d(-fcl);
  translate([0, 0, .1]) linear_extrude(.21) label2d(-fcl - .12);                           // верх літери — на 0,1 нижче лиця, край знято
}
if (part == "body") echo(lab = gtw("BMPCC BRIDGE", lb_h, lb_s, lb_g), edge = 8.9 + gtw("BMPCC BRIDGE", lb_h, lb_s, lb_g));
module body() {
  difference() {
    union() {
      difference() {
        prism_ch(zl, 1.2, 0) outline();
        translate([0, 0, bz]) linear_extrude(zl) inner();
        // вікно: скіс 45° назовні; далі, за чорною стінкою, — край кольорової вставки
        k = wl + sk; hull() { translate([w0[0] - k, w0[1] - k, -.01]) cube([w1[0] - w0[0] + 2 * k, w1[1] - w0[1] + 2 * k, .01]); translate([w0[0] - wl, w0[1] - wl, sk]) cube([w1[0] - w0[0] + 2 * wl, w1[1] - w0[1] + 2 * wl, .01]); }
        // кишеня під вставку і прорізи літер (із заходом 0,3 зсередини)
        difference() { translate([0, 0, sk]) linear_extrude(bz) offset(delta = fcl) accent2d(); crush(); }
        translate([0, 0, -.01]) linear_extrude(sk + .02) label2d();
        difference() { hull4(sk - .3, sk + .01, .3) label2d(); translate([0, 0, sk - .5]) linear_extrude(1) strips2d(); }   // захід для літер; вузькі чорні місця лишаються цілі
      }
      // стійки під плату з косинками до стінок
      for (h = hole) translate([h[0], h[1], bz - .01]) { cylinder(h = zp - bz + .01, d = 7.2); cylinder(h = 1.2, d1 = 9.6, d2 = 7.2); }
      // паз для радіомодуля: два ребра з заходом, кінці закриті
      radio_rails(bz - .01, 1);
      // посилення лицьової стінки над каналом
      translate([9 + 2 * fcl, -1.4 + fcl, sk - .01]) cube([60.6 - 9 - 4 * fcl, .8, bz - sk + 1.4]);
    }
    // вставки M3 під гвинти, що стискають кришку, плату і корпус
    for (h = hole) translate([h[0], h[1], 0]) { translate([0, 0, zp - ins_h]) cylinder(h = zp, d = ins_d, $fn = 32); translate([0, 0, zp - .5]) cylinder(h = .51, d1 = ins_d, d2 = ins_d + 1, $fn = 32); }
    // USB-C: виріз відкритий до кришки — плата заходить згори
    translate([X1 - t - 1, usb[0] - usb_o[0] / 2, usb[1] - usb_o[1] / 2]) usb_cut();
    // виїмка під потовщення кришки
    translate([X0 - 1, by[0], zl - band - .1]) cube([t + 1.4, by[1] - by[0], band + 1]);
    // вентиляція
    vents(Y0, [6 : 4.6 : 48]); vents(Y1 - t, [6 : 4.6 : 22]); vents(Y1 - t, [64.5 : 4.6 : 81]);
    translate([0, 0, bz - 0.4]) linear_extrude(1) translate([nx - .2, ny - .65]) square([nr[1] + .4, 1.3]);
  }
}
module usb_cut() { r = 1.6; translate([-.01, 0, 0]) hull() { translate([0, r, 0]) cube([t + 3, usb_o[0] - 2 * r, 20]); translate([0, 0, r]) cube([t + 3, usb_o[0], 20]); } translate([1 + t - .8, -.8, -.8]) hull() { translate([0, .8, .8]) cube([.01, usb_o[0], 20]); translate([.81, 0, 0]) cube([1, usb_o[0] + 1.6, 20]); } }
module radio_rails(z, dir) {                    // dir 1 — від лицьової стінки вгору, −1 — від кришки вниз
  h = 2.0; g = 1.3; w = 1.3;
  translate([0, 0, z]) scale([1, 1, dir]) difference() {
    translate([nx - 1.6, ny - g / 2 - w, 0]) cube([nr[1] + 3.2, g + 2 * w, h]);
    translate([nx - .2, ny - g / 2, -.01]) cube([nr[1] + .4, g, h + 1]);
    translate([nx - .2, ny, h - .6]) rotate([0, 90, 0]) linear_extrude(nr[1] + .4) polygon([[-.61, -g / 2 - .6], [-.61, g / 2 + .6], [.01, g / 2], [.01, -g / 2]]);
  }
}

// ================= B2 кришка з кріпленням на клітку
module lid2d(fixed) { outline(); if (fixed) flange2d(); else translate([xl, yt - 18.5]) square([20, 37]); usb_tail2d(); }
module usb_tail2d() translate([X1 - 6, usb[0]]) hull() { translate([-1, -11]) square([1, 22]); translate([6 + 11.5, 0]) offset(r = 2.5) square([1, 11], center = true); }
// шийка: Ø20 з канавкою під ребра затискачів; u — від осі повороту до корпуса (u = 17,7 — площина вуха)
module neck(o = 0) rotate([0, 90, 0]) rotate_extrude($fn = 128) polygon([[0, 5.3 - o], [rs - .6 + o, 5.3 - o], [rs + o, 5.9 - o], [rs + o, 8.5], [rs - 1.5 + o, 10.0], [rs - 1.5 + o, 11.6], [rs + o, 13.1], [rs + o, 17.7 - rc], [rs + rc + o, 17.7], [rs + rc + o, 17.8], [0, 17.8]]);
module lug() intersection() {                    // вухо: від кришки до шийки, з’єднання — на всю ширину основи
  hull() { translate([xl + 1, yt, zt]) rotate([0, 90, 0]) cylinder(r = 12.6, h = lg - 1, $fn = 96); translate([xl, yt, zt]) rotate([0, 90, 0]) cylinder(r = 11.6, h = 1, $fn = 96); translate([xl, yt - 18.5, zl - 1]) cube([lg, 37, lt + .4]); }
  translate([xl - 1, -60, -20]) cube([lg + 1, 120, 20 + zo - .6]);
}
module lid(fixed = false) {
  difference() {
    union() {
      translate([0, 0, zo]) mirror([0, 0, 1]) ext_ch(lt, 0.6, 0.4) fillet2d(2.5) lid2d(fixed);
      // фланець: 6 мм, видимий бік — з фаскою; обходить корпус із зазором 0,3
      if (!fixed) { lug(); intersection() { translate([xs, yt, zt]) neck(); translate([-60, -60, -20]) cube([120, 120, 20 + zo]); } }
      if (fixed) translate([0, 0, zf]) ext_ch(ft - lt + .5, 0.8, 0) intersection() { difference() { flange2d(); outline(.3); } translate([X0 - 60, Y0 - 1]) square([60 + 12, Y1 - Y0 + 2]); }
      // потовщення під задньою стінкою корпуса і над краєм плати: найбільший згин — тут
      difference() {
        translate([0, by[0] + .15, 0]) rotate([-90, 0, 0]) linear_extrude(by[1] - by[0] - .3) polygon([[X0 - .4, -(zl + .02)], [X0 - .4, -(zl - band)], [11, -(zl - band)], [11 + band, -(zl + .02)]]);
        // далі за вухом край потовщення виступає за кришку: починається під 45°, а не в повітрі
        if (!fixed) translate([0, yt + 18.5, 0]) rotate([-90, 0, 0]) linear_extrude(60) polygon([[X0 - 2, -(zl + .1)], [X0 + .4, -(zl + .1)], [X0 + .4, -zl], [X0 - .4, -(zl - .8)], [X0 - 2, -(zl - .8)]]);
      }
      // бобишки: притискають плату до стійок корпуса
      intersection() { for (h = hole) translate([h[0], h[1], zb]) { cylinder(h = zl - zb + .01, d = 7.2); translate([0, 0, zl - zb - 1.4]) cylinder(h = 1.41, d1 = 7.2, d2 = 10); } linear_extrude(40) inner(-.15); }
      rim();
      intersection() { radio_rails(zl + .01, -1); linear_extrude(40) inner(-.15); }
    }
    for (h = hole) translate([h[0], h[1], 0]) { cylinder(h = 40, d = m3_clear, $fn = 32); translate([0, 0, zo - 1.9]) cylinder(h = 1.91, d1 = m3_clear - .4, d2 = m3_csk_d, $fn = 48); }
    // отвори для скріпки: RESET і BOOT
    for (y = [13.43, 36.57]) translate([82.74, y, zl - 1]) { cylinder(h = 10, d = 3.2, $fn = 32); translate([0, 0, lt + 1 - .8]) cylinder(h = .81, d1 = 3.2, d2 = 4.8, $fn = 32); }
    // напис біля отворів (читається ззаду, коли корпус стоїть прямо)
    translate([79.6, 13.43, zo - .6]) rotate(180) linear_extrude(1) text("RESET", size = 3.2, font = font_b, halign = "left", valign = "center");
    translate([79.6, 36.57, zo - .6]) rotate(180) linear_extrude(1) text("BOOT", size = 3.2, font = font_b, halign = "left", valign = "center");
    // 1/4″: угорі круглий отвір, унизу паз
    if (fixed) linear_extrude(40) { qpos(0) circle(d = q_clear); qslot(q_clear); }
    // стяжка тримає вилку USB: вирізи з боків язичка, відкриті назовні (стінка завтовшки 0,2–0,6 мм біля них не друкувалася)
    for (s = [-1, 1]) translate([X1 + 5.5, usb[0] + s * 6.5 - (s < 0 ? 6 : 0), 0]) cube([3.2, 6, 40]);
  }
}
module rim() {                                   // бортик заходить у корпус на 1,6 мм
  translate([0, 0, zl - 1.6]) difference() {
    linear_extrude(1.61) difference() { inner(-.15); inner(-1.35); }
    translate([L - 2, usb[0] - usb_o[0] / 2 - .4, -1]) cube([6, usb_o[0] + .8, 5]);
    translate([nx - 1.9, ny - 2.6, -1]) cube([nr[1] + 3.8, 4.8, 5]);          // до зовнішнього краю бортика з запасом: не лишати плівки 0,05 мм
  }
}

// ================= B4 кронштейн на клітку: планка на стійці (як фланець) + полиця під затискачі
module shelf2d() intersection() {                // у площині (x, z)
  union() { hull() { translate([xa, zt]) circle(r = 12, $fn = 96); translate([-2.9, zt - 9]) square([.01, zo - zt + 9]); } polygon([[-2.8, zt - 9], [-2.8, zo], [-19.6, zo], [-19.6, zf - .4]]); }
  translate([-60, -20]) square([120, 20 + zo]);
}
module q_holes2d() { qpos(0) circle(d = q_clear); hull() { qpos(39.2) circle(d = q_clear); qpos(41.8) circle(d = q_clear); } }   // гвинти 1/4″
module bracket() {
  y1 = yt + hb;                                   // верхня площина полиці — по ній ковзає затискач
  difference() {
    union() {
      translate([0, 0, zo]) mirror([0, 0, 1]) ext_ch(ft, 0.5, 0.8) offset(r = 4) offset(delta = -4) intersection() { flange2d(); translate([-60, Y0 + 3]) square([57.1, Y1 - Y0 - 6]); }
      translate([0, y1 + sh_t, 0]) rotate([90, 0, 0]) ext_ch(sh_t, 0.8, 0) intersection() { shelf2d(); translate([-7.2, -20]) square([60, 60]); }
      translate([0, y1 + 8, 0]) rotate([90, 0, 0]) ext_ch(8, 0.6, 0) shelf2d();
      // скіс у куті «планка — полиця»
      translate([-18.8, y1 + .01, zf + .01]) rotate([90, 0, 90]) linear_extrude(15.4) polygon([[.5, .5], [-5, .5], [0, -5], [.5, -5]]);
    }
    translate([0, 0, -20]) linear_extrude(60) q_holes2d();
    for (i = [0 : 2]) translate([0, 0, zo - .6 + i * .2]) linear_extrude(i < 2 ? .201 : 1) offset(delta = .2 * (i + 1)) q_holes2d();   // фаска 0,6 з боку клітки
    // болт M6 знизу: шестигранна головка — у гнізді, не прокручується
    translate([xa, y1 + sh_t + .01, zt]) rotate([90, 0, 0]) {
      linear_extrude(40) hull() { circle(d = bolt, $fn = 40); translate([-bolt * .2071, -bolt / 2]) square([bolt * .4142, bolt / 2]); }   // склепіння отвору — плоске, зі скосами 45°: не провисає
      rotate(30) cylinder(d = hexw / cos(30), h = sh_t - sh_h, $fn = 6);
    }
  }
}
// ================= B5 затискач (два однакові): осі — як на столі; вісь повороту — z, вісь шийки — уздовж x на висоті hb
module clamp2d() hull() { circle(r = 10.5, $fn = 96); translate([4.9 + 2.5, 0]) for (s = [-1, 1]) translate([0, s * (rs + 3.6 - 2.5)]) circle(r = 2.5); for (s = [-1, 1]) translate([17.1 - 2.5, s * (rs + 3.6 - 2.5)]) circle(r = 2.5); }
module clamp() difference() {
  union() { ext_ch(hb - .6, 0.6, 0.4) clamp2d(); intersection() { linear_extrude(hb - .25) clamp2d(); translate([-9.6, -20, 0]) cube([2.6, 40, 20]); } }
  translate([0, 0, -1]) cylinder(d = bolt, h = 30, $fn = 40);
  translate([0, 0, hb]) rotate([0, 90, 0]) rotate_extrude($fn = 128) polygon([[0, 4.9], [rs + .15, 4.9], [rs + .15, 8.95], [rs - 1.2, 10.3], [rs - 1.2, 11.3], [rs + .15, 12.65], [rs + .15, 17.1 - rc - .3], [rs + .15 + rc + .3, 17.1], [rs + .15 + rc + .3, 30], [0, 30]]);
}
// ================= B6 ручка: гайка M6 вкладається згори, дно 3 мм
module knob() difference() {
  ext_ch(13, 0.8, 1.2) difference() { circle(r = 13, $fn = 96); for (a = [0 : 45 : 359]) rotate(a) translate([16.4, 0]) circle(r = 4.8, $fn = 48); }
  translate([0, 0, -1]) cylinder(d = bolt, h = 30, $fn = 40);
  translate([0, 0, 3]) cylinder(d = hexw / cos(30), h = 20, $fn = 6); translate([0, 0, 12.2]) cylinder(d1 = hexw / cos(30), d2 = hexw / cos(30) + 1.8, h = .9, $fn = 6);
}
module at_clamps() { translate([xa, yt + hb, zt]) rotate([90, 0, 0]) children(); translate([xa, yt - hb, zt]) rotate([-90, 0, 0]) children(); }   // нижній і верхній (за yaw = 0)
module turned() translate([xa, yt, zt]) rotate([0, yaw, 0]) translate([-xa, -yt, -zt]) children();                                         // усе, що обертається навколо болта
module cased() turned() translate([xa, yt, zt]) rotate([tilt, 0, 0]) translate([-xs, -yt, -zt]) children();                                 // корпус: іще й нахил
module at_knob() translate([xa, yt - hb - 1.6, zt]) rotate([90, 0, 0]) children();
module m6() { translate([xa, yt + hb + sh_h, zt]) rotate([90, 0, 0]) { cylinder(d = 6, h = 45); rotate([180, 0, 0]) rotate(30) cylinder(d = 10 / cos(30), h = 4, $fn = 6); } at_knob() { translate([0, 0, 3]) cylinder(d = 10 / cos(30), h = 5, $fn = 6); translate([0, 0, -1.6]) cylinder(d = 12, h = 1.59); } }

module test_plate() color("#33363b") linear_extrude(1.2) difference() { intersection() { flange2d(); translate([-60, -60]) square([70, 200]); } qpos(0) circle(d = q_clear); qslot(q_clear); }   // B3: спершу шаблон — приміряти до стійки клітки, потім — прокладка між кришкою і стійкою

// ================= умовна плата для перевірок (справжні габарити деталей)
module bx(x0, x1, y0, y1, z0, z1) translate([x0, y0, z0]) cube([x1 - x0, y1 - y0, z1 - z0]);
module board_stub() {
  difference() { translate([L / 2, W / 2, zp]) linear_extrude(pcb) rrect([L, W], 3.5); for (h = hole) translate([h[0], h[1], 0]) cylinder(h = 40, d = 3.2); }
  bx(8.4, 77.6, 0, 50, zp - 2.8, zp); bx(8.6, 77.4, .2, 49.8, zp - glass, zp - 2.8);
  bx(.3, 25.8, 16.7, 34.7, zb, zb + 3.2); bx(13.6, 22.9, .5, 5.5, zb, zb + 3.4); bx(29.8, 39.1, .5, 5.5, zb, zb + 3.4);
  bx(45.8, 53.5, .8, 4.9, zb, zb + 5.09); bx(47.2, 55.3, 44, 49.5, zb, zb + 3.4); bx(58.45, 66.1, 42.7, 47.9, zb, zb + 3.4); bx(27.8, 43.8, 32.2, 47.5, zb, zb + 1.85);
  bx(42.9, 48.4, 22.5, 27.6, zb, zb + 1.6); bx(47.1, 52.2, 10.7, 16.8, zb, zb + 1.75); bx(56.2, 62.4, 19.3, 29.2, zb, zb + 1.75); bx(60.8, 66.7, 5.9, 10.8, zb, zb + 1.75);
  bx(78.8, 86.37, 20.53, 29.47, zb, zb + 3.25); for (y = [13.43, 36.57]) translate([82.74, y, zb]) cylinder(h = 2.5, d = 3.4);
  bx(13.9, 22.6, -3, .5, zb + .2, zb + 3.2); bx(30.1, 38.8, -3, .5, zb + .2, zb + 3.2);   // вилки P4, P3
}
module usb_plug() translate([86.6, 25, usb[1]]) rotate([90, 0, 90]) linear_extrude(24) rrect([12.2, 6.5], 2);
module radio_stub() { bx(nx, nx + nr[1], ny - .5, ny + .5, bz - .4 + .15, bz - .4 + .15 + nr[0]); bx(nx + 1, nx + 12.5, ny + .5, ny + 2.4, bz + 2.4, zl - 2.4); }
module q_screws(p = 40.53) for (d = [0, p]) qpos(d) { translate([0, 0, zf - 1.6]) cylinder(h = 1.59, d = 12); translate([0, 0, zf - 1.6 - 3.8]) cylinder(h = 3.8, d = 11.4); translate([0, 0, zf - 1.6]) cylinder(h = 12.7, d = 6.35); }
module screws() for (h = hole) translate([h[0], h[1], zo - 16]) { cylinder(h = 16, d = 3); translate([0, 0, 16 - 1.7]) cylinder(h = 1.7, d1 = 3, d2 = 6); }
// місце, де відчиняються дверцята карт і виймаються картки (осі клітки: X 105…138, Y −60…−28,5, Z −38…+21; Y = x − 4,7; X = 137 − z; Z = 2,6 − y)
module door_zone() bx(-55.3, -23.8, -18.4, 40.6, -1, 32);
module rig_zone() translate([0, 60, 0]) rotate([90, 0, 0]) linear_extrude(85) polygon([for (p = [[-60, 119.4], [-1, 119.4], [-1, 107.5], [6, 106], [11, 103], [16, 98], [18, 90], [20, 78.5], [160, 78.5], [160, 40], [-60, 40]]) [p[0] + 4.7, 137 - p[1]]]);
module keys() for (h = hole) translate([h[0], h[1], zo + .01]) cylinder(h = 60, d = 6.2);          // викрутка до гвинтів B8 (корпус знято з клітки)
module q_keys() for (d = [0, 40.53]) qpos(d) translate([0, 0, zf - 1.6 - 3.8 - 80]) cylinder(h = 80, d = 6);   // ключ до гвинтів 1/4″ — з боку екрана

module body_c() { color("#1d1f22") body(); color("#f07d00") accent(); }
if (part == "body") body();
if (part == "accent") translate([0, 0, bz]) rotate([180, 0, 0]) accent();
if (part == "accent_") color("#f07d00") accent();
if (part == "lid") translate([0, 0, zo]) rotate([180, 0, 0]) lid();
if (part == "lid_fixed") translate([0, 0, zo]) rotate([180, 0, 0]) lid(true);
if (part == "bracket") translate([0, 0, zo]) rotate([180, 0, 0]) bracket();
if (part == "clamp") clamp();
if (part == "knob") knob();
if (part == "test") test_plate();
if (part == "body_") color("#1d1f22") body();
if (part == "lid_") color("#f07d00") lid();
if (part == "lid_fixed_") color("#f07d00") lid(true);
if (part == "bracket_") color("#f07d00") bracket();
if (part == "clamp_") color("#33363b") clamp();
if (part == "knob_") color("#f07d00") knob();
if (part == "board") board_stub();
module case_all() { body(); lid(); board_stub(); radio_stub(); usb_plug(); }
if (part == "assembly") { cased() { body_c(); color("#f07d00") lid(); color("#ff9900") board_stub(); color("#222") radio_stub(); color("#aaa") screws(); } color("#f07d00") bracket(); color("#33363b") turned() at_clamps() clamp(); color("#f07d00") at_knob() knob(); color("#aaa") { m6(); q_screws(40.53); } }
if (part == "explode") { body_c(); translate([0, 0, 25]) { color("#ff9900") board_stub(); color("#222") radio_stub(); } translate([0, 0, 55]) color("#f07d00") lid(); }
if (part == "check") {
  if (chk == 1) intersection() { body(); board_stub(); }
  if (chk == 2) intersection() { lid(); board_stub(); }
  if (chk == 3) intersection() { body(); lid(); }
  if (chk == 4) intersection() { union() { cased() case_all(); translate([0, 0, -.01]) bracket(); turned() at_clamps() clamp(); at_knob() knob(); } union() { door_zone(); rig_zone(); } }        // з кутами yaw, tilt
  if (chk == 5) intersection() { union() { body(); lid(); } radio_stub(); }
  if (chk == 6) intersection() { union() { body(); lid(); board_stub(); } usb_plug(); }
  if (chk == 7) intersection() { union() { bracket(); turned() at_clamps() clamp(); at_knob() knob(); cased() case_all(); } q_screws(40.53); }     // гвинти 1/4″ не заважають обертанню (yaw, tilt)
  if (chk == 8) intersection() { board_stub(); radio_stub(); }
  if (chk == 9) intersection() { union() { lid(); board_stub(); } union() { screws(); keys(); } }
  if (chk == 10) intersection() { turned() at_clamps() clamp(); cased() lid(); }                                                                       // шийка в затискачах: лише зазори
  if (chk == 11) intersection() { turned() at_clamps() translate([0, 0, .01]) clamp(); union() { bracket(); at_knob() knob(); m6(); } }
  if (chk == 12) intersection() { cased() case_all(); union() { bracket(); at_knob() knob(); m6(); } }
  if (chk == 13) intersection() { union() { bracket(); at_knob() knob(); } m6(); }
  if (chk == 14) intersection() { union() { bracket(); at_knob() knob(); turned() at_clamps() clamp(); } q_keys(); }                                   // ключ до гвинтів 1/4″
  if (chk == 15) intersection() { lid(true); union() { board_stub(); body(); q_screws(); q_screws(30.4); q_keys(); } }                                 // варіант без повороту
  if (chk == 16) intersection() { translate([0, 0, .005]) accent(); union() { difference() { body(); crush(); } board_stub(); radio_stub(); lid(); } }   // вставка: лише натискні ребра
  if (chk == 17) intersection() { translate([0, 0, .005]) accent(); body(); }                                                                                   // натиск ребер (не порожньо)
}
