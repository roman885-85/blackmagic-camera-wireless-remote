#include "radio.h"
#include <SPI.h>
#include "motion.h"
#include "store.h"
#include "tmc.h"

extern uint16_t g_vinMv;
extern bool g_vinOk, g_posTrusted;

enum : uint8_t {
  R_REG = 0x00, W_REG = 0x20, R_RX_PAYLOAD = 0x61, W_ACK_PAYLOAD = 0xA8, FLUSH_TX = 0xE1, FLUSH_RX = 0xE2,
  R_RX_PL_WID = 0x60, ACTIVATE = 0x50, NOP = 0xFF,
  CONFIG = 0x00, EN_AA = 0x01, EN_RXADDR = 0x02, SETUP_AW = 0x03, SETUP_RETR = 0x04, RF_CH = 0x05, RF_SETUP = 0x06,
  STATUS = 0x07, RX_ADDR_P1 = 0x0B, RX_ADDR_P2 = 0x0C, RX_PW_P1 = 0x12, RX_PW_P2 = 0x13, FIFO_STATUS = 0x17,
  DYNPD = 0x1C, FEATURE = 0x1D,
  PRIM_RX = 0x01, PWR_UP = 0x02, CRCO = 0x04, EN_CRC = 0x08, MAX_RT = 0x10, TX_DS = 0x20, RX_DR = 0x40,
};
static const uint8_t CONFIG_RX = EN_CRC | CRCO | PWR_UP | PRIM_RX;   // CRC 2 байта, приём

bool g_radioPresent = false;
uint32_t g_radioLastRx = 0, g_radioRx = 0;
uint16_t g_radioBad = 0;
uint8_t g_radioProto = 0;
static uint8_t s_seq = 0;
static uint32_t s_ackAt = 0;

static uint8_t xfer(uint8_t c, const uint8_t* tx, uint8_t* rx, uint8_t n) {
  SPI.beginTransaction(SPISettings(2000000, MSBFIRST, SPI_MODE0));
  digitalWrite(P_CSN, LOW);
  const uint8_t st = SPI.transfer(c);
  for (uint8_t i = 0; i < n; i++) { const uint8_t b = SPI.transfer(tx ? tx[i] : 0xFF); if (rx) rx[i] = b; }
  digitalWrite(P_CSN, HIGH);
  SPI.endTransaction();
  return st;
}
static uint8_t rreg(uint8_t r) { uint8_t v = 0; xfer(R_REG | r, nullptr, &v, 1); return v; }
static void wreg(uint8_t r, uint8_t v) { xfer(W_REG | r, &v, nullptr, 1); }
static uint8_t xor8(const uint8_t* d, uint8_t n) { uint8_t x = 0; while (n--) x ^= *d++; return x; }

uint8_t radioStatus(uint8_t* s) {
  uint8_t f = 0;
  if (cfg.ax[AX_Z].cal) f |= 0x01;
  if (cfg.ax[AX_F].cal) f |= 0x02;
  if (motionMoving(AX_Z)) f |= 0x04;
  if (motionMoving(AX_F)) f |= 0x08;
  if (g_tmcOk & 1) f |= 0x10;
  if (g_tmcOk & 2) f |= 0x20;
  if (g_vinOk) f |= 0x40;
  if (motionLocal(AX_Z) || motionLocal(AX_F)) f |= 0x80;
  const uint16_t z = motionPos10k(AX_Z), fo = motionPos10k(AX_F);
  const uint16_t v = g_vinMv / 100;
  s[0] = 0xB4; s[1] = s_seq; s[2] = f;
  s[3] = (uint8_t)z; s[4] = (uint8_t)(z >> 8); s[5] = (uint8_t)fo; s[6] = (uint8_t)(fo >> 8);
  s[7] = v > 255 ? 255 : (uint8_t)v;
  s[8] = FZ_FW;
  s[9] = (uint8_t)((g_posTrusted ? 0 : 1) | (cfg.lock ? 2 : 0));
  s[10] = xor8(s, 10);
  return 11;
}

static void loadAck() {
  uint8_t s[11];
  const uint8_t n = radioStatus(s);
  xfer(W_ACK_PAYLOAD | 2, s, nullptr, n);
  s_ackAt = millis();
}

static void handle(uint8_t pipe, const uint8_t* d, uint8_t n) {
  if (pipe == 1) {                                      // v1: только зум
    if (n < 5 || d[0] != 0xB2 || xor8(d, 4) != d[4]) { g_radioBad++; return; }
    motionSpeed(AX_Z, d[1] == 1 ? (int8_t)d[2] : 0, SRC_RADIO);
  } else if (pipe == 2) {                               // v2
    if (n < 4 || d[0] != 0xB3 || xor8(d, n - 1) != d[n - 1]) { g_radioBad++; return; }
    s_seq = d[1];
    switch (d[2]) {
      case 1:                                           // MOVE
        if (n < 7) break;
        if (d[5] & 1) motionSpeed(AX_Z, (int8_t)d[3], SRC_RADIO);
        if (d[5] & 2) motionSpeed(AX_F, (int8_t)d[4], SRC_RADIO);
        break;
      case 2:                                           // STOP
        if (n < 5 || cfg.lock) break;
        if ((d[3] & 1) && !motionLocal(AX_Z)) motionStop(AX_Z);   // ручку в это время не перебивать
        if ((d[3] & 2) && !motionLocal(AX_F)) motionStop(AX_F);
        break;
      case 3:                                           // GOTO
        if (n < 8) break;
        motionGoto(d[3] ? AX_F : AX_Z, (uint16_t)(d[4] | (d[5] << 8)), d[6], SRC_RADIO);
        break;
      default: break;                                   // 4 POLL и неизвестные — только ответ
    }
  } else { g_radioBad++; return; }
  g_radioRx++;
  g_radioLastRx = millis();
  g_radioProto = pipe;
}

