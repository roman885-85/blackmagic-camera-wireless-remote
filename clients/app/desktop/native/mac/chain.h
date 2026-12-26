// chain.h — обробка кадру на відеокарті (Metal). 23.12.2026: «обробку, яку можна перенести на графічний процесор, — перенести»
// і «картинка в програмі не відповідає тій, що йде в ефір».
//
// Одна цепочка для всіх споживачів: кадр із карти → шумодав → барвистість → з ОДНОГО Й ТОГО САМОГО результату: сигнал в ефір
// (NDI), картинка для вікна програми, NV12 для пульта (RTSP). Що видно у вікні — те й в ефірі. Процесор лише копіює кадр у
// спільну пам’ять і чекає; решту робить відеокарта. Сирий кадр (для автофокуса) сюди не входить — див. Pipeline.
//
// Шумодав рекурсивний у часі, як nr.h, але:
//   • попередній кадр зберігається з дробовою точністю (у 8 бітах дрібні різниці «залипали» й лишали плями);
//   • шум міряється окремо для темних і світлих ділянок (8 смуг яскравості);
//   • рух шукаємо і за самим пікселем, і за середнім 5×5 — слабкий рух видно крізь шум, «шлейфів» менше;
//   • де картинка рухається (там час не допоможе) — м’яке просторове згладжування, що не чіпає країв (рівні 2 і 3);
//   • перед округленням до 8 біт — невидимий «дизеринг», щоб на рівній стіні не з’являлися сходинки.
// Барвистість: слабкі кольори підсилюються сильніше за насичені; яскравість не міняється (множимо лише кольорові складові).
#pragma once
#import <Metal/Metal.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>

static const char* CHAIN_METAL = R"METAL(
#include <metal_stdlib>
using namespace metal;

struct P {
    uint w, h, stride, outStride;
    uint pw, ph, pstride, frame;
    uint nw, nh, nox, noy;               // nw×nh — картинка в кадрі NV12 (решта — поля)
    uint fresh, r0, r1, r2;
    float vib, a, kt, km;
    float spat, kr, kb, pad;
};
struct NS { float s[8]; float sc; float glob; float on; float pad; };          // шум: 8 смуг яскравості, колір, загальний; on = 0 — змінився весь кадр

constexpr sampler lin(coord::normalized, address::clamp_to_edge, filter::linear);
constant float C0 = 128.0 / 255.0, Y0 = 16.0 / 255.0;

static float3 rgb(float y, float2 c, constant P& p) {                            // Y'CbCr (відеодіапазон) → R'G'B' 0…1
    const float l = (y - Y0) * (255.0 / 219.0); const float2 q = (c - C0) * (255.0 / 224.0);
    const float r = l + q.y * 2.0 * (1.0 - p.kr), b = l + q.x * 2.0 * (1.0 - p.kb);
    return float3(r, (l - p.kr * r - p.kb * b) / (1.0 - p.kr - p.kb), b);
}
static float dith(uint2 g, uint f) { return (fract(52.9829189 * fract(dot(float2(g), float2(0.06711056, 0.00583715)) + float(f & 63) * 0.61803399)) - 0.5) * 0.84 + 0.5; }
static uchar b8(float v, float n) { return uchar(clamp(floor(v * 255.0 + n), 0.0, 255.0)); }

