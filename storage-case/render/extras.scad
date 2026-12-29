// Речі, які лежать у кейсі поруч із деталями: блок живлення 12 В, зарядний пристрій, кабелі, ключі, гвинти. Лише для картинок.
what = "psu"; $fn = 40;
module rbox(s, r = 3) translate([r, r, r]) minkowski() { cube([s[0] - 2 * r, s[1] - 2 * r, s[2] - 2 * r]); sphere(r = r, $fn = 20); }
module coil(r, d, n, h = 0) for (i = [0 : n - 1]) let(k = i % 3, l = floor(i / 3)) translate([(i * 7 % 5 - 2) * 0.5, (i * 11 % 5 - 2) * 0.5, d / 2 + l * d * 0.9]) rotate([(i * 13 % 7 - 3) * 0.7, (i * 17 % 7 - 3) * 0.7, 0]) rotate_extrude($fn = 72) translate([r - k * d * 0.96, 0]) circle(d = d, $fn = 14);
module tie(r, a, w = 5, t = 9) rotate(a) translate([r, 0, t / 2 - 1]) rotate([90, 0, 0]) difference() { cylinder(d = t + 3.4, h = w, center = true); cylinder(d = t + 1.6, h = w + 1, center = true); }
if (what == "psu") {                                                                     // 12 В: блок, шнур бухтою, штекер
  color("#24262a") translate([32.5, -69, 1.9]) rbox([43, 88, 31]);
  color("#e6e8ea") translate([40, -52, 32.75]) cube([28, 44, 0.25]);
  color("#1b1c1f") translate([54.3, 32, 1.9]) coil(15.5, 3.6, 9);
  color("#ee7f00") translate([54.3, 32, 1.9]) tie(12, -65, 5, 13);
  color("#1b1c1f") translate([54.3, 32, 14.5]) rotate([0, 90, 35]) { cylinder(d = 9.5, h = 17); }
  color("#c9cdd2") translate([54.3, 32, 14.5]) rotate([0, 90, 35]) translate([0, 0, 17]) cylinder(d = 5.5, h = 9);
}
if (what == "usb") {                                                                     // кабель USB для прошивання
  color("#2a2c30") translate([52.3, 32, 2.0]) coil(22.5, 3.8, 12);
  color("#ee7f00") translate([52.3, 32, 2.0]) tie(18.5, 200, 5, 16);
  color("#2a2c30") translate([44, -6.5, 6]) rbox([19, 11, 6.5], 2); color("#c9cdd2") translate([62.5, -4.6, 7.7]) rbox([6.6, 8.2, 2.7], 1.1);
  color("#2a2c30") translate([33, 56, 8]) rbox([22, 13, 8], 2); color("#c9cdd2") translate([54.6, 56.6, 9.8]) cube([12, 12, 4.4]);
}
if (what == "psu5") {                                                                    // 5 В для моста
  color("#eceeef") translate([30, -66, 1.9]) rbox([40, 34, 27], 4); color("#c9cdd2") for (y = [-58.5, -39.5]) translate([69.6, y, 15]) rotate([0, 90, 0]) cylinder(d = 4, h = 9);
  color("#26282c") translate([36, -46, 28.75]) cube([13, 5.4, 0.3]);
}
if (what == "keys") {                                                                    // шестигранні ключі 2 / 2,5 / 3 / 4
  color("#5d6268") for (q = [[-73, -40, 4.0, 64, 21], [-71, -47.5, 3.0, 58, 18], [-69, -54, 2.5, 52, 16], [-67, -60, 2.0, 46, 14]]) translate([q[0], q[1], 1.9 + q[2] / 2]) {
    rotate([0, 90, 0]) rotate(30) cylinder(d = q[2] * 1.155, h = q[3], $fn = 6); rotate([90, 0, 0]) cylinder(d = q[2] * 1.155, h = min(q[4], 66 + q[1] + 5), $fn = 6); sphere(d = q[2] * 1.155, $fn = 18); }
}
if (what == "screws") {                                                                  // гвинти й гайки
  color("#b9bec4") for (i = [0 : 15]) let(x = 1.6 + (i * 37 % 20), y = -69 + (i * 53 % 35), a = i * 67 % 360, z = 3.4 + (i % 3) * 2.2) translate([x, y, z]) intersection() { union() { rotate([90, 0, a]) { cylinder(d = 3, h = 9); translate([0, 0, -2.6]) cylinder(d = 5.4, h = 2.7); } } translate([-x - 1.2, -71.5 - y, -z + 1.7]) cube([24.5, 39.5, 30]); }
  color("#d6b65a") for (i = [0 : 6]) translate([4 + (i * 29 % 17), -67 + (i * 41 % 31), 10.6]) rotate([i * 40 % 50, 20, i * 50]) cylinder(d = 4.6, h = 4);
}
if (what == "cab") {                                                                     // кабелі моторів: дві бухти там, де був об'єктив
  color("#1b1c1f") translate([0, 18, 1.9]) coil(26, 4.4, 9); color("#ee7f00") translate([0, 18, 1.9]) { tie(21.6, 25, 5, 15); tie(21.6, 205, 5, 15); }
}
