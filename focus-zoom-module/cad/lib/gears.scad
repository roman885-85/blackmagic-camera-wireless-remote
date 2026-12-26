// gears.scad — прямозубые эвольвентные шестерни для 3D-печати (модуль 0,8 — стандарт follow focus).
// Углы — в градусах (как в OpenSCAD), эвольвентная функция — в радианах.

function _inv(a) = tan(a) - a * PI / 180;
function _deg(x) = x * 180 / PI;

function gear_pitch_d(m, z) = m * z;
function gear_outer_d(m, z, ha = 1) = m * (z + 2 * ha);
function gear_root_d(m, z, hf = 1.25) = m * (z - 2 * hf);
function gear_center_dist(m, z1, z2) = m * (z1 + z2) / 2;

// Контур шестерни (точки против часовой стрелки); зуб k = 0 смотрит по оси +X.
// m — модуль, z — число зубьев, pa — угол зацепления, bl — утонение зуба по делительной окружности (мм) — зазор
// под печать на одну шестерню, ha / hf — высота головки / ножки в модулях, steps — точек на сторону зуба.
function gear_points(m, z, pa = 20, bl = 0.1, ha = 1.0, hf = 1.25, steps = 6) =
  let(
    rp = m * z / 2, rb = rp * cos(pa), ra = rp + ha * m, rf = rp - hf * m,
    th0 = (PI * m / 2 - bl) / (2 * rp) + _inv(pa),      // полуугол зуба на основной окружности, рад
    r0 = max(rb, rf),
    fl = function(r) th0 - _inv(acos(min(1, rb / r))),  // угол стороны зуба на радиусе r, рад
    flank = [for (i = [0:steps]) let(r = r0 + (ra - r0) * i / steps) [r, _deg(fl(r))]],
    pitch = 360 / z,
    one = concat(
      rf < rb ? [[rf, -_deg(th0)]] : [],
      [for (i = [0:steps]) [flank[i][0], -flank[i][1]]],
      [for (i = [steps:-1:0]) flank[i]],
      rf < rb ? [[rf, _deg(th0)]] : [],
      [[rf, pitch / 2]]
    )
  )
  [for (k = [0:z - 1]) for (p = one) let(a = p[1] + k * pitch) [p[0] * cos(a), p[0] * sin(a)]];

module gear_2d(m, z, pa = 20, bl = 0.1, ha = 1.0, hf = 1.25) {
  polygon(gear_points(m, z, pa, bl, ha, hf));
}

// Шестерня толщиной w: фаски ch на вершинах зубьев сверху и снизу (против «слоновьей ноги»), отверстие bore.
module gear(m, z, w, pa = 20, bl = 0.1, ha = 1.0, hf = 1.25, ch = 0.3, bore = 0) {
  ra = m * z / 2 + ha * m;
  intersection() {
    linear_extrude(w, convexity = 4) difference() {
      gear_2d(m, z, pa, bl, ha, hf);
      if (bore > 0) circle(d = bore, $fn = 64);
    }
    rotate_extrude($fn = max(96, 4 * z))
      polygon([[0, 0], [ra - ch, 0], [ra + 0.01, ch + 0.01], [ra + 0.01, w - ch - 0.01], [ra - ch, w], [0, w]]);
  }
}

// Отверстие под вал с двумя лысками (28BYJ-48: вал Ø5, между лысками 3 мм).
module dshaft_2d(d = 5.15, flat = 3.1) {
  intersection() {
    circle(d = d, $fn = 64);
    square([flat, d + 1], center = true);
  }
}