// ---- вхід → площини яскравості (w×h) і кольору (w/2×h)
kernel void load_uyvy(device const uchar4* in [[buffer(0)]], constant P& p [[buffer(1)]], texture2d<float, access::write> Y [[texture(0)]],
                      texture2d<float, access::write> C [[texture(1)]], uint2 g [[thread_position_in_grid]]) {
    const float4 v = float4(in[g.y * (p.stride / 4) + g.x]) / 255.0;            // U Y0 V Y1
    C.write(float4(v.x, v.z, 0, 0), g); Y.write(float4(v.y), uint2(g.x * 2, g.y)); Y.write(float4(v.w), uint2(g.x * 2 + 1, g.y));
}
kernel void load_bgra(device const uchar4* in [[buffer(0)]], constant P& p [[buffer(1)]], texture2d<float, access::write> Y [[texture(0)]],
                      texture2d<float, access::write> C [[texture(1)]], uint2 g [[thread_position_in_grid]]) {
    const uint o = g.y * (p.stride / 4) + g.x * 2; const float kg = 1.0 - p.kr - p.kb;
    float2 c = 0;
    for (uint i = 0; i < 2; i++) {
        const float3 v = float3(in[o + i].zyx) / 255.0; const float l = p.kr * v.x + kg * v.y + p.kb * v.z;
        c += float2((v.z - l) / (2.0 * (1.0 - p.kb)), (v.x - l) / (2.0 * (1.0 - p.kr)));
        Y.write(float4(Y0 + l * (219.0 / 255.0)), uint2(g.x * 2 + i, g.y));
    }
    C.write(float4(C0 + c * 0.5 * (224.0 / 255.0), 0, 0), g);
}

// ---- скільки шуму: гістограми |різниці з попереднім очищеним кадром| у рідких пікселях, крок 1/4 рівня
kernel void nr_hist(texture2d<float, access::read> Y [[texture(0)]], texture2d<float, access::read> H [[texture(1)]], texture2d<float, access::read> C [[texture(2)]],
                    texture2d<float, access::read> HC [[texture(3)]], device atomic_uint* hist [[buffer(0)]], constant P& p [[buffer(1)]], uint2 g [[thread_position_in_grid]]) {
    const uint2 q = min(g * 7 + uint2((g.y * 3 + p.frame) % 7, (g.x * 5 + p.frame * 2) % 7), uint2(p.w - 1, p.h - 1));
    const float y = Y.read(q).r;
    const uint band = min(7u, uint(y * 8.0)), d = min(255u, uint(abs(y - H.read(q).r) * 255.0 * 4.0));
    atomic_fetch_add_explicit(&hist[band * 256 + d], 1, memory_order_relaxed);
    const uint2 qc = uint2(q.x / 2, q.y); const uint dc = min(255u, uint(abs(C.read(qc).r - HC.read(qc).r) * 255.0 * 4.0));
    atomic_fetch_add_explicit(&hist[8 * 256 + dc], 1, memory_order_relaxed);
}
// нижня чверть |різниць|: для нормального розподілу p25 = 0,3186σ. Один потік.
kernel void nr_sigma(device uint* hist [[buffer(0)]], device NS& s [[buffer(1)]], constant P& p [[buffer(2)]]) {
    float est[9]; uint cnt[9]; uint all[256]; uint total = 0;
    for (uint i = 0; i < 256; i++) all[i] = 0;
    for (uint b = 0; b < 9; b++) {
        uint n = 0; for (uint i = 0; i < 256; i++) { n += hist[b * 256 + i]; if (b < 8) all[i] += hist[b * 256 + i]; }
        cnt[b] = n; if (b < 8) total += n;
        uint acc = 0, i = 0; while (i < 255 && acc + hist[b * 256 + i] < n / 4) { acc += hist[b * 256 + i]; i++; }
        const float in = n > 0 && hist[b * 256 + i] > 0 ? (float(n) / 4.0 - float(acc)) / float(hist[b * 256 + i]) : 0.5;
        est[b] = (float(i) + in) / 4.0 / 0.3186;
    }
    uint acc = 0, i = 0; while (i < 255 && acc + all[i] < total / 4) { acc += all[i]; i++; }
    const float g = (float(i) + 0.5) / 4.0 / 0.3186;
    s.on = p.fresh != 0 || g > 18.0 ? 0.0 : 1.0;                                 // майже всі пікселі змінились (поворот голови, зміна сцени) — це рух
    if (p.fresh != 0) { for (uint b = 0; b < 8; b++) s.s[b] = 4.0; s.sc = 2.0; s.glob = -1.0; }
    if (s.on > 0.5) {
        const float k = s.glob < 0.0 ? 1.0 : 0.15;                               // перша оцінка — одразу, далі згладжуємо
        s.glob = s.glob < 0.0 ? g : mix(s.glob, g, 0.15);
        for (uint b = 0; b < 8; b++) { const float e = cnt[b] >= 150 ? est[b] : s.glob; s.s[b] = clamp(mix(s.s[b], e, k), 0.7, 14.0); }
        s.sc = clamp(mix(s.sc, est[8], k), 0.5, 10.0);
    }
    for (uint j = 0; j < 9 * 256; j++) hist[j] = 0;
}
static float sig(device const NS& s, float y) {                                  // шум різниці для цієї яскравості (0…1)
    const float b = clamp(y * 8.0 - 0.5, 0.0, 7.0); const uint i = min(6u, uint(b)); return mix(s.s[i], s.s[i + 1], b - float(i)) / 255.0;
}

