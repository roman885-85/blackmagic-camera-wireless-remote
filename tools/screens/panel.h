// Модель панелі ILI9341 для перевірок екрана (slide_test.cpp, heal_test.cpp). Час — у мікросекундах, розгортка 324 рядки уздовж
// довгої сторони, зміщення прокрутки 37h діє з початку кадру, DMA пише пікселі поступово.
// Регістри й пам’ять — побайтно, як у справжньої: команда, її параметри, вказівник запису у вікні. 29.12.2026 попередня модель
// «знала» лише прямокутники й пропустила справжню поломку: після D9h (читання параметра за номером n) панель складає КОЖЕН
// наступний байт у параметр № n, поки не прочитати пам’ять командою 2Eh. Поведінку знято з пам’яті екрана на пристрої.
#pragma once
#include <functional>
#include <vector>
struct PanelFrame { int vsp; double t; std::vector<uint16_t> px; };
struct TFT_eSPI {
  static constexpr int W = 320, H = 240, N = 324, PORCH = 2;
  // ---- що саме стоїть у панелі
  int madctl = 0, colmod = 0x66, sc = 0, ec = 239, sp = 0, ep = 319, vsp = 0, freeze = 0; bool awake = false, on = false, inv = false;
  std::vector<uint16_t> ph = std::vector<uint16_t>(W * H);     // пам’ять: рядок панелі (0…319) × стовпчик (0…239)
  int pc = 0, pr = 0; uint8_t part[3] = {0, 0, 0}; int parts = 0; uint8_t cmd = 0; int k = 0;
  // ---- час, розгортка, шина
  double us = 0, T = 16340, F = 0, fetch = 0; int line = 0, latched = 0, rot = 1; bool flip = false, record = false;
  std::vector<uint16_t> cur = std::vector<uint16_t>(W * H);
  std::vector<PanelFrame> frames;
  struct { double t0 = 0; size_t done = 0, n = 0; const uint16_t* src = nullptr; std::vector<uint16_t> copy; } d;
  bool raced = false, writing = false;
  uint32_t resets = 0, reads = 0; double readUs = 0;
  // ---- несправності, які вмикає перевірка
  int readMode = 0;                                            // 0 — читається, 1 — самі нулі, 2 — самі одиниці, 3 — шум
  double readBad = 0;                                          // частка пікселів, прочитаних хибно
  double cmdBad = 0;                                           // частка вікон, у яких один біт прийшов не таким
  bool dead = false;                                           // панель від’єднана: нічого не приймає
  int scanMode = 0;                                            // для прошивок до 2.2.16: 1 — рядок розгортки читається, 2 — шум
  static constexpr double PX = 0.4;                            // 16 біт на 40 МГц
  static uint16_t sw(uint16_t v) { return (uint16_t)(v >> 8 | v << 8); }
  size_t phys(int c, int r) const {                            // стовпчик і рядок вікна → місце в пам’яті за регістром 36h
    int row, col;
    if (madctl & 0x20) { row = madctl & 0x80 ? W - 1 - c : c; col = madctl & 0x40 ? H - 1 - r : r; }
    else { row = madctl & 0x80 ? W - 1 - r : r; col = madctl & 0x40 ? H - 1 - c : c; }
    return row >= 0 && row < W && col >= 0 && col < H ? (size_t)row * H + col : (size_t)-1;
  }
  uint16_t at(int x, int y) const { return ph[(size_t)(flip ? W - 1 - x : x) * H + (flip ? H - 1 - y : y)]; }
  std::vector<uint16_t> image() const { std::vector<uint16_t> o((size_t)W * H); for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) o[(size_t)y * W + x] = at(x, y); return o; }
  void pixel(uint16_t v) {
    const size_t i = phys(pc, pr); if (i != (size_t)-1) ph[i] = v;
    if (++pc > ec) { pc = sc; if (++pr > ep) pr = sp; }
  }
  void byte(uint8_t b) {                                       // байт кольору: 16 або 18 біт на піксель
    part[parts++] = b;
    if (colmod == 0x55) { if (parts == 2) { pixel((uint16_t)(part[0] | part[1] << 8)); parts = 0; } }
    else if (parts == 3) { pixel(sw((uint16_t)((part[0] >> 3) << 11 | (part[1] >> 2) << 5 | part[2] >> 3))); parts = 0; }
  }
  void reg(uint8_t c) {                                        // команда
    cmd = c; k = 0; parts = 0;
    if (dead) return;
    if (c == 0x01) { const auto keep = ph; const int f = freeze; (void)f; madctl = 0; colmod = 0x66; sc = sp = 0; ec = 239; ep = 319; vsp = 0; freeze = 0; awake = on = inv = false; ph = keep; resets++; }
    else if (c == 0x11) awake = true; else if (c == 0x10) awake = false;
    else if (c == 0x29) on = true; else if (c == 0x28) on = false;
    else if (c == 0x20) inv = false; else if (c == 0x21) inv = true;
    else if (c == 0x2C || c == 0x2E) { pc = sc; pr = sp; if (c == 0x2E) freeze = 0; }
  }
  void par(uint8_t b) {                                        // параметр команди: k-й байт — у k-й параметр, якщо 9Dh/D9h не застряг
    if (dead) return;
    if (cmd == 0x2C) { byte(b); return; }
    k++;
    const int n = cmd == 0xD9 || !freeze ? k : freeze;
    auto hi = [&](int& r, int m) { r = (r & 255) | (b & m) << 8; }; auto lo = [&](int& r) { r = (r & ~255) | b; };
    switch (cmd) {
      case 0x2A: if (n == 1) hi(sc, 1); else if (n == 2) lo(sc); else if (n == 3) hi(ec, 1); else if (n == 4) lo(ec); break;
      case 0x2B: if (n == 1) hi(sp, 1); else if (n == 2) lo(sp); else if (n == 3) hi(ep, 1); else if (n == 4) lo(ep); break;
      case 0x36: if (n == 1) madctl = b; break;
      case 0x3A: if (n == 1) colmod = b; break;
      case 0x37: if (n == 1) hi(vsp, 1); else if (n == 2) lo(vsp); break;
      case 0xD9: if (n == 1) freeze = b & 0x10 ? b & 15 : 0; break;
    }
  }
  std::function<uint32_t()> dice;                              // випадкові числа — від перевірки
  void window(int x0, int y0, int x1, int y1) {
    uint8_t a[8] = {(uint8_t)(x0 >> 8), (uint8_t)x0, (uint8_t)(x1 >> 8), (uint8_t)x1, (uint8_t)(y0 >> 8), (uint8_t)y0, (uint8_t)(y1 >> 8), (uint8_t)y1};
    if (cmdBad > 0 && dice && dice() / 4294967296.0 < cmdBad) { const uint32_t r = dice(); a[r >> 8 & 7] ^= 1 << (r & 7); }
    reg(0x2A); for (int i = 0; i < 4; i++) par(a[i]);
    reg(0x2B); for (int i = 4; i < 8; i++) par(a[i]);
  }
  void dmaTo(double t) {
    if (d.done >= d.n) return;
    size_t e = t <= d.t0 ? 0 : (size_t)((t - d.t0) / PX); if (e > d.n) e = d.n;
    for (; d.done < e; d.done++) {
      if (d.src[d.done] != d.copy[d.done]) raced = true;       // буфер змінили, поки він ішов по шині
      if (dead) continue;
      if (colmod == 0x55) pixel(d.copy[d.done]); else { byte(d.copy[d.done] & 255); byte(d.copy[d.done] >> 8); }
    }
  }
  void to(double t) {                                          // прожити до моменту t
    if (!record) { const double c = floor((t - F) / T) - 1; if (c > 0 && line == 0) { dmaTo(F + c * T); F += c * T; } }   // кадрів ніхто не дивиться
    for (;;) {
      const double tl = F + (line - (line > 0 ? fetch : 0)) * T / N;
      if (tl > t) break;
      dmaTo(tl);
      if (line == 0) latched = vsp;
      const int l = line - PORCH;
      if (record && l >= 0 && l < W) { const int m = (l + latched) % W, x = flip ? W - 1 - l : l; for (int y = 0; y < H; y++) cur[(size_t)y * W + x] = ph[(size_t)m * H + (flip ? H - 1 - y : y)]; }
      if (++line == N) { if (record) frames.push_back({latched % W, F, cur}); line = 0; F += T; }
    }
    dmaTo(t);
    us = t;
  }
  void spend(double t) { to(us + t); }
  // ---- те, що викликає прошивка (час — як у TFT_eSPI на 40 МГц запису й 16 МГц читання)
  void idle(const char* who) { if (d.done < d.n) { printf("  ✗ %s посеред DMA\n", who); exit(1); } }
  void writecommand(uint8_t c) { idle("команда"); spend(1); reg(c); }
  void writedata(uint8_t b) { idle("параметр"); spend(1); par(b); }
  void init() {
    dmaWait(); spend(100); reg(0x01); spend(150000);
    reg(0x36); par(0x48); reg(0x3A); par(0x55);
    reg(0x2B); for (uint8_t b : {0, 0, 1, 0x3F}) par(b); reg(0x2A); for (uint8_t b : {0, 0, 0, 0xEF}) par(b);
    reg(0x11); spend(120000); reg(0x29); spend(20);
  }
  void setRotation(int r) { dmaWait(); spend(3); rot = r; static const uint8_t M[8] = {0x48, 0x28, 0x88, 0xE8, 0xC8, 0x68, 0x08, 0xA8}; reg(0x36); par(M[r & 7]); if (r == 1 || r == 3) flip = r == 3; }
  void invertDisplay(bool v) { dmaWait(); spend(2); reg(v ? 0x21 : 0x20); }
  int lw() const { return rot & 1 ? W : H; } int lh() const { return rot & 1 ? H : W; }
  void fillRect(int x, int y, int w, int h, uint32_t c) { dmaWait(); spend(22 + w * h * PX); window(x, y, x + w - 1, y + h - 1); reg(0x2C); for (int i = 0; i < w * h; i++) { if (colmod == 0x55) pixel(sw((uint16_t)c)); else { byte(c >> 8); byte(c & 255); } } }
  void fillScreen(uint32_t c) { fillRect(0, 0, lw(), lh(), c); }
  void initDMA() {}
  void startWrite() { spend(4); writing = true; } void endWrite() { dmaWait(); spend(4); writing = false; }
  void dmaWait() { if (d.done < d.n) to(d.t0 + d.n * PX + 3); }
  void pushImageDMA(int x, int y, int w, int h, uint16_t* px) {
    dmaWait(); spend(22);
    if (!writing || x < 0 || y < 0 || x + w > lw() || y + h > lh()) { printf("  ✗ pushImageDMA(%d, %d, %d, %d) поза екраном або поза записом\n", x, y, w, h); exit(1); }
    window(x, y, x + w - 1, y + h - 1); reg(0x2C);
    d.n = (size_t)w * h; d.done = 0; d.t0 = us; d.src = px; d.copy.assign(px, px + d.n);
  }
  void readRect(int x, int y, int w, int h, uint16_t* out) {   // 2Eh: 18 біт на піксель, один порожній байт спереду
    dmaWait();
    if (writing) { printf("  ✗ читання посеред запису\n"); exit(1); }
    const double t0 = us; spend(30 + w * h * 3 * 1.6); readUs += us - t0; reads++;
    window(x, y, x + w - 1, y + h - 1); reg(0x2E);
    for (int i = 0; i < w * h; i++) {
      const size_t p = phys(pc, pr); uint16_t v = dead || p == (size_t)-1 ? 0 : ph[p];
      if (++pc > ec) { pc = sc; if (++pr > ep) pr = sp; }
      if (readMode == 1) v = 0; else if (readMode == 2) v = 0xFFFF; else if (readMode == 3) v = (uint16_t)(dice ? dice() : rand());
      else if (readBad > 0 && dice && dice() / 4294967296.0 < readBad) v ^= 1 << (dice() & 15);
      out[i] = v;
    }
  }
  uint8_t readcommand8(uint8_t c, uint8_t ix = 0) {            // бібліотека: D9h, 10h + номер, далі сама команда
    if (writing) { printf("  ✗ читання посеред запису\n"); exit(1); }
    spend(8 + rand() % 7); reg(0xD9); par(0x10 + ix); reg(c);
    if (c != 0x45 || scanMode == 0) return 0;
    if (scanMode == 2) return (uint8_t)rand();
    return ix == 1 ? line >> 8 : ix == 2 ? line & 255 : 0;
  }
};
