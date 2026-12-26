// Перевірка шумодава для NDI (nr.h) на синтетичних кадрах, без карти, камери й мережі — ті самі сцени, що в DenoiseBench.kt
// (шумодав вікна), тож числа можна порівнювати: ./nr-test  (збірка: tools/nr-test.sh)
//  1) нерухома сцена + шум на кожному кадрі: скільки шуму лишилось (середньоквадратична похибка до чистого кадру);
//  2) яскравий квадрат їде по тлу: чи є «шлейф»;  2б) панорама по текстурі;  3) повільне затемнення: відставання;
//  4) швидкість, мс на кадр (з копією кадру).
// Кожен сценарій — і для BGRA, і для UYVY.
#include "../nr.h"
#include <chrono>
#include <cmath>
#include <cstdio>
#include <random>

static std::mt19937 rng(7);
static std::normal_distribution<double> gauss(0.0, 1.0);

struct Fmt { NoiseReducer::Kind kind; const char* name; int bpp; };           // bpp — байтів на піксель
static const Fmt FMT[2] = {{NoiseReducer::BGRA, "BGRA", 4}, {NoiseReducer::UYVY, "UYVY", 2}};

static std::vector<uint8_t> cleanScene(const Fmt& f, int W, int H) {
    std::vector<uint8_t> a((size_t)W * H * f.bpp);
    for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
        if (f.kind == NoiseReducer::BGRA) {
            uint8_t* p = &a[((size_t)y * W + x) * 4];
            p[0] = 40 + x * 120 / W; p[1] = 60 + y * 100 / H; p[2] = 80 + ((x + y) & 63); p[3] = 255;
        } else {                                                  // U0 Y0 V0 Y1
            uint8_t* p = &a[((size_t)y * W + (x & ~1)) * 2];
            if (x & 1) p[3] = 60 + y * 100 / H + ((x + y) & 15);
            else { p[0] = 90 + x * 60 / W; p[1] = 60 + y * 100 / H + ((x + y) & 15); p[2] = 120 + ((x + y) & 31); }
        }
    }
    return a;
}
static bool isAlpha(const Fmt& f, size_t i) { return f.kind == NoiseReducer::BGRA && i % 4 == 3; }
static std::vector<uint8_t> noisy(const Fmt& f, const std::vector<uint8_t>& src, double sigma) {
    std::vector<uint8_t> a = src;
    for (size_t i = 0; i < a.size(); i++) if (!isAlpha(f, i)) a[i] = (uint8_t)std::min(255, std::max(0, (int)a[i] + (int)(gauss(rng) * sigma)));
    return a;
}
static double rms(const Fmt& f, const std::vector<uint8_t>& a, const std::vector<uint8_t>& b) {
    double s = 0; size_t n = 0;
    for (size_t i = 0; i < a.size(); i++) if (!isAlpha(f, i)) { const int d = (int)a[i] - b[i]; s += d * d; n++; }
    return std::sqrt(s / n);
}
static void apply(NoiseReducer& nr, const Fmt& f, std::vector<uint8_t>& fr, int W, int H, int level) {
    nr.apply(fr.data(), W, H, W * f.bpp, f.kind, level);
}