kernel void nr_y(texture2d<float, access::read> Y [[texture(0)]], texture2d<float, access::read> H [[texture(1)]], texture2d<float, access::write> O [[texture(2)]],
                 texture2d<float, access::write> W [[texture(3)]], constant P& p [[buffer(0)]], device const NS& s [[buffer(1)]], uint2 g [[thread_position_in_grid]]) {
    const float c = Y.read(g).r;
    if (p.fresh != 0) { O.write(float4(c), g); W.write(float4(0), g); return; }
    const float h = H.read(g).r, sg = sig(s, h); const int2 hi = int2(p.w - 1, p.h - 1);
    float m = 0;
    for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) { const uint2 q = uint2(clamp(int2(g) + int2(dx, dy), int2(0), hi)); m += Y.read(q).r - H.read(q).r; }
    const float M = max(abs(c - h) / (p.kt * sg), abs(m) / 25.0 / (p.km * sg));
    const float w = s.on * p.a * (1.0 - smoothstep(0.55, 1.0, M));
    float v = c;
    if (p.spat > 0.0 && w < p.a * 0.95) {                                        // рух: сусідні пікселі, близькі за яскравістю
        float a = 0, n = 0; const float r = 1.0 / (2.0 * 1.7 * 1.7 * sg * sg);
        for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) {
            const float q = Y.read(uint2(clamp(int2(g) + int2(dx, dy), int2(0), hi))).r; const float k = exp(-(q - c) * (q - c) * r - float(dx * dx + dy * dy) * 0.22); a += q * k; n += k;
        }
        v = mix(c, a / n, p.spat * (1.0 - w / p.a));
    }
    O.write(float4(mix(v, h, w)), g); W.write(float4(w), g);
}
kernel void nr_c(texture2d<float, access::read> C [[texture(0)]], texture2d<float, access::read> H [[texture(1)]], texture2d<float, access::write> O [[texture(2)]],
                 texture2d<float, access::read> W [[texture(3)]], constant P& p [[buffer(0)]], device const NS& s [[buffer(1)]], uint2 g [[thread_position_in_grid]]) {
    const float2 c = C.read(g).rg;
    if (p.fresh != 0) { O.write(float4(c, 0, 0), g); return; }
    const float2 h = H.read(g).rg; const int2 hi = int2(p.w / 2 - 1, p.h - 1); const float sg = s.sc / 255.0;
    float2 m = 0, a = 0; float n = 0; const float r = 1.0 / (2.0 * 2.5 * 2.5 * sg * sg);
    for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
        const uint2 q = uint2(clamp(int2(g) + int2(dx, dy), int2(0), hi)); const float2 v = C.read(q).rg; m += v - H.read(q).rg;
        const float2 e = v - c; const float k = exp(-dot(e, e) * r); a += v * k; n += k;
    }
    const float2 d = abs(m) / 9.0; const float M = max(d.x, d.y) / (p.km * 1.5 * sg);
    const float w = min(min(W.read(uint2(g.x * 2, g.y)).r, W.read(uint2(g.x * 2 + 1, g.y)).r), p.a * (1.0 - smoothstep(0.55, 1.0, M)));
    const float2 v = p.spat > 0.0 ? mix(c, a / n, p.spat * (1.0 - w / p.a)) : c;
    O.write(float4(mix(v, h, w), 0, 0), g);
}

