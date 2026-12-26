#pragma once
// Blackmagic Camera Control Protocol (тот же формат, что SDI Camera Control,
// используется и по Bluetooth LE). См. Blackmagic "Camera Control" developer PDF.
//
// Пакет: [dest][len][cmdId=0][reserved] [category][parameter][type][operation][data...] + выравнивание до 4 байт
#include <Arduino.h>
#include <string.h>

namespace bmd {

enum DataType : uint8_t { T_VOID = 0, T_INT8 = 1, T_INT16 = 2, T_INT32 = 3, T_INT64 = 4, T_STRING = 5, T_FIXED16 = 128 };
enum Op : uint8_t { ASSIGN = 0, OFFSET = 1 };

struct Packet {
  uint8_t data[64];
  uint8_t len;
};

inline Packet build(uint8_t cat, uint8_t param, uint8_t type, uint8_t op,
                    const uint8_t* payload, uint8_t payloadLen, uint8_t dest = 255) {
  Packet p;
  memset(&p, 0, sizeof(p));
  if (payloadLen > sizeof(p.data) - 8) payloadLen = sizeof(p.data) - 8;
  const uint8_t cmdLen = 4 + payloadLen;
  p.data[0] = dest;
  p.data[1] = cmdLen;
  p.data[2] = 0;  // command id: change configuration
  p.data[3] = 0;
  p.data[4] = cat;
  p.data[5] = param;
  p.data[6] = type;
  p.data[7] = op;
  if (payload && payloadLen) memcpy(&p.data[8], payload, payloadLen);
  uint8_t total = 4 + cmdLen;
  while (total % 4) total++;  // паддинг нулями
  p.len = total;
  return p;
}

inline int16_t toFixed16(float v) { return (int16_t)lroundf(v * 2048.0f); }
inline float fromFixed16(int16_t v) { return v / 2048.0f; }

inline Packet voidCmd(uint8_t cat, uint8_t param) {
  return build(cat, param, T_VOID, ASSIGN, nullptr, 0);
}

inline Packet int8s(uint8_t cat, uint8_t param, const int8_t* v, uint8_t n, uint8_t op = ASSIGN) {
  return build(cat, param, T_INT8, op, (const uint8_t*)v, n);
}

inline Packet int16s(uint8_t cat, uint8_t param, const int16_t* v, uint8_t n,
                     uint8_t type = T_INT16, uint8_t op = ASSIGN) {
  uint8_t b[16];
  if (n > 8) n = 8;
  for (uint8_t i = 0; i < n; i++) {
    b[2 * i] = (uint16_t)v[i] & 0xFF;
    b[2 * i + 1] = ((uint16_t)v[i] >> 8) & 0xFF;
  }
  return build(cat, param, type, op, b, 2 * n);
}

inline Packet int32s(uint8_t cat, uint8_t param, const int32_t* v, uint8_t n, uint8_t op = ASSIGN) {
  uint8_t b[16];
  if (n > 4) n = 4;
  for (uint8_t i = 0; i < n; i++) {
    uint32_t u = (uint32_t)v[i];
    b[4 * i] = u & 0xFF;
    b[4 * i + 1] = (u >> 8) & 0xFF;
    b[4 * i + 2] = (u >> 16) & 0xFF;
    b[4 * i + 3] = (u >> 24) & 0xFF;
  }
  return build(cat, param, T_INT32, op, b, 4 * n);
}

inline Packet fixed16(uint8_t cat, uint8_t param, float v, uint8_t op = ASSIGN) {
  int16_t f = toFixed16(v);
  return int16s(cat, param, &f, 1, T_FIXED16, op);
}

// ---------- Конкретные команды ----------
// Lens (0)
inline Packet focus(float norm)          { return fixed16(0, 0, norm); }        // 0.0 near .. 1.0 far
inline Packet autoFocus()                { return voidCmd(0, 1); }
inline Packet apertureAV(float av)       { return fixed16(0, 2, av); }
inline Packet apertureNorm(float norm)   { return fixed16(0, 3, norm); }
inline Packet autoAperture()             { return voidCmd(0, 5); }
// Video (1)
inline Packet whiteBalance(int16_t k, int16_t tint) { int16_t v[2] = {k, tint}; return int16s(1, 2, v, 2); }
inline Packet autoWhiteBalance()         { return voidCmd(1, 3); }
inline Packet shutterAngle(int32_t x100) { return int32s(1, 11, &x100, 1); }
inline Packet shutterSpeed(int32_t den)  { return int32s(1, 12, &den, 1); }
inline Packet gainDb(int8_t db)          { return int8s(1, 13, &db, 1); }
inline Packet iso(int32_t v)             { return int32s(1, 14, &v, 1); }
// Media / transport (10)
inline Packet record(bool on) {
  // [mode: 0=preview 1=play 2=record][speed][flags][slot1][slot2]
  int8_t d[5] = {(int8_t)(on ? 2 : 0), 0, 0, 0, 0};
  return int8s(10, 1, d, 5);
}

}  // namespace bmd
