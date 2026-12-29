// Модель панелі ILI9341 для перевірки переходів між сторінками (slide_test.cpp): час у мікросекундах, розгортка 324 рядки
// уздовж x (у повернутого екрана — у зворотний бік), зміщення прокрутки 37h діє з початку кадру, DMA пише пікселі поступово.
#pragma once
#include <functional>
#include <vector>
struct PanelFrame { int vsp; double t; std::vector<uint16_t> px; };
struct TFT_eSPI {
  static constexpr int W = 320, H = 240, N = 324, PORCH = 2;
  double us = 0, T = 16340, F = 0, fetch = 0; int line = 0, vsp = 0, latched = 0, rot = 1; bool flip = false, record = false;
  int scanMode = 1;                                            // 1 — рядок читається (параметри 1 і 2), 0 — завжди нуль, 2 — шум
  std::vector<uint16_t> g = std::vector<uint16_t>(W * H), cur = std::vector<uint16_t>(W * H);
  std::vector<PanelFrame> frames;
  struct { int x, y, w, h; double t0 = 0; size_t done = 0, n = 0; const uint16_t* src = nullptr; std::vector<uint16_t> copy; } d;
  bool raced = false, writing = false; uint8_t cmd = 0; std::vector<uint8_t> args; std::function<void(double)> hit;
  static constexpr double PX = 0.4;                            // 16 біт на 40 МГц
  void dmaTo(double t) {
    if (d.done >= d.n) return;
    size_t k = t <= d.t0 ? 0 : (size_t)((t - d.t0) / PX); if (k > d.n) k = d.n;
    for (; d.done < k; d.done++) {
      if (d.src[d.done] != d.copy[d.done]) raced = true;       // буфер змінили, поки він ішов по шині
      const int a = d.x + d.done % d.w, b = d.y + d.done / d.w;      // a — швидка координата вікна, b — повільна
      if (rot == 1 || rot == 3) g[(size_t)b * W + a] = d.copy[d.done];
      else g[(size_t)a * W + (rot == 6 ? b : W - 1 - b)] = d.copy[d.done];   // портретний порядок: рядками панелі
    }
  }
  void to(double t) {                                          // прожити до моменту t
    for (;;) {
      const double tl = F + (line - (line > 0 ? fetch : 0)) * T / N;
      if (tl > t) break;
      dmaTo(tl);
      if (line == 0) latched = vsp;
      const int l = line - PORCH;
      if (l >= 0 && l < W) { const int m = (l + latched) % W, x = flip ? W - 1 - l : l, xm = flip ? W - 1 - m : m; for (int y = 0; y < H; y++) cur[(size_t)y * W + x] = g[(size_t)y * W + xm]; }
      if (++line == N) { if (record) frames.push_back({latched, F, cur}); line = 0; F += T; }
    }
    dmaTo(t);
    us = t;
  }
  void spend(double t) { to(us + t); }
  void init() {} void setRotation(int r) { dmaWait(); spend(3); rot = r; if (r == 1 || r == 3) flip = r == 3; else if ((r == 6) == flip) { printf("  ✗ setRotation(%d)\n", r); exit(1); } } void invertDisplay(bool) {} void fillScreen(int) {} void initDMA() {}
  void startWrite() { spend(4); writing = true; } void endWrite() { dmaWait(); spend(4); writing = false; }
  void dmaWait() { if (d.done < d.n) to(d.t0 + d.n * PX + 3); }
  void pushImageDMA(int x, int y, int w, int h, uint16_t* px) {
    dmaWait(); spend(22);
    if (!writing || x < 0 || y < 0 || x + w > (rot & 1 ? W : H) || y + h > (rot & 1 ? H : W)) { printf("  ✗ pushImageDMA(%d, %d, %d, %d) поза екраном або поза записом\n", x, y, w, h); exit(1); }
    d.x = x; d.y = y; d.w = w; d.h = h; d.n = (size_t)w * h; d.done = 0; d.t0 = us; d.src = px; d.copy.assign(px, px + d.n);
  }
  void writecommand(uint8_t c) { if (d.done < d.n) { printf("  ✗ команда посеред DMA\n"); exit(1); } spend(1); cmd = c; args.clear(); }
  void writedata(uint8_t b) { spend(1); args.push_back(b); if (cmd == 0x37 && args.size() == 2) vsp = (args[0] << 8 | args[1]) % W; }
  uint8_t readcommand8(uint8_t c, uint8_t ix = 0) {
    if (writing) { printf("  ✗ читання посеред запису\n"); exit(1); }
    spend(8 + rand() % 7);
    if (c != 0x45 || scanMode == 0) return 0;
    if (scanMode == 2) return (uint8_t)rand();
    return ix == 1 ? line >> 8 : ix == 2 ? line & 255 : 0;
  }
  void readRect(int, int, int, int, uint16_t*) {}
};
