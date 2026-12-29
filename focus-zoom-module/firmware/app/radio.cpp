// Радіо nRF24L01+ / Si24R1 — приймач команд моста. Сам модуль налаштовує й обмінює резидент (r_nrf*): той самий код
// приймає і прошивку. Опис пакетів — у мосту, src/fz.h; коротко:
//   труба 1 (v1, модуль зуму): [B2, 1 — зум / 0 — стоп, швидкість i8 %, номер, XOR]
//   труба 2 (v2, адреса з останнім байтом ^ 7F, довжина змінна): [B3, номер, команда, …, XOR]; відповідь — у підтвердженні.
#include "app.h"

#include <stddef.h>
#include <util/delay.h>

bool g_radio = false, g_link = false;
uint32_t g_rxN = 0;
uint16_t g_rxBad = 0;
uint8_t g_rxProto = 0;
static uint8_t s_seq = 0;
static bool s_info = false;                               // наступна відповідь — про прошивку й налаштування
static uint16_t s_rxAt = 0, s_ackAt = 0, s_pollAt = 0;
static uint8_t s_loud = 0;                                // 0x40 — останній пакет був сильний (понад −64 дБм)

// ---- Перевірка радіо на прохання моста (команда 10). Усе тимчасове: у налаштуваннях нічого не міняється, і блок вертається сам.
//   0, канал, швидкість | потужність << 4, секунди — слухати там; назад — минув час, міст мовчить 1,5 с або канал > 125 («досить»)
//   1, потужність, десяті секунди, 0               — слати оголошення Bluetooth LE: їхню силу в дБм виміряє ESP32 моста
// Потужність 0..4: 3 — 4 дБм, 4 — повна, 7 дБм.
enum : uint8_t { J_NONE, J_GO, J_CALL, J_TUNED, J_BEACON };
static uint8_t s_job = J_NONE, s_ch = 0, s_jA, s_jB, s_jC;
static uint16_t s_jobAt;
static const uint8_t BLE[3][18] PROGMEM = {               // канал nRF24 і готовий пакет: Bluetooth 37, 38, 39 (міст: src/ble_beacon.h)
  {2, 0xF3, 0x7B, 0xAA, 0x85, 0x30, 0xBF, 0x04, 0x6E, 0x0E, 0x73, 0x77, 0xED, 0xE9, 0x4A, 0x20, 0xB0, 0x82},
  {26, 0x29, 0x93, 0x62, 0x04, 0x16, 0x21, 0xE5, 0x92, 0x78, 0x5A, 0x0A, 0xBD, 0x5E, 0x16, 0x8E, 0xCA, 0x77},
  {80, 0xBA, 0xDC, 0x12, 0xFA, 0x2D, 0x35, 0x5B, 0x3A, 0x23, 0x94, 0x5C, 0xDD, 0x84, 0x7E, 0x45, 0x66, 0xD1}};

static uint8_t reg(uint8_t r) { uint8_t v; r_nrf(N_RREG | r, &v, 1); return v; }
static void wreg(uint8_t r, uint8_t v) { r_nrf(N_WREG | r, &v, 1); }
static uint8_t xorN(const uint8_t* d, uint8_t n) { uint8_t x = 0; while (n--) x ^= *d++; return x; }
static uint8_t* put16(uint8_t* p, uint16_t v) { *p++ = (uint8_t)v; *p++ = (uint8_t)(v >> 8); return p; }

uint8_t radioStatus(uint8_t* s) {
  uint8_t f = g_vinOk ? 0x40 : 0, g = (uint8_t)((g_trust ? 0 : 1) | (cfg.lock ? 2 : 0) | 0x10 | g_rev | s_loud);
  s[0] = 0xB4; s[1] = s_seq;
  uint8_t* p = s + 3;
  for (uint8_t i = 0; i < 2; i++) {
    const bool on = axOn(i);
    if (on && cfg.ax[i].cal) f |= (uint8_t)(1 << i);
    if (motionMoving(i)) f |= (uint8_t)(4 << i);
    if (g_tmcOk >> i & 1) f |= (uint8_t)(0x10 << i);
    if (motionLocal(i)) f |= 0x80;
    if (!on) g |= (uint8_t)(4 << i);
    p = put16(p, on ? motionPos10k(i) : 0xFFFF);
  }
  s[2] = f;
  s[7] = (uint8_t)(g_mv > 25500 ? 255 : g_mv / 100);
  s[8] = FZ_FW; s[9] = g;
  s[10] = xorN(s, 10);
  return 11;
}