// ---- барвистість і готовий кадр: площини для вікна та пульта, 8-бітний UYVY — в ефір
kernel void finish(texture2d<float, access::read> Y [[texture(0)]], texture2d<float, access::read> C [[texture(1)]], texture2d<float, access::write> FY [[texture(2)]],
                   texture2d<float, access::write> FC [[texture(3)]], device uchar4* out [[buffer(0)]], constant P& p [[buffer(1)]], uint2 g [[thread_position_in_grid]]) {
    const uint2 g0 = uint2(g.x * 2, g.y), g1 = uint2(g.x * 2 + 1, g.y);
    const float y0 = Y.read(g0).r, y1 = Y.read(g1).r; float2 c = C.read(g).rg;
    if (p.vib != 0.0) {
        const float3 u = rgb((y0 + y1) * 0.5, c, p); const float mx = max(max(u.x, u.y), u.z), mn = min(min(u.x, u.y), u.z);
        const float sat = mx > 0.004 ? clamp((mx - mn) / mx, 0.0, 1.0) : 0.0;
        c = clamp(C0 + (c - C0) * (1.0 + p.vib * (1.0 - sat)), 16.0 / 255.0, 240.0 / 255.0);
    }
    FY.write(float4(y0), g0); FY.write(float4(y1), g1); FC.write(float4(c, 0, 0), g);
    if (p.outStride != 0) {
        const float n0 = dith(g0, p.frame), n1 = dith(g1, p.frame);
        out[g.y * (p.outStride / 4) + g.x] = uchar4(b8(c.x, n0), b8(y0, n0), b8(c.y, n1), b8(y1, n1));
    }
}

// ---- вікно: BGRA потрібного розміру (середнє по площі)
kernel void preview(texture2d<float> Y [[texture(0)]], texture2d<float> C [[texture(1)]], device uchar4* out [[buffer(0)]], constant P& p [[buffer(1)]], uint2 g [[thread_position_in_grid]]) {
    const float2 k = float2(float(p.w) / float(p.pw), float(p.h) / float(p.ph)); const uint2 n = uint2(clamp(ceil(k - 0.02), 1.0, 4.0));
    float y = 0; float2 c = 0;
    for (uint j = 0; j < n.y; j++) for (uint i = 0; i < n.x; i++) {
        const float2 u = (float2(g) + (float2(i, j) + 0.5) / float2(n)) / float2(p.pw, p.ph);
        y += Y.sample(lin, u).r; c += C.sample(lin, u + float2(0.5 / float(p.w), 0)).rg;
    }
    const float q = 1.0 / float(n.x * n.y); const float3 v = clamp(rgb(y * q, c * q, p), 0.0, 1.0) * 255.0 + 0.5;
    out[g.y * (p.pstride / 4) + g.x] = uchar4(uchar(v.z), uchar(v.y), uchar(v.x), 255);
}
// ---- пульт: NV12 1280×720 (поля чорні)
static float2 nvpos(float2 q, constant P& p) { return (q - float2(p.nox, p.noy)) / float2(p.nw, p.nh); }
kernel void nv_y(texture2d<float> Y [[texture(0)]], device uchar* out [[buffer(0)]], constant P& p [[buffer(1)]], uint2 g [[thread_position_in_grid]]) {
    float v = 0; bool in = g.x >= p.nox && g.y >= p.noy && g.x < p.nox + p.nw && g.y < p.noy + p.nh;
    if (in) for (uint j = 0; j < 2; j++) for (uint i = 0; i < 2; i++) v += Y.sample(lin, nvpos(float2(g) + (float2(i, j) + 0.5) * 0.5, p)).r * 0.25;
    out[g.y * 1280 + g.x] = in ? uchar(clamp(v * 255.0 + 0.5, 0.0, 255.0)) : uchar(16);
}
kernel void nv_c(texture2d<float> C [[texture(0)]], device uchar2* out [[buffer(0)]], constant P& p [[buffer(1)]], uint2 g [[thread_position_in_grid]]) {
    const uint2 q = g * 2; float2 v = 0; bool in = q.x >= p.nox && q.y >= p.noy && q.x < p.nox + p.nw && q.y < p.noy + p.nh;
    if (in) for (uint j = 0; j < 2; j++) for (uint i = 0; i < 2; i++) v += C.sample(lin, nvpos(float2(q) + float2(float(i), float(j) + 0.5), p) + float2(0.5 / float(p.w), 0)).rg * 0.25;
    out[g.y * 640 + g.x] = in ? uchar2(clamp(v * 255.0 + 0.5, 0.0, 255.0)) : uchar2(128);
}
)METAL";

