// Кейс для зберігання комплекту FZ-1 і моста: три лотки в стовпчик, кришка, ручка.
// Друк: кожна деталь одним кольором, без підтримок. Лотки й кришка — дном на стіл, решта — як віддає part=.
// Стик: лоток ставлять зі зсувом +14…18 мм праворуч і зсувають ліворуч до упору — зуби дна заходять під лапи
// нижнього борта, помаранчева засувка клацає за стовпчик. Відкрити: натиснути засувку до корпуса й зсунути праворуч.
font_b = "Liberation Sans:style=Bold";
part = "asm"; sh = 0; press = 0;
W = 162; D = 148; R = 14; t = 2.0; fl = 1.6;      // корпус зовні, стінка, дно
Wi = W - 2 * t; Di = D - 2 * t; Ri = R - t;
H1 = 80; H2 = 67; H3 = 51; HL = 13;               // крок лотків і товщина кришки
tw = 3.0; tv = 1.2; tl = 12;                      // зуб: виліт, вертикальна кромка, довжина (вище — 45°)
cu = 0.4; cn = 0.4; ct = 3.0; co = tw + cu + ct;  // лапа: зазор убік, по нормалі до 45°, товщина; виліт полиці
FX = [-60, -27, 60]; RX = [-60, -20, 20, 60];     // зуби й лапи: спереду (у проміжку — засувка), ззаду
fd = 0.6; fp = 4; tf = 1.62;                      // рифлення стінок: глибина, крок; товщина хвилі — рівно чотири лінії
// засувка (u — від стінки назовні, zz — від площини стику)
au = 4.4; at = 2.0; ax0 = -4.5; ax1 = 19.5;       // пружина: внутрішня грань, товщина, від … до
pu = 4.2; pz = 3.5;                               // стовпчик: внутрішня грань, висота
lz = 4.0; lh = 10;                                // низ пружини, верх засувки
rx0 = 20.5; rx1 = 30.5; ru = 1.6;                 // корінь: від … до, внутрішня грань

module rr(w, d, r) offset(r = r, $fn = 96) square([w - 2 * r, d - 2 * r], center = true);
module on(s) { if (s > 0) translate([0, D / 2, 0]) children(); else mirror([0, 1, 0]) translate([0, D / 2, 0]) children(); }
module ext(x0, x1) translate([x0, 0, 0]) rotate([90, 0, 90]) linear_extrude(x1 - x0) children();   // профіль (u, z) уздовж x

// контур із рифленням: точки вздовж периметра, хвиля — всередину
LX = W - 2 * R; LY = D - 2 * R; Q = PI * R / 2; PER = 2 * (LX + LY) + 4 * Q;
NF = 4 * round(PER / fp / 4); PP = 8; NPT = NF * PP;
function rp(s) = let(a = s % PER)                 // точка й нормаль на відстані s від середини переднього борта (−y), проти год. стрілки
  a < LX / 2 ? [[a, -D / 2], [0, -1]] : a < LX / 2 + Q ? let(f = (a - LX / 2) / Q * 90 - 90) [[LX / 2 + R * cos(f), -LY / 2 + R * sin(f)], [cos(f), sin(f)]] :
  a < LX / 2 + Q + LY ? [[W / 2, -LY / 2 + a - LX / 2 - Q], [1, 0]] : a < LX / 2 + 2 * Q + LY ? let(f = (a - LX / 2 - Q - LY) / Q * 90) [[LX / 2 + R * cos(f), LY / 2 + R * sin(f)], [cos(f), sin(f)]] :
  a < 1.5 * LX + 2 * Q + LY ? [[LX / 2 - (a - LX / 2 - 2 * Q - LY), D / 2], [0, 1]] : a < 1.5 * LX + 3 * Q + LY ? let(f = 90 + (a - 1.5 * LX - 2 * Q - LY) / Q * 90) [[-LX / 2 + R * cos(f), LY / 2 + R * sin(f)], [cos(f), sin(f)]] :
  a < 1.5 * LX + 3 * Q + 2 * LY ? [[-W / 2, LY / 2 - (a - 1.5 * LX - 3 * Q - LY)], [-1, 0]] : a < 1.5 * LX + 4 * Q + 2 * LY ? let(f = 180 + (a - 1.5 * LX - 3 * Q - 2 * LY) / Q * 90) [[-LX / 2 + R * cos(f), -LY / 2 + R * sin(f)], [cos(f), sin(f)]] :
  [[-LX / 2 + (a - 1.5 * LX - 4 * Q - 2 * LY), -D / 2], [0, -1]];
