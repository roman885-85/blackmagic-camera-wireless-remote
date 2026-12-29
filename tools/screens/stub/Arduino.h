#pragma once
// Підміна Arduino для малювання екранів моста на комп’ютері (tools/screens). Час — віртуальний, задає програма.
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
#define strlen_P strlen
#define PROGMEM
#define IRAM_ATTR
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
  template <class T> String& operator+=(const T& v) { s += String(v).s; return *this; }
  String& operator+=(char c) { s += c; return *this; }
  char operator[](size_t i) const { return i < s.size() ? s[i] : 0; }
  bool operator==(const String& c) const { return s == c.s; }
  bool operator!=(const String& c) const { return s != c.s; }
  bool operator==(const char* c) const { return s == c; }
  bool operator!=(const char* c) const { return s != c; }
  bool startsWith(const char* c) const { return s.compare(0, strlen(c), c) == 0; }
  void replace(const char* a, const String& b) { for (size_t i = 0, n = strlen(a); (i = s.find(a, i)) != std::string::npos; i += b.s.size()) s.replace(i, n, b.s); }
  String substring(size_t a, size_t b = std::string::npos) const { return String(s.substr(a, b == std::string::npos ? b : b - a)); }
  void remove(size_t i, size_t n) { s.erase(i, n); }
  size_t length() const { return s.size(); }
  const char* c_str() const { return s.c_str(); }
  long toInt() const { return atol(s.c_str()); }
  std::string s;
};
template <class T> String operator+(const String& a, const T& b) { String r = a; r += b; return r; }
inline String operator+(const char* a, const String& b) { return String(std::string(a) + b.s); }
extern uint32_t g_now;
#ifdef BMPCC_PANEL                                             // час веде модель панелі (panel.h)
uint32_t millis(); uint32_t micros(); void vTaskDelay(uint32_t);
#else
inline uint32_t millis() { return g_now; }
inline uint32_t micros() { return g_now * 1000; }
inline void vTaskDelay(uint32_t) {}
#endif
struct SerialStub { template <class... A> void printf(const char*, A...) {} void println(const char*) {} };
static SerialStub Serial;
#if !defined(__APPLE__)
inline size_t strlcpy(char* d, const char* s, size_t n) { size_t l = strlen(s); if (n) { size_t c = l < n - 1 ? l : n - 1; memcpy(d, s, c); d[c] = 0; } return l; }
#endif
typedef void* SemaphoreHandle_t; typedef void* TaskHandle_t;
#define pdTRUE 1
#define portMAX_DELAY 0xFFFFFFFFu
typedef unsigned UBaseType_t;
inline UBaseType_t uxTaskPriorityGet(TaskHandle_t) { return 1; }
inline void vTaskPrioritySet(TaskHandle_t, UBaseType_t) {}
#define pdMS_TO_TICKS(x) (x)
inline SemaphoreHandle_t xSemaphoreCreateMutex() { return (void*)1; }
inline int xSemaphoreTake(SemaphoreHandle_t, uint32_t) { return pdTRUE; }
inline void xSemaphoreGive(SemaphoreHandle_t) {}
inline int xTaskCreatePinnedToCore(void (*)(void*), const char*, uint32_t, void*, int, TaskHandle_t*, int) { return 1; }
inline void ledcSetup(int, int, int) {}
inline void ledcAttachPin(int, int) {}
inline void ledcWrite(int, int) {}
inline long map(long x, long a, long b, long c, long d) { return (x - a) * (d - c) / (b - a) + c; }
struct EspStub { void restart() {} };
static EspStub ESP;
