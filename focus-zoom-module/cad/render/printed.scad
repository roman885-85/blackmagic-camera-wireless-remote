// Печатные детали FZ-1 в положении сборки — прямо из рабочих моделей (cad/*.scad), чтобы картинка была ровно тем, что печатается.
part = "base"; lens_i = 0; label = "F"; cut = 0; cc = 0;      // cut: 1 — оставить y ≥ cc, 2 — y ≤ cc, 3 — x ≤ cc, 4 — x ≥ cc; срез — цвет #e0a070 (штриховка)
use <../control_box.scad>
use <../motor_unit.scad>
use <../leg_clamp.scad>
use <../handle_mount.scad>
use <../pinion_28byj48.scad>
module gr() color("#33363b") children();
module bk() color("#1d1f22") children();
module halfspace() if (cut == 0) children(); else intersection() { children(); color("#e0a070") if (cut == 1) translate([-200, cc, -200]) cube([400, 400, 400]); else if (cut == 4) translate([cc, -200, -200]) cube([400, 400, 400]); else if (cut == 2) translate([-200, cc - 200, -200]) cube([400, 200, 400]); else translate([cc - 200, -200, -200]) cube([200, 400, 400]); }
if (part == "base") halfspace() bk() base();
if (part == "lid") halfspace() bk() lid();
if (part == "frame") halfspace() color("#f07d00") frame();
if (part == "dial") halfspace() bk() turret();
if (part == "knob") halfspace() bk() knob();
if (part == "button") halfspace() color("#f07d00") button();
if (part == "mbody") halfspace() gr() body();
if (part == "mcap") halfspace() { bk() cap(label); color("#f07d00") cap_accent(label); }
if (part == "mcapb") bk() cap(label);
if (part == "mins") color("#f07d00") cap_accent(label);
if (part == "pinion") halfspace() color("#f07d00") pinion_28byj48();
if (part == "cbase") gr() jaw_base();
if (part == "cjaw") gr() jaw_front();
if (part == "shoe") gr() mount();
if (part == "mslice") gr() import("../stl/motor-test-slice.stl");
if (part == "paint") color("#e9e9e4") paint();
