#pragma once
struct MdnsT { void end() {} bool begin(const char*) { return true; } void addService(const char*, const char*, int) {} void addServiceTxt(const char*, const char*, const char*, const char*) {} };
extern MdnsT MDNS;