RP = [for (i = [0 : NPT - 1]) rp(i * PER / NPT)];
module fluted(d) polygon([for (i = [0 : NPT - 1]) let(p = RP[i], w = d * (1 - abs(sin(180 * (i % PP) / PP)))) p[0] - p[1] * w]);
module skin(h, z0, z1) {                          // зовнішня форма: гладка знизу й зверху, рифлена між z0 і z1
  hull() { linear_extrude(0.01) rr(W - 1.2, D - 1.2, R - 0.6); translate([0, 0, 0.6]) linear_extrude(0.01) rr(W, D, R); }
  if (z1 <= z0) translate([0, 0, 0.6]) linear_extrude(h - 0.6) rr(W, D, R);
  else {
    translate([0, 0, 0.6]) linear_extrude(z0 - 0.6) rr(W, D, R);
    translate([0, 0, z0 - 0.01]) linear_extrude(z1 - z0 + 0.02) fluted(fd);
    for (k = [0 : 2]) translate([0, 0, z1 + k * 0.4]) linear_extrude(0.41) fluted(fd * (3 - k) / 4);
    translate([0, 0, z1 + 1.2]) linear_extrude(h - z1 - 1.2) rr(W, D, R);
  }
}
module cavity(h, zc = 0, ph = 0) {                // порожнина лотка: скіс 2 мм у кутку дно — стінка; за рифленням стінка всюди однакової товщини
  z0 = 13; z1 = h - 13;
  hull() { translate([0, 0, fl]) linear_extrude(0.01) rr(Wi - 4, Di - 4, Ri - 2); translate([0, 0, fl + 2]) linear_extrude(0.01) rr(Wi, Di, Ri); }
  translate([0, 0, fl + 2]) linear_extrude(z0 - fl - 2) rr(Wi, Di, Ri);
  translate([0, 0, z0 - 0.01]) linear_extrude(zc - ph / 2 - z0 + 0.02) wave(1, tf);
  translate([0, 0, zc - ph / 2]) linear_extrude(ph + 0.01) { difference() { wave(1, tf); translate([-68, -D / 2]) square([136, 4]); } intersection() { rr(Wi, Di, Ri); translate([-68.01, -D / 2]) square([136.02, 4.01]); } }   // за планкою з написом — гладко
  translate([0, 0, zc + ph / 2]) linear_extrude(z1 - zc - ph / 2 + 0.01) wave(1, tf);
  for (k = [0 : 2]) translate([0, 0, z1 + k * 0.4]) linear_extrude(0.41) wave((3 - k) / 4, tf + (t - tf) * (k + 1) / 4);
  translate([0, 0, z1 + 1.2]) linear_extrude(h) rr(Wi, Di, Ri);
}
module wave(k, w) offset(r = -w, $fn = 32) fluted(fd * k);
// ---- низ «верхньої» деталі: зуби й гніздо засувки
module tooth(x) { hull() { ext(x - tl / 2 + 2.5, x + tl / 2) polygon([[-0.5, 0], [tw - 0.4, 0], [tw, 0.4], [tw, tv], [0, tv + tw], [-0.5, tv + tw]]);
    ext(x - tl / 2, x - tl / 2 + 0.01) polygon([[-0.5, 0], [tw - 1.0, 0], [tw - 0.6, 0.4], [tw - 0.6, 0.6], [0, tw], [-0.5, tw]]); } }
