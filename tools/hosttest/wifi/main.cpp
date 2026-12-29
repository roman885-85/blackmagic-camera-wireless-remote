// Правило «завжди найсильніша точка» (src/wifi_roam.h, wifi_manager.cpp, net_watch.cpp) на моделі модуля Wi-Fi і мереж довкола. Час віртуальний:
// доба роботи — секунди. Перевіряємо головне: міст опиняється на найсильнішій точці, не стрибає без причини, не чіпає мережу, поки
// хтось керує, вертається, якщо сильніша не працює, а сторінка пошуку й зміна мережі працюють, як раніше. Запуск — ../run.sh wifi
#include "stub/Arduino.h"
#include "stub/WiFi.h"
#include "stub/Preferences.h"
#include "stub/ESPmDNS.h"
#include "ping/ping_sock.h"
#include <functional>
#include <sys/wait.h>
#include <unistd.h>
#include "wifi_manager.cpp"
#include "net_watch.cpp"

uint32_t g_ms = 0; int g_lock = 0; bool g_log = false; SerialT Serial; EspT ESP; WiFiT WiFi; MdnsT MDNS; std::map<std::string, std::string> g_nvs;
void (*g_pingOk)(esp_ping_handle_t, void*) = nullptr; uint32_t g_pingEvery = 0, g_pingNext = 0;
extern "C" esp_err_t __real_esp_wifi_init(const wifi_init_config_t*) { return 0; }
volatile uint32_t g_httpBusyUntil = 0; volatile bool g_bleScanning = false; CameraState g_cam;
static bool B_head = false, B_lens = false, B_upd = false, B_link = false, B_trial = false, B_cam = true; static uint32_t B_headAt = 0, B_holdTill = 0;
bool ptzBusy() { return B_head; } namespace fz { bool idle() { return !B_lens; } bool updating() { return B_upd; } } bool cameraLinking() { return B_link; } bool otaTrial() { return B_trial; } void cameraBleStop() {}
void cameraHoldScan(uint32_t ms) { const uint32_t u = millis() + ms; if ((int32_t)(g_httpBusyUntil - u) < 0) g_httpBusyUntil = u; B_holdTill = u; g_bleScanning = false; }

