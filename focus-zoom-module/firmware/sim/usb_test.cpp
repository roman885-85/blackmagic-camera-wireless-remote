// Резидент разом зі справжнім послідовним завантажувачем плати (optiboot для LGT8F328P): запис об’єднаного hex через USB так, як
// це робить avrdude, старт програми, зависання, оновлення по радіо поверх. ./usb_test сценарій зерно [втрати %] [швидкість порту]
#include "bridge.hpp"
static const char* OPTI = getenv("FZ_OPTI") ? getenv("FZ_OPTI") : "build/optiboot_lgt8f328p.hex";   // інший завантажувач — FZ_OPTI=файл.hex
static int fails = 0;
static void ck(bool c, const char* w) { if (!c) { fails++; printf("  ПОМИЛКА: %s (T=%.3f с, pc=%04x)\n", w, W->T / (double)SEC, W->mcu.pc * 2); } }
static void ck(bool c, const std::string& w) { ck(c, w.c_str()); }
static u8 mark() { return W->mcu.on && W->mcu.pc * 2 >= 0xC00 && W->mcu.pc * 2 < 0x7400 ? W->mcu.d[0x4A] : 0; }
static bool take(size_t n, std::string* out = nullptr, double ms = 1000) { const u64 e = W->T + (u64)(ms * MS); while (W->con.size() < n && W->T < e) W->go(50 * US); if (W->con.size() < n) return false; if (out) *out = W->con.substr(0, n); W->con.erase(0, n); return true; }
static bool cmd(const std::string& s, size_t data = 0, std::string* out = nullptr) { W->mcu.uartSend(s); std::string r; if (!take(data + 2, &r)) return false; if (out) *out = r.substr(1, data); return r[0] == 0x14 && r[data + 1] == 0x10; }
static void dtr() { W->mcu.t = W->T; W->mcu.reset(1); W->mcu.pollAt = W->air.next(); W->con.clear(); }
static bool sync(int tries = 10) { for (int i = 0; i < tries; i++) { W->con.clear(); if (cmd("0 ")) { return true; } idle(50); } return false; }
struct Hex { std::vector<u8> d = std::vector<u8>(0x8000, 0xFF); std::vector<bool> u = std::vector<bool>(0x8000); };
static Hex hex(const char* p) { Hex h; FILE* f = fopen(p, "r"); if (!f) { perror(p); exit(2); } char s[600]; while (fgets(s, sizeof s, f)) { auto x = [&](int i) { return (int)strtol(std::string(s + i, 2).c_str(), nullptr, 16); }; if (s[0] == ':' && x(7) == 0) for (int i = 0; i < x(1); i++) { const int a = (x(3) << 8 | x(5)) + i; h.d[a] = (u8)x(9 + 2 * i); h.u[a] = true; } } fclose(f); return h; }
static bool upload(const char* path) {                                // avrdude -c arduino: скидання, синхронізація, сторінки по 128, звірка
  const Hex h = hex(path); dtr(); idle(250); if (!sync()) { puts("  немає синхронізації"); return false; }
  std::string r; if (!cmd(std::string("A\x81 ", 3), 1, &r) || !cmd(std::string("A\x82 ", 3), 1, &r)) return false;
  if (!cmd("B" + std::string(20, '\x01') + " ") || !cmd("E" + std::string(5, '\x02') + " ") || !cmd("P ") || !cmd("u ", 3, &r)) { puts("  параметри"); return false; }
  if (r != "\x1e\x95\x0f") { puts("  сигнатура"); return false; }
  auto adr = [&](int a) { return cmd(std::string("U") + (char)(a / 2) + (char)(a / 2 >> 8) + " "); };
  auto used = [&](int a) { for (int i = 0; i < 128; i++) if (h.u[a + i]) return true; return false; };
  for (int a = 0; a < 0x8000; a += 128) if (used(a)) { if (!adr(a) || !cmd(std::string("d\0\x80" "F", 4) + std::string((const char*)&h.d[a], 128) + " ")) { printf("  запис %04x\n", a); return false; } }
  for (int a = 0; a < 0x8000; a += 128) if (used(a)) { if (!adr(a) || !cmd(std::string("t\0\x80" "F ", 5), 128, &r)) { printf("  читання %04x\n", a); return false; } if (memcmp(r.data(), &h.d[a], 128)) { printf("  звірка: сторінка %04x не така\n", a); return false; } }
  return cmd("Q ");
}
static bool same(const char* path) { const Hex h = hex(path); for (int a = 0; a < 0x7400; a++) { if (!h.u[a] || a < 4 || (a >= 0x18 && a < 0x1C) || (a >= 0x68 && a < 0x6C)) continue; if (W->mcu.fl[a] != h.d[a]) { printf("  %04x: %02x замість %02x\n", a, W->mcu.fl[a], h.d[a]); return false; } } return true; }
static bool until(double sec, const std::function<bool()>& f) { const u64 e = W->T + (u64)(sec * SEC); while (W->T < e) { bridge(5); if (f()) return true; } return false; }
int main(int c, char** v) {
  if (c < 3) return 2;
  const std::string sc = v[1]; const u32 seed = (u32)atoi(v[2]); const double loss = c > 3 ? atof(v[3]) / 100 : 0; const int baud = c > 4 ? atoi(v[4]) : 57600; g_log = c > 5; srand(seed + 1);
  World w; W = &w; w.mcu.lgt = seed & 1; w.mcu.seed = seed * 77 + 5; w.air.seed = seed * 131 + 9; w.air.loss = loss; w.T = (u64)(seed % 97) * 12345; w.mcu.rxBit = (u64)(32e6 / baud + 0.5);
  bridgeBoot(); w.mcu.loadHex(OPTI); std::string info; char s[200];
  if (sc == "up") {                                           // стара прошивка → нова → знов стара → нова; кожна стартує
    w.on(); idle(300);
    ck(upload("release/FZ1-fw2-2026-12-25.hex") || upload("build/t_small.hex"), "попередня прошивка не записалась"); idle(400);
    const u64 t0 = w.T; ck(upload("build/t_good.hex"), "запис"); snprintf(s, sizeof s, "запис і звірка %.1f с на %d", (w.T - t0) / (double)SEC, baud); info = s;
    ck(same("build/t_good.hex"), "флеш не такий"); ck(until(2, [] { return mark() == 1; }), "програма не запустилась"); ck(!w.mcu.rxBadBaud, "швидкість порту");
    w.off(); idle(20); w.on(); ck(until(1, [] { return mark() == 1; }), "після вимкнення не запустилась");
    dtr(); ck(until(3, [] { return mark() == 1; }), "після скидання не запустилась");
    ck(upload("build/t_next.hex"), "повторний запис"); ck(until(2, [] { return mark() == 2; }), "друга не запустилась"); ck(same("build/t_next.hex"), "флеш не такий");
  } else if (sc == "real") {                                  // справжні файли: поверх прошивки 1 чи 2 по USB — нова; запускається, міст її бачить
    const char* was = seed & 2 ? "release/FZ1-fw1-2026-12-08.hex" : "release/FZ1-fw2-2026-12-25.hex";
    w.on(); idle(300); ck(upload(was), "попередня прошивка не записалась"); idle(2500);
    const u64 t0 = w.T; ck(upload("build/FZ1.hex"), "запис нової"); snprintf(s, sizeof s, "записана й звірена за %.1f с на %d", (w.T - t0) / (double)SEC, baud); info = s; ck(same("build/FZ1.hex"), "флеш не такий");
    w.con.clear(); w.mcu.rxBit = (u64)(32e6 / 115200 + 0.5); idle(3500); ck(w.con.find("FZ-1 fw3 cfg defaults nrf=1 oled=1 ver=3") != std::string::npos, "нова не озвалася: " + w.con);
    bridge(4000); ck(fz::usable() && fz::state().info.got, "міст не бачить нову"); char j[1200]; fz::json(j, sizeof j); ck(strstr(j, "\"ch\":82,\"rate\":\"1M\"") != nullptr, j);
    w.off(); idle(300); w.con.clear(); w.on(); idle(3500); ck(w.con.find("FZ-1 fw3 cfg") != std::string::npos, "після вимкнення не запустилася: " + w.con);
  } else if (sc == "hang") {                                  // програма зависає: лічильник має пережити завантажувач плати
    w.on(); idle(300); ck(upload("build/t_hang.hex"), "запис"); const u64 t0 = w.T;
    ck(until(25, [] { return fz::state().boot.on && fz::state().boot.why == 3; }), "не перейшов у режим оновлення"); snprintf(s, sizeof s, "режим оновлення через %.1f с, перезапусків %d", (w.T - t0) / (double)SEC, w.mcu.resets[2]); info = s;
    g_img = readFile("build/t_good.fz1"); ck(!*fz::updStart(), "оновлення не почалося"); ck(until(60, [] { return mark() == 1; }), "справна не запустилась");
  } else if (sc == "port") {                                  // порт відкривають раз у раз (кожне відкриття — скидання): це не «зависання»
    w.on(); idle(300); ck(upload("build/t_good.hex"), "запис"); for (int i = 0; i < 7; i++) { ck(until(3, [] { return mark() == 1; }), "програма не запустилась"); idle(5100 + rand() % 900); dtr(); } ck(until(3, [] { return mark() == 1; }), "програма не запустилась");
  } else if (sc == "rapid") {                                 // відкривали поспіль, не даючи прожити 5 с: найгірше — 33 с на екрані оновлення, далі програма сама
    w.on(); idle(300); ck(upload("build/t_good.hex"), "запис"); for (int i = 0; i < 9; i++) { idle(1100 + rand() % 900); dtr(); } ck(until(45, [] { return mark() == 1; }), "програма не запустилась"); idle(6000); w.off(); idle(20); w.on(); ck(until(1, [] { return mark() == 1; }), "після вимкнення не запустилась");
  } else if (sc == "radio") {                                 // запис через USB, далі оновлення по радіо; посеред нього — знову USB
    w.on(); idle(300); ck(upload("build/t_ask.hex"), "запис"); g_img = readFile("build/t_next.fz1");
    ck(until(10, [] { return fz::state().boot.on && fz::state().boot.why == 1; }), "не в режимі оновлення"); ck(!*fz::updStart(), "не почалося"); bridge(rand() % 4000);
    if (seed & 2) { ck(upload("build/t_good.hex"), "USB посеред радіо"); ck(until(4, [] { return mark() == 1; }), "не запустилась"); }
    else { ck(until(60, [] { return mark() == 2; }), "по радіо не оновився"); ck(!memcmp(w.mcu.fl + 0xC00, g_img.data(), g_img.size()), "флеш не такий"); w.off(); idle(30); w.on(); ck(until(2, [] { return mark() == 2; }), "після вимкнення не запустилась"); dtr(); ck(until(3, [] { return mark() == 2; }), "після скидання не запустилась"); }
  } else if (sc == "old") {                                   // старі завантажувачі: старт програми — завжди з вектора 6
    w.mcu.loadHex("build/t_good.hex"); u8* f = w.mcu.fl; memcpy(f + 0x18, f, 4); const u8 j[4] = {0x0C, 0x94, 0x00, 0x3A}; memcpy(f, j, 4); const u8 b[4] = {0x0C, 0x94, 0x0C, 0x00}; memcpy(f + 0x7400, b, 4); f[0x68] = f[0x69] = 0xFF;
    w.on(); ck(until(1, [] { return mark() == 1; }), "не запустилась з вектора 6");
  } else return 2;
  printf("%s %-6s зерно %-3u втрати %2.0f%% %s %s\n", fails ? "✗" : "✓", sc.c_str(), seed, loss * 100, w.mcu.lgt ? "швидка" : "повільна", info.c_str());
  return fails ? 1 : 0;
}