uint8_t radioInfo(uint8_t* s) {
  s[0] = 0xB8; s[1] = s_seq; s[2] = FZ_FW; s[3] = pgm_read_byte(0x7D); s[4] = HW_ID; s[5] = cfg.mode;   // 0x7D — версія резидента
  s[6] = smooth(AX_Z); s[7] = smooth(AX_F);
  uint8_t* p = put16(put16(put16(s + 8, cfg.ax[AX_Z].vmax), cfg.ax[AX_F].vmax), cfg.accel);
  *p++ = cfg.ax[AX_Z].cs; *p++ = cfg.ax[AX_F].cs;
  for (uint8_t i = 0; i < 2; i++) {                       // хід між межами, повних кроків
    const uint32_t w = cfg.ax[i].cal ? (uint32_t)(cfg.ax[i].hi - cfg.ax[i].lo) / USTEP : 0;
    p = put16(p, w > 65535 ? 65535 : (uint16_t)w);
  }
  *p++ = cfg.lang;
  memcpy_P(p, (const void*)(APP_BASE + 12), 9);           // Hdr.ver
  s[30] = (uint8_t)(g_tmcOk | cfg.ax[AX_Z].inv << 4 | cfg.ax[AX_F].inv << 5 | 0xC0);   // драйвери, реверс зуму / фокуса, «перевірку радіо умію», «реверс умію»
  s[31] = xorN(s, 31);
  return 32;
}

static void loadAck() {
  uint8_t s[32];
  const uint8_t n = s_info ? radioInfo(s) : radioStatus(s);
  s_info = false;
  r_nrf(N_ACKPL | 2, s, n);
  s_ackAt = now16();
}

static void setKey(uint8_t k, uint16_t v) {               // налаштування з програми — ті самі пункти меню, ті самі межі
  static const uint8_t KEY[] PROGMEM = {I_MODE, I_SM_Z, I_SM_F, I_VMAX_Z, I_VMAX_F, I_ACCEL, I_LANG, I_INV_Z, I_INV_F};
  if (k >= sizeof KEY) return;
  const uint8_t it = pgm_read_byte(&KEY[k]);
  int16_t lo, hi, st;
  rangeOf(it, lo, hi, st);
  const int16_t x = v > (uint16_t)hi ? hi : v < (uint16_t)lo ? lo : (int16_t)v;
  if (x != getVal(it)) { setVal(it, x); changed(); }
}

