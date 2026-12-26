#include "camera_models.h"

#include <Preferences.h>

#include "camera_ble.h"
#include "camera_control.h"
#include "camera_state.h"
#include "camera_store.h"
#include "json_util.h"

// Джерела (documents.blackmagicdesign.com/UserManuals/…, сторінки PDF; звірено з текстом посібників 01.12.2026):
//  Pocket Cinema Camera (березень 2025): ISO 100–25 600 кроком 1/3 (с. 36, 54–56), кут 5–360° (с. 52), баланс 2500–
//  10000 K кроком 50, відтінок ±50 (с. 57, 162), ND лише в 6K Pro: прозорий/2/4/6 (с. 61); Cinema Camera (липень 2026):
//  як Pocket (с. 43, 63, 66); PYXIS (серпень 2026): 6K — як Pocket, 12K — 125–3200 (с. 25, 45); URSA Mini (березень
//  2025): Pro 12K — 125–3200, 4.6K G2 — 200–3200, кут 11,25–360° (с. 36, 66, 87), ND 2/4/6; URSA Broadcast G2 (листопад
//  2025): підсилення −12…+36 dB, кут 11,25–360° (с. 62, 83, 86), ND; URSA Cine (вересень 2026): 200–3200 (с. 70, 98), ND.
//  Протокол (усі): витримка — від частоти кадрів до 1/5000; частоти проєкту 24/25/30/50/60 (+ m-rate).
static const CamModel MODELS[] = {
  {"p4k", "Pocket Cinema Camera 4K", "Pocket Cinema Camera 4K", 100, 25600, 0, 0, 5, 120, false, true},
  {"p6k", "Pocket Cinema Camera 6K / G2 / Pro", "Pocket Cinema Camera 6K", 100, 25600, 0, 0, 5, 120, true, true},
  {"pyxis12k", "PYXIS 12K", "PYXIS 12K", 125, 3200, 0, 0, 5, 112, false, true},
  {"pyxis6k", "PYXIS 6K", "PYXIS", 100, 25600, 0, 0, 5, 120, false, true},
  {"cc6k", "Cinema Camera 6K", "Cinema Camera 6K", 100, 25600, 0, 0, 5, 120, false, true},
  {"ubg2", "URSA Broadcast G2", "URSA Broadcast", 0, 0, -12, 36, 11.25f, 150, true, true},
  {"ucine", "URSA Cine", "URSA Cine", 200, 3200, 0, 0, 11.25f, 240, true, true},
  {"ump12k", "URSA Mini Pro 12K", "12K", 125, 3200, 0, 0, 11.25f, 240, true, true},
  {"ump46g2", "URSA Mini Pro 4.6K G2", "URSA Mini", 200, 3200, 0, 0, 11.25f, 240, true, true},
};
static const CamModel GENERIC = {"generic", "", "", 100, 25600, 0, 0, 5, 240, false, false};
static const int32_t ISO_THIRDS[] = {100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200,
                                     4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600};

static bool containsCi(const char* hay, const char* needle) {
  const size_t n = strlen(needle);
  if (!n) return false;
  for (const char* p = hay; *p; p++) if (strncasecmp(p, needle, n) == 0) return true;
  return false;
}

const CamModel& camModel() {
  const char* m = cameraModel();
  if (!m || !m[0]) return MODELS[0];                 // ще не повідомила — як Pocket 4K (найчастіша)
  for (const CamModel& x : MODELS) if (containsCi(m, x.match)) return x;
  return GENERIC;
}

int camIsoList(int32_t* out, int max) {
  const CamModel& m = camModel();
  if (!m.isoMax) return 0;
  int n = 0;
  for (int32_t v : ISO_THIRDS) if (v >= m.isoMin && v <= m.isoMax && n < max) out[n++] = v;
  return n;
}

