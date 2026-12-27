// FZ-1 · подробные модели ПОКУПНЫХ деталей — для реалистичных картинок и сборочных чертежей (render/fz_blender.py).
// Габариты и посадочные размеры — как у макетов в control_box.scad / motor_unit.scad (на них проверены пересечения);
// вид — по фото: модуль Estardyn (за фото), LGT8F328P MiniEVB Type-C, TMC2209 V985, nRF24L01+ mini, MP1584, GX12-4, 28BYJ-48.
// Цвет = материал: свойства (металл, шероховатость, лак) назначает рендер по коду цвета.
part = "motor";      // имя модуля из списка внизу
$fn = 40;

cSteel = "#b4b7bc"; cNickel = "#d0d2d6"; cBrass = "#c9a24b"; cGold = "#e0b050"; cTin = "#cfd2d4"; cCopper = "#b87333"; cBlackOx = "#232428";
cPcbPurple = "#4a1f86"; cPcbBlack = "#121315"; cPcbBlue = "#10437f"; cPcbNavy = "#0d3a66"; cPcbGreen = "#1c6b34"; cFr4 = "#b9a66a";
cChip = "#17181a"; cMark = "#8b8e92"; cSilk = "#f1f2f2"; cHdr = "#1e1f21"; cMotBlue = "#1f62c4"; cCapBlue = "#1c2f6b"; cCapStripe = "#c9cfdc"; cAlu = "#c4c7cb";
cPtc = "#e3b21c"; cRes = "#d8c29a"; cRubber = "#19191a"; cOled = "#0a0a0d"; cFilm = "#17141f"; cFlex = "#a5651e"; cShrink = "#141416"; cWhite = "#eeeeea";
cLabel = "#dfe2e4"; cMlcc = "#b79a74"; cChipR = "#141415"; cInd = "#3a3b3e"; cBeige = "#d9cda4"; cGreenInk = "#1f7a3a"; cRedInk = "#c3241c";
fB = "Liberation Sans:style=Bold"; fR = "Liberation Sans";

module rr(s, r) { offset(r = r) offset(delta = -r) square(s, center = true); }
module bbox(s, ch = 0.2) hull() {           // брусок с фасками, стоит на z = 0, центр по X и Y
  translate([0, 0, ch]) linear_extrude(s[2] - 2 * ch) square([s[0], s[1]], center = true);
  linear_extrude(s[2]) square([s[0] - 2 * ch, s[1] - 2 * ch], center = true); }
module txt(s, size, c = cSilk, h = 0.03, font = fB, ha = "center", va = "center", rot = 0, sp = 1) color(c) rotate(rot) linear_extrude(h) text(s, size = size, font = font, halign = ha, valign = va, spacing = sp);
module thread(d, L, p, n = 20) {            // резьба на вид: эксцентричный виток (шаг p)
  t = 0.27 * p; linear_extrude(height = L, twist = -360 * L / p, slices = max(8, round(L / p * n)), convexity = 4) translate([t / 2, 0]) circle(d = d - t, $fn = 26); }

// ---------------------------------------------------------------- пайка, штыри, SMD
module solder(r = 0.92, h = 0.75) color(cTin) rotate_extrude($fn = 20) polygon([[0, 0], [r, 0], [r * 0.72, h * 0.22], [r * 0.52, h * 0.55], [0.43, h], [0, h]]);
module pin(z0, z1, s = 0.62) color(cGold) translate([-s / 2, -s / 2, z0]) cube([s, s, z1 - z0]);
module pin_tip(z0, z1) color(cTin) hull() { translate([-0.31, -0.31, z0]) cube([0.62, 0.62, z1 - z0 - 0.25]); translate([-0.16, -0.16, z0]) cube([0.32, 0.32, z1 - z0]); }
module hdr_plastic(n, h = 2.5) color(cHdr) for (i = [0 : n - 1]) translate([i * 2.54, 0, 0]) linear_extrude(h) polygon([[-1.27, -0.75], [-0.85, -1.25], [0.85, -1.25], [1.27, -0.75], [1.27, 0.75], [0.85, 1.25], [-0.85, 1.25], [-1.27, 0.75]]);
// линейка штырей модуля: плата модуля сверху (z zp…zp+1,6), пластик под ней, хвосты — вниз сквозь макетку до z0
module hdr_row(n, zp, tp = 1.6, z0 = -5.1) for (i = [0 : n - 1]) translate([i * 2.54, 0, 0]) {
  color(cGold) translate([-0.31, -0.31, z0]) cube([0.62, 0.62, zp - 2.5 - z0]); translate([0, 0, zp + tp]) { solder(); pin_tip(0, 1.25); } }
module smd(L = 1.6, Wd = 0.8, H = 0.5, c = cMlcc) { color(cTin) for (s = [-1, 1]) translate([s * (L / 2 - 0.17), 0, H / 2 + 0.02]) cube([0.36, Wd + 0.02, H + 0.04], center = true); color(c) translate([0, 0, H / 2 + 0.02]) cube([L - 0.7, Wd, H], center = true); }
module smdR(L = 1.6, Wd = 0.8) { smd(L, Wd, 0.42, cChipR); color(cWhite) translate([0, 0, 0.12]) cube([L - 0.72, Wd - 0.02, 0.2], center = true); }
module pads2(L = 2.3, Wd = 1.0) color(cTin) for (s = [-1, 1]) translate([s * (L / 2 - 0.35), 0, 0.015]) cube([0.75, Wd, 0.03], center = true);
module gull(p, z, w = 0.4, out = 1.0, th = 0.2) color(cTin) translate(p) {   // вывод «крыло чайки» вдоль +X
  translate([-0.05, -w / 2, z - th]) cube([out * 0.42, w, th]); hull() { translate([out * 0.32, -w / 2, z - th]) cube([0.12, w, th]); translate([out * 0.5, -w / 2, 0.02]) cube([0.12, w, th]); } translate([out * 0.5, -w / 2, 0.02]) cube([out * 0.5, w, th]); }