void radioPacket(uint8_t pipe, const uint8_t* d, uint8_t n) {
  if (n < 4 || xorN(d, n) || (pipe == 1 ? n != 5 || d[0] != 0xB2 : pipe != 2 || d[0] != 0xB3)) { g_rxBad++; return; }
  g_rxN++; g_rxProto = pipe; g_link = true; s_rxAt = now16();
  if (pipe == 1) { motionSpeed(AX_Z, d[1] == 1 ? (int16_t)((int8_t)d[2] * 100) : 0, SRC_RADIO); return; }
  s_seq = d[1];
  const int16_t* w = (const int16_t*)(d + 3);
  switch (d[2]) {
    case 1:                                               // MOVE: цілі відсотки (мости до 2.2.12)
      if (n != 7) break;
      for (uint8_t i = 0; i < 2; i++) if (d[5] >> i & 1) motionSpeed(i, (int16_t)((int8_t)d[3 + i] * 100), SRC_RADIO);
      break;
    case 5:                                               // MOVE16: соті відсотка
      if (n != 9) break;
      for (uint8_t i = 0; i < 2; i++) if (d[7] >> i & 1) motionSpeed(i, w[i] > 10000 ? 10000 : w[i] < -10000 ? -10000 : w[i], SRC_RADIO);
      break;
    case 2:                                               // STOP: швидко; ручку не перебивати
      if (n != 5 || cfg.lock) break;
      for (uint8_t i = 0; i < 2; i++) if (d[3] >> i & 1 && !motionLocal(i)) motionStop(i);
      break;
    case 3: case 6: {                                     // GOTO: [вісь, місце, швидкість %]; GOTO16: […, швидкість 0,01 %, плавність]
      if (n != (d[2] == 3 ? 8 : 10) || d[3] > 1) break;
      const uint16_t pos = (uint16_t)(d[4] | d[5] << 8);
      motionGoto(d[3], pos, d[2] == 3 ? (uint16_t)(d[6] * 100) : (uint16_t)(d[6] | d[7] << 8), d[2] == 3 ? SM_OWN : d[8], SRC_RADIO);
      break;
    }
    case 7: if (n == 7) setKey(d[3], (uint16_t)(d[4] | d[5] << 8)); break;
    case 8: s_info = true; break;
    case 9: if (n == 7 && d[3] == 'F' && d[4] == 'Z' && d[5] == 'U') enterLoader(1); break;
    case 10:                                              // перевірка радіо — лише поки мотори стоять
      if (n != 8 || d[3] > 1 || motionMoving(AX_Z) || motionMoving(AX_F)) break;
      s_job = d[3] ? J_CALL : J_GO; s_jA = d[4]; s_jB = d[5]; s_jC = d[6];
      break;
  }                                                       // 4 — POLL і невідомі: лише відповідь
}

static bool tune(uint8_t ch, uint8_t rate, uint8_t pwr) {
  uint8_t t[offsetof(Cfg, clean) - offsetof(Cfg, ch)];    // резидент бере з налаштувань лише поля від каналу до адреси
  memcpy(t, &cfg.ch, sizeof t);
  t[0] = s_ch = ch; t[1] = rate; t[2] = pwr > 3 ? 3 : pwr;
  g_radio = r_nrf_begin((const Cfg*)((uint16_t)t - offsetof(Cfg, ch)));
  if (g_radio) {
    // Si24R1 (він у наших модулях) має третій розряд потужності — молодший біт RF_SETUP: 111 — 7 дБм, 110 — лише 4 (так само міст,
    // src/nrf24.cpp). nRF24L01+ цього біта не помічає.
    if (pwr > 3) wreg(NR_RF_SETUP, (uint8_t)(reg(NR_RF_SETUP) | 1));
    loadAck();
  }
  return g_radio;
}
bool radioBegin() { s_job = J_NONE; return tune(cfg.ch, cfg.rate, cfg.pwr == 3 ? 4 : cfg.pwr); }

static void ce(bool on) { if (on) PORTB |= _BV(1); else PORTB &= (uint8_t)~_BV(1); }
static void beaconOn() {                                  // передавач: адреса 4 байти, без CRC і підтверджень, 1 Мбіт/с
  static const uint8_t SET[] PROGMEM = {NR_CONFIG, 0, NR_EN_AA, 0, NR_DYNPD, 0, NR_FEATURE, 0, NR_SETUP_AW, 2};
  ce(false);
  for (uint8_t i = 0; i < sizeof SET; i += 2) wreg(pgm_read_byte(&SET[i]), pgm_read_byte(&SET[i + 1]));
  wreg(NR_RF_SETUP, s_jA > 3 ? 7 : (uint8_t)(s_jA << 1));
  uint8_t a[4] = {0x71, 0x91, 0x7D, 0x6B};                // адреса доступу Bluetooth LE — 0x8E89BED6
  r_nrf(N_WREG | 0x10, a, 4);                             // TX_ADDR
  r_nrf(N_FLUSHTX, nullptr, 0);
  wreg(NR_CONFIG, 2);
  s_job = J_BEACON;
}
static void beacon() {                                    // кожні 2 мс — по черзі на трьох каналах
  static uint8_t k = 0;
  if (!past(s_jobAt, 4)) return;                          // запуск генератора модуля
  uint8_t p[18];
  memcpy_P(p, BLE[k], sizeof p);
  k = k == 2 ? 0 : (uint8_t)(k + 1);
  wreg(NR_STATUS, 0x70); wreg(NR_RF_CH, p[0]);
  r_nrf(0xA0, p + 1, 17);
  ce(true); _delay_us(20); ce(false);
}
static bool job() {                                       // true — приймач зараз не слухає
  if (s_job == J_BEACON) {
    if (past(s_jobAt, (uint16_t)(s_jB * 100))) radioBegin(); else beacon();
    return true;
  }
  if (s_job == J_TUNED) {
    if (past(s_rxAt, 1500) || past(s_jobAt, (uint16_t)(s_jC * 1000u))) radioBegin();
  } else if (past(s_rxAt, 20)) {                          // міст ще міг повторювати: підтвердження до нього не дійшло
    s_jobAt = now16();
    if (s_job == J_CALL) beaconOn();
    else if (s_jA > 125) radioBegin();
    else { tune(s_jA, s_jB & 3, s_jB >> 4); s_job = J_TUNED; }
  }
  return s_job == J_BEACON;
}

