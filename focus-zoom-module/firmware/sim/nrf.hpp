// Модель nRF24L01+ (Enhanced ShockBurst, DPL, ACK payload) на рівні виводів SPI і «ефір» між двома модулями: втрати,
// накладання, справжні тривалості пакетів. Поводження «найгірше з дозволеного»: FLUSH під час підтвердження його псує.
#pragma once
#include <deque>
#include "avr.hpp"

struct Nrf;
struct Pkt { u8 ch, rate, aw, crc, addr[5], pid, n, d[32]; bool esb, ack, noack, bad; u64 t0, t1; Nrf* from; };

struct Air {
  std::vector<Nrf*> dev; std::vector<Pkt> fly; double loss = 0, ackLoss = -1; u32 seed = 7; u64 packets = 0, lost = 0;
  std::function<bool(const Pkt&)> drop;
  double rnd() { seed = seed * 1103515245u + 12345u; return (seed >> 8 & 0xFFFFF) / 1048576.0; }
  u64 next() const; void run(u64 t); void send(Pkt p); void deliver(const Pkt& p);
};

struct Nrf {
  Air& air; const char* name; bool present = true;
  u8 r[32]; u8 a0[5], a1[5], ta[5];
  struct Pl { u8 n, pipe; bool noack; u8 pid; u8 d[32]; }; std::deque<Pl> rx, tx;
  enum St { OFF, WAKE, IDLE, RX, TXSET, TXING, ACKWAIT, ACKSET, ACKTX } st = OFF;
  u64 ev = ~0ull, rxFrom = ~0ull; int arc = 0; u8 pid = 0; bool ackHad = false; int lastPid = -1; u32 lastSum = 0; u8 lastPipe = 9; Pkt cur; u8 ackPipe = 0;
  bool loud = false;                                                 // RPD: сильний сигнал у прийнятому пакеті
  bool ce = false, csn = true, sck = false, mosi = false, miso = true;
  std::function<void(const Pkt&, u64)> onRx;                          // стенд: кожен прийнятий (новий) пакет
  int bit = 0, idx = -1; u8 in = 0, out = 0, cmd = 0; std::vector<u8> buf; u64 now = 0;
  u64 lastSck = 0, minHi = ~0ull, minLo = ~0ull; int flushInAck = 0, cfgInRx = 0, spiBytes = 0, wake = 0;
  Nrf(Air& a, const char* n) : air(a), name(n) { a.dev.push_back(this); por(); }
  void por() {
    memset(r, 0, sizeof r); r[0] = 8; r[1] = 0x3F; r[2] = 3; r[3] = 3; r[4] = 3; r[5] = 2; r[6] = 0x0E; r[7] = 0; rx.clear(); tx.clear();
    memset(a0, 0xE7, 5); memset(a1, 0xC2, 5); memset(ta, 0xE7, 5); r[0x0C] = 0xC3; r[0x0D] = 0xC4; r[0x0E] = 0xC5; r[0x0F] = 0xC6; st = OFF; ev = ~0ull; rxFrom = ~0ull; lastPid = -1; ackHad = false; csn = true; idx = -1;
  }
  u8 status() const { return (u8)((r[7] & 0x70) | (rx.empty() ? 0x0E : rx.front().pipe << 1) | (tx.size() >= 3 ? 1 : 0)); }
  bool pwr() const { return r[0] & 2; } bool prim() const { return r[0] & 1; }
  int crc() const { return (r[0] & 8) || r[1] ? ((r[0] & 4) ? 2 : 1) : 0; }
  int rate() const { return (r[6] & 0x20) ? 2 : (r[6] & 8) ? 1 : 0; }
  static u64 bitT(int rate) { return rate == 2 ? 128 : rate == 1 ? 16 : 32; }
  int aw() const { return (r[3] & 3) + 2; }
  void go(u64 t) {                                                    // стан за CE, CONFIG і чергою
    if (!pwr()) { st = OFF; ev = ~0ull; rxFrom = ~0ull; return; }
    if (st == OFF) { st = WAKE; ev = t + 1500 * US; wake++; return; }
    if (st == RX && (!ce || !prim())) { st = IDLE; rxFrom = ~0ull; }
    if (st == IDLE && ce) {
      if (prim()) { st = RX; rxFrom = t + 130 * US; ev = ~0ull; }
      else if (!tx.empty() && !(r[7] & 0x10)) { st = TXSET; ev = t + 130 * US; arc = 0; }
    }
  }
  Pkt make(u64 t) { Pkt p; memset(&p, 0, sizeof p); p.ch = r[5] & 127; p.rate = (u8)rate(); p.aw = (u8)aw(); p.crc = (u8)crc(); p.esb = r[1] != 0; p.from = this; p.t0 = t; return p; }
  static u64 air_t(const Pkt& p) { return (u64)(8 + p.aw * 8 + (p.esb ? 9 : 0) + p.n * 8 + p.crc * 8) * bitT(p.rate); }
  void at(u64 t) {                                                    // подія самого модуля
    switch (st) {
      case WAKE: st = IDLE; ev = ~0ull; go(t); break;
      case TXSET: {
        if (tx.empty()) { st = IDLE; ev = ~0ull; go(t); break; }
        cur = make(t); memcpy(cur.addr, ta, 5); cur.n = tx.front().n; memcpy(cur.d, tx.front().d, 32); cur.pid = tx.front().pid; cur.noack = tx.front().noack;
        cur.t1 = t + air_t(cur); air.send(cur); st = TXING; ev = cur.t1; break; }
      case TXING:
        air.deliver(cur);
        if (!(r[1] & 1) || cur.noack) { r[7] |= 0x20; if (!tx.empty()) tx.pop_front(); st = IDLE; ev = ~0ull; go(t); }
        else { st = ACKWAIT; rxFrom = t + 130 * US; ev = t + (u64)((r[4] >> 4) + 1) * 250 * US; }
        break;
      case ACKWAIT:
        if (arc < (r[4] & 15)) { arc++; if (tx.empty()) { st = IDLE; ev = ~0ull; go(t); break; } cur.t0 = t; cur.t1 = t + air_t(cur); air.send(cur); st = TXING; ev = cur.t1; }
        else { r[7] |= 0x10; st = IDLE; ev = ~0ull; loud = false; }
        break;
      case ACKSET: {
        cur = make(t); const u8* a = ackPipe == 0 ? a0 : a1; memcpy(cur.addr, a, 5); if (ackPipe >= 2) cur.addr[0] = r[0x0A + ackPipe]; cur.ack = true; cur.pid = 0;
        ackHad = false;
        if ((r[0x1D] & 2) && (r[0x1C] >> ackPipe & 1)) for (auto& p : tx) if (p.pipe == ackPipe) { cur.n = p.n; memcpy(cur.d, p.d, 32); ackHad = true; break; }
        cur.t1 = t + air_t(cur); air.send(cur); st = ACKTX; ev = cur.t1; break; }
      case ACKTX: if (!cur.bad) air.deliver(cur); st = IDLE; ev = ~0ull; go(t); break;
      default: ev = ~0ull;
    }
  }
  void receive(const Pkt& p, u64 t) {
    if (p.ack) {
      if (st != ACKWAIT || memcmp(p.addr, a0, p.aw)) return;
      r[7] |= 0x20; loud = true; if (!tx.empty()) tx.pop_front();
      if (p.n && rx.size() < 3) { Pl q; memset(&q, 0, sizeof q); q.n = p.n; q.pipe = 0; memcpy(q.d, p.d, 32); rx.push_back(q); r[7] |= 0x40; }
      st = IDLE; ev = ~0ull; rxFrom = ~0ull; go(t); return;
    }
    if (st != RX) return;
    int pipe = -1;
    for (int i = 0; i < 6; i++) { if (!(r[2] >> i & 1)) continue; u8 a[5]; memcpy(a, i == 0 ? a0 : a1, 5); if (i >= 2) a[0] = r[0x0A + i]; if (!memcmp(a, p.addr, p.aw)) { pipe = i; break; } }
    if (pipe < 0) return;
    const bool dpl = (r[0x1D] & 4) && (r[0x1C] >> pipe & 1);
    if (!dpl && p.n != r[0x11 + pipe]) return;                        // стала довжина: не збіглася — CRC не зійдеться
    u32 sum = p.n; for (int i = 0; i < p.n; i++) sum = sum * 31 + p.d[i];
    const bool aa = p.esb && (r[1] >> pipe & 1);
    const bool dup = aa && lastPid == p.pid && lastSum == sum && lastPipe == pipe;
    if (!dup) {
      if (rx.size() >= 3) return;                                     // черга повна — ні даних, ні підтвердження
      if (ackHad) { for (auto it = tx.begin(); it != tx.end(); ++it) if (it->pipe == lastPipe) { tx.erase(it); break; } r[7] |= 0x20; ackHad = false; }
      Pl q; memset(&q, 0, sizeof q); q.n = p.n; q.pipe = (u8)pipe; memcpy(q.d, p.d, 32); rx.push_back(q); r[7] |= 0x40; lastPid = p.pid; lastSum = sum; lastPipe = (u8)pipe; if (onRx) onRx(p, t);
    }
    if (aa && !p.noack) { st = ACKSET; ackPipe = (u8)pipe; ev = t + 130 * US; rxFrom = ~0ull; }
  }
  // ---- SPI
  void setCe(bool v, u64 t) { now = t; if (v == ce) return; ce = v; if (!ce && st == RX) { st = IDLE; rxFrom = ~0ull; } go(t); }
  void setCsn(bool v, u64 t) {
    now = t; if (v == csn) return; csn = v;
    if (!v) { bit = 0; idx = -1; in = 0; buf.clear(); out = status(); miso = out >> 7; }
    else {
      if (idx >= 0 && bit) { fprintf(stderr, "%s: CSN rises inside a byte\n", name); abort(); }
      if (idx >= 0) finish(t);
    }
  }
  void setMosi(bool v) { mosi = v; }
  void setSck(bool v, u64 t) {
    now = t; if (v == sck) return;
    const u64 w = t - lastSck; lastSck = t; if (!csn) { if (v) { if (w < minLo) minLo = w; } else if (w < minHi) minHi = w; }
    sck = v; if (csn) return;
    if (v) { in = (u8)(in << 1 | mosi); if (++bit == 8) { bit = 0; byte(in, t); } }
    else if (bit == 0) miso = out >> 7; else { miso = out >> (7 - bit) & 1; }
  }
  u8 rreg(int a, int i) {
    switch (a) { case 7: return status(); case 0x0A: return i < 5 ? a0[i] : 0; case 0x0B: return i < 5 ? a1[i] : 0; case 0x10: return i < 5 ? ta[i] : 0;
      case 0x17: return (u8)((rx.empty() ? 1 : 0) | (rx.size() >= 3 ? 2 : 0) | (tx.empty() ? 0x10 : 0) | (tx.size() >= 3 ? 0x20 : 0)); case 8: return (u8)arc; case 9: return loud; default: return r[a]; }
  }
  void byte(u8 v, u64) {
    spiBytes++;
    if (idx < 0) { cmd = v; idx = 0; } else { buf.push_back(v); idx++; }
    if (cmd < 0x20) out = rreg(cmd & 31, idx);
    else if (cmd == 0x61) out = !rx.empty() && idx < 32 ? rx.front().d[idx] : 0;
    else if (cmd == 0x60) out = rx.empty() ? 0 : rx.front().n;
    else out = 0;
  }
  void finish(u64 t) {
    if (cmd >= 0x20 && cmd < 0x40 && !buf.empty()) {
      const int a = cmd & 31;
      if (a != 7 && a != 0 && pwr() && st != IDLE && st != WAKE && st != OFF) cfgInRx++;
      if (a == 7) { const u8 o = r[7]; r[7] &= (u8)~(buf[0] & 0x70); if ((o & 0x10) && !(r[7] & 0x10)) go(t); }
      else if (a == 0x0A || a == 0x0B || a == 0x10) for (size_t i = 0; i < buf.size() && i < 5; i++) (a == 0x0A ? a0 : a == 0x0B ? a1 : ta)[i] = buf[i];
      else if (a == 0) { r[0] = buf[0]; go(t); }
      else if (a != 8 && a != 9 && a != 0x17) r[a] = buf[0];
    } else if (cmd == 0xA0 || cmd == 0xB0 || (cmd & 0xF8) == 0xA8) {
      if (tx.size() < 3 && !buf.empty()) { Pl q; memset(&q, 0, sizeof q); q.n = (u8)(buf.size() > 32 ? 32 : buf.size()); memcpy(q.d, buf.data(), q.n); q.noack = cmd == 0xB0; q.pipe = (cmd & 0xF8) == 0xA8 ? cmd & 7 : 9; if (q.pipe == 9) q.pid = ++pid & 3; tx.push_back(q); go(t); }
    } else if (cmd == 0x61) { if (!rx.empty()) { if (buf.size() < rx.front().n) { fprintf(stderr, "%s: payload read short %zu of %d\n", name, buf.size(), rx.front().n); abort(); } rx.pop_front(); } }
    else if (cmd == 0xE1) { if (st == ACKTX || st == ACKSET) { flushInAck++; if (st == ACKTX) cur.bad = true; } tx.clear(); ackHad = false; }
    else if (cmd == 0xE2) { if (st == ACKTX || st == ACKSET) { flushInAck++; cur.bad = true; } rx.clear(); }
  }
};
inline u64 Air::next() const { u64 e = ~0ull; for (auto* d : dev) if (d->ev < e) e = d->ev; return e; }
inline void Air::run(u64 t) { for (;;) { Nrf* b = nullptr; for (auto* d : dev) if (d->ev <= t && (!b || d->ev < b->ev)) b = d; if (!b) return; const u64 e = b->ev; b->ev = ~0ull; b->at(e); } }
inline void Air::send(Pkt p) {
  packets++;
  for (size_t i = 0; i < fly.size();) { if (fly[i].t1 <= p.t0) fly.erase(fly.begin() + (long)i); else i++; }
  for (auto& q : fly) if (q.ch == p.ch) { q.bad = true; p.bad = true; }
  fly.push_back(p);
}
inline void Air::deliver(const Pkt& p) {
  for (auto& q : fly) if (q.from == p.from && q.t0 == p.t0 && q.bad) { lost++; return; }
  if (rnd() < (p.ack && ackLoss >= 0 ? ackLoss : loss) || (drop && drop(p))) { lost++; return; }
  for (auto* d : dev) if (d != p.from && d->present && (d->r[5] & 127) == p.ch && d->rate() == p.rate && d->aw() == p.aw && d->crc() == p.crc && d->rxFrom <= p.t0) d->receive(p, p.t1);
}
