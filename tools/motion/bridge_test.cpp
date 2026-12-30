// Перевірка самої задачі голови з моста — src/ptz.cpp цілком, разом із двигуном (motion.cpp) і протоколом — на комп’ютері:
// віртуальний час, модель голови (head.h), радіо із втратами. sim.cpp перевіряє лише двигун; обидві помилки 24.12.2026
// (хибний «no_head» після 3 с переїзду й зайві «стоп» посеред руху) сиділи саме в задачі, тож стенд двигуна їх не бачив.
//   c++ -std=c++17 -O2 -I tools/motion/stub -I src -o /tmp/bridge-test tools/motion/bridge_test.cpp src/motion.cpp src/ptz_protocol.cpp src/fz.cpp && /tmp/bridge-test
// Інший варіант файла (порівняти зі старим): додати -DPTZ_FILE='"/шлях/ptz.cpp"'
#include <stdarg.h>
#include <sys/wait.h>
#include <unistd.h>
#include <algorithm>
#include <map>
#include <vector>

#include "Arduino.h"
#include "head.h"
#ifndef PTZ_FILE
#define PTZ_FILE "../../src/ptz.cpp"
#endif
#include PTZ_FILE

// ---- світ: час, голова, ефір
static uint64_t g_us = 0, g_headUs = 0, g_pktUs = 0;
static Real g_real;
static int g_cmd[2] = {0, 0};
static bool g_headOn = true, g_module = true;
static float g_loss = 0;
static long g_packets = 0, g_breaks = 0;           // breaks — «стоп», після якого за < 60 мс знову рух (ривок посеред ходу)
static uint64_t g_stopUs = 0;
static bool g_wasMove = false;
static uint32_t g_deafUs = 2600;                    // скільки триває пакет без відповіді (на мосту з повтором — 5000)
static uint64_t g_sendAt = 0; static long g_gaps = 0, g_long = 0, g_gapMax = 0;     // паузи між початками пакетів руху: усього, довших за 8 мс, найбільша, мкс
static bool g_unit = false;                         // блок FZ-1 на зв’язку
static uint8_t g_lim = 0; static int g_go[2] = {0, 0}, g_quick = 0;    // межі задані; їде «у положення»; швидких «стоп»
static int g_ring[2] = {0, 0}; static long g_ringN = 0, g_ringStops = 0; static uint64_t g_ringAt = 0, g_ringGap = 0;
SerialStub Serial;
static void world() {
  while (g_headUs + 1000 <= g_us) {
    g_headUs += 1000;
    if (g_headUs > g_pktUs + 120000) g_cmd[0] = g_cmd[1] = 0;      // голова без пакетів стає сама
    g_real.step(g_headOn ? g_cmd[0] : 0, g_headOn ? g_cmd[1] : 0, 0.001f);
  }
}
static void spend(uint32_t us) { g_us += us; world(); }
// На мосту ядро ділять веб-сервер, екран, Bluetooth: у 2 % випадків між двома рядками коду минає 0,3–3 мс.
uint32_t micros() { return (uint32_t)g_us; }
uint32_t millis() { spend(20 + rng() % 61); if (rng() % 100 < 2) spend(300 + rng() % 2700); return (uint32_t)(g_us / 1000); }

