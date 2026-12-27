// Буквы для оранжевых вставок: проём в чёрной стенке не даёт «островков». B, P, R, D — сплошные, без просветов: читаются с метра и без тонких чёрных перемычек.
//   gtext(t, h, s, q, sp) — надпись по центру (h — высота, s — штрих проёма, q — перемычка внутри буквы, sp — просвет между буквами);
//   сама буква на вставке — offset(delta = -0.15) от того же контура.
module _rr(w, h, r) translate([w / 2, h / 2]) offset(r = r, $fn = 48) square([w - 2 * r, h - 2 * r], center = true);
module _ring(w, h, s, r) difference() { _rr(w, h, r); translate([s, s]) _rr(w - 2 * s, h - 2 * s, max(.25, r - s)); }
module _bowl(x, y, w, h) translate([x, y]) { r = min(h / 2, w) - .001; intersection() { square([w, h]); hull() { square([.01, h]); translate([w - r, r]) circle(r = r, $fn = 48); translate([w - r, h - r]) circle(r = r, $fn = 48); } } }
function _dw(w, h, s, k = 0, d = 0) = k > 6 ? d : _dw(w, h, s, k + 1, s * sqrt(1 + pow((w - d) / h, 2)));
module _diag(x0, y0, x1, y1, s) { d = s * sqrt(1 + pow((x1 - x0) / (y1 - y0), 2)); polygon([[x0, y0], [x0 + d, y0], [x1 + d, y1], [x1, y1]]); }   // наклонный штрих толщиной s
gk = 1;                                     // множитель ширины букв (узкое место — меньше 1)
function gwid(c, h) = h * gk * (
  c == " " ? .42 : c == "I" ? 0 : c == "-" ? .46 : c == "1" ? .46 : c == "F" ? .76 : c == "Z" ? .98 : c == "E" ? .62 : c == "B" || c == "P" ? .72 : c == "R" ? .80 :
  c == "M" || c == "М" ? 1.06 : c == "D" ? .80 : c == "C" || c == "С" || c == "G" ? .82 : c == "О" ? .96 : c == "Ф" ? 1.22 : c == "К" ? .80 : c == "У" ? .84 : c == "З" ? .74 : .8);
function gwd(c, h, s) = c == "I" ? s : gwid(c, h);
module glyph(c, h, s, q) { w = gwd(c, h, s); m = h / 2; r = .30 * h;
  if (c == "F") { square([s, h]); translate([0, h - s]) square([w, s]); translate([0, m - s / 2]) square([.78 * w, s]); }
  if (c == "Z") { d = _dw(w, h, s * .88); square([w, s]); translate([0, h - s]) square([w, s]); polygon([[0, 0], [d, 0], [w, h], [w - d, h]]); }
  if (c == "-") translate([0, m - s / 2]) square([w, s]);
  if (c == "1") { translate([w - s, 0]) square([s, h]); polygon([[w - s / 2, h], [w - s / 2, h - s * 1.5], [0, h - s * 1.5 - (w - s / 2) * .62], [0, h - (w - s / 2) * .62]]); }
  if (c == "I") square([s, h]);
  if (c == "E") { square([s, h]); for (y = [0, m - s / 2, h - s]) translate([0, y]) square([y > 0 && y < h - s ? .86 * w : w, s]); }
  if (c == "B") { b = h * .535; k = h * .05; _bowl(0, 0, w, b + k); _bowl(0, b - k, w - h * .042, h - b + k); }
  if (c == "P") { square([s, h]); _bowl(0, h * .38, w, h * .62); }
  if (c == "R") { square([s, h]); _bowl(0, h * .40, w * .97, h * .60); _diag(w - s * 1.18, 0, w * .40, h * .40 + s * .5, s * .98); }
  if (c == "D") _bowl(0, 0, w, h);
  if (c == "C" || c == "С" || c == "G") { difference() { _ring(w, h, s, r); translate([w - s - .01, s + .16 * h]) square([s + 1, h - 2 * s - .32 * h]); }
    if (c == "G") { translate([w - s, s * .5]) square([s, m + s * .28 - s * .5]); translate([w * .52, m - s * .72]) square([w * .48, s]); } }
  if (c == "О") difference() { _ring(w, h, s, .44 * h); translate([w / 2 - q / 2, -1]) square([q, h + 2]); }
  if (c == "Ф") { translate([w / 2 - s / 2, 0]) square([s, h]); b = (w - s) / 2 - q; for (k = [0, 1]) translate([w / 2, 0]) mirror([k, 0]) _bowl(s / 2 + q, h * .16, b, h * .68); }
  if (c == "К") { square([s, h]); translate([s - .01, m - s / 2]) square([.16 * h, s]); a = s + .10 * h; d = s * sqrt(1 + pow((w - a) / m, 2)); polygon([[a, m - .1], [w - d * .98, 0], [w + .1, 0], [a + d * .92, m], [w + .1, h], [w - d * .98, h], [a, m + .1]]); }
  if (c == "У") { d = s * sqrt(1 + pow(.52 * w / h, 2)); polygon([[w - d, h], [w, h], [.50 * w, 0], [.50 * w - d * 1.02, 0]]); k = .30 * h; polygon([[0, h], [d, h], [.64 * w, k + .02 * h], [.50 * w, k - .08 * h]]); translate([.10 * w, 0]) square([.34 * w, s]); }
  if (c == "З") { b = h / 2; difference() { union() { translate([0, b - s / 2]) _rr(w * .96, b + s / 2, r * .86); _rr(w, b + s / 2, r * .86); } translate([s, b + s / 2]) _rr(w * .96 - 2 * s, b - 1.5 * s, .25); translate([s, s]) _rr(w - 2 * s, b - 1.5 * s, .25);
      translate([-1, s + .10 * h]) square([1 + .34 * w, h - 2 * s - .20 * h]); } }
  if (c == "M" || c == "М") { square([s, h]); translate([w - s, 0]) square([s, h]); v = .30 * h; polygon([[0, h], [s * 1.22, h], [w / 2, v + s * 1.45], [w - s * 1.22, h], [w, h], [w, h - .02], [w - s * .98, h - s * 1.1], [w / 2 + s * .28, v], [w / 2 - s * .28, v], [s * .98, h - s * 1.1], [0, h - .02]]); }
}
function gtw(t, h, s, sp, i = 0) = i >= len(t) ? -sp : gwd(t[i], h, s) + (t[i] == " " ? 0 : sp) + gtw(t, h, s, sp, i + 1);
function _gx(t, h, s, sp, i) = i == 0 ? 0 : _gx(t, h, s, sp, i - 1) + gwd(t[i - 1], h, s) + (t[i - 1] == " " ? 0 : sp);
module gtext(t, h, s, q, sp) translate([-gtw(t, h, s, sp) / 2, -h / 2]) for (i = [0 : len(t) - 1]) translate([_gx(t, h, s, sp, i), 0]) glyph(t[i], h, s, q);
