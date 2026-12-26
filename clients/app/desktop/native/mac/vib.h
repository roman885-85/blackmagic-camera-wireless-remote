// vib.h — барвистість на процесорі: запасний шлях, коли відеокарти (Metal) немає. Та сама формула, що й у chain.h (kernel finish):
// слабкі кольори підсилюються сильніше за насичені, яскравість не міняється. Кадр правиться на місці, UYVY або BGRA.
#pragma once
#include <dispatch/dispatch.h>
#include <algorithm>
#include <cstdint>
#include <thread>

static inline float vibGain(float r, float g, float b, float k) {
    const float mx = std::max(r, std::max(g, b)), mn = std::min(r, std::min(g, b));
    const float sat = mx > 1.0f ? std::min(1.0f, std::max(0.0f, (mx - mn) / mx)) : 0.0f; return 1.0f + k * (1.0f - sat);
}
static inline uint8_t vib8(float v, float lo, float hi) { return (uint8_t)(std::min(hi, std::max(lo, v)) + 0.5f); }

static void vibRow(uint8_t* c, int w, bool uyvy, float k, float kr, float kb) {
    const float kg = 1.0f - kr - kb, rv = 2 * (1 - kr) * 255 / 224, bu = 2 * (1 - kb) * 255 / 224;
    if (uyvy) for (int x = 0; x + 1 < w; x += 2, c += 4) {
        const float l = (((int)c[1] + c[3]) * 0.5f - 16) * (255.0f / 219), u = (float)c[0] - 128, v = (float)c[2] - 128, r = l + v * rv, b = l + u * bu, g = (l - kr * r - kb * b) / kg;
        const float a = vibGain(r, g, b, k); c[0] = vib8(128 + u * a, 16, 240); c[2] = vib8(128 + v * a, 16, 240);
    } else for (int x = 0; x < w; x++, c += 4) {
        const float b = c[0], g = c[1], r = c[2], l = kr * r + kg * g + kb * b, a = vibGain(r, g, b, k);
        c[0] = vib8(l + (b - l) * a, 0, 255); c[1] = vib8(l + (g - l) * a, 0, 255); c[2] = vib8(l + (r - l) * a, 0, 255);
    }
}
/** vib — −100…100; 0 — нічого не робить. */
static void vibrance(uint8_t* px, int w, int h, int stride, bool uyvy, int vib) {
    if (!vib) return;
    struct J { uint8_t* px; int w, h, stride, per; bool uyvy; float k, kr, kb; } j{px, w, h, stride, 0, uyvy, std::min(100, std::max(-100, vib)) / 100.0f, h > 576 ? 0.2126f : 0.299f, h > 576 ? 0.0722f : 0.114f};
    const int parts = std::max(1, std::min(4, (int)(std::thread::hardware_concurrency() / 2))); j.per = (h + parts - 1) / parts;
    dispatch_apply_f((size_t)parts, dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), &j, [](void* c, size_t i) {
        const J* q = (const J*)c; for (int y = (int)i * q->per; y < std::min(q->h, (int)(i + 1) * q->per); y++) vibRow(q->px + (size_t)y * q->stride, q->w, q->uyvy, q->k, q->kr, q->kb);
    });
}
