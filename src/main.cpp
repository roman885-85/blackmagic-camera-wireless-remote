// BMPCC 4K Bluetooth <-> Wi-Fi bridge
// Плата: ESP32-32E 2.8" (ILI9341V 240x320 + XPT2046)
//
// Камера  <--BLE (рядом с камерой)-->  ESP32  <--Wi-Fi (15+ м)-->  компьютер (браузер / HTTP API)

#include <Arduino.h>

#include "camera_ble.h"
#include "camera_store.h"
#include "camera_state.h"
#include "config.h"
#include "display_ui.h"
#include "link.h"
#include "ptz.h"
#include "camera_models.h"
#include "camera_extras.h"
#include "http_server.h"
#include "mem.h"
#include "net_watch.h"
#include <esp_coexist.h>
#include <WiFi.h>
#include "version.h"
#include "web_ui.h"
#include <esp_ota_ops.h>
#include "wifi_manager.h"

CameraState g_cam;

// Адрес, показываемый на экране платы (в вашей сети, если подключён, иначе своей точки)
String bridgeIp() { return wifiIp(); }

static void ledSet(bool r, bool g, bool b) {
  digitalWrite(PIN_LED_R, r ? LOW : HIGH);
  digitalWrite(PIN_LED_G, g ? LOW : HIGH);
  digitalWrite(PIN_LED_B, b ? LOW : HIGH);
}

static void updateLed() {
  bool blink = (millis() / 400) % 2;
  switch (g_cam.ble) {
    case BleState::Connected:  g_cam.recording ? ledSet(true, false, false) : ledSet(false, true, false); break;
    case BleState::WaitingPin: ledSet(blink, blink, false); break;  // мигает жёлтым
    default:                   ledSet(false, false, blink); break;  // мигает синим — поиск
  }
}

static void checkBootButton() {
  static uint32_t pressedAt = 0;
  static bool done = false;
  if (digitalRead(PIN_BOOT_BTN) == LOW) {
    if (!pressedAt) { pressedAt = millis(); done = false; }
    if (!done && millis() - pressedAt > 3000) {
      cameraForgetPairing();
      uiShowMessage(uiEnglish() ? "Pairing cleared" : "Сполучення скинуто");
      done = true;
    }
  } else {
    pressedAt = 0;
  }
}

// Нову прошивку після оновлення по Wi-Fi підтверджуємо не одразу, а коли вона 20 с пропрацювала і мережа (або своя точка) є.
// До того будь-яке падіння чи перезапуск повертає попередню: міст, до якого не дістатися з комп’ютера, не «оживити» інакше як по USB.
extern "C" bool verifyRollbackLater() { return true; }
static bool s_trial = false;
bool otaTrial() { return s_trial; }
static void trialBegin() {
  esp_ota_img_states_t st;
  s_trial = esp_ota_get_state_partition(esp_ota_get_running_partition(), &st) == ESP_OK && st == ESP_OTA_IMG_PENDING_VERIFY;
  if (s_trial) Serial.println("[OTA] first start of the new firmware");
}
static void trialLoop() {
  if (!s_trial || millis() < 20000 || (WiFi.status() != WL_CONNECTED && !wifiApIp().length())) return;
  s_trial = false;
  Serial.printf("[OTA] confirmed: %s\n", esp_ota_mark_app_valid_cancel_rollback() == ESP_OK ? "ok" : "error");
}

// Стек loop(): за заміром використано ~2,2–2,3 КБ (01.12 із 8, 02.12 із 6) — 5 КБ (решта — у купу).
SET_LOOP_TASK_STACK_SIZE(5 * 1024);

void setup() {
  Serial.begin(115200);
  pinMode(PIN_LED_R, OUTPUT);
  pinMode(PIN_LED_G, OUTPUT);
  pinMode(PIN_LED_B, OUTPUT);
  pinMode(PIN_BOOT_BTN, INPUT_PULLUP);
  ledSet(false, false, false);
  trialBegin();

  // скільки звичайної пам’яті (DRAM) бере кожен крок запуску — у журнал
  uint32_t m0 = dramFree();
  auto step = [&](const char* what) { const uint32_t m = dramFree(); Serial.printf("[MEM] %-6s -%5u  dram %u\n", what, (unsigned)(m0 - m), (unsigned)m); m0 = m; };
  Serial.printf("[MEM] start        dram %u\n", (unsigned)m0);
  storeBegin();               // номери сесій: до вебу й Link, інакше перші відповіді після старту були б «сесія 1»
  uiBegin();      step("ui");
  wifiBegin();    step("wifi");
  webBegin();     step("web");
  netWatchBegin();            // сторож мережі: перепідключення / перезапуск, якщо Wi-Fi «завис»
  ptzBegin();     step("ptz");                 // радіомодуль поворотної голови (nRF24), якщо під’єднаний
  extrasBegin();  step("extras");              // фокус A/B/C, сцени, блокування під час запису (NVS «camx»)
  linkBegin();    step("link");                // BMPCC Link — власний UDP-канал для програм (стан, команди камери, голова)
  cameraBleBegin(); step("ble");
  // Wi-Fi і Bluetooth ділять одне радіо. З типовим «балансом» тривала передача (сторінка, знімок екрана) по Wi-Fi
  // застрягала: міст не міг навіть пінгувати роутер, поки Wi-Fi не перепідключити (перевірено 30.11). Перевага Wi-Fi:
  // Bluetooth лишається час на з’єднання з камерою (там короткі події), скан камери просто трохи повільніший.
  esp_coex_preference_set(ESP_COEX_PREFER_WIFI);
  Serial.println("[MAIN] " BRIDGE_MARK);
  Serial.println("[MAIN] ready. Open http://" MDNS_NAME ".local/ (IP is shown on the screen and in the log)");
  Serial.printf("[MAIN] last reset: %s\n", resetReasonText());   // паніка / сторож / провал живлення — видно одразу
}

void loop() {
  while (Serial.available()) {
    const int c = Serial.read();
    if (c == 's') wifiDebugScan();                // отладка: поиск сетей
    if (c == 'p') Serial.println(ptzStatusJson()); // отладка: поворотна голова (nRF24)
  }
  wifiLoop();
  netWatchLoop();
  trialLoop();
  static uint32_t s_hb = 0;                       // пульс у журнал: пам’ять, Wi-Fi, з’єднання (діагностика зависань мережі)
  if (millis() - s_hb > 10000) {
    s_hb = millis();
    const http::Stats hs = http::stats();
    char ip[16];
    snprintf(ip, sizeof ip, "%s", WiFi.localIP().toString().c_str());
    Serial.printf("[HB] %lus dram %u min %u big %u wifi %d rssi %d ip %s gwping %us http req %u err %u conn %u link %u\n", (unsigned long)(millis() / 1000),
                  (unsigned)dramFree(), (unsigned)dramMin(), (unsigned)dramBig(), (int)WiFi.status(), (int)WiFi.RSSI(), ip, (unsigned)netWatchPingAgeS(),
                  (unsigned)hs.requests, (unsigned)hs.errors, (unsigned)hs.opened, (unsigned)linkClients());
  }
  webLoop();
  lensTick();                                     // об’єктив: межі діафрагми (визначає сам при новому об’єктиві)
  extrasTick();                                   // фокус A/B/C: плавний перехід
  uiLoop();
  updateLed();
  checkBootButton();
  delay(2);
}