// Модуль питаємо раз на 2 мс, а не щопроходу: кожне звертання по SPI — завада приймачу, і між ними він має слухати в тиші.
// Нічого не губиться: пакети йдуть щонайменше за 4 мс один від одного, а черга модуля вміщує три.
void radioPoll() {
  if (g_link && past(s_rxAt, 1000)) g_link = false;
  if (!g_radio || !past(s_pollAt, 2)) return;
  s_pollAt = now16();
  if (s_job && job()) return;
  for (uint8_t k = 0; k < 4; k++) {
    const uint8_t st = r_nrf(N_NOP, nullptr, 0), pipe = st >> 1 & 7;
    if (pipe == 7) { if (st & NR_RX_DR) wreg(NR_STATUS, NR_RX_DR); break; }   // черга порожня
    uint8_t d[32], n = 5;
    if (pipe == 2) {
      r_nrf(N_RXWID, &n, 1);
      if (!n || n > 32) { r_nrf(N_FLUSHRX, nullptr, 0); wreg(NR_STATUS, NR_RX_DR); break; }
    }
    r_nrf(N_RXPL, d, n);
    wreg(NR_STATUS, NR_RX_DR);
    s_loud = reg(0x09) & 1 ? 0x40 : 0;                    // RPD
    radioPacket(pipe, d, n);
    if (pipe == 2 && reg(NR_FIFO) & 0x10) loadAck();      // відповідь пішла з підтвердженням — покласти свіжу
  }
  // міст давно не питав — замінити відповідь: перше ж опитування має дістати нинішній стан
  if (past(s_ackAt, 400) && past(s_rxAt, 150)) { r_nrf(N_FLUSHTX, nullptr, 0); loadAck(); }
}

void radioCheck() {                                       // модуль могли під’єднати пізніше; завада могла збити регістри
  if (s_job == J_BEACON && g_radio) return;
  if (!g_radio || reg(NR_CONFIG) != NR_CONFIG_RX || reg(NR_RF_CH) != (s_ch & 0x7F) || reg(NR_DYNPD) != 4) radioBegin();
}

void radioDump() {
  say(PSTR("nrf present=")); sayNum(g_radio);
  if (g_radio) {
    static const uint8_t R[] PROGMEM = {NR_CONFIG, NR_EN_AA, NR_EN_RXADDR, NR_SETUP_AW, NR_RF_CH, NR_RF_SETUP, NR_STATUS, NR_ADDR_P2, NR_PW_P1, NR_FIFO, NR_DYNPD, NR_FEATURE};
    for (uint8_t i = 0; i < sizeof R; i++) { const uint8_t r = pgm_read_byte(&R[i]); say(PSTR(" ")); sayHex(r, 1); say(PSTR("=")); sayHex(reg(r), 1); }
    uint8_t a[5];
    r_nrf(N_RREG | NR_ADDR_P1, a, 5);
    say(PSTR(" P1="));
    for (int8_t i = 4; i >= 0; i--) sayHex(a[i], 2);
  }
  say(PSTR("\r\n"));
}
