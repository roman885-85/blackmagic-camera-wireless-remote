// Стенд «голова й FZ-1 разом»: справжня задача моста (src/ptz.cpp з motion.cpp, nrf24.cpp і fz.cpp), приймач голови Zifon
// (nRF24 на її каналі) і блок FZ-1 зі своїм двійковим файлом — в одному ефірі, з тривалістю кожного біта. Питання одне: чи
// змінюється ритм пакетів голови (вона смикається від пауз), коли поруч працюють зум і фокус.
//   ptz_test pace <seed> <втрати %> <що: 0 — лише голова, 1 — голова + зум + фокус, 2 — ще й точка та налаштування, 3 — лише зум + фокус> [o | zNN | bNN]
//     o — блок на каналі голови; zNN — до блока не доходить NN % пакетів, назад — 15 %; bNN — блок глухне пачками, разом NN % часу
#include <unistd.h>
#include "Arduino.h"
#define main app_main
#include "app_test.cpp"
#undef main
#include "motion.cpp"
#include "ptz_protocol.cpp"
#include "ptz.cpp"
SerialStub Serial;
struct Done {};
static int g_locked = 0; static void (*g_task)(void*) = nullptr;
SemaphoreHandle_t xSemaphoreCreateMutex() { return (void*)1; }
void xSemaphoreTake(SemaphoreHandle_t, uint32_t) { if (g_locked++) { puts("✗ подвійне блокування"); _exit(3); } }
void xSemaphoreGive(SemaphoreHandle_t) { g_locked--; }
int xTaskCreatePinnedToCore(void (*f)(void*), const char*, uint32_t, void*, int, TaskHandle_t*, int) { g_task = f; return 1; }

struct Pk { u64 t; u8 h, v; };
static std::vector<Pk> g_hp;                       // пакети, що дійшли до голови
static std::vector<u64> g_zp;                      // пакети, що дійшли до блока
static u32 g_rng = 1; static double rn() { g_rng = g_rng * 1664525u + 1013904223u; return (g_rng >> 8) / 16777216.0; }

