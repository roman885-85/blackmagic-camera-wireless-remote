#include "camera_extras.h"

#include <Preferences.h>

#include "bmd_protocol.h"
#include "camera_ble.h"
#include "camera_control.h"
#include "camera_state.h"
#include "camera_store.h"
#include "json_util.h"

// ---- фокус A/B/C. Pocket 4K положення фокуса не повідомляє, тож міст веде оцінку сам: «присвоїти» (0.0) — знає точно,
// «прибавити» — додає до відомого, автофокус — забуває. Записати точку можна, коли положення відоме (після
// встановлення шкалою «Положення» чи переходу до точки). Перехід — абсолютними значеннями 25 разів на секунду з
// плавним початком і кінцем (як фокус-пулер), за час «перехід» (0,2–10 с).
static float s_slot[3] = {NAN, NAN, NAN};
static float s_t = 1.5f;
static bool s_fmove = false;
static float s_from = 0, s_to = 0;
static uint32_t s_f0 = 0, s_fdur = 0, s_fLast = 0;
static bool s_internal = false;                 // пакет від самого двигуна фокуса — не перебиває перехід

// ---- блокування під час запису: змінюють лише фокус/діафрагму/зум (0.x), екран (3.x/4.x/5.x), слейт (12.x), голову
// (11.x) і сам запис (10.1); експозиція, формат, кодек, колір, звук — ні (випадкове натискання не зіпсує дубль)
static bool s_lock = false;

// ---- сцени: групи параметрів (маска)
struct Key { uint8_t cat, param, group; };
enum : uint8_t { G_EXPO = 1, G_WB = 2, G_ND = 4, G_FMT = 8, G_IMG = 16, G_AUDIO = 32, G_SCREEN = 64 };
static const Key SCENE_KEYS[] = {
  {1, 14, G_EXPO}, {1, 13, G_EXPO}, {1, 11, G_EXPO}, {1, 12, G_EXPO}, {0, 3, G_EXPO},
  {1, 2, G_WB}, {1, 16, G_ND},
  {1, 9, G_FMT}, {10, 0, G_FMT},
  {1, 7, G_IMG}, {1, 8, G_IMG}, {1, 15, G_IMG}, {8, 0, G_IMG}, {8, 1, G_IMG}, {8, 2, G_IMG}, {8, 3, G_IMG}, {8, 4, G_IMG}, {8, 5, G_IMG}, {8, 6, G_IMG},
  {2, 0, G_AUDIO}, {2, 1, G_AUDIO}, {2, 2, G_AUDIO}, {2, 3, G_AUDIO}, {2, 4, G_AUDIO}, {2, 5, G_AUDIO}, {2, 6, G_AUDIO},
  {4, 1, G_SCREEN}, {4, 2, G_SCREEN}, {4, 3, G_SCREEN}, {4, 5, G_SCREEN}, {4, 0, G_SCREEN}, {3, 3, G_SCREEN},
};
static const int SCENES = 10;
static uint8_t s_sceneN[SCENES], s_sceneMask[SCENES];

static void saveF() {
  Preferences p; p.begin("camx", false);
  p.putBytes("slots", s_slot, sizeof(s_slot)); p.putFloat("t", s_t); p.putBool("lock", s_lock);
  p.end();
}
void extrasBegin() {
  Preferences p; p.begin("camx", false);
  if (p.isKey("slots") && p.getBytesLength("slots") == sizeof(s_slot)) p.getBytes("slots", s_slot, sizeof(s_slot));
  s_t = p.getFloat("t", 1.5f); s_lock = p.getBool("lock", false);
  for (int i = 0; i < SCENES; i++) {
    char k[4] = {'s', (char)('0' + i), 0};
    if (p.isKey(k) && p.getBytesLength(k) >= 2) { uint8_t hdr[2]; p.getBytes(k, hdr, 2); s_sceneMask[i] = hdr[0]; s_sceneN[i] = hdr[1]; }
    else { s_sceneMask[i] = 0; s_sceneN[i] = 0; }
  }
  p.end();
}

static bool sendFocus(float v) { s_internal = true; const bool ok = camSetFocus(v); s_internal = false; return ok; }

void extrasTick() {
  if (!s_fmove) return;
  const uint32_t now = millis();
  if (now - s_fLast < 40) return;
  s_fLast = now;
  float u = s_fdur ? (float)(now - s_f0) / s_fdur : 1;
  if (u >= 1) { sendFocus(s_to); s_fmove = false; return; }
  const float e = u < 0.5f ? 2 * u * u : 1 - powf(-2 * u + 2, 2) / 2;   // плавно рушає й плавно зупиняється
  sendFocus(s_from + (s_to - s_from) * e);
}