module epoxy(L, Wd, H, z0 = 0.1) color(cChip) hull() { translate([0, 0, z0]) linear_extrude(0.01) square([L - 0.2, Wd - 0.2], center = true); translate([0, 0, z0 + (H - z0) * 0.5]) linear_extrude(0.01) square([L, Wd], center = true); translate([0, 0, H - 0.01]) linear_extrude(0.01) square([L - 0.24, Wd - 0.24], center = true); }
module sop(n, L, Wd, H, span, marks = []) {  // n выводов на сторону, вдоль X, шаг 1,27
  epoxy(L, Wd, H); for (i = [0 : n - 1], s = [-1, 1]) translate([(i - (n - 1) / 2) * 1.27, 0, 0]) rotate(s * 90) gull([Wd / 2, 0, 0], H * 0.55, 0.42, (span - Wd) / 2);
  color("#26272a") translate([-L / 2 + 0.75, -Wd / 2 + 0.75, H - 0.005]) cylinder(h = 0.02, d = 0.6); for (k = [0 : len(marks) - 1]) translate([0.2, (len(marks) - 1) * 0.6 - k * 1.2, H]) txt(marks[k], 0.85, cMark, 0.015, fR); }
module lqfp32(marks) { epoxy(7, 7, 1.5); for (r = [0 : 3], i = [0 : 7]) rotate(r * 90) translate([0, (i - 3.5) * 0.8, 0]) gull([3.5, 0, 0], 0.8, 0.34, 1.0, 0.15);
  color("#26272a") translate([-2.7, -2.7, 1.495]) cylinder(h = 0.02, d = 0.8); for (k = [0 : len(marks) - 1]) translate([0, 1.3 - k * 1.3, 1.5]) txt(marks[k], 0.85, cMark, 0.015, fR); }
module sot23(H = 1.1) { epoxy(2.9, 1.6, H); for (x = [-0.95, 0.95]) translate([x, 0, 0]) rotate(-90) gull([0.8, 0, 0], 0.6, 0.4, 0.6, 0.15); rotate(90) gull([0.8, 0, 0], 0.6, 0.4, 0.6, 0.15); }
module sma(txts = "SS34") { epoxy(4.3, 2.6, 2.2); color(cTin) for (s = [-1, 1]) { translate([s * 2.25, 0, 0.55]) cube([0.18, 1.45, 1.1], center = true); translate([s * 2.0, 0, 0.1]) cube([1.1, 1.45, 0.2], center = true); } color(cMark) translate([-1.55, 0, 2.2]) cube([0.4, 2.3, 0.02], center = true); translate([0.35, 0, 2.2]) txt(txts, 0.95, cMark, 0.015); }
module trimpot(d = 3.0) { color(cNickel) bbox([d, d, 1.0], 0.15); color(cWhite) translate([0, 0, 0.9]) cylinder(h = 0.25, d = d * 0.82); color(cNickel) translate([0, 0, 1.0]) difference() { cylinder(h = 0.45, d = d * 0.62); for (a = [0, 90]) rotate(a) translate([0, 0, 0.32]) cube([d * 0.5, 0.36, 0.4], center = true); } }
module tact() {                              // кнопка SMD 3 × 6 × 2,5
  color(cNickel) { bbox([4.7, 2.9, 1.7], 0.15); for (s = [-1, 1]) translate([s * 3.05, 0, 0.12]) cube([2.0, 1.1, 0.24], center = true); } color(cHdr) translate([0, 0, 1.65]) linear_extrude(0.12) rr([3.6, 2.1], 0.4); color(cBeige) translate([0, 0, 1.7]) linear_extrude(0.8) rr([2.9, 1.5], 0.35); }

// ---------------------------------------------------------------- Nano LGT8F328P Type-C: угол платы 0,0 (USB — к −X), низ платы z = 0
nano_a = ["D13", "3V3", "REF", "A0", "A1", "A2", "A3", "A4", "A5", "A6", "A7", "5V", "RST", "GND", "VIN"];
nano_d = ["D12", "D11", "D10", "D9", "D8", "D7", "D6", "D5", "D4", "D3", "D2", "GND", "RST", "RX0", "TX1"];
module usbc() translate([0, 0, 1.63]) {     // розетка: устье к −X, длина 7,35, низ на плате
  color(cNickel) rotate([90, 0, 90]) difference() { linear_extrude(7.35) rr([8.94, 3.26], 1.45); translate([0, 0, -0.1]) linear_extrude(6.2) rr([8.34, 2.6], 1.25); }
  color(cHdr) translate([1.2, -3.2, -0.35]) cube([5.2, 6.4, 0.7]); color(cGold) for (i = [0 : 11]) translate([1.4, -2.75 + i * 0.5 - 0.12, 0.34]) cube([3.6, 0.24, 0.03]);
  color(cNickel) for (x = [1.6, 5.4], s = [-1, 1]) translate([x, s * 4.45, -1.6]) cube([1.2, 0.35, 1.2], center = true); }
module nano() {
  px0 = 3.81; py0 = 8.9 - 7.62; py1 = 8.9 + 7.62;
  color(cPcbPurple) linear_extrude(1.6) difference() { translate([21.6, 8.9]) rr([43.2, 17.8], 0.8); for (i = [0 : 14], y = [py0, py1]) translate([px0 + i * 2.54, y]) circle(d = 1.0, $fn = 14); }
  color(cGold) for (i = [0 : 14], y = [py0, py1]) translate([px0 + i * 2.54, y, 1.6]) cylinder(h = 0.03, d = 1.75, $fn = 18);
  for (i = [0 : 14]) { translate([px0 + i * 2.54, py0 + 1.28, 1.6]) txt(nano_a[i], 0.68, rot = 90, ha = "left"); translate([px0 + i * 2.54, py1 - 1.28, 1.6]) txt(nano_d[i], 0.68, rot = 90, ha = "right"); }
  for (y = [py0, py1]) translate([px0, y, 0]) { translate([0, 0, -2.5]) hdr_plastic(15); hdr_row(15, 0); }
  translate([0, 8.9, 1.6]) {
    translate([-0.9, 0, 0]) usbc(); translate([13.3, 0, 0]) sop(8, 9.9, 3.9, 1.6, 6.0, ["HT42B534", "2316"]); translate([25.2, 0, 0]) rotate(45) lqfp32(["LGT8F328P", "LQFP32"]);
    translate([34.6, 1.9, 0]) { color(cNickel) bbox([3.6, 3.0, 1.2], 0.15); color(cBeige) translate([0, 0, 1.15]) cylinder(h = 0.55, d = 1.7); } translate([34.4, -2.4, 0]) sot23();
    translate([39.3, 2.6, 0]) rotate(90) smd(1.6, 0.8, 0.6, "#e9e5c9"); translate([39.3, -0.2, 0]) rotate(90) smd(1.6, 0.8, 0.6, "#e9e5c9"); translate([39.3, -3.0, 0]) rotate(90) smdR();
    for (p = [[19.5, 3.2, 0], [19.5, -3.2, 0], [30.7, 3.2, 0], [30.7, -3.2, 0], [7.8, 3.2, 90], [7.8, -3.2, 90]]) translate([p[0], p[1], 0]) rotate(p[2]) smd(); translate([41.3, 0.6, 0]) rotate(90) smdR(); translate([37.4, -3.4, 0]) smdR(); } }