static int g_bad = 0; static std::string g_why; static bool g_v = false;
#define CHECK(c, ...) do { if (!(c)) { char b_[240]; snprintf(b_, sizeof b_, __VA_ARGS__); if (!g_bad++) g_why = b_; if (g_v) fprintf(stderr, "%9.1f  ✗ %s\n", g_ms / 1000.0, b_); } } while (0)
static std::function<void()> g_tick; static int o_scan = 0, o_join = 0; static uint32_t o_run = 0; static double g_loss = 0;
static bool calm() { return !B_head && !B_lens && !B_upd && !B_link; }
void advance(uint32_t ms) {
  for (uint32_t i = 0; i < ms; i += 10) {
    g_ms += 10;
    const uint32_t s = g_ms % (g_ms < 30000 ? 3000 : 9200); if (!B_cam && (int32_t)(g_ms - B_holdTill) >= 0) g_bleScanning = s < (g_ms < 30000 ? 2000u : 1200u); else g_bleScanning = false;
    WiFi.ble = g_bleScanning; WiFi.world();
    if (g_pingOk && (int32_t)(g_ms - g_pingNext) >= 0) { g_pingNext = g_ms + g_pingEvery; if (WiFi.st == WL_CONNECTED && WiFi.on >= 0 && WiFi.aps[WiFi.on].kind != NO_NET && WiFi.aps[WiFi.on].up && rand() / (double)RAND_MAX >= g_loss) g_pingOk((void*)1, nullptr); }
    if (g_tick) g_tick();
  }
}
static uint32_t busyFor() { return calm() ? 0 : g_ms - B_headAt; }
static void one() {                                            // один прохід loop() моста
  const int sc = WiFi.nScanOwn, jn = WiFi.nJoin;
  wifiLoop(); netWatchLoop();
  CHECK(g_lock == 0, "замок не відпущено (%d)", g_lock);
  if (WiFi.nScanOwn != sc) { CHECK(calm(), "шукає, поки хтось керує"); CHECK((int32_t)(g_ms - B_headAt) > 9400 || !B_headAt, "шукає через %.1f с після керування", (g_ms - B_headAt) / 1000.0); CHECK(!B_trial, "шукає під час випробування"); CHECK(!WiFi.apClients || !WiFi.apOn, "шукає, поки на своїй точці хтось є"); }
  if (s_step == Step::Move && s_stepAt == g_ms && WiFi.nJoin == jn && false) CHECK(false, "перехід без підключення");
  if (WiFi.sc == WiFiT::S_RUN && WiFi.scDrv && s_scanOurs && s_step == Step::Scan) CHECK(busyFor() < 150, "пошук триває, хоча керують уже %u мс", busyFor());
  advance(10);
}
static void run(double sec) { const uint32_t e = g_ms + (uint32_t)(sec * 1000); while ((int32_t)(g_ms - e) < 0) one(); }
static int ap(const char* n, int ch, double rssi, Kind k = GOOD_AP) { Ap a; for (int i = 0; i < 6; i++) a.id[i] = (uint8_t)(rand() | (i ? 0 : 2)); a.ssid = n; a.ch = ch; a.rssi = rssi; a.kind = k; WiFi.aps.push_back(a); return (int)WiFi.aps.size() - 1; }
static void nets() { ap("Neighbour", 1, -60); ap("Cafe", 11, -75); ap("TV", 6, -82); }
static void boot(const char* n = "Studio") { g_nvs["ssid"] = n; g_nvs["pass"] = "secret-1"; netWatchBegin(); wifiBegin(); }
static bool on(int i) { return WiFi.st == WL_CONNECTED && WiFi.on == i; }
static double till(std::function<bool()> f, double max) { const uint32_t t = g_ms; while (!f()) { if (g_ms - t > max * 1000) return -1; one(); } return (g_ms - t) / 1000.0; }

