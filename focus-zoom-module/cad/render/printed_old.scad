// Старий варіант планки й кронштейнів (../old-rail/rail_old.scad) — для знімка old-rail-exploded; положення складання, осі rail.scad.
part = "o_rail";
use <../old-rail/rail_old.scad>
module gr() color("#33363b") children();
if (part == "o_rail") gr() rail_t();
if (part == "o_arm_r") gr() arm_part();
if (part == "o_arm_l") gr() arm_l_part();
