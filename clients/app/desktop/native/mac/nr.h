// nr.h — шумодав для кадрів, що йдуть у NDI (програмний сплітер). 06.12.2026, «шумодав має працювати й далі в ефір».
//
// Той самий алгоритм, що й у вікні програми (shared/.../ui/Denoise.kt): рекурсивний у часі, з порогом руху від оцінки шуму.
// Кожен піксель змішується з уже очищеним попереднім кадром, вага залежить від різниці між кадрами: шум (малі різниці)
// усереднюється, рух і краї (великі різниці) беруться з нового кадру як є — без «шлейфів». Поріг руху — від самого шуму:
// з нижньої чверті різниць рідких пікселів кожного кадру оцінюється, яка різниця ще «шум». Майже вся картинка змінилась
// (поворот голови, зміна сцени) — кадр іде як є.
//
// Тут він працює на повному СИРОМУ кадрі в потоці відправлення NDI (Share::sendLoop), тож захоплення й вікно не гальмує.
// Кадр правиться на місці. Формати: UYVY (8-бітний YUV карти DeckLink: U0 Y0 V0 Y1 на два пікселі) і BGRA/BGRX (камери,
// RGB-вхід, тестова таблиця). У UYVY «пікселем» для ваги є пара пікселів (4 байти): різниця — найбільша за U, Y0, V, Y1,
// шум міряється за яскравістю (Y0). Кадр на екран у вікно ця структура не чіпає: там свій шумодав (Denoise.kt).
#pragma once
#include <dispatch/dispatch.h>
#include <stdint.h>
#include <string.h>
#include <algorithm>
#include <thread>
#include <vector>

class NoiseReducer {
public:
    enum Kind { UYVY, BGRA };

    double lastSigma = 0; int lastThreshold = 0;                 // для перевірки: оцінка шуму й поріг останнього кадру

    bool active() const { return lvl != 0; }
    void reset() { prev.clear(); w = h = lvl = 0; sigma = -1; }

    // level 0 — вимкнено (попередній кадр забувається); 1…3 — слабкий, середній, сильний. stride — байтів у рядку кадру.
    void apply(uint8_t* px, int width, int height, int stride, Kind k, int level) {
        if (level < 1 || level > 3) { if (lvl != 0) reset(); return; }
        if (width <= 0 || height <= 0) return;
        const size_t rb = (size_t)width * (k == UYVY ? 2 : 4);                 // корисних байтів у рядку
        if ((size_t)stride < rb) return;
        const size_t n = rb * (size_t)height;
        if (width != w || height != h || level != lvl || k != kind || prev.size() != n) {   // початок, інший розмір, формат чи рівень — спершу кадр як є
            prev.resize(n);
            take(px, stride, rb);
            w = width; h = height; lvl = level; kind = k; sigma = -1;
            return;
        }

        // 1. Скільки шуму: нижня чверть |різниці| (зелений у BGRA, яскравість Y0 в UYVY — байт +1) у рідких пікселях;
        //    p25 модуля нормального розподілу = 0,3186σ.
        int hist[256] = {0}; int cnt = 0;
        for (size_t s = 4 * 7; s + 4 <= n; s += 4 * 61) {
            const size_t y = s / rb, x = s % rb;
            const int d = (int)px[y * (size_t)stride + x + 1] - (int)prev[s + 1];
            hist[d < 0 ? -d : d]++; cnt++;
        }
        if (cnt < 16) { take(px, stride, rb); return; }
        int acc = 0, q = 0;
        while (q < 255 && acc + hist[q] < cnt / 4) { acc += hist[q]; q++; }
        const double est = (q + 0.5) / 0.3186;
        if (est > MOTION) { take(px, stride, rb); return; }                     // змінилась майже вся картинка — це рух, а не шум
        sigma = sigma < 0 ? est : sigma * 0.8 + est * 0.2;
        const double sg = std::min(12.0, std::max(1.2, sigma));

        // 2. Поріг і вага: до t0 — повна частка попереднього кадру A, від t0 до t — спадає до нуля
        const int t = std::min(60, std::max(4, (int)(KT[level] * sg)));
        const int t0 = t * 6 / 10, a = A[level];
        for (int d = 0; d < 256; d++) lut[d] = d <= t0 ? a : d >= t ? 0 : (t - d) * a / (t - t0);
        lastSigma = sg; lastThreshold = t;

        Job j{this, px, stride, rb, t, k == UYVY, 0, height};
        const int parts = par();
        if (parts <= 1 || n < (1u << 20)) { rows(j, 0, height); return; }
        j.per = (height + parts - 1) / parts;                                    // кадр ділиться на смуги рядків: пікселі незалежні
        dispatch_apply_f((size_t)parts, dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), &j, [](void* c, size_t i) {
            Job* jb = (Job*)c;
            const int y0 = (int)i * jb->per, y1 = std::min(jb->h, y0 + jb->per);
            if (y0 < y1) jb->self->rows(*jb, y0, y1);
        });
    }