int main(int n, char** a) {
  if (n < 5) return 2;
  const int seed = atoi(a[2]), what = atoi(a[4]); const double loss = atof(a[3]) / 100; const bool old = n > 5 && a[5][0] == 'o';
  srand(seed); g_rng = seed * 7919 + 1;
  World w; W = &w; loadSym(); w.mcu.loadHex("build/FZ1.hex");
  Nrf head(w.air, "head");
  { const u8 ad[5] = {0x90, 0x70, 0xA1, 0x15, 0x00}; memcpy(head.a0, ad, 5); head.r[0] = 0x0F; head.r[1] = 1; head.r[2] = 1; head.r[3] = 3; head.r[5] = 10; head.r[6] = 0x26; head.r[0x11] = 5; head.st = Nrf::IDLE; head.setCe(true, 0); }
  head.onRx = [&](const Pkt& p, u64 t) { g_hp.push_back({t, p.d[2], p.d[3]}); };
  w.fz.onRx = [&](const Pkt&, u64 t) { g_zp.push_back(t); };
  w.tick = [&] { while (!head.rx.empty()) head.rx.pop_front(); };
  Set s; for (int i = 0; i < 2; i++) { s.ax[i].lo = -900000; s.ax[i].hi = 900000; s.ax[i].sm = 4; s.ax[i].vmax = 700; } if (old) { s.ch = 10; s.rate = 2; }
  put(s); w.br.por(); w.br.setCe(true, 0); w.air.loss = loss; w.air.seed = seed + 11;
  const char hard = n > 5 && a[5][0] != 'o' ? a[5][0] : 0; const double part = hard ? atof(a[5] + 1) / 100 : 0; u64 deaf = 0, hear = 0;
  if (hard) w.air.drop = [&](const Pkt& p) {
    if (p.ch == 10) return false;
    if (hard == 'z') return rn() < (p.ack ? 0.15 : part);
    while (p.t0 >= hear) { deaf = hear + (u64)(-log(1 - rn()) * 2.0 * MS); hear = deaf + (u64)(-log(1 - rn()) * 2.0 * part / (1 - part) * MS); }   // чує до deaf, далі глухий до hear
    return p.t0 >= deaf;
  };
  { Preferences p; p.begin("ptz"); p.putString("proto", "zifon-yt1500"); }
  if (what) w.on();
  ptzBegin();
  const u64 t0 = w.T + 2500 * MS, t1 = t0 + 12000 * MS; u64 next = 0, chg = 0, noise = 0; size_t m0 = 0, i0 = 0; float v[4] = {0, 0, 0, 0}; uint32_t q = 0; int done = 0; bool wasFz = false; u64 cmdAt = 0; double lat = 0;
  g_onSleep = [&] {
    if (g_locked) return;
    if (rn() < 0.02) w.go((u64)((0.2 + 1.8 * rn()) * MS));                 // веб-сервер і екран на тому ж ядрі
    if (w.T < t0) return;
    if (w.T >= t1) { if (done++ < 200) { if (done == 1) { ptzStop(++q); } return; } throw Done(); }
    if (!wasFz) { wasFz = true; CHECK(!what || fz::usable(), "блок на зв'язку до руху"); }
    if (w.T >= chg) {                                                      // ручки: щоразу інша швидкість усіх чотирьох осей
      chg = w.T + (u64)((250 + 500 * rn()) * MS);
      for (int i = 0; i < 4; i++) v[i] = (float)((rn() * 2 - 1) * (rn() < 0.15 ? 0 : 1));
      if (fabsf(v[0]) < 0.1f) v[0] = 0.4f;
      if (!what) v[2] = v[3] = 0;
      if (what == 3) { v[0] = v[1] = 0; if (fabsf(v[2]) < 0.1f) v[2] = 0.4f; }
      if (what == 2 && rn() < 0.5) { ptzLens(rn() < 0.5 ? 0 : 1, (float)rn(), 0.5f, 3); ptzLensSet(rn() < 0.5 ? fz::K_SM_Z : fz::K_SM_F, (uint16_t)(rn() * 6)); }
      next = 0;
    }
    if (w.T >= next) { next = w.T + 40 * MS; const char* e = ptzMove(v[0], v[1], v[2], ++q, 800, 1, v[3]); CHECK(!*e, "ptzMove: %s", e); if (!m0) { m0 = g_hp.size(); i0 = w.air.packets; cmdAt = w.T; } }
  };
  try { g_task(nullptr); } catch (const Done&) {}
  g_onSleep = nullptr;
  // паузи між сусідніми пакетами, що дійшли до голови, поки вона їде
  std::vector<double> g; for (size_t i = m0 + 1; i < g_hp.size() && g_hp[i].t < t1; i++) g.push_back((g_hp[i].t - g_hp[i - 1].t) / (double)MS);
  if (what) {                                                              // перерви між пакетами руху, що дійшли до блока
    std::vector<double> z; for (size_t i = 1; i < g_zp.size(); i++) if (g_zp[i - 1] >= t0 + 100 * MS && g_zp[i] < t1) z.push_back((g_zp[i] - g_zp[i - 1]) / (double)MS);
    std::sort(z.begin(), z.end()); CHECK(z.size() > 20, "пакетів блока %zu", z.size());
    double m = 0; for (double x : z) m += x; const uint32_t* c = fz::state().tries; unsigned long more = 0; for (int i = 1; i < 16; i++) more += c[i];
    if (!z.empty()) printf("   блок: %zu пакетів, перерви мс: середня %.1f, 90 %% ≤ %.1f, 99 %% ≤ %.1f, найдовша %.1f; з першої спроби %lu, з повторами %lu; без відповіді %lu: не чув %lu, чув %lu\n", z.size(), m / z.size(), z[(size_t)(0.9 * (z.size() - 1))], z[(size_t)(0.99 * (z.size() - 1))], z.back(), (unsigned long)c[0], more, (unsigned long)fz::state().noack, (unsigned long)fz::state().mute, (unsigned long)fz::state().half);
  }
  if (what == 3) return bad ? 1 : 0;
  std::sort(g.begin(), g.end()); CHECK(g.size() > 1000, "пакетів голови %zu", g.size()); if (g.empty()) return 1;
  auto pc = [&](double k) { return g[(size_t)(k * (g.size() - 1))]; }; int over6 = 0, over10 = 0; for (double x : g) { over6 += x > 6; over10 += x > 10; }
  double sum = 0; for (double x : g) sum += x; lat = (g_hp[m0].t - cmdAt) / (double)MS;
  printf("%s втрати %2.0f %%, seed %d: пакетів %zu, паузи мс: середня %.2f, половина ≤ %.2f, 99 %% ≤ %.2f, 99,9 %% ≤ %.2f, найдовша %.2f; > 6 мс — %d, > 10 мс — %d; лічильник моста %.1f; FZ ok %lu ні %lu; кроки %ld %ld\n",
    what == 0 ? "лише голова          " : what == 1 ? (old ? "голова + FZ (250К)   " : "голова + зум + фокус ") : "голова + усе одразу  ", loss * 100, seed, g.size(), sum / g.size(), pc(0.5), pc(0.99), pc(0.999), g.back(), over6, over10, s_gapMax / 1000.0,
    (unsigned long)fz::state().ok, (unsigned long)fz::state().noack, labs(w.steps[0]), labs(w.steps[1]));
  (void)i0;
  return bad ? 1 : 0;
}
