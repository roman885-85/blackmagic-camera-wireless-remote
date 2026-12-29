#pragma once
// Голова-заглушка: ті самі правила номерів, що в ptz.cpp (staleSeq), і журнал того, що виконано
#include "Arduino.h"
enum : uint8_t { PTZ_HEAD = 1, PTZ_LENS = 2, PTZ_ALL = 3 };          // кому команда: голові, кільцям об’єктива, усім
inline uint32_t g_seq = 0; inline int g_run = -1; inline std::string g_log;
inline bool stale(uint32_t n) { if (n && g_seq && n < g_seq && g_seq - n < 600000) return true; if (n) g_seq = n; return false; }
inline const char* ptzMove(float p, float t, float z, uint32_t n, uint32_t, uint32_t, float f, uint8_t what = PTZ_ALL) {
  if (stale(n)) { g_log += "m!"; return "stale"; }
  if (what & PTZ_HEAD) g_run = -1;
  char b[80]; if (what == PTZ_ALL) sprintf(b, "M%.2f,%.2f;", p, t); else sprintf(b, "M%d:%.2f,%.2f,%.4f,%.4f;", what, p, t, z, f);
  g_log += b; return "";
}
inline bool ptzStop(uint32_t n, uint32_t, uint8_t what = PTZ_ALL) {
  if (stale(n)) { g_log += "s!"; return false; }
  if (what & PTZ_HEAD) g_run = -1;
  g_log += what == PTZ_ALL ? std::string("S;") : "S" + std::to_string(what) + ";"; return true;
}
inline const char* ptzRun(int b, int step, bool only, bool eye) { if (b < 0 || b >= 10) return "bank"; if (b == 8) return "empty"; if (b == 7) return "no_module"; g_run = b; char z[40]; sprintf(z, "R%d,%d,%d,%d;", b, step, only, eye); g_log += z; return ""; }
inline bool ptzSee(float, float, uint32_t) { g_log += "E;"; return true; }
