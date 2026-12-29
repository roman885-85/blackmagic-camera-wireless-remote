#include "fz.h"

#include <Arduino.h>
#include <stdarg.h>

#include "nrf24.h"

namespace fz {

static State s = {};
static uint8_t s_addr[5] = {0x42, 0x5A, 0x4F, 0x4F, 0x4D ^ 0x7F};
static uint8_t s_seq = 0, s_tail[2] = {0, 0}, s_stopLeft[2] = {0, 0}, s_goLeft[2] = {0, 0}, s_go[2][6], s_goN[2];   // усе — окремо для кожної осі
static bool s_going[2];                          // їде «у положення»: «стоп» має спинити й це
static bool s_turn = false, s_fresh = false;   // чия черга під час руху; швидкість щойно змінилась
static uint8_t s_setMask = 0, s_setTry = 0;    // налаштування, які ще не дійшли до блока
static uint16_t s_setVal[K_COUNT];
static uint32_t s_lastSend = 0;
static bool s_wantInfo = false;
static uint8_t s_rev = 0;
static nrf::Via s_via[2] = {{82, nrf::R1M, 1}, {10, nrf::R250K, 1}};   // 0 — свій канал блока, 1 — канал голови (прошивки 1–2)
static uint8_t s_p = 0, s_good = 0;            // на якому зараз питаємо; на якому блок відповідав востаннє
static bool s_head = false;                    // голова їде: без повторів — утрачене надішле наступний пакет

const State& state() { return s; }
static uint8_t xorN(const uint8_t* d, int n) { uint8_t x = 0; while (n-- > 0) x ^= *d++; return x; }
static uint16_t u16(const uint8_t* p) { return (uint16_t)(p[0] | p[1] << 8); }
static bool fw3() { return s.st.at && s.st.b[8] >= 3; }

void setAddr(const uint8_t a[5]) {
  uint8_t n[5];
  memcpy(n, a, 5); n[4] ^= 0x7F;
  if (memcmp(n, s_addr, 5)) { memcpy(s_addr, n, 5); s.present = false; s.st.at = 0; s.info.got = false; s.boot.on = false; }
}
void setRadio(uint8_t ch, uint8_t rate, uint8_t headCh, uint8_t headRate) { s_via[0].ch = ch; s_via[0].rate = rate; s_via[1].ch = headCh; s_via[1].rate = headRate; }
bool usable() { return s.present && !s.boot.on && !updating(); }
bool idle() { return s.v[0] == 0 && s.v[1] == 0; }

static void parse(const uint8_t* a, uint8_t n, uint32_t now) {
  if (n < 5 || xorN(a, n)) return;
  if (a[0] == 0xB4 && n == 11) {
    s.boot.on = false;
    memcpy(s.st.b, a, 11); s.st.at = now | 1;
    if (a[8] < 3) { s.info.got = false; s_wantInfo = false; }
    else if (!s.info.got || s.info.fw != a[8] || (a[9] & 0x20) != s_rev) { s_rev = a[9] & 0x20; s_wantInfo = true; }
  } else if (a[0] == 0xB8 && n == 32) {
    Info& i = s.info;
    i.fw = a[2]; i.res = a[3]; i.hw = a[4]; i.mode = a[5]; i.sm[0] = a[6]; i.sm[1] = a[7];
    i.vmax[0] = u16(a + 8); i.vmax[1] = u16(a + 10); i.accel = u16(a + 12); i.cs[0] = a[14]; i.cs[1] = a[15];
    i.span[0] = u16(a + 16); i.span[1] = u16(a + 18); i.lang = a[20];
    memcpy(i.ver, a + 21, 9); i.ver[9] = 0; i.drv = a[30];
    for (char* c = i.ver; *c; c++) if (*c < 32 || *c > 126 || *c == '"' || *c == '\\') *c = '_';
    if (!i.got) note(i.mode == 1 ? "FZ-1: focus only" : i.mode == 2 ? "FZ-1: zoom only" : "FZ-1: focus and zoom");
    i.got = true; i.at = now; s_wantInfo = false;
  } else if (a[0] == 0xB7 && n == 9) {
    if (!s.boot.on) { note("FZ-1 is in the update mode"); s.info.got = false; }
    s.boot = {true, a[1], a[2], a[3], a[4], a[5], a[6], a[7], now};
  }
}
static bool raw(const uint8_t* pk, uint8_t n) {
  uint8_t ack[32], al = 0;
  nrf::Via& via = s_via[s_p];
  via.retries = s_head || !s.present ? 0 : updating() ? 3 : 1;
  const nrf::Tx r = nrf::sendDpl(s_addr, pk, n, ack, al, via);
  const uint32_t now = millis();
  s_lastSend = now;
  if (r != nrf::Tx::Ok) {
    s.noack++;
    if (s.present && now - s.seenAt > 3000) { s.present = false; s.info.got = false; s.boot.on = false; s.st.at = 0; note("FZ-1 lost"); }
    if (!s.present || now - s.seenAt > 400) s_p = s_head ? s_good : (uint8_t)(s_p ^ 1);   // мовчить — шукати на обох каналах
    return false;
  }
  s.ok++; s.seenAt = now; s_good = s_p;
  if (!s.present) { s.present = true; s.foundAt = now; s_wantInfo = false; note("FZ-1 found"); }
  if (al) parse(ack, al, now);
  return true;
}
static bool send(uint8_t cmd, const uint8_t* args = nullptr, uint8_t n = 0) {
  uint8_t pk[16] = {0xB3, ++s_seq, cmd};
  if (n) memcpy(pk + 3, args, n);
  pk[3 + n] = xorN(pk, 3 + n);
  return raw(pk, (uint8_t)(4 + n));
}

// ---- рух
static uint8_t mask() { return (uint8_t)((s.v[0] != 0 || s_tail[0] ? 1 : 0) | (s.v[1] != 0 || s_tail[1] ? 2 : 0)); }
static void move() {
  const uint8_t m = mask();
  if (!m) return;
  if (fw3()) {
    uint8_t a[5];
    for (int i = 0; i < 2; i++) { const int16_t x = (int16_t)lroundf(s.v[i] * 10000); a[2 * i] = (uint8_t)x; a[2 * i + 1] = (uint8_t)(x >> 8); }
    a[4] = m;
    send(5, a, 5);
  } else {                                       // прошивки 1–2: цілі відсотки, найменша швидкість — 1 %
    uint8_t a[3] = {0, 0, m};
    for (int i = 0; i < 2; i++) { int x = (int)lroundf(s.v[i] * 100); if (!x && s.v[i] != 0) x = s.v[i] > 0 ? 1 : -1; a[i] = (uint8_t)(int8_t)x; }
    send(1, a, 3);
  }
  for (int i = 0; i < 2; i++) if (s.v[i] == 0 && s_tail[i]) s_tail[i]--;
  s_fresh = false;
}
void speed(int ax, float v) {
  v = fabsf(v) >= 0.0001f ? constrain(v, -1.0f, 1.0f) : 0.0f;
  if (v == 0 && s.v[ax] != 0) s_tail[ax] = 5;    // кілька «нулів» після відпускання: один міг не дійти
  if (v != 0) { s_tail[ax] = s_goLeft[ax] = s_stopLeft[ax] = 0; s_going[ax] = false; }
  if (v != s.v[ax]) s_fresh = true;
  s.v[ax] = v;
}
void stop() { for (int i = 0; i < 2; i++) { s.v[i] = 0; s_tail[i] = s_goLeft[i] = 0; s_going[i] = false; s_stopLeft[i] = 3; } }
// Відпустили або «стоп» для однієї осі: рух зі швидкістю і рух «у положення» гальмують за плавністю блока. Удруге те саме
// нічого не робить: повтор «стоп» від клієнта не має обривати плавну зупинку.
void rest(int ax) {
  if (s.v[ax] == 0 && !s_going[ax]) return;
  s.v[ax] = 0; s_goLeft[ax] = 0; s_going[ax] = false; s_tail[ax] = 5; s_fresh = true;
}
static void sendStop() {                         // лише осі, яким після «стоп» ще нічого не наказали
  uint8_t m = 0;
  for (int i = 0; i < 2; i++) if (s_stopLeft[i]) { m |= (uint8_t)(1 << i); s_stopLeft[i]--; }
  send(2, &m, 1);
}
static void sendGo(int ax) { if (send(s_goN[ax] == 4 ? 3 : 6, s_go[ax], s_goN[ax])) s_goLeft[ax] = 0; else s_goLeft[ax]--; }
const char* go(int ax, float pos, float sp, int smooth) {
  if (!usable()) return "no_unit";
  if (ax < 0 || ax > 1) return "axis";
  if (s.st.at && (s.st.b[9] & (ax ? 8 : 4))) return "axis_off";       // режим роботи: ця вісь вимкнена
  if (s.st.at && !(s.st.b[2] & (ax ? 2 : 1))) return "no_limits";     // межі ще не задані на блоці
  const uint16_t p = (uint16_t)lroundf(constrain(pos, 0.0f, 1.0f) * 10000);
  s.v[ax] = 0; s_tail[ax] = s_stopLeft[ax] = 0;
  uint8_t* g = s_go[ax];
  g[0] = (uint8_t)ax; g[1] = (uint8_t)p; g[2] = (uint8_t)(p >> 8);
  if (fw3()) {
    const uint16_t q = (uint16_t)constrain(lroundf(sp * 10000), 1, 10000);
    g[3] = (uint8_t)q; g[4] = (uint8_t)(q >> 8); g[5] = smooth >= 0 && smooth <= 10 ? (uint8_t)smooth : 255; s_goN[ax] = 6;
  } else { g[3] = (uint8_t)constrain(lroundf(sp * 100), 1, 100); s_goN[ax] = 4; }
  s_goLeft[ax] = 5; s_going[ax] = true; s_fresh = true;
  return "";
}
const char* set(uint8_t key, uint16_t val) {
  if (key >= K_COUNT) return "key";
  if (!usable()) return "no_unit";
  if (!fw3()) return "old_fw";
  s_setVal[key] = val; s_setMask |= (uint8_t)(1 << key); s_setTry = 10;
  return "";
}
static void sendSet() {
  uint8_t k = 0;
  while (!(s_setMask >> k & 1)) k++;
  const uint8_t a[3] = {k, (uint8_t)s_setVal[k], (uint8_t)(s_setVal[k] >> 8)};
  if (send(7, a, 3)) { s_setMask &= (uint8_t)~(1 << k); s_wantInfo = true; s_setTry = 10; }
  else if (!s_setTry || !--s_setTry) s_setMask = 0;
}

// ---- оновлення. Блок у завантажувачі приймає сторінки по 1 КБ: 35 шматків, команда «записати» з CRC-16, відповідь — із
// наступним пакетом. Сторінка 0 (заголовок програми) — остання: обірвалося — блок лишається в завантажувачі, і міст починає
// знову сам, щойно його почує (task → heal).
static struct {
  Phase ph; const char* err; Image img;
  uint8_t pages, order, idx, bad, runs, seq;     // order — котра за рахунком сторінка: 1, 2, …, остання — 0
  bool sent; uint16_t crc; uint32_t t0, sentAt;
} u = {};
static uint8_t s_heals = 0;
static const uint16_t APP_MAX = 0x7400 - 0x0C00;
static const uint8_t CHUNKS = 35, CHUNK = 30;

static uint16_t crc16(uint16_t c, const uint8_t* d, int n) {
  while (n-- > 0) { c ^= *d++; for (int i = 0; i < 8; i++) c = c & 1 ? (uint16_t)(c >> 1 ^ 0x8408) : (uint16_t)(c >> 1); }
  return c;
}
static void clean(char* c) { for (; *c; c++) if (*c < 32 || *c > 126 || *c == '"' || *c == '\\') *c = '_'; }
Image imageCheck() {
  Image m = {};
  uint8_t h[32], b[64];
  m.err = "image";
  if (!imgRead(0, h, 32) || memcmp(h, "FZ1A", 4)) return m;
  m.crc = u16(h + 4); m.size = u16(h + 6); m.hw = h[9]; m.api = h[10]; m.fw = h[11];
  memcpy(m.ver, h + 12, 12); memcpy(m.date, h + 24, 8);
  clean(m.ver); clean(m.date);
  if (m.size < 256 || m.size > APP_MAX) return m;
  uint16_t c = 0xFFFF;
  for (uint32_t p = 6; p < m.size;) {
    const int n = (int)min<uint32_t>(sizeof b, m.size - p);
    if (!imgRead(p, b, n)) return m;
    c = crc16(c, b, n); p += n;
  }
  if (c != m.crc) return m;
  m.ok = true; m.err = "";
  return m;
}
bool updating() { return u.ph != U_IDLE && u.ph != U_DONE && u.ph != U_FAIL; }
Phase updPhase() { return u.ph; }
const char* updErr() { return u.err ? u.err : ""; }
int updPct() {
  if (u.ph == U_DONE) return 100;
  if (u.ph == U_END || u.ph == U_START) return 99;
  if (u.ph < U_BEGIN || u.ph > U_PAGE || !u.pages) return 0;
  return min(98, ((int)u.order * CHUNKS + u.idx) * 98 / (u.pages * CHUNKS));
}
static void phase(Phase p, uint32_t now) { u.ph = p; u.t0 = now; u.sent = false; }
static void fail(const char* e) { u.ph = U_FAIL; u.err = e; note("FZ-1 update failed"); }
const char* updStart() {
  if (updating()) return "busy";
  if (!s.present) return "no_unit";
  if (!s.boot.on && !(s.st.at && (s.st.b[9] & 0x10))) return s.st.at ? "old_fw" : "no_unit";
  const Image m = imageCheck();
  if (!m.ok) return m.err;
  stop(); s_stopLeft[0] = s_stopLeft[1] = 0; s_setMask = 0;
  u.img = m; u.pages = (uint8_t)((m.size + 1023) / 1024); u.err = ""; u.runs = 0;
  phase(U_WAIT, millis());
  note("FZ-1 update started");
  return "";
}
void updCancel() { if (u.ph == U_WAIT) { u.ph = U_IDLE; note("FZ-1 update cancelled"); } }   // далі — лише до кінця

static bool boot(uint8_t cmd, const uint8_t* args = nullptr, uint8_t n = 0) {
  uint8_t pk[12] = {0xB5, ++s_seq, cmd};
  if (n) memcpy(pk + 3, args, n);
  pk[3 + n] = xorN(pk, 3 + n);
  return raw(pk, (uint8_t)(4 + n));
}
// Команда завантажувачу: true — уже є відповідь на неї (або на пізніший опит: черга в блоці не змінює порядку).
static bool reply(uint32_t now, uint8_t cmd, const uint8_t* args = nullptr, uint8_t n = 0) {
  if (u.sent && s.boot.on && (int8_t)(s.boot.seq - u.seq) >= 0) return true;
  if (!u.sent || now - u.sentAt > 1500) {          // ще не дійшла або блок мовчить — (знову) надіслати
    if (boot(cmd, args, n)) { u.sent = true; u.seq = s_seq; u.sentAt = now; }
  } else if (now - s_lastSend >= 4) boot(4);
  return false;
}
static uint8_t pageNo() { return (uint8_t)(u.order + 1 == u.pages ? 0 : u.order + 1); }
static void readPage(uint8_t page, uint16_t off, uint8_t* d, int n) {   // за кінцем образу — 0xFF, як у стертому флеші
  memset(d, 0xFF, n);
  const uint32_t a = page * 1024u + off;
  if (a < u.img.size) imgRead(a, d, min<uint32_t>(n, u.img.size - a));
}
static void again(uint32_t now) {                  // від початку: блок перезапустився або образ у ньому не зійшовся
  if (++u.runs > 20) { fail("radio"); return; }
  phase(U_BEGIN, now);
}
static void updStep(uint32_t now) {
  if (u.ph != U_WAIT && u.ph != U_START && now - s.seenAt > 3000) { phase(U_WAIT, now); return; }   // блок зник — чекати його
  switch (u.ph) {
    case U_WAIT:                                   // блок працює — попросити перейти в завантажувач; мовчить — чекати
      if (now - u.t0 > 60000) { fail("no_answer"); return; }
      if (now - s_lastSend < (now - s.seenAt < 1000 ? 20u : 150u)) return;
      if (s.boot.on) { if (boot(4) && s.boot.on && (uint8_t)(s_seq - s.boot.seq) <= 3) again(now); }
      else send(9, (const uint8_t*)"FZU", 3);      // завантажувач на 0xB3 відповідає станом
      return;
    case U_BEGIN: {
      const uint8_t a[3] = {u.img.hw, u.img.api, u.pages};
      if (!reply(now, 1, a, 3)) return;
      if (s.boot.err == 1) { fail("hw"); return; }
      if (s.boot.state != 1 || s.boot.err) { again(now); return; }
      u.order = u.idx = u.bad = 0; phase(U_DATA, now);
      return; }
    case U_DATA: {
      uint8_t pk[32] = {0xB6, u.idx};
      const int n = u.idx + 1 == CHUNKS ? 1024 - (CHUNKS - 1) * CHUNK : CHUNK;
      readPage(pageNo(), (uint16_t)(u.idx * CHUNK), pk + 2, n);
      if (raw(pk, (uint8_t)(2 + n)) && ++u.idx == CHUNKS) {
        uint8_t b[64]; u.crc = 0xFFFF;
        for (int o = 0; o < 1024; o += 64) { readPage(pageNo(), (uint16_t)o, b, 64); u.crc = crc16(u.crc, b, 64); }
        phase(U_PAGE, now);
      }
      return; }
    case U_PAGE: {
      const uint8_t p = pageNo(), a[3] = {p, (uint8_t)u.crc, (uint8_t)(u.crc >> 8)};
      if (!reply(now, 2, a, 3)) return;
      if (s.boot.state != 1 || s.boot.err == 3) { again(now); return; }
      if (s.boot.err || s.boot.last != p) {        // не зійшлося чи не записалось — ту саму сторінку ще раз
        if (++u.bad > 5) { fail(s.boot.err == 4 ? "flash" : "radio"); return; }
        u.idx = 0; phase(U_DATA, now); return;
      }
      u.idx = u.bad = 0;
      if (++u.order == u.pages) phase(U_END, now); else phase(U_DATA, now);
      return; }
    case U_END:
      if (!s.boot.on) { phase(U_START, now); return; }   // уже запустився
      if (!reply(now, 3)) return;
      if (s.boot.state == 3) { phase(U_START, now); return; }
      again(now);
      return;
    case U_START:                                  // програма має відповісти сама — і саме та
      if (now - u.t0 > 15000) { fail("no_answer"); return; }
      if (now - u.t0 < 300 || now - s_lastSend < 60) return;
      if (s.boot.on && now - s.boot.at < 200 && now - u.t0 > 1500) { fail("no_start"); return; }
      if (send(8) && s.info.got && s.info.at - u.t0 < 15000) {
        if (s.info.fw != u.img.fw || strncmp(s.info.ver, u.img.ver, 9)) { fail("version"); return; }
        u.ph = U_DONE; s_heals = 0; note("FZ-1 update done");
      }
      return;
    default: return;
  }
}

// ---- щопроходу задачі ptz: рух кожні 20 мс, «стоп», точка, налаштування, опит стану
void task(uint32_t now, bool headMoving, bool listening) {
  s_head = headMoving;
  if (updating()) { updStep(now); return; }
  if (now - s_lastSend < (s_fresh ? 4u : 20u)) return;   // нова команда — одразу
  if (s.boot.on) {                                 // завантажувач без справної програми: образ є — полагодити самому
    if (listening || now - s_lastSend < 250) return;
    boot(4);
    if (s.boot.on && s.boot.state < 2 && s_heals < 3) { s_heals++; if (!*updStart()) note("FZ-1 has no program: sending the stored one"); }
    return;
  }
  // Поки ручку тримають — рух іде безперервно; решта (друга вісь «у точку», «стоп», налаштування) — через один пакет.
  const bool stops = s_stopLeft[0] || s_stopLeft[1], goes = s_goLeft[0] || s_goLeft[1], run = mask() != 0;
  if (run) {
    s_turn = (stops || goes || s_setMask || s_wantInfo) && !s_turn;
    if (!s_turn) {                                 // на каналі голови пакет довший (250 кбіт/с): поки вона їде — вдвічі рідше
      if (headMoving && s_p && !s_fresh && now - s_lastSend < 40) return;
      move();
      return;
    }
  }
  s_fresh = false;
  if (stops) sendStop();
  else if (goes) sendGo(s_goLeft[0] ? 0 : 1);
  else if (s_setMask) sendSet();
  else if (run) send(8);
  else if (!listening) {
    if (!s.present && headMoving) s_p = 0;         // шукати на каналі голови, поки вона їде, — задовго
    const bool miss = s.present && now - s.seenAt > 270;      // останнє опитування лишилось без відповіді — перепитати одразу, не чекаючи
    const uint32_t gap = !s.present ? (headMoving ? 1000 : 250) : headMoving && s_p ? (now - s.seenAt > 1100 ? 200 : 1000) : s_wantInfo ? 30 : miss ? (headMoving ? 60 : 30) : 250;
    if (now - s_lastSend < gap) return;
    send(s_wantInfo ? 8 : 4);
  }
}

// ---- стан для /api/ptz
int json(char* o, int cap) {
  int k = 0;
  struct Add {                                 // дописати за зразком; не вміщується — далі нічого
    char* out; int cap; int& n;
    void operator()(const char* fmt, ...) const {
      if (n >= cap) return;
      va_list v; va_start(v, fmt); n += vsnprintf(out + n, cap - n, fmt, v); va_end(v);
    }
  } add{o, cap, k};
  const uint32_t now = millis();
  static const char* B[2] = {"false", "true"};
  add("{\"present\":%s,\"ok\":%lu,\"noack\":%lu,\"apart\":true,\"v\":[%.4f,%.4f]", B[s.present], (unsigned long)s.ok, (unsigned long)s.noack, s.v[0], s.v[1]);
  if (s.st.at) {
    const uint8_t* t = s.st.b;
    const uint8_t f = t[2], g = t[9];
    add(",\"age\":%lu", (unsigned long)(now - s.st.at));
    for (int a = 0; a < 2; a++) {
      const uint16_t p = u16(t + 3 + 2 * a);
      if (p > 10000) add(",\"%s\":null", a ? "focus" : "zoom"); else add(",\"%s\":%.4f", a ? "focus" : "zoom", p / 10000.0);
    }
    add(",\"moving\":[%s,%s],\"drv\":[%s,%s],\"vin\":%.1f,\"vinOk\":%s,\"local\":%s", B[f >> 2 & 1], B[f >> 3 & 1], B[f >> 4 & 1], B[f >> 5 & 1], t[7] / 10.0, B[f >> 6 & 1], B[f >> 7]);
    add(",\"trusted\":%s,\"locked\":%s,\"axes\":[%s,%s],\"canUpdate\":%s,\"fw\":%d", B[!(g & 1)], B[g >> 1 & 1], B[!(g & 4)], B[!(g & 8)], B[g >> 4 & 1], t[8]);
  }
  if (s.info.got) {
    const Info& i = s.info;
    add(",\"info\":{\"ver\":\"%s\",\"fw\":%d,\"res\":%d,\"hw\":%d,\"mode\":%d,\"smooth\":[%d,%d],\"vmax\":[%d,%d],\"accel\":%d", i.ver, i.fw, i.res, i.hw, i.mode, i.sm[0], i.sm[1], i.vmax[0], i.vmax[1], i.accel);
    add(",\"current\":[%d,%d],\"span\":[%d,%d],\"lang\":%d}", i.cs[0], i.cs[1], i.span[0], i.span[1], i.lang);
  }
  if (s.present) add(",\"link\":{\"ch\":%d,\"rate\":\"%s\"}", s_via[s_good].ch, s_via[s_good].rate == nrf::R250K ? "250k" : s_via[s_good].rate == nrf::R2M ? "2M" : "1M");
  if (s.boot.on) add(",\"boot\":{\"state\":%d,\"why\":%d,\"res\":%d,\"hw\":%d}", s.boot.state, s.boot.why, s.boot.res, s.boot.hw);
  static const char* P[] = {"idle", "wait", "send", "send", "send", "start", "start", "done", "fail"};
  add(",\"upd\":{\"phase\":\"%s\",\"pct\":%d,\"err\":\"%s\",\"ver\":\"%s\"}}", P[u.ph], updPct(), updErr(), u.img.ver);
  return k < cap ? k : cap - 1;
}

}  // namespace fz