int main() {
    const int W = 1280, H = 720;
    int bad = 0;
    for (const Fmt& f : FMT) {
        printf("==================== %s ====================\n", f.name);
        const auto base = cleanScene(f, W, H);
        printf("1) нерухома сцена, шум σ: похибка до чистого кадру (останні 10 з 40)\n");
        double e6[4] = {0};
        for (double sig : {6.0, 10.0, 3.0}) {
            printf("   σ=%-4.0f", sig);
            for (int lvl = 0; lvl <= 3; lvl++) {
                NoiseReducer nr; double acc = 0; int cnt = 0;
                for (int k = 0; k < 40; k++) { auto fr = noisy(f, base, sig); apply(nr, f, fr, W, H, lvl); if (k >= 30) { acc += rms(f, fr, base); cnt++; } }
                printf("  рівень %d: %5.2f", lvl, acc / cnt);
                if (sig == 6.0) e6[lvl] = acc / cnt;
            }
            printf("\n");
        }
        if (!(e6[1] < e6[0] * 0.85 && e6[2] < e6[1] * 0.85 && e6[3] < e6[2] * 0.85)) { printf("   !! шум при σ=6 не спадає з рівнем\n"); bad++; }

        printf("2) квадрат 160×160 їде 8 пікс/кадр по тлу (без шуму): «шлейф» = пікселів тла позаду квадрата, що відрізняються від чистого > 3\n");
        for (int lvl = 1; lvl <= 3; lvl++) {
            NoiseReducer nr; int ghost = 0; bool same = false; const int sq = 160;
            for (int k = 0; k < 30; k++) {
                auto fr = base; const int x0 = 100 + k * 8;
                for (int y = 300; y < 300 + sq; y++) for (int x = x0; x < x0 + sq; x++) {
                    if (f.kind == NoiseReducer::BGRA) { uint8_t* p = &fr[((size_t)y * W + x) * 4]; p[0] = p[1] = p[2] = 230; }
                    else { uint8_t* p = &fr[((size_t)y * W + (x & ~1)) * 2]; if (x & 1) p[3] = 230; else { p[0] = 128; p[1] = 230; p[2] = 128; } }
                }
                const auto cur = fr; apply(nr, f, fr, W, H, lvl);
                if (k == 29) {
                    for (int y = 300; y < 300 + sq; y++) for (int x = x0 - 80; x < x0; x++) {
                        const size_t i = f.kind == NoiseReducer::BGRA ? ((size_t)y * W + x) * 4 : ((size_t)y * W + (x & ~1)) * 2 + ((x & 1) ? 3 : 1);
                        if (std::abs((int)fr[i] - base[i]) > 3) ghost++;
                    }
                    const size_t ci = f.kind == NoiseReducer::BGRA ? ((size_t)(300 + 80) * W + x0 + 80) * 4 : ((size_t)(300 + 80) * W + ((x0 + 80) & ~1)) * 2 + 1;
                    same = fr[ci] == cur[ci];
                }
            }
            printf("   рівень %d: піксель квадрата не змінений: %s, шлейф: %d пікс.\n", lvl, same ? "true" : "false", ghost);
            if (ghost > 40 || !same) { printf("   !! шлейф або зміна руху\n"); bad++; }
        }

        printf("2б) панорама по текстурі: уся картинка їде на 3 пікс/кадр, шум σ=4; похибка до справжнього кадру\n");
        auto textured = [&](int shift) {
            auto a = base;
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                const int v = (((x + shift) * 7 + y * 13) & 63) - 32;
                if (f.kind == NoiseReducer::BGRA) { uint8_t* p = &a[((size_t)y * W + x) * 4]; for (int c = 0; c < 3; c++) p[c] = (uint8_t)std::min(255, std::max(0, (int)p[c] + v)); }
                else { uint8_t* p = &a[((size_t)y * W + (x & ~1)) * 2]; const int j = (x & 1) ? 3 : 1; p[j] = (uint8_t)std::min(255, std::max(0, (int)p[j] + v)); }
            }
            return a;
        };
        printf("  ");
        for (int lvl = 0; lvl <= 3; lvl++) {
            NoiseReducer nr; double acc = 0; int cnt = 0;
            for (int k = 0; k < 30; k++) { const auto truth = textured(k * 3); auto fr = noisy(f, truth, 4.0); apply(nr, f, fr, W, H, lvl); if (k >= 20) { acc += rms(f, fr, truth); cnt++; } }
            printf("  рівень %d: %5.2f", lvl, acc / cnt);
        }
        printf("\n");

        printf("3) повільне затемнення 0,3 рівня/кадр: відставання після 60 кадрів\n  ");
        for (int lvl = 1; lvl <= 3; lvl++) {
            NoiseReducer nr; double lag = 0;
            for (int k = 0; k < 60; k++) {
                auto fr = base; const int dim = (int)(k * 0.3);
                for (size_t i = 0; i < fr.size(); i++) if (!isAlpha(f, i)) fr[i] = (uint8_t)std::max(0, (int)fr[i] - dim);
                const auto truth = fr; apply(nr, f, fr, W, H, lvl);
                if (k == 59) lag = rms(f, fr, truth);
            }
            printf("  рівень %d: %.2f", lvl, lag);
        }
        printf(" рівнів\n");

        printf("4) швидкість, мс на кадр (з копією кадру)\n");
        for (auto [w, h] : {std::pair<int, int>{1280, 720}, {1920, 1080}, {3840, 2160}}) {
            std::vector<uint8_t> src((size_t)w * h * f.bpp);
            for (auto& b : src) b = (uint8_t)rng();
            for (int lvl = 1; lvl <= 3; lvl++) {
                NoiseReducer nr; auto fr = src;
                for (int k = 0; k < 5; k++) { fr = src; nr.apply(fr.data(), w, h, w * f.bpp, f.kind, lvl); }
                const auto t0 = std::chrono::steady_clock::now(); const int reps = 15;
                for (int k = 0; k < reps; k++) { fr = src; nr.apply(fr.data(), w, h, w * f.bpp, f.kind, lvl); }
                const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count() / reps;
                printf("   %d×%d рівень %d: %.1f мс\n", w, h, lvl, ms);
            }
        }
    }

    // відступ у рядку (stride > ширини): рядки й відступи не мають змішуватись
    {
        const int w = 64, h = 32, stride = 64 * 4 + 32;
        std::vector<uint8_t> a((size_t)stride * h, 77), b;
        NoiseReducer nr; int touched = 0;
        for (int k = 0; k < 6; k++) { b = a; for (int y = 0; y < h; y++) for (int i = 0; i < w * 4; i++) b[(size_t)y * stride + i] = (uint8_t)(100 + (int)(gauss(rng) * 3)); nr.apply(b.data(), w, h, stride, NoiseReducer::BGRA, 2); }
        for (int y = 0; y < h; y++) for (int i = w * 4; i < stride; i++) if (b[(size_t)y * stride + i] != 77) touched++;
        printf("відступ у рядку: змінено байтів відступу: %d\n", touched);
        if (touched) bad++;
    }
    printf(bad ? "ПОМИЛОК: %d\n" : "усе гаразд (%d)\n", bad);
    return bad ? 1 : 0;
}