class Chain {
public:
    static const int NVW = 1280, NVH = 720;
    struct Job {
        id<MTLBuffer> in = nil; int w = 0, h = 0, stride = 0; bool uyvy = true;
        int nr = 0, vib = 0;                                      // шумодав 0…3, барвистість −100…100
        bool fields = false, preRaw = false;                      // черезрядковий сигнал; у вікно — кадр без обробки («як з камери»)
        id<MTLBuffer> out = nil; int outStride = 0;               // UYVY в ефір (nil — не треба)
        id<MTLBuffer> pre = nil; size_t preAt = 0; int pw = 0, ph = 0;       // BGRA для вікна
        id<MTLBuffer> nv = nil;                                   // NV12: Y 1280×720, далі CbCr
    };
    std::string why, name;                                        // чому відеокарта не працює; її назва
    double gpuMs = 0; float noise = 0;                            // останній кадр: час на відеокарті, оцінка шуму

    /** Підготувати відеокарту; false — обробка лишається процесору. */
    bool init() {
        std::lock_guard<std::mutex> g(m); if (dev) return good;
        @autoreleasepool {
            dev = MTLCreateSystemDefaultDevice(); if (!dev) { why = "no metal"; return false; }
            name = dev.name.UTF8String ?: "";
            bool fam = false; if (@available(macOS 10.15, *)) fam = [dev supportsFamily:MTLGPUFamilyMac2] || [dev supportsFamily:MTLGPUFamilyApple4];
            if (!fam || getenv("BMPCC_NO_GPU")) { why = "gpu family"; return false; }      // дуже старі відеокарти — усе робить процесор
            NSError* e = nil; id<MTLLibrary> lib = [dev newLibraryWithSource:[NSString stringWithUTF8String:CHAIN_METAL] options:nil error:&e];
            if (!lib) { why = e.localizedDescription.UTF8String ?: "shader"; fprintf(stderr, "[chain] %s\n", why.c_str()); return false; }
            q = [dev newCommandQueue];
            const char* names[K_N] = {"load_uyvy", "load_bgra", "nr_hist", "nr_sigma", "nr_y", "nr_c", "finish", "preview", "nv_y", "nv_c"};
            for (int i = 0; i < K_N; i++) {
                id<MTLFunction> f = [lib newFunctionWithName:[NSString stringWithUTF8String:names[i]]];
                pso[i] = f ? [dev newComputePipelineStateWithFunction:f error:&e] : nil;
                if (!pso[i]) { why = std::string(names[i]) + ": " + (e.localizedDescription.UTF8String ?: "?"); fprintf(stderr, "[chain] %s\n", why.c_str()); return false; }
            }
            hist = [dev newBufferWithLength:9 * 256 * 4 options:MTLResourceStorageModeShared]; memset(hist.contents, 0, hist.length);
            state = [dev newBufferWithLength:64 options:MTLResourceStorageModeShared]; memset(state.contents, 0, state.length);
            good = q && hist && state;
        }
        return good;
    }
    bool ok() const { return good; }
    id<MTLBuffer> alloc(size_t n) { return [dev newBufferWithLength:n options:MTLResourceStorageModeShared]; }
    void forget() { fresh = true; }                               // попередній кадр більше не потрібен (пауза, інше джерело)