static bool probe() {
  wreg(SETUP_AW, 0x01);
  const bool a = rreg(SETUP_AW) == 0x01;
  wreg(SETUP_AW, 0x03);
  return a && rreg(SETUP_AW) == 0x03;
}

bool radioBegin() {
  pinMode(P_CE, OUTPUT); digitalWrite(P_CE, LOW);
  pinMode(P_CSN, OUTPUT); digitalWrite(P_CSN, HIGH);
  SPI.begin();
  if (millis() < 110) delay(110 - millis());            // модулю после включения питания нужно до 100 мс
  g_radioPresent = probe();
  if (!g_radioPresent) return false;
  wreg(CONFIG, EN_CRC | CRCO);                          // выключен, пока настраиваем
  wreg(EN_AA, 0x06);                                    // подтверждения — трубы 1 и 2
  wreg(EN_RXADDR, 0x06);
  wreg(SETUP_RETR, 0x00);
  wreg(RF_CH, cfg.ch & 0x7F);
  const uint8_t rate = cfg.rate == 1 ? 0x08 : cfg.rate == 2 ? 0x20 : 0x00;
  wreg(RF_SETUP, (uint8_t)(rate | ((cfg.pwr & 3) << 1)));
  uint8_t a[5];
  for (uint8_t i = 0; i < 5; i++) a[i] = cfg.addr[4 - i];   // в регистр — младший байт первым (как в мосту)
  xfer(W_REG | RX_ADDR_P1, a, nullptr, 5);
  wreg(RX_ADDR_P2, (uint8_t)(cfg.addr[4] ^ 0x7F));       // v2: тот же адрес, последний байт ^ 0x7F
  wreg(RX_PW_P1, 5);
  wreg(RX_PW_P2, 32);
  wreg(FEATURE, 0x06);                                  // EN_DPL + EN_ACK_PAY
  if (rreg(FEATURE) != 0x06) {                          // nRF24L01 без «+»: FEATURE открывается ACTIVATE 0x73
    const uint8_t k = 0x73;
    xfer(ACTIVATE, &k, nullptr, 1);
    wreg(FEATURE, 0x06);
  }
  wreg(DYNPD, 0x04);                                    // переменная длина — только труба 2
  xfer(FLUSH_RX, nullptr, nullptr, 0);
  xfer(FLUSH_TX, nullptr, nullptr, 0);
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  wreg(CONFIG, CONFIG_RX);
  delay(3);                                             // запуск генератора
  loadAck();
  digitalWrite(P_CE, HIGH);
  return true;
}

void radioPoll() {
  if (!g_radioPresent) return;
  for (uint8_t k = 0; k < 4; k++) {
    const uint8_t st = xfer(NOP, nullptr, nullptr, 0);
    const uint8_t pipe = (st >> 1) & 7;
    if (pipe == 7) { if (st & RX_DR) wreg(STATUS, RX_DR); break; }   // приёмная очередь пуста
    uint8_t n = 5;
    if (pipe == 2) {
      xfer(R_RX_PL_WID, nullptr, &n, 1);
      if (n == 0 || n > 32) { xfer(FLUSH_RX, nullptr, nullptr, 0); wreg(STATUS, RX_DR); break; }
    }
    uint8_t d[32];
    xfer(R_RX_PAYLOAD, nullptr, d, n);
    wreg(STATUS, RX_DR);
    handle(pipe, d, n);
    if (pipe == 2 && (rreg(FIFO_STATUS) & 0x10)) loadAck();   // ответ ушёл с подтверждением — положить свежий
  }
  // мост давно не спрашивал — заменить ответ свежим, чтобы первый же опрос получил нынешнее состояние
  if (millis() - s_ackAt > 400 && millis() - g_radioLastRx > 150) {
    xfer(FLUSH_TX, nullptr, nullptr, 0);
    loadAck();
  }
}

void radioCheck() {
  if (!g_radioPresent) { radioBegin(); return; }        // модуль могли подключить позже
  if (rreg(CONFIG) != CONFIG_RX || rreg(RF_CH) != (cfg.ch & 0x7F) || rreg(DYNPD) != 0x04) radioBegin();
}

void radioInject(uint8_t pipe, const uint8_t* d, uint8_t n) {
  handle(pipe, d, n);
  uint8_t s[11];
  const uint8_t k = radioStatus(s);
  Serial.print(F("ack:"));
  for (uint8_t i = 0; i < k; i++) { Serial.print(' '); if (s[i] < 16) Serial.print('0'); Serial.print(s[i], HEX); }
  Serial.println();
}

void radioDump() {
  Serial.print(F("nrf present=")); Serial.print(g_radioPresent);
  if (!g_radioPresent) { Serial.println(); return; }
  static const uint8_t R[] = {CONFIG, EN_AA, EN_RXADDR, SETUP_AW, RF_CH, RF_SETUP, STATUS, RX_ADDR_P2, RX_PW_P1, FIFO_STATUS, DYNPD, FEATURE};
  for (uint8_t i = 0; i < sizeof R; i++) { Serial.print(' '); Serial.print(R[i], HEX); Serial.print('='); Serial.print(rreg(R[i]), HEX); }
  uint8_t a[5];
  xfer(R_REG | RX_ADDR_P1, nullptr, a, 5);
  Serial.print(F(" P1="));
  for (int8_t i = 4; i >= 0; i--) { if (a[i] < 16) Serial.print('0'); Serial.print(a[i], HEX); }
  Serial.println();
}