// ---------------------------------------------------------------- TMC2209 V985: центр платы 0,0, низ платы z = 0; микросхема — СНИЗУ, сверху — площадка теплоотвода
module tmc() {
  color(cPcbBlack) linear_extrude(1.6) rr([20.32, 15.24], 0.4);
  color(cGold) for (i = [0 : 7], s = [-1, 1]) translate([(i - 3.5) * 2.54, s * 6.35, 1.6]) cylinder(h = 0.03, d = 1.8, $fn = 18);
  color(cGold) translate([-0.6, 0.4, 1.6]) linear_extrude(0.035) difference() { square([9.4, 8.4], center = true); for (x = [-1.4 : 0.7 : 1.4], y = [-1.4 : 0.7 : 1.4]) translate([x, y]) circle(d = 0.28, $fn = 10); }
  color(cPcbBlack) translate([-0.6, 0.4, 1.6]) for (x = [-1.4 : 0.7 : 1.4], y = [-1.4 : 0.7 : 1.4]) translate([x, y, 0]) cylinder(h = 0.037, d = 0.28, $fn = 10);
  translate([-6.9, 0.9, 1.6]) txt("V985", 1.7, rot = -90); translate([-9.0, 0, 1.6]) txt("TMC2209", 1.25, rot = -90);
  translate([-7.0, 4.75, 1.6]) txt("DIR", 1.0); translate([8.0, 4.75, 1.6]) txt("EN", 1.0); translate([-8.3, -4.75, 1.6]) txt("GND", 1.0); translate([5.0, -4.75, 1.6]) txt("VM", 1.0);
  translate([8.0, -2.9, 1.6]) trimpot(3.2); for (p = [[9.0, 2.9], [6.7, 2.2], [9.0, 0.9]]) translate([p[0], p[1], 1.6]) color(cGold) difference() { cylinder(h = 0.04, d = 1.5, $fn = 20); translate([0, 0, -1]) cylinder(h = 3, d = 0.85, $fn = 14); }
  for (s = [-1, 1]) translate([-3.5 * 2.54, s * 6.35, 0]) { translate([0, 0, -2.5]) hdr_plastic(8); hdr_row(8, 0); }
  mirror([0, 0, 1]) { color(cChip) translate([-0.6, 0.4, 0]) bbox([5, 5, 0.9], 0.05); for (p = [[4, 2], [4, 0.6], [4, -0.8], [-5, 2.6], [-5, 1.2], [-5, -0.2], [2.5, -4], [0.8, -4], [-1, -4]]) translate([p[0], p[1], 0]) smd(); } }

// ---------------------------------------------------------------- MP1584: угол платы 0,0, 22 × 17, низ z = 0 (вход — левый край, выход — правый)
module mp1584() {
  color(cPcbGreen) linear_extrude(1.6) translate([11, 8.5]) rr([22, 17], 0.3); translate([0, 0, 1.6]) {
    for (p = [[1.5, 1.5], [1.5, 15.5], [20.5, 1.5], [20.5, 15.5]]) translate([p[0], p[1], 0]) { color(cTin) translate([-1.2, -1.2, 0]) cube([2.4, 2.4, 0.03]); solder(1.0, 0.7); }
    translate([3.3, 1.5, 0]) txt("IN−", 1.1, ha = "left"); translate([3.3, 15.4, 0]) txt("IN+", 1.1, ha = "left"); translate([18.9, 1.5, 0]) txt("OUT−", 1.1, ha = "right"); translate([18.9, 15.4, 0]) txt("OUT+", 1.1, ha = "right");
    translate([13.2, 8.0, 0]) { color(cInd) hull() { linear_extrude(2.8) rr([6.6, 6.6], 1.4); linear_extrude(3.0) rr([6.0, 6.0], 1.2); } color(cTin) for (s = [-1, 1]) translate([s * 3.25, 0, 0.6]) cube([0.3, 2.4, 1.2], center = true); translate([0, 0, 3.0]) txt("4R7", 1.9, "#a9abae", 0.02); }
    translate([5.6, 7.2, 0]) rotate(90) sop(4, 4.9, 3.9, 1.5, 6.0, ["MP1584", "EN"]); translate([8.2, 13.2, 0]) sma(); translate([18.9, 11.5, 0]) trimpot(3.4); translate([1.7, 8.0, 0]) rotate(90) smd(3.2, 1.6, 1.4); translate([19.6, 6.6, 0]) rotate(90) smd(3.2, 1.6, 1.4);
    for (p = [[5.0, 3.5], [7.0, 3.2], [9.2, 3.2], [16.2, 13.3], [14.0, 13.3]]) translate([p[0], p[1], 0]) rotate(90) smdR(); } }

