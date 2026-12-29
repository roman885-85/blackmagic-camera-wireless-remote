// Два TMC2209 на одному дроті PDN_UART (документ ADI, розділ 4): адреси 1 — зум, 0 — фокус. Швидкість міряють за синхробайтом;
// відповідь — через SENDDELAY · 8 бітів; IFCNT рахує прийняті записи; без VM мовчать, після ввімкнення — регістри типові.
#pragma once
#include "avr.hpp"
struct Tmc2 {
  struct Drv { bool present = true, on = false; uint32_t r[128]; void por() { memset(r, 0, sizeof r); r[1] = 1; r[6] = 0x21000000; r[0x6C] = 0x10000053; r[0x10] = 0x00001010; } } d[2];
  std::vector<std::pair<u64, bool>> e; bool lv = true; u64 pos = 0; std::vector<u8> f; double bit = 0; u64 lastStart = 0;
  std::vector<std::pair<u64, bool>> tx; size_t txAt = 0; bool out = true;
  long writes = 0, reads = 0, errors = 0, tooSoon = 0, talkOver = 0; u64 txEnd = 0;
  static u8 crc(const u8* p, int n) { u8 c = 0; while (n--) { u8 b = *p++; for (int j = 0; j < 8; j++) { if ((c >> 7) ^ (b & 1)) c = (u8)(c << 1 ^ 7); else c <<= 1; b >>= 1; } } return c; }
  void power(bool on) { for (auto& x : d) { if (on && !x.on) x.por(); x.on = on; } }
  void line(bool v, u64 t) { if (v == lv) return; lv = v; if (t < txEnd) talkOver++; e.push_back({t, v}); pump(t); }
  bool at(u64 t) const { bool v = true; for (auto& x : e) { if (x.first > t) break; v = x.second; } return v; }
  void pump(u64 t) {
    for (;;) {
      size_t i = 0; while (i < e.size() && (e[i].first < pos || e[i].second)) i++;
      if (i == e.size()) { if (e.size() > 64) { std::vector<std::pair<u64, bool>> k(e.end() - 2, e.end()); e = k; } return; }
      const u64 s = e[i].first;
      if (!f.empty() && s - lastStart > (u64)(63 * bit)) f.clear();
      if (f.empty()) { size_t j = i + 1; while (j < e.size() && e[j].second) j++; if (j >= e.size()) { if (t - s > 20 * MS) { pos = s + 1; errors++; continue; } return; } bit = (e[j].first - s) / 2.0; }
      if (t < s + (u64)(9.6 * bit)) return;
      u8 b = 0; for (int k = 0; k < 8; k++) if (at(s + (u64)((k + 1.5) * bit))) b |= (u8)(1 << k);
      const bool stop = at(s + (u64)(9.5 * bit));
      pos = s + (u64)(9.5 * bit); lastStart = s;
      if (!stop || (f.empty() && (b & 15) != 5)) { errors++; f.clear(); continue; }
      f.push_back(b);
      const bool wr = f.size() >= 3 && (f[2] & 0x80); const size_t need = f.size() < 3 ? 99 : wr ? 8 : 4;
      if (f.size() < need) continue;
      if (crc(f.data(), (int)need - 1) != f[need - 1]) errors++; else frame(wr, s + (u64)(10 * bit));
      f.clear();
    }
  }
  int who(u8 a) const { return a == 1 ? 0 : a == 0 ? 1 : -1; }
  void frame(bool wr, u64 t) {
    const int k = who(f[1]); if (k < 0 || !d[k].present || !d[k].on) return;
    Drv& x = d[k]; const u8 g = f[2] & 0x7F;
    if (wr) { const uint32_t v = (uint32_t)f[3] << 24 | f[4] << 16 | f[5] << 8 | f[6]; if (g == 1) x.r[1] &= ~v; else x.r[g] = v; x.r[2] = (x.r[2] + 1) & 255; writes++; return; }
    reads++;
    for (auto& y : d) if (y.present && y.on && (y.r[3] >> 8 & 15) < 2) { tooSoon++; break; }
    const int sd = x.r[3] >> 8 & 15; const double wait = (sd < 2 ? 1 : (sd | 1)) * 8 * bit;
    const uint32_t v = x.r[g]; u8 r[8] = {5, 0xFF, g, (u8)(v >> 24), (u8)(v >> 16), (u8)(v >> 8), (u8)v, 0}; r[7] = crc(r, 7);
    double p = t + wait; tx.clear(); txAt = 0;
    for (u8 b : r) { tx.push_back({(u64)p, false}); p += bit; for (int j = 0; j < 8; j++) { tx.push_back({(u64)p, (b >> j & 1) != 0}); p += bit; } tx.push_back({(u64)p, true}); p += bit; }
    txEnd = (u64)p;
  }
  bool level(u64 t) { pump(t); while (txAt < tx.size() && tx[txAt].first <= t) out = tx[txAt++].second; return lv && out; }
};