bool extrasLockActive() { return s_lock && g_cam.recording; }
bool extrasLocked(const uint8_t* d) {
  if (d[2] != 0 || !s_lock || !g_cam.recording) return false;
  const uint8_t cat = d[4], param = d[5];
  return !(cat == 0 || cat == 3 || cat == 4 || cat == 5 || cat == 11 || cat == 12 || (cat == 10 && param == 1));
}

void extrasTrack(const uint8_t* d) {
  if (d[2] != 0) return;                               // не «зміна параметра»
  const uint8_t cat = d[4], param = d[5], op = d[7];
  if (cat == 0 && param == 0) {                        // фокус: оцінка положення; рука перебиває перехід
    const float v = bmd::fromFixed16((int16_t)(d[8] | (d[9] << 8)));
    if (op == bmd::ASSIGN) g_cam.focusNorm = constrain(v, 0.0f, 1.0f);
    else if (!isnan(g_cam.focusNorm)) g_cam.focusNorm = constrain(g_cam.focusNorm + v, 0.0f, 1.0f);
    if (!s_internal) s_fmove = false;
  }
  if (cat == 0 && param == 1) g_cam.focusNorm = NAN;    // автофокус — положення невідоме
}

// Колір (8.x), звук (2.x) і свій екран (4.x) Pocket 4K виконує, але не повідомляє — у сховищі їх немає, і до 23.12.2026 вони
// мовчки випадали з пресета. Їх присилає клієнт зі своєї пам’яті заданих значень: extra = hex [cat, param, type, len, дані…].
// Після повернення пресета клієнт дізнається, що саме повернуто, з поля "loaded" (той самий формат).
static String s_loaded;
static bool s_hasLoaded = false;

static bool inGroups(uint8_t cat, uint8_t param, uint8_t mask) {
  for (const Key& k : SCENE_KEYS) if (k.cat == cat && k.param == param) return (k.group & mask) != 0;
  return false;
}
static bool silent(uint8_t cat, uint8_t param) { uint8_t t, l, d[1]; return !storeRaw(cat, param, &t, d, sizeof(d), &l); }
static int hexAt(const String& s, size_t byte) {
  auto v = [](char c) { return c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : 0; };
  return v(s[byte * 2]) << 4 | v(s[byte * 2 + 1]);
}

static String sceneSave(int i, uint8_t mask, const String& extra) {
  if (i < 0 || i >= SCENES) return "scene: 0..9";
  uint8_t blob[600]; size_t u = 2; uint8_t n = 0;
  for (const Key& k : SCENE_KEYS) {
    if (!(k.group & mask)) continue;
    // затвор: лише той вигляд (градуси чи частка секунди), що діє зараз, — інакше старе значення другого переб’є його при поверненні
    if (k.cat == 1 && (k.param == 11 || k.param == 12) && storeSeqOf(1, k.param) < storeSeqOf(1, 23 - k.param)) continue;
    uint8_t type = 0, len = 0, data[56];
    if (!storeRaw(k.cat, k.param, &type, data, sizeof(data), &len) || !len || u + 4 + len > sizeof(blob)) continue;
    blob[u++] = k.cat; blob[u++] = k.param; blob[u++] = type; blob[u++] = len; memcpy(blob + u, data, len); u += len; n++;
  }
  const size_t have = extra.length() / 2;
  for (size_t o = 0; o + 4 <= have;) {
    const uint8_t cat = hexAt(extra, o), param = hexAt(extra, o + 1), type = hexAt(extra, o + 2), len = hexAt(extra, o + 3);
    if (len > 56 || o + 4 + len > have) break;
    if (len && inGroups(cat, param, mask) && silent(cat, param) && u + 4 + len <= sizeof(blob)) {
      blob[u++] = cat; blob[u++] = param; blob[u++] = type; blob[u++] = len;
      for (uint8_t k = 0; k < len; k++) blob[u++] = hexAt(extra, o + 4 + k);
      n++;
    }
    o += 4 + len;
  }
  if (!n) return "nothing to save (camera values unknown)";
  blob[0] = mask; blob[1] = n;
  Preferences p; p.begin("camx", false);
  char k[4] = {'s', (char)('0' + i), 0}; p.putBytes(k, blob, u);
  p.end();
  s_sceneMask[i] = mask; s_sceneN[i] = n;
  return "";
}
static String sceneLoad(int i) {
  if (i < 0 || i >= SCENES || !s_sceneN[i]) return "empty";
  if (g_cam.ble != BleState::Connected) return "no camera";
  uint8_t blob[600];
  Preferences p; p.begin("camx", true);
  char k[4] = {'s', (char)('0' + i), 0};
  const size_t len = p.getBytes(k, blob, sizeof(blob));
  p.end();
  int sent = 0, blocked = 0;
  s_loaded = ""; s_loaded.reserve(400);
  const uint32_t until = millis() + 3000;            // черга зайнята — чекаємо, але не довше 3 с на всю сцену
  for (size_t u = 2; u + 4 <= len;) {
    const uint8_t cat = blob[u], param = blob[u + 1], type = blob[u + 2], n = blob[u + 3];
    if (u + 4 + n > len) break;
    // зебра, фокус-асист, псевдоколір — лише на екрані камери: старий пресет міг пам’ятати їх і для HDMI, тобто для ефіру
    if (cat == 4 && param == 1 && n == 4) { blob[u + 6] = (blob[u + 4] | blob[u + 5]) ? 0x01 : 0x1F; blob[u + 7] = 0; }
    const bmd::Packet pk = bmd::build(cat, param, type, bmd::ASSIGN, blob + u + 4, n);
    if (extrasLocked(pk.data)) blocked++;
    else {
      bool ok = cameraSend(pk);
      while (!ok && g_cam.ble == BleState::Connected && millis() < until) { delay(30); ok = cameraSend(pk); }
      if (ok) {
        sent++;
        if (silent(cat, param)) for (int k = 0; k < 4 + n; k++) { char h[3]; snprintf(h, sizeof(h), "%02x", blob[u + k]); s_loaded += h; }
      }
    }
    u += 4 + n;
    delay(15);                                         // даємо черзі Bluetooth розійтися
  }
  if (blocked && !sent) return "locked";
  s_hasLoaded = true;
  return "";
}