// ---------------------------------------------------------------- nRF24L01+ mini: плата 12 × 18, угол 0,0, площадки — внизу (y = 0), антенна — вверху, детали +Z, низ z = 0
module nrf24() {
  color(cPcbBlack) linear_extrude(1.0) difference() { square([12, 18]); for (i = [0 : 7]) translate([1.555 + i * 1.27, 0]) circle(d = 0.75, $fn = 14); }
  color(cGold) for (i = [0 : 7]) translate([1.555 + i * 1.27, 0, -0.03]) linear_extrude(1.06) difference() { union() { translate([-0.47, 0]) square([0.94, 1.1]); } circle(d = 0.75, $fn = 14); }
  color(cGold) translate([0, 0, 1.0]) linear_extrude(0.035) { translate([0.45, 12.0]) square([0.55, 5.6]); translate([3.4, 12.0]) square([0.55, 5.6]); translate([0.45, 17.05]) square([3.5, 0.55]); for (k = [0 : 3]) { translate([3.4 + k * 1.95, k % 2 == 0 ? 12.9 : 17.05]) square([2.5, 0.55]); translate([5.35 + k * 1.95, 12.9]) square([0.55, 4.7]); } }
  translate([4.0, 6.0, 1.0]) { color(cChip) bbox([4, 4, 0.85], 0.04); color(cTin) for (r = [0 : 3], i = [-2 : 2]) rotate(r * 90) translate([2.0, i * 0.5, 0.1]) cube([0.12, 0.26, 0.2], center = true); color("#2c2d30") translate([-1.5, 1.5, 0.845]) cylinder(h = 0.02, d = 0.4); translate([0, 0.5, 0.85]) txt("Si24R1", 0.75, cMark, 0.012, fR); translate([0, -0.6, 0.85]) txt("2.4G", 0.7, cMark, 0.012, fR); }
  translate([9.3, 7.0, 1.0]) { color(cNickel) hull() { bbox([2.5, 3.2, 0.7], 0.12); } translate([0, 0, 0.7]) txt("16.000", 0.6, "#55585c", 0.012, fR, rot = 90); }
  for (p = [[7.1, 9.6, 0], [5.2, 9.7, 0], [3.2, 9.8, 0], [1.2, 8.4, 90], [1.2, 6.4, 90], [1.2, 4.4, 90], [7.0, 3.0, 90], [4.6, 2.6, 0], [2.6, 2.6, 0], [9.3, 4.2, 0], [9.2, 10.2, 0], [6.9, 6.2, 90]]) translate([p[0], p[1], 1.0]) rotate(p[2]) smd(1.05, 0.55, 0.45, p[2] == 0 ? cMlcc : cChipR); }

// ---------------------------------------------------------------- модуль Estardyn 1,3" OLED + EC11 + BACK / CONFIRM (по фото): центр платы, верх платы z = 0
module oled(shaft = true) {
  mh = [29.5, 14.5]; e = [21.3, 0]; g = [-10.9, -0.6];
  color(cPcbNavy) translate([0, 0, -1.6]) linear_extrude(1.6) difference() { rr([64.5, 34.5], 2.0); for (sx = [-1, 1], sy = [-1, 1]) translate([sx * mh[0], sy * mh[1]]) circle(d = 3.2); polygon([[-19.6, -17.4], [-17.4, -15.1], [-2.9, -15.1], [-0.7, -17.4]]); for (i = [0 : 8]) translate([-19.9 + i * 2.54, 15.45]) circle(d = 0.9, $fn = 12); }
  color(cTin) for (sx = [-1, 1], sy = [-1, 1], z = [0, -1.64]) translate([sx * mh[0], sy * mh[1], z]) linear_extrude(0.04) difference() { circle(d = 5.6); circle(d = 3.2); }
  // стекло OLED: чёрная подложка, поле с фиолетовым отливом, внизу — кристалл контроллера и шлейф сквозь вырез платы
  color(cHdr) translate([g[0], g[1], 0]) linear_extrude(0.6) square([33.4, 22], center = true); color(cOled) translate([g[0], g[1], 0.6]) bbox([34.5, 23, 1.4], 0.12); color(cFilm) translate([g[0], g[1] + 2.0, 2.0]) linear_extrude(0.12) square([34.1, 18.6], center = true);
  color(cChip) translate([g[0], g[1] - 9.6, 2.0]) linear_extrude(0.1) square([13, 1.6], center = true); color(cFlex) translate([g[0], -13.4, 1.2]) cube([11, 4.4, 0.12], center = true); color(cFlex) hull() { translate([g[0], -15.4, 1.2]) cube([11, 0.5, 0.12], center = true); translate([g[0], -15.9, -0.6]) cube([11, 0.12, 0.5], center = true); } color(cFlex) hull() { translate([g[0], -15.9, -0.8]) cube([11, 0.12, 0.6], center = true); translate([g[0], -15.2, -2.0]) cube([11, 0.4, 0.12], center = true); } color(cFlex) translate([g[0], -13.4, -1.95]) cube([11, 3.6, 0.12], center = true);
  color(cSilk) linear_extrude(0.02) translate([g[0], g[1]]) difference() { square([35.3, 23.8], center = true); square([35.0, 23.5], center = true); }
  // энкодер EC11 (SMD): корпус с лапами, втулка, вал с накаткой и прорезью
  translate([e[0], e[1], 0]) {
    color("#a9a594") { bbox([12, 12, 4.4], 0.35); for (s = [-1, 1]) translate([0, s * 7.0, 0.9]) cube([2.6, 2.6, 1.8], center = true); } color(cHdr) translate([0, 0, 0]) linear_extrude(1.6) square([12.4, 11], center = true);
    color(cTin) { for (sx = [-1, 1], sy = [-1, 1]) translate([sx * 8.0, sy * 5.3, 0.02]) cube([3.2, 2.9, 0.04], center = true); for (y = [2.6, -2.2]) translate([-7.3, y, 0.25]) cube([3.0, 0.9, 0.5], center = true); for (y = [2.8, 0.4, -2.0]) translate([7.3, y, 0.25]) cube([3.0, 0.9, 0.5], center = true); }
    color(cNickel) translate([0, 0, 4.4]) { cylinder(h = 2.1, d = 7.6); translate([0, 0, 2.0]) thread(7, 5.0, 0.75); }
    if (shaft) color(cBeige) translate([0, 0, 9.9]) difference() { union() { cylinder(h = 3.4, d = 5.9); translate([0, 0, 3.0]) linear_extrude(6.6) for (i = [0 : 17]) rotate(i * 20) polygon([[0, -0.6], [2.75, -0.5], [3.0, 0], [2.75, 0.5], [0, 0.6]]); translate([0, 0, 9.5]) cylinder(h = 0.6, d1 = 5.6, d2 = 4.8); } translate([0, 0, 9]) cube([7, 1.0, 9], center = true); } }
  for (b = [[21.2, 12.2, "BACK", 3.0], [21.2, -11.9, "CONFIRM", -3.0]]) translate([b[0], b[1], 0]) { tact(); translate([b[3] < 0 ? -0.4 : -0.2, b[3] * 0.98, 0]) txt(b[2], 1.5); }
  // SMD вокруг экрана
  for (i = [0 : 13]) translate([8.5, 10.6 - i * 1.5, 0]) { if (i % 3 == 1) smdR(1.7, 0.85); else smd(1.7, 0.85, 0.55); } for (i = [0 : 4]) translate([-29.9, 4.2 - i * 1.55, 0]) smd(1.7, 0.85, 0.55);
  translate([11.9, 14.1, 0]) sot23(); for (x = [6.9, 8.6, 15.2, 16.8]) translate([x, 14.4, 0]) rotate(90) smd(1.7, 0.85, 0.6); for (p = [[13.2, 10.8], [13.2, 9.1], [13.2, -10.9], [13.2, -12.4]]) translate([p[0], p[1], 0]) smdR(1.7, 0.85);
  nm = ["CON", "SDA", "SCL", "PSH", "TRA", "TRB", "BAK", "GND", "VCC"]; for (i = [0 : 8]) translate([-19.9 + i * 2.54, 15.45, 0]) { color(cGold) cylinder(h = 0.03, d = 1.75, $fn = 18); solder(0.85, 0.7); translate([0, -1.62, 0]) txt(nm[i], 0.64); }
  color(cSilk) linear_extrude(0.02) translate([-9.74, 15.45]) difference() { square([23.4, 2.6], center = true); square([23.15, 2.35], center = true); }
  translate([-19.9, 15.45, -1.6 - 2.5]) hdr_plastic(9); for (i = [0 : 8]) translate([-19.9 + i * 2.54, 15.45, 0]) pin(-1.6 - 2.5 - 2.0, -1.6); }