    /** Виконати всі потрібні проходи одним завданням і дочекатися. false — збій відеокарти (кадр обробить процесор). */
    bool run(const Job& j) {
        if (!good || !j.in || j.w < 16 || j.h < 16) return false;
        @autoreleasepool {
            const int w = j.w & ~1, h = j.h;
            if (w != tw || h != th) { if (!textures(w, h)) return false; fresh = true; }
            const int nr = std::min(3, std::max(0, j.nr));
            if (nr != lastNr) { fresh = true; lastNr = nr; }
            static const float A[4] = {0, 0.55f, 0.75f, 0.87f}, KT[4] = {0, 3.0f, 3.4f, 3.8f}, KM[4] = {0, 1.0f, 1.15f, 1.3f}, SP[4] = {0, 0, 0.55f, 0.85f};
            Par p{}; p.w = (uint)w; p.h = (uint)h; p.stride = (uint)j.stride; p.outStride = j.out ? (uint)j.outStride : 0; p.pw = (uint)j.pw; p.ph = (uint)j.ph; p.pstride = (uint)j.pw * 4;
            p.frame = ++frameNo; p.fresh = fresh ? 1 : 0; p.vib = std::min(100, std::max(-100, j.vib)) / 100.0f;
            p.a = A[nr]; p.kt = KT[nr]; p.km = KM[nr]; p.spat = j.fields ? 0 : SP[nr];      // у черезрядковому сусідні рядки — з різних моментів
            if (h > 576) { p.kr = 0.2126f; p.kb = 0.0722f; } else { p.kr = 0.299f; p.kb = 0.114f; }
            if ((long long)w * NVH > (long long)h * NVW) { p.nw = NVW; p.nh = (uint)((long long)NVW * h / w) & ~1u; } else { p.nh = NVH; p.nw = (uint)((long long)NVH * w / h) & ~1u; }
            p.nox = ((NVW - p.nw) / 2) & ~1u; p.noy = ((NVH - p.nh) / 2) & ~1u;

            id<MTLCommandBuffer> cb = [q commandBuffer]; id<MTLComputeCommandEncoder> e = [cb computeCommandEncoder]; if (!e) return false;
            auto go = [&](int k, int gw, int gh) {
                [e setComputePipelineState:pso[k]]; const NSUInteger tg = pso[k].threadExecutionWidth, tH = std::max<NSUInteger>(1, std::min<NSUInteger>(8, pso[k].maxTotalThreadsPerThreadgroup / tg));
                [e dispatchThreads:MTLSizeMake(gw, gh, 1) threadsPerThreadgroup:MTLSizeMake(std::min<NSUInteger>(tg, gw), std::min<NSUInteger>(tH, gh), 1)];
            };
            auto tex = [&](std::initializer_list<id<MTLTexture>> t) { NSUInteger i = 0; for (id<MTLTexture> x : t) [e setTexture:x atIndex:i++]; };
            [e setBuffer:j.in offset:0 atIndex:0]; [e setBytes:&p length:sizeof p atIndex:1]; tex({Y, C}); go(j.uyvy ? K_LU : K_LB, w / 2, h);
            id<MTLTexture> ry = Y, rc = C;
            if (nr > 0) {
                id<MTLTexture> hy = HY[cur], hc = HC[cur], ny = HY[cur ^ 1], nc = HC[cur ^ 1];
                if (!fresh) { [e setBuffer:hist offset:0 atIndex:0]; [e setBytes:&p length:sizeof p atIndex:1]; tex({Y, hy, C, hc}); go(K_HIST, w / 7, h / 7); }
                [e setBuffer:hist offset:0 atIndex:0]; [e setBuffer:state offset:0 atIndex:1]; [e setBytes:&p length:sizeof p atIndex:2]; go(K_SIGMA, 1, 1);
                [e setBytes:&p length:sizeof p atIndex:0]; [e setBuffer:state offset:0 atIndex:1]; tex({Y, hy, ny, WT}); go(K_NY, w, h);
                tex({C, hc, nc, WT}); go(K_NC, w / 2, h);
                cur ^= 1; ry = ny; rc = nc;
            }
            [e setBuffer:j.out ? j.out : hist offset:0 atIndex:0]; [e setBytes:&p length:sizeof p atIndex:1]; tex({ry, rc, FY, FC}); go(K_FIN, w / 2, h);
            if (j.pre) { [e setBuffer:j.pre offset:j.preAt atIndex:0]; if (j.preRaw) tex({Y, C}); else tex({FY, FC}); go(K_PRE, j.pw, j.ph); }
            if (j.nv) { [e setBuffer:j.nv offset:0 atIndex:0]; tex({FY}); go(K_VY, NVW, NVH); [e setBuffer:j.nv offset:(size_t)NVW * NVH atIndex:0]; tex({FC}); go(K_VC, NVW / 2, NVH / 2); }
            [e endEncoding]; [cb commit]; [cb waitUntilCompleted];
            if (cb.status != MTLCommandBufferStatusCompleted) {
                fresh = true; why = cb.error.localizedDescription.UTF8String ?: "gpu"; fprintf(stderr, "[chain] %s\n", why.c_str());
                if (++errors >= 5) good = false;
                return false;
            }
            errors = 0; fresh = false; gpuMs = (cb.GPUEndTime - cb.GPUStartTime) * 1000; noise = nr > 0 ? ((float*)state.contents)[9] : 0;
        }
        return true;
    }

private:
    struct Par { uint w, h, stride, outStride, pw, ph, pstride, frame, nw, nh, nox, noy, fresh, r0, r1, r2; float vib, a, kt, km, spat, kr, kb, pad; };
    enum { K_LU, K_LB, K_HIST, K_SIGMA, K_NY, K_NC, K_FIN, K_PRE, K_VY, K_VC, K_N };
    std::mutex m; std::atomic<bool> good{false}; bool fresh = true; int lastNr = 0, tw = 0, th = 0, cur = 0, errors = 0; uint frameNo = 0;
    id<MTLDevice> dev = nil; id<MTLCommandQueue> q = nil; id<MTLComputePipelineState> pso[K_N] = {}; id<MTLBuffer> hist = nil, state = nil;
    id<MTLTexture> Y = nil, C = nil, HY[2] = {}, HC[2] = {}, WT = nil, FY = nil, FC = nil;

    bool textures(int w, int h) {
        auto mk = [&](MTLPixelFormat f, int tw_, int th_) {
            MTLTextureDescriptor* d = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:f width:tw_ height:th_ mipmapped:NO];
            d.storageMode = MTLStorageModePrivate; d.usage = MTLTextureUsageShaderRead | MTLTextureUsageShaderWrite; return [dev newTextureWithDescriptor:d];
        };
        Y = mk(MTLPixelFormatR16Float, w, h); C = mk(MTLPixelFormatRG16Float, w / 2, h); WT = mk(MTLPixelFormatR16Float, w, h);
        FY = mk(MTLPixelFormatR16Float, w, h); FC = mk(MTLPixelFormatRG16Float, w / 2, h);
        for (int i = 0; i < 2; i++) { HY[i] = mk(MTLPixelFormatR16Float, w, h); HC[i] = mk(MTLPixelFormatRG16Float, w / 2, h); }
        const bool all = Y && C && WT && FY && FC && HY[0] && HY[1] && HC[0] && HC[1];
        tw = all ? w : 0; th = all ? h : 0; return all;
    }
};