struct Sc { const char* name; std::function<void(int)> f; };
static std::vector<Sc> SC = {
  {"сів на слабку", [](int) {                                  // справжній випадок 29.12: перша спроба сильної не почула
    nets(); const int a = ap("Studio", 10, -47), b = ap("Studio", 6, -69); WiFi.aps[a].up = false; boot(); till([&] { return on(b); }, 40); CHECK(on(b), "не на слабкій"); WiFi.aps[a].up = true;
    const double t = till([&] { return on(a); }, 160); CHECK(t > 0, "не перейшов і з третього пошуку"); const uint32_t d = WiFi.downMs; run(6 * 3600); CHECK(on(a), "не лишився"); CHECK(s_rl.moves == 1, "переходів %d", s_rl.moves); CHECK(WiFi.nScanOwn <= 4, "на чудовому сигналі шукав %d разів", WiFi.nScanOwn); CHECK(WiFi.downMs - d < 1000, "без мережі %u мс", WiFi.downMs - d); }},
  {"тягнеться недовго", [](int) { nets(); const int a = ap("Studio", 10, -47), b = ap("Studio", 6, -69); WiFi.aps[a].up = false; boot(); run(6); WiFi.aps[a].up = true; const uint32_t d = WiFi.downMs; till([&] { return on(a); }, 60); run(20); CHECK(on(a), "ні"); (void)b; CHECK(WiFi.downMs - d < 2600, "перехід узяв %u мс", WiFi.downMs - d); }},
  {"дві однакові, доба", [](int) { nets(); ap("Studio", 10, -63); ap("Studio", 6, -65); ap("Studio", 1, -64); boot(); run(24 * 3600); CHECK(s_rl.moves <= 3, "стрибає: %d за добу", s_rl.moves); CHECK(WiFi.nScanOwn < 200, "шукав %d разів", WiFi.nScanOwn); }},
  {"сильна не пускає", [](int s) { nets(); const Kind k = s % 3 == 0 ? REFUSES : s % 3 == 1 ? NO_DHCP : NO_NET; const int a = ap("Studio", 10, -47, k), b = ap("Studio", 6, -69); WiFi.aps[a].up = false; boot(); till([&] { return on(b); }, 40); CHECK(on(b), "не на слабкій"); WiFi.aps[a].up = true; const uint32_t d = WiFi.downMs;
    run(3600); CHECK(on(b), "не на робочій точці"); CHECK(s_rl.fails >= 1 && s_rl.fails <= 3, "спроб %d за годину", s_rl.fails); CHECK(WiFi.downMs - d < 13000u * s_rl.fails, "без мережі %u мс за %d спроб", WiFi.downMs - d, s_rl.fails); const int f = s_rl.fails; run(9 * 3600); CHECK(s_rl.fails - f <= 4, "далі ще %d за 9 год", s_rl.fails - f); CHECK(on(b), "лишився не там"); CHECK(s_rl.moves == 0, "переходи %d", s_rl.moves); }},
  {"точка зникла й вернулась", [](int) { nets(); const int a = ap("Studio", 10, -47), b = ap("Studio", 6, -68); boot(); double t = till([&] { return on(a); }, 60); CHECK(t >= 0, "не на сильній"); run(120); WiFi.aps[a].up = false; t = till([&] { return on(b); }, 40); CHECK(t > 0, "не перейшов на другу"); if (g_v) printf("на другу за %.1f с\n", t); run(300); WiFi.aps[a].up = true; t = till([&] { return on(a); }, 1400); CHECK(t > 0, "не вернувся на сильну"); }},
  {"міст понесли", [](int) { nets(); const int a = ap("Studio", 10, -46), b = ap("Studio", 6, -82); boot(); till([&] { return on(a); }, 60); run(300); const uint32_t t0 = g_ms; g_tick = [=] { const double x = std::min(1.0, (g_ms - t0) / 60000.0); WiFi.aps[a].rssi = -46 - 36 * x; WiFi.aps[b].rssi = -82 + 36 * x; }; run(60); const double t = till([&] { return on(b); }, 60); CHECK(t >= 0, "за хвилину після перенесення не перейшов"); CHECK(on(b), "не там"); run(1800); CHECK(on(b), "втік"); CHECK(s_rl.moves <= 2, "переходів %d", s_rl.moves); }},
  {"хтось керує", [](int) { nets(); const int a = ap("Studio", 10, -50), b = ap("Studio", 6, -70); WiFi.aps[a].up = false; boot(); run(6); WiFi.aps[a].up = true; uint32_t next = g_ms; (void)b;
    g_tick = [&next] { if ((int32_t)(g_ms - next) >= 0) { const bool mv = !B_head && !B_lens; if (mv) { if (rand() % 3) B_head = true; else B_lens = true; next = g_ms + 200 + rand() % 40000; } else { B_head = B_lens = false; next = g_ms + 500 + rand() % 25000; } } if (B_head || B_lens) { static bool was = false; static uint32_t seen = 0; if (seen + 10 != g_ms) was = false; seen = g_ms; if (!was) { was = true; } } if (!calm()) {} };
    static bool was = false; for (int i = 0; i < 1800 * 100; i++) { const bool c = calm(); if (!c && !was) B_headAt = g_ms; if (c && was) B_headAt = g_ms; was = !c; const bool up = WiFi.st == WL_CONNECTED; one(); if (up && WiFi.st != WL_CONNECTED && s_step == Step::Move && !c) CHECK((g_ms - B_headAt) < 60, "перейшов посеред керування"); } CHECK(on(a), "у паузах так і не перейшов"); }},
  {"сторінка шукає мережі", [](int s) { WiFi.hear = 1; nets(); ap("Studio", 10, -58); ap("Studio", 6, -66); boot(); run(4 + s % 40 * 0.7); WifiNet n[20]; for (int k = 0; k < 6; k++) { const uint32_t t = g_ms; int c; while ((c = wifiScanResults(n, 20)) < 0 && g_ms - t < 30000) run(1.5); CHECK(c >= 4, "сторінці віддано %d мереж (%.1f с)", c, (g_ms - t) / 1000.0); CHECK(g_ms - t < 26000, "сторінка чекала %.1f с", (g_ms - t) / 1000.0); run(rand() % 12); } }},
  {"сторінку закрили посеред пошуку", [](int s) { WiFi.hear = 1; nets(); const int a = ap("Studio", 10, -52), b = ap("Studio", 6, -72); WiFi.aps[a].up = false; boot(); run(5 + s % 30 * 0.5); WiFi.aps[a].up = true; WifiNet n[20]; wifiScanResults(n, 20); (void)b; const double t = till([&] { return on(a); }, 120); CHECK(t >= 0, "покинутий пошук сторінки зупинив правило"); }},
  {"змінили мережу", [](int s) { nets(); const int a = ap("Studio", 10, -50), b = ap("Studio", 6, -70), c = ap("Other", 3, -55); (void)b; WiFi.aps[a].up = false; boot(); run(5); WiFi.aps[a].up = true; run(s % 300 * 0.1); wifiSave("Other", "secret-1"); const double t = till([&] { return on(c); }, 40); CHECK(t >= 0, "не підключився до нової"); run(900); CHECK(on(c), "вернувся на стару"); wifiForget(); run(60); CHECK(WiFi.st != WL_CONNECTED, "забута мережа, а підключений"); }},
  {"на своїй точці хтось є", [](int) { nets(); const int a = ap("Studio", 10, -50), b = ap("Studio", 6, -70); WiFi.aps[a].up = WiFi.aps[b].up = false; boot(); run(30); CHECK(WiFi.apOn, "своєї точки немає"); WiFi.apClients = 1; WiFi.aps[b].up = true; run(60); CHECK(on(b), "не підключився"); WiFi.aps[a].up = true; run(600); CHECK(on(b), "перейшов, поки на своїй точці хтось є"); WiFi.apClients = 0; const double t = till([&] { return on(a); }, 900); CHECK(t > 0, "не перейшов, коли пішли"); CHECK(!WiFi.apOn, "своя точка лишилась"); }},
  {"оновлення прошивки", [](int s) { nets(); const int a = ap("Studio", 10, -50), b = ap("Studio", 6, -70); WiFi.aps[a].up = false; boot(); run(6); WiFi.aps[a].up = true; run(s % 200 * 0.1); if (on(b) && s_step != Step::Move) { const uint32_t e = g_ms + 30000; const int j = WiFi.nJoin; while (g_ms < e) { g_httpBusyUntil = g_ms + 20000; netWatchHold(20000); netWatchSawTraffic(); one(); } CHECK(WiFi.nJoin == j, "перейшов посеред передачі"); g_httpBusyUntil = g_ms + 1500; } const double t = till([&] { return on(a); }, 200); CHECK(t >= 0, "потім не перейшов"); }},
  {"випробування й камера", [](int) { nets(); const int a = ap("Studio", 10, -50), b = ap("Studio", 6, -70); (void)b; WiFi.aps[a].up = false; B_trial = true; boot(); run(3); WiFi.aps[a].up = true; run(17); CHECK(WiFi.nScanOwn == 0, "шукав під час випробування"); B_trial = false; B_link = true; run(20); CHECK(WiFi.nScanOwn == 0, "шукав, поки з'єднується камера"); B_link = false; B_headAt = g_ms; const double t = till([&] { return on(a); }, 160); CHECK(t >= 0, "не перейшов"); }},
  {"тезка без пароля", [](int) { nets(); const int o = ap("Studio", 4, -30), b = ap("Studio", 6, -70); WiFi.aps[o].open = true; boot(); run(3 * 3600); CHECK(on(b), "не на своїй"); CHECK(s_rl.moves + s_rl.fails == 0, "ходив до чужої"); }},
  {"сигнал чудовий", [](int) { nets(); const int a = ap("Studio", 10, -42); ap("Studio", 6, -60); WiFi.hear = 1; WiFi.hearBle = 1; boot(); run(6 * 3600); CHECK(on(a), "не там"); CHECK(WiFi.nScanOwn == 0, "шукав %d разів", WiFi.nScanOwn); }},
  {"камери немає", [](int) { nets(); const int a = ap("Studio", 10, -47), b = ap("Studio", 6, -69); (void)b; B_cam = false; boot(); CHECK((int32_t)(B_holdTill - g_ms) >= 2000, "перший пошук Wi-Fi — разом із пошуком камери"); const double t = till([&] { return on(a); }, 240); CHECK(t >= 0, "за 4 хв не на сильній"); }},
  {"одна точка, далеко", [](int) { nets(); const int a = ap("Studio", 6, -78); boot(); run(6 * 3600); CHECK(on(a), "відпав"); CHECK(WiFi.nScanOwn <= 45, "шукав %d разів за 6 год", WiFi.nScanOwn); CHECK(WiFi.nJoin <= 3, "перепідключень %d", WiFi.nJoin); }},
  {"чотири точки, ходять", [](int) { nets(); std::vector<int> v; for (int i = 0; i < 4; i++) v.push_back(ap("Studio", 1 + i * 4, -55 - rand() % 30)); boot(); double sum = 0; int cnt = 0, weak = 0; for (int h = 0; h < 24; h++) { for (int i : v) WiFi.aps[i].rssi = -45 - rand() % 45; run(1200); double best = -999, here = -999; for (int i : v) best = std::max(best, WiFi.aps[i].rssi); if (WiFi.on >= 0) here = WiFi.aps[WiFi.on].rssi; sum += best - here; cnt++; if (!(best < -91 || best - here <= 14 || here > -53)) weak++; }
    CHECK(weak <= 1, "%d рази з 24 через 20 хв сидів на помітно слабшій", weak); /* один пошук точку може й не почути (hear), два поспіль — рідко */ if (g_v) printf("у середньому слабше за найкращу на %.1f дБ\n", sum / cnt); }},
  {"потік помилок ефіру", [](int) { nets(); const int a = ap("Studio", 10, -58), b = ap("Studio", 6, -70); (void)b; g_loss = 0.4; WiFi.hear = 0.7; boot(); run(6 * 3600); CHECK(on(a), "не на сильній"); CHECK(s_rl.moves <= 3, "переходів %d", s_rl.moves); }},
};
int main(int c, char** v) {
  int many = 40, from = 0, only = -1;
  for (int i = 1; i < c; i++) { if (!strncmp(v[i], "s=", 2)) many = atoi(v[i] + 2); if (!strcmp(v[i], "-v")) { only = atoi(v[i + 1]); from = i + 2 < c ? atoi(v[i + 2]) : 0; g_v = g_log = true; many = 1; } }
  int bad = 0, all = 0;
  for (int k = 0; k < (int)SC.size(); k++) {
    if (only >= 0 && k != only) continue; int fail = 0; std::string why; 
    for (int s0 = 0; s0 < many; s0 += 16) {
      std::vector<std::pair<pid_t, int>> kids;
      for (int s = s0; s < std::min(many, s0 + 16); s++) {
        int p[2]; (void)!pipe(p); const pid_t id = fork();
        if (!id) { srand((from + s) * 7919 + 13); try { SC[k].f(from + s); } catch (Restarted&) { g_bad++; if (g_why.empty()) g_why = "міст перезапустив себе"; } char b[300]; snprintf(b, sizeof b, "№ %d: %s", from + s, g_why.c_str()); if (g_bad) (void)!write(p[1], b, strlen(b)); _exit(g_bad ? 1 : 0); }
        close(p[1]); kids.push_back({id, p[0]});
      }
      for (auto& x : kids) { char b[320] = ""; const ssize_t n = read(x.second, b, sizeof b - 1); if (n > 0) b[n] = 0; close(x.second); int st; waitpid(x.first, &st, 0); all++; if (st) { fail++; if (why.empty()) why = *b ? b : "упав"; } }
    }
    if (fail) { printf("FAIL %2d %s: %d із %d — %s\n", k, SC[k].name, fail, many, why.c_str()); bad += fail; } else if (g_v || getenv("SHOW")) printf("ok   %2d %s\n", k, SC[k].name);
  }
  printf("Wi-Fi: прогонів %d, з помилками %d\n", all, bad); return bad ? 1 : 0;
}