// ---------------------------------------------------------------- макетка 73,3 × 34 (28 × 13 отверстий): те же координаты, что в control_box.scad (верх z = 0)
module perfboard() { gx0 = -38.59; gy0 = -15.24; scr = [[0, 12], [26, 12], [26, 0]];
  color(cPcbGreen) translate([0, 0, -1.6]) linear_extrude(1.6) difference() { translate([-43.3, -17]) square([73.3, 34]); for (j = [-1 : 26], k = [0 : 12]) translate([gx0 + j * 2.54, gy0 + k * 2.54]) circle(d = 1.0, $fn = 12); for (p = scr) translate([gx0 + p[0] * 2.54, gy0 + p[1] * 2.54]) circle(d = 3.2, $fn = 28); }
  color(cGold) for (z = [0, -1.63], j = [-1 : 26], k = [0 : 12]) if (len([for (p = scr) if (abs(p[0] - j) < 1 && abs(p[1] - k) < 1) 1]) == 0) translate([gx0 + j * 2.54, gy0 + k * 2.54, z]) linear_extrude(0.03) difference() { circle(d = 1.9, $fn = 18); circle(d = 1.0, $fn = 12); } }

// ---------------------------------------------------------------- выводные детали
module resistor(bands, span) {               // лежит вдоль X от 0 до span, плата z = 0
  zc = 1.2; m = span / 2; color(cRes) translate([m, 0, zc]) rotate([0, 90, 0]) { for (s = [-1, 1]) translate([0, 0, s * 2.35]) scale([1, 1, 0.75]) sphere(d = 2.35, $fn = 28); cylinder(h = 4.6, d = 1.95, center = true, $fn = 28); }
  xs = [-2.35, -1.2, -0.3, 2.3]; ds = [2.4, 2.02, 2.02, 2.4]; for (i = [0 : 3]) color(bands[i]) translate([m + xs[i], 0, zc]) rotate([0, 90, 0]) cylinder(h = 0.55, d = ds[i], center = true, $fn = 28);
  color(cTin) { for (s = [0, 1]) { translate([s == 0 ? 0 : span, 0, 0]) { cylinder(h = zc - 0.4, d = 0.58, $fn = 12); translate([0, 0, -2.6]) cylinder(h = 2.6, d = 0.58, $fn = 12); } } translate([0.4, 0, zc]) rotate([0, 90, 0]) cylinder(h = m - 3.4, d = 0.58, $fn = 12); translate([m + 3, 0, zc]) rotate([0, 90, 0]) cylinder(h = m - 3.4, d = 0.58, $fn = 12); for (s = [0, 1]) translate([s == 0 ? 0.4 : span - 0.4, 0, zc - 0.4]) rotate([90, 0, 0]) rotate(s == 0 ? 90 : 0) rotate_extrude(angle = 90, $fn = 20) translate([0.4, 0]) circle(d = 0.58, $fn = 12); } }
bn = "#6b3a1a"; bk = "#151516"; og = "#e0701a"; yl = "#f2c81a"; vt = "#6a3fa0"; rd = "#c3241c"; gd = "#c79a3a";
module ecap() {                              // 100 мкФ 25 В, Ø6,3 × 11
  color(cCapBlue) { translate([0, 0, 0.5]) cylinder(h = 10.0, d = 6.3); translate([0, 0, 0]) cylinder(h = 0.6, d1 = 5.7, d2 = 6.3); translate([0, 0, 1.6]) cylinder(h = 0.01, d = 6.3); } color(cAlu) { translate([0, 0, 10.3]) cylinder(h = 0.7, d1 = 6.0, d2 = 5.3); } color("#8f9296") for (a = [0, 60, 120]) rotate(a) translate([0, 0, 11.0]) cube([3.6, 0.22, 0.02], center = true);
  color(cCapStripe) intersection() { translate([0, 0, 0.55]) cylinder(h = 9.9, d = 6.36); translate([1.9, -1.15, 0]) cube([4, 2.3, 12]); } color(cCapBlue) for (z = [2.5 : 2.4 : 9]) translate([3.2, 0, z]) cube([0.08, 0.35, 1.0], center = true);
  for (t = [["100µF", 7.2], ["25V", 4.6]]) for (i = [0 : len(t[0]) - 1]) rotate(205 + (i - (len(t[0]) - 1) / 2) * 27) translate([3.14, 0, t[1]]) rotate([90, 0, 90]) txt(t[0][i], 1.7, cCapStripe, 0.03);
  color(cTin) for (s = [-1, 1]) translate([s * 1.27, 0, -2.6]) cylinder(h = 2.7, d = 0.55, $fn = 12); }
module ptc() {                               // MF-R050 лёжа под платой: 9 × 7,4 × 3,2; угол 0,0, верх z = 0; выводы — вправо
  color(cPtc) translate([3.6, 3.7, -1.6]) hull() { for (z = [-1, 1]) translate([0, 0, z * 0.8]) cylinder(h = 0.01, d = 6.8, $fn = 48); cylinder(h = 1.3, d = 7.4, center = true, $fn = 48); } translate([3.6, 3.7, -3.02]) mirror([0, 0, 1]) mirror([1, 0, 0]) txt("R050", 1.7, "#2b2a20", 0.02);
  color(cTin) for (y = [3.7 - 2.54, 3.7 + 2.54]) { hull() { translate([6.3, 3.7 + (y - 3.7) * 0.75, -1.3]) sphere(d = 0.6, $fn = 10); translate([9.4, y, -1.1]) sphere(d = 0.6, $fn = 10); } } }

