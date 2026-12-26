// Планка, кронштейны, кольца, UNI, пробники — из рабочих моделей, в положении сборки (оси rail.scad: Y — вперёд по объективу).
part = "rail"; id = 72.5; rim = 7; lab = ""; D = 74; a0 = 0; sp = 0; th = -45;
use <../rail.scad>
use <../uni_ring.scad>
use <../test_mesh.scad>
module gr() color("#33363b") children();
function az(D) = 360 * uni_zone() / (PI * D);                                  // зона замка UNI, градусы
if (part == "rail") gr() rail_part();
if (part == "rail_test") gr() rail_part(25);
// вузол «планка — кронштейн» у розрізі: через вісь гвинта в гнізді № 5 (y 64), кронштейн R стоїть, як на Nikon (тил y 49,7)
module cutf(y) intersection() { gr() children(); color("#e0a070") translate([-200, y, -200]) cube([400, 400, 400]); }
if (part == "rail_j") cutf(64) rail_part();
if (part == "arm_j") cutf(64 - 49.7) arm_part();
if (part == "arm_r") gr() arm_part();
if (part == "arm_l") gr() arm_l_part();
// гравіювання кронштейнів, залите білою фарбою, — щоб на картинках читалися номер і шкала
module ink() color("#e9e9e4") intersection() { children(); translate([-200, .1, -200]) cube([400, 1, 400]); }
if (part == "arm_r_p") ink() arm_marks(1, "9", "R");
if (part == "arm_l_p") ink() arm_marks(-1, "10", "L");
module rail_ink() color("#e9e9e4") for (k = [0 : 8]) translate([0, np_y(k), -61.58]) linear_extrude(0.5) text(str(k + 1), size = 5.5, font = "Liberation Sans:style=Bold", halign = "center", valign = "center");
if (part == "rail_p") rail_ink();
if (part == "rail_jp") intersection() { rail_ink(); color("#e9e9e4") translate([-200, 64, -200]) cube([400, 400, 400]); }
if (part == "ring") gr() ring_gear(id, 6, rim, lab);
if (part == "uni_band") gr() band();
if (part == "uni_spacer") color("#5d6168") spacer();
// UNI на объективе: замок — напротив блока мотора (угол th), D — Ø под лентой
if (part == "uni_use") gr() linear_extrude(6) band_use2d(D, 180 - th - az(D) / 2);
if (part == "uni_sp_use") color("#5d6168") linear_extrude(6) spacer_use2d(D, 180 - th - az(D + 8) / 2 + az(D + 8) / 2);
if (part == "uj_band") let(a = 90 - dg((uni_zone() - 2) / Rt(D)) / 2, at = dg((uni_zone() - 2) / Rt(D))) gr() linear_extrude(6) difference() { band_use2d(D, a); tongue2d(D / 2, Rt(D), a, a + at); }
if (part == "uj_tongue") let(a = 90 - dg((uni_zone() - 2) / Rt(D)) / 2, at = dg((uni_zone() - 2) / Rt(D))) color("#f07d00") linear_extrude(6) tongue2d(D / 2, Rt(D), a, a + at);
if (part == "tm_plate") gr() plate();
if (part == "tm_gear") color("#f07d00") big_gear();
if (part == "tm_pin") gr() small_gear();
