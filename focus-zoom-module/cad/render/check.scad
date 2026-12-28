// проверка подробных покупных деталей на пересечения с печатными: детали — готовые сетки mesh/*.off (координаты — fzbox.py)
use <../control_box.scad>
use <../motor_unit.scad>
n = 1; e = 0.03; GP = 2.54; X0 = -38.59; Y0 = -15.24; pt = 11.1; pz = 9.5; mz = 13.6; mx = -3; mt = 25; MD = "mesh/"; scr = [[33.7, 15.6], [33.7, -15.6]]; seat = 1.6;   // MD — тека точних моделей
module D(f) import(str(MD, f, ".off"));
module at(j, k, z) translate([X0 + j * GP, Y0 + k * GP, z]) children();
module brd() { translate([0, 0, pt + e]) D("perfboard"); translate([X0 - 3.81, Y0 + 7.62 - 8.9, mz + e]) D("nano"); for (k = [0, 7]) translate([X0 + 20.5 * GP, Y0 + (k + 2.5) * GP, mz + e]) D("tmc");
  for (x = [-19.54, -11.92]) translate([x, 5.08, pt + e]) D("ecap"); translate([-38.6, 3.92, pz]) D("ptc"); translate([-23.35, 5.08, pz]) rotate([0, 180, 0]) D("ss34");
  for (q = [["r47k", 3, 11], ["r10k", 6, 10], ["r10k", 11, 10], ["r10k", 12, 9], ["r1k", 12, 8]]) at(q[1], q[2], pt + e) D(q[0]); }
module mpx() translate([19.6, -8.5, 3.4 + e]) D("mp1584");
module rad() translate([-16, 21, 10.2 + e]) rotate([90, 0, 0]) D("nrf24");
module gx() for (y = [-9, 9]) translate([46, y, 17]) rotate([0, 90, 0]) D("gx12_socket");
module gxn() for (y = [-9, 9]) translate([46 - 2.4 - 2.55, y, 17]) rotate([0, 90, 0]) D("gx12_nut");
module dcj() { translate([-46, 7.0, 17.6]) rotate([0, -90, 0]) D("dc_jack"); translate([-46 + 2.45, 7.0, 17.6]) rotate([0, 90, 0]) D("dc_nut"); }
module mod() translate([mx, 0, mt - e]) D("oled");
module hous() { base(); lid(); frame(); turret(); btns_placed(); }
module scrp() for (q = [[0, 12], [26, 12], [26, 0]]) at(q[0], q[1], pt + e) D("m3x6_btn");
module scrm() for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * 29.5, sy * 14.5, mt - 1.6 - e]) rotate([180, 0, 0]) D("m3x6_cap");
if (n == 1) intersection() { hous(); brd(); }
if (n == 2) intersection() { hous(); mpx(); }
if (n == 3) intersection() { hous(); rad(); }
if (n == 4) intersection() { hous(); union() { gx(); gxn(); } }
if (n == 5) intersection() { hous(); dcj(); }
if (n == 6) intersection() { hous(); mod(); }
if (n == 7) intersection() { brd(); union() { mpx(); rad(); scrp(); } }
if (n == 8) intersection() { brd(); union() { gx(); gxn(); dcj(); } }
if (n == 9) intersection() { union() { mod(); scrm(); } union() { brd(); rad(); gx(); gxn(); dcj(); } }
if (n == 10) intersection() { mpx(); union() { gx(); gxn(); translate([0, 0, 2.45]) D("nut_q"); } }
if (n == 11) intersection() { mod(); btns_placed(-0.4); }                                     // кнопки диска натиснуті на 0,4 — проти модуля (крім самих кнопок модуля)
if (n == 12) intersection() { union() { mod(); hous(); } knob_placed(-0.7, "knurl"); }        // ручка (під накатаний вал) натиснута
if (n == 13) intersection() { body(); translate([0, 0, -0.05]) D("motor"); }
if (n == 14) intersection() { translate([0, 0, -29]) caps("F"); translate([0, 0, -0.05]) D("motor"); }
if (n == 15) intersection() { union() { body(); translate([0, 0, -29]) caps("F"); } translate([0, -18.5, -21.8]) rotate([90, 0, 0]) rotate([0, 0, 180]) D("ziptie"); }
if (n == 16) intersection() { hous(); union() { scrp(); scrm(); } }

// драйверы — в их собственных координатах (при сдвиге сетка теряет замкнутость)
module atT(k) translate(-[X0 + 20.5 * GP, Y0 + (k + 2.5) * GP, mz + e]) children();
module allnear() { hous(); mpx(); rad(); gx(); gxn(); dcj(); mod(); scrm(); scrp(); }
if (n == 17) intersection() { D("tmc"); atT(0) allnear(); }
if (n == 18) intersection() { D("tmc"); atT(7) allnear(); }