// ---------------------------------------------------------------- разъёмы
module hexp(af, h, ch = 0.35) intersection() { cylinder(h = h, d = af / cos(30), $fn = 6); hull() { cylinder(h = h, d = af / cos(30) - 2 * ch * 1.7, $fn = 48); translate([0, 0, ch]) cylinder(h = h - 2 * ch, d = af / cos(30) + 0.02, $fn = 48); } }
module gx12_socket(nut = true) {             // ось +Z — наружу; z = 0 — наружная плоскость стенки 2,4 мм
  w = 2.4; color(cNickel) { translate([0, 0, 0.05]) hexp(15, 2, 0.4); translate([0, 0, 2]) difference() { thread(12, 7.0, 1.0, 24); translate([0, 0, -0.1]) cylinder(h = 9, d = 9.6); } translate([0, 0, 8.7]) difference() { cylinder(h = 0.5, d1 = 11.7, d2 = 11.0); translate([0, 0, -0.1]) cylinder(h = 1, d = 9.6); } translate([0, 0, -w - 8]) thread(11.8, 8 + w + 0.1, 1.0, 24); if (nut) translate([0, 0, -w - 2.55]) hexp(14, 2.5); }
  color(cHdr) { difference() { translate([0, 0, 1]) cylinder(h = 5.4, d = 9.5); translate([0, 4.7, 4]) cube([1.6, 1.4, 9], center = true); } translate([0, 0, -w - 11]) cylinder(h = 3.1, d = 9.4); } for (a = [45 : 90 : 315]) rotate(a) translate([2.5, 0, 0]) { color(cGold) { translate([0, 0, 6]) cylinder(h = 2.2, d = 1.0, $fn = 16); translate([0, 0, 8.2]) sphere(d = 1.0, $fn = 14); translate([0, 0, -w - 15.6]) difference() { cylinder(h = 4.8, d = 1.8, $fn = 18); translate([0, 0, -0.1]) cylinder(h = 2.6, d = 1.25, $fn = 14); translate([0.6, -1, -0.1]) cube([1, 2, 2.2]); } } } }
module gx12_nut() color(cNickel) difference() { hexp(14, 2.5); translate([0, 0, -1]) cylinder(h = 5, d = 11.4); }
module knurl(d, h, n = 40, dp = 0.35) difference() { hull() { cylinder(h = h, d = d - 0.9); translate([0, 0, 0.5]) cylinder(h = h - 1, d = d, $fn = 80); } for (i = [0 : n - 1]) rotate(i * 360 / n) for (t = [-1, 1]) translate([d / 2, 0, h / 2]) rotate([t * 38, 0, 0]) rotate(45) cube([dp * 1.6, dp * 1.6, h * 1.7], center = true); }
module gx12_plug() {                         // вилка на гнезде: z = 0 — начало накидной гайки (2,1 мм от стенки), кабель — к +Z
  color(cNickel) { difference() { knurl(15.6, 9.6); translate([0, 0, -1]) cylinder(h = 5, d = 12.2); } translate([0, 0, 9.4]) cylinder(h = 1.2, d = 12.6); translate([0, 0, 10.4]) cylinder(h = 13.6, d = 11.4); translate([0, 0, 24]) cylinder(h = 1.6, d1 = 11.4, d2 = 9.4); difference() { translate([0, 0, 25.4]) cylinder(h = 7.2, d = 9.0); translate([0, 0, 24]) cylinder(h = 10, d = 5.4); for (s = [-1, 1]) translate([s * 5, 0, 30]) cube([4.2, 0.7, 9], center = true); } for (s = [-1, 1]) translate([s * 5.2, 0, 29]) { rotate([90, 0, 0]) cylinder(h = 6.4, d = 3.8, center = true, $fn = 24); translate([-s * 1.4, 0, 0]) cube([3, 6.0, 3.6], center = true); } } color(cSteel) for (s = [-1, 1]) translate([s * 5.2, -3.1, 29]) rotate([90, 0, 0]) difference() { cylinder(h = 1.4, d = 3.4, $fn = 24); translate([0, 0, 1.1]) cube([0.6, 6, 1.2], center = true); } }
module dc_jack(nut = true) {                 // DC-099 5,5 × 2,1, резьба M8; ось +Z — наружу
  w = 2.4; color(cNickel) { translate([0, 0, 0.05]) difference() { hull() { cylinder(h = 1.2, d = 10.6); cylinder(h = 1.6, d = 9.8); } translate([0, 0, 0.3]) cylinder(h = 3, d = 5.7); for (s = [-1, 1]) translate([s * 5.4, 0, 1]) cube([1.4, 1.6, 4], center = true); } translate([0, 0, -w - 9]) thread(8, 9 + w + 0.1, 0.75, 22); if (nut) translate([0, 0, -w - 2.05]) hexp(11, 2.0); } color(cHdr) { translate([0, 0, -5]) difference() { cylinder(h = 6.4, d = 5.8); translate([0, 0, 1]) cylinder(h = 9, d = 5.5); } translate([0, 0, -w - 13.4]) cylinder(h = 4.5, d = 9.2); } color(cBrass) translate([0, 0, -4.8]) { cylinder(h = 5.6, d = 2.0, $fn = 20); translate([0, 0, 5.6]) sphere(d = 2.0, $fn = 18); } color(cTin) for (a = [0, 120, 240]) rotate(a) translate([2.6, 0, -w - 18]) difference() { translate([0, -1.0, 0]) cube([0.5, 2.0, 5]); translate([-1, 0, 1.4]) rotate([0, 90, 0]) cylinder(h = 3, d = 1.0, $fn = 14); } }
module dc_nut() color(cNickel) difference() { hexp(11, 2.0); translate([0, 0, -1]) cylinder(h = 5, d = 7.6); }
module dc_plug() color(cRubber) { cylinder(h = 14, d = 9.4); translate([0, 0, 14]) cylinder(h = 9, d1 = 8.8, d2 = 5.2); for (z = [16 : 1.8 : 22]) translate([0, 0, z]) cylinder(h = 0.8, d = 8.8 - (z - 14) * 0.38); translate([0, 0, 1.5]) for (a = [0 : 20 : 340]) rotate(a) translate([4.7, 0, 0]) cylinder(h = 10, d = 0.7, $fn = 8); }

