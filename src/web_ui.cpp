#include "web_ui.h"

#include <Update.h>
#include <esp_system.h>

#include "camera_ble.h"
#include "camera_store.h"
#include "display_ui.h"
#include "camera_control.h"
#include "camera_state.h"
#include "config.h"
#include "json_util.h"
#include "mem.h"
#include "net_watch.h"
#include "fz.h"
#include "fz_store.h"
#include "version.h"
#include "ptz.h"
#include "camera_models.h"
#include "camera_extras.h"
#include "http_server.h"
#include "web_assets.h"
#include "ui_engine.h"
#include "web_page.h"
#include "wifi_manager.h"


static void corsHeaders() {
  http::sendHeader("Access-Control-Allow-Origin", "*");
  http::sendHeader("Cache-Control", "no-store");
}

static void sendJson(int code, const String& body) {
  corsHeaders();
  http::send(code, "application/json", body);
}

// Ответ на предварительный запрос браузера (CORS preflight); true — запрос обработан
static bool preflight() {
  if (http::method() != http::OPTIONS) return false;
  corsHeaders();
  // ці три потрібні лише тут (раніше йшли з кожною відповіддю)
  http::sendHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
  http::sendHeader("Access-Control-Allow-Headers", "Content-Type");
  http::sendHeader("Access-Control-Allow-Private-Network", "true");
  http::sendHeader("Access-Control-Max-Age", "600");
  http::send(204);
  return true;
}

static void appendNum(String& s, const char* key, bool valid, double v, int decimals = 0) {
  s += '"'; s += key; s += "\":";
  if (valid) s += String(v, decimals); else s += "null";
  s += ',';
}

static void handleStatus() {
  String s = "{";
  s += "\"ble\":\""; s += bleStateName(g_cam.ble); s += "\",";
  s += "\"recording\":"; s += g_cam.recording ? "true" : "false"; s += ',';
  appendNum(s, "iso", g_cam.iso > 0, g_cam.iso);
  appendNum(s, "shutterAngle", g_cam.shutterAngleX100 > 0, g_cam.shutterAngleX100 / 100.0, 2);
  appendNum(s, "shutterSpeed", g_cam.shutterSpeed > 0, g_cam.shutterSpeed);
  appendNum(s, "wbKelvin", g_cam.wbKelvin > 0, g_cam.wbKelvin);
  appendNum(s, "wbTint", true, g_cam.wbTint);
  float f = apertureFNumber();
  appendNum(s, "fNumber", !isnan(f), f, 2);
  appendNum(s, "irisNorm", !isnan(g_cam.apertureNorm), g_cam.apertureNorm, 3);
  appendNum(s, "focus", !isnan(g_cam.focusNorm), g_cam.focusNorm, 3);
  appendNum(s, "gainDb", g_cam.gainDb != INT8_MIN, g_cam.gainDb);
  s += "\"camera\":"; jsonEscapeAppend(s, g_cam.cameraName); s += ',';
  s += "\"error\":"; jsonEscapeAppend(s, g_cam.lastError); s += ',';
  s += "\"ip\":"; jsonEscapeAppend(s, wifiIp().c_str());
  s += '}';
  sendJson(200, s);
}

// ---------- Прозрачный мост: состояние камеры и сырые пакеты ----------
// GET /api/state[?since=<seq>&epoch=<epoch>] — всё, что изменилось с прошлого запроса
static void handleState() {
  const uint32_t epoch = storeEpoch();
  uint32_t since = strtoul(http::arg("since").c_str(), nullptr, 10);
  if (!http::hasArg("epoch") || (uint32_t)strtoul(http::arg("epoch").c_str(), nullptr, 10) != epoch) since = 0;

  String s;
  s.reserve(2048);
  s += "{\"epoch\":"; s += epoch;
  s += ",\"seq\":"; s += storeSeq();
  s += ",\"ble\":\""; s += bleStateName(g_cam.ble); s += "\"";
  s += ",\"camera\":"; jsonEscapeAppend(s, g_cam.cameraName);
  s += ",\"model\":"; jsonEscapeAppend(s, cameraModel());
  s += ",\"proto\":"; jsonEscapeAppend(s, cameraProtocol());
  const uint8_t st = cameraStatusFlags();
  s += ",\"status\":"; if (st == 0xFF) s += "null"; else s += st;
  uint8_t tc[4];
  s += ",\"tc\":";
  if (cameraTimecodeRaw(tc)) {
    char h[12];
    snprintf(h, sizeof(h), "\"%02x%02x%02x%02x\"", tc[0], tc[1], tc[2], tc[3]);
    s += h;
  } else {
    s += "null";
  }
  s += ",\"rx\":"; s += cameraRxCount();
  s += ",\"ip\":"; jsonEscapeAppend(s, wifiIp().c_str());
  s += ",\"name\":"; jsonEscapeAppend(s, wifiName().c_str());
  s += ",\"rec\":"; s += g_cam.recording ? "true" : "false";
  s += ",\"recMs\":"; s += g_cam.recording ? (uint32_t)(millis() - g_cam.recSince) : 0;
  s += ",\"error\":"; jsonEscapeAppend(s, g_cam.lastError);
  s += ",\"items\":";
  storeAppendJson(s, since);
  s += '}';
  sendJson(200, s);
}