// ---- об’єктив: назва (12.9), фокусна (0.7), межі діафрагми (AV при 0.3 = 0 і 0.3 = 1)
static char s_lensName[48] = "";
static int s_focal = 0;
static float s_avLo = 3.0f, s_avHi = 8.92f;           // типові f/2.8–f/22, поки не визначено
static bool s_known = false, s_probeReq = false;
static uint32_t s_rev = 1;
static char s_lensKey[12] = "";                       // ключ NVS (хеш назви [+ фокусна])
enum : uint8_t { L_IDLE, L_WAIT, L_OPEN, L_CLOSE };
static uint8_t s_lp = L_IDLE;
static uint32_t s_lt0 = 0, s_lStable = 0, s_lensSeen = 0;
static float s_lLast = NAN, s_lFrom = NAN, s_lLo = NAN, s_lOrig = NAN;

static uint32_t fnv(const char* s, int extra) {
  uint32_t h = 2166136261u;
  for (; *s; s++) { h ^= (uint8_t)*s; h *= 16777619u; }
  h ^= (uint32_t)extra; h *= 16777619u;
  return h;
}
static int focalNow() {
  // 0.7 — фокусна, мм (int16); зі сховища значень (сирі байти: type 2, len 2+)
  uint8_t d[8]; uint8_t type = 0, len = 0;
  if (!storeRaw(0, 7, &type, d, sizeof(d), &len) || len < 2) return 0;
  return (int16_t)(d[0] | (d[1] << 8));
}
static bool loadRange(const char* key) {
  Preferences p;
  if (!p.begin("lens", true)) return false;
  bool ok = false;
  if (p.isKey(key) && p.getBytesLength(key) == 8) { float v[2]; p.getBytes(key, v, 8); if (v[1] - v[0] > 0.3f) { s_avLo = v[0]; s_avHi = v[1]; ok = true; } }
  p.end();
  return ok;
}
static void saveRange(const char* key) {
  Preferences p; p.begin("lens", false);
  float v[2] = {s_avLo, s_avHi}; p.putBytes(key, v, 8);
  p.end();
}
static void setKey(char* out, const char* name, int focal) { snprintf(out, 12, "%08lx", (unsigned long)fnv(name, focal)); }

bool lensIrisRange(float& lo, float& hi) { lo = s_avLo; hi = s_avHi; return s_known; }
void lensProbeNow() { s_probeReq = true; }
uint32_t limitsRev() { return s_rev; }

// Пробування (01.12.2026, LUMIX 35-100 на Pocket 4K): нове f камера повідомляє через 1–4 с і одразу кінцеве; чекаємо,
// поки значення 0,7 с не міняється (до 8 с).
static bool settled(uint32_t now, float& v) {
  v = g_cam.apertureAV;
  if (isnan(v)) return false;
  if (isnan(s_lLast) || fabsf(v - s_lLast) > 0.01f) { s_lLast = v; s_lStable = now; return false; }
  return now - s_lStable > 700 && fabsf(v - s_lFrom) > 0.01f;
}

