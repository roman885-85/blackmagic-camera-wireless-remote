// Імітатор LGT8F328P для перевірки справжнього двійкового файла прошивки: ядро AVR + ті вузли, якими користується FZ-1.
// Час — у тактах 32 МГц. Кроки за двома таблицями: швидкою (LGT8XM) і повільною (класичний AVR) — код має жити в обох.
#pragma once
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <string>
#include <vector>

typedef uint8_t u8; typedef int8_t i8; typedef uint16_t u16; typedef uint32_t u32; typedef uint64_t u64; typedef int64_t i64;
static const u64 US = 32, MS = 32000, SEC = 32000000;

struct Avr {
  // ---- пам’ять
  u8 fl[0x8000];                 // флеш; 0x7800.. — «EEPROM» (спрощено: 1 КБ байтів)
  u8 d[0x900];                   // регістри, I/O, ОЗП
  u16 pc = 0;
  u64 t = 0;
  bool lgt = true;               // таблиця тактів
  bool on = false;
  u64 insns = 0;
  // ---- зовнішній світ
  std::function<void(int port)> pins = [](int) {};                 // змінилися виходи порту (0 B, 1 C, 2 D)
  std::function<u8(int port)> ext = [](int) { return (u8)0xFF; };   // рівні на входах порту
  std::function<double(int ch)> volts = [](int) { return 0.0; };
  std::function<void(u8)> tx = [](u8) {};
  std::function<void(const char*)> fault = [](const char* s) { fprintf(stderr, "AVR FAULT: %s\n", s); abort(); };
  std::function<void(u16 a, int kind)> flashOp = [](u16, int) {};   // 0 — стерто сторінку, 1 — слово
  u64 eraseT = 10 * MS, wordT = 60 * US, eeT = 12 * MS;
  // ---- стан вузлів
  u32 seed = 1;
  u32 rnd() { seed = seed * 1664525u + 1013904223u; return seed >> 8; }
  bool wdtOn = false; u64 wdtAt = 0, wdtLen = 0; u64 wdceUntil = 0;
  int resets[4] = {0, 0, 0, 0};                                      // живлення, зовнішнє, WDT
  u64 pmUntil = 0, ckUntil = 0, ecUntil = 0; u8 clkps = 3;
  u64 powerCutAt = ~0ull;
  // таймери
  u64 t0Base = 0; u8 t0Val = 0; u64 t1Base = 0; u16 t1Val = 0; u64 nextEvt = 0; u8 t1Tmp = 0; u8 t1hRead = 0;
  // UART
  u64 udreAt = 0, txcAt = 0; bool txBusy = false; u64 rxBit = 278, rxenAt = 0; int rxBadBaud = 0;   // rxBit — тактів на біт від комп’ютера
  std::vector<std::pair<u64, u8>> rxQ; size_t rxPos = 0; u8 rxBuf[2]; int rxN = 0;
  // ADC
  u64 adcDone = 0;
  // E2PCTL
  u8 pd[4] = {0, 0, 0, 0}; u64 eempeUntil = 0; std::vector<std::pair<u16, u32>> swm;
  u64 ee_reads = 0, ee_writes = 0, fl_words = 0, fl_erases = 0;
  u64 irqMaxOff = 0, cliAt = 0;                                      // найдовше з вимкненими перериваннями
  std::vector<u32>* prof = nullptr;                                  // профіль тактів по словах

  enum { SPL_ = 0x5D, SPH_ = 0x5E, SR = 0x5F };
  u16 sp() const { return (u16)(d[SPL_] | d[SPH_] << 8); }
  void sp(u16 v) { d[SPL_] = (u8)v; d[SPH_] = (u8)(v >> 8); }
  u16 spMin = 0x8FF;
  bool f(int b) const { return (d[SR] >> b) & 1; }
  void sf(int b, bool v) { if (v) d[SR] |= (u8)(1 << b); else d[SR] &= (u8)~(1 << b); }
  enum { C = 0, Z, N, V, S, H, T, I };

  Avr() { memset(fl, 0xFF, sizeof fl); memset(d, 0, sizeof d); }

  void loadHex(const char* path) {
    FILE* h = fopen(path, "r"); if (!h) { fprintf(stderr, "no %s\n", path); exit(2); }
    char s[600];
    while (fgets(s, sizeof s, h)) {
      if (s[0] != ':') continue;
      auto hx = [&](int i) { return (int)strtol(std::string(s + i, 2).c_str(), nullptr, 16); };
      const int n = hx(1), a = hx(3) << 8 | hx(5), ty = hx(7);
      if (ty == 0) for (int i = 0; i < n; i++) if (a + i < 0x8000) fl[a + i] = (u8)hx(9 + 2 * i);
    }
    fclose(h);
  }