static int hexVal(char c) {
  if (c >= '0' && c <= '9') return c - '0';
  if (c >= 'a' && c <= 'f') return c - 'a' + 10;
  if (c >= 'A' && c <= 'F') return c - 'A' + 10;
  return -1;
}

// POST /api/raw (тело — hex) или GET /api/raw?hex=...: отправить камере один или несколько пакетов протокола
static void handleRaw() {
  if (preflight()) return;
  String hex = http::hasArg("hex") ? http::arg("hex") : http::arg("plain");
  uint8_t buf[512];
  size_t n = 0;
  int hi = -1;
  for (size_t i = 0; i < hex.length(); i++) {
    const char c = hex[i];
    if (c == ' ' || c == ',' || c == '\n' || c == '\r' || c == '\t') continue;
    const int v = hexVal(c);
    if (v < 0) { sendJson(400, "{\"ok\":false,\"error\":\"hex expected\"}"); return; }
    if (hi < 0) { hi = v; continue; }
    if (n >= sizeof(buf)) { sendJson(400, "{\"ok\":false,\"error\":\"too long\"}"); return; }
    buf[n++] = (uint8_t)((hi << 4) | v);
    hi = -1;
  }
  if (hi >= 0 || n == 0) { sendJson(400, "{\"ok\":false,\"error\":\"empty or odd hex\"}"); return; }
  const int r = cameraSendRaw(buf, n);
  if (r > 0) {
    String body = "{\"ok\":true,\"packets\":";
    body += r;
    body += '}';
    sendJson(200, body);
  } else if (r == -1) {
    sendJson(400, "{\"ok\":false,\"error\":\"bad packet layout\"}");
  } else if (r == -3) {
    sendJson(423, "{\"ok\":false,\"error\":\"locked\"}");     // налаштування заблоковано під час запису
  } else if (r == -4) {
    sendJson(503, "{\"ok\":false,\"error\":\"busy\"}");       // черга на камеру повна — клієнт повторить
  } else {
    sendJson(409, "{\"ok\":false,\"error\":\"camera not connected\"}");
  }
}

// /api/resync — запросить у камеры все значения заново
static void handleResync() {
  if (preflight()) return;
  const bool ok = cameraResync();
  sendJson(ok ? 200 : 409, ok ? "{\"ok\":true}" : "{\"ok\":false,\"error\":\"camera not connected\"}");
}

// /api/power?on=1|0 — включить или выключить подключённую камеру
static void handlePower() {
  if (preflight()) return;
  if (!http::hasArg("on")) { sendJson(400, "{\"ok\":false,\"error\":\"on=1|0 expected\"}"); return; }
  const bool ok = cameraPower(http::arg("on").toInt() != 0);
  sendJson(ok ? 200 : 409, ok ? "{\"ok\":true}" : "{\"ok\":false,\"error\":\"camera not connected\"}");
}

// ---------- Снимок экрана платы: /api/screen (сцена) и /api/screen?real=1 (память матрицы) — BMP 320×240 ----------
static const size_t SCREEN_ROW = 320 * 3;
static void screenSink(const uint16_t* px, int y, int h, bool swapped, void* ctx) {
  uint8_t* row = (uint8_t*)ctx;                    // рядок — з купи лише на час знімка (не 960 Б статики назавжди)
  for (int r = 0; r < h; r++) {
    for (int x = 0; x < 320; x++) {
      uint16_t v = px[r * 320 + x];
      if (swapped) v = (uint16_t)((v >> 8) | (v << 8));
      row[x * 3 + 0] = (uint8_t)((v & 0x1F) << 3);          // B
      row[x * 3 + 1] = (uint8_t)(((v >> 5) & 0x3F) << 2);   // G
      row[x * 3 + 2] = (uint8_t)((v >> 11) << 3);           // R
    }
    http::sendPart(row, SCREEN_ROW);
  }
}
static void handleScreen() {
  const uint32_t img = 320 * 3 * 240, total = 54 + img;
  uint8_t hdr[54] = {'B', 'M'};
  auto put32 = [&](int o, uint32_t v) { hdr[o] = v; hdr[o + 1] = v >> 8; hdr[o + 2] = v >> 16; hdr[o + 3] = v >> 24; };
  put32(2, total); put32(10, 54); put32(14, 40); put32(18, 320); put32(22, (uint32_t)-240);   // высота < 0 — строки сверху вниз
  hdr[26] = 1; hdr[28] = 24; put32(34, img);
  uint8_t* row = (uint8_t*)malloc(SCREEN_ROW);
  if (!row) { sendJson(503, "{\"ok\":false,\"error\":\"busy\"}"); return; }
  http::sendHeader("Cache-Control", "no-store");
  http::beginParts(200, "image/bmp", total);
  http::sendPart(hdr, sizeof(hdr));
  ui::capture(http::hasArg("real"), screenSink, row);
  http::endParts();
  free(row);
}

