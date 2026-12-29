#pragma once
// Оголошення Bluetooth LE з радіомодуля nRF24 — щоб виміряти силу його сигналу. Сам nRF24 знає лише «понад −64 дБм», а приймач
// Bluetooth у ESP32 повідомляє силу кожного оголошення в дБм. Радіо в них однакове: GFSK, 1 Мбіт/с; адреса доступу 0x8E89BED6 — це
// адреса nRF24 із 4 байтів, CRC і «відбілювання» рахуємо самі. У байті nRF24 шле старший біт першим, Bluetooth — молодший.
// Блок FZ-1 має ці ж пакети готовими (focus-zoom-module/firmware/app/radio.cpp); збіг перевіряє стенд (sim/app_test air).
#include <stdint.h>

static const uint8_t BEACON_LEN = 17;
static const uint8_t BEACON_CH[3] = {2, 26, 80};                 // канали nRF24 — це канали Bluetooth 37, 38, 39: 2402, 2426, 2480 МГц
static const uint8_t BEACON_ADDR[4] = {0x71, 0x91, 0x7D, 0x6B};  // у регістр TX_ADDR — молодший байт першим

// who: 0 — модуль моста, 1 — модуль блока FZ-1; k: 0..2 — який із трьох каналів
inline void beaconMake(uint8_t out[BEACON_LEN], uint8_t who, uint8_t k) {
  const uint8_t pdu[14] = {0x42, 12,                             // ADV_NONCONN_IND, адреса випадкова; далі 12 байтів
                           (uint8_t)(1 + who), 0x00, 0x31, 0x5A, 0x46, 0xC6,          // адреса C6:46:5A:31:00:01 або …:02
                           5, 0xFF, 0xFF, 0xFF, who, (uint8_t)(37 + k)};              // «дані виробника» 0xFFFF — номер для випробувань
  uint32_t crc = 0x555555;
  uint8_t w = 1, n = 0;                                          // «відбілювання»: у розряді 0 — 1, у розряді 6 − i — біт i номера каналу
  for (int i = 0; i < 6; i++) if ((37 + k) >> i & 1) w |= (uint8_t)(1 << (6 - i));
  auto push = [&](uint8_t b) {
    const uint8_t o = w >> 6 & 1;
    w = (uint8_t)((w << 1 & 0x7F) | o);
    if (o) w ^= 0x10;
    out[n >> 3] = (uint8_t)(out[n >> 3] << 1 | (b ^ o));
    n++;
  };
  for (int i = 0; i < 14; i++)
    for (int j = 0; j < 8; j++) {
      const uint8_t b = pdu[i] >> j & 1;
      const bool t = ((crc >> 23) & 1) != b;
      crc = crc << 1 & 0xFFFFFF;
      if (t) crc ^= 0x00065B;
      push(b);
    }
  for (int i = 23; i >= 0; i--) push(crc >> i & 1);
}

// Дані прийнятого оголошення: чиє воно (0 — моста, 1 — блока) і на якому з трьох каналів; false — чуже
inline bool beaconIs(const uint8_t* d, int n, uint8_t& who, uint8_t& k) {
  if (n != 6 || d[0] != 5 || d[1] != 0xFF || d[2] != 0xFF || d[3] != 0xFF || d[4] > 1 || d[5] < 37 || d[5] > 39) return false;
  who = d[4]; k = (uint8_t)(d[5] - 37);
  return true;
}