  void power() {                                                     // подали живлення: ОЗП — сміття
    for (int i = 0x100; i < 0x900; i++) d[i] = (u8)rnd();
    for (int i = 0; i < 32; i++) d[i] = (u8)rnd();
    reset(0);
  }
  void reset(int kind) {
    resets[kind]++;
    const u8 keepNothing = 0; (void)keepNothing;
    memset(d + 0x20, 0, 0xE0);
    d[0x54] = (u8)(kind == 0 ? 1 : kind == 1 ? 2 : 8);               // MCUSR
    d[0xF2] = 0x03; d[0x61] = 0x03; clkps = 3;
    sp(0x8FF); spMin = 0x8FF;
    wdtOn = kind == 2; if (wdtOn) { wdtLen = 64 * MS; wdtAt = t + wdtLen; d[0x60] = 0x08; }   // WDRF лишає таймер увімкненим
    t0Base = t1Base = t; t0Val = 0; t1Val = 0; nextEvt = ~0ull; udreAt = 0; txBusy = false; rxN = 0; adcDone = 0; swm.clear();
    d[0xC0] = 0x20;                                                  // UDRE
    pc = 0; on = true; cliAt = t;
    for (int p = 0; p < 3; p++) pins(p);
  }
  // ---- таймери
  static int ps01(u8 cs) { static const int k[8] = {0, 1, 8, 64, 256, 1024, 0, 0}; return k[cs & 7]; }
  int div0() const { return ps01(d[0x45]) << clkps; }
  int div1() const { return ps01(d[0x81]) << clkps; }
  bool t1Ctc() const { return (d[0x81] & 0x08) && !(d[0x81] & 0x10) && !(d[0x80] & 3); }
  u16 ocr1a() const { return (u16)(d[0x88] | d[0x89] << 8); }
  void sync0() {
    const int k = div0(); if (!k) { t0Base = t; return; }
    u64 n = (t - t0Base) / k; if (!n) return; t0Base += n * k;
    const bool ctc = (d[0x44] & 3) == 2; const u32 top = ctc ? d[0x47] : 255;
    u32 v = t0Val;
    if (!ctc) { if ((u64)v + n > 255) d[0x35] |= 1; }
    for (u64 i = n; i;) { u64 left = v <= top ? top - v : 255 - v; if (i <= left) { if (v < d[0x47] && v + i >= d[0x47]) d[0x35] |= 2; v += (u32)i; break; }
      if (v < d[0x47]) d[0x35] |= 2; i -= left + 1; v = 0; if (n > 100000) { v = (u32)(i % (top + 1)); break; } }
    t0Val = (u8)v;
  }
  void sync1() {
    const int k = div1(); if (!k) { t1Base = t; return; }
    u64 n = (t - t1Base) / k; if (!n) return; t1Base += n * k;
    const u32 top = t1Ctc() ? ocr1a() : 0xFFFF; u32 v = t1Val;
    while (n) {
      const u32 lim = v <= top ? top : 0xFFFF; const u64 left = lim - v;
      if (n <= left) { if (v < ocr1a() && v + n >= ocr1a()) d[0x36] |= 2; v += (u32)n; break; }
      if (v < ocr1a() && ocr1a() <= lim) d[0x36] |= 2;
      if (lim == 0xFFFF) d[0x36] |= 1;
      n -= left + 1; v = 0;
      if (top == ocr1a() && t1Ctc()) { if (n > (u64)(top + 1) * 4) n %= (top + 1); }
    }
    t1Val = (u16)v;
  }
  void plan() {                                                      // коли наступна подія таймерів, UART, ADC
    u64 e = ~0ull;
    if (div1() && (d[0x6F] & 3)) {
      sync1(); const u32 top = t1Ctc() ? ocr1a() : 0xFFFF; u32 v = t1Val; u64 dn;
      dn = ocr1a() > v ? ocr1a() - v : (u64)(top >= v ? top - v : 0xFFFF - v) + 1 + ocr1a();
      if (dn == 0) dn = 1;
      if (d[0x6F] & 1) { u64 o = 0x10000 - v; if (o < dn) dn = o; }
      const u64 x = t1Base + dn * div1(); if (x < e) e = x;
    }
    if (div0() && (d[0x6E] & 7)) { sync0(); const u32 v = t0Val; u64 dn = d[0x47] > v ? d[0x47] - v : 256 - v + d[0x47]; if ((d[0x6E] & 1) && 256u - v < dn) dn = 256 - v;
      if ((d[0x44] & 3) == 2) dn = d[0x47] > v ? d[0x47] - v : (u64)d[0x47] + 1; const u64 x = t0Base + (dn ? dn : 1) * div0(); if (x < e) e = x; }
    if (udreAt > t && udreAt < e) e = udreAt;
    if (txcAt > t && txcAt < e) e = txcAt;
    if (rxPos < rxQ.size() && rxQ[rxPos].first < e) e = rxQ[rxPos].first;
    if (adcDone && adcDone < e) e = adcDone;
    nextEvt = e;
  }
  u64 baudByte() const { const u32 ub = (u32)(d[0xC4] | (d[0xC5] & 15) << 8) + 1; return ((u64)ub * ((d[0xC0] & 2) ? 8 : 16) * 10) << clkps; }   // дільник такту ядра (CLKPR) діє й на UART
  void events() {
    sync0(); sync1();
    if (udreAt && t >= udreAt) { d[0xC0] |= 0x20; udreAt = 0; }
    if (txcAt && t >= txcAt) { d[0xC0] |= 0x40; txcAt = 0; }
    while (rxPos < rxQ.size() && rxQ[rxPos].first <= t) {              // приймач бачить байт, лише якщо ввімкнений до його старт-біта
      if ((d[0xC1] & 0x10) && rxenAt <= rxQ[rxPos].first - 10 * rxBit) {
        const double k = (double)baudByte() / (double)(10 * rxBit); u8 b = rxQ[rxPos].second; if (k < 0.965 || k > 1.035) { b = (u8)rnd(); rxBadBaud++; }
        if (rxN < 2) rxBuf[rxN++] = b; else d[0xC0] |= 0x08; d[0xC0] |= 0x80;
      }
      rxPos++;
    }
    if (adcDone && t >= adcDone) { adcDone = 0; d[0x7A] = (u8)((d[0x7A] & ~0x40) | 0x10); }
    plan();
  }
  bool rxLevel() const {                                             // рівень на PD0: старт-біт, 8 бітів, стоп
    for (size_t i = rxPos; i < rxQ.size(); i++) { const u64 a = rxQ[i].first - 10 * rxBit; if (t < a) return true; if (t < rxQ[i].first) { const int k = (int)((t - a) / rxBit); return k == 0 ? false : k >= 9 ? true : (rxQ[i].second >> (k - 1)) & 1; } }
    return true;
  }
  void uartSend(const std::string& s, u64 at = 0) {                  // байти на RX
    u64 x = at > t ? at : t; if (rxPos < rxQ.size() && rxQ.back().first > x) x = rxQ.back().first;
    for (char c : s) { x += 10 * rxBit; rxQ.push_back({x, (u8)c}); }
    if (rxPos > 4096) { rxQ.erase(rxQ.begin(), rxQ.begin() + (long)rxPos); rxPos = 0; }
    plan();
  }
  // ---- флеш і «EEPROM»
  void halt(u64 n) { t += n; }
  u16 flLo() const { return pc * 2 >= 0x7400 ? 0 : 0x0C00; }          // завантажувач плати пише все під собою, резидент — лише програму
  void e2(u8 v) {                                                    // запис у EECR
    if (v & 1) { ee_reads++; const u16 a = (u16)((d[0x41] | d[0x42] << 8) & 0x3FF); memcpy(pd, fl + 0x7800 + (a & ~3), 4); return; }   // опис, с. 29: читання завжди бере 32 біти, байт вибирає EEAR[1:0]
    if ((v & 6) == 4) { eempeUntil = t + 5; d[0x3F] = (u8)(v & ~2); return; }
    if ((v & 6) == 2) {
      if (t > eempeUntil || (v & 0xF0) != (d[0x3F] & 0xF0)) { fault("EECR: EEPE without EEMPE"); return; }
      eempeUntil = 0;
      const u16 a = (u16)(d[0x41] | d[0x42] << 8);
      const int mode = v >> 4;
      if ((mode & 0xB) == 9) {                                       // стерти сторінку
        if (a & 0x3FF) fault("page erase: address not aligned");
        if (a < flLo() || a >= 0x7400) fault("page erase outside the application");
        const bool cut = powerCutAt < t + eraseT;
        for (int i = 0; i < 1024; i++) fl[a + i] = cut ? (u8)rnd() : 0xFF;
        fl_erases++; flashOp(a, 0); halt(eraseT);
      } else if ((mode & 0xB) == 0xA) {                              // слово 32 біти
        if (a & 3) fault("word: address not aligned");
        if (a < flLo() || a >= 0x7400) fault("word outside the application");
        const bool cut = powerCutAt < t + wordT;
        for (int i = 0; i < 4; i++) { if (!cut && fl[a + i] != 0xFF) fault("programming a word that is not erased"); fl[a + i] = cut ? (u8)rnd() : pd[i]; }
        fl_words++; flashOp(a, 1); halt(wordT);
      } else if (mode == 4) {                                        // «EEPROM», 32 біти
        const u32 w = pd[0] | pd[1] << 8 | pd[2] << 16 | (u32)pd[3] << 24;
        if (a & 3) fault("EEPROM word: address not aligned");
        if ((a & 0x3FF) >= 1020) fault("EEPROM: last bytes are reserved");
        const bool sw = d[0x56] & 0x10;
        swm.push_back({a, w});
        if (!sw) {
          ee_writes++;
          const bool cut = powerCutAt < t + eeT;                     // обмін сторінок: до кінця — стара копія
          // SWM: контролер сам рахує адреси (EEAR не змінюють) — слова йдуть підряд від першої
          if (!cut) { u16 b = swm[0].first; for (size_t i = 0; i < swm.size(); i++) { const u32 x = swm[i].second; for (int k = 0; k < 4; k++) fl[0x7800 + ((b + 4 * i + k) & 0x3FF)] = (u8)(x >> (8 * k)); } }
          swm.clear(); halt(eeT);
        } else halt(wordT);
      } else fault("EECR: unknown mode");
      return;
    }
    d[0x3F] = v;
  }
  // ---- введення-виведення
  u8 pin(int p) { const int b = 0x23 + 3 * p; const u8 ddr = d[b + 1], port = d[b + 2]; u8 e = ext(p); if (p == 2 && !rxLevel()) e &= 0xFE; return (u8)((ddr & port) | (~ddr & e)); }
  u8 rd(u16 a) {
    if (a < 0x20 || a >= 0x100) { if (a >= 0x900) { fault("read outside RAM"); return 0; } return d[a]; }
    switch (a) {
      case 0x23: return pin(0); case 0x26: return pin(1); case 0x29: return pin(2);
      case 0x35: case 0x46: sync0(); return a == 0x46 ? t0Val : d[a];
      case 0x36: sync1(); return d[a];
      case 0x84: sync1(); t1hRead = (u8)(t1Val >> 8); return (u8)t1Val;
      case 0x85: return t1hRead;
      case 0xC6: { const u8 v = rxN ? rxBuf[0] : 0; d[0xC0] &= (u8)~0x08; if (rxN) { rxBuf[0] = rxBuf[1]; if (!--rxN) d[0xC0] &= 0x7F; } return v; }
      case 0x40: return pd[d[0x41] & 3];
      case 0x5A: return pd[1]; case 0x57: return pd[2]; case 0x5C: return pd[3];
      default: return d[a];
    }
  }
  void wr(u16 a, u8 v) {
    if (a < 0x20 || a >= 0x100) { if (a >= 0x900) { fault("write outside RAM"); return; } d[a] = v; return; }
    switch (a) {
      case 0x23: case 0x26: case 0x29: d[a + 2] ^= v; pins((a - 0x23) / 3); return;
      case 0x24: case 0x25: case 0x27: case 0x28: case 0x2A: case 0x2B: { const u8 o = d[a]; d[a] = v; if (o != v) pins((a - 0x24) / 3); return; }
      case 0x35: sync0(); d[a] &= (u8)~v; plan(); return;
      case 0x36: sync1(); d[a] &= (u8)~v; plan(); return;
      case 0x44: case 0x45: case 0x47: case 0x6E: sync0(); d[a] = v; plan(); return;
      case 0x46: sync0(); t0Val = v; t0Base = t; plan(); return;
      case 0x80: case 0x81: case 0x6F: sync1(); d[a] = v; plan(); return;
      case 0x85: case 0x89: case 0x8B: case 0x87: t1Tmp = v; if (a != 0x85) d[a] = v; return;
      case 0x84: sync1(); t1Val = (u16)(v | t1Tmp << 8); t1Base = t; plan(); return;
      case 0x88: sync1(); d[0x88] = v; d[0x89] = t1Tmp; plan(); return;
      case 0xC6:
        if (d[0xC1] & 8) { if (!(d[0xC0] & 0x20)) fault("UDR0 written while busy"); tx(v); const u64 b = txcAt > t ? txcAt : t; d[0xC0] &= (u8)~0x60; udreAt = b > t ? b : t + 32; txcAt = b + baudByte(); plan(); } return;
      case 0xC0: d[a] = (u8)((d[a] & 0xFC & ~(v & 0x40)) | (v & 3)); return;
      case 0xC1: if ((v & 0x10) && !(d[a] & 0x10)) rxenAt = t; if (!(v & 0x10)) { rxN = 0; d[0xC0] &= 0x7F; } d[a] = v; plan(); return;
      case 0x7A: if (v & 0x10) d[a] &= (u8)~0x10; d[a] = (u8)((v & ~0x10) | (d[a] & 0x10)); if ((v & 0x40) && (v & 0x80)) { static const int k[8] = {2, 2, 4, 8, 16, 32, 64, 128}; conv(); adcDone = t + (u64)(k[v & 7] * 22); plan(); } return;
      case 0x60: wdt(v); return;
      case 0xF2: if ((v & 0x80) && t > pmUntil) { pmUntil = t + (5ull << clkps); return; } if (t <= pmUntil) { d[a] = (u8)(v & 0x7F); pmUntil = 0; } else fault("PMCR: no PMCE"); return;
      case 0x61: if ((v & 0x80) && t > ckUntil) { ckUntil = t + (5ull << clkps); return; } if (t <= ckUntil) { sync0(); sync1(); d[a] = v; clkps = v & 15; ckUntil = 0; plan(); } else fault("CLKPR: no WCE"); return;
      case 0x56: if (v == 0x80) { ecUntil = t + (5ull << clkps); return; } if (v & 0x20) { swm.clear(); d[a] = (u8)(v & ~0x20); return; } if (t <= ecUntil) { d[a] = v; ecUntil = 0; } else fault("ECCR: no change enable"); return;
      case 0x3F: e2(v); return;
      case 0x40: pd[d[0x41] & 3] = v; d[a] = v; return;
      case 0x5A: pd[1] = v; return; case 0x57: pd[2] = v; return; case 0x5C: pd[3] = v; return;
      case SR: { const bool i0 = f(I); d[a] = v; edge(i0); return; }
      default: d[a] = v;
    }
  }
  u16 adcVal = 0;
  void conv() {                                                      // LGT: 12 біт; опора 4,096 В (див. FZ-1)
    const double v = volts(d[0x7C] & 15); double x = v / 4.096 * 4096.0 * 1.008;   // −1/128 робить прошивка
    x += (d[0x7D] & 0x20) ? 6 : -6;                                  // зсув, який гасить пара вимірів
    if (x < 0) x = 0; if (x > 4095) x = 4095; adcVal = (u16)x; d[0x78] = (u8)adcVal; d[0x79] = (u8)(adcVal >> 8);
  }
  void wdt(u8 v) {
    if ((v & 0x18) == 0x18) { wdceUntil = t + (5ull << clkps); d[0x60] = (u8)((d[0x60] & 0x2F) | 0x18 | (v & 0x40)); if (!wdtOn) { wdtOn = true; wdtLen = 64 * MS; } wdtAt = t + wdtLen; return; }
    if (v & 8 || wdtOn == false) { d[0x60] = (u8)(v & ~0x10); if (v & 8) { wdtOn = true; const int p = (v & 7) | ((v >> 2) & 8); wdtLen = (u64)(64 * MS) << p; wdtAt = t + wdtLen; } return; }
    if (t <= wdceUntil && !(d[0x54] & 8)) { wdtOn = false; d[0x60] = 0; } // вимкнути: WDCE і без WDRF
  }
  void edge(bool was) { if (was && !f(I)) cliAt = t; else if (!was && f(I)) { if (t - cliAt > irqMaxOff) irqMaxOff = t - cliAt; } }
  void push(u8 v) { u16 s = sp(); if (s < 0x100 || s > 0x8FF) { fault("stack outside RAM"); return; } d[s--] = v; sp(s); if (s < spMin) spMin = s; }
  u8 pop() { u16 s = (u16)(sp() + 1); if (s < 0x100 || s > 0x8FF) { fault("stack underflow"); return 0; } sp(s); return d[s]; }
  void callTo(u16 a) { push((u8)pc); push((u8)(pc >> 8)); pc = a; }
  int irq() {
    if (!f(I)) return 0;
    int v = -1; u8* fr = nullptr; u8 fb = 0;
    if ((d[0x36] & d[0x6F]) & 2) { v = 11; fr = &d[0x36]; fb = 2; }
    else if ((d[0x36] & d[0x6F]) & 1) { v = 13; fr = &d[0x36]; fb = 1; }
    else if ((d[0x35] & d[0x6E]) & 2) { v = 14; fr = &d[0x35]; fb = 2; }
    else if ((d[0x35] & d[0x6E]) & 1) { v = 16; fr = &d[0x35]; fb = 1; }
    else if ((d[0xC1] & 0x80) && (d[0xC0] & 0x80)) v = 18;
    else if ((d[0xC1] & 0x20) && (d[0xC0] & 0x20)) v = 19;
    else if ((d[0x7A] & 0x18) == 0x18) { v = 21; fr = &d[0x7A]; fb = 0x10; }
    if (v < 0) return 0;
    if (fr) *fr &= (u8)~fb;
    callTo((u16)(v * 2)); sf(I, false); cliAt = t; return lgt ? 4 : 5;
  }

