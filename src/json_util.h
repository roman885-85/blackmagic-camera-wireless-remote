#pragma once
#include <Arduino.h>

// Дописывает в s строку str как JSON-строку в кавычках (экранирует " и \, отбрасывает управляющие символы).
inline void jsonEscapeAppend(String& s, const char* str) {
  s += '"';
  for (const char* p = str; *p; p++) {
    if (*p == '"' || *p == '\\') s += '\\';
    if ((uint8_t)*p >= 0x20) s += *p;
  }
  s += '"';
}
