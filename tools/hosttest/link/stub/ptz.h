#pragma once
// Голова-заглушка: ті самі правила номерів, що в ptz.cpp (staleSeq), і журнал того, що виконано
#include "Arduino.h"
inline uint32_t g_seq = 0; inline int g_run = -1; inline std::string g_log;
inline bool stale(uint32_t n) { if (n && g_seq && n < g_seq && g_seq - n < 600000) return true; if (n) g_seq = n; return false; }
inline const char* ptzMove(float p, float t, float, uint32_t n, uint32_t, uint32_t, float) { if (stale(n)) { g_log += "m!"; return "stale"; } g_run = -1; char b[40]; sprintf(b, "M%.2f,%.2f;", p, t); g_log += b; return ""; }
inline bool ptzStop(uint32_t n, uint32_t) { if (stale(n)) { g_log += "s!"; return false; } g_run = -1; g_log += "S;"; return true; }
inline const char* ptzRun(int b, int step, bool only, bool eye) { if (b < 0 || b >= 10) return "bank"; if (b == 8) return "empty"; if (b == 7) return "no_module"; g_run = b; char z[40]; sprintf(z, "R%d,%d,%d,%d;", b, step, only, eye); g_log += z; return ""; }
inline bool ptzSee(float, float, uint32_t) { g_log += "E;"; return true; }
