// Печатные детали FZ-1 в положении сборки — прямо из рабочих моделей (cad/*.scad), чтобы картинка была ровно тем, что печатается.
part = "base"; lens_i = 0; label = "ФОКУС"; cut = 0;      // cut: 1 — оставить y ≥ 0, 2 — y ≤ 0, 3 — x ≤ 0; срез — цвет #e0a070 (штриховка)
use <../control_box.scad>
use <../motor_unit.scad>
use <../leg_clamp.scad>
use <../handle_mount.scad>
use <../pinion_28byj48.scad>
module gr() color("#33363b") children();
module halfspace() if (cut == 0) children(); else intersection() { children(); color("#e0a070") if (cut == 1) translate([-200, 0, -200]) cube([400, 400, 400]); else if (cut == 2) translate([-200, -200, -200]) cube([400, 200, 400]); else translate([-200, -200, -200]) cube([200, 400, 400]); }
if (part == "base") halfspace() gr() base();
if (part == "lid") halfspace() lid_two_color();
if (part == "knob") halfspace() gr() knob();
if (part == "button") halfspace() color("#f07d00") button();
if (part == "mbody") halfspace() gr() body();
if (part == "mcap") halfspace() { color("#f07d00") intersection() { cap(label); translate([-40, -40, -1]) cube([80, 80, 1.59]); } color("#1d1f22") difference() { cap(label); translate([-40, -40, -1]) cube([80, 80, 1.59]); } }
if (part == "pinion") halfspace() color("#f07d00") pinion_28byj48();
if (part == "cbase") gr() jaw_base();
if (part == "cjaw") gr() jaw_front();
if (part == "shoe") gr() mount();
if (part == "mslice") gr() import("../stl/motor-test-slice.stl");
if (part == "paint") color("#e9e9e4") paint();
