#include "net_watch.h"

#include <WiFi.h>
#include <esp_attr.h>

#include "camera_ble.h"
#include "http_server.h"
#include "mem.h"
#include "ping/ping_sock.h"
#include "wifi_manager.h"

static esp_ping_handle_t s_ping = nullptr;
static volatile uint32_t s_lastPingOk = 0, s_lastHttp = 0;
static uint32_t s_lowHeapSince = 0, s_reconnectAt = 0, s_kicks = 0;
static IPAddress s_gw;

// Причина перезапуску сторожем: пам’ять RTC переживає ESP.restart(); після вмикання живлення там сміття, тому — повні
// 32-бітні мітки. Інакше в /api/diag було лише «software restart», і причину доводилось вгадувати.
static const uint32_t WHY[] = {0x4D454D21, 0x4E455421, 0x43414D21, 0x55535221, 0x55504421};
static const char* const WHY_TXT[] = {"memory", "no network", "camera", "user", "update"};
RTC_NOINIT_ATTR static uint32_t s_why;
static uint32_t s_prevWhy = 0, s_memDrops = 0;
static bool s_dropped = false;
uint32_t netWatchMemDrops() { return s_memDrops; }
const char* netWatchLastRestart() {
  for (int i = 0; i < 5; i++) if (s_prevWhy == WHY[i]) return WHY_TXT[i];
  return "";
}
void bridgeRestart(Why why, const char* log) {
  s_why = WHY[(int)why];
  Serial.printf("[MAIN] restart: %s\n", log);
  cameraBleStop();
  delay(100);
  ESP.restart();
}

void netWatchSawTraffic() { s_lastHttp = millis(); }
static volatile uint32_t s_holdUntil = 0;
void netWatchHold(uint32_t ms) { s_holdUntil = millis() + ms; }
uint32_t netWatchKicks() { return s_kicks; }
uint32_t netWatchPingAgeS() { const int32_t d = (int32_t)(millis() - s_lastPingOk); return d > 0 ? d / 1000 : 0; }

static volatile uint32_t s_pingHit = 0;            // справжня відповідь (s_lastPingOk сторож пересуває й сам, поки мережі немає)
static void onPingOk(esp_ping_handle_t, void*) { s_lastPingOk = s_pingHit = millis(); }
uint32_t netWatchLastSeen() { const uint32_t p = s_pingHit, h = s_lastHttp; return (int32_t)(p - h) > 0 ? p : h; }

// [fast] — «перепитати»: чотири швидкі пінги, перш ніж перепідключати Wi-Fi
static void startPing(IPAddress gw, bool fast = false) {
  if (s_ping) { esp_ping_stop(s_ping); esp_ping_delete_session(s_ping); s_ping = nullptr; }
  esp_ping_config_t cfg = ESP_PING_DEFAULT_CONFIG();
  cfg.target_addr.type = IPADDR_TYPE_V4;
  cfg.target_addr.u_addr.ip4.addr = (uint32_t)gw;
  cfg.count = ESP_PING_COUNT_INFINITE;
  cfg.interval_ms = fast ? 400 : 2000;
  cfg.timeout_ms = fast ? 380 : 1500;
  // Клас «відео» (WMM): роутер відповідає пакетом того ж класу, і відповідь не стоїть у звичайній черзі. 24–25.12.2026: звичайна
  // черга до моста трималась 0,2–0,7 с із хвостами в секунди, відповіді спізнювались чотири рази поспіль — і сторож рвав справний
  // зв’язок (32 перепідключення за ~8 годин роботи, по ~9 с тиші кожне). У класі «голос/відео» тієї ж миті — 60–95 мс.
  cfg.tos = 0xA0;
  cfg.task_stack_size = 3584;     // 2560 було впритул (01.12.2026: вільно 496 Б під навантаженням; тут же падало printf)
  esp_ping_callbacks_t cbs = {};
  cbs.on_ping_success = onPingOk;
  if (esp_ping_new_session(&cfg, &cbs, &s_ping) == ESP_OK) esp_ping_start(s_ping);
  s_gw = gw;
}

void netWatchBegin() {
  s_prevWhy = s_why;
  s_why = 0;
  s_lastPingOk = s_lastHttp = millis();
}

void netWatchLoop() {
  const uint32_t now = millis();
  // пам’ять: звичайної (mem.h) < 4 КБ довше 5 с — Wi-Fi уже не має куди приймати кадри, лише перезапуск. До 02.12.2026
  // тут було getFreeHeap() < 6000 разом з IRAM (~15 КБ) — не спрацьовувало ніколи.
  // З 08.12.2026 спершу, через 1 с, закриваємо веб-з’єднання (не під час оновлення прошивки) — вони тримають найбільше.
  if (dramFree() < 4096) {
    if (!s_lowHeapSince) s_lowHeapSince = now;
    else if (now - s_lowHeapSince > 5000) bridgeRestart(Why::Memory, "[NET] heap exhausted");
    else if (now - s_lowHeapSince > 1000 && !s_dropped && (int32_t)(s_holdUntil - now) <= 0) {
      s_dropped = true;
      s_memDrops++;
      const unsigned n = (unsigned)http::dropClients();
      Serial.printf("[NET] memory low — closed %u web connections\n", n);
    }
  } else { s_lowHeapSince = 0; s_dropped = false; }

  if (WiFi.status() != WL_CONNECTED) { s_lastPingOk = now; return; }      // не підключені — це справа wifi_manager
  const IPAddress gw = WiFi.gatewayIP();
  if ((uint32_t)gw == 0) return;
  if (!s_ping || gw != s_gw) { startPing(gw); s_lastPingOk = now; }
  if ((int32_t)(s_holdUntil - now) > 0) return;  // велика передача — не рвати (див. net_watch.h)
  // Мітки оновлюють інші задачі (пінг, HTTP) — вони можуть бути «новіші» за now; різниця зі знаком, від’ємна = 0.
  // (Без цього беззнакове now − last загорталось у мільярди, і сторож перезапускав міст одразу після старту.)
  const uint32_t last = max((uint32_t)s_lastPingOk, (uint32_t)s_lastHttp);
  const int32_t d = (int32_t)(now - last);
  const uint32_t quiet = d > 0 ? (uint32_t)d : 0;
  // Пінг раз на 2 с. Тиша 8 с (а HTTP теж не йде) — передача Wi-Fi «застрягла»: перепідключаємось (≈2 с), не чаще ніж
  // раз на 20 с. Без цього міст лишався «підключеним», але глухим, доки не перезапустити.
  // З 25.12.2026 — не одразу: чотири загублені пінги ще не «застрягла», тож 3,5 с перепитуємо часто, і рвемо лише після них.
  static bool s_ask = false;
  static uint32_t s_askAt = 0;
  if (quiet > 8000 && !s_ask) { s_ask = true; s_askAt = now; startPing(gw, true); return; }
  if (quiet <= 8000 && s_ask) { s_ask = false; startPing(gw); }
  if (quiet > 8000 && now - s_askAt > 3500 && (!s_reconnectAt || now - s_reconnectAt > 20000)) {
    Serial.printf("[NET] router does not answer %u s — reconnecting Wi-Fi\n", (unsigned)(quiet / 1000));
    s_reconnectAt = now;
    s_kicks++;
    wifiKick();                                   // через wifi_manager: свій повтор (RETRY_MS) не переб’є цю спробу
  }
  if (quiet > 120000) bridgeRestart(Why::NoNet, "[NET] no network 2 min");
}
