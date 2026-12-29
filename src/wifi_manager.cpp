#include "wifi_manager.h"

#include <ESPmDNS.h>
#include <Preferences.h>
#include <WiFi.h>

#include "config.h"
#include "json_util.h"

#include <esp_wifi.h>

// ---- Буфери Wi-Fi (01.12.2026). Ядро Arduino запускає Wi-Fi з 32 динамічними буферами передачі й 32 прийому
// (~1,6 КБ кожен): під потоком пакетів драйвер разом забирав 30–48 КБ, а вільно в мосту ~60 КБ — і падало що завгодно,
// куди влучала нестача (екран, Bluetooth, ping, веб-сервер). Ядро не дає задати числа, тож перехоплюємо esp_wifi_init
// (ключ компонувальника -Wl,--wrap=esp_wifi_init у platformio.ini) і ставимо свої: трафік моста — дрібні JSON і одна
// сторінка, 10/12 буферів досить із запасом (BA-вікно прийому 6 ≤ 10).
extern "C" esp_err_t __real_esp_wifi_init(const wifi_init_config_t* config);
extern "C" esp_err_t __wrap_esp_wifi_init(const wifi_init_config_t* config) {
  wifi_init_config_t c = *config;
  c.static_rx_buf_num = 4;
  // 02.12.2026: з 10 динамічними буферами прийому оновлення по Wi-Fi ніколи не доходило: після 0,15–0,7 МБ прийом
  // «глух» на 18+ с (ні даних, ні пінгу роутера), поки не перепідключитись. Буфери тримають разом вікно Block Ack (6),
  // черга TCP (6) і позачергові сегменти TCP (до 4) — 10 замало, усе стає. З 32: 1,56 МБ за 26 с, найдовша пауза
  // 0,7 с, пам’ять 20–29 КБ. 20 — запас над 16 і не 32 (динамічні беруться лише на час прийому).
  c.dynamic_rx_buf_num = 20;
  c.tx_buf_type = 1;            // динамічні буфери передачі
  c.static_tx_buf_num = 0;
  c.dynamic_tx_buf_num = 12;
  c.cache_tx_buf_num = 4;       // не може бути 0
  Serial.printf("[WiFi] buffers: rx %d+%d, tx %d, ampdu rx %d, ba win %d (core default 8+32, 32)\n", c.static_rx_buf_num, c.dynamic_rx_buf_num,
                c.dynamic_tx_buf_num, c.ampdu_rx_enable, c.rx_ba_win);
  return __real_esp_wifi_init(&c);
}

static const uint32_t CONNECT_TIMEOUT_MS = 20000;  // сколько ждём сеть, прежде чем поднять свою точку
static const uint32_t AP_IDLE_OFF_MS = 15000;      // свою точку гасим, если сеть есть, а клиентов на точке нет

static Preferences s_prefs;
static String s_ssid, s_pass;
static bool s_apUp = false;
static uint32_t s_connectStart = 0;
static uint32_t s_lostSince = 0;
static uint32_t s_apIdleSince = 0;
static volatile uint16_t s_lastReason = 0;
// Повтор подключения робимо самі: вбудований автоповтор Arduino (setAutoReconnect) перезапускає спробу лише після
// частини причин розриву (≥200 і AUTH_EXPIRE). Якщо спроба скінчилась, напр., 15 (4WAY_HANDSHAKE_TIMEOUT) чи 4
// (ASSOC_EXPIRE) — а під сильною завадою так і буває, — він здається, і STA лишається відключеною назавжди.
// 01.12.2026: пульт голови (Si24R1, 2410 МГц) у режимі безперервної передачі поруч розірвав Wi-Fi моста; після
// вимкнення пульта міст хвилинами показував «підключення» і так і не підключився — допоміг лише перезапуск.
static const uint32_t RETRY_MS = 15000;            // як часто пробувати знову, поки мережі немає
static const uint32_t DOWN_RESTART_MS = 300000;    // мережа була й зникла на 5 хв (і на своїй точці нікого) — перезапуск
static uint32_t s_lastBeginAt = 0;
static uint32_t s_downSince = 0;
static bool s_everConnected = false;
static volatile bool s_mdnsRestart = false;
// Пока STA пытается подключиться (например, к сети с неверным паролем), поиск сетей не стартует.
// Поэтому на время поиска попытки подключения приостанавливаются (s_scanPaused), потом возобновляются.
static bool s_scanPaused = false;
static uint32_t s_scanTouched = 0;     // когда последний раз просили результат поиска

