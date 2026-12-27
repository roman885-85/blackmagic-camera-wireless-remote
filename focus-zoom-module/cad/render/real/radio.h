// Радиомодуль nRF24L01+ mini (чип Si24R1): угол платы 0,0; 12 × 18 × 1; контакты у y = 0 (x = 1,555 + 1,27·i), антенна вверху, детали сверху (+z). Общий для блока FZ-1 и моста.
// Подключать после rep() (elec.h или bridge.cpp). Мелкие конденсаторы и резисторы ставит вызывающая сторона: места — RADIO_C.
#pragma once
static const struct { double x, y, a; bool res; } RADIO_C[] = {{7.1, 9.6, 0, 0}, {5.2, 9.7, 0, 0}, {3.2, 9.8, 0, 0}, {1.2, 8.4, 90, 0}, {1.2, 6.4, 90, 1}, {1.2, 4.4, 90, 0}, {7.0, 3.0, 90, 0}, {4.6, 2.6, 0, 1}, {2.6, 2.6, 0, 1}, {9.3, 4.2, 0, 0}, {9.2, 10.2, 0, 0}};
static void radio() {
    v3 lo{-.1, -.1, -.1}, hi{12.1, 18.1, 2.2}; auto X = [](D x) { return rep(x - 6.0, 8, 1.27); };
    part("pcb", "radio-pcb", lo, hi, .25, [=](v3 p) { return ext(max(box2({p.x - 6, p.y - 9}, 6, 9), .36 - hypot(X(p.x), p.y - .0)), fabs(p.z - .5) - .5, .03); }, .05);
    part("pads", "gold", lo, hi, .12, [=](v3 p) { D r = hypot(X(p.x), p.y); return max(max(max(r - .40, .34 - r), fabs(p.z - .5) - .51), -.0 - p.y); }, .04);
    auto body = [](v3 p) { v3 q{p.x - 6, p.y - 6, p.z - 1}; D b = Ir(box2({q.x, q.y}, 2, 2), max(.02 - q.z, q.z - .85), .03); return S(b, max(hypot(q.x + 1.45, q.y - 1.45) - .2, .80 - q.z)); };
    part("ic", "epoxy", lo, hi, .2, body, .04); decal("ic.mark", "m-si24.png?r=.6", {6.1, 5.9, 3}, {1, 0, 0}, {0, 0, 1}, 3.0, 2.6, body, 2, 2, .006);
    part("ic.tin", "tin", lo, hi, .12, [](v3 p) { v3 q{p.x - 6, p.y - 6, p.z - 1}; D a = fabs(q.x), b = fabs(q.y); D m = max(a, b), n = a > b ? q.y : q.x; return box({m - 2.08, rep(n, 5, .5), q.z - .10}, {.16, .13, .10}, .04); }, .04);
    auto xt = [](v3 p) { v3 q{p.x - 9.3, p.y - 7, p.z - 1}; return min(ext(rbox2({q.x, q.y}, 1.25, 1.6, .2), fabs(q.z - .2) - .18, .03), ext2(rbox2({q.x, q.y}, 1.08, 1.43, .25), q.z, .3, .72, .01, .1)); };
    part("xtal", "nickel", lo, hi, .2, xt, .05); decal("xtal.mark", "m-xtal.png?r=.5&m=.5", {9.3, 7, 3}, {0, 1, 0}, {0, 0, 1}, 2.2, .8, xt, 2, 2, .006);
}
