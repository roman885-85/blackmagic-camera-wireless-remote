// Вилка USB-C з кабелем і стяжка, що тримає її на хвості кришки B2. Збирання: clang++ -O3 -march=haswell -ffast-math -std=c++17 -I ../../../focus-zoom-module/cad/render/real usbc.cpp -o usbc
//   ./usbc plug файл.fzm — вісь z уздовж кабелю, z = 0 — передній торець корпуса вилки; ./usbc tie файл.fzm — осі корпуса моста, центр (95.9, 25)
#include "sdf.h"
#include <cstring>
static D plug(v3 p) {
    D q = rbox2({p.x, p.y}, 6.0, 3.1, 2.7), z = p.z; D w = .28 * smooth(0, 3, z) * smooth(17, 13, z);
    D b = ext2(q - w * .5, z, 0, 18.6, .5, 1.9); for (int s : {-1, 1}) for (int i = 0; i < 5; i++) b = Sr(b, capsule(p, {-3.4, s * 3.35, 5.0 + i * 1.75}, {3.4, s * 3.35, 5.0 + i * 1.75}, .42), .25);
    D R = mix(2.9, 2.15, clamp((z - 17) / 13, 0, 1)), r = hypot(p.x, p.y), t = max((r - R) * .98, max(17 - z, z - 30)); D g = 1e9;
    for (int i = 0; i < 6; i++) { D c = 20.2 + i * 1.55, a = i & 1 ? fabs(p.x) : fabs(p.y); g = min(g, max(max(fabs(z - c) - .32, 1.35 - r), .55 - a)); }
    return smin(b, Sr(t, g, .12), 1.1);
}
int main(int c, char** v) {
    if (c < 3) return 1;
    if (!strcmp(v[1], "plug")) {
        part("shell", "nickel", {-5, -2, -7}, {5, 2, 1.5}, .2, [](v3 p) { D o = ext(rbox2({p.x, p.y}, 4.13, 1.2, 1.15), fabs(p.z + 2.6) - 3.6, .2), i = ext(rbox2({p.x, p.y}, 3.82, .9, .86), fabs(p.z + 4.4) - 3.4, .05); return max(o, -i); }, .06);
        part("body", "plugbody", {-7.5, -4.5, -1}, {7.5, 4.5, 31}, .3, plug, .08);
    } else {
        auto f = [](v3 p) { v3 q{p.x - 95.9, p.y - 25, p.z - 12.35}; D o = rbox2({q.y, q.z}, 7.9, 6.5, 3.0); D b = Ir(max(o, -(o + 1.0)), fabs(q.x) - 1.25, .2);
            v3 h{q.x, q.y - 9.2, q.z + 1.2}; D k = box(h, {2.1, 1.7, 2.2}, .5); k = max(k, -box({h.x, h.y + .9, h.z}, {1.35, .62, 4}, .1)); D t = box({q.x, q.y - 8.3, q.z - 3.2}, {1.25, .5, 3.4}, .15); return min(min(b, k), t); };
        part("tie", "tieblack", {92, 14, 3}, {100, 38, 22}, .3, f, .08);
    }
    save(v[2]); return 0;
}