namespace nrf {
const char* txName(Tx r) { return r == Tx::Ok ? "ok" : r == Tx::NoAck ? "noack" : r == Tx::Timeout ? "timeout" : "no_module"; }
bool begin(int, int, int, int, int, int) { return g_module; }
bool present() { return g_module; }
bool recheck() { return g_module; }
void configure(const Radio&) {}
Tx send(const uint8_t* d, uint8_t n) {
  const bool run = n >= 5 && d[1] == 0x3F;
  if (run && g_sendAt) { const long g = (long)(g_us - g_sendAt); g_gaps++; if (g > 8000) g_long++; if (g > g_gapMax) g_gapMax = g; }
  g_sendAt = run ? g_us : 0;
  if (!g_headOn || uni(0, 1) < g_loss) { spend(g_deafUs); return Tx::NoAck; }
  spend(1000 + rng() % 400);
  g_packets++; g_pktUs = g_us;
  int c[2] = {0, 0};
  if (n >= 5 && d[1] == 0x3F) {
    const int h = d[2] >> 4, v = d[3] >> 4;
    if (h == 5) c[0] = d[2] & 15; else if (h == 3) c[0] = -(d[2] & 15);
    if (v == 11) c[1] = d[3] & 15; else if (v == 9) c[1] = -(d[3] & 15);
  }
  const bool move = c[0] || c[1];
  if (!move && g_wasMove) g_stopUs = g_us;
  if (move && !g_wasMove && g_stopUs && g_us - g_stopUs < 60000) g_breaks++;
  g_wasMove = move; g_cmd[0] = c[0]; g_cmd[1] = c[1];
  return Tx::Ok;
}
Tx sendTo(const uint8_t*, const uint8_t*, uint8_t) { spend(2600); return Tx::NoAck; }
// Блок FZ-1 (спрощений: приймає рух, відповідає станом; справжню прошивку блока ганяє окремий стенд). Без g_unit — мовчить.
uint32_t again() { return 0; }
Tx sendDpl(const uint8_t*, const uint8_t* d, uint8_t len, uint8_t* a, uint8_t& n, const Via& v, Seen& seen) {
  n = 0; seen = {1, true}; spend(v.rate == R250K ? 2100 : 1100);
  if (!g_unit || v.rate == R250K || uni(0, 1) < g_loss) return Tx::NoAck;
  if (d[0] == 0xB3 && d[2] == 6) { g_go[d[3] & 1] = 1; g_ring[d[3] & 1] = 0; }                       // GOTO16
  if (d[0] == 0xB3 && d[2] == 5) for (int k = 0; k < 2; k++) if (d[7] >> k & 1) g_go[k] = 0;        // рух цією віссю — і «0» — скасовує
  if (d[0] == 0xB3 && d[2] == 2) { g_quick++; for (int k = 0; k < 2; k++) if (d[3] >> k & 1) g_go[k] = 0; }
  if (d[0] == 0xB3 && (d[2] == 5 || d[2] == 2)) {                        // MOVE16 / STOP
    int c[2] = {0, 0};
    if (d[2] == 5) for (int k = 0; k < 2; k++) c[k] = (int16_t)(d[3 + 2 * k] | d[4 + 2 * k] << 8);
    if (g_ring[0] || g_ring[1]) g_ringGap = std::max(g_ringGap, g_us - g_ringAt);      // найдовша тиша посеред ходу кілець
    for (int k = 0; k < 2; k++) { if (g_ring[k] && !c[k]) g_ringStops++; g_ring[k] = c[k]; }
    g_ringAt = g_us; g_ringN++;
  }
  memset(a, 0, 32);
  if (d[2] == 8) { a[0] = 0xB8; a[1] = d[1]; a[2] = 3; a[3] = 1; a[4] = 1; a[6] = a[7] = 3; a[8] = a[10] = 0xF4; a[9] = a[11] = 1; a[12] = 0xDC; a[13] = 5; memcpy(a + 21, "3.0.0", 5); a[30] = 3; n = 32; }
  else { a[0] = 0xB4; a[1] = d[1]; a[2] = g_lim; a[7] = 120; a[8] = 3; n = 11; }
  for (int k = 0; k < n - 1; k++) a[n - 1] ^= a[k];
  (void)len; return Tx::Ok;
}
void listen(bool) {}
void beaconOn(const uint8_t*, uint8_t) {}
void beacon(uint8_t, const uint8_t*, uint8_t) {}
void beaconOff() {}
bool listening() { return false; }
int receive(uint8_t*, uint8_t) { return -1; }
void scan(uint8_t c[126], int) { memset(c, 0, 126); }
uint8_t reg(uint8_t) { return 0; }
}  // namespace nrf
namespace fz { bool imgRead(uint32_t, void*, uint32_t) { return false; } void note(const char*) {} }

// ---- FreeRTOS: задача ptz — єдина; події сценарію виконуються, коли вона спить
struct Done {};
static void (*g_task)(void*) = nullptr;
static std::function<bool(uint32_t)> g_hook;       // мс від початку сценарію; false — кінець
static uint64_t g_t0 = 0;
SemaphoreHandle_t xSemaphoreCreateMutex() { return (void*)1; }
static int g_locked = 0;
void xSemaphoreTake(SemaphoreHandle_t, uint32_t) { if (g_locked++) { printf("✗ подвійне блокування\n"); _exit(3); } }
void xSemaphoreGive(SemaphoreHandle_t) { g_locked--; }
int xTaskCreatePinnedToCore(void (*f)(void*), const char*, uint32_t, void*, int, TaskHandle_t*, int) { g_task = f; return 1; }
void vTaskDelay(uint32_t ms) {
  const uint64_t to = (g_us / 1000 + ms) * 1000;   // прокидається на межі такту, як FreeRTOS
  spend((uint32_t)(to - g_us));
  if (!g_hook((uint32_t)((g_us - g_t0) / 1000))) throw Done();
}

