#pragma once
#include <stdint.h>
#include <string.h>
struct WiFiStub { void macAddress(uint8_t* m) { const uint8_t e[6] = {0xA0, 0xB7, 0x65, 0x12, 0x34, 0x56}; memcpy(m, e, 6); } };
static WiFiStub WiFi;
