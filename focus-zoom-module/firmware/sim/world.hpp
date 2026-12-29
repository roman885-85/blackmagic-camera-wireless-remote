// Стенд: блок FZ-1 (справжній двійковий файл на імітаторі процесора + модулі) і міст (його справжній код, зібраний для комп’ютера)
// зі спільним віртуальним часом. Веде міст: кожна його дія з виводом чи пауза просуває час, а блок доганяє.
#pragma once
#include "avr.hpp"
#include "nrf.hpp"
#include "parts.hpp"
#include "tmc.hpp"
#include "host/Arduino.h"

struct World {
  Avr mcu; Air air; Nrf fz{air, "FZ-1"}, br{air, "bridge"}; Oled oled; Tmc2 drv;
  u64 T = 0;                                       // час моста
  bool power = false; u8 btn = 0xFF;               // PINC зовні: 0 — кнопка ручки, 3 — НАЗАД (0 — натиснуто)
  double vin = 12.0; bool ok = false;
  std::string con; bool echo = false;              // консоль блока
  long steps[2] = {0, 0}; std::vector<std::pair<u64, i8>> stepLog[2]; bool logSteps = false; u64 lastStep[2] = {0, 0}, minStep[2] = {~0ull, ~0ull};
  u64 dirAt[2] = {0, 0}, minDirSetup = ~0ull; u8 oldD = 0; bool stepsWhileOff = false;
  std::function<void()> tick;                      // раз на просування часу
  std::function<u8()> encoder = [] { return (u8)0x0C; };
  World() {
    mcu.pins = [this](int p) { onPins(p); };
    mcu.ext = [this](int p) { return ext(p); };
    mcu.volts = [this](int ch) { return ch == 6 ? vin * 10.0 / 57.0 : ch == 7 ? (ok ? 0.0 : 5.0) : 0.0; };
    mcu.tx = [this](u8 c) { con += (char)c; if (echo) fputc(c, stderr); };
    mcu.poll = [this](u64 t) { air.run(t < T ? t : T); mcu.pollAt = air.next(); if (mcu.pollAt < T && mcu.pollAt < t) mcu.pollAt = t; };
  }
  void onPins(int p) {
    const u8 d = mcu.d[0x24 + 3 * p], o = mcu.d[0x25 + 3 * p]; const u64 t = mcu.t;
    if (p == 0) {
      air.run(t < T ? t : T);
      const bool csn = !(d & 4) || (o & 4), ce = (d & 2) && (o & 2);
      if (fz.present) { fz.setMosi((d & 8) && (o & 8)); if (csn) fz.setCsn(true, t); fz.setCe(ce, t); fz.setSck((d & 32) && (o & 32), t); if (!csn) fz.setCsn(false, t); }
      mcu.pollAt = air.next();
    } else if (p == 1) { oled.line(!((d & 32) && !(o & 32)), !((d & 16) && !(o & 16)), t); drv.power(vin > 4.7); drv.line(!((d & 2) && !(o & 2)), t); }
    else {
      const u8 v = d & o;
      for (int a = 0; a < 2; a++) {                  // 0 — зум: STEP PD6, DIR PD7; 1 — фокус: STEP PD4, DIR PD5
        const u8 st = a ? 0x10 : 0x40, di = a ? 0x20 : 0x80;
        if ((v ^ oldD) & di) dirAt[a] = t;
        if ((v ^ oldD) & st) {                       // DEDGE: крок — кожен перепад
          if (t - dirAt[a] < minDirSetup) minDirSetup = t - dirAt[a];
          if (mcu.d[0x24] & 1 && mcu.d[0x25] & 1) stepsWhileOff = true;
          const i8 s = (v & di) ? -1 : 1; steps[a] += s; if (logSteps) stepLog[a].push_back({t, s});
          if (t - lastStep[a] < minStep[a]) minStep[a] = t - lastStep[a];
          lastStep[a] = t;
        }
      }
      oldD = v;
    }
  }
  u8 ext(int p) {
    if (p == 0) { const bool sel = fz.present && !fz.csn; return (u8)(0xEF | ((sel ? fz.miso : true) ? 0x10 : 0)); }
    if (p == 1) { u8 v = (u8)(btn | 0x36); if (oled.present && oled.drive) v &= (u8)~0x10; drv.power(vin > 4.7); if (!drv.level(mcu.t)) v &= (u8)~4; return v; }
    return (u8)(0xF3 | encoder());
  }
  void on() { power = true; fz.por(); oled.por(T); mcu.t = T; mcu.powerCutAt = ~0ull; mcu.power(); mcu.pollAt = air.next(); }
  void off() { power = false; mcu.on = false; fz.por(); fz.ce = false; oled.por(); }
  void go(u64 dt) {
    u64 end = T + dt;
    while (T < end) {                                // довгі паузи — частинами: події ефіру моста йдуть у своєму порядку
      u64 st = end - T; if (st > 200 * US) st = 200 * US;
      T += st; if (mcu.on) mcu.run(T); else mcu.t = T; air.run(T); mcu.pollAt = air.next(); if (tick) tick();
    }
  }
  void ms(double x) { go((u64)(x * MS)); }
};
extern World* W;
inline uint32_t millis() { return (uint32_t)(W->T / MS); }
inline uint32_t micros() { return (uint32_t)(W->T / US); }
inline void delayMicroseconds(uint32_t us) { W->go((u64)us * US); }
inline void delay(uint32_t ms) { W->go((u64)ms * MS); }
inline std::function<void()> g_onSleep;            // стенд ptz: інші задачі моста — поки ця спить
inline void vTaskDelay(uint32_t n) { const u64 k = (W->T / MS + n) * MS; W->go(k - W->T); if (g_onSleep) g_onSleep(); }
// виводи моста: nRF24 (sck 18, mosi 23, miso 19, csn 27); CE — на +3,3 В. Одна дія з виводом на ESP32 із паузою tick() —
// ≈0,28 мкс, тобто програмний SPI іде на ≈0,9 МГц, як на платі.
static const u64 PIN_T = 9;
inline void gpio_set_level(int p, int v) {
  W->go(PIN_T); Nrf& n = W->br; const u64 t = W->T;
  if (p == 18) n.setSck(v, t); else if (p == 23) n.setMosi(v); else if (p == 27) n.setCsn(v, t);
}
inline int gpio_get_level(int p) { W->go(PIN_T); return p == 19 ? (W->br.csn ? 1 : W->br.miso) : 1; }
inline void pinMode(int, int) {}
inline void digitalWrite(int p, int v) { gpio_set_level(p, v); }
inline int digitalRead(int p) { return gpio_get_level(p); }