// ---- помічники сценаріїв
typedef std::map<std::string, std::string> Args;
static String add(int bank, Args a) {
  return ptzPointOp(bank, "add", -1, [&](const char* k) { return String(a[k]); }, [&](const char* k) { return a.count(k) > 0; });
}
static std::string num(float v) { char b[32]; snprintf(b, sizeof b, "%.3f", v); return b; }
static void point(int bank, float p, float t, int speed, float hold) { add(bank, {{"pan", num(p)}, {"tilt", num(t)}, {"speed", num((float)speed)}, {"accel", "1"}, {"smooth", "70"}, {"hold", num(hold)}}); }
static void boot(uint64_t startMs = 1000, bool rough = false) {
  g_us = g_headUs = startMs * 1000; g_real.rough = rough;
  if (rough) g_real.spoil(.10f, .06f);
  Preferences p; p.begin("ptz"); p.putString("proto", "zifon-yt1500"); p.end();
  ptzBegin();
}
static void play(std::function<bool(uint32_t)> h) { g_hook = h; g_t0 = g_us; try { g_task(nullptr); } catch (Done&) {} g_locked = 0; }

// Спостерігач програми: справжня похибка в кожній точці, найдовший переїзд; картинка (якщо ввімкнена) підказує положення
struct Watch {
  std::vector<std::pair<float, float>> pts; std::vector<float> err; int ph = -1, at = -1; uint32_t moveAt = 0; float longest = 0; bool picture = false;
  struct Shot { uint32_t due; float p, t; }; std::deque<Shot> eye; uint32_t shotAt = 0;
  void look(uint32_t ms) {
    const int p = s_runBank >= 0 ? s_prog.phase() : 0, i = s_prog.at();
    if (p == Program::Moving && ph != p && ph != Program::Aligning) moveAt = ms;
    if (p != Program::Moving && ph == Program::Moving) longest = fmaxf(longest, (ms - moveAt) / 1000.0f);
    // у «паузі» похибка міряється, коли голова вже докотилась: під кінець паузи точку ще не змінено
    if (p != Program::Holding && ph == Program::Holding && at >= 0 && at < (int)pts.size()) err.push_back(hypotf(g_real.cam[0] - pts[at].first, g_real.cam[1] - pts[at].second));
    ph = p; at = i;
    if (!picture) return;
    if (ms >= shotAt) { shotAt = ms + 120; eye.push_back({ms + (uint32_t)uni(170, 230), g_real.cam[0] + uni(-.02f, .02f), g_real.cam[1] + uni(-.02f, .02f)}); }
    if (!eye.empty() && ms >= eye.front().due) { ptzSee(eye.front().p, eye.front().t, 200); eye.pop_front(); }
  }
  float worst() const { float m = 0; for (float e : err) m = fmaxf(m, e); return m; }
};
static int g_bad = 0;
static void check(bool ok, const char* fmt, ...) {
  char b[400]; va_list l; va_start(l, fmt); vsnprintf(b, sizeof b, fmt, l); va_end(l);
  printf("  %s %s\n", ok ? "✓" : "✗", b); if (!ok) g_bad++;
}
static int g_all = 0, g_failed = 0;
static void scene(const char* name, std::function<void()> f) {     // кожен сценарій — в окремому процесі: у ptz.cpp стан статичний
  printf("%s\n", name); fflush(stdout); g_all++;
  const pid_t p = fork();
  if (!p) { f(); fflush(stdout); _exit(g_bad ? 1 : 0); }
  int st = 0; waitpid(p, &st, 0);
  if (!WIFEXITED(st) || WEXITSTATUS(st)) { g_failed++; if (!WIFEXITED(st)) printf("  ✗ процес упав\n"); }
}
static uint32_t rnd(uint32_t a, uint32_t b) { return a + rng() % (b - a + 1); }