// ---------- Обновление прошивки по Wi-Fi: POST /update?key=<пароль точки моста>, поле файла firmware ----------
// Пример: curl -F firmware=@firmware.bin "http://bmpcc.local/update?key=<пароль точки доступу>"   (или tools/ota.sh)
static const char* s_otaWhy = "";                 // чому зараз не можна: recording / moving / fz_busy
static bool s_otaOk = false, s_otaAuth = false, s_otaFail = false;
static void handleUpdateDone() {
  corsHeaders();
  http::sendHeader("Connection", "close");
  if (s_otaFail) { s_otaFail = false; uiOtaProgress(-1); http::send(500, "application/json", "{\"ok\":false,\"error\":\"no memory for update\"}"); return; }
  if (*s_otaWhy) { String s = "{\"ok\":false,\"error\":\""; s += s_otaWhy; s += "\"}"; http::send(409, "application/json", s); return; }
  if (!s_otaAuth) { http::send(403, "application/json", "{\"ok\":false,\"error\":\"key required\"}"); return; }
  http::send(s_otaOk ? 200 : 500, "application/json", s_otaOk ? "{\"ok\":true,\"rebooting\":true}" : "{\"ok\":false,\"error\":\"update failed\"}");
  delay(400);
  if (s_otaOk) bridgeRestart(Why::Update, "[OTA] new firmware");
  uiOtaProgress(-1);
}

// ---- версії й оновлення блока FZ-1
static String versionJson() {
  String s; s.reserve(420);
  s += "{\"ok\":true,\"device\":\"bmpcc-bridge\",\"board\":\"esp32-32e\",\"version\":\"" BRIDGE_VERSION "\",\"defaultKey\":"; s += wifiKeyDefault() ? "true" : "false";
  s += ",\"uptime\":"; s += millis() / 1000;
  s += ",\"trial\":"; s += otaTrial() ? "true" : "false";      // перший запуск після оновлення: ще може повернутися попередня
  const fz::Image im = fz::imageCheck();
  s += ",\"fzImage\":"; if (im.ok) { s += "\""; s += im.ver; s += "\""; } else s += "null";
  const fz::State& f = fz::state();
  s += ",\"fz\":{\"present\":"; s += f.present ? "true" : "false";
  s += ",\"fw\":"; s += f.present && !f.boot.on ? f.info.got ? f.info.fw : f.st.at ? f.st.b[8] : 0 : 0;
  s += ",\"version\":"; if (f.present && !f.boot.on && f.info.got) { s += "\""; s += f.info.ver; s += "\""; } else s += "null";
  s += ",\"loader\":"; s += f.present && f.boot.on ? "true" : "false";
  s += "}}";
  return s;
}
static void sendResult(const char* err, int code = 409) {
  if (!*err) { sendJson(200, "{\"ok\":true}"); return; }
  String s = "{\"ok\":false,\"error\":\""; s += err; s += "\"}";
  sendJson(code, s);
}
// POST old=…&new=… — свій ключ (пароль точки моста й оновлення)
static void handleKey() {
  if (http::arg("old") != wifiKey()) { sendResult("key", 403); return; }
  sendResult(wifiSetKey(http::arg("new")) ? "" : "bad_key", 400);
}
// GET /api/ptz/air — результат перевірки радіо (fz.h, camera_ble.h); ?points=82.0.4.4;…&n=100 — частка вдалих спроб у точках;
// ?beacon=own|unit&pwr=0..4&ms=200..5000 — модуль моста чи блока шле оголошення Bluetooth, ESP32 міряє їхню силу. Нічого не зберігається.
static void handleAir() {
  if (http::hasArg("points")) { sendResult(ptzAirPoints(http::arg("points").c_str(), http::hasArg("n") ? http::arg("n").toInt() : 100)); return; }
  if (http::hasArg("beacon")) {
    const int ms = constrain(http::hasArg("ms") ? http::arg("ms").toInt() : 1000, 200, 5000);
    if (!cameraEar(ms + 300)) { sendResult("camera"); return; }
    sendResult(ptzAirBeacon(http::arg("beacon") == "unit", http::hasArg("pwr") ? http::arg("pwr").toInt() : 4, ms));
    return;
  }
  const int cap = 3200;
  struct Mem { char* p = (char*)malloc(3200); ~Mem() { free(p); } } m;
  if (!m.p) { sendJson(503, "{\"ok\":false,\"error\":\"busy\"}"); return; }
  int k = snprintf(m.p, cap, "{\"air\":");
  ptzAirJson(m.p + k, cap - k - 260);
  k += strlen(m.p + k);
  k += snprintf(m.p + k, cap - k, ",\"ear\":");
  k += cameraEarJson(m.p + k, cap - k - 2);
  snprintf(m.p + k, cap - k, "}");
  sendJson(200, m.p);
}
// GET /api/fz — стан; ?mode=0..2&smoothZoom=0..10&smoothFocus=&speedZoom=&speedFocus=&accel=&lang=&reverseZoom=0|1&reverseFocus= —
// змінити (зберігає сам блок); reverse — мотор стоїть розвернутим і має крутити навпаки;
// ?update=start — ще раз передати збережений образ, ?update=cancel — не чекати блок
// кого стосується «рух» чи «стоп»: who=head — голови, who=lens — зуму й фокуса; без параметра — усього
static uint8_t ptzWho() {
  const String w = http::arg("who");
  return w == "head" ? PTZ_HEAD : w == "lens" ? PTZ_LENS : PTZ_ALL;
}

