#pragma GCC optimize("O2")                           // піксельні цикли: решта прошивки збирається з -Os
#include "ui_engine.h"

#include "ui_fonts.h"

#include <esp_heap_caps.h>
#include <freertos/semphr.h>

#include "mem.h"

namespace ui {
static constexpr int STAGE_ROWS = STRIP_H / 2;      // буфер пересилання на DMA — пів смуги (5 КБ, 02.12.2026)

static TFT_eSPI tft;
// Та сама пам’ять 320×16 (10 КБ) працює і як смуга звичайного кадру, і як стовпчик до 21 px на всю висоту екрана
class Strip : public TFT_eSprite {
 public:
  explicit Strip(TFT_eSPI* t) : TFT_eSprite(t) {}
  void shape(int w, int h) {
    _iwidth = _dwidth = _bitwidth = w; _iheight = _dheight = h;
    _sx = _sy = 0; _sw = w; _sh = h;
    setViewport(0, 0, w, h);
  }
};
static Strip spr(&tft);                              // сюда рисуется сцена
// Буфер пересилання — один, пів смуги: DMA 5 КБ на 40 МГц ≈ 1 мс, memcpy — ≈0,05 мс
static uint16_t* stage = nullptr;                    // буфер пересилання (DMA-пам’ять): перед копіюванням чекаємо попередню передачу
static uint32_t hashes[STRIPS][TILES];
static bool g_haveHashes = false;
static RenderFn g_render = nullptr;
static TickFn g_tick = nullptr;
static volatile bool g_force = true;
static SemaphoreHandle_t g_mutex = nullptr;
static uint8_t g_bright = 255;
static bool g_invert = false, g_flip = false;
static Stats g_stats = {};
static uint32_t g_frameMs = 0;
static volatile int g_slide = 0;                     // перехід, що чекає: 1 — вперед, −1 — назад
static bool (*g_touched)() = nullptr;
static const int BL_PIN = 21, BL_CH = 7;

// ---------------------------------------------------------------- холст
void Canvas::rect(int x, int y, int w, int h, uint16_t c) {
  if (visible(x, y, w, h)) s_->fillRect(x - x0_, y - y0_, w, h, c);
}
void Canvas::round(int x, int y, int w, int h, int r, uint16_t c) {
  if (visible(x, y, w, h)) s_->fillRoundRect(x - x0_, y - y0_, w, h, r, c);
}
void Canvas::roundLine(int x, int y, int w, int h, int r, uint16_t c) {
  if (visible(x, y, w, h)) s_->drawRoundRect(x - x0_, y - y0_, w, h, r, c);
}
void Canvas::hline(int x, int y, int w, uint16_t c) {
  if (visible(x, y, w, 1)) s_->drawFastHLine(x - x0_, y - y0_, w, c);
}
void Canvas::vline(int x, int y, int h, uint16_t c) {
  if (visible(x, y, 1, h)) s_->drawFastVLine(x - x0_, y - y0_, h, c);
}
void Canvas::line(int x0, int y0, int x1, int y1, uint16_t c) {
  const int lo = min(y0, y1), hi = max(y0, y1), xl = min(x0, x1), xh = max(x0, x1);
  if (visible(xl, lo, xh - xl + 1, hi - lo + 1)) s_->drawLine(x0 - x0_, y0 - y0_, x1 - x0_, y1 - y0_, c);
}
void Canvas::disc(int x, int y, int r, uint16_t c) {
  if (visible(x - r, y - r, 2 * r + 1, 2 * r + 1)) s_->fillCircle(x - x0_, y - y0_, r, c);
}
void Canvas::discAA(int x, int y, int r, uint16_t c, uint16_t bg) {
  if (visible(x - r - 1, y - r - 1, 2 * r + 3, 2 * r + 3)) s_->fillSmoothCircle(x - x0_, y - y0_, r, c, bg);
}
void Canvas::ring(int x, int y, int r, uint16_t c) {
  if (visible(x - r, y - r, 2 * r + 1, 2 * r + 1)) s_->drawCircle(x - x0_, y - y0_, r, c);
}
// ---- текст: свои сглаженные шрифты (4 бита на пиксель), смешивание прямо в полосе (пиксели в ней с переставленными байтами)
static inline uint16_t sw16(uint16_t v) { return (uint16_t)((v >> 8) | (v << 8)); }
static inline uint16_t blend565(uint16_t f, uint16_t b, uint32_t a32) {   // как в pui: разворот в 0x07E0F81F
  const uint32_t fx = (f | ((uint32_t)f << 16)) & 0x07E0F81F, bx = (b | ((uint32_t)b << 16)) & 0x07E0F81F;
  const uint32_t r = ((fx * a32 + bx * (32 - a32)) >> 5) & 0x07E0F81F;
  return (uint16_t)(r | (r >> 16));
}
void Canvas::discF(float x, float y, float r, uint16_t c, float alpha) {
  if (r <= 0.05f || alpha <= 0.01f) return;
  if (!visible((int)floorf(x - r) - 1, (int)floorf(y - r) - 1, (int)ceilf(2 * r) + 3, (int)ceilf(2 * r) + 3)) return;
  uint16_t* buf = (uint16_t*)s_->getPointer();
  const int SW = s_->width(), SH = s_->height();
  const float cx = x - x0_, cy = y - y0_;
  const int xlo = max(0, cx0_ - x0_), xhi = min(SW, cx1_ - x0_);
  const int px0 = max(xlo, (int)floorf(cx - r - 1)), px1 = min(xhi - 1, (int)ceilf(cx + r + 1));
  const int py0 = max(0, (int)floorf(cy - r - 1)), py1 = min(SH - 1, (int)ceilf(cy + r + 1));
  const float rin = r > 0.5f ? r - 0.5f : 0.0f, rout = r + 0.5f, rin2 = rin * rin, rout2 = rout * rout;
  const uint16_t cs = sw16(c);
  for (int py = py0; py <= py1; py++) {
    uint16_t* row = buf + py * SW;
    const float dy = py + 0.5f - cy;
    for (int px = px0; px <= px1; px++) {
      const float dx = px + 0.5f - cx, d2 = dx * dx + dy * dy;
      if (d2 >= rout2) continue;
      const float cov = (d2 <= rin2 ? 1.0f : rout - sqrtf(d2)) * alpha;    // частка пікселя під колом
      const int a = (int)(cov * 32 + 0.5f);
      if (a <= 0) continue;
      row[px] = a >= 32 ? cs : sw16(blend565(c, sw16(row[px]), (uint32_t)a));
    }
  }
}
void Canvas::lineF(float x0, float y0, float x1, float y1, float w, uint16_t c) {
  const float r = w / 2;
  const float ymin = min(y0, y1) - r - 1, ymax = max(y0, y1) + r + 1, xmin = min(x0, x1) - r - 1, xmax = max(x0, x1) + r + 1;
  if (!visible((int)floorf(xmin), (int)floorf(ymin), (int)ceilf(xmax - xmin) + 1, (int)ceilf(ymax - ymin) + 1)) return;
  uint16_t* buf = (uint16_t*)s_->getPointer();
  const int SW = s_->width(), SH = s_->height();
  const float ax = x0 - x0_, ay = y0 - y0_, bx = x1 - x0_, by = y1 - y0_;
  const float vx = bx - ax, vy = by - ay, vv = vx * vx + vy * vy;
  const int xlo = max(0, cx0_ - x0_), xhi = min(SW, cx1_ - x0_);
  const int px0 = max(xlo, (int)floorf(min(ax, bx) - r - 1)), px1 = min(xhi - 1, (int)ceilf(max(ax, bx) + r + 1));
  const int py0 = max(0, (int)floorf(min(ay, by) - r - 1)), py1 = min(SH - 1, (int)ceilf(max(ay, by) + r + 1));
  const uint16_t cs = sw16(c);
  for (int py = py0; py <= py1; py++) {
    uint16_t* row = buf + py * SW;
    for (int px = px0; px <= px1; px++) {
      const float qx = px + 0.5f - ax, qy = py + 0.5f - ay;
      float t = vv > 0 ? (qx * vx + qy * vy) / vv : 0;
      t = t < 0 ? 0 : t > 1 ? 1 : t;
      const float dx = qx - t * vx, dy = qy - t * vy;
      const float cov = r + 0.5f - sqrtf(dx * dx + dy * dy);       // відстань до відрізка → частка покриття
      if (cov <= 0) continue;
      const int a = cov >= 1 ? 32 : (int)(cov * 32 + 0.5f);
      if (a <= 0) continue;
      row[px] = a >= 32 ? cs : sw16(blend565(c, sw16(row[px]), (uint32_t)a));
    }
  }
}
static const UiFont& fontOf(uint8_t f) { return UI_FONTS[f >= 4 ? 1 : 0]; }
static const UiGlyph* glyphOf(const UiFont& F, uint16_t cp) {
  int lo = 0, hi = F.n - 1;
  while (lo <= hi) { const int m = (lo + hi) >> 1; if (F.g[m].cp == cp) return &F.g[m]; if (F.g[m].cp < cp) lo = m + 1; else hi = m - 1; }
  return cp == '?' ? nullptr : glyphOf(F, '?');
}
static uint16_t nextCp(const char*& p) {
  const uint8_t c = (uint8_t)*p++;
  if (c < 0x80) return c;
  if ((c & 0xE0) == 0xC0 && *p) return (uint16_t)(((c & 0x1F) << 6) | ((uint8_t)*p++ & 0x3F));
  if ((c & 0xF0) == 0xE0 && p[0] && p[1]) { const uint16_t v = (uint16_t)(((c & 0x0F) << 12) | (((uint8_t)p[0] & 0x3F) << 6) | ((uint8_t)p[1] & 0x3F)); p += 2; return v; }
  return '?';
}
int Canvas::fontH(uint8_t font) { const UiFont& F = fontOf(font); return F.ascent + F.descent; }
int Canvas::textWidth(const char* t, uint8_t font) {
  if (!t) return 0;                               // String без пам’яті віддає nullptr — не падати (01.12.2026)
  const UiFont& F = fontOf(font);
  int w = 0;
  for (const char* p = t; *p;) { const UiGlyph* g = glyphOf(F, nextCp(p)); if (g) w += g->adv; }
  return w;
}
void Canvas::text(const char* t, int x, int y, uint8_t font, uint16_t fg, uint8_t datum) { textSub(t, x, 0, y, font, fg, datum); }

// sub (0..15) — зсув на sub/16 пікселя: альфа кожного стовпця змішується з сусіднім ліворуч, тож текст рухається
// плавно, а не стрибками по цілому пікселю (і «розрив» кадру без синхронізації з панеллю стає непомітним).
void Canvas::textSub(const char* t, int x, int sub, int y, uint8_t font, uint16_t fg, uint8_t datum, int suby) {
  if (!t) return;
  const UiFont& F = fontOf(font);
  const int lineH = F.ascent + F.descent, vc = datum / 3, hc = datum % 3;
  const int top = vc == 0 ? y : vc == 1 ? y - lineH / 2 : vc == 2 ? y - lineH : y - F.ascent;
  if (!visible(top - 2, lineH + 4)) return;
  const int w = hc == 0 ? 0 : textW(t, font);
  int pen = (hc == 0 ? x : hc == 1 ? x - w / 2 : x - w) - x0_;
  const int base = top + F.ascent - y0_;
  uint16_t* buf = (uint16_t*)s_->getPointer();
  const int SW = s_->width(), SH = s_->height();
  const int xlo = max(0, cx0_ - x0_), xhi = min(SW, cx1_ - x0_);
  sub &= 15;
  suby &= 15;
  const uint16_t fgs = sw16(fg);
  static const uint8_t A32[16] = {0, 2, 4, 6, 9, 11, 13, 15, 17, 19, 21, 23, 26, 28, 30, 32};   // (v·16·32 + 120) / 240
  for (const char* p = t; *p;) {
    const UiGlyph* g = glyphOf(F, nextCp(p));
    if (!g) continue;
    const int gx = pen + g->dx, gy = base + g->dy, cols = sub ? g->w + 1 : g->w;
    pen += g->adv;
    if (gx >= xhi + 16) break;                                     // далі праворуч уже нічого не видно
    if (gx >= xhi || gx + cols <= xlo || gy >= SH || gy + g->h < 0) continue;
    const int r0 = gy < 0 ? -gy : 0, r1 = (gy + g->h > SH) ? SH - gy : g->h;
    const uint8_t* bits = F.bits + g->off;
    if (!sub && !suby) {                                           // звичайний текст: літера йде піксель у піксель
      const int c0 = xlo > gx ? xlo - gx : 0, c1 = gx + cols > xhi ? xhi - gx : cols;
      for (int r = r0; r < r1; r++) {
        uint16_t* row = buf + (gy + r) * SW + gx;
        int i = r * g->w + c0;
        for (int c = c0; c < c1; c++, i++) {
          const int v = (i & 1) ? (bits[i >> 1] & 15) : (bits[i >> 1] >> 4);
          if (v) row[c] = v == 15 ? fgs : sw16(blend565(fg, sw16(row[c]), A32[v]));
        }
      }
      continue;
    }
    auto alpha = [&](int r, int c) -> int {
      if (c < 0 || c >= g->w || r < 0 || r >= g->h) return 0;
      const int i = r * g->w + c;
      return (i & 1) ? (bits[i >> 1] & 15) : (bits[i >> 1] >> 4);
    };
    if (!suby) {
      for (int r = r0; r < r1; r++) {
        uint16_t* row = buf + (gy + r) * SW;
        for (int c = 0; c < cols; c++) {
          const int px = gx + c;
          if (px < xlo || px >= xhi) continue;
          const int v = alpha(r, c) * (16 - sub) + alpha(r, c - 1) * sub;    // 0..240
          if (!v) continue;
          row[px] = v >= 240 ? fgs : sw16(blend565(fg, sw16(row[px]), (uint32_t)(v * 32 + 120) / 240));
        }
      }
    } else {                                     // дробовий зсув і вниз: білінійно з чотирьох сусідів, 0..3840
      const int rEnd = (gy + g->h + 1 > SH) ? SH - gy : g->h + 1;
      for (int r = r0; r < rEnd; r++) {
        uint16_t* row = buf + (gy + r) * SW;
        for (int c = 0; c < cols; c++) {
          const int px = gx + c;
          if (px < xlo || px >= xhi) continue;
          const int v = (alpha(r, c) * (16 - sub) + alpha(r, c - 1) * sub) * (16 - suby) +
                        (alpha(r - 1, c) * (16 - sub) + alpha(r - 1, c - 1) * sub) * suby;
          if (!v) continue;
          row[px] = v >= 3840 ? fgs : sw16(blend565(fg, sw16(row[px]), (uint32_t)(v * 32 + 1920) / 3840));
        }
      }
    }
  }
}

// ---------------------------------------------------------------- кадр
static inline uint32_t tileHash(const uint16_t* p) {
  uint32_t h = 2166136261u;
  for (int r = 0; r < STRIP_H; r++) {
    const uint32_t* w = (const uint32_t*)(p + r * W);
    for (int i = 0; i < TILE_W / 2; i++) h = (h ^ w[i]) * 16777619u;
  }
  return h;
}

static void renderFrame() {
  const uint32_t t0 = micros();
  uint32_t sent = 0;
  uint16_t* px = (uint16_t*)spr.getPointer();
  g_frameMs = millis();
  tft.startWrite();
  for (int s = 0; s < STRIPS; s++) {
    Canvas cv(&spr, 0, s * STRIP_H, W, STRIP_H);
    g_render(cv);
    uint32_t hs[TILES];
    bool ch[TILES];
    for (int t = 0; t < TILES; t++) {
      hs[t] = tileHash(px + t * TILE_W);
      ch[t] = !g_haveHashes || hs[t] != hashes[s][t];
      hashes[s][t] = hs[t];
    }
    for (int t = 0; t < TILES;) {                  // соседние изменившиеся плитки — одним прямоугольником
      if (!ch[t]) { t++; continue; }
      int t2 = t;
      while (t2 < TILES && ch[t2]) t2++;
      const int w = (t2 - t) * TILE_W;
      // буфер пересилання — на пів смуги (5 КБ замість 10, 02.12.2026): дві передачі по STAGE_ROWS рядків; перед
      // кожним копіюванням дочекатися, поки попередній шматок піде по шині (за кадр іде в середньому ~5 плиток)
      for (int r0 = 0; r0 < STRIP_H; r0 += STAGE_ROWS) {
        tft.dmaWait();
        for (int r = 0; r < STAGE_ROWS; r++) memcpy(stage + r * w, px + (r0 + r) * W + t * TILE_W, w * 2);
        tft.pushImageDMA(t * TILE_W, s * STRIP_H + r0, w, STAGE_ROWS, stage);
      }
      sent += t2 - t;
      t = t2;
    }
  }
  tft.dmaWait();
  tft.endWrite();
  g_haveHashes = true;
  g_stats.frames++;
  g_stats.tilesSent += sent;
  g_stats.tilesTotal += STRIPS * TILES;
  g_stats.lastFrameUs = micros() - t0;
}

// ---------------------------------------------------------------- розгортка панелі
// ILI9341 показує кадр рядок за рядком уздовж довгої сторони (у нас — уздовж x) і бере нове зміщення прокрутки на
// початку кадру. Номер поточного рядка читається командою 45h; за ним перехід іде крок у крок із кадрами панелі. Якщо
// читання не дає чистої «пилки» — працюємо за таймером: чорний край ширший на один крок, решта та сама.
static bool g_scan = false;
static uint8_t g_scanIx = 0;
static uint32_t g_panelT = 16340, g_panelN = 324;    // кадр панелі, мкс (61 Гц: B1h = 1Fh, див. begin); рядків у ньому

static int scanLine(uint8_t ix) {                    // лише поза startWrite()/endWrite()
  int hi = tft.readcommand8(0x45, ix) & 3;
  for (int k = 0; k < 3; k++) {
    const int lo = tft.readcommand8(0x45, ix + 1), h2 = tft.readcommand8(0x45, ix) & 3;
    if (h2 == hi) return hi << 8 | lo;               // старший байт не змінився, поки читали молодший
    hi = h2;
  }
  return -1;
}
// Чотири кадри спостереження: номер рядка лише росте, скидається з однаковим кроком, найбільший — трохи за 320
static bool scanTry(uint8_t ix) {
  int prev = -1, top = 0, wraps = 0, bad = 0;
  uint32_t first = 0, last = 0, lo = 0xFFFFFFFF, hi = 0;
  const uint32_t t0 = micros();
  uint32_t moved = t0;
  while (micros() - t0 < 140000 && wraps < 5) {
    const int v = scanLine(ix);
    const uint32_t t = micros();
    if (v < 0 || v > 400) { if (++bad > 8) return false; continue; }
    if (prev >= 0 && v < prev) {
      if (prev < 250 || v > 90) { if (++bad > 4) return false; }
      else {
        const uint32_t start = t - (uint32_t)v * (g_panelT / 324);
        if (wraps) { const uint32_t d = start - last; if (d < lo) lo = d; if (d > hi) hi = d; } else first = start;
        last = start;
        wraps++;
      }
    }
    if (v != prev) moved = t;
    else if (t - moved > 20000) return false;        // стоїть на місці — не той байт
    if (v > top) top = v;
    prev = v;
  }
  if (wraps < 5 || top < 318 || top > 360 || lo < 8000 || hi > 25000 || hi - lo > lo / 12) return false;
  g_panelT = (last - first) / (wraps - 1);
  g_panelN = top + 1;
  return true;
}
static void scanBegin() {
  for (uint8_t k = 0; k < 12 && !g_scan; k++) if (scanTry(k & 3)) { g_scan = true; g_scanIx = k & 3; }
  g_stats.scan = g_scan;
  g_stats.panelHz = 1e6f / g_panelT;
  Serial.printf("[UI] panel: %s, %.1f Hz, %u lines\n", g_scan ? "scan line ok" : "no scan line", g_stats.panelHz, (unsigned)g_panelN);
}

// ---------------------------------------------------------------- перехід між сторінками
// Пам’ять панелі — рівно один екран, тож відкривається саме те, що щойно сховалося з протилежного краю.
// Нова сторінка заходить з краю, який промінь розгортки проходить ОСТАННІМ («вперед»; на повернутому екрані — «назад»):
//   1) стовпчики, які зараз сховаються, — чорні; нове зміщення — у регістр 37h (панель візьме його з наступного кадру);
//   2) кадр почався — малюємо в цих стовпчиках нову сторінку: вони вже на іншому краю, промінь дійде туди аж за 15 мс.
// Заходить із краю, який промінь проходить ПЕРШИМ, — часу після початку кадру нема. Тоді пишемо слідом за променем: він
// щойно показав стовпчик зі старим біля одного краю й за мить покаже його біля іншого вже з новим (race). Шина пише
// стовпчик 96 мкс, промінь на двох проходах витрачає 2 × 50 — тому кадр панелі 61 Гц, а не 73. Стовпчики готові заздалегідь
// одним шматком, рядками панелі; після старту DMA процесор не потрібен. Спізнились — пропускаємо кадр, екран цілий.
// Рядок розгортки не читається — завжди перший спосіб, із запасом в один крок (вузька чорна смужка скраю).
static constexpr int STAGE_PX = W * STAGE_ROWS, COL_W = W * STRIP_H / H, STEP_MAX = 64;
static constexpr uint32_t SLIDE_US = 345000, LATCH_US = 600, SLIP_MAX = 8;

static inline int32_t since(uint32_t t) { return (int32_t)(micros() - t); }
static void waitTill(uint32_t t) {
  while (since(t) < -1100) vTaskDelay(1);
  while (since(t) < 0) {}
}
// Короткий розгін, рівний хід, рівномірне гальмування. Найбільший крок за кадр панелі — 21 px, рівно один стовпчик COL_W
static float slideCurve(float t) {
  const float A = 0.15f, B = 0.6f, V = 1 / (A / 2 + (B - A) + (1 - B) / 2);
  return t <= 0 ? 0 : t >= 1 ? 1 : t < A ? V * t * t / (2 * A) : t < B ? V * (t - A / 2) : 1 - V * (1 - t) * (1 - t) / (2 * (1 - B));
}
static void setScroll(int off) {                     // екранний x показує стовпчик пам’яті (x + off) mod 320
  off = (off % W + W) % W;
  const int v = g_flip ? (W - off) % W : off;        // повернутий на 180° екран рахує стовпчики з другого боку
  tft.dmaWait();
  tft.writecommand(0x37); tft.writedata(v >> 8); tft.writedata(v & 255);
}
static void pushCols(int x, int w, const uint16_t* px) {   // px == nullptr — чорне
  const int rows = STAGE_PX / w;
  tft.dmaWait();
  if (!px) memset(stage, 0, STAGE_PX * 2);
  for (int y = 0; y < H; y += rows) {
    const int h = min(rows, H - y);
    if (px) { tft.dmaWait(); memcpy(stage, px + y * w, h * w * 2); }
    tft.pushImageDMA(x, y, w, h, stage);
  }
}
// Стовпчики зі spr (рядками по w) — у порядок панелі: стовпчик за стовпчиком по H; rev — останній стовпчик перший
static void turnCols(int w, bool rev) {
  uint16_t* a = (uint16_t*)spr.getPointer();
  constexpr int HH = H / 2;                          // 21 × 120 px уміщається в stage
  for (int part = 0; part < 2; part++)
    for (int c = 0; c < w; c++) {
      const uint16_t* s = a + part * HH * w + (rev ? w - 1 - c : c);
      uint16_t* d = (part ? a : stage) + c * HH;
      for (int y = 0; y < HH; y++, s += w) *d++ = *s;
    }
  for (int c = w - 1; c >= 0; c--) {                 // верх лежить у stage, низ — на місці верху: скласти з кінця
    memcpy(a + c * H + HH, a + c * HH, HH * 2);
    memcpy(a + c * H, stage + c * HH, HH * 2);
  }
}
// Початок наступного кадру за номером рядка: середнє з чотирьох читань (і рядок, і читання — по 50 мкс)
static bool scanNext(uint32_t& next) {
  uint32_t base = 0;
  int32_t sum = 0;
  int n = 0;
  tft.endWrite();
  for (int i = 0; i < 4; i++) {
    const uint32_t a = micros();
    const int v = scanLine(g_scanIx);
    const uint32_t b = micros();
    if (v < 0 || v >= (int)g_panelN || b - a > 200) continue;      // зіпсоване або перерване читання
    const uint32_t st = a + (b - a) / 2 - ((uint32_t)v * 2 + 1) * g_panelT / (g_panelN * 2);
    if (!n) base = st;
    int32_t d = (int32_t)(st - base);
    if (d > (int32_t)g_panelT / 2) d -= g_panelT;
    sum += d;
    n++;
  }
  tft.startWrite();
  if (n < 2) return false;
  next = base + sum / n + g_panelT;
  while (since(next) > 0) next += g_panelT;
  return true;
}
static void drawCols(int x, int w) {
  tft.dmaWait();
  spr.shape(w, H);
  Canvas cv(&spr, x, 0, w, H);
  g_render(cv);
}
static void runSlide(int dir) {
  const uint32_t t0 = micros();
  const UBaseType_t prio = uxTaskPriorityGet(nullptr);
  vTaskPrioritySet(nullptr, 2);                      // третина секунди попереду loop(); голова (4) і мережа — однаково раніше
  g_frameMs = millis();
  uint32_t frame = t0, clock = 0, seen = t0, gap = 0, frames = 0, late = 0, pushed = t0, cost = 5000;
  int reg = 0, drawn = 0;                            // зміщення в регістрі; скільки нової сторінки вже в пам’яті
  bool fast = false, race = g_scan && (dir > 0) == g_flip;
  const int32_t line = g_panelT / g_panelN;
  tft.startWrite();
  if (race) tft.setRotation(g_flip ? 0 : 6);         // порядок запису — рядками панелі; показ від цього не залежить
  while (drawn < W) {
    if (!fast && g_touched && g_touched()) fast = true;              // торкнулися посеред переходу — докінчити щонайшвидше
    if (race && (fast || late > SLIP_MAX)) { tft.dmaWait(); tft.setRotation(g_flip ? 3 : 1); race = false; }
    if (!g_scan || !scanNext(frame)) frame += g_panelT;              // коли почнеться наступний кадр панелі
    int s;
    for (;;) {                                       // не встигаємо до нього — рух на мить завмирає, а не стрибає на два кроки
      const uint32_t at = clock + (frame - seen);
      s = fast ? W : (int)(W * slideCurve((float)at / SLIDE_US) + 0.5f);
      s = constrain(s, reg, min((int)W, reg + (race ? (int)COL_W : STEP_MAX)));
      const int32_t need = race ? cost + (s - reg) * line + 300 : 300 + (s - reg) * 105;    // чорне — 0,1 мс на стовпчик
      if (since(frame) < -need) { clock = at; seen = frame; break; }
      frame += g_panelT;
      if (++late <= SLIP_MAX) seen += g_panelT;
    }
    const int before = reg, d = s - reg;
    if (!d && drawn == reg) { waitTill(frame + LATCH_US); continue; }
    if (race) {
      const int x = dir > 0 ? reg : W - s;
      const uint32_t c0 = micros();
      drawCols(x, d);
      turnCols(d, g_flip);
      cost = max(cost - cost / 8, (uint32_t)(micros() - c0));
      const int32_t slack = line / 2 + d * max(0, (int)(2 * line - 96));      // на скільки можна спізнитися без сліду
      uint32_t go = frame - d * line - 30;           // промінь минув перший із цих стовпчиків (30 мкс — команди до DMA)
      waitTill(go);
      while (since(go) > slack) {                    // нас перервали: те саме — рівно за кадр
        go += g_panelT; frame += g_panelT; seen += g_panelT;
        late++;
        waitTill(go);
      }
      setScroll(dir * s);
      tft.pushImageDMA(0, g_flip ? W - x - d : x, H, d, (uint16_t*)spr.getPointer());
      drawn = s;
    } else if (d) {
      pushCols(dir > 0 ? reg : W - s, d, nullptr);
      setScroll(dir * s);
      while (since(frame) > -100) {                  // не встигли до початку — подіє з наступного
        frame += g_panelT;
        if (++late <= SLIP_MAX) seen += g_panelT;
      }
    }
    if (d) {
      if (frames && micros() - pushed > gap) gap = micros() - pushed;
      pushed = micros();
      reg = s;
      frames++;
    }
    if (race) continue;
    waitTill(frame + LATCH_US);
    for (const int ok = g_scan ? reg : before; drawn < ok;) {      // домалювати те, що вже точно на своєму місці
      const int w = min(ok - drawn, (int)COL_W), x = dir > 0 ? drawn : W - drawn - w;
      drawCols(x, w);
      pushCols(x, w, (const uint16_t*)spr.getPointer());
      drawn += w;
    }
  }
  tft.dmaWait();
  if (race) tft.setRotation(g_flip ? 3 : 1);
  tft.endWrite();
  spr.shape(W, STRIP_H);
  g_haveHashes = false;                              // відбитки плиток — старої сторінки: наступний кадр піде цілим
  g_force = true;
  g_stats.slides++;
  g_stats.slideFrames = frames;
  g_stats.slideUs = micros() - t0;
  g_stats.slideLate = late;
  g_stats.slideGapUs = gap;
  vTaskPrioritySet(nullptr, prio);
}

static void uiTask(void*) {
  uint32_t lastFrame = 0, fpsT0 = millis(), fpsN = 0;
  if (xSemaphoreTake(g_mutex, portMAX_DELAY) == pdTRUE) { scanBegin(); xSemaphoreGive(g_mutex); }
  for (;;) {
    const uint32_t now = millis();
    const uint32_t period = g_tick ? g_tick(now) : 120;   // движется — ≈35 кадров/с, фон — 15, покой — 8; на шину уходят только изменившиеся плитки
    if (g_slide) {
      const int dir = g_slide;
      g_slide = 0;                                       // екран ще не малювали або щойно повернули — просто новий кадр
      if (g_haveHashes && xSemaphoreTake(g_mutex, pdMS_TO_TICKS(500)) == pdTRUE) { runSlide(dir); xSemaphoreGive(g_mutex); }
    }
    if (g_force || now - lastFrame >= period) {
      g_force = false;
      lastFrame = now;
      if (xSemaphoreTake(g_mutex, pdMS_TO_TICKS(60)) == pdTRUE) {
        renderFrame();
        xSemaphoreGive(g_mutex);
        fpsN++;
      }
    }
    if (now - fpsT0 >= 1000) {
      g_stats.fps = fpsN * 1000.0f / (now - fpsT0);
      fpsN = 0;
      fpsT0 = now;
    }
    vTaskDelay(pdMS_TO_TICKS(6));
  }
}

// ---------------------------------------------------------------- управление
void begin(RenderFn render, TickFn tick, uint8_t brightness, bool invert, bool flip) {
  g_render = render;
  g_tick = tick;
  g_invert = invert;
  g_flip = flip;
  g_mutex = xSemaphoreCreateMutex();

  tft.init();
  tft.setRotation(flip ? 3 : 1);
  tft.writecommand(0xB1); tft.writedata(0x00); tft.writedata(0x1F);     // кадр панелі 61 Гц — для переходів (runSlide)
  tft.invertDisplay(invert);
  tft.fillScreen(TFT_BLACK);
  tft.initDMA();
  spr.setColorDepth(16);
  spr.createSprite(W, STRIP_H);
  tft.writecommand(0x33);                // уся довга сторона прокручується: 0 рядків згори, 320 рухомих, 0 знизу
  for (uint8_t b : {0, 0, W >> 8, W & 255, 0, 0}) tft.writedata(b);
  const size_t bytes = (size_t)W * STAGE_ROWS * 2;
  stage = (uint16_t*)heap_caps_malloc(bytes, MALLOC_CAP_DMA);
  Serial.printf("[UI] engine: strips %dx%d, tiles %dx%d, DMA buffer %u B %s, dram %u KB\n", W, STRIP_H, TILE_W, STRIP_H, (unsigned)bytes,
                stage ? "ok" : "FAILED", (unsigned)(dramFree() / 1024));

  ledcSetup(BL_CH, 20000, 8);          // подсветка — ШИМ (яркость и плавное затухание)
  ledcAttachPin(BL_PIN, BL_CH);
  ledcWrite(BL_CH, 0);                  // чёрный экран без вспышки подсветки, пока рисуется первый кадр
  g_bright = brightness;
  g_force = true;
  // Пріоритет 1 — як у loop() з веб-сервером на тому ж ядрі: вони чергуються щотіка, і кадр (~20 мс) не тримає HTTP.
  // З пріоритетом 2 при бігучому рядку (~30 кадр/с) відповіді моста розтягувалися до 0,3–2,5 с.
  // стек: за заміром 02.12.2026 використано ~2,2 КБ із 6 (головний екран, меню) — 4,5 КБ із запасом
  xTaskCreatePinnedToCore(uiTask, "ui", 4608, nullptr, 1, nullptr, 1);
}

void requestFrame() { g_force = true; }
uint32_t frameMs() { return g_frameMs; }
void slide(int dir, bool (*touched)()) { g_touched = touched; g_slide = dir < 0 ? -1 : 1; }
void setBrightness(uint8_t v) { g_bright = v; ledcWrite(BL_CH, v); }
uint8_t brightness() { return g_bright; }

void setInvert(bool on) {
  g_invert = on;
  if (xSemaphoreTake(g_mutex, pdMS_TO_TICKS(200)) == pdTRUE) { tft.invertDisplay(on); xSemaphoreGive(g_mutex); }
}
void setFlip(bool on) {
  g_flip = on;
  if (xSemaphoreTake(g_mutex, pdMS_TO_TICKS(200)) == pdTRUE) {
    tft.setRotation(on ? 3 : 1);
    g_haveHashes = false;               // экран перенастроен — перерисовать всё
    xSemaphoreGive(g_mutex);
    g_force = true;
  }
}
bool flipped() { return g_flip; }

Stats stats() { return g_stats; }

bool capture(bool real, StripSink sink, void* ctx) {
  if (xSemaphoreTake(g_mutex, pdMS_TO_TICKS(500)) != pdTRUE) return false;
  bool ok = true;
  if (real) {
    uint16_t* buf = (uint16_t*)malloc((size_t)W * STRIP_H * 2);
    if (!buf) ok = false;
    for (int s = 0; ok && s < STRIPS; s++) {
      tft.readRect(0, s * STRIP_H, W, STRIP_H, buf);
      sink(buf, s * STRIP_H, STRIP_H, true, ctx);
    }
    free(buf);
  } else {
    g_frameMs = millis();
    for (int s = 0; s < STRIPS; s++) {
      Canvas cv(&spr, 0, s * STRIP_H, W, STRIP_H);
      g_render(cv);
      sink((const uint16_t*)spr.getPointer(), s * STRIP_H, STRIP_H, true, ctx);
    }
  }
  xSemaphoreGive(g_mutex);
  return ok;
}

}  // namespace ui
