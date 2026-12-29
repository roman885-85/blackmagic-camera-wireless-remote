#pragma once
// Підміна Arduino/FreeRTOS для перевірки src/ptz.cpp на комп’ютері (tools/motion/bridge_test.cpp). Час — віртуальний:
// кожен виклик millis() коштує кілька десятків мікросекунд (як код між викликами на ESP32), пакет nRF24 — ~1,2 мс.
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <algorithm>
#include <functional>
#include <string>
using std::max; using std::min;
#define constrain(x, lo, hi) ((x) < (lo) ? (lo) : ((x) > (hi) ? (hi) : (x)))

class String {
 public:
  String(const char* c = "") : s(c ? c : "") {}
  String(const std::string& c) : s(c) {}
  String(char c) : s(1, c) {}
  String(int v) : s(std::to_string(v)) {}
  String(unsigned v) : s(std::to_string(v)) {}
  String(long v) : s(std::to_string(v)) {}
  String(unsigned long v) : s(std::to_string(v)) {}
  String(float v, int d = 2) { char b[40]; snprintf(b, sizeof b, "%.*f", d, v); s = b; }
  String(double v, int d = 2) { char b[40]; snprintf(b, sizeof b, "%.*f", d, v); s = b; }
  String& operator+=(const char* v) { s += v; return *this; }
  template <class T> String& operator+=(const T& v) { s += String(v).s; return *this; }
  String& operator+=(uint8_t v) { s += std::to_string((int)v); return *this; }
  String& operator+=(int8_t v) { s += std::to_string((int)v); return *this; }
  String& operator+=(uint16_t v) { s += std::to_string((int)v); return *this; }
  String& operator+=(char c) { s += c; return *this; }
  char operator[](size_t i) const { return s[i]; }
  bool operator==(const char* c) const { return s == c; }
  bool operator!=(const char* c) const { return s != c; }
  size_t length() const { return s.size(); }
  const char* c_str() const { return s.c_str(); }
  long toInt() const { return atol(s.c_str()); }
  float toFloat() const { return (float)atof(s.c_str()); }
  void reserve(size_t) {}
  std::string s;
};
template <class T> String operator+(const String& a, const T& b) { String r = a; r += b; return r; }
inline String operator+(const char* a, const String& b) { return String(std::string(a) + b.s); }

uint32_t millis();
uint32_t micros();
struct SerialStub { template <class... A> void printf(const char*, A...) {} void println(const char*) {} };
extern SerialStub Serial;

typedef void* SemaphoreHandle_t; typedef void* TaskHandle_t;
#define portMAX_DELAY 0xFFFFFFFFu
#define pdMS_TO_TICKS(x) (x)
SemaphoreHandle_t xSemaphoreCreateMutex();
void xSemaphoreTake(SemaphoreHandle_t, uint32_t);
void xSemaphoreGive(SemaphoreHandle_t);
void vTaskDelay(uint32_t ms);
int xTaskCreatePinnedToCore(void (*f)(void*), const char*, uint32_t, void*, int, TaskHandle_t*, int);
