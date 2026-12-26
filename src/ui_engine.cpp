#include "ui_engine.h"

#include "ui_fonts.h"

#include <esp_heap_caps.h>
#include <freertos/semphr.h>

#include "mem.h"

namespace ui {
static constexpr int STAGE_ROWS = STRIP_H / 2;      // буфер пересилання на DMA — пів смуги (5 КБ, 02.12.2026)

static TFT_eSPI tft;
static TFT_eSprite spr(&tft);                       // полоса 320×16: сюда рисуется сцена
static TFT_eSprite spr2(&tft);                      // другий шар тієї ж смуги (переходи з перетіканням) — лише на час переходу
// Пам’ять (01.12.2026): другий шар (10 КБ) створюється, лише коли сторінка просить перехід, і звільняється за 1 с
// після останнього; буфер пересилання — один (10 КБ), а не два: DMA 10 КБ на 40 МГц ≈ 2 мс, memcpy — ≈0,1 мс,
// тож подвійна буферизація майже нічого не давала, а брала 10 КБ із ~35 КБ вільних.
static volatile uint32_t g_layerUse = 0;           // коли сцена востаннє просила другий шар (0 — не просила)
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
static const int BL_PIN = 21, BL_CH = 7;

// ---------------------------------------------------------------- холст
void Canvas::rect(int x, int y, int w, int h, uint16_t c) {
  if (!visible(y, h)) return;
  s_->fillRect(x + ox_, y + oy_ - y0_, w, h, c);
}
void Canvas::round(int x, int y, int w, int h, int r, uint16_t c) {
  if (!visible(y, h)) return;
  s_->fillRoundRect(x + ox_, y + oy_ - y0_, w, h, r, c);
}
void Canvas::roundLine(int x, int y, int w, int h, int r, uint16_t c) {
  if (!visible(y, h)) return;
  s_->drawRoundRect(x + ox_, y + oy_ - y0_, w, h, r, c);
}
void Canvas::hline(int x, int y, int w, uint16_t c) {
  if (!visible(y, 1)) return;
  s_->drawFastHLine(x + ox_, y + oy_ - y0_, w, c);
}
void Canvas::vline(int x, int y, int h, uint16_t c) {
  if (!visible(y, h)) return;
  s_->drawFastVLine(x + ox_, y + oy_ - y0_, h, c);
}
void Canvas::line(int x0, int y0, int x1, int y1, uint16_t c) {
  const int lo = min(y0, y1), hi = max(y0, y1);
  if (!visible(lo, hi - lo + 1)) return;
  s_->drawLine(x0 + ox_, y0 + oy_ - y0_, x1 + ox_, y1 + oy_ - y0_, c);
}
void Canvas::disc(int x, int y, int r, uint16_t c) {
  if (!visible(y - r, 2 * r + 1)) return;
  s_->fillCircle(x + ox_, y + oy_ - y0_, r, c);
}
void Canvas::discAA(int x, int y, int r, uint16_t c, uint16_t bg) {
  if (!visible(y - r - 1, 2 * r + 3)) return;
  s_->fillSmoothCircle(x + ox_, y + oy_ - y0_, r, c, bg);
}
void Canvas::ring(int x, int y, int r, uint16_t c) {
  if (!visible(y - r, 2 * r + 1)) return;
  s_->drawCircle(x + ox_, y + oy_ - y0_, r, c);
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
  if (!visible((int)floorf(y - r) - 1, (int)ceilf(2 * r) + 3)) return;
  uint16_t* buf = (uint16_t*)s_->getPointer();
  const int SW = s_->width(), SH = s_->height();
  const float cx = x + ox_, cy = y + oy_ - y0_;
  const int xlo = max(0, cx0_ + ox_), xhi = min(SW, cx1_ + ox_);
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
  const float ymin = min(y0, y1) - r - 1, ymax = max(y0, y1) + r + 1;
  if (!visible((int)floorf(ymin), (int)ceilf(ymax - ymin) + 1)) return;
  uint16_t* buf = (uint16_t*)s_->getPointer();
  const int SW = s_->width(), SH = s_->height();
  const float ax = x0 + ox_, ay = y0 + oy_ - y0_, bx = x1 + ox_, by = y1 + oy_ - y0_;
  const float vx = bx - ax, vy = by - ay, vv = vx * vx + vy * vy;
  const int xlo = max(0, cx0_ + ox_), xhi = min(SW, cx1_ + ox_);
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
  int pen = (hc == 0 ? x : hc == 1 ? x - w / 2 : x - w) + ox_;
  const int base = top + F.ascent + oy_ - y0_;
  uint16_t* buf = (uint16_t*)s_->getPointer();
  const int SW = s_->width(), SH = s_->height();
  const int xlo = max(0, cx0_ + ox_), xhi = min(SW, cx1_ + ox_);
  sub &= 15;
  suby &= 15;
  const uint16_t fgs = sw16(fg);
  for (const char* p = t; *p;) {
    const UiGlyph* g = glyphOf(F, nextCp(p));
    if (!g) continue;
    const int gx = pen + g->dx, gy = base + g->dy;
    const int r0 = gy < 0 ? -gy : 0, r1 = (gy + g->h > SH) ? SH - gy : g->h;
    const uint8_t* bits = F.bits + g->off;
    auto alpha = [&](int r, int c) -> int {
      if (c < 0 || c >= g->w || r < 0 || r >= g->h) return 0;
      const int i = r * g->w + c;
      return (i & 1) ? (bits[i >> 1] & 15) : (bits[i >> 1] >> 4);
    };
    const int cols = sub ? g->w + 1 : g->w;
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
    pen += g->adv;
  }
}

void Canvas::layerBegin() {
  if (!layer_) return;
  layer_->fillSprite(TFT_BLACK);
  s_ = layer_;
}
void Canvas::layerBlend(uint8_t a32) {
  if (!layer_) return;
  s_ = base_;
  uint16_t* B = (uint16_t*)base_->getPointer();
  const uint16_t* L = (const uint16_t*)layer_->getPointer();
  const int n = base_->width() * base_->height();
  if (a32 >= 32) { memcpy(B, L, n * 2); return; }
  for (int i = 0; i < n; i++) if (B[i] != L[i]) B[i] = sw16(blend565(sw16(L[i]), sw16(B[i]), a32));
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
  // другий шар: потрібен — створити (якщо є суцільні 10 КБ із запасом), давно не потрібен — звільнити
  const uint32_t nowMs = millis();
  const bool want = g_layerUse && nowMs - g_layerUse < 1000;
  // 10 КБ шару — лише коли звичайної пам’яті вдосталь: після нього лишається ≥ 20 КБ (пачка кадрів Wi-Fi бере до ~30 КБ
  // на мить). Раніше дивились на getMaxAllocHeap() з IRAM — він завжди «дозволяв» (див. mem.h).
  if (want && !spr2.created() && dramBig() > (uint32_t)W * STRIP_H * 2 + 4096 && dramFree() > (uint32_t)W * STRIP_H * 2 + 20480) { spr2.setColorDepth(16); spr2.createSprite(W, STRIP_H); }
  else if (!want && spr2.created()) spr2.deleteSprite();
  TFT_eSprite* layer = spr2.created() ? &spr2 : nullptr;
  tft.startWrite();
  for (int s = 0; s < STRIPS; s++) {
    Canvas cv(&spr, layer, s * STRIP_H);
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

static void uiTask(void*) {
  uint32_t lastFrame = 0, fpsT0 = millis(), fpsN = 0;
  for (;;) {
    const uint32_t now = millis();
    const uint32_t period = g_tick ? g_tick(now) : 120;   // движется — ≈35 кадров/с, фон — 15, покой — 8; на шину уходят только изменившиеся плитки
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
  tft.invertDisplay(invert);
  tft.fillScreen(TFT_BLACK);
  tft.initDMA();
  spr.setColorDepth(16);
  spr.createSprite(W, STRIP_H);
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
void wantLayer() { g_layerUse = millis() | 1; }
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
    for (int s = 0; s < STRIPS; s++) {
      Canvas cv(&spr, nullptr, s * STRIP_H);
      g_render(cv);
      sink((const uint16_t*)spr.getPointer(), s * STRIP_H, STRIP_H, true, ctx);
    }
  }
  xSemaphoreGive(g_mutex);
  return ok;
}

}  // namespace ui