void lensTick() {
  static uint32_t s_last = 0;
  const uint32_t now = millis();
  if (now - s_last < 100) return;
  s_last = now;
  if (g_cam.ble != BleState::Connected) { s_lp = L_IDLE; return; }
  char name[48] = "";
  storeText(12, 9, name, sizeof(name));
  const int focal = focalNow();
  if (strcmp(name, s_lensName) != 0 || focal != s_focal) {       // інший об’єктив чи фокусна
    strlcpy(s_lensName, name, sizeof(s_lensName)); s_focal = focal; s_rev++; s_lensSeen = now;
    s_lp = L_IDLE; s_known = false;
    if (name[0]) {
      char kf[12], kn[12];
      setKey(kf, name, focal); setKey(kn, name, -1);
      // за фокусною — точніше (у зумів зі змінною світлосилою); нема — за назвою; нема й того — визначити (новий об’єктив)
      if (loadRange(kf) || loadRange(kn)) { s_known = true; strlcpy(s_lensKey, kf, sizeof(s_lensKey)); }
      else { strlcpy(s_lensKey, kf, sizeof(s_lensKey)); if (!s_probeReq) { s_probeReq = true; s_lt0 = now; } }
    }
  }
  switch (s_lp) {
    case L_IDLE:
      if (s_probeReq && name[0] && !isnan(g_cam.apertureAV) && !g_cam.recording && now - s_lensSeen > 2000) {
        s_probeReq = false; s_lOrig = s_lFrom = g_cam.apertureAV; s_lLast = NAN; s_lt0 = now;
        camSetIrisNorm(0); s_lp = L_OPEN; s_rev++;
      }
      break;
    case L_OPEN: {
      float v;
      if (settled(now, v) || now - s_lt0 > 8000) {
        s_lLo = isnan(s_lLast) ? s_lFrom : s_lLast;
        s_lFrom = s_lLo; s_lLast = NAN; s_lt0 = now;
        camSetIrisNorm(1); s_lp = L_CLOSE;
      }
      break;
    }
    case L_CLOSE: {
      float v;
      if (settled(now, v) || now - s_lt0 > 8000) {
        const float hi = isnan(s_lLast) ? s_lFrom : s_lLast;
        if (hi - s_lLo > 0.3f) {
          s_avLo = s_lLo; s_avHi = hi; s_known = true;
          char kn[12]; setKey(kn, s_lensName, -1);
          saveRange(s_lensKey); saveRange(kn);
        }
        camSetIrisNorm(constrain((s_lOrig - s_avLo) / (s_avHi - s_avLo), 0.0f, 1.0f));   // повернути, як було
        s_lp = L_IDLE; s_rev++;
      }
      break;
    }
  }
}

String limitsJson() {
  const CamModel& m = camModel();
  String s;
  s.reserve(640);
  s += "{\"rev\":"; s += s_rev;
  s += ",\"model\":"; jsonEscapeAppend(s, cameraModel());
  s += ",\"id\":\""; s += m.id; s += "\",\"title\":"; jsonEscapeAppend(s, m.title);
  s += ",\"verified\":"; s += m.verified ? "true" : "false";
  s += ",\"iso\":[";
  int32_t iso[25]; const int n = camIsoList(iso, 25);
  for (int i = 0; i < n; i++) { if (i) s += ','; s += iso[i]; }
  s += "],\"gain\":[";
  if (m.gainMax > m.gainMin) for (int g = m.gainMin, k = 0; g <= m.gainMax; g += 2, k++) { if (k) s += ','; s += g; }
  s += "],\"kelvin\":[2500,10000,50],\"tint\":[-50,50]";
  uint8_t d[8]; uint8_t type = 0, len = 0;
  int fps = 0;
  if (storeRaw(1, 9, &type, d, sizeof(d), &len) && len >= 2) fps = (int16_t)(d[0] | (d[1] << 8));
  s += ",\"shutter\":["; s += fps > 0 ? fps : 24; s += ",5000]";
  s += ",\"angle\":["; s += String(m.angleMin, 2); s += ",360]";
  s += ",\"fps\":[24,25,30,50,60],\"sensorFpsMax\":"; s += m.sensorFpsMax;
  s += ",\"nd\":"; s += m.nd ? "[0,2,4,6]" : "[]";
  s += ",\"lens\":{\"name\":"; jsonEscapeAppend(s, s_lensName);
  s += ",\"focal\":"; s += s_focal;
  s += ",\"av\":["; s += String(s_avLo, 2); s += ','; s += String(s_avHi, 2);
  s += "],\"f\":["; s += String(powf(2, s_avLo / 2), 1); s += ','; s += String(powf(2, s_avHi / 2), 1);
  s += "],\"known\":"; s += s_known ? "true" : "false";
  s += ",\"probing\":"; s += (s_lp != L_IDLE) ? "true" : "false";
  s += "}}";
  return s;
}
