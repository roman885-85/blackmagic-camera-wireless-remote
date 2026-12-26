#include "tmc.h"
#include <SoftwareSerial.h>
#include "store.h"

static SoftwareSerial s_uart(P_TMC_RX, P_TMC_TX);
static const uint8_t ADDR[2] = {1, 0};       // [AX_Z] = 1, [AX_F] = 0
uint8_t g_tmcOk = 0;

static uint8_t crc8(const uint8_t* d, uint8_t n) {   // по документу TMC2209 (полином x^8 + x^2 + x + 1, младший бит первым)
  uint8_t c = 0;
  for (uint8_t i = 0; i < n; i++) {
    uint8_t b = d[i];
    for (uint8_t j = 0; j < 8; j++) {
      if ((c >> 7) ^ (b & 1)) c = (uint8_t)((c << 1) ^ 0x07); else c = (uint8_t)(c << 1);
      b >>= 1;
    }
  }
  return c;
}

void tmcBegin() {
  s_uart.begin(57600);
  s_uart.stopListening();
}

// Свой же сигнал приходит на RX (линия общая): пока передаём — приём выключен, ответ драйвера ловим после.
static void send(const uint8_t* d, uint8_t n) {
  s_uart.stopListening();
  for (uint8_t i = 0; i < n; i++) s_uart.write(d[i]);
  s_uart.listen();
}

static void wr(uint8_t ax, uint8_t reg, uint32_t v) {
  uint8_t d[8] = {0x05, ADDR[ax], (uint8_t)(reg | 0x80), (uint8_t)(v >> 24), (uint8_t)(v >> 16), (uint8_t)(v >> 8), (uint8_t)v, 0};
  d[7] = crc8(d, 7);
  send(d, 8);
  s_uart.stopListening();
  delayMicroseconds(300);
}

bool tmcRead(uint8_t ax, uint8_t reg, uint32_t& v) {
  uint8_t d[4] = {0x05, ADDR[ax], reg, 0};
  d[3] = crc8(d, 3);
  send(d, 4);
  uint8_t r[8], n = 0;
  const uint32_t t0 = millis();
  while (n < 8 && millis() - t0 < 8) if (s_uart.available()) r[n++] = (uint8_t)s_uart.read();
  s_uart.stopListening();
  delayMicroseconds(300);
  if (n < 8 || r[0] != 0x05 || r[1] != 0xFF || r[2] != reg || crc8(r, 7) != r[7]) return false;
  v = (uint32_t)r[3] << 24 | (uint32_t)r[4] << 16 | (uint32_t)r[5] << 8 | r[6];
  return true;
}

void tmcCurrent(uint8_t ax) {
  const AxisCfg& c = cfg.ax[ax];
  wr(ax, 0x10, (uint32_t)(c.csh & 31) | ((uint32_t)(c.cs & 31) << 8) | (4UL << 16));   // IHOLD_IRUN, IHOLDDELAY 4
}

bool tmcInit(uint8_t ax) {
  uint32_t v, c0, c1;
  if (!tmcRead(ax, 0x06, v) || (v >> 24) != 0x21) return false;   // IOIN: VERSION 0x21 — это TMC2209
  if (!tmcRead(ax, 0x02, c0)) return false;                       // IFCNT — счётчик принятых записей
  wr(ax, 0x00, 0x000001C0);    // GCONF: pdn_disable (вывод — UART), mstep_reg_select, multistep_filt; ток — внутр. опора
  wr(ax, 0x6C, 0x35030053);    // CHOPCONF: toff 3, hstrt 5, tbl 2, vsense, MRES 1/8 + intpol 256, dedge
  tmcCurrent(ax);
  wr(ax, 0x11, 20);            // TPOWERDOWN: ~0,4 с до тока удержания
  wr(ax, 0x13, 0);             // TPWMTHRS 0: всегда StealthChop (тихо)
  wr(ax, 0x01, 0x07);          // GSTAT: сбросить флаги (reset — признак, что драйвер перезапускался)
  if (!tmcRead(ax, 0x02, c1)) return false;
  return (uint8_t)(c1 - c0) == 6;                                  // все шесть записей дошли
}

bool tmcCheck(uint8_t ax) {    // false — не отвечает или перезапускался (настройки сбились)
  uint32_t g;
  return tmcRead(ax, 0x01, g) && !(g & 1);
}
