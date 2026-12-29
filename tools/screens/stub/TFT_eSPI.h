#pragma once
// Полотно в пам’яті з тими самими правилами заливки, що й у бібліотеки TFT_eSPI (Bodmer, FreeBSD): прямокутники,
// скруглення, кола. Пікселі — RGB565 із переставленими байтами, як у її спрайта.
#include "Arduino.h"
#include <vector>
#define TFT_BLACK 0x0000
enum { TL_DATUM, TC_DATUM, TR_DATUM, ML_DATUM, MC_DATUM, MR_DATUM, BL_DATUM, BC_DATUM, BR_DATUM };
#ifdef BMPCC_PANEL
#include "../panel.h"                                          // модель панелі: розгортка, прокрутка, DMA, час
#else
struct TFT_eSPI {
  void writecommand(uint8_t) {} void writedata(uint8_t) {} uint8_t readcommand8(uint8_t, uint8_t = 0) { return 0; }
  void init() {} void setRotation(int) {} void invertDisplay(bool) {} void fillScreen(int) {} void initDMA() {}
  void startWrite() {} void endWrite() {} void dmaWait() {} void pushImageDMA(int, int, int, int, uint16_t*) {}
  void readRect(int, int, int, int, uint16_t*) {}
};
#endif
class TFT_eSprite {
 public:
  TFT_eSprite(TFT_eSPI*) {}
  void setColorDepth(int) {}
  void* createSprite(int w, int h) { _iwidth = w; _iheight = h; b_.assign((size_t)w * h, 0); return b_.data(); }
  void setViewport(int, int, int, int) {}
  void deleteSprite() { b_.clear(); }
  bool created() const { return !b_.empty(); }
  void* getPointer() { return b_.data(); }
  int width() const { return _iwidth; }
  int height() const { return _iheight; }
  static uint16_t sw(uint16_t c) { return (uint16_t)((c >> 8) | (c << 8)); }
  void drawPixel(int x, int y, uint16_t c) { if (x >= 0 && y >= 0 && x < _iwidth && y < _iheight) b_[(size_t)y * _iwidth + x] = sw(c); }
  uint16_t readPixel(int x, int y) const { return x >= 0 && y >= 0 && x < _iwidth && y < _iheight ? sw(b_[(size_t)y * _iwidth + x]) : 0; }
  void fillRect(int x, int y, int w, int h, uint16_t c) { for (int j = max(y, 0); j < min(y + h, _iheight); j++) for (int i = max(x, 0); i < min(x + w, _iwidth); i++) b_[(size_t)j * _iwidth + i] = sw(c); }
  void fillSprite(uint16_t c) { fillRect(0, 0, _iwidth, _iheight, c); }
  void drawFastHLine(int x, int y, int w, uint16_t c) { fillRect(x, y, w, 1, c); }
  void drawFastVLine(int x, int y, int h, uint16_t c) { fillRect(x, y, 1, h, c); }
  void drawLine(int x0, int y0, int x1, int y1, uint16_t c) {
    const int dx = abs(x1 - x0), dy = -abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
    for (int e = dx + dy;;) { drawPixel(x0, y0, c); if (x0 == x1 && y0 == y1) break; const int e2 = 2 * e; if (e2 >= dy) { e += dy; x0 += sx; } if (e2 <= dx) { e += dx; y0 += sy; } }
  }
  void fillRoundRect(int x, int y, int w, int h, int r, uint16_t c) {
    fillRect(x, y + r, w, h - r - r, c);
    helper(x + r, y + h - r - 1, r, 1, w - r - r - 1, c);
    helper(x + r, y + r, r, 2, w - r - r - 1, c);
  }
  void drawRoundRect(int x, int y, int w, int h, int r, uint16_t c) {
    drawFastHLine(x + r, y, w - r - r, c); drawFastHLine(x + r, y + h - 1, w - r - r, c);
    drawFastVLine(x, y + r, h - r - r, c); drawFastVLine(x + w - 1, y + r, h - r - r, c);
    for (int k = 0; k <= 360; k++) {                           // дуги кутів, чверть кола
      const float a = k * 3.14159265f / 720.0f; const int cx = (int)lroundf(r * cosf(a)), cy = (int)lroundf(r * sinf(a));
      drawPixel(x + r - cx, y + r - cy, c); drawPixel(x + w - r - 1 + cx, y + r - cy, c);
      drawPixel(x + w - r - 1 + cx, y + h - r - 1 + cy, c); drawPixel(x + r - cx, y + h - r - 1 + cy, c);
    }
  }
  void fillCircle(int x0, int y0, int r, uint16_t c) { helper(x0, y0, r, 3, 0, c); drawFastHLine(x0 - r, y0, 2 * r + 1, c); }
  void drawCircle(int x0, int y0, int r, uint16_t c) {
    for (int k = 0; k < 1440; k++) { const float a = k * 3.14159265f / 720.0f; drawPixel(x0 + (int)lroundf(r * cosf(a)), y0 + (int)lroundf(r * sinf(a)), c); }
  }
  void fillSmoothCircle(int x, int y, int r, uint16_t c, uint16_t bg) {
    for (int j = -r - 1; j <= r + 1; j++) for (int i = -r - 1; i <= r + 1; i++) {
      const float cov = r + 0.5f - sqrtf((float)(i * i + j * j));
      if (cov <= 0) continue;
      drawPixel(x + i, y + j, cov >= 1 ? c : blend(c, bg, cov));
    }
  }
 protected:
  int32_t _iwidth = 0, _iheight = 0, _dwidth = 0, _dheight = 0, _bitwidth = 0, _sx = 0, _sy = 0; uint32_t _sw = 0, _sh = 0;
 private:
  static uint16_t blend(uint16_t a, uint16_t b, float t) {
    auto m = [&](int p, int q) { return (int)lroundf(q + (p - q) * t); };
    return (uint16_t)(m(a >> 11, b >> 11) << 11 | m((a >> 5) & 63, (b >> 5) & 63) << 5 | m(a & 31, b & 31));
  }
  void helper(int x0, int y0, int r, int part, int delta, uint16_t c) {
    int f = 1 - r, ddx = 1, ddy = -r - r, y = 0;
    delta++;
    while (y < r) {
      if (f >= 0) {
        if (part & 1) drawFastHLine(x0 - y, y0 + r, y + y + delta, c);
        if (part & 2) drawFastHLine(x0 - y, y0 - r, y + y + delta, c);
        r--; ddy += 2; f += ddy;
      }
      y++; ddx += 2; f += ddx;
      if (part & 1) drawFastHLine(x0 - r, y0 + y, r + r + delta, c);
      if (part & 2) drawFastHLine(x0 - r, y0 - y, r + r + delta, c);
    }
  }
  std::vector<uint16_t> b_;
};