  // ---- одна команда
  u16 op(u16 a) const { return (u16)(fl[(a * 2) & 0x7FFF] | fl[(a * 2 + 1) & 0x7FFF] << 8); }
  static bool two(u16 o) { return (o & 0xFE0C) == 0x940C || (o & 0xFC0F) == 0x9000; }
  void nz(u8 r) { sf(N, r & 0x80); sf(Z, r == 0); }
  void add(u8 a, u8 b, u8 c, u8& r) { const int s = a + b + c; r = (u8)s; sf(H, ((a & 15) + (b & 15) + c) > 15); sf(C, s > 255); sf(V, (~(a ^ b) & (a ^ r)) & 0x80); nz(r); sf(S, f(N) ^ f(V)); }
  u8 sub(u8 a, u8 b, u8 c, bool keepZ) { const u8 r = (u8)(a - b - c); sf(H, (a & 15) < (b & 15) + c); sf(C, a < b + c); sf(V, ((a ^ b) & (a ^ r)) & 0x80); sf(N, r & 0x80); sf(Z, keepZ ? (r == 0 && f(Z)) : r == 0); sf(S, f(N) ^ f(V)); return r; }
  void logic(u8 r) { sf(V, false); nz(r); sf(S, f(N)); }
  u16 rp(int r) const { return (u16)(d[r] | d[r + 1] << 8); }
  void rp(int r, u16 v) { d[r] = (u8)v; d[r + 1] = (u8)(v >> 8); }
  void skip(int& cy) { const int n = two(op(pc)) ? 2 : 1; pc = (u16)(pc + n); cy += n; }