static void onWifiEvent(arduino_event_id_t event, arduino_event_info_t info) {
  switch (event) {
    case ARDUINO_EVENT_WIFI_STA_GOT_IP:
      Serial.printf("[WiFi] connected to '%s', IP %s, channel %d\n", s_ssid.c_str(), WiFi.localIP().toString().c_str(), (int)WiFi.channel());
      s_lastReason = 0;
      s_everConnected = true;
      s_mdnsRestart = true;
      break;
    case ARDUINO_EVENT_WIFI_STA_DISCONNECTED: {
      const uint16_t r = info.wifi_sta_disconnected.reason;
      if (r != s_lastReason) Serial.printf("[WiFi] STA disconnected, reason=%u\n", r);
      s_lastReason = r;
      break;
    }
    case ARDUINO_EVENT_WIFI_STA_LOST_IP:
      Serial.println("[WiFi] lost IP (DHCP lease not renewed)");
      break;
    default:
      break;
  }
}

static void startMdns() {
  MDNS.end();
  if (MDNS.begin(wifiName().c_str())) {
    MDNS.addService("http", "tcp", 80);
    // Своя служба: клиенты (Mac/Windows/Android) ищут именно её, не завися от того, умеет ли система разрешать *.local
    MDNS.addService("bmpcc", "tcp", 80);
    MDNS.addServiceTxt("bmpcc", "tcp", "name", wifiName().c_str());
    MDNS.addServiceTxt("bmpcc", "tcp", "device", "BMPCC Bridge");
    MDNS.addServiceTxt("bmpcc", "tcp", "api", "1");
  }
}

// Пароль своєї точки — він же ключ оновлення по Wi-Fi. Свій зберігається в NVS і переживає оновлення; поки не заданий — типовий
// із config.h. Так один і той самий образ годиться всім, і чужих паролів у ньому немає.
static String s_key;
const String& wifiKey() {
  if (!s_key.length()) { s_key = s_prefs.getString("key", ""); if (s_key.length() < 8) s_key = AP_PASSWORD; }
  return s_key;
}
bool wifiKeyDefault() { return wifiKey() == AP_PASSWORD; }
bool wifiSetKey(const String& k) {
  if (k.length() < 8 || k.length() > 63) return false;
  for (size_t i = 0; i < k.length(); i++) if (k[i] < 32 || k[i] > 126) return false;
  if (k == wifiKey()) return true;
  if (!s_prefs.putString("key", k)) return false;
  s_key = k;
  if (s_apUp) WiFi.softAP(AP_SSID, s_key.c_str());      // точка піднята — одразу з новим паролем
  return true;
}

static void ensureAp() {
  if (s_apUp) return;
  WiFi.mode(WIFI_AP_STA);  // AP_STA, а не AP: иначе нельзя искать сети для страницы /wifi
  WiFi.softAP(AP_SSID, wifiKey().c_str());
  s_apUp = true;
  s_apIdleSince = 0;
  Serial.printf("[WiFi] AP '%s', IP %s\n", AP_SSID, WiFi.softAPIP().toString().c_str());
}

static void dropAp() {
  if (!s_apUp) return;
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  s_apUp = false;
  Serial.println("[WiFi] AP off (network is up, no clients on AP)");
}

static void staBegin() {
  s_scanPaused = false;
  if (!s_apUp) WiFi.mode(WIFI_STA);
  s_connectStart = millis();
  s_lastBeginAt = s_connectStart;
  s_lostSince = 0;
  s_lastReason = 0;
  WiFi.setAutoReconnect(true);
  WiFi.begin(s_ssid.c_str(), s_pass.c_str());
  Serial.printf("[WiFi] connecting to '%s'\n", s_ssid.c_str());
}

void wifiBegin() {
  s_prefs.begin("wifi", false);
  s_ssid = s_prefs.getString("ssid", STA_SSID);
  s_pass = s_prefs.getString("pass", STA_PASSWORD);

  WiFi.persistent(false);
  WiFi.setHostname(wifiName().c_str());
  WiFi.onEvent(onWifiEvent);
  // У мережі кілька точок доступу з одним іменем. Типовий «швидкий пошук» чіпляється до ПЕРШОЇ почутої (канали йдуть
  // по порядку 1…13), а не до найсильнішої: 24.12.2026 після перезапуску міст сів на точку −75 дБм (канал 6), хоча
  // поруч є −52 дБм (канал 10). Повний пошук + вибір за сигналом (типове сортування) — довше на 1–3 с, зате найкраща.
  WiFi.setScanMethod(WIFI_ALL_CHANNEL_SCAN);

  if (s_ssid.length()) {
    staBegin();
  } else {
    WiFi.setAutoReconnect(false);
    ensureAp();
  }
  startMdns();
  // Важно: при одновременной работе Wi-Fi и Bluetooth не отключать modem sleep (WiFi.setSleep(false) нельзя).
}