module teeth() { on(-1) for (x = FX) tooth(x); on(1) for (x = RX) tooth(x); }
bu = au + at + 0.25 + 1.8;                        // виліт гнізда
module boss() on(-1) difference() {
  hull() { translate([rx0 - 2.2, -0.5, 0]) cube([rx1 - rx0 + 4.4, bu + 0.5 - 1.2, 11.6]); translate([rx0 - 1.0, -0.5, 0]) cube([rx1 - rx0 + 2.0, bu + 0.5, 11.6]); }
}
module boss_cut() on(-1) {
  translate([rx0 - 0.2, ru - 0.2, -1]) cube([rx1 - rx0 + 0.4, au + at - ru + 0.4, lh + 1.3]);       // корінь
  translate([rx0 - 3, au - 0.3, -1]) cube([4, at + 0.6, lh + 1.3]);                                  // вихід пружини
  for (x = [rx0 - 0.2, rx1 + 0.2]) translate([x, ru - 0.2, 7.4]) rotate([-90, 0, 0]) cylinder(d = 0.8, h = au + at - ru + 0.4, $fn = 4);     // канавка для гребеня засувки
  hull() { translate([rx0 - 0.7, ru - 0.7, -0.01]) cube([rx1 - rx0 + 1.4, au + at - ru + 1.4, 0.01]); translate([rx0 - 0.2, ru - 0.2, 0.5]) cube([rx1 - rx0 + 0.4, au + at - ru + 0.4, 0.01]); }
}
// ---- борт «нижньої» деталі: полиця, лапи, стовпчик (z = 0 — площина стику)
module shelf(x0, x1, w = co) { ext(x0, x1) polygon([[-0.5, -w - 1.45], [0, -w - 1.45], [w, -1.45], [w, -0.25], [-0.5, -0.25]]); }
module shelf_ends(x0, x1, w = co) for (k = [0, 1]) hull() { translate([k ? x1 : x0, 0, 0]) ext(-0.01, 0.01) polygon([[-0.5, -w - 1.45], [0, -w - 1.45], [w, -1.45], [w, -0.25], [-0.5, -0.25]]);
    translate([k ? x1 + w * 0.8 : x0 - w * 0.8, 0, 0]) ext(-0.01, 0.01) polygon([[-0.5, -1.9], [0, -1.9], [0.01, -0.25], [-0.5, -0.25]]); }
kz = tv + tw + cn * sqrt(2);                      // пряма лапи: u + z = kz
module claw(x) {
  ext(x - tl / 2 - 0.3, x + tl / 2 + 0.3) polygon([[tw + cu, -0.4], [tw + cu, kz - tw - cu], [0.5, kz - 0.5], [0.5, 5.0], [1.3, 5.8], [co - 1, 5.8], [co, 4.8], [co, -0.5]]);
  ext(x - tl / 2 - 2.3, x - tl / 2 - 0.29) polygon([[0.3, -0.4], [0.3, 5.0], [1.3, 5.8], [co - 1, 5.8], [co, 4.8], [co, -0.5]]);
}
module post() {
  translate([0, 0, -0.4]) linear_extrude(pz + 0.4) polygon([[ax0 + 0.4, pu], [ax0 + 2.6, pu], [ax0 + 5, pu + 2.4], [ax0 + 5, 8.2], [ax0 + 0.4, 8.2]]);
  shelf(ax0 - 1.4, ax0 + 6.8, 8.2);
}
module rim() {
  for (s = [-1, 1]) on(s) { shelf(-67, 67); shelf_ends(-67, 67); }
  on(-1) { for (x = FX) claw(x); post(); }
  on(1) for (x = RX) claw(x);
}
// ---- засувка: як стоїть (z від площини стику); друк — догори дном
module latch() on(-1) {
  translate([0, 0, lz]) linear_extrude(lh - lz) {
    translate([ax0 - 1, au]) square([ax1 - ax0 + 3, at]);                                             // пружина
    polygon([[ax0 - 14, au + 0.4], [ax0 - 13, au - 0.4], [ax0, au - 0.4], [ax0 + 1.6, au], [ax0 + 1.6, au + at], [ax0 - 14, au + at]]);
    for (k = [0 : 4]) translate([ax0 - 11.5 + 2.2 * k, au + at]) circle(d = 1.3, $fn = 24);          // рубчик під палець
    translate([rx0 - 0.5, au]) polygon([[0.5, 0], [-1.8, 0], [0.5, -1.4]]);                            // галтель біля кореня (у прорізі)
  }
  translate([0, 0, 0.4]) linear_extrude(lz - 0.39) polygon([[ax0, au - 0.5], [ax0, au + at], [ax0 - 1.9, au + at], [ax0 - 4.6, au - 0.5]]);   // зуб
  translate([rx0, ru, 0.1]) cube([rx1 - rx0, au + at - ru, lh - 0.1]);
  for (x = [rx0 + 2, rx1 - 2]) translate([x, ru, 0.8]) cylinder(d = 0.9, h = lh - 0.8, $fn = 16);       // смужки натягу
  for (x = [rx0, rx1]) translate([x, ru + 0.8, 7.4]) rotate([-90, 0, 0]) cylinder(d = 0.6, h = au + at - ru - 1.6, $fn = 4);        // гребінь: клацає в канавку гнізда
}
// ==== ЧАСТИНА 2: лотки, кришка, ручка ====
hs = [H1, H2, H3, HL];
module lbl(n, a, b, zc, h) translate([0, -D / 2 + 0.6, zc]) rotate([90, 0, 0]) linear_extrude(2) {     // напис на гладкій планці: номер, українською, англійською
  translate([-43, 1.7]) text(a, size = 5.7, font = font_b, valign = "bottom");
  translate([-43, -1.7]) text(b, size = 4.5, font = font_b, valign = "top");
}
module num(n, zc, h) for (k = [0 : 2]) translate([0, -D / 2 + 0.2 * (k + 1), zc]) rotate([90, 0, 0]) linear_extrude(0.21 + 2 * (k == 0 ? 1 : 0)) offset(delta = -0.2 * k) translate([-62, 0]) text(n, size = h - 8, font = font_b, valign = "center");
module lbl_pad(zc, h) on(-1) translate([-68, -1.2, zc - h / 2]) cube([136, 1.2, h]);
module shell(h, top = true, first = false, pad = 0, zc = 0) {   // зовнішня форма лотка без порожнини
  skin(h, 13, h - 13);
  if (pad > 0) lbl_pad(zc, pad);
  if (!first) { teeth(); boss(); }
  if (top) translate([0, 0, h]) rim();
}
module plate(x0, x1, y0, y1, h, z0 = fl - 0.3) translate([x0, y0, z0]) cube([x1 - x0, y1 - y0, h - z0]);
module inside(h) intersection() { translate([0, 0, 0.2]) linear_extrude(h) rr(W - 1.2, D - 1.2, R - 0.6); children(); }