static void handleFz() {
  static const char* const KEYS[fz::K_COUNT] = {"mode", "smoothZoom", "smoothFocus", "speedZoom", "speedFocus", "accel", "lang", "reverseZoom", "reverseFocus"};
  const char* err = ""; bool any = false;
  for (uint8_t k = 0; k < fz::K_COUNT && !*err; k++)
    if (http::hasArg(KEYS[k])) { any = true; const long v = http::arg(KEYS[k]).toInt(); err = v < 0 || v > 65535 ? "value" : ptzLensSet(k, (uint16_t)v); }
  if (http::hasArg("update")) {
    any = true;
    if (http::arg("key") != wifiKey()) { sendResult("key", 403); return; }
    err = ptzLensUpdate(http::arg("update") != "cancel");
  }
  if (any) { sendResult(err); return; }
  struct Mem { char* p = (char*)malloc(1400); ~Mem() { free(p); } } m;
  if (!m.p) { sendJson(503, "{\"ok\":false,\"error\":\"busy\"}"); return; }
  ptzFzJson(m.p, 1400);
  sendJson(200, m.p);
}
// POST /api/fz/update?key=… — файл .fz1 (як є або формою): міст зберігає, перевіряє й одразу передає блоку; хід — у «upd» стану
static const char* s_fzErr = "";
static bool handleFzChunk(const uint8_t* d, size_t n, size_t done, size_t total, bool first, bool last) {
  if (first) {
    s_fzErr = http::arg("key") != wifiKey() ? "key" : g_cam.recording ? "recording" : ptzBusy() ? "moving" : fz::updating() ? "busy"
              : total > FZ_IMAGE_MAX + 1024 ? "size" : !fzStoreBegin() ? "store" : "";
    return true;
  }
  if (*s_fzErr) return true;                       // причину вже знаємо — дочитуємо тіло, щоб клієнт отримав відповідь
  if (n && !fzStoreWrite(d, n)) s_fzErr = "size";
  if (last && !total) s_fzErr = "broken";
  return true;
}
static void handleFzDone() {
  corsHeaders();
  String ver;
  if (!*s_fzErr) { const fz::Image im = fz::imageCheck(); if (!im.ok) s_fzErr = im.err; else { ver = im.ver; if (http::arg("start") != "0") s_fzErr = ptzLensUpdate(true); } }
  String s = "{\"ok\":"; s += *s_fzErr ? "false" : "true";
  if (*s_fzErr) { s += ",\"error\":\""; s += s_fzErr; s += '"'; }
  if (ver.length()) { s += ",\"version\":\""; s += ver; s += "\",\"stored\":true"; }
  s += '}';
  http::send(!*s_fzErr ? 200 : !strcmp(s_fzErr, "key") ? 403 : 409, "application/json", s);
}
// Тіло — файл прошивки (multipart від curl -F або просто байти); сервер віддає його шматками
static bool handleUpdateChunk(const uint8_t* d, size_t n, size_t done, size_t total, bool first, bool last) {
  if (first) {                                     // підготовка: тіло ще не читалося, пам’ять вільна
    s_otaAuth = http::arg("key") == wifiKey();
    s_otaOk = false; s_otaWhy = "";
    if (s_otaAuth && http::arg("force") != "1") s_otaWhy = g_cam.recording ? "recording" : ptzBusy() ? "moving" : fz::updating() ? "fz_busy" : "";
    if (*s_otaWhy) s_otaAuth = false;                // під час запису, руху голови чи оновлення FZ-1 — не зараз
    if (s_otaAuth) {
      Serial.printf("[OTA] start, %u bytes\n", (unsigned)total);
      uiOtaProgress(0);
      if (!Update.begin(UPDATE_SIZE_UNKNOWN)) { Update.printError(Serial); s_otaAuth = false; s_otaFail = true; }
    }
    return true;
  }
  if (!s_otaAuth) return true;                     // чужий ключ — дочитуємо тіло, відповідь 403
  if (n && Update.write((uint8_t*)d, n) != n) { Update.printError(Serial); return false; }
  if (n && total) uiOtaProgress((int)min<size_t>(99, done * 100 / total));
  if (last) {
    if (!total) { Update.abort(); s_otaOk = false; }     // обрив з’єднання
    else s_otaOk = Update.end(true);
    Serial.printf("[OTA] %s, %u bytes\n", s_otaOk ? "ok" : "FAILED", (unsigned)done);
    uiOtaProgress(s_otaOk ? 100 : -1);
  }
  return true;
}

const char* resetReasonText() {
  switch (esp_reset_reason()) {
    case ESP_RST_POWERON: return "power-on";
    case ESP_RST_EXT: return "external pin";
    case ESP_RST_SW: return "software restart";
    case ESP_RST_PANIC: return "panic (crash)";
    case ESP_RST_INT_WDT: return "interrupt watchdog";
    case ESP_RST_TASK_WDT: return "task watchdog";
    case ESP_RST_WDT: return "other watchdog";
    case ESP_RST_DEEPSLEEP: return "deep sleep";
    case ESP_RST_BROWNOUT: return "brownout (power dip)";
    case ESP_RST_SDIO: return "sdio";
    default: return "unknown";
  }
}