static void scanResume() {
  if (!s_scanPaused) return;
  s_scanPaused = false;
  if (s_ssid.length()) {
    WiFi.setAutoReconnect(true);
    WiFi.begin(s_ssid.c_str(), s_pass.c_str());
    s_lastBeginAt = millis();
    Serial.println("[WiFi] scan done, resuming connection");
  }
}

void wifiLoop() {
  static uint32_t last = 0;
  const uint32_t now = millis();
  if (now - last < 500) return;
  last = now;

  if (s_mdnsRestart) {
    s_mdnsRestart = false;
    startMdns();
  }
  if (s_scanPaused && now - s_scanTouched > 8000) {   // поиск бросили, не забрав результат
    if (WiFi.scanComplete() != WIFI_SCAN_RUNNING) WiFi.scanDelete();
    scanResume();
  }
  if (!s_ssid.length()) return;  // сеть не задана — работает только своя точка

  const bool connected = WiFi.status() == WL_CONNECTED;
  // свій повтор підключення (див. RETRY_MS) — не під час пошуку мереж
  if (connected) {
    s_downSince = 0;
  } else {
    if (!s_downSince) s_downSince = now;
    if (!s_scanPaused && now - s_lastBeginAt > RETRY_MS && WiFi.scanComplete() != WIFI_SCAN_RUNNING) {
      s_lastBeginAt = now;
      Serial.printf("[WiFi] still not connected (status %d, reason %u) — retrying '%s'\n", (int)WiFi.status(), (unsigned)s_lastReason, s_ssid.c_str());
      WiFi.disconnect(false, false);              // лише STA; своя точка (якщо піднята) лишається
      WiFi.begin(s_ssid.c_str(), s_pass.c_str());
    }
    if (s_everConnected && now - s_downSince > DOWN_RESTART_MS && WiFi.softAPgetStationNum() == 0) {
      Serial.println("[WiFi] network lost for 5 min — restart");
      delay(100);
      ESP.restart();
    }
  }
  if (!s_apUp) {
    if (connected) {
      s_lostSince = 0;
    } else if (!s_lostSince) {
      s_lostSince = now;
    } else if (now - s_lostSince > CONNECT_TIMEOUT_MS) {
      Serial.println("[WiFi] network unavailable, starting own AP");
      ensureAp();
    }
  } else if (connected && WiFi.softAPgetStationNum() == 0) {
    if (!s_apIdleSince) s_apIdleSince = now;
    else if (now - s_apIdleSince > AP_IDLE_OFF_MS) {
      dropAp();
      s_lostSince = 0;
    }
  } else {
    s_apIdleSince = 0;
  }
}

String wifiStaIp() {
  return WiFi.status() == WL_CONNECTED ? WiFi.localIP().toString() : String("");
}

String wifiApIp() { return s_apUp ? WiFi.softAPIP().toString() : String(""); }

String wifiIp() {
  if (WiFi.status() == WL_CONNECTED) return WiFi.localIP().toString();
  if (s_apUp) return WiFi.softAPIP().toString();
  return "no network";
}

String wifiSavedSsid() { return s_ssid; }
void wifiKick() {                                  // перепідключення від сторожа мережі — враховуємо як спробу
  s_lastBeginAt = millis();
  WiFi.reconnect();
}
int wifiChannel() { return WiFi.status() == WL_CONNECTED ? (int)WiFi.channel() : 0; }

WifiLink wifiLinkState() {
  if (WiFi.status() == WL_CONNECTED) return WifiLink::Connected;
  if (!s_ssid.length()) return WifiLink::ApOnly;
  return (millis() - s_connectStart < CONNECT_TIMEOUT_MS) ? WifiLink::Connecting : WifiLink::Failed;
}

const char* wifiReasonText() {
  switch (s_lastReason) {
    case 0:   return "";
    case 201: return "network not found";
    case 2:                                   // AUTH_EXPIRE
    case 15:                                  // 4WAY_HANDSHAKE_TIMEOUT
    case 202:                                 // AUTH_FAIL
    case 204: return "wrong password";        // HANDSHAKE_TIMEOUT
    case 205: return "connection failed";
    default:  return "disconnected";
  }
}

int wifiRssi() { return WiFi.status() == WL_CONNECTED ? WiFi.RSSI() : 0; }

void wifiSave(const String& ssid, const String& pass) {
  s_ssid = ssid;
  s_pass = pass;
  s_prefs.putString("ssid", ssid);
  s_prefs.putString("pass", pass);
  ensureAp();  // страница настройки должна остаться доступной, даже если пароль окажется неверным
  WiFi.disconnect(false);
  staBegin();
}

void wifiForget() {
  s_scanPaused = false;
  s_prefs.remove("ssid");
  s_prefs.remove("pass");
  s_ssid = "";
  s_pass = "";
  WiFi.setAutoReconnect(false);
  WiFi.disconnect(false);
  s_lastReason = 0;
  ensureAp();
}

