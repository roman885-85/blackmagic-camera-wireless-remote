#pragma once
// Заміна Arduino/FreeRTOS для перевірки src/wifi_manager.cpp і src/net_watch.cpp на комп’ютері. Час віртуальний (g_ms).
#include <math.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <algorithm>
#include <string>
using std::max; using std::min;
typedef int esp_err_t;
#define ESP_OK 0
#define pdMS_TO_TICKS(x) (x)
#define portMAX_DELAY 0xFFFFFFFFu
extern uint32_t g_ms;
void advance(uint32_t ms);
inline uint32_t millis() { return g_ms; }
inline void delay(uint32_t ms) { advance(ms); }
typedef void* SemaphoreHandle_t;
extern int g_lock;
inline SemaphoreHandle_t xSemaphoreCreateRecursiveMutex() { return (void*)1; }
inline bool xSemaphoreTakeRecursive(SemaphoreHandle_t, uint32_t) { g_lock++; return true; }
inline bool xSemaphoreGiveRecursive(SemaphoreHandle_t) { g_lock--; return true; }
#if !defined(__APPLE__)
inline size_t strlcpy(char* d, const char* s, size_t n) { size_t l = strlen(s); if (n) { size_t k = l < n - 1 ? l : n - 1; memcpy(d, s, k); d[k] = 0; } return l; }
#endif
class String { public: std::string s;
  String(const char* c = "") : s(c ? c : "") {} String(const std::string& c) : s(c) {} explicit String(int v) : s(std::to_string(v)) {}
  String& operator+=(const char* c) { s += c; return *this; } String& operator+=(char c) { s += c; return *this; } String& operator+=(const String& o) { s += o.s; return *this; }
  String& operator+=(int v) { s += std::to_string(v); return *this; }
  char operator[](size_t i) const { return s[i]; }
  bool operator==(const String& o) const { return s == o.s; } bool operator!=(const String& o) const { return s != o.s; } bool operator==(const char* o) const { return s == o; }
  const char* c_str() const { return s.c_str(); } size_t length() const { return s.size(); } void trim() {}
};
extern bool g_log;
struct SerialT {
  void printf(const char* f, ...) { if (!g_log) return; fprintf(stderr, "%9.1f  ", g_ms / 1000.0); va_list a; va_start(a, f); vfprintf(stderr, f, a); va_end(a); }
  void println(const char* c = "") { if (g_log) fprintf(stderr, "%9.1f  %s\n", g_ms / 1000.0, c); }
};
extern SerialT Serial;
struct Restarted { const char* why; };
struct EspT { void restart() { throw Restarted{""}; } };
extern EspT ESP;
struct IPAddress { uint32_t v = 0; IPAddress(uint32_t a = 0) : v(a) {} operator uint32_t() const { return v; } bool operator!=(const IPAddress& o) const { return v != o.v; } String toString() const { return String(v ? "192.168.1.50" : "0.0.0.0"); } };
