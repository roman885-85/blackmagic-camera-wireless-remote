// детали платы — в их собственных координатах (при сдвиге сетка теряет замкнутость) — против нового корпуса и соседей
use <../control_box.scad>
k = 0; e = 0.03; GP = 2.54; X0 = -38.59; Y0 = -15.24; pt = 11.1; pz = 9.5; mz = 13.6; mx = -3; mt = 25; MD = "mesh/"; scr = [[33.7, 15.6], [33.7, -15.6]]; near = 0;
module D(f) import(str(MD, f, ".off"));
module at(j, q, z) translate([X0 + j * GP, Y0 + q * GP, z]) children();
module hous() { base(); lid(); frame(); turret(); btns_placed(-0.4); }
module others() { translate([19.6, -8.5, 3.4 + e]) D("mp1584"); translate([-16, 21, 10.2 + e]) rotate([90, 0, 0]) D("nrf24");
  for (y = [-9, 9]) { translate([46, y, 17]) rotate([0, 90, 0]) D("gx12_socket"); translate([46 - 2.4 - 2.55, y, 17]) rotate([0, 90, 0]) D("gx12_nut"); }
  translate([-46, 7.0, 17.6]) rotate([0, -90, 0]) D("dc_jack"); translate([-46 + 2.45, 7.0, 17.6]) rotate([0, 90, 0]) D("dc_nut"); translate([mx, 0, mt - e]) D("oled");
  for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * 29.5, sy * 14.5, mt - 1.6 - e]) rotate([180, 0, 0]) D("m3x6_cap"); translate([0, 0, 2.45]) D("nut_q");
  for (p = scr) translate([p[0], p[1], 1.8]) cylinder(h = 25, d = 3, $fn = 24); }
module all() { hous(); if (near == 1) others(); }
if (k == 1) intersection() { D("perfboard"); translate([0, 0, -pt - e]) all(); }
if (k == 2) intersection() { D("nano"); translate(-[X0 - 3.81, Y0 + 7.62 - 8.9, mz + e]) all(); }
if (k == 3 || k == 4) intersection() { D("ecap"); translate(-[k == 3 ? -19.54 : -11.92, 5.08, pt + e]) all(); }
if (k == 5) intersection() { D("ptc"); translate(-[-38.6, 3.92, pz - e]) all(); }
if (k == 6) intersection() { D("ss34"); rotate([0, -180, 0]) translate(-[-23.35, 5.08, pz - e]) all(); }
R = [["r47k", 3, 11], ["r10k", 6, 10], ["r10k", 11, 10], ["r10k", 12, 9], ["r1k", 12, 8]];
if (k >= 7 && k <= 11) intersection() { D(R[k - 7][0]); translate(-[X0 + R[k - 7][1] * GP, Y0 + R[k - 7][2] * GP, pt + e]) all(); }
B = [[0, 12], [26, 12], [26, 0]];
if (k >= 12 && k <= 14) intersection() { D("m3x6_btn"); translate(-[X0 + B[k - 12][0] * GP, Y0 + B[k - 12][1] * GP, pt + e]) all(); }