// ---------------------------------------------------------------- крепёж
module hexhole(af, h) translate([0, 0, -h]) { cylinder(h = h + 0.1, d = af / cos(30), $fn = 6); translate([0, 0, -af * 0.25]) cylinder(h = af * 0.25 + 0.01, d1 = 0.1, d2 = af, $fn = 24); }
module s_button(d, L, dk, k, af, p) color(cBlackOx) { difference() { intersection() { translate([0, 0, 0]) cylinder(h = k, d = dk); translate([0, 0, k - (dk * dk / 4 + k * k) / (2 * k)]) sphere(r = (dk * dk / 4 + k * k) / (2 * k), $fn = 90); } translate([0, 0, k]) hexhole(af, k * 0.62); } translate([0, 0, -L]) thread(d, L + 0.05, p); }   // верх головки +Z, стержень вниз, z = 0 — опорная плоскость
module s_csk(d, L, dk, af, p) color(cBlackOx) { k = (dk - d) / 2; translate([0, 0, -k]) difference() { cylinder(h = k, d1 = d, d2 = dk); translate([0, 0, k]) hexhole(af, k * 0.7); } translate([0, 0, -L]) thread(d, L - k + 0.05, p); }   // z = 0 — верх головки
module s_cap(d, L, dk, k, af, p) color(cBlackOx) { difference() { hull() { cylinder(h = k - 0.25, d = dk); cylinder(h = k, d = dk - 0.6); } translate([0, 0, k]) hexhole(af, k * 0.6); } translate([0, 0, -L]) thread(d, L + 0.05, p); }
module m3x6_btn() s_button(3, 6, 5.7, 1.65, 2, 0.5); module m3x8_csk() s_csk(3, 8, 6, 2, 0.5); module m3x25_csk() s_csk(3, 25, 6, 2, 0.5); module m3x6_cap() s_cap(3, 6, 5.5, 3, 2.5, 0.5); module m3x8_cap() s_cap(3, 8, 5.5, 3, 2.5, 0.5); module m3x16_csk() s_csk(3, 16, 6, 2, 0.5);
module m4x10_csk() s_csk(4, 10, 8, 2.5, 0.7); module m4x20_cap() s_cap(4, 20, 7, 4, 3, 0.7); module m5x45_cap() s_cap(5, 45, 8.5, 5, 4, 0.8); module q20_low() s_button(6.35, 12.7, 11.4, 3.3, 4, 1.27); module q20_cap() s_cap(6.35, 12.7, 9.5, 6.35, 4.8, 1.27);
module nutm(d, af, h) color(cSteel) difference() { hexp(af, h, 0.4); translate([0, 0, -1]) cylinder(h = h + 2, d = d * 0.88); for (z = [0, h]) translate([0, 0, z - 0.3]) cylinder(h = 0.6, d = d * 1.02); }
module nut_m4() nutm(4, 7, 3.2); module nut_m5() nutm(5, 8, 4.0); module nut_q() nutm(6.35, 11.1, 5.5);
module washer_m6() color(cSteel) difference() { cylinder(h = 1.6, d = 12); translate([0, 0, -1]) cylinder(h = 4, d = 6.4); }
module washer_m4() color(cSteel) difference() { cylinder(h = 0.8, d = 9); translate([0, 0, -1]) cylinder(h = 4, d = 4.3); }
module washer_rub() color(cRubber) difference() { cylinder(h = 1, d = 24, $fn = 64); translate([0, 0, -1]) cylinder(h = 4, d = 6.6); }
module insert_m3() color(cBrass) difference() { union() { for (z = [0.35, 3.3]) translate([0, 0, z]) for (t = [z < 1 ? 1 : -1]) linear_extrude(height = 2.1, twist = t * 26, slices = 8) for (i = [0 : 19]) rotate(i * 18) polygon([[0, -0.45], [2.1, -0.32], [2.3, 0], [2.1, 0.32], [0, 0.45]]); cylinder(h = 5.7, d = 4.05); } translate([0, 0, -1]) cylinder(h = 8, d = 2.55); translate([0, 0, 5.3]) cylinder(h = 0.5, d1 = 2.55, d2 = 3.2); translate([0, 0, -0.1]) cylinder(h = 0.5, d1 = 3.2, d2 = 2.55); }

// ---------------------------------------------------------------- 28BYJ-48: как motor_28byj48() в motor_unit.scad — фланец z = 0, вал (0, 8), синяя крышка — к −Y
module motor() {
  color(cSteel) { difference() { union() { translate([0, 0, -18.4]) cylinder(h = 17.5, d = 28, $fn = 120); translate([0, 0, -19]) cylinder(h = 0.65, d1 = 26.9, d2 = 28, $fn = 120); translate([0, 0, -0.95]) cylinder(h = 0.95, d = 27.6, $fn = 120); } for (a = [20 : 60 : 340]) rotate(a) translate([14, 0, -1.1]) cube([1.0, 3.4, 1.1], center = true); translate([0, 0, -1.25]) difference() { cylinder(h = 0.3, d = 30, $fn = 120); translate([0, 0, -1]) cylinder(h = 3, d = 27.3, $fn = 120); } } translate([0, 0, -0.8]) linear_extrude(0.8) difference() { hull() for (s = [-1, 1]) translate([s * 17.5, 0]) circle(r = 3.5); for (s = [-1, 1]) translate([s * 17.5, 0]) circle(d = 4.2); }
    for (p = [[5.6, 2.2], [-5.6, 2.2], [0, -5.6]]) translate([p[0], p[1], 0]) { cylinder(h = 0.25, d = 2.6, $fn = 24); cylinder(h = 0.45, d = 1.4, $fn = 20); } translate([0, 8, 0]) { cylinder(h = 1.2, d = 9); translate([0, 0, 1.2]) cylinder(h = 0.3, d1 = 9, d2 = 8.2); } }
  color("#777a7e") translate([0, 8, 1.5]) difference() { cylinder(h = 0.03, d = 6.4); translate([0, 0, -1]) cylinder(h = 3, d = 5.3); }
  color(cBrass) translate([0, 8, 1.2]) { cylinder(h = 2.8, d = 5); translate([0, 0, 2.7]) intersection() { union() { cylinder(h = 5.7, d = 5); translate([0, 0, 5.7]) cylinder(h = 0.4, d1 = 5, d2 = 4.3); } translate([-1.5, -4, -1]) cube([3, 8, 12]); } }
  color(cMotBlue) { translate([-7.3, -17, -16.5]) difference() { cube([14.6, 6.4, 15.7]); translate([-1, -1.2, -0.1]) rotate([18, 0, 0]) cube([17, 2, 6]); } translate([-6.6, -17.5, -12.4]) cube([13.2, 0.8, 9.6]); for (x = [-7.6, 6.7]) translate([x, -15.4, -13]) cube([0.9, 3.4, 9]); }
  color(cLabel) translate([0, 0, -19.05]) cylinder(h = 0.06, d = 25.6, $fn = 90); translate([0, 0, -19.05]) mirror([0, 0, 1]) mirror([1, 0, 0]) { translate([0, 6.6, 0]) txt("STEP MOTOR", 2.1, cGreenInk, 0.02); translate([0, 2.6, 0]) txt("28BYJ-48", 3.0, cGreenInk, 0.02); translate([0, -1.6, 0]) txt("5V  DC", 2.6, cGreenInk, 0.02); translate([0, -5.4, 0]) txt("RoHS", 1.9, cRedInk, 0.02); } }
