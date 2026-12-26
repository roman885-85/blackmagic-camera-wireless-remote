#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdarg.h>
#include <string>
#include <algorithm>
#include <functional>
#include <chrono>
#include <thread>
using std::min; using std::max;
class String { std::string s; public:
  String() {} String(const char* c) : s(c ? c : "") {} String(const std::string& x) : s(x) {} String(int v) : s(std::to_string(v)) {}
  const char* c_str() const { return s.c_str(); } size_t length() const { return s.size(); } void reserve(size_t n) { s.reserve(n); }
  String substring(size_t a) const { return a > s.size() ? String() : String(s.substr(a)); } String substring(size_t a, size_t b) const { return a > s.size() ? String() : String(s.substr(a, b - a)); }
  int indexOf(const char* x) const { size_t p = s.find(x); return p == std::string::npos ? -1 : (int)p; } bool startsWith(const char* x) const { return s.compare(0, strlen(x), x) == 0; }
  void trim() { size_t a = s.find_first_not_of(" \t\r\n"), b = s.find_last_not_of(" \t\r\n"); s = a == std::string::npos ? "" : s.substr(a, b - a + 1); }
  bool concat(const char* p, size_t n) { s.append(p, n); return true; } String& operator+=(char c) { s += c; return *this; } String& operator+=(const char* c) { s += c; return *this; }
  bool equals(const char* c) const { return s == c; } bool operator==(const char* c) const { return s == c; } bool operator==(const String& o) const { return s == o.s; }
  friend String operator+(const char* a, const String& b) { return String(std::string(a) + b.s); } friend String operator+(const String& a, const String& b) { return String(a.s + b.s); }
};
inline uint32_t millis() { static auto t0 = std::chrono::steady_clock::now(); return (uint32_t)std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count(); }
inline void delay(uint32_t ms) { std::this_thread::sleep_for(std::chrono::milliseconds(ms)); }
#define pdMS_TO_TICKS(x) (x)
inline void vTaskDelay(uint32_t ms) { delay(ms); }
inline char* ultoa(unsigned long v, char* b, int) { sprintf(b, "%lu", v); return b; }
struct SerialT { void printf(const char* f, ...) { va_list a; va_start(a, f); vfprintf(stderr, f, a); va_end(a); } void println(const char* s) { fprintf(stderr, "%s\n", s); } }; inline SerialT Serial;
