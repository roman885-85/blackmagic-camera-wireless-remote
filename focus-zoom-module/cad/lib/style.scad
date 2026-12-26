// FZ-1 — общий стиль и крепёж для всех деталей.
// Вплавляемые гайки M3: отверстие Ø4,0 — под вставки с наружным Ø4,6–5,0 и длиной до 5,7 мм.
// Если ваши вставки другие — поменяйте ins_d / ins_depth здесь, перегенерируйте STL.
ins_d = 4.0;
ins_depth = 6.0;
m3_clear = 3.4;      // проход винта M3
m3_head_d = 6.2;     // под головку DIN 912 (Ø5,5)
m3_csk_d = 6.4;      // под потай DIN 7991 (Ø6,0)
font_b = "Liberation Sans:style=Bold";
font_r = "Liberation Sans";

// призма по ВЫПУКЛОМУ контуру children() с фасками снизу (cb) и сверху (ct)
module prism_ch(h, cb = 1.0, ct = 1.0) {
  hull() {
    if (cb > 0) linear_extrude(0.01) offset(delta = -cb) children();
    translate([0, 0, cb]) linear_extrude(h - cb - ct) children();
    if (ct > 0) translate([0, 0, h - 0.01]) linear_extrude(0.01) offset(delta = -ct) children();
  }
}

// скруглённый прямоугольник по центру
module rrect(size, r) { offset(r = r) offset(delta = -r) square(size, center = true); }

// ---- скосы 45° («углы — всегда слабое место»): печатаются без поддержек в любом положении ----
// брусок с фасками c по всем 12 рёбрам (угол — в начале координат, как cube)
module ccube(s, c = 1) hull() {
  translate([c, c, 0]) cube([s[0] - 2 * c, s[1] - 2 * c, s[2]]);
  translate([c, 0, c]) cube([s[0] - 2 * c, s[1], s[2] - 2 * c]);
  translate([0, c, c]) cube([s[0], s[1] - 2 * c, s[2] - 2 * c]);
}
// косынка-скос во ВНУТРЕННИЙ угол: ребро угла — ось Z от начала координат, стенки — вдоль +X и +Y; катет r, длина l
module gusset(r, l) linear_extrude(l) polygon([[-0.01, -0.01], [r, -0.01], [-0.01, r]]);
// экструзия НЕвыпуклого контура (с отверстиями) с фасками снизу cb и сверху ct — ступенями по слою st
// (ровно так их и напечатает принтер); отверстия контура получают фаски тоже
module ext_ch(h, cb = 0.6, ct = 0.6, st = 0.2) {
  nb = round(cb / st); nt = round(ct / st);
  for (i = [0 : 1 : nb - 1]) translate([0, 0, i * st]) linear_extrude(st + 0.002) offset(delta = -(nb - i) * st) children();
  translate([0, 0, nb * st]) linear_extrude(h - (nb + nt) * st + 0.002) children();
  for (i = [0 : 1 : nt - 1]) translate([0, 0, h - (i + 1) * st]) linear_extrude(st + 0.002) offset(delta = -(nt - i) * st) children();
}
// скругление ВНУТРЕННИХ углов плоского контура радиусом r (наружные углы не трогает)
module fillet2d(r) offset(r = -r) offset(delta = r) children();

// гнездо под вплавляемую гайку M3: от z=0 вглубь (в -z), с заходной фаской и проходом под винт дальше
module insert_hole(depth = ins_depth, extra = 3) {
  translate([0, 0, -depth]) cylinder(h = depth + 0.01, d = ins_d, $fn = 32);
  if (extra > 0) translate([0, 0, -depth - extra]) cylinder(h = extra + 0.01, d = 2.8, $fn = 24);
  translate([0, 0, -0.5]) cylinder(h = 0.51, d1 = ins_d, d2 = ins_d + 1.0, $fn = 32);
}

// Отверстие d, которое начинается в ПОТОЛКЕ выемки (печать — вверх, z = 0 — потолок): без этого его кромка печатается петлёй
// в воздухе и провисает нитками. Ступени по слою st: сначала щель шириной d через всю выемку (мосты ложатся на обе стенки),
// потом квадрат d × d, для больших отверстий — ещё восьмиугольник. children() — контур выемки; ax: щель вдоль "y" или "x".
module bridge_steps(d, ax = "y", oct = false, st = 0.2) {
  translate([0, 0, -0.01]) linear_extrude(st + 0.01) intersection() { children(); square(ax == "y" ? [d, 400] : [400, d], center = true); }
  translate([0, 0, -0.01]) linear_extrude(2 * st + 0.01) square(d, center = true);
  if (oct) translate([0, 0, -0.01]) linear_extrude(3 * st + 0.01) rotate(22.5) circle(d = d / cos(22.5), $fn = 8);
}

// гравировка от z=0 вглубь (в -z), читается сверху
module engrave(txt, size, depth = 0.6, font = font_b, halign = "center", valign = "center", spacing = 1) {
  translate([0, 0, -depth]) linear_extrude(depth + 0.01)
    text(txt, size = size, font = font, halign = halign, valign = valign, spacing = spacing);
}
