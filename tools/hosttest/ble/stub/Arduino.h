#pragma once
// Заміна Arduino/FreeRTOS для перевірки src/camera_ble.cpp на комп’ютері. Час віртуальний: іде лише тоді, коли задача чекає
// (vTaskDelay, семафор) або чекає сама модель бібліотеки Bluetooth, — тож година роботи моста минає за мить.
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdarg.h>
#include <stdlib.h>
#include <string.h>
#include <algorithm>
#include <functional>
#include <string>
using std::max; using std::min;

struct Done {};                                  // сценарій скінчився
struct Rebooted {};                              // міст перезапустив себе
extern uint32_t g_ms, g_end;
void worldTick();                                // камера: надіслати дані, розірвати зв’язок…
inline void advance(uint32_t ms) {
  for (uint32_t i = 0; i < ms; i += 10) { g_ms += 10; worldTick(); if (g_ms >= g_end) throw Done{}; }
}
inline uint32_t millis() { return g_ms; }
inline void delay(uint32_t ms) { advance(ms); }
#define pdMS_TO_TICKS(x) (x)
#define portMAX_DELAY 0xFFFFFFFFu
#define constrain(x, lo, hi) ((x) < (lo) ? (lo) : ((x) > (hi) ? (hi) : (x)))
inline void vTaskDelay(uint32_t ms) { advance(ms); }

struct Sem { bool mutex; int n; };
typedef Sem* SemaphoreHandle_t;
inline SemaphoreHandle_t xSemaphoreCreateMutex() { return new Sem{true, 1}; }
inline SemaphoreHandle_t xSemaphoreCreateBinary() { return new Sem{false, 0}; }
inline bool xSemaphoreTake(SemaphoreHandle_t s, uint32_t ms) {
  if (s->n > 0) { s->n--; return true; }
  if (s->mutex) { fprintf(stderr, "м’ютекс узято двічі — справжній міст тут завис би\n"); abort(); }
  advance(ms); if (s->n > 0) { s->n--; return true; } return false;
}
inline bool xSemaphoreGive(SemaphoreHandle_t s) { s->n = 1; return true; }
typedef void* TaskHandle_t;
extern void (*g_task)(void*);
inline int xTaskCreatePinnedToCore(void (*f)(void*), const char*, int, void*, int, TaskHandle_t*, int) { g_task = f; return 1; }

class String { std::string s; public:
  String(const char* c = "") : s(c) {} String(const std::string& c) : s(c) {}
  String& operator+=(const char* c) { s += c; return *this; } String& operator+=(char c) { s += c; return *this; } String& operator+=(const String& o) { s += o.s; return *this; }
  const char* c_str() const { return s.c_str(); } size_t length() const { return s.size(); } void reserve(size_t) {}
};
extern bool g_log;
struct SerialT {
  void printf(const char* f, ...) { if (!g_log) return; fprintf(stderr, "%8.1f  ", g_ms / 1000.0); va_list a; va_start(a, f); vfprintf(stderr, f, a); va_end(a); }
  void println(const char* c = "") { if (g_log) fprintf(stderr, "%8.1f  %s\n", g_ms / 1000.0, c); }
};
extern SerialT Serial;
struct IPAddress { uint32_t v = 0; };