module splice() { color(cShrink) { cylinder(h = 9, d = 2.35, $fn = 20); translate([0, 0, -0.4]) cylinder(h = 0.5, d1 = 1.9, d2 = 2.35, $fn = 20); translate([0, 0, 8.9]) cylinder(h = 0.5, d1 = 2.35, d2 = 1.9, $fn = 20); } }
module ziptie(d = 4.5) color(cWhite) { rotate_extrude($fn = 48) translate([d / 2 + 0.45, 0]) square([0.9, 2.4], center = true); translate([d / 2 + 2.0, 0, 0]) difference() { bbox2([3.4, 4.4, 3.6]); translate([0.3, 0, 0]) cube([1.1, 6, 2.5], center = true); } translate([d / 2 + 1.6, -3.2, 0]) cube([0.9, 3.0, 2.4], center = true); }
module bbox2(s) translate([0, 0, -s[2] / 2]) bbox(s, 0.3);
module tape() color("#e9e9e4") linear_extrude(1.0) square([22, 17]);

if (part == "motor") motor(); if (part == "splice") splice(); if (part == "ziptie") ziptie(); if (part == "nano") nano(); if (part == "tmc") tmc(); if (part == "mp1584") mp1584(); if (part == "nrf24") nrf24(); if (part == "oled") oled(); if (part == "perfboard") perfboard();
if (part == "r47k") resistor([yl, vt, og, gd], 10.16); if (part == "r10k") resistor([bn, bk, og, gd], 10.16); if (part == "r1k") resistor([bn, bk, rd, gd], 10.16); if (part == "ecap") ecap(); if (part == "ptc") ptc(); if (part == "ss34") sma();
if (part == "gx12_socket") gx12_socket(false); if (part == "gx12_nut") gx12_nut(); if (part == "gx12_plug") gx12_plug(); if (part == "dc_jack") dc_jack(false); if (part == "dc_nut") dc_nut(); if (part == "dc_plug") dc_plug(); if (part == "tape") tape();
if (part == "m3x6_btn") m3x6_btn(); if (part == "m3x8_csk") m3x8_csk(); if (part == "m3x25_csk") m3x25_csk(); if (part == "m3x6_cap") m3x6_cap(); if (part == "m3x8_cap") m3x8_cap(); if (part == "m3x16_csk") m3x16_csk(); if (part == "m4x10_csk") m4x10_csk(); if (part == "m4x20_cap") m4x20_cap(); if (part == "m5x45_cap") m5x45_cap(); if (part == "q20_low") q20_low(); if (part == "q20_cap") q20_cap();
if (part == "nut_m4") nut_m4(); if (part == "nut_m5") nut_m5(); if (part == "nut_q") nut_q(); if (part == "washer_m6") washer_m6(); if (part == "washer_m4") washer_m4(); if (part == "washer_rub") washer_rub(); if (part == "insert_m3") insert_m3();
module strip() color(cRubber) translate([0, 0, 0.1]) bbox([12, 34, 1.5], 0.3);
// нейлоновая стяжка вокруг ножки или стойки вместе с кабелями: петля по контуру, замок и обрезанный хвост
module tieloop(w = 4.8, t = 1.25, a = 60, r = 16) color("#17181a") { linear_extrude(w, center = true) difference() { offset(t) hull() children(); offset(0.04) hull() children(); } rotate(a) translate([r, 0, 0]) { bbox3([4.4, 6.6, w + 1.6]); translate([0.3, 4.6, 0]) bbox3([1.2, 3.2, w - 0.4]); } }
module bbox3(s) hull() for (q = [[s[0], s[1] - 0.8, s[2] - 0.8], [s[0] - 0.8, s[1], s[2] - 0.8], [s[0] - 0.8, s[1] - 0.8, s[2]]]) cube(q, center = true);
module on_leg(as, rc) { circle(14.1, $fn = 90); for (q = as) rotate(q) translate([14.15 + rc, 0]) circle(rc + 0.03, $fn = 30); }
module legtie() tieloop(4.8, 1.25, 75, 17.1) on_leg([6, 23.5], 2.27);
module legtie_p() tieloop(4.8, 1.25, 75, 17.1) on_leg([178], 1.92);
// стойки клетки со стороны разъёмов: передняя 7,6 × 11,8 с двумя кабелями моторов на лице, задняя 7,6 × 8,8 с кабелем питания снаружи
module posttie_r() tieloop(3.6, 1.1, 180, 6.5) { square([7.6, 11.8], center = true); for (x = [-2.3, 2.3]) translate([x, 8.15]) circle(2.3, $fn = 30); }
module posttie_l() tieloop(3.6, 1.1, -90, 6.9) { square([7.6, 8.8], center = true); translate([-5.75, 0]) circle(1.95, $fn = 30); }
if (part == "strip") strip(); if (part == "legtie") legtie(); if (part == "legtie_p") legtie_p(); if (part == "posttie_r") posttie_r(); if (part == "posttie_l") posttie_l();

if (part == "c1206") smd(3.2, 1.6, 1.4); if (part == "c0805") smd(2.0, 1.25, 0.9);          // C3 10 мкФ и C4 100 нФ — снизу платы у площадок радио