int wifiScanResults(WifiNet* out, int maxOut) {
  s_scanTouched = millis();
  const int n = WiFi.scanComplete();
  if (n == WIFI_SCAN_RUNNING) return -1;
  if (n < 0) {  // поиск не запускался или не удался — (пере)запускаем
    if (s_ssid.length() && WiFi.status() != WL_CONNECTED && !s_scanPaused) {
      s_scanPaused = true;            // остановить попытки подключения, иначе поиск не стартует
      WiFi.setAutoReconnect(false);
      WiFi.disconnect(false);
    }
    WiFi.scanNetworks(true);
    return -1;
  }

  // Одна запись на имя сети (самая сильная); сначала сильные
  const int MAXN = 40;
  int idx[MAXN];
  int cnt = 0;
  for (int i = 0; i < n && cnt < MAXN; i++) {
    String name = WiFi.SSID(i);
    if (!name.length()) continue;
    bool dup = false;
    for (int k = 0; k < cnt; k++) {
      if (WiFi.SSID(idx[k]) == name) {
        if (WiFi.RSSI(i) > WiFi.RSSI(idx[k])) idx[k] = i;
        dup = true;
        break;
      }
    }
    if (!dup) idx[cnt++] = i;
  }
  for (int a = 0; a < cnt; a++)
    for (int b = a + 1; b < cnt; b++)
      if (WiFi.RSSI(idx[b]) > WiFi.RSSI(idx[a])) { int t = idx[a]; idx[a] = idx[b]; idx[b] = t; }

  if (cnt > maxOut) cnt = maxOut;
  for (int k = 0; k < cnt; k++) {
    strlcpy(out[k].ssid, WiFi.SSID(idx[k]).c_str(), sizeof(out[k].ssid));
    out[k].rssi = (int16_t)WiFi.RSSI(idx[k]);
    out[k].open = WiFi.encryptionType(idx[k]) == WIFI_AUTH_OPEN;
  }
  WiFi.scanDelete();
  scanResume();
  return cnt;
}

bool wifiScanJson(String& out) {
  WifiNet nets[40];
  const int cnt = wifiScanResults(nets, 40);
  if (cnt < 0) return false;
  out = "{\"running\":false,\"networks\":[";
  for (int k = 0; k < cnt; k++) {
    if (k) out += ',';
    out += "{\"ssid\":";
    jsonEscapeAppend(out, nets[k].ssid);
    out += ",\"rssi\":";
    out += nets[k].rssi;
    out += ",\"open\":";
    out += nets[k].open ? "true" : "false";
    out += '}';
  }
  out += "]}";
  return true;
}

// Отладка по USB: команда 's' в мониторе запускает поиск сетей и печатает результат
void wifiDebugScan() {
  Serial.println("[WiFi] debug scan...");
  WifiNet nets[24];
  const uint32_t t0 = millis();
  int n;
  while ((n = wifiScanResults(nets, 24)) < 0 && millis() - t0 < 12000) delay(200);
  if (n < 0) {
    Serial.printf("[WiFi] scan: no result in 12 s (scanComplete=%d, status=%d)\n", WiFi.scanComplete(), (int)WiFi.status());
    return;
  }
  Serial.printf("[WiFi] scan: %d networks in %lu ms\n", n, (unsigned long)(millis() - t0));
  for (int i = 0; i < n; i++) Serial.printf("   %-32s %d dBm%s\n", nets[i].ssid, nets[i].rssi, nets[i].open ? " open" : "");
}

// Ім’я читаємо з NVS один раз і тримаємо в пам’яті: його питають екран (раз на 0,4 с) і кожен /api/state —
// читання NVS щоразу гальмувало відповіді й засипало журнал «nvs_get_str … NOT_FOUND», поки ім’я не задане.
static String s_name;
String wifiName() {
  if (s_name.length()) return s_name;
  Preferences p;
  p.begin("wifi", true);
  String n = p.isKey("name") ? p.getString("name", MDNS_NAME) : String(MDNS_NAME);
  p.end();
  n.trim();
  s_name = n.length() ? n : String(MDNS_NAME);
  return s_name;
}

void wifiSetName(const String& name) {
  // имя хоста: латиница, цифры, дефис (как в mDNS)
  String n;
  for (size_t i = 0; i < name.length() && n.length() < 24; i++) {
    const char c = name[i];
    if (isalnum((unsigned char)c)) n += (char)tolower((unsigned char)c);
    else if (c == '-' || c == '_' || c == ' ') n += '-';
  }
  if (!n.length()) n = MDNS_NAME;
  Preferences p;
  p.begin("wifi", false);
  p.putString("name", n);
  p.end();
  s_name = n;
}
