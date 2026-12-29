#pragma once
#include "Arduino.h"
#include <map>
extern std::map<std::string, std::string> g_nvs;
struct Preferences { bool begin(const char*, bool) { return true; } void end() {} bool isKey(const char* k) { return g_nvs.count(k); } String getString(const char* k, const char* d) { return g_nvs.count(k) ? String(g_nvs[k]) : String(d); } size_t putString(const char* k, const String& v) { g_nvs[k] = v.s; return v.length() + 1; } void remove(const char* k) { g_nvs.erase(k); } };
