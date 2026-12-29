// Два TMC2209 на одному дроті UART (PDN_UART): зум — адреса 1 (MS1 до +5 В), фокус — 0. Без живлення моторів (VM) мовчать.
// Біти — власноруч за Timer0, 100 кбіт/с (драйвер сам міряє швидкість). Переривання на цей час вимкнені: байт — 0,1 мс,
// відповідь — 1,1 мс, тому обмін — лише коли осі стоять.
#include "app.h"

uint8_t g_tmcOk = 0;
static const uint8_t ADDR[2] = {1, 0};                    // [AX_Z], [AX_F]

static void bit() { while (!(TIFR0 & _BV(OCF0A))) {} TIFR0 = _BV(OCF0A); }

static uint8_t crc8(const uint8_t* d, uint8_t n) {        // x^8 + x^2 + x + 1, молодший біт першим
  uint8_t c = 0;
  while (n--) {
    uint8_t b = *d++;
    for (uint8_t j = 0; j < 8; j++) { const bool x = (c >> 7) ^ (b & 1); c <<= 1; if (x) c ^= 0x07; b >>= 1; }
  }
  return c;
}

static void send(const uint8_t* d, uint8_t n) {
  TCCR0A = _BV(WGM01); TCCR0B = _BV(CS01); OCR0A = 39;    // 10 мкс
  while (n--) {
    uint16_t f = (uint16_t)(*d++ << 1) | 0x200;           // старт 0, 8 бітів, стоп 1
    cli();
    TCNT0 = 0; TIFR0 = _BV(OCF0A);
    for (uint8_t i = 0; i < 10; i++) { if (f & 1) PORTC |= _BV(P_TMC_TX); else PORTC &= (uint8_t)~_BV(P_TMC_TX); f >>= 1; bit(); }
    if (n) sei();                                         // після останнього — одразу слухати
  }
}

static bool receive(uint8_t* r) {                         // 8 байтів; переривання вимкнені (send)
  for (uint8_t k = 0; k < 8; k++) {
    uint8_t w = 0;                                        // чекати старт по 10 мкс: перший — 0,6 мс (пауза 24 біти), далі — 0,2
    while (PINC & _BV(P_TMC_RX)) if (TIFR0 & _BV(OCF0A)) { TIFR0 = _BV(OCF0A); if (++w > (k ? 20 : 60)) return false; }
    TCNT0 = 20; TIFR0 = _BV(OCF0A);
    bit();                                                // середина старту
    uint8_t b = 0;
    for (uint8_t i = 0; i < 8; i++) { bit(); b >>= 1; if (PINC & _BV(P_TMC_RX)) b |= 0x80; }
    bit();                                                // середина стопу
    if (!(PINC & _BV(P_TMC_RX))) return false;
    r[k] = b;
  }
  return true;
}

static void gap() { sei(); for (uint8_t i = 0; i < 30; i++) bit(); }   // 0,3 мс між посилками

static void wr(uint8_t a, uint8_t reg, uint32_t v) {
  uint8_t d[8] = {0x05, a, (uint8_t)(reg | 0x80), (uint8_t)(v >> 24), (uint8_t)(v >> 16), (uint8_t)(v >> 8), (uint8_t)v, 0};
  d[7] = crc8(d, 7);
  send(d, 8);
  gap();
}

bool tmcRead(uint8_t ax, uint8_t reg, uint32_t& v) {
  uint8_t d[8] = {0x05, ADDR[ax], reg};
  d[3] = crc8(d, 3);
  send(d, 4);
  const bool ok = receive(d);
  gap();
  if (!ok || d[0] != 0x05 || d[1] != 0xFF || d[2] != reg || crc8(d, 7) != d[7]) return false;
  v = (uint32_t)d[3] << 24 | (uint32_t)d[4] << 16 | (uint32_t)d[5] << 8 | d[6];
  return true;
}

// SENDDELAY ≥ 2 — вимога документа TMC2209 до кількох драйверів на одній лінії: інакше сусід сприймає відповідь за
// зіпсовану посилку. Записати обом до першого читання.
void tmcSlaves() { wr(0, 0x03, 0x200); wr(1, 0x03, 0x200); }

void tmcCurrent(uint8_t ax) {                             // IHOLD_IRUN, IHOLDDELAY 4
  const AxisCfg& c = cfg.ax[ax];
  wr(ADDR[ax], 0x10, (uint32_t)(c.csh & 31) | (uint32_t)(c.cs & 31) << 8 | 4UL << 16);
}

bool tmcInit(uint8_t ax) {
  uint32_t v, c0, c1;
  if (!tmcRead(ax, 0x06, v) || v >> 24 != 0x21) return false;          // IOIN: версія 0x21 — це TMC2209
  if (!tmcRead(ax, 0x02, c0)) return false;                            // IFCNT — лічильник прийнятих записів
  const uint8_t a = ADDR[ax];
  wr(a, 0x00, 0x1C0);                                     // GCONF: pdn_disable, mstep_reg_select, multistep_filt
  wr(a, 0x6C, axOn(ax) ? 0x35030053 : 0x35030050);        // CHOPCONF: toff 3 (0 — вісь вимкнена, кільце вільне), hstrt 5, tbl 2,
  tmcCurrent(ax);                                         //   vsense, 1/8 + intpol 256, dedge
  wr(a, 0x11, 20);                                        // TPOWERDOWN: ~0,4 с до струму утримання
  wr(a, 0x13, 0);                                         // TPWMTHRS 0: завжди StealthChop (тихо)
  wr(a, 0x01, 7);                                         // GSTAT: скинути прапорці (reset — ознака перезапуску)
  return tmcRead(ax, 0x02, c1) && (uint8_t)(c1 - c0) == 6;
}

bool tmcCheck(uint8_t ax) { uint32_t g; return tmcRead(ax, 0x01, g) && !(g & 1); }
