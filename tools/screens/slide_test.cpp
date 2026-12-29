// Перехід між сторінками на моделі панелі: справжній src/ui_engine.cpp веде справжні сторінки src/display_ui.cpp.
// Перевіряємо кожен кадр, який побачить око: жодного чужого пікселя, рівний хід, ширина чорного краю, тривалість.
//   c++ -std=c++17 -O2 -w -DBMPCC_PANEL -I tools/screens/stub -I src -o slide_test tools/screens/slide_test.cpp && ./slide_test [папка]
#define main screens_main
#include "screens.cpp"
#undef main
static double load = 1; static std::mt19937 rng(1);
static double rnd(double a, double b) { return a + (b - a) * (rng() / 4294967296.0); }
static void cpu(double us) {                                  // робота процесора разом із задачами вищого пріоритету
  us *= load * rnd(0.85, 1.2);
  if (load > 1 && rnd(0, 1) < 0.15) us += rnd(100, 900);
  ui::tft.spend(us);
}
uint32_t millis() { return (uint32_t)(ui::tft.us / 1000); }
uint32_t micros() { ui::tft.spend(0.4); return (uint32_t)ui::tft.us; }
void vTaskDelay(uint32_t n) { ui::tft.to((floor(ui::tft.us / 1000) + n) * 1000 + rnd(2, load > 1 ? 250 : 40)); }
static void scene(ui::Canvas& cv) { cpu(ui::spr.width() == ui::W ? 1700 : 1500 + 60.0 * ui::spr.width()); renderScene(cv); }
static void fullFrame(uint32_t ms, std::vector<uint16_t>& out) {     // як сторінка має виглядати
  const double keep = ui::tft.us; const auto f = ui::g_frameMs; ui::g_frameMs = ms; out.clear();
  for (int s = 0; s < ui::STRIPS; s++) { ui::Canvas cv(&ui::spr, 0, s * ui::STRIP_H, ui::W, ui::STRIP_H); renderScene(cv); const uint16_t* p = (const uint16_t*)ui::spr.getPointer(); out.insert(out.end(), p, p + ui::W * ui::STRIP_H); }
  ui::g_frameMs = f; (void)keep;
}
static int touchAt = 0; static bool touchedNow() { return touchAt && ui::tft.us > touchAt; }
static int fails = 0;
static void one(const char* name, Page a, Page b, int dir, bool flip, int scan, double ld, int seed, bool tap, const char* dir_) {
  using namespace ui;
  rng.seed(seed); srand(seed); load = ld;
  tft = TFT_eSPI(); tft.scanMode = scan; tft.T = 16340 * rnd(0.93, 1.07); tft.fetch = rnd(0, 1.0); tft.F = -rnd(0, 15000); tft.us = 0; tft.line = 0;
  tft.us = 5e6; tft.line = 0; tft.F = 5e6 - rnd(0, 15000);
  g_flip = flip; tft.setRotation(flip ? 3 : 1); g_haveHashes = false; g_scan = false; g_panelT = 16340; g_panelN = 324; g_slide = 0; g_stats = {};
  if (!stage) stage = (uint16_t*)malloc(W * STAGE_ROWS * 2);
  const double c0 = tft.us; scanBegin(); const double calMs = (tft.us - c0) / 1000;
  s_page = a; s_pageT0 = millis(); s_msgUntil = 0; s_confirm = false; s_splashT0 = millis() - 2000; updateSnap(); formatValues();
  renderFrame(); renderFrame();
  std::vector<uint16_t> A = tft.g, B;
  if (tft.vsp) { printf("  ✗ зміщення на початку\n"); fails++; }
  tft.frames.clear(); tft.record = true; tft.spend(rnd(100, 14000));
  go(b, dir); g_slide = 0; touchAt = 0; if (tap) touchAt = (int)(tft.us + rnd(60000, 200000)); g_touched = touchedNow;
  const double t0 = tft.us; runSlide(dir); const uint32_t frozen = g_frameMs;
  const double t1 = tft.us; tft.spend(30000); tft.record = false;
  fullFrame(frozen, B);
  int bad = 0, seen = 0, blackMax = 0, stepMax = 0, lastS = 0, dup = 0; double errMax = 0, blackAvg = 0; std::vector<int> pos; std::vector<double> at;
  for (auto& f : tft.frames) {
    const int off = flip ? (W - f.vsp) % W : f.vsp; int s = dir > 0 ? off : (W - off) % W; if (s < lastS) s = W;
    int black = 0;
    for (int x = 0; x < W; x++) {
      const int m = (x + off) % W; const bool isNew = dir > 0 ? m < s : m >= W - s; int bk = 0, bc = 0;
      for (int y = 0; y < H; y++) {
        const uint16_t p = f.px[(size_t)y * W + x], want = (isNew ? B : A)[(size_t)y * W + m];
        if (p != want) { if (p == 0) bk++; else { if (!bad && getenv("SHOWBAD")) printf("  перший чужий: кадр %d, x %d, y %d, стовпчик %d (%s), крок %d, є %04x, треба %04x, у старій %04x, у новій %04x\n", (int)(&f - &tft.frames[0]), x, y, m, isNew ? "нова" : "стара", s, p, want, A[(size_t)y * W + m], B[(size_t)y * W + m]); bad++; bc++; } }
      }
      if (bk > 20) black++;
    }
    if (s > 0 && lastS < W) { seen++; blackMax = max(blackMax, black); blackAvg += black; stepMax = max(stepMax, s - lastS); if (s == lastS) dup++; pos.push_back(s); at.push_back(f.t); }
    lastS = s;
  }
  // рівність ходу: положення в кадрі проти кривої (зсув часу підбираємо)
  if (!tap) { double best = 1e9; for (double d = -40000; d < 40000; d += 250) { double e = 0; for (size_t i = 0; i < pos.size(); i++) e = max(e, fabs(pos[i] - W * (double)slideCurve((float)((at[i] - t0 - d) / SLIDE_US)))); best = min(best, e); } errMax = best; }
  std::vector<uint16_t> end(tft.g); int endBad = 0; for (size_t i = 0; i < end.size(); i++) endBad += end[i] != B[i];
  const bool ok = !bad && !endBad && !tft.raced && !tft.vsp && lastS == W && g_scan == (scan == 1) && (tap || dup <= (scan == 1 ? ld > 1.5 ? 4 : 1 : 3));
  if (!ok) fails++;
  printf("%s %-26s %s%s розгортка %s ×%.1f: %3.0f мс, кадрів %2d, крок ≤ %2d px, повторів %d, відхилення %.1f px, чорний край ≤ %d (сер. %.0f), чужих %d, у кінці %d, спізнень %u, калібр. %.0f мс\n",
         ok ? "✓" : "✗", name, dir > 0 ? "→" : "←", flip ? " поверн." : "", scan == 1 ? "так" : scan ? "шум" : "ні", ld, (t1 - t0) / 1000, seen, stepMax, dup, errMax, blackMax, seen ? blackAvg / seen : 0, bad, endBad, (unsigned)g_stats.slideLate, calMs);
  if (dir_) { FILE* h = fopen(dir_, "wb"); for (auto& f : tft.frames) for (uint16_t p : f.px) { const uint16_t c = (uint16_t)((p >> 8) | (p << 8)); const uint8_t q[3] = {(uint8_t)((c >> 11) * 255 / 31), (uint8_t)(((c >> 5) & 63) * 255 / 63), (uint8_t)((c & 31) * 255 / 31)}; fwrite(q, 1, 3, h); } fclose(h); printf("  кадрів у файлі: %zu\n", tft.frames.size()); }
}
int main(int argc, char** argv) {
  setvbuf(stdout, nullptr, _IOLBF, 0);
  ui::g_render = scene; ui::spr.createSprite(ui::W, ui::STRIP_H); buildKeypad(); buildKeys(); s_calValid = true; S.lang = 0; S.bright = 200;
  g_cam.ble = BleState::Connected; strcpy(g_cam.cameraName, "Pocket Cinema Camera 4K"); g_cam.iso = 800; g_cam.shutterAngleX100 = -1; g_cam.shutterSpeed = 50; g_cam.wbKelvin = 5600; g_cam.wbTint = 10; g_cam.apertureAV = 4;
  s_barFrom = s_barTo = C_DGREEN;
  const std::string o = argc > 1 ? argv[1] : "";
  one("головна → меню", Page::Main, Page::Menu, 1, false, 1, 1, 1, false, o.size() ? (o + "/fwd.rgb").c_str() : nullptr);
  one("меню → головна", Page::Menu, Page::Main, -1, false, 1, 1, 2, false, o.size() ? (o + "/back.rgb").c_str() : nullptr);
  one("без рядка розгортки", Page::Main, Page::Menu, 1, false, 0, 1, 3, false, o.size() ? (o + "/noscan.rgb").c_str() : nullptr);
  const Page P[] = {Page::Main, Page::Menu, Page::Lens, Page::Settings, Page::Info, Page::WifiStatus, Page::Pin, Page::Calib};
  int n = 0;
  for (int i = 0; i < 48; i++) {
    const Page a = P[i % 8], b = P[(i * 3 + 1) % 8 == i % 8 ? (i + 2) % 8 : (i * 3 + 1) % 8];
    char t[40]; snprintf(t, sizeof t, "сторінки %d → %d%s", (int)a, (int)b, i % 6 == 5 ? ", дотик" : "");
    one(t, a, b, i & 1 ? 1 : -1, (i >> 1) & 1, i % 5 == 0 ? 0 : i % 7 == 3 ? 2 : 1, i % 3 == 0 ? 1.0 : i % 3 == 1 ? 1.4 : 2.0, (getenv("SEED") ? atoi(getenv("SEED")) * 1000 : 100) + i, i % 6 == 5, nullptr); n++;
  }
  printf("переходів %d, з помилками %d\n", n + 3, fails);
  return fails ? 1 : 0;
}
