#pragma once
#include "Arduino.h"
struct Cam { int ble = 3; const char* cameraName = "test"; const char* lastError = ""; bool recording = false; uint32_t recSince = 0; }; inline Cam g_cam;
inline const char* bleStateName(int) { return "connected"; } inline const char* cameraModel() { return "Pocket Cinema Camera 4K"; } inline const char* cameraProtocol() { return "8.6"; }
inline uint8_t cameraStatusFlags() { return 3; } inline uint32_t cameraRxCount() { return 7; }
inline int g_raw = 0; inline int cameraSendRaw(const uint8_t*, size_t) { return ++g_raw; } inline int cameraResync() { return 1; } inline int cameraPower(bool on) { return on ? 1 : 0; }