// ---------- Настройка Wi-Fi ----------
static void handleWifiStatus() {
  const WifiLink st = wifiLinkState();
  const char* state = st == WifiLink::Connected ? "connected" : st == WifiLink::Connecting ? "connecting"
                    : st == WifiLink::Failed ? "failed" : "ap_only";
  String s = "{\"state\":\""; s += state; s += "\",";
  s += "\"saved\":"; jsonEscapeAppend(s, wifiSavedSsid().c_str()); s += ',';
  s += "\"reason\":"; jsonEscapeAppend(s, wifiReasonText()); s += ',';
  s += "\"staIp\":"; jsonEscapeAppend(s, wifiStaIp().c_str()); s += ',';
  s += "\"apIp\":"; jsonEscapeAppend(s, wifiApIp().c_str()); s += ',';
  s += "\"rssi\":"; s += wifiRssi(); s += ',';
  s += "\"channel\":"; s += wifiChannel(); s += ',';      // канал Wi-Fi: щоб розвести частоти голови (nRF24) і Wi-Fi
  s += "\"roam\":"; wifiRoamJson(s); s += ',';                // «завжди найсильніша точка»: перевірок, переходів, рівні точок
  s += "\"host\":\"" MDNS_NAME ".local\"}";
  sendJson(200, s);
}

static void handleWifiScan() {
  String s;
  if (wifiScanJson(s)) sendJson(200, s);
  else sendJson(200, "{\"running\":true,\"networks\":[]}");
}

static void handleWifiSave() {
  const String ssid = http::arg("ssid");
  const String pass = http::arg("pass");
  if (ssid.isEmpty() || ssid.length() > 32) {
    sendJson(400, "{\"ok\":false,\"error\":\"network name must be 1..32 characters\"}");
    return;
  }
  if (pass.length() > 63 || (pass.length() > 0 && pass.length() < 8)) {
    sendJson(400, "{\"ok\":false,\"error\":\"password must be 8..63 characters (or empty for an open network)\"}");
    return;
  }
  wifiSave(ssid, pass);
  sendJson(200, "{\"ok\":true}");
}

static void handleWifiForget() {
  wifiForget();
  sendJson(200, "{\"ok\":true}");
}

// /api/cmd?a=<action>&v=<value>[&t=<tint>]
static void handleCmd() {
  const String a = http::arg("a");
  const String v = http::arg("v");
  bool ok = false;
  String err;

  if (a == "record")            ok = camRecord(v.toInt() != 0);
  else if (a == "record_toggle") ok = camRecordToggle();
  else if (a == "iso")          ok = camSetIso(v.toInt());
  else if (a == "iso_step")     ok = camIsoStep(v.toInt());
  else if (a == "shutter")      ok = camSetShutterAngle(v.toFloat());   // градусы
  else if (a == "shutter_speed") ok = camSetShutterSpeed(v.toInt());    // 50 = 1/50
  else if (a == "shutter_step") ok = camShutterStep(v.toInt());
  else if (a == "wb")           ok = camSetWhiteBalance(v.toInt(), http::hasArg("t") ? http::arg("t").toInt() : g_cam.wbTint);
  else if (a == "wb_step")      ok = camWbStep(v.toInt());
  else if (a == "tint_step")    ok = camTintStep(v.toInt());
  else if (a == "awb")          ok = camAutoWhiteBalance();
  else if (a == "iris")         ok = camSetIrisNorm(v.toFloat());       // 0..1
  else if (a == "fstop")        ok = camSetIrisF(v.toFloat());          // 2.8
  else if (a == "iris_step")    ok = camIrisStep(v.toInt());
  else if (a == "airis")        ok = camAutoIris();
  else if (a == "focus")        ok = camSetFocus(v.toFloat());          // 0..1
  else if (a == "focus_step")   ok = camFocusStep(v.toFloat());
  else if (a == "af")           ok = camAutoFocus();
  else if (a == "gain")         ok = camSetGain(v.toInt());
  else if (a == "pin") {
    ok = v.length() == 6 && cameraSubmitPin(v.toInt());
    if (!ok) err = "camera is not waiting for PIN or PIN is not 6 digits";
  } else if (a == "forget") {
    cameraForgetPairing();
    ok = true;
  } else {
    sendJson(400, "{\"ok\":false,\"error\":\"unknown action\"}");
    return;
  }

  if (!ok && err.isEmpty()) err = "camera not ready (not connected, or its current value is not known yet)";
  if (ok) {
    sendJson(200, "{\"ok\":true}");
  } else {
    String body = "{\"ok\":false,\"error\":\"";
    body += err;
    body += "\"}";
    sendJson(409, body);
  }
}