// ---- лоток 1: планка з кронштейнами й моторами (координати планки: y − yr, z + zr)
yr = 40.6; zr = 75 + fl + 7.0;
module nest1() {
  z0 = zr - 75;                                    // низ планки над дном лотка
  for (s = [-1, 1]) {
    translate([s > 0 ? 31 : -46, -8 - yr, fl - 0.3]) cube([15, 13, z0 - fl + 0.3]);                  // подушка під опорою фланця
    gx = 57.1;                                     // напрямна край фланця: пластина + ребро до стінки
    translate([s > 0 ? gx : -gx - 2, -9 - yr, fl - 0.3]) cube([2, 14, 24 + z0 - fl]);
    translate([s > 0 ? gx : -W / 2 + 1, -4.5 - yr, fl - 0.3]) cube([W / 2 - 1 - gx, 2, 24 + z0 - fl]);
    for (x = [34, 51]) translate([s * x - 1, -D / 2 + 1, fl - 0.3]) cube([2, D / 2 - 1 - yr - 23.2, zr - 47 - fl]);     // упор заду опори
    translate([s > 0 ? 15.6 : -17.8, 103.5 - yr, fl - 0.3]) cube([2.2, 9, z0 + 9 - fl]);              // бік бруска спереду
  }
  translate([-12.5, 97 - yr, fl - 0.3]) cube([25, 12, z0 - fl + 0.3]);                                // подушка під кінцем бруска
  translate([-10, 110.7 - yr, fl - 0.3]) cube([20, D / 2 - 1 - 110.7 + yr, z0 + 9 - fl]);            // упор торця бруска
}
// ---- лоток 2: блок керування з хомутом на боці, міст на ребрі, живлення 12 В
cx = -28.6; cy = -22.4; cz = fl + 8 + 27.4;            // блок: x + cx, y = cy − z, z = cz + y
by0 = 51.0;                                        // передня грань гнізда моста
module nest2() {
  hd = 42; w = 1.64;
  plate(28.6, 28.6 + w, -D / 2 + 1, by0 - 0.6, 50);                                                   // перегородка: блок | живлення
  translate([20.9, cy - 16.4, fl - 0.3]) cube([8, 1.8, 18]);                                          // упор правого торця блока (нижче роз'ємів)
  for (x = [cx - 32, cx + 30]) plate(x, x + 2, cy - 31.8, cy + 0.7, cz - 27.4);                         // ложе: блок лежить на боці, на двох ребрах
  for (x = [cx - 37, cx + 36]) plate(x, x + 2, -D / 2 + 1, cy - 31.6, 40);                            // упор лицьової панелі: повз екран і ручку
  for (x = [cx - 27.9 - w, cx + 27.9]) plate(x, x + w, cy + 0.6, cy + 52.4 + w, hd);                  // боки хомута = упор дна блока
  plate(cx - 27.9 - w, cx + 27.9 + w, cy + 52.4, cy + 52.4 + w, hd);                                  // упор спинки хомута
  plate(-W / 2 + 1, W / 2 - 1, by0 - 0.6 - w, by0 - 0.6, hd);                                         // передня стінка гнізда моста
  for (x = [-44, 44]) plate(x - 0.9, x + 0.9, by0 - 0.7, by0, hd - 2);                      // ребра: міст не торкається екраном
  for (x = [-64.6, 64.6]) translate([x - 0.8, by0 - 0.6, fl - 0.3]) cube([1.6, D / 2 - 1 - by0 + 0.6, 26]);   // торці моста
}
// ---- лоток 3: кільця на стійці, кабелі, ключі
px = -W / 2 + t + 52; py = D / 2 - t - 52;          // нижнє кільце минає скіс біля дна
module nest3() {
  zs = fl + 36; zt = H3 - 1.2; w = 1.64;
  translate([px, py, 0]) rotate_extrude($fn = 128) {
    polygon([[34.5 - w, fl - 0.3], [34.5, fl - 0.3], [34.5, zs - 0.6], [33.9, zs], [27.2, zs], [27.2, zt - 1.2], [26.0, zt], [27.2 - w, zt], [27.2 - w, zs - 1.5], [34.5 - w, zs - 1.5 - 7.3]]);
  }
  xd = px + 50.8; yd = py - 50.8;
  plate(xd, xd + w, -D / 2 + 1, D / 2 - 1, 40);
  plate(-W / 2 + 1, xd + 0.1, yd - w, yd, 34);
  plate(xd + w - 0.1, W / 2 - 1, -14 - w, -14, 40);
  plate(-3.5, -3.5 + w, -D / 2 + 1, yd, 34);
}
module tray(i) {
  h = hs[i - 1]; zc = i == 1 ? 40 : i == 2 ? 36 : 26.5; ph = 25;
  nm = [["1", "МОТОРИ НА ПЛАНЦІ", "MOTORS ON THE RAIL"], ["2", "БЛОК КЕРУВАННЯ · МІСТ", "CONTROL BOX · BRIDGE"], ["3", "КІЛЬЦЯ · КАБЕЛІ · КЛЮЧІ", "RINGS · CABLES · TOOLS"]][i - 1];
  difference() {
    shell(h, true, i == 1, ph, zc);
    cavity(h, zc, ph);
    if (i > 1) boss_cut();
    lbl(nm[0], nm[1], nm[2], zc, ph); num(nm[0], zc, ph);
  }
  inside(h) { if (i == 1) nest1(); if (i == 2) nest2(); if (i == 3) nest3(); }
}
// ---- ручка (плазом, вісь отвору — x), осі, кришка
hx = 58; hw = 12; ht = 10; hl = 56; er = 5.0; az = 7.2; pd = 5.6;      // плече: центр, ширина, товщина; довжина від осі; радіус вушка; висота осі; Ø осі
module h2d(o = 0) offset(delta = o) difference() {          // контур у плані: вісь y = 0, хват — у −y
  union() { hull() for (s = [-1, 1]) translate([s * (hx + hw / 2 - 12), -hl + 12]) circle(r = 12, $fn = 64); translate([-hx - hw / 2, -hl + 12]) square([2 * hx + hw, hl - 12 + er]); }
  hull() { for (s = [-1, 1]) translate([s * (hx - hw / 2 - 5), -hl + hw + 5]) circle(r = 5, $fn = 48); translate([-hx + hw / 2, er + 1]) square([2 * hx - hw, 1]); }
}
module handle() difference() {                              // z = 0…ht; вісь отворів — z = ht / 2
  union() {
    hull0(1.6) h2d();
  }
  for (s = [-1, 1]) translate([s * hx, 0, ht / 2]) {
    rotate([0, 90, 0]) cylinder(d = pd + 0.6, h = hw + 2, center = true, $fn = 48);
    rotate([0, 90, 0]) difference() { translate([-ht, 0, -hw]) cube([2 * ht, ht, 2 * hw]); cylinder(r = er, h = 3 * hw, center = true, $fn = 64); }   // вушко кругле
  }
}
module hull0(c) {                                           // плоска деталь із фасками c знизу й зверху (сходинки по 0,2)
  n = round(c / 0.2);
  for (i = [0 : n - 1]) { translate([0, 0, i * 0.2]) linear_extrude(0.21) offset(delta = -(c - i * 0.2)) children(); translate([0, 0, ht - (i + 1) * 0.2]) linear_extrude(0.2) offset(delta = -(c - i * 0.2)) children(); }
  translate([0, 0, c - 0.01]) linear_extrude(ht - 2 * c + 0.02) children();
}
pl = W / 2 - 43.2; rb = 3.45; ps = 1.7;                        // довжина осі до зачепа; радіус зачепа; проріз
module pin() difference() {                                 // уздовж x: зовнішній торець x = 0, зачеп — у бік +x; лежить на лисці
  union() {
    rotate([0, 90, 0]) translate([0, 0, 0.3]) cylinder(d = pd, h = pl + 4.2, $fn = 48);
    rotate([0, 90, 0]) translate([0, 0, pl]) { translate([0, 0, 0.05]) cylinder(r1 = pd / 2, r2 = rb, h = 0.35, $fn = 48); translate([0, 0, 0.4]) cylinder(r = rb, h = 0.9, $fn = 48); translate([0, 0, 1.29]) cylinder(r1 = rb, r2 = 1.9, h = 3.2, $fn = 48); }
  }
  translate([-1, -2 * pd, -pd - 2.3]) cube([pl + 9, 4 * pd, pd]);
  translate([pl - 14.6, -2 * pd, 2.3]) cube([23, 4 * pd, pd]);                                                // зачеп зрізано й зверху
  translate([pl - 13, -ps / 2, -pd]) cube([20, ps, 2 * pd]);
  translate([pl - 13, 0, 0]) cylinder(d = 2.4, h = 2 * pd, center = true, $fn = 24);
}
module lid() difference() {
  union() {
    hull() { linear_extrude(0.01) rr(W - 1.2, D - 1.2, R - 0.6); translate([0, 0, 0.6]) linear_extrude(HL - 0.6 - 2) rr(W, D, R); translate([0, 0, HL - 0.9]) linear_extrude(0.01) rr(W - 1.4, D - 1.4, R - 0.7); translate([0, 0, HL - 0.01]) linear_extrude(0.01) rr(W - 5, D - 5, R - 2.5); }
    teeth(); boss();
  }
  boss_cut();
  translate([0, 0, az - ht / 2 - 0.4]) linear_extrude(HL) h2d(0.6);                                    // гніздо складеної ручки
  translate([0, -hl + hw / 2, HL + 13]) scale([1.6, 1.25, 1]) sphere(r = 20, $fn = 96);                   // виїмка під пальці
  for (s = [-1, 1]) {
    translate([s * (W / 2 + 1), 0, az]) rotate([0, -s * 90, 0]) cylinder(d = pd + 0.4, h = W / 2 - 40, $fn = 48);
    translate([s * 40.6 - 2.9, -5.2, az - 4.4]) cube([5.8, 10.4, HL]);                                     // віконце зачепа осі
  }
  translate([0, 33, HL - 0.6]) linear_extrude(1) text("FZ-1 · BMPCC", size = 13, font = font_b, halign = "center", valign = "center");
  translate([0, 15.5, HL - 0.6]) linear_extrude(1) text("ФОКУС І ЗУМ + МІСТ · FOCUS, ZOOM + BRIDGE", size = 4.6, font = font_b, halign = "center", valign = "center");
}
// ---- у зборі
zt = [0, H1, H1 + H2, H1 + H2 + H3];
module handle_at(a = 0) translate([0, 0, az]) rotate([-a, 0, 0]) translate([0, 0, -ht / 2]) handle();
module asm(up = 0, ex = 0) {
  for (i = [1 : 3]) translate([0, 0, zt[i - 1] + ex * (i - 1)]) { color("#33363b") tray(i); if (i > 1) color("#ff7a1a") latch(); }
  translate([0, 0, zt[3] + ex * 3]) { color("#33363b") lid(); color("#ff7a1a") { latch(); handle_at(up); for (s = [0, 1]) mirror([s, 0, 0]) translate([W / 2, 0, az]) mirror([1, 0, 0]) pin(); } }
}
if (part == "asm") asm(0);
if (part == "asm_up") asm(90, 0);
if (part == "exp") asm(90, 45);
if (part == "t1") tray(1);
if (part == "t2") tray(2);
if (part == "t3") tray(3);
if (part == "lid") lid();
if (part == "latch") translate([0, 0, lh]) rotate([180, 0, 0]) latch();
if (part == "handle") handle();
if (part == "pin") translate([0, 0, 2.3]) pin();
if (part == "a_latch") latch();
if (part == "a_handle") handle_at(0);
if (part == "a_handle90") handle_at(90);
if (part == "a_pins") for (s = [0, 1]) mirror([s, 0, 0]) translate([W / 2, 0, az]) mirror([1, 0, 0]) pin();
