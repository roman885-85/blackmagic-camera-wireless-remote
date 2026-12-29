#pragma once
#include <stdint.h>
#include <string.h>

// «Завжди найсильніша точка» (29.12.2026): лише рішення — коли шукати й куди перейти. Без самого Wi-Fi, щоб перевіряти на
// комп’ютері (tools/hosttest/wifi). Дії — у wifi_manager.cpp (roam).
struct RoamAp { uint8_t id[6]; int16_t rssi; uint8_t ch; };

class Roam {
 public:
  static const int BETTER = 8;                          // на стільки дБ сильнішою має бути інша точка: сам рівень гуляє на ±3–4 дБ
  static const int FINE = -50, GOOD = -60;              // чудовий — не шукати взагалі; добрий — шукати рідко
  static const uint32_t FIRST = 8000;                   // перша перевірка після підключення
  static const uint32_t SOON = 20000, RARE = 600000;    // слабкий сигнал: за 20 с, 40, 80… до 10 хв (одним пошуком точку можна й не почути); добрий — раз на 10 хв
  static const uint32_t BAD = 600000;                   // точка не пустила або за нею немає мережі — 10 хв її не пробувати; знову — 20, 40… до 5 год

  void joined(uint32_t now) { gap_ = SOON; avg_ = ref_ = 0; later(now, FIRST); }
  void later(uint32_t now, uint32_t ms) { next_ = now + ms; }

  // Теперішній рівень (раз на ~2 с). Помітно просів — перевірити, не чекаючи черги: міст понесли або точку заступили.
  void level(uint32_t now, int rssi) {
    if (rssi >= 0) return;                              // 0 — ще невідомий
    avg_ = avg_ < 0 ? avg_ + (rssi - avg_) * 0.2f : (float)rssi;
    if (ref_ < 0 && avg_ < GOOD && avg_ <= ref_ - BETTER) {
      ref_ = avg_;
      gap_ = SOON;
      if ((int32_t)(next_ - now) > 3000) later(now, 3000);
    }
  }
  bool due(uint32_t now) {
    if ((int32_t)(now - next_) < 0) return false;
    if (avg_ < 0 && avg_ < FINE) return true;
    if (avg_ < 0) { ref_ = avg_; later(now, RARE); }    // кращої не буває — радіо не чіпати
    return false;
  }

  // Точки своєї мережі, почуті пошуком (теперішня — теж), → номер тієї, на яку перейти, або −1. Призначає й наступну перевірку.
  int choose(const RoamAp* a, int n, const uint8_t* cur, int curRssi, uint32_t now) {
    int best = -1, here = curRssi < 0 ? curRssi : -100;
    for (int i = 0; i < n; i++) if (cur && !memcmp(a[i].id, cur, 6)) here = a[i].rssi;   // виміряна тим самим пошуком — порівняння чесне
    for (int i = 0; i < n; i++)
      if (!(cur && !memcmp(a[i].id, cur, 6)) && !bad(a[i].id, now) && (best < 0 || a[i].rssi > a[best].rssi)) best = i;
    ref_ = (float)here;
    if (here < GOOD) { later(now, gap_); gap_ = gap_ * 2 < RARE ? gap_ * 2 : RARE; }
    else later(now, RARE);
    return best >= 0 && a[best].rssi >= here + BETTER ? best : -1;
  }

  void refused(const uint8_t* id, uint32_t now) {
    Bad* b = nullptr;
    for (Bad& x : bad_) if (x.n && !memcmp(x.id, id, 6)) b = &x;
    if (!b) { b = &bad_[badAt_++ & 3]; memcpy(b->id, id, 6); b->n = 0; }
    b->at = now; b->on = true;
    if (b->n < 6) b->n++;
  }
  void worked(const uint8_t* id) { for (Bad& x : bad_) if (x.n && !memcmp(x.id, id, 6)) { x.n = 0; x.on = false; } }

 private:
  struct Bad { uint8_t id[6]; uint32_t at; bool on; uint8_t n; } bad_[4] = {};      // n — скільки разів не пустила
  uint8_t badAt_ = 0;
  float avg_ = 0, ref_ = 0;                             // згладжений рівень; рівень під час останньої перевірки (0 — ще не було)
  uint32_t next_ = 0, gap_ = SOON;
  bool bad(const uint8_t* id, uint32_t now) {
    bool r = false;
    for (Bad& b : bad_) { if (b.on && now - b.at > BAD << (b.n - 1)) b.on = false; if (b.on && !memcmp(b.id, id, 6)) r = true; }
    return r;
  }
};