int main() {
  scene("1. Програма з довгим переїздом (дві точки, 30° і 8°, три пуски)", [] {
    boot(); Watch w; w.pts = {{0, 0}, {30, 8}}; point(8, 0, 0, 60, 1); point(8, 30, 8, 60, 1);
    int runs = 0; std::string err; uint32_t next = 200;
    play([&](uint32_t ms) { w.look(ms); if (s_runBank < 0 && ms >= next) { if (*s_progErr) { err = s_progErr; return false; } if (runs == 3) return false; ptzRun(8, 0, false, false); runs++; next = ms + 1500; } else if (s_runBank >= 0) next = ms + 1500; return ms < 120000; });
    check(err.empty() && runs == 3, "програма дійшла до кінця всі три рази%s%s", err.empty() ? "" : " — ні, зупинка: ", err.c_str());
    check(w.longest > 3, "переїзд справді довший за 3 с (%.1f с)", w.longest);
    check(!s_nDeadman && !g_breaks, "зайвих «стоп» посеред руху немає (мертва рука %u, ривків %ld)", s_nDeadman, g_breaks);
    check(w.worst() < .3f, "похибка в точках за розрахунком — до %.2f°", w.worst());
  });
  scene("2. Програма по колу хвилину, чотири точки, голова «шорстка», картинка підказує", [] {
    boot(1000, true); Watch w; w.picture = true; w.pts = {{0, 0}, {22, -4}, {5, 9}, {-18, -3}};
    for (auto& q : w.pts) point(8, q.first, q.second, (int)rnd(30, 90), .8f);
    ptzSetLoop(true); bool on = false, broke = false;
    play([&](uint32_t ms) { w.look(ms); if (!on && ms > 200) { on = true; ptzRun(8, 0, false, true); } if (on && s_runBank < 0) { broke = true; return false; } return ms < 60000; });
    check(!broke, "жодної зупинки за хвилину%s%s", broke ? " — ні: " : "", broke ? s_progErr : "");
    check(!s_nDeadman && !g_breaks, "зайвих «стоп» немає (мертва рука %u, ривків %ld)", s_nDeadman, g_breaks);
    check(w.err.size() >= 5 && w.worst() < .4f, "похибка в точках із картинкою — до %.2f° (точок %d)", w.worst(), (int)w.err.size());
  });
  scene("3. Ефір губить кожен сьомий пакет", [] {
    boot(); g_loss = .15f; Watch w; w.pts = {{0, 0}, {30, 8}}; point(8, 0, 0, 60, 1); point(8, 30, 8, 60, 1); bool on = false, end = false;
    play([&](uint32_t ms) { w.look(ms); if (!on && ms > 200) { on = true; ptzRun(8, 0, false, false); } if (on && s_runBank < 0) { end = true; return false; } return ms < 60000; });
    check(end && !*s_progErr, "програма дійшла до кінця%s%s", *s_progErr ? " — ні: " : "", s_progErr);
    check(!s_nDeadman && !g_breaks, "зайвих «стоп» немає (мертва рука %u, ривків %ld)", s_nDeadman, g_breaks);
    check(w.worst() < .5f, "похибка — до %.2f°", w.worst());
  });
  scene("4. Клієнт замовк (HTTP — 1 с, програма — 0,4 с): голова стає сама", [] {
    boot();
    for (int dl : {1000, 400}) {
      uint32_t last = 0, stop = 0; const uint32_t b = s_nDeadman; g_wasMove = false;
      play([&](uint32_t ms) { if (ms < 2000 && ms - last >= 100) { last = ms; ptzMove(.6f, .3f, 0, 0, (uint16_t)dl); } if (!stop && ms > 2000 && !g_wasMove) stop = ms - last; return ms < 5000; });
      check(stop > (uint32_t)dl - 5 && stop < (uint32_t)dl + 60, "без команд %d мс — «стоп» голові через %u мс", dl, stop);
      check(s_nDeadman == b + 1 && !g_cmd[0] && !g_cmd[1], "спрацювала рівно раз, голова стоїть");
    }
  });
  scene("5. Ручний рух по 12 команд на секунду, хвилину: жодного зайвого «стоп»", [] {
    boot(); uint32_t last = 0; g_breaks = 0;
    play([&](uint32_t ms) { if (ms - last >= 80) { last = ms; ptzMove(.5f * sinf(ms / 3000.0f) + .6f * (ms % 8000 < 4000 ? 1 : -1), .4f, 0, ms, 400, 7); } return ms < 60000; });
    check(!s_nDeadman && !g_breaks, "мертва рука %u, ривків %ld", s_nDeadman, g_breaks);
  });
  scene("6. Голова вимкнена: програма зупиняється з «no_head», положення не «їде»", [] {
    boot(); g_headOn = false; point(8, 0, 0, 60, 1); point(8, 30, 8, 60, 1); uint32_t on = 0, off = 0;
    play([&](uint32_t ms) { if (!on && ms > 200) { on = ms; ptzRun(8, 1, false, false); } if (on && !off && s_runBank < 0) off = ms - on; return ms < 9000; });
    check(!strcmp(s_progErr, "no_head") && off > 2900 && off < 3600, "причина «%s» через %.1f с", s_progErr, off / 1000.0f);
    check(fabsf(s_head.pos(0)) < .3f && fabsf(s_head.pos(1)) < .3f, "розрахунок лишився на місці: %.2f°, %.2f°", s_head.pos(0), s_head.pos(1));
  });
  scene("7. Голова зникла посеред переїзду й повернулась через 2 с", [] {
    boot(); point(8, 40, 0, 40, 1); uint32_t on = 0;
    play([&](uint32_t ms) { if (!on && ms > 200) { on = ms; ptzRun(8, 0, false, false); } g_headOn = !(on && ms - on > 2500 && ms - on < 4500); return ms < 40000 && !(on && ms > 1000 && s_runBank < 0); });
    check(!*s_progErr, "програма доїхала%s%s", *s_progErr ? " — ні: " : "", s_progErr);
    check(fabsf(g_real.cam[0] - 40) < 1.0f, "голова в точці: %.2f° із 40°", g_real.cam[0]);
  });
  scene("8. Рука перебиває програму, «стоп» зупиняє (50 випадків)", [] {
    boot(); int badHand = 0, badStop = 0; point(8, -25, 5, 60, 1); point(8, 25, -5, 60, 1);
    for (int i = 0; i < 50; i++) {
      const uint32_t t1 = rnd(300, 4500), t2 = t1 + rnd(200, 1500); uint32_t last = 0; bool on = false, st = false;
      play([&](uint32_t ms) {
        if (!on && ms > 50) { on = true; ptzRun(8, i & 1, false, false); }
        if (i % 2 && ms > t1 && ms < t2 && ms - last >= 80) { last = ms; ptzMove(.5f, 0, 0, 0, 400); }
        if (i % 2 && ms > t1 + 60 && ms < t2 - 60 && (s_runBank >= 0 || g_cmd[0] != 4)) badHand++;
        if (ms > t2 && !st) { st = true; ptzStop(); }
        if (ms > t2 + 60 && (s_runBank >= 0 || g_cmd[0] || g_cmd[1])) badStop++;
        return ms < t2 + 900; });
    }
    check(!badHand, "під рукою голова їде за рукою (порушень %d мс)", badHand);
    check(!badStop, "після «стоп» стоїть (порушень %d мс)", badStop);
  });
  scene("9. Лічильник часу моста переходить через нуль (49,7 доби) посеред програми й ручного руху", [] {
    boot(4294967296ull - 4000); Watch w; w.pts = {{0, 0}, {30, 8}}; point(8, 0, 0, 60, 1); point(8, 30, 8, 60, 1); bool on = false, end = false;
    play([&](uint32_t ms) { w.look(ms); if (!on && ms > 200) { on = true; ptzRun(8, 0, false, false); } if (on && s_runBank < 0) { end = true; return false; } return ms < 60000; });
    check(end && !*s_progErr && w.worst() < .3f, "програма через «нуль» дійшла до кінця, похибка до %.2f°%s%s", w.worst(), *s_progErr ? " — ні: " : "", s_progErr);
    check(!s_nDeadman && !g_breaks, "зайвих «стоп» немає (мертва рука %u, ривків %ld)", s_nDeadman, g_breaks);
  });
  scene("10. Міст працює 30 діб без голови, тоді пуск програми: «no_head», а не їзда навмання", [] {
    boot(); bool first = false; point(8, 30, 8, 60, 1); uint32_t on = 0, off = 0;
    play([&](uint32_t ms) { if (!first && ms > 100) { first = true; ptzMove(.3f, 0, 0, 0, 400); } return ms < 3000; });      // голова колись відповіла
    g_headOn = false; const uint64_t skip = 30ull * 86400 * 1000000; g_us += skip; g_headUs += skip; g_pktUs += 0;
    play([&](uint32_t ms) { if (!on && ms > 200) { on = ms; ptzRun(8, 0, false, false); } if (on && !off && s_runBank < 0) off = ms - on; return ms < 9000; });
    check(!strcmp(s_progErr, "no_head") && off > 2900 && off < 3600, "причина «%s» через %.1f с, розрахунок від’їхав на %.1f°", s_progErr, off / 1000.0f, s_head.pos(0));
  });
  // 11–15: голова й блок FZ-1 разом — ніхто нікому не заважає
  for (int old = 0; old < 2; old++)
  scene(old ? "12. Те саме зі старою програмою (рух «0, 0» разом із зумом): голова не смикається" : "11. Програма голови йде, а зум і фокус тримають 6 разів по 2 с: голова їде рівно, кільця — без пауз", [old] {
    boot(); g_unit = true; Watch w; w.pts = {{0, 0}, {30, 8}}; point(8, 0, 0, 60, 1); point(8, 30, 8, 60, 1); ptzSetLoop(true);
    uint32_t last = 0, seq = 0; bool on = false, broke = false, held = false; int rounds = 0;
    play([&](uint32_t ms) { w.look(ms); if (!on && ms > 1200) { on = true; ptzRun(8, 0, false, false); }
      if (on && s_runBank < 0) { broke = true; return false; }
      const bool hold = ms > 3000 && ms < 27000 && (ms - 3000) % 4000 < 2000;
      if (hold && ms - last >= 40) { last = ms; ptzMove(0, 0, .5f, ++seq, 800, 7, -.25f, old ? PTZ_ALL : PTZ_LENS); }
      if (held && !hold) { rounds++; if (old) ptzMove(0, 0, 0, ++seq, 800, 7, 0); else ptzStop(++seq, 7, PTZ_LENS); } held = hold; return ms < 28000; });
    check(!broke && rounds == 6, "програма голови не зупинилась (утримань %d)%s%s", rounds, broke ? " — ні: " : "", broke ? s_progErr : "");
    check(!s_nDeadman && !g_breaks, "зайвих «стоп» голові немає (мертва рука %u, ривків %ld)", s_nDeadman, g_breaks);
    check(w.worst() < .3f, "похибка голови в точках — до %.2f°", w.worst());
    check(g_ringStops == 12 && !g_ring[0] && !g_ring[1], "кільця стають лише тоді, коли відпустили (зупинок %ld)", g_ringStops);
    check(g_ringN > 400 && g_ringGap < 65000, "команд кільцям %ld, найдовша тиша посеред ходу %.0f мс", g_ringN, g_ringGap / 1000.0);
  });
  scene("13. Двоє: один веде голову, другий — фокус; «стоп» голови фокуса не чіпає", [] {
    boot(); g_unit = true; uint32_t lastA = 0, lastB = 0, a = 0, b = 0; bool was = false; int bad = 0;
    play([&](uint32_t ms) { const bool head = ms > 1500 && ms < 19000 && ms % 3000 < 1700, foc = ms > 1600 && ms < 18500;
      if (head && ms - lastA >= 40) { lastA = ms; ptzMove(.6f, 0, 0, ++a, 800, 7, 0, PTZ_HEAD); }
      if (was && !head) for (int k = 0; k < 3; k++) ptzStop(++a, 7, PTZ_HEAD); was = head;
      if (foc && ms - lastB >= 120) { lastB = ms; ptzMove(0, 0, 0, ++b, 0, 9, .4f, PTZ_LENS); }
      if (ms > 1800 && ms < 18500 && !g_ring[1]) bad++;
      if (ms >= 18500 && ms < 18600) ptzStop(++b, 9, PTZ_LENS);
      return ms < 19500; });
    check(!bad && g_ringStops == 1, "фокус іде без перерви 17 с (без руху %d мс, зупинок %ld)", bad, g_ringStops);
    check(!g_breaks && !s_nDeadman && !g_cmd[0], "голова їде й стає за своєю рукою (ривків %ld)", g_breaks);
  });
  scene("14. Той, хто вів зум, зник посеред програми голови: кільце стає само, програма йде далі", [] {
    boot(); g_unit = true; point(8, 0, 0, 40, 1); point(8, 40, 8, 40, 1); ptzSetLoop(true); uint32_t last = 0, seq = 0, off = 0; bool on = false;
    play([&](uint32_t ms) { if (!on && ms > 1200) { on = true; ptzRun(8, 0, false, false); }
      if (ms > 3000 && ms < 5000 && ms - last >= 40) { last = ms; ptzMove(0, 0, .8f, ++seq, 800, 7, 0, PTZ_LENS); }
      if (ms >= 5000 && !off && !g_ring[0]) off = ms - last;
      return ms < 12000; });
    check(off > 790 && off < 860, "кільце стало через %u мс тиші", off);
    check(s_runBank >= 0 && !g_breaks, "програма голови йде далі (ривків %ld)", g_breaks);
  });
  scene("15. «Стоп» усьому: і програма голови, і кільця", [] {
    boot(); g_unit = true; point(8, 0, 0, 40, 1); point(8, 40, 8, 40, 1); uint32_t last = 0, seq = 0; bool on = false, st = false; int bad = 0;
    play([&](uint32_t ms) { if (!on && ms > 1200) { on = true; ptzRun(8, 1, false, false); }
      if (ms > 2000 && ms < 4000 && ms - last >= 40) { last = ms; ptzMove(0, 0, .8f, ++seq, 800, 7, -.3f, PTZ_LENS); }
      if (ms >= 4000 && !st) { st = true; ptzStop(++seq, 7); }
      if (ms > 4060 && (s_runBank >= 0 || g_cmd[0] || g_cmd[1] || g_ring[0] || g_ring[1])) bad++;
      return ms < 6000; });
    check(!bad, "за 60 мс стоїть усе (порушень %d мс)", bad);
  });
  scene("16. Зум їде «у положення», фокус веде рука: відпустили, спинили один зум, «Стоп» усьому", [] {
    boot(); g_unit = true; g_lim = 3; uint32_t last = 0, seq = 0; int k = 0, bad = 0, foc = 0; std::string err;
    play([&](uint32_t ms) {
      auto at = [&](int i, uint32_t t) { return k == i && ms >= t && ++k; };
      if (at(0, 1500)) err += ptzLens(0, .8f, .5f);
      if (ms > 1800 && ms < 5000 && ms - last >= 40) { last = ms; ptzMove(0, 0, 0, ++seq, 800, 7, .3f, PTZ_LENS); }
      if (ms > 1600 && ms < 2990 && !g_go[0]) bad++;                    // рука на фокусі руху зуму не чіпає
      if (at(1, 3000)) err += ptzLensRest(0);
      if (ms > 3060 && ms < 3990 && g_go[0]) bad += 1000;
      if (ms > 1900 && ms < 4990 && !g_ring[1]) foc++;
      if (at(2, 4000)) err += ptzLens(0, .1f, 1);
      if (at(3, 5000)) ptzStop(++seq, 7, PTZ_LENS);                     // відпустили фокус
      if (ms > 4060 && ms < 5990 && !g_go[0]) bad += 100000;
      if (at(4, 6000)) ptzStop(++seq, 7);
      if (ms > 6060 && (g_go[0] || g_ring[0] || g_ring[1])) bad += 10000000;
      return ms < 7000; });
    check(err.empty() && !bad, "зум їде до свого «стоп» і до «Стоп» усьому (порушень %d%s)", bad, err.c_str());
    check(!foc && !g_quick, "фокус від руки не переривається (без руху %d мс), усі зупинки плавні (швидких %d)", foc, g_quick);
  });
  scene("17. Рука веде голову й фокус, кожен десятий пакет без відповіді: команди голові йдуть щільно (30.12.2026 — ривки)", [] {
    boot(); g_unit = true; g_loss = .1f; g_deafUs = 5000; uint32_t last = 0, seq = 0;
    play([&](uint32_t ms) {
      if (ms > 1200 && ms - last >= 40) { last = ms; ptzMove(.5f, .3f, 0, ++seq, 800, 7, .3f); }
      return ms < 21200; });
    const float rate = g_gaps / 20.0f, share = g_gaps ? 100.0f * g_long / g_gaps : 100;
    check(rate > 260, "%.0f пакетів голові за секунду", rate);
    check(share < 1.5f && g_gapMax < 12500, "пауз довших за 8 мс %.1f %%, найдовша %.1f мс", share, g_gapMax / 1000.0f);
  });
  printf("\n%d сценаріїв, із них із помилками: %d\n", g_all, g_failed);
  return g_failed ? 1 : 0;
}
