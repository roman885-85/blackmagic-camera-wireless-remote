// Замінник Arduino/ESP-IDF для коду моста на комп’ютері: час і виводи — віртуальні (world.hpp).
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
using std::max; using std::min;
uint32_t millis(); uint32_t micros(); void delay(uint32_t ms); void delayMicroseconds(uint32_t us);
enum { INPUT = 1, OUTPUT = 2, INPUT_PULLUP = 5, LOW = 0, HIGH = 1 };
void pinMode(int p, int m); void digitalWrite(int p, int v); int digitalRead(int p);
void vTaskDelay(uint32_t ticks);
#define pdMS_TO_TICKS(x) (x)
#ifndef constrain
template <class T, class A, class B> T constrain(T v, A a, B b) { return v < (T)a ? (T)a : v > (T)b ? (T)b : v; }
#endif
