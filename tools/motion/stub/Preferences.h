#pragma once
// NVS у пам’яті процесу
#include <map>
#include <vector>
#include "Arduino.h"
class Preferences {
 public:
  static std::map<std::string, std::vector<uint8_t>>& all() { static std::map<std::string, std::vector<uint8_t>> m; return m; }
  bool begin(const char* n, bool = false) { ns = std::string(n) + "/"; return true; }
  void end() {}
  bool isKey(const char* k) { return all().count(ns + k) > 0; }
  void remove(const char* k) { all().erase(ns + k); }
  size_t getBytesLength(const char* k) { return isKey(k) ? all()[ns + k].size() : 0; }
  size_t getBytes(const char* k, void* p, size_t n) { if (!isKey(k)) return 0; auto& v = all()[ns + k]; n = std::min(n, v.size()); memcpy(p, v.data(), n); return n; }
  size_t putBytes(const char* k, const void* p, size_t n) { const uint8_t* b = (const uint8_t*)p; all()[ns + k] = std::vector<uint8_t>(b, b + n); return n; }
  template <class T> T get(const char* k, T d) { if (getBytesLength(k) == sizeof(T)) getBytes(k, &d, sizeof d); return d; }
  uint8_t getUChar(const char* k, uint8_t d = 0) { return get<uint8_t>(k, d); }
  void putUChar(const char* k, uint8_t v) { putBytes(k, &v, 1); }
  bool getBool(const char* k, bool d = false) { return get<uint8_t>(k, d) != 0; }
  void putBool(const char* k, bool v) { putUChar(k, v); }
  float getFloat(const char* k, float d = 0) { return get<float>(k, d); }
  void putFloat(const char* k, float v) { putBytes(k, &v, sizeof v); }
  String getString(const char* k, const char* d = "") { if (!isKey(k)) return d; auto& v = all()[ns + k]; return std::string(v.begin(), v.end()); }
  void putString(const char* k, const String& v) { putBytes(k, v.c_str(), v.length()); }
 private:
  std::string ns;
};
