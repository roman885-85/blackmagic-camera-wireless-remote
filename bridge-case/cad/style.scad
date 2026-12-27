// Спільний стиль і кріплення (ті самі правила, що в корпусах FZ-1).
// Вставка M3 (латунна, вплавляється): отвір Ø4,0 — під вставки з зовнішнім Ø4,6–5,0 і довжиною до 5,7 мм.
ins_d = 4.0;
m3_clear = 3.4;      // прохід гвинта M3
m3_csk_d = 6.4;      // під потайну головку DIN 7991 (Ø6,0)
font_b = "Liberation Sans:style=Bold";

module rrect(size, r) { offset(r = r, $fn = 64) offset(delta = -r) square(size, center = true); }
// екструзія контуру з фасками 45° знизу (cb) і зверху (ct) сходинками по шару st — так їх і надрукує принтер
module ext_ch(h, cb = 0.6, ct = 0.6, st = 0.2) {
  nb = round(cb / st); nt = round(ct / st);
  for (i = [0 : 1 : nb - 1]) translate([0, 0, i * st]) linear_extrude(st + 0.002) offset(delta = -(nb - i) * st) children();
  translate([0, 0, nb * st]) linear_extrude(h - (nb + nt) * st + 0.002) children();
  for (i = [0 : 1 : nt - 1]) translate([0, 0, h - (i + 1) * st]) linear_extrude(st + 0.002) offset(delta = -(nt - i) * st) children();
}
// опуклий контур із гладкими фасками (для картинок і STL): hull
module prism_ch(h, cb = 1.0, ct = 1.0) {
  hull() {
    if (cb > 0) linear_extrude(0.01) offset(delta = -cb) children();
    translate([0, 0, cb]) linear_extrude(h - cb - ct) children();
    if (ct > 0) translate([0, 0, h - 0.01]) linear_extrude(0.01) offset(delta = -ct) children();
  }
}
// косинка-скіс у ВНУТРІШНІЙ кут: ребро кута — вісь Z від початку координат, стінки — уздовж +X і +Y; катет r, довжина l
module gusset(r, l) linear_extrude(l) polygon([[-0.01, -0.01], [r, -0.01], [-0.01, r]]);
module fillet2d(r) offset(r = -r, $fn = 48) offset(delta = r) children();