// ---- з 26.12.2026: кріплення хомута (Ø28), башмака і блока мотора — теж проти друкованих деталей (вузол планки — rail.scad, chk 6 і 7)
use <../leg_clamp.scad>
use <../handle_mount.scad>
vd = 28 / 2 / sin(60); zb = vd + 12;                                   // як у fzrig.clamp()
module cb() translate([0, 0, zb]) rotate([0, 180, 0]) jaw_base();
module cj() translate([0, 0, -vd - 8]) jaw_front();
module m5h() for (x = [-20.5, 20.5]) { translate([x, 0, -vd - 5 - e]) rotate([180, 0, 0]) D("m5x45_cap"); translate([x, 0, zb - 13.85]) D("nut_m5"); }
if (n == 19) intersection() { union() { cb(); cj(); rotate([90, 0, 0]) cylinder(h = 200, d = 28, center = true, $fn = 64); } m5h(); }
if (n == 20) intersection() { union() { cb(); rotate([90, 0, 0]) cylinder(h = 200, d = 28, center = true, $fn = 64); m5h(); } union() { translate([0, 0, zb - 4 - e]) rotate([180, 0, 0]) D("q20_cap"); translate([0, 13, zb - 4 - e]) rotate([180, 0, 0]) D("m3x8_cap"); } }
if (n == 21) intersection() { mount(); for (s = [-1, 1]) translate([0, s * 13, 0.15 - e]) rotate([180, 0, 0]) D("m3x8_csk"); }
if (n == 22) intersection() { union() { body(); translate([0, 0, -29]) caps("F"); translate([0, 0, -0.05]) D("motor"); }
  for (s = [-1, 1]) { translate([s * 17.5, 0, -0.85 - e]) rotate([180, 0, 0]) D("m3x6_cap"); translate([s * 20, 10, -27.4 - e]) rotate([180, 0, 0]) D("m3x8_cap"); } }
if (n == 23) intersection() { union() { body(); translate([0, 0, -29]) caps("F"); }                                           // M3 × 16 потай — крізь кронштейн
  for (s = [-1, 1]) translate([s * 20, 10, -29 - 6.05 + 0.4]) rotate([180, 0, 0]) D("m3x16_csk"); }

// ---- усі гвинти «осердям» (Ø по впадинах різьби) і головками: упирається у дно або зачіпає деталь — буде перетин
module sc(d, l, hd, hh) { translate([0, 0, -l]) cylinder(h = l - 0.02, d = d, $fn = 32); if (hh > 0) translate([0, 0, 0.02]) cylinder(h = hh, d = hd, $fn = 40); }   // головка — вгору від z = 0, стрижень — униз
module board_all() { brd(); mpx(); rad(); gx(); gxn(); dcj(); }
if (n == 24) intersection() { hous(); for (q = [[0, 12], [26, 12], [26, 0]]) at(q[0], q[1], pt) sc(2.4, 6, 5.7, 1.65); }                        // плата — основа
if (n == 25) intersection() { hous(); for (sx = [-1, 1], sy = [-1, 1]) translate([mx + sx * 29.5, sy * 14.5, mt - 1.6]) rotate([180, 0, 0]) sc(2.0, 6, 5.5, 3); }   // модуль OLED — кришка
if (n == 26) intersection() { union() { hous(); board_all(); mod(); } for (p = scr) translate([p[0], p[1], seat]) rotate([180, 0, 0]) sc(2.4, 25, 0, 0); }   // кришка — два M3 × 25 знизу
if (n == 27) intersection() { union() { hous(); board_all(); } for (w = [0, 1]) { translate([0, 0, -4 - w]) rotate([180, 0, 0]) sc(5.0, 12.7, 0, 0); translate([0, 13, -4 - w]) rotate([180, 0, 0]) sc(2.4, 8, 0, 0); } }   // хомут — блок (з гумовою шайбою і без)
if (n == 28) intersection() { union() { hous(); board_all(); } for (s = [-1, 1]) translate([0, s * 13, -4 + 0.15]) rotate([180, 0, 0]) sc(2.4, 8, 0, 0); }   // башмак — блок
if (n == 29) intersection() { union() { body(); translate([0, 0, -29]) caps("F"); translate([0, 0, -0.05]) D("motor"); }
  for (s = [-1, 1]) { translate([s * 17.5, 0, -0.85]) rotate([180, 0, 0]) sc(2.4, 6, 5.5, 3); translate([s * 20, 10, -27.4]) rotate([180, 0, 0]) sc(2.4, 8, 5.5, 3); translate([s * 20, 10, -34.65]) rotate([180, 0, 0]) sc(2.4, 16, 0, 0); } }