  int step() {
    const u16 o = op(pc); const u16 at = pc; pc = (u16)(pc + 1); int cy = 1; insns++;
    const int D = (o >> 4) & 31, R = (o & 15) | ((o >> 5) & 16), Di = 16 + ((o >> 4) & 15); const u8 K = (u8)((o & 15) | ((o >> 4) & 0xF0));
    switch (o >> 12) {
      case 0:
        if (o == 0) break;
        switch ((o >> 8) & 15) {
          case 1: rp(((o >> 4) & 15) * 2, rp((o & 15) * 2)); break;
          case 2: { const int r = (i8)d[16 + ((o >> 4) & 15)] * (i8)d[16 + (o & 15)]; rp(0, (u16)r); sf(C, r & 0x8000); sf(Z, (u16)r == 0); cy = lgt ? 1 : 2; break; }
          case 3: { const int a = 16 + ((o >> 4) & 7), b = 16 + (o & 7); int r; const int k = ((o >> 6) & 2) | ((o >> 3) & 1);
            r = k == 0 ? (i8)d[a] * d[b] : k == 1 ? d[a] * d[b] : k == 2 ? (i8)d[a] * (i8)d[b] : (i8)d[a] * d[b]; sf(C, r & 0x8000); if (k) r <<= 1; rp(0, (u16)r); sf(Z, (u16)r == 0); cy = lgt ? 1 : 2; break; }
          case 4: case 5: case 6: case 7: sub(d[D], d[R], f(C), true); break;
          case 8: case 9: case 10: case 11: d[D] = sub(d[D], d[R], f(C), true); break;
          case 12: case 13: case 14: case 15: { u8 r; add(d[D], d[R], 0, r); d[D] = r; break; }
          default: bad(o, at);
        }
        break;
      case 1:
        switch ((o >> 10) & 3) {
          case 0: if (d[D] == d[R]) skip(cy); break;
          case 1: sub(d[D], d[R], 0, false); break;
          case 2: d[D] = sub(d[D], d[R], 0, false); break;
          case 3: { u8 r; add(d[D], d[R], f(C), r); d[D] = r; break; }
        }
        break;
      case 2:
        switch ((o >> 10) & 3) {
          case 0: d[D] &= d[R]; logic(d[D]); break;
          case 1: d[D] ^= d[R]; logic(d[D]); break;
          case 2: d[D] |= d[R]; logic(d[D]); break;
          case 3: d[D] = d[R]; break;
        }
        break;
      case 3: sub(d[Di], K, 0, false); break;
      case 4: d[Di] = sub(d[Di], K, f(C), true); break;
      case 5: d[Di] = sub(d[Di], K, 0, false); break;
      case 6: d[Di] |= K; logic(d[Di]); break;
      case 7: d[Di] &= K; logic(d[Di]); break;
      case 8: case 10: {
        const int q = (o & 7) | ((o >> 7) & 0x18) | ((o >> 8) & 0x20); const u16 a = (u16)(rp((o & 8) ? 28 : 30) + q);
        if (o & 0x200) wr(a, d[D]); else d[D] = rd(a);
        cy = lgt ? 1 : 2; break; }
      case 9: cy = nine(o, at); break;
      case 11: { const int a = 0x20 + ((o & 15) | ((o >> 5) & 0x30)); if (o & 0x800) wr((u16)a, d[D]); else d[D] = rd((u16)a); break; }
      case 12: { int k = o & 0xFFF; if (k & 0x800) k -= 0x1000; if (k == -1 && !f(I)) { if (!wdtOn) fault("endless loop with interrupts off"); else if (t < wdtAt && wdtAt - t > MS) { const u64 e = wdtAt - 64; if (idleTo > t) t = idleTo < e ? idleTo : e; } } pc = (u16)(pc + k); cy = 2; break; }
      case 13: { int k = o & 0xFFF; if (k & 0x800) k -= 0x1000; callTo((u16)(pc + k)); cy = lgt ? 2 : 3; break; }
      case 14: d[Di] = K; break;
      case 15:
        switch ((o >> 10) & 3) {
          case 0: case 1: { const bool set = f(o & 7); if (set == !(o & 0x400)) { int k = (o >> 3) & 127; if (k & 64) k -= 128; pc = (u16)(pc + k); cy = 2; } break; }
          case 2: if (o & 0x200) sf(T, (d[D] >> (o & 7)) & 1); else { if (f(T)) d[D] |= (u8)(1 << (o & 7)); else d[D] &= (u8)~(1 << (o & 7)); } break;
          case 3: { const bool b = (d[D] >> (o & 7)) & 1; if (b == !!(o & 0x200)) skip(cy); break; }
        }
        break;
    }
    if (prof) (*prof)[at & 0x3FFF] += (u32)cy;
    return cy;
  }
  void bad(u16 o, u16 at) { char s[80]; snprintf(s, sizeof s, "bad opcode %04x at %04x", o, at * 2); fault(s); }
  int nine(u16 o, u16 at) {
    const int D = (o >> 4) & 31, lo = o & 15; int cy = 1;
    switch ((o >> 8) & 15) {
      case 0: case 1: {
        const int m = lgt ? 1 : 2;
        switch (lo) {
          case 0: { const u16 a = op(pc); pc++; d[D] = rd(a); return lgt ? 2 : 2; }
          case 1: { const u16 a = rp(30); d[D] = rd(a); rp(30, (u16)(a + 1)); return m; }
          case 2: { const u16 a = (u16)(rp(30) - 1); rp(30, a); d[D] = rd(a); return m; }
          case 4: d[D] = fl[rp(30) & 0x7FFF]; return lgt ? 2 : 3;
          case 5: d[D] = fl[rp(30) & 0x7FFF]; rp(30, (u16)(rp(30) + 1)); return lgt ? 2 : 3;
          case 9: { const u16 a = rp(28); d[D] = rd(a); rp(28, (u16)(a + 1)); return m; }
          case 10: { const u16 a = (u16)(rp(28) - 1); rp(28, a); d[D] = rd(a); return m; }
          case 12: d[D] = rd(rp(26)); return m;
          case 13: { const u16 a = rp(26); d[D] = rd(a); rp(26, (u16)(a + 1)); return m; }
          case 14: { const u16 a = (u16)(rp(26) - 1); rp(26, a); d[D] = rd(a); return m; }
          case 15: d[D] = pop(); return lgt ? 1 : 2;
          default: bad(o, at); return 1;
        } }
      case 2: case 3: {
        const int m = lgt ? 1 : 2;
        switch (lo) {
          case 0: { const u16 a = op(pc); pc++; wr(a, d[D]); return 2; }
          case 1: { const u16 a = rp(30); wr(a, d[D]); rp(30, (u16)(a + 1)); return m; }
          case 2: { const u16 a = (u16)(rp(30) - 1); rp(30, a); wr(a, d[D]); return m; }
          case 9: { const u16 a = rp(28); wr(a, d[D]); rp(28, (u16)(a + 1)); return m; }
          case 10: { const u16 a = (u16)(rp(28) - 1); rp(28, a); wr(a, d[D]); return m; }
          case 12: wr(rp(26), d[D]); return m;
          case 13: { const u16 a = rp(26); const u8 v = d[D]; wr(a, v); rp(26, (u16)(a + 1)); return m; }
          case 14: { const u16 a = (u16)(rp(26) - 1); rp(26, a); wr(a, d[D]); return m; }
          case 15: push(d[D]); return lgt ? 1 : 2;
          default: bad(o, at); return 1;
        } }
      case 4: case 5:
        switch (lo) {
          case 0: d[D] = (u8)~d[D]; sf(C, true); logic(d[D]); return 1;
          case 1: d[D] = sub(0, d[D], 0, false); return 1;
          case 2: d[D] = (u8)(d[D] << 4 | d[D] >> 4); return 1;
          case 3: d[D]++; sf(V, d[D] == 0x80); nz(d[D]); sf(S, f(N) ^ f(V)); return 1;
          case 10: d[D]--; sf(V, d[D] == 0x7F); nz(d[D]); sf(S, f(N) ^ f(V)); return 1;
          case 5: { const u8 a = d[D]; d[D] = (u8)(a >> 1 | (a & 0x80)); shr(a, d[D]); return 1; }
          case 6: { const u8 a = d[D]; d[D] = (u8)(a >> 1); shr(a, d[D]); return 1; }
          case 7: { const u8 a = d[D]; d[D] = (u8)(a >> 1 | (f(C) ? 0x80 : 0)); shr(a, d[D]); return 1; }
          case 8:
            if (o == 0x9508 || o == 0x9518) { const u8 h = pop(), l = pop(); pc = (u16)(h << 8 | l); if (o == 0x9518) { const bool w = f(I); sf(I, true); edge(w); } return lgt ? 2 : 4; }
            if (o == 0x9588 || o == 0x9598) return 1;
            if (o == 0x95A8) { wdtAt = t + wdtLen; return 1; }
            if (o == 0x95C8) { d[0] = fl[rp(30) & 0x7FFF]; return 3; }
            if (!(o & 0x100)) { const int b = (o >> 4) & 7; const bool w = f(I); sf(b, !(o & 0x80)); if (b == I) edge(w); return 1; }
            bad(o, at); return 1;
          case 9: if (o == 0x9409) { pc = rp(30); return 2; } if (o == 0x9509) { callTo(rp(30)); return lgt ? 2 : 3; } bad(o, at); return 1;
          case 12: case 13: { const u16 a = op(pc); if (o & 0x1F0 || o & 1) { bad(o, at); return 1; } pc = a; return lgt ? 2 : 3; }
          case 14: case 15: { const u16 a = op(pc); pc++; callTo(a); return lgt ? 3 : 4; }
          default: bad(o, at); return 1;
        }
      case 6: case 7: { const int r = 24 + ((o >> 4) & 3) * 2; const u16 k = (u16)((o & 15) | ((o >> 2) & 0x30)); const u16 a = rp(r); const bool s = (o >> 8) & 1; const u16 v = (u16)(s ? a - k : a + k); rp(r, v);
        if (s) { sf(V, (a & ~v) & 0x8000); sf(C, (v & ~a) & 0x8000); } else { sf(V, (~a & v) & 0x8000); sf(C, (~v & a) & 0x8000); }
        sf(N, v & 0x8000); sf(Z, v == 0); sf(S, f(N) ^ f(V)); return lgt ? 1 : 2; }
      case 8: { const u16 a = (u16)(0x20 + ((o >> 3) & 31)); io(a, o & 7, false); return lgt ? 1 : 2; }
      case 10: { const u16 a = (u16)(0x20 + ((o >> 3) & 31)); io(a, o & 7, true); return lgt ? 1 : 2; }
      case 9: if (!((rd((u16)(0x20 + ((o >> 3) & 31))) >> (o & 7)) & 1)) skip(cy); return cy;
      case 11: if ((rd((u16)(0x20 + ((o >> 3) & 31))) >> (o & 7)) & 1) skip(cy); return cy;
      default: { const int R = (o & 15) | ((o >> 5) & 16); const u16 r = (u16)(d[D] * d[R]); rp(0, r); sf(C, r & 0x8000); sf(Z, r == 0); return lgt ? 1 : 2; }
    }
  }
  void shr(u8 a, u8 r) { sf(C, a & 1); nz(r); sf(V, f(N) ^ f(C)); sf(S, f(N) ^ f(V)); }
  void io(u16 a, int b, bool set) {                                  // SBI/CBI зачіпають лише свій біт (і в регістрах прапорців)
    if (a == 0x23 || a == 0x26 || a == 0x29) { if (set) wr(a, (u8)(1 << b)); return; }
    if (a == 0x35 || a == 0x36 || a == 0x37) { if (set) wr(a, (u8)(1 << b)); return; }
    if (a == 0x3F) { u8 v = d[a]; if (set) v |= (u8)(1 << b); else v &= (u8)~(1 << b); wr(a, v); if (b == 0) d[a] &= 0xFE; return; }
    const u8 v = d[a]; wr(a, set ? (u8)(v | 1 << b) : (u8)(v & ~(1 << b)));
  }
  std::function<void(u64)> poll;                                      // зовнішні події (ефір): викликати, коли t ≥ pollAt
  u64 pollAt = ~0ull, idleTo = 0;                                     // idleTo — до якого часу можна перескочити порожній цикл
  void run(u64 until) {
    idleTo = until;
    while (on && t < until) {
      if (t >= powerCutAt) { on = false; return; }
      if (t >= pollAt) poll(t);
      if (t >= nextEvt) events();
      if (wdtOn && t >= wdtAt) { reset(2); continue; }
      if (f(I)) { const int c = irq(); if (c) { t += (u64)c << clkps; continue; } }
      const int c = step(); t += (u64)c << clkps;
    }
    if (!on && t < until) t = until;
    if (t >= pollAt) poll(t);
  }
};
