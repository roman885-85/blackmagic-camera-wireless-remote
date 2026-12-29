// Перевірка резидента (boot.S) на стенді: ./boot_test сценарій зерно [втрати %] [швидка таблиця тактів 1/0]
#include "bridge.hpp"
static const char* DIR = "build/";
static u8 mark() { return W->mcu.d[0x4A]; }
static bool flashIs(const std::vector<u8>& im) { return !memcmp(W->mcu.fl + 0x0C00, im.data(), im.size()); }
static bool waitMark(u8 m, double sec) { const u64 e = W->T + (u64)(sec * SEC); while (W->T < e) { bridge(5); if (W->mcu.on && W->mcu.d[0x54] == 0 && mark() == m && W->mcu.pc * 2 >= 0x0C00) return true; } return false; }
static int fails = 0;
static void ck(bool c, const char* w) { if (!c) { fails++; printf("  ПОМИЛКА: %s (T=%.3f с)\n", w, W->T / (double)SEC); } }
static void shot(const char* n) { std::string p = std::string(DIR) + "scr_" + n + ".png"; W->oled.png(p.c_str()); }
int main(int c, char** v) {
  if (c < 3) return 2;
  const std::string sc = v[1]; const u32 seed = (u32)atoi(v[2]); const double loss = c > 3 ? atof(v[3]) / 100 : 0; const bool fast = c > 4 ? atoi(v[4]) : true;
  g_log = c > 5; srand(seed + 1);
  World w; W = &w; w.mcu.lgt = fast; w.mcu.seed = seed * 77 + 5; w.air.seed = seed * 131 + 9; w.air.loss = loss; w.T = (u64)(seed % 97) * 12345;
  auto R = [&](double a, double b) { return a + (b - a) * (rand() / (double)RAND_MAX); };
  auto cfg = [&](u8 lang) { u8 b[64]; memset(b, 0, 64); b[0] = 0x1A; b[1] = 0xF2; b[2] = 1; b[38] = seed & 1 ? 10 : 82; b[39] = seed & 1 ? 2 : 0; b[40] = 3; b[41] = 7; const u8 a[5] = {0x42, 0x5A, 0x4F, 0x4F, 0x4D}; memcpy(b + 44, a, 5); b[60] = lang; u8 x = 0xFF; for (int i = 0; i < 63; i++) { x ^= b[i]; for (int k = 0; k < 8; k++) x = x & 0x80 ? (u8)(x << 1 ^ 0x31) : (u8)(x << 1); } b[63] = x; memcpy(w.mcu.fl + 0x7800, b, 64); };
  bridgeBoot();
  std::string info; char s[200];
  if (sc == "full") {                                         // чистий блок: резидент без програми, міст має образ — шле сам
    w.mcu.loadHex("build/boot.hex"); g_img = readFile("build/t_good.fz1"); w.on();
    if (!seed && !loss) { idle(400); shot("empty_uk"); }
    const u64 t0 = w.T; ck(waitMark(1, 60 + loss * 300), "програма не запустилась"); ck(flashIs(g_img), "флеш не такий"); ck(w.mcu.resets[2] == 0, "перезапуск від WDT");
    snprintf(s, sizeof s, "%.2f с, пакетів %llu, втрачено %llu", (w.T - t0) / (double)SEC, w.air.packets, w.air.lost); info = s;
  } else if (sc == "cut") {                                   // обриви живлення блока будь-коли
    w.mcu.loadHex("build/t_good.hex"); g_img = readFile("build/t_next.fz1"); cfg(seed & 1); w.on(); int cuts = 1 + rand() % 6, done = 0, again = 0;
    // програма t_good не має радіо — почати з «тримають НАЗАД»
    // «НАЗАД» тримаємо перші ¼ с після кожного ввімкнення: у пробної програми немає радіо, а справжню міст попросив би сам
    u64 onAt = 0; bool was = true; w.tick = [&] { if (w.mcu.on && !was) onAt = w.T; was = w.mcu.on; if (w.T - onAt < 250 * MS) w.btn &= (u8)~8; else w.btn |= 8; };
    w.off(); idle(50); w.on(); for (int i = 0; i < 1600 && !(fz::state().boot.on && fz::state().present); i++) bridge(5);
    ck(fz::state().boot.on && fz::state().boot.state == 2 && fz::state().boot.why == 2, "немає стану «НАЗАД»");
    ck(!*fz::updStart(), "оновлення не почалося");
    for (int i = 0; i < cuts; i++) { const double at = R(0, 5500); if (!(rand() % 3)) { w.mcu.powerCutAt = w.T + (u64)(at * MS); }
      bridge(at); if (mark() == 2 && w.mcu.on && w.mcu.pc * 2 >= 0xC00) break; w.off(); done++; bridge(R(1, 4000)); w.on(); }
    // якщо стара програма ще ціла, передачу після невдачі починає людина — кнопкою в програмі
    { const u64 e = w.T + 150ull * SEC; while (w.T < e && !(mark() == 2 && w.mcu.on && w.mcu.pc * 2 >= 0xC00)) { bridge(5); if (!fz::updating() && fz::state().boot.on && fz::state().boot.state == 2) { fz::updStart(); again++; } } }
    ck(mark() == 2 && w.mcu.pc * 2 >= 0xC00, "програма не запустилась після обривів"); info = ""; ck(flashIs(g_img), "флеш не такий"); snprintf(s, sizeof s, "обривів %d, починали знову %d", done, again); info = s;
  } else if (sc == "bcut") {                                  // перезапуски моста посеред передачі
    w.mcu.loadHex("build/boot.hex"); g_img = readFile("build/t_good.fz1"); w.on(); int n = 1 + rand() % 5;
    for (int i = 0; i < n; i++) { bridge(R(0, 5000)); if (mark() == 1 && w.mcu.pc * 2 >= 0xC00) break; idle(R(10, 6000)); bridgeBoot(); }
    ck(waitMark(1, 90), "програма не запустилась"); ck(flashIs(g_img), "флеш не такий");
  } else if (sc == "hang") {                                  // програма зависає: 4 перезапуски — і режим оновлення
    w.mcu.loadHex("build/t_hang.hex"); cfg(1); w.on(); const u64 t0 = w.T; while (w.T - t0 < 20 * SEC && !(fz::state().boot.on && fz::state().boot.why == 3)) bridge(5);
    ck(fz::state().boot.on && fz::state().boot.why == 3 && fz::state().boot.state == 2, "не перейшов у режим оновлення"); ck(w.mcu.resets[2] == 4 || w.mcu.resets[2] == 3, "кількість перезапусків");
    snprintf(s, sizeof s, "режим оновлення через %.1f с, перезапусків %d", (w.T - t0) / (double)SEC, w.mcu.resets[2]); info = s;
    g_img = readFile("build/t_good.fz1"); ck(!*fz::updStart(), "оновлення не почалося"); ck(waitMark(1, 60), "справна не запустилась"); ck(flashIs(g_img), "флеш не такий");
    idle(11000); w.off(); idle(100); w.on(); idle(2000); ck(mark() == 1 && w.mcu.pc * 2 >= 0xC00, "після вимкнення не працює");
  } else if (sc == "scr") {                                   // той самий екран «чекаю міст» англійською — для документів
    w.mcu.loadHex("build/t_ask.hex"); cfg(1); w.on(); idle(1500); shot("wait_en");
  } else if (sc == "ask") {                                   // програма просить оновлення; міст мовчить — за 33 с знову програма
    w.mcu.loadHex("build/t_ask.hex"); cfg(0); w.on(); idle(1500); ck(w.mcu.pc * 2 < 0xC00, "не в завантажувачі"); if (!seed) shot("wait_uk");
    const u64 t0 = w.T; while (w.T - t0 < 60 * SEC && w.mcu.pc * 2 < 0xC00) idle(1); const double t = (w.T - t0) / (double)SEC; ck(t > 25 && t < 40, "не повернувся до програми"); snprintf(s, sizeof s, "повернувся за %.1f с", t); info = s;
    idle(1100); g_img = readFile("build/t_next.fz1"); bridge(1500); ck(fz::state().boot.on && fz::state().boot.why == 1, "причина не «міст»"); ck(!*fz::updStart(), "не почалося"); if (!seed) { bridge(2500); shot("recv_uk"); } ck(waitMark(2, 60), "нова не запустилась");
  } else if (sc == "bad") {                                   // зіпсований біт програми
    w.mcu.loadHex("build/t_small.hex"); const int n = w.mcu.fl[0xC06] | w.mcu.fl[0xC07] << 8; const int at = 6 + rand() % (n - 6); w.mcu.fl[0x0C00 + at] ^= (u8)(1 << (rand() & 7)); w.on(); bridge(900);
    ck(w.mcu.pc * 2 < 0xC00 && fz::state().boot.on && fz::state().boot.why == 0 && fz::state().boot.state == 0, "зіпсовану програму запущено");
  } else if (sc == "hw") {                                    // чужий образ: програма лишається
    w.mcu.loadHex("build/t_good.hex"); w.btn &= (u8)~8; w.on(); bridge(900); w.btn |= 8; g_img = readFile("build/t_next.fz1"); g_img[9] = 7; { u16 k = fz::crc16(0xFFFF, g_img.data() + 6, (int)g_img.size() - 6); g_img[4] = (u8)k; g_img[5] = (u8)(k >> 8); }
    ck(!*fz::updStart(), "не почалося"); bridge(1000); ck(fz::updPhase() == fz::U_FAIL && !strcmp(fz::updErr(), "hw"), "немає помилки «hw»"); idle(36000); ck(mark() == 1 && w.mcu.pc * 2 >= 0xC00, "програму зіпсовано");
  } else if (sc == "noradio") {                               // модуля радіо немає; під’єднали — підхопив
    w.mcu.loadHex("build/boot.hex"); w.fz.present = false; cfg(seed & 1); w.on(); idle(600); if (seed < 2) shot(seed ? "noradio_en" : "noradio_uk"); w.fz.por(); w.fz.present = true; g_img = readFile("build/t_small.fz1"); ck(waitMark(5, 20), "не оновився");
  } else if (sc == "nooled") {
    w.mcu.loadHex("build/boot.hex"); w.oled.present = false; w.on(); g_img = readFile("build/t_small.fz1"); ck(waitMark(5, 20), "не оновився");
  } else if (sc == "shots") {
    w.mcu.loadHex("build/boot.hex"); cfg((u8)seed); w.on(); idle(500); shot(seed ? "empty_en" : "empty_uk"); g_img = readFile("build/t_next.fz1"); while (fz::updPct() < 43) bridge(5); shot(seed ? "recv_en" : "recv_uk"); while (fz::updPhase() != fz::U_START) bridge(1); idle(20); shot(seed ? "done_en" : "done_uk");
  } else return 2;
  // FLUSH_TX, що потрапив на підтвердження, модель псує (так само міг би модуль): передача має це витримати — рахуємо, не забороняємо
  if (w.fz.flushInAck) info += " (зіпсованих підтверджень " + std::to_string(w.fz.flushInAck) + ")";
  ck(w.fz.minHi >= 2 && w.fz.minLo >= 2, "SPI зашвидкий"); if (w.oled.present) ck(w.oled.minHi >= 20 && w.oled.minLo >= 42, "I2C зашвидкий");
  printf("%s %-7s зерно %-4u втрати %2.0f%% %s %s\n", fails ? "✗" : "✓", sc.c_str(), seed, loss * 100, fast ? "швидка" : "повільна", info.c_str());
  return fails ? 1 : 0;
}