private:
    struct Job { NoiseReducer* self; uint8_t* px; int stride; size_t rb; int t; bool uyvy; int per; int h; };

    std::vector<uint8_t> prev;                                   // попередній ОЧИЩЕНИЙ кадр, рядки щільно (rb байтів)
    int w = 0, h = 0, lvl = 0; Kind kind = BGRA;
    double sigma = -1;                                           // оцінка «розкиду шумової різниці» (рівнів із 255), згладжена в часі
    int lut[256];                                                // вага попереднього кадру (0…255) за різницею
    static constexpr double MOTION = 18.0;                       // оцінка вище — майже всі пікселі змінились: кадр без обробки
    static constexpr double KT[4] = {0.0, 2.8, 3.4, 4.0};        // поріг різниці в одиницях шуму: слабкий, середній, сильний
    static constexpr int A[4] = {0, 128, 179, 217};              // найбільша частка попереднього кадру, у 1/256: 0,50 / 0,70 / 0,85

    static int par() { static const int p = std::max(1, std::min(4, (int)(std::thread::hardware_concurrency() / 2))); return p; }

    void take(const uint8_t* px, int stride, size_t rb) {        // кадр стає «попереднім» як є (prev уже потрібного розміру)
        const size_t count = prev.size() / rb;
        for (size_t y = 0; y < count; y++) memcpy(&prev[y * rb], px + y * (size_t)stride, rb);
    }

    void rows(const Job& j, int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            uint8_t* c = j.px + (size_t)y * j.stride;
            uint8_t* p = &prev[(size_t)y * j.rb];
            if (j.uyvy) rowUYVY(c, p, (int)j.rb, j.t); else rowBGRA(c, p, (int)(j.rb / 4), j.t);
        }
    }

    void rowBGRA(uint8_t* c, uint8_t* p, int count, int t) {
        const int* L = lut;
        for (int x = 0; x < count; x++, c += 4, p += 4) {
            const int db = (int)c[0] - p[0], dg = (int)c[1] - p[1], dr = (int)c[2] - p[2];
            const int ab = db < 0 ? -db : db, ag = dg < 0 ? -dg : dg, ar = dr < 0 ? -dr : dr;
            const int d = std::max(ab, std::max(ag, ar));
            if (d >= t) { p[0] = c[0]; p[1] = c[1]; p[2] = c[2]; }               // рух чи край: беремо новий кадр
            else {                                                               // шум: підмішуємо попередній
                const int wgt = L[d];
                const uint8_t ob = (uint8_t)(c[0] - ((db * wgt + 128) >> 8));
                const uint8_t og = (uint8_t)(c[1] - ((dg * wgt + 128) >> 8));
                const uint8_t orr = (uint8_t)(c[2] - ((dr * wgt + 128) >> 8));
                c[0] = p[0] = ob; c[1] = p[1] = og; c[2] = p[2] = orr;
            }
        }
    }

    void rowUYVY(uint8_t* c, uint8_t* p, int bytes, int t) {
        const int* L = lut;
        for (int i = 0; i + 4 <= bytes; i += 4) {
            const int d0 = (int)c[i] - p[i], d1 = (int)c[i + 1] - p[i + 1], d2 = (int)c[i + 2] - p[i + 2], d3 = (int)c[i + 3] - p[i + 3];
            const int a0 = d0 < 0 ? -d0 : d0, a1 = d1 < 0 ? -d1 : d1, a2 = d2 < 0 ? -d2 : d2, a3 = d3 < 0 ? -d3 : d3;
            const int d = std::max(std::max(a0, a1), std::max(a2, a3));
            if (d >= t) { memcpy(p + i, c + i, 4); }                              // рух чи край
            else {
                const int wgt = L[d];
                const uint8_t o0 = (uint8_t)(c[i] - ((d0 * wgt + 128) >> 8)), o1 = (uint8_t)(c[i + 1] - ((d1 * wgt + 128) >> 8));
                const uint8_t o2 = (uint8_t)(c[i + 2] - ((d2 * wgt + 128) >> 8)), o3 = (uint8_t)(c[i + 3] - ((d3 * wgt + 128) >> 8));
                c[i] = p[i] = o0; c[i + 1] = p[i + 1] = o1; c[i + 2] = p[i + 2] = o2; c[i + 3] = p[i + 3] = o3;
            }
        }
    }
};