void webBegin() {
  // Полный клиент (clients/web, gzip во флеше): на «/» и по путям модулей
  for (size_t i = 0; i < WEB_ASSET_COUNT; i++) {
    auto serve = [i] {
      http::sendHeader("Cache-Control", "no-cache");      // браузер щоразу перепитує, а ми відповідаємо 304 без тіла
      http::sendHeader("ETag", WEB_ASSETS_ETAG);
      if (http::header("If-None-Match") == WEB_ASSETS_ETAG) { http::send(304); return; }
      http::sendHeader("Content-Encoding", "gzip");
      http::send(200, WEB_ASSETS[i].mime, WEB_ASSETS[i].data, WEB_ASSETS[i].len);
    };
    http::on(WEB_ASSETS[i].path, http::GET, serve);
    if (i == 0) http::on("/", http::GET, serve);   // index.html
  }
  http::on("/api/status", http::GET, handleStatus);
  http::on("/api/cmd", http::ANY, handleCmd);
  http::on("/api/state", http::GET, handleState);
  http::on("/api/raw", http::ANY, handleRaw);
  http::on("/api/power", http::ANY, handlePower);
  http::on("/api/resync", http::ANY, handleResync);
  http::on("/api/screen", http::GET, handleScreen);
  http::onBody("/update", handleUpdateChunk, handleUpdateDone);
  http::on("/api/version", http::GET, [] { sendJson(200, versionJson()); });
  http::on("/api/key", http::POST, handleKey);
  http::on("/api/fz", http::ANY, handleFz);
  http::onBody("/api/fz/update", handleFzChunk, handleFzDone);
  http::on("/api/ui", http::GET, [] { sendJson(uiDebugGo(http::arg("go")) ? 200 : 400, "{\"ok\":true}"); });
  // ---- поворотна голова (nRF24): стан, рух, стоп, сирий пакет, налаштування радіо, прийом, сканер ефіру
  http::on("/api/ptz", http::GET, [] { sendJson(200, ptzStatusJson()); });
  // who=head — лише голова, who=lens — лише зум і фокус; без нього — усе разом
  http::on("/api/ptz/move", http::GET, [] {
    const uint32_t seq = strtoul(http::arg("seq").c_str() ? http::arg("seq").c_str() : "0", nullptr, 10);
    const char* err = ptzMove(http::arg("pan").toFloat(), http::arg("tilt").toFloat(), http::arg("zoom").toFloat(), seq, 0, http::remoteAddr(),
                              http::arg("focus").toFloat(), ptzWho());
    if (!*err) { sendJson(200, "{\"ok\":true}"); return; }
    if (!strcmp(err, "stale")) { sendJson(200, "{\"ok\":true,\"stale\":true}"); return; }   // спізнилася — не помилка
    String s = "{\"ok\":false,\"error\":\""; s += err; s += "\"}";
    sendJson(409, s);
  });
  http::on("/api/ptz/stop", http::GET, [] {
    ptzStop(strtoul(http::arg("seq").c_str() ? http::arg("seq").c_str() : "0", nullptr, 10), http::remoteAddr(), ptzWho());
    sendJson(200, "{\"ok\":true}");
  });
  // блок FZ-1: ?axis=zoom|focus&pos=0..1[&speed=0.01..100][&smooth=0..10] — у положення між межами;
  // ?stop=1 — швидкий стоп обох кілець, ?axis=…&stop=1 — плавно зупинити одне, друге їде далі
  http::on("/api/ptz/lens", http::GET, [] {
    const String ax = http::arg("axis");
    const bool stop = http::hasArg("stop");
    const int axis = stop && !ax.length() ? -1 : ax == "zoom" || ax == "0" ? 0 : ax == "focus" || ax == "1" ? 1 : 2;
    const char* err = stop && axis >= 0 ? ptzLensRest(axis) : ptzLens(axis, http::arg("pos").toFloat(), http::hasArg("speed") ? http::arg("speed").toFloat() / 100 : 0.6f,
                              http::hasArg("smooth") ? http::arg("smooth").toInt() : -1);
    if (!*err) { sendJson(200, "{\"ok\":true}"); return; }
    String s = "{\"ok\":false,\"error\":\""; s += err; s += "\"}";
    sendJson(409, s);
  });
  http::on("/api/ptz/raw", http::POST, [] {
    String hex = http::arg("plain");
    uint8_t buf[32]; int n = 0, hi = -1; bool bad = false;
    for (size_t i = 0; i < hex.length() && !bad; i++) {
      const char c = hex[i];
      const int v = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
      if (v < 0) { if (!isspace((unsigned char)c) && c != ':' && c != ',') bad = true; continue; }
      if (hi < 0) hi = v; else { if (n >= 32) bad = true; else buf[n++] = (uint8_t)(hi << 4 | v); hi = -1; }
    }
    if (bad || hi >= 0 || !n) { sendJson(400, "{\"ok\":false,\"error\":\"hex, 1..32 bytes\"}"); return; }
    const char* r = ptzSendRaw(buf, (uint8_t)n);
    String s = "{\"ok\":"; s += strcmp(r, "ok") == 0 ? "true" : "false"; s += ",\"result\":\""; s += r; s += "\"}";
    sendJson(strcmp(r, "no_module") == 0 ? 409 : 200, s);
  });
  http::on("/api/ptz/config", http::ANY, [] {
    const String err = ptzConfigure([](const char* k) { return http::arg(k); }, [](const char* k) { return http::hasArg(k); });
    if (err.length()) { String s = "{\"ok\":false,\"error\":"; jsonEscapeAppend(s, err.c_str()); s += '}'; sendJson(400, s); return; }
    sendJson(200, ptzStatusJson());
  });
  // межі підключеної камери: база моделей + об’єктив (probe=1 — визначити межі діафрагми заново)
  // фокус A/B/C, сцени, блокування під час запису (camera_extras.cpp)
  http::on("/api/camx", http::GET, [] {
    const String err = extrasOp([](const char* k) { return http::arg(k); }, [](const char* k) { return http::hasArg(k); });
    if (err.length()) { String s = "{\"ok\":false,\"error\":"; jsonEscapeAppend(s, err.c_str()); s += '}'; sendJson(409, s); return; }
    sendJson(200, extrasJson());
  });
  http::on("/api/limits", http::GET, [] { if (http::arg("probe") == "1") lensProbeNow(); sendJson(200, limitsJson()); });
  // рух за програмою: банки 0..9 (людям — 1..10), точки, пуск, повтор, нуль, калібрування
  http::on("/api/ptz/bank", http::GET, [] { sendJson(200, ptzBankJson(http::arg("bank").toInt())); });
  http::on("/api/ptz/point", http::ANY, [] {
    const int b = http::arg("bank").toInt();
    // id — номер натискання: відповідь загубилась чи запит запізнився, і той самий прийшов удруге — дію вже зроблено, лише відповідаємо
    static uint32_t s_done[8]; static uint8_t s_doneAt = 0;
    const uint32_t id = http::hasArg("id") ? (uint32_t)strtoul(http::arg("id").c_str() ? http::arg("id").c_str() : "0", nullptr, 10) : 0;
    if (id) for (uint32_t v : s_done) if (v == id) { sendJson(200, ptzBankJson(b)); return; }
    const String err = ptzPointOp(b, http::arg("op"), http::hasArg("i") ? http::arg("i").toInt() : -1,
                                  [](const char* k) { return http::arg(k); }, [](const char* k) { return http::hasArg(k); });
    if (err.length()) { String s = "{\"ok\":false,\"error\":"; jsonEscapeAppend(s, err.c_str()); s += '}'; sendJson(400, s); return; }
    if (id) s_done[s_doneAt++ & 7] = id;
    sendJson(200, ptzBankJson(b));
  });
  http::on("/api/ptz/run", http::GET, [] {
    // seq — номер, як у move/stop: усе, що клієнт слав голові досі, більше не діє; «стоп» із більшим номером уже прийшов — не пускаємо
    if (http::hasArg("seq") && !ptzStop(strtoul(http::arg("seq").c_str() ? http::arg("seq").c_str() : "0", nullptr, 10), http::remoteAddr(), PTZ_HEAD)) { sendJson(200, "{\"ok\":true,\"stale\":true}"); return; }
    const char* err = ptzRun(http::arg("bank").toInt(), http::hasArg("step") ? http::arg("step").toInt() : 0, http::arg("only") == "1", http::arg("eye") == "1");
    if (*err) { String s = "{\"ok\":false,\"error\":\""; s += err; s += "\"}"; sendJson(409, s); return; }
    sendJson(200, ptzStatusJson());
  });
  http::on("/api/ptz/loop", http::GET, [] { ptzSetLoop(http::arg("on") == "1"); sendJson(200, ptzStatusJson()); });
  http::on("/api/ptz/zero", http::GET, [] { ptzPut(0, 0); sendJson(200, ptzStatusJson()); });
  http::on("/api/ptz/pos", http::GET, [] {           // голова зараз стоїть саме тут (?pan=&tilt=)
    if (!http::hasArg("pan") || !http::hasArg("tilt")) { sendJson(400, "{\"ok\":false,\"error\":\"pan, tilt\"}"); return; }
    ptzPut(http::arg("pan").toFloat(), http::arg("tilt").toFloat());
    sendJson(200, ptzStatusJson());
  });
  http::on("/api/ptz/see", http::GET, [] {           // за картинкою голова age мс тому була тут (потоком — BMPCC Link 'E')
    const bool ok = http::hasArg("pan") && http::hasArg("tilt") && ptzSee(http::arg("pan").toFloat(), http::arg("tilt").toFloat(), http::arg("age").toInt());
    sendJson(200, ok ? "{\"ok\":true,\"used\":true}" : "{\"ok\":true,\"used\":false}");
  });
  http::on("/api/ptz/cal", http::GET, [] {           // ?pan=&tilt= °/с на 8-й ступені, ?reset=1 — заводські; ?idle=0|1, ?creep=, ?creepPan= — доведення
    if (http::hasArg("pan") || http::hasArg("tilt") || http::arg("reset") == "1") ptzSetCal(http::arg("pan").toFloat(), http::arg("tilt").toFloat(), http::arg("reset") == "1");
    if (http::hasArg("idle") || http::hasArg("creep") || http::hasArg("creepPan"))
      ptzSetTune(http::hasArg("idle") ? (int)http::arg("idle").toInt() : -1, http::hasArg("creepPan") ? http::arg("creepPan").toFloat() : NAN, http::hasArg("creep") ? http::arg("creep").toFloat() : NAN);
    sendJson(200, ptzStatusJson());
  });
  http::on("/api/ptz/listen", http::GET, [] { ptzListen(http::arg("on") == "1"); sendJson(200, ptzStatusJson()); });
  http::on("/api/ptz/rx", http::GET, [] { sendJson(200, ptzRxJson(strtoul(http::arg("since").c_str(), nullptr, 10))); });
  http::on("/api/ptz/air", http::ANY, handleAir);
  http::on("/api/ptz/scan", http::GET, [] { sendJson(200, ptzScanJson(http::hasArg("sweeps") ? http::arg("sweeps").toInt() : 3)); });
  http::on("/api/blepause", http::GET, [] {          // діагностика співіснування Wi-Fi/Bluetooth
    extern volatile bool g_bleScanPaused;
    g_bleScanPaused = http::arg("on") == "1";
    sendJson(200, g_bleScanPaused ? "{\"paused\":true}" : "{\"paused\":false}");
  });
  // Діагностика пам’яті (01.12.2026): час роботи, причина останнього перезапуску, купа (вільно / мінімум / найбільший
  // блок) і запас стеку кожної задачі в байтах — щоб підрізати стеки й ловити нестачу пам’яті за цифрами, а не на око.
  http::on("/api/diag", http::GET, [] {
    // Пам’ять — звичайна (DRAM, див. mem.h): dram — зараз, dramBig — найбільший шматок, dramMin — мінімум від запуску,
    // dramLow — мінімум від останнього ?reset=1 (замір кожні 5 мс). withIram — старе «heap» (з IRAM) лише для порівняння.
    static const char* const TASKS[] = {"loopTask", "ui", "ble", "ptz", "link", "httpd", "nimble_host", "mdns", "tiT", "wifi",
                                        "esp_timer", "ping", "btController", "sys_evt", "IDLE0", "IDLE1"};
    char b[112];
    String s;
    s.reserve(1100);
    const uint32_t low = g_heapLow;
    if (http::arg("reset") == "1") g_heapLow = UINT32_MAX;
    snprintf(b, sizeof b, "{\"uptime\":%lu,\"reset\":\"%s\",\"dram\":%u,\"dramBig\":%u,", (unsigned long)(millis() / 1000), resetReasonText(),
             (unsigned)dramFree(), (unsigned)dramBig());
    s += b;
    snprintf(b, sizeof b, "\"dramMin\":%u,\"dramLow\":%u,\"withIram\":%u,\"stackFree\":{", (unsigned)dramMin(), (unsigned)low, (unsigned)ESP.getFreeHeap());
    s += b;
    bool first = true;
    for (const char* t : TASKS) {
      TaskHandle_t h = xTaskGetHandle(t);
      if (!h) continue;
      snprintf(b, sizeof b, "%s\"%s\":%u", first ? "" : ",", t, (unsigned)uxTaskGetStackHighWaterMark(h));
      s += b;
      first = false;
    }
    s += "}";
    // чому «рветься» чи «залипає»: черга камери й обриви Bluetooth, «стоп» голови, перепідключення Wi-Fi
    s += ",\"camera\":"; s += cameraDiagJson();
    s += ",\"ptz\":"; s += ptzDiagJson(http::arg("reset") == "1");
    snprintf(b, sizeof b, ",\"wifiReconnects\":%lu,\"memDrops\":%lu,\"lastRestart\":\"%s\"}", (unsigned long)netWatchKicks(),
             (unsigned long)netWatchMemDrops(), netWatchLastRestart());
    s += b;
    sendJson(200, s);
  });
  http::on("/api/uistats", http::GET, [] {             // диагностика экрана: частота кадрів, час рендера, частка надісланих плиток
    const ui::Stats st = ui::stats();
    char b[384];                                          // panel — пам’ять екрана (перевірок, хибних…); slide — перехід між сторінками: останній, час у мкс (ui_engine.h)
    snprintf(b, sizeof(b), "{\"fps\":%.1f,\"frames\":%u,\"renderUs\":%u,\"lastFrameUs\":%u,\"tilesSent\":%u,\"tilesTotal\":%u,"
             "\"panel\":{\"read\":%s,\"checks\":%u,\"wrong\":%u,\"redraws\":%u,\"inits\":%u},\"slide\":{\"count\":%u,\"frames\":%u,\"us\":%u,\"late\":%u,\"gapUs\":%u}}",
             st.fps, (unsigned)st.frames, (unsigned)st.renderUs, (unsigned)st.lastFrameUs, (unsigned)st.tilesSent, (unsigned)st.tilesTotal,
             st.read ? "true" : "false", (unsigned)st.checks, (unsigned)st.wrong, (unsigned)st.redraws, (unsigned)st.inits,
             (unsigned)st.slides, (unsigned)st.slideFrames, (unsigned)st.slideUs, (unsigned)st.slideLate, (unsigned)st.slideGapUs);
    sendJson(200, b);
  });
  http::on("/wifi", http::GET, [] { http::send(200, "text/html; charset=utf-8", (const uint8_t*)WIFI_HTML, strlen_P(WIFI_HTML)); });
  http::on("/api/wifi", http::GET, handleWifiStatus);
  http::on("/api/wifi/scan", http::GET, handleWifiScan);
  http::on("/api/wifi/save", http::ANY, handleWifiSave);
  http::on("/api/wifi/forget", http::ANY, handleWifiForget);
  http::onNotFound([] {
    if (preflight()) return;
    http::send(404, "text/plain", "Not found");
  });
  http::begin(80);
}

void webLoop() {}   // сервер працює у власній задачі (esp_http_server)
