// Екран моста сам себе доглядає: справжні src/ui_engine.cpp і src/display_ui.cpp від увімкнення, побайтова модель панелі
// (panel.h) і всі несправності, які вона може мати. Перевіряємо головне — чи стоїть у пам’яті панелі те, що міст намалював,
// і за скільки це відновлюється саме.
//   c++ -std=c++17 -O2 -w -DBMPCC_PANEL -include random -include functional -I tools/screens/stub -I src -o heal tools/screens/heal_test.cpp && ./heal [початкове число] [частина частин]
#include <cstdarg>
#include <random>
#define main screens_main
#include "screens.cpp"
#undef main
static std::mt19937 rng(1);
static double rnd(double a, double b) { return a + (b - a) * (rng() / 4294967296.0); }
uint32_t millis() { return (uint32_t)(ui::tft.us / 1000); }
uint32_t micros() { ui::tft.spend(0.4); return (uint32_t)ui::tft.us; }
void vTaskDelay(uint32_t n) { ui::tft.to((floor(ui::tft.us / 1000) + n) * 1000 + rnd(2, 200)); }
static std::vector<uint16_t> want(320 * 240);                 // останнє, що міст намалював (з буфера, з якого пішло на екран)
static uint32_t g_strip = 0;
static void scene(ui::Canvas& cv) { ui::tft.spend(ui::spr.width() == ui::W ? rnd(1500, 2300) : 1500 + 60.0 * ui::spr.width()); renderScene(cv); if (ui::spr.width() == ui::W) { const uint16_t* p = (const uint16_t*)ui::spr.getPointer(); std::copy(p, p + ui::W * ui::STRIP_H, want.begin() + g_strip++ % ui::STRIPS * ui::W * ui::STRIP_H); } }
static int wrongPx() { const auto img = ui::tft.image(); int bad = 0; for (size_t i = 0; i < img.size(); i++) bad += img[i] != want[i]; return bad; }
static bool shown() { return ui::tft.awake && ui::tft.on && !ui::tft.inv && ui::tft.vsp == 0; }
struct Life { double okAt = -1; int worst = 0, looks = 0, badLooks = 0; };
static Life live(double sec, bool strict = false) {            // те саме, що uiTask(), і погляд на екран після кожного кадру
  using namespace ui; Life r; const double t0 = tft.us, end = t0 + sec * 1e6; uint32_t seen = g_stats.frames;
  while (tft.us < end) {
    uiStep();
    if (g_stats.frames != seen) {
      seen = g_stats.frames; const double keep = tft.us; const int bad = shown() && !g_dark ? wrongPx() : W * H; r.looks++;
      if (bad) { r.badLooks++; r.worst = max(r.worst, bad); r.okAt = -1; } else if (r.okAt < 0) r.okAt = (keep - t0) / 1e6;
    }
    vTaskDelay(6);
  }
  return r;
}
static int fails = 0, runs = 0, part = 0, parts = 1, number = 0;
static bool mine() { return number++ % parts == part; }     // частина перевірок — щоб іти кільком одразу
static void check(const char* name, bool ok, const char* fmt, ...) {
  char b[300]; va_list a; va_start(a, fmt); vsnprintf(b, sizeof b, fmt, a); va_end(a); runs++; if (!ok) fails++;
  if (!ok || !getenv("QUIET")) printf("%s %-52s %s\n", ok ? "✓" : "✗", name, b);
}
static void boot(int seed, bool flip, std::function<void()> before = nullptr) {      // увімкнення моста; панель — у якому завгодно стані
  using namespace ui; rng.seed(seed); srand(seed);
  tft = TFT_eSPI(); tft.dice = [] { return (uint32_t)rng(); }; tft.T = 16340 * rnd(0.93, 1.07); tft.us = tft.F = 1.2e6 + rnd(0, 3e5);
  for (auto& p : tft.ph) p = (uint16_t)rng();
  if (before) before();
  g_stats = {}; g_haveHashes = false; g_read = g_canRead = g_proof = g_dark = false; g_ill = 0; g_next = 0; g_freshAt = 0; g_unread = UNREAD_MS; g_initAt = 0; g_slide = 0; g_force = true;
  s_page = Page::Splash; s_splashT0 = millis(); s_pageT0 = 0; s_msgUntil = 0; s_confirm = false; s_fzTold = 0; s_goTo = -1;
  free(stage); stage = nullptr; g_strip = 0;
  begin(scene, tick, 0, false, flip);
}
int main(int argc, char** argv) {
  using namespace ui; setvbuf(stdout, nullptr, _IOLBF, 0);
  const int base = argc > 1 ? atoi(argv[1]) : 1; if (argc > 3) { part = atoi(argv[2]); parts = atoi(argv[3]); }
  buildKeypad(); buildKeys(); s_calValid = true; S.lang = 0; S.bright = 200; S.splash = true; S.dimIdx = 0;
  g_cam.ble = BleState::Connected; strcpy(g_cam.cameraName, "Pocket Cinema Camera 4K"); g_cam.iso = 25600; g_cam.shutterAngleX100 = -1; g_cam.shutterSpeed = 30; g_cam.wbKelvin = 3000; g_cam.wbTint = 22;
  // ---- запуск
  const struct { const char* n; std::function<void()> f; uint32_t inits; bool read; } B[] = {
    {"запуск: звичайний", nullptr, 0, true},
    {"запуск: панель застрягла від прошивки 2.2.16", [] { tft.freeze = 3; }, 0, true},
    {"запуск: усі параметри збиті", [] { tft.freeze = 1; tft.madctl = 0x77; tft.colmod = 0x66; tft.vsp = 133; tft.inv = true; }, 0, true},
    {"запуск: пам’ять не читається (нулі)", [] { tft.readMode = 1; }, 2, false},
    {"запуск: пам’ять не читається (одиниці)", [] { tft.readMode = 2; }, 2, false},
    {"запуск: пам’ять не читається (шум)", [] { tft.readMode = 3; }, 2, false},
  };
  for (auto& b : B) for (int flip = 0; flip < 2; flip++) {
    if (!mine()) continue;
    boot(base * 100 + number, flip, b.f); const auto r = live(8);
    check(b.n, r.okAt >= 0 && r.badLooks == 0 && g_stats.inits == b.inits && g_read == b.read && s_page == Page::Main && g_stats.slides == 1 && !g_stats.redraws,
          "%sкадрів %d, хибних %d, ініціалізацій понад першу %u, читається %d, перевірок %u, хибних перевірок %u", flip ? "повернутий, " : "", r.looks, r.badLooks, (unsigned)g_stats.inits, g_read, (unsigned)g_stats.checks, (unsigned)g_stats.wrong);
  }
  // ---- година спокою (тут — хвилина): жодної хибної тривоги; скільки забирає нагляд
  if (mine()) { boot(base * 100 + 50, false); live(6); const uint32_t c0 = g_stats.checks, f0 = g_stats.frames, k0 = g_stats.tilesSent; const double u0 = tft.readUs, t0 = tft.us; const auto r = live(60);
    check("хвилина спокою", !r.badLooks && !g_stats.wrong && !g_stats.redraws && !g_stats.inits, "перевірок %u, хибних %u, читання %.2f %% часу, кадрів/с %.1f, плиток за кадр %.1f", (unsigned)(g_stats.checks - c0), (unsigned)g_stats.wrong, (tft.readUs - u0) / (tft.us - t0) * 100, (g_stats.frames - f0) * 1e6 / (tft.us - t0), (double)(g_stats.tilesSent - k0) / (g_stats.frames - f0)); }
  // ---- несправність посеред роботи: коли екран знову такий, як треба
  const struct { const char* n; std::function<void()> f; double by; uint32_t inits; } X[] = {
    {"застряг на параметрі 1", [] { tft.freeze = 1; }, 3.6, 1}, {"застряг на параметрі 2", [] { tft.freeze = 2; }, 3.6, 1},
    {"застряг на параметрі 3 (поломка 29.12.2026)", [] { tft.freeze = 3; }, 3.6, 1}, {"застряг на параметрі 4", [] { tft.freeze = 4; }, 3.6, 1}, {"застряг на параметрі 7", [] { tft.freeze = 7; }, 3.6, 1},
    {"панель скинулась (просіло живлення)", [] { tft.reg(1); for (auto& p : tft.ph) p = (uint16_t)rng(); }, 4.5, 1},
    {"панель скинулась, пам’ять ціла", [] { tft.reg(1); }, 4.5, 1},
    {"зіпсована пам’ять: увесь екран", [] { for (auto& p : tft.ph) p = (uint16_t)rng(); }, 3.6, 0},
    {"зіпсована пам’ять: шматок", [] { const int a = rng() % 60000; for (int i = 0; i < 9000; i++) tft.ph[a + i] ^= 0x5A5A; }, 3.6, 0},
    {"збите зміщення прокрутки", [] { tft.vsp = 1 + rng() % 319; }, 3.6, 0},
    {"збитий поворот", [] { tft.madctl = 0x48; }, 4.5, 1}, {"збитий формат кольору", [] { tft.colmod = 0x66; }, 4.5, 1},
    {"вимкнувся показ", [] { tft.on = false; }, 3.6, 0}, {"заснула", [] { tft.awake = false; }, 3.6, 0}, {"інверсія", [] { tft.inv = true; }, 3.6, 0},
  };
  for (auto& x : X) for (int blind = 0; blind < 2; blind++) for (int k = 0; k < 3; k++) {
    if (!mine()) continue;
    boot(base * 1000 + number, k == 2, blind ? std::function<void()>([] { tft.readMode = 1; }) : nullptr); live(5 + rnd(0, 3)); x.f();
    if (blind && tft.freeze) continue;                        // не читається й застрягла: вилікувати нічим — так і було до 2.2.17
    const uint32_t i0 = g_stats.inits; const auto r = live(9);
    check(x.n, r.okAt >= 0 && r.okAt <= (blind ? 6.6 : x.by) && (blind ? g_stats.inits == i0 : g_stats.inits - i0 <= x.inits) && !tft.freeze,
          "%s%sекран цілий через %.2f с, екран наново %u, ініціалізацій %u", blind ? "без читання, " : "", k == 2 ? "повернутий, " : "", r.okAt, (unsigned)g_stats.redraws, (unsigned)(g_stats.inits - i0));
  }
  // ---- читання помиляється, а картинка ціла: не блимати
  for (double q : {0.002, 0.01, 0.03}) { if (!mine()) continue; boot(base * 100 + 70, false); tft.readBad = q; live(5); const uint32_t i0 = g_stats.inits; const auto r = live(60);
    check("хибні пікселі під час читання", !r.badLooks && g_stats.inits == i0, "частка %.1f %%: перевірок %u, хибних %u, екран наново %u, ініціалізацій %u", q * 100, (unsigned)g_stats.checks, (unsigned)g_stats.wrong, (unsigned)g_stats.redraws, (unsigned)(g_stats.inits - i0)); }
  for (int m = 1; m < 4; m++) { if (!mine()) continue; boot(base * 100 + 80 + m, false); live(5); tft.readMode = m; const auto r = live(240);
    check("читання пропало посеред роботи", g_stats.inits <= 3 && r.badLooks <= g_stats.inits * 2 + 2, "за 4 хв: ініціалізацій %u, екран наново %u, хибних поглядів %d з %d", (unsigned)g_stats.inits, (unsigned)g_stats.redraws, r.badLooks, r.looks); }
  // ---- шина з перешкодами: зрідка біт адреси вікна не такий
  for (double q : {0.0003, 0.002}) { if (!mine()) continue; boot(base * 100 + 90, false); live(5); tft.cmdBad = q; const auto r = live(120); tft.cmdBad = 0; const auto e = live(5);
    check("перешкоди: хибні адреси вікон", e.okAt >= 0 && e.okAt < 4 && r.badLooks < r.looks * (q < 0.001 ? 0.25 : 0.7), "частка %.2f %%: зі слідом %.1f %% кадрів, екран наново %u, ініціалізацій %u, потім цілий через %.2f с", q * 100, r.badLooks * 100.0 / r.looks, (unsigned)g_stats.redraws, (unsigned)g_stats.inits, e.okAt); }
  // ---- переходи між сторінками: одразу після них — усе на місці, навіть якщо панель застрягла саме тоді
  for (int k = 0; k < 24; k++) { if (!mine()) continue; boot(base * 1000 + 500 + k, k & 1); live(5); static const Page P[] = {Page::Menu, Page::Lens, Page::Settings, Page::Info, Page::Main};
    if (k >= 12) tft.freeze = 1 + k % 4; go(P[k % 5], k & 2 ? 1 : -1); const auto r = live(5);
    check(k < 12 ? "перехід" : "перехід на застряглій панелі", r.okAt >= 0 && r.okAt < (k < 12 ? 0.6 : 1.1) && g_stats.inits <= (k < 12 ? 0 : 1), "сторінка %d: цілий через %.2f с, екран наново %u, ініціалізацій %u", (int)s_page, r.okAt, (unsigned)g_stats.redraws, (unsigned)g_stats.inits); }
  printf("перевірок %d, з помилками %d\n", runs, fails);
  return fails ? 1 : 0;
}