String extrasOp(const std::function<String(const char*)>& arg, const std::function<bool(const char*)>& has) {
  if (has("focus")) {
    const String op = arg("focus");
    const int slot = arg("slot").toInt();
    if (op == "set") { s_fmove = false; return sendFocus(constrain(arg("v").toFloat(), 0.0f, 1.0f)) ? "" : "no camera"; }
    if (op == "t") { s_t = constrain(arg("v").toFloat(), 0.2f, 10.0f); saveF(); return ""; }
    if (slot < 0 || slot > 2) return "slot: 0..2";
    if (op == "store") { if (isnan(g_cam.focusNorm)) return "focus unknown"; s_slot[slot] = g_cam.focusNorm; saveF(); return ""; }
    if (op == "clear") { s_slot[slot] = NAN; saveF(); return ""; }
    if (op == "go") {
      if (isnan(s_slot[slot])) return "empty";
      if (g_cam.ble != BleState::Connected) return "no camera";
      s_to = s_slot[slot];
      if (isnan(g_cam.focusNorm)) { sendFocus(s_to); return ""; }   // звідки — невідомо: одразу в точку
      s_from = g_cam.focusNorm; s_f0 = millis(); s_fdur = (uint32_t)(s_t * 1000); s_fLast = 0; s_fmove = true;
      return "";
    }
    return "focus: set / t / store / clear / go";
  }
  if (has("scene")) {
    const String op = arg("scene"); const int i = arg("i").toInt();
    if (op == "save") return sceneSave(i, (uint8_t)constrain(arg("groups").toInt(), 1, 127), arg("extra"));
    if (op == "load") return sceneLoad(i);
    if (op == "clear") {
      if (i < 0 || i >= SCENES) return "scene: 0..9";
      Preferences p; p.begin("camx", false); char k[4] = {'s', (char)('0' + i), 0}; p.remove(k); p.end();
      s_sceneN[i] = s_sceneMask[i] = 0; return "";
    }
    return "scene: save / load / clear";
  }
  if (has("lock")) { s_lock = arg("lock") == "1"; saveF(); return ""; }
  return "";
}

String extrasJson() {
  String s; s.reserve(320);
  s += "{\"focus\":{\"pos\":"; if (isnan(g_cam.focusNorm)) s += "null"; else s += String(g_cam.focusNorm, 3);
  s += ",\"slots\":[";
  for (int i = 0; i < 3; i++) { if (i) s += ','; if (isnan(s_slot[i])) s += "null"; else s += String(s_slot[i], 3); }
  s += "],\"t\":"; s += String(s_t, 1); s += ",\"moving\":"; s += s_fmove ? "true" : "false";
  s += "},\"scenes\":[";
  for (int i = 0; i < SCENES; i++) { if (i) s += ','; s += '['; s += s_sceneN[i]; s += ','; s += s_sceneMask[i]; s += ']'; }
  s += "],\"lockRec\":"; s += s_lock ? "true" : "false";
  s += ",\"locked\":"; s += (s_lock && g_cam.recording) ? "true" : "false";
  s += ",\"extra\":true";                              // пресет приймає значення, яких камера не повідомляє
  if (s_hasLoaded) { s += ",\"loaded\":\""; s += s_loaded; s += '"'; s_hasLoaded = false; s_loaded = String(); }
  s += '}';
  return s;
}
