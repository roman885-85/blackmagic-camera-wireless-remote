#include "camera_ble.h"
#include "camera_extras.h"

#include <NimBLEDevice.h>

#include "camera_store.h"
#include "config.h"

#ifndef BLE_AUTO_RESYNC
#define BLE_AUTO_RESYNC 1   // 1 — через 4 с после подключения запросить у камеры все значения (см. doResync)
#endif

#ifndef BLE_TRACE
#define BLE_TRACE 0   // 1 — печатать в Serial входящие уведомления камеры (отладка)
#endif

// Blackmagic Camera Service и характеристики (см. «Blackmagic Bluetooth Camera Control»)
static const NimBLEUUID SERVICE_UUID("291D567A-6D75-11E6-8B77-86F30CA893D3");
static const NimBLEUUID OUT_CTRL_UUID("5DD3465F-1AEE-4299-8493-D2ECA2F8E1BB");   // write
static const NimBLEUUID IN_CTRL_UUID("B864E140-76A0-416A-BF30-5876504537D9");    // indicate
static const NimBLEUUID TIMECODE_UUID("6D8F2110-86F1-41BF-9AFB-451D87E976C8");   // notify, 32-bit BCD
static const NimBLEUUID STATUS_UUID("7FE8691D-95DC-4FC5-8ABD-CA74339B51B9");     // notify / write (питание)
static const NimBLEUUID DEVICE_NAME_UUID("FFAC0C52-C9FB-41A0-B063-CC76282EB89C"); // write
static const NimBLEUUID PROTOCOL_UUID("8F1FD018-B508-456F-8F82-3D392BEE2706");   // read

static NimBLEClient* s_client = nullptr;
static NimBLERemoteCharacteristic* s_outChr = nullptr;
static NimBLERemoteCharacteristic* s_statusChr = nullptr;
static NimBLERemoteCharacteristic* s_inChr = nullptr;
static volatile uint32_t s_rxCount = 0;
static uint32_t s_autoResyncAt = 0;   // когда после подключения сделать «обновить все значения» (0 — не нужно)

// Элемент очереди на отправку камере
enum : uint8_t { TX_CCU = 0, TX_POWER = 1, TX_RESYNC = 2 };
struct TxItem {
  uint8_t kind;
  uint8_t len;
  uint8_t data[64];
};

// Черга на камеру — своя кільцева: присвоєння параметра, попереднє присвоєння якого ще чекає, замінює його на місці —
// повзунки й колеса шлють десятки значень за секунду, а Bluetooth пише по одному з підтвердженням. Раніше черга з 24
// пакетів переповнювалась, і клієнти бачили «камера не підключена» (05.12.2026). Відносні команди (фокус «додати»),
// транспорт (категорія 10 — запис) і пресети положення (11.1: «запам’ятати» й «викликати») не склеюються ніколи.
static const int TXQ = 24;
static TxItem s_q[TXQ];
static uint8_t s_qHead = 0, s_qCount = 0;
static SemaphoreHandle_t s_qMx = nullptr, s_qSem = nullptr;
static volatile uint32_t s_nMerged = 0, s_nBusy = 0, s_nWriteFail = 0, s_nDisc = 0;   // для /api/diag
static volatile int s_lastDisc = 0;

static bool mergeable(const TxItem& n) {
  const uint8_t* d = n.data;
  return n.kind == TX_CCU && n.len >= 8 && d[2] == 0 && d[7] == 0 && d[1] > 4 && d[4] != 10 && !(d[4] == 11 && d[5] == 1);
}
// Де в черзі (під м’ютексом) чекає присвоєння того самого параметра, яке можна замінити; -1 — ніде. Дивимося з кінця:
// якщо раніше трапиться відносна чи разова команда тієї самої групи (напр. «скинути кольорокорекцію»), переставляти
// нове значення перед нею не можна.
static int findOlder(const TxItem& n) {
  if (!mergeable(n)) return -1;
  for (int i = s_qCount - 1; i >= 0; i--) {
    const int k = (s_qHead + i) % TXQ;
    const TxItem& q = s_q[k];
    if (q.kind != TX_CCU || q.data[0] != n.data[0] || q.data[2] != 0 || q.data[4] != n.data[4]) continue;
    if (q.data[5] == n.data[5]) return mergeable(q) && q.data[6] == n.data[6] ? k : -1;
    if (!mergeable(q)) return -1;
  }
  return -1;
}
// Усі пакети або жодного. false — місця немає. Кличуть веб, Link, екран і двигун фокуса — тому під м’ютексом.
static bool txPush(const TxItem* items, int n) {
  if (!s_qMx) return false;
  xSemaphoreTake(s_qMx, portMAX_DELAY);
  int need = 0;
  for (int i = 0; i < n; i++) if (findOlder(items[i]) < 0) need++;
  const bool ok = s_qCount + need <= TXQ;
  if (ok) {
    for (int i = 0; i < n; i++) {
      const int k = findOlder(items[i]);
      if (k >= 0) { s_q[k] = items[i]; s_nMerged++; }
      else { s_q[(s_qHead + s_qCount) % TXQ] = items[i]; s_qCount++; }
    }
  }
  xSemaphoreGive(s_qMx);
  if (ok) xSemaphoreGive(s_qSem); else s_nBusy++;
  return ok;
}
static bool txPop(TxItem& out) {
  xSemaphoreTake(s_qMx, portMAX_DELAY);
  const bool ok = s_qCount > 0;
  if (ok) { out = s_q[s_qHead]; s_qHead = (s_qHead + 1) % TXQ; s_qCount--; }
  xSemaphoreGive(s_qMx);
  return ok;
}
static void txClear() {
  xSemaphoreTake(s_qMx, portMAX_DELAY);
  s_qHead = s_qCount = 0;
  xSemaphoreGive(s_qMx);
}

static char s_model[40] = "";
static char s_proto[24] = "";
static volatile uint8_t s_status = 0xFF;
static uint8_t s_tc[4];
static volatile bool s_tcValid = false;
static NimBLERemoteCharacteristic* s_tcChr = nullptr;
static volatile uint32_t s_tcLastMs = 0;   // когда последний раз получили таймкод (уведомлением или чтением)

static void setError(const char* msg) {
  strlcpy(g_cam.lastError, msg, sizeof(g_cam.lastError));
  Serial.printf("[BLE] %s\n", msg);
}

const char* bleStateName(BleState s) {
  switch (s) {
    case BleState::Idle:       return "idle";
    case BleState::Scanning:   return "scanning";
    case BleState::Connecting: return "connecting";
    case BleState::WaitingPin: return "waiting_pin";
    case BleState::Pairing:    return "pairing";
    case BleState::Connected:  return "connected";
  }
  return "unknown";
}

const char* bleStateLabel(BleState s) {
  switch (s) {
    case BleState::Idle:       return "Idle";
    case BleState::Scanning:   return "Searching camera...";
    case BleState::Connecting: return "Connecting...";
    case BleState::WaitingPin: return "Enter PIN";
    case BleState::Pairing:    return "Pairing...";
    case BleState::Connected:  return "Connected";
  }
  return "?";
}

const char* cameraModel() { return s_model; }
const char* cameraProtocol() { return s_proto; }
uint8_t cameraStatusFlags() { return s_status; }
bool cameraTimecodeRaw(uint8_t out[4]) {
  if (!s_tcValid) return false;
  memcpy(out, s_tc, 4);
  return true;
}

// ---------- Разбор входящих пакетов от камеры ----------
static void parseIncoming(const uint8_t* d, size_t len) {
  size_t pos = 0;
  // В одном уведомлении может быть несколько команд подряд
  while (pos + 8 <= len) {
    const uint8_t cmdLen = d[pos + 1];
    if (cmdLen < 4 || pos + 4 + cmdLen > len) break;
    const uint8_t cmdId = d[pos + 2];
    const uint8_t cat = d[pos + 4];
    const uint8_t param = d[pos + 5];
    const uint8_t type = d[pos + 6];
    const uint8_t* p = d + pos + 8;
    const size_t n = cmdLen - 4;

    // Всё, что прислала камера, — в хранилище «как есть»; клиенты разберут сами по таблице протокола
    if (cmdId == 0 && n > 0) storePut(cat, param, type, p, (uint8_t)n);

    // Плюс разбор того, что нужно экрану платы
    auto i16 = [&](size_t i) -> int16_t { return (int16_t)(p[2 * i] | (p[2 * i + 1] << 8)); };
    auto i32 = [&](size_t i) -> int32_t {
      return (int32_t)((uint32_t)p[4 * i] | ((uint32_t)p[4 * i + 1] << 8) |
                       ((uint32_t)p[4 * i + 2] << 16) | ((uint32_t)p[4 * i + 3] << 24));
    };

    if (cat == 0) {  // Lens
      if (param == 0 && n >= 2) g_cam.focusNorm = bmd::fromFixed16(i16(0));
      if (param == 2 && n >= 2) g_cam.apertureAV = bmd::fromFixed16(i16(0));
      if (param == 3 && n >= 2) g_cam.apertureNorm = bmd::fromFixed16(i16(0));
    } else if (cat == 1) {  // Video
      if (param == 2 && n >= 4) { g_cam.wbKelvin = i16(0); g_cam.wbTint = i16(1); }
      if (param == 11 && n >= 4) { g_cam.shutterAngleX100 = i32(0); g_cam.shutterSpeed = -1; }
      if (param == 12 && n >= 4) { g_cam.shutterSpeed = i32(0); g_cam.shutterAngleX100 = -1; }
      if (param == 13 && n >= 1) g_cam.gainDb = (int8_t)p[0];
      if (param == 14 && n >= 4) g_cam.iso = i32(0);
    } else if (cat == 10) {  // Media
      if (param == 1 && n >= 1) camSetRecording(p[0] == 2);
    }

    size_t total = 4 + cmdLen;
    while (total % 4) total++;
    pos += total;
  }
}

static void onIncoming(NimBLERemoteCharacteristic*, uint8_t* data, size_t len, bool) {
  s_rxCount++;
#if BLE_TRACE
  static uint32_t n = 0;
  if (n++ < 120) {
    Serial.printf("[IN %lu] %u:", (unsigned long)n, (unsigned)len);
    for (size_t i = 0; i < len; i++) Serial.printf(" %02x", data[i]);
    Serial.println();
  }
#endif
  parseIncoming(data, len);
}

static void resetKnownState() {
  g_cam.recording = false;
  g_cam.iso = -1;
  g_cam.shutterAngleX100 = -1;
  g_cam.shutterSpeed = -1;
  g_cam.wbKelvin = -1;
  g_cam.wbTint = 0;
  g_cam.apertureAV = NAN;
  g_cam.apertureNorm = NAN;
  g_cam.focusNorm = NAN;
  g_cam.gainDb = INT8_MIN;
  s_status = 0xFF;
  s_tcValid = false;
  s_model[0] = 0;
  s_proto[0] = 0;
  storeNewSession();
}

// Печатный текст или hex, если там не текст
static void bytesToText(const uint8_t* d, size_t n, char* out, size_t outSize) {
  while (n > 0 && d[n - 1] == 0) n--;   // строки в GATT часто заканчиваются нулями
  bool text = n > 0;
  for (size_t i = 0; i < n; i++) if (d[i] < 0x20 || d[i] > 0x7E) { text = false; break; }
  size_t o = 0;
  if (text) {
    for (size_t i = 0; i < n && o + 1 < outSize; i++) out[o++] = (char)d[i];
  } else {
    for (size_t i = 0; i < n && o + 3 < outSize; i++) o += snprintf(out + o, outSize - o, i ? " %02x" : "%02x", d[i]);
  }
  out[o] = 0;
}

// ---------- Колбэки клиента ----------
class ClientCallbacks : public NimBLEClientCallbacks {
  void onConnect(NimBLEClient*) override { Serial.println("[BLE] link up"); }

  void onDisconnect(NimBLEClient*, int reason) override {
    Serial.printf("[BLE] disconnected, reason=%d\n", reason);
    s_nDisc++; s_lastDisc = reason;
    s_outChr = nullptr;
    s_statusChr = nullptr;
    s_inChr = nullptr;
    s_tcChr = nullptr;
    g_cam.ble = BleState::Scanning;
  }

  // Камера показала PIN на экране — ждём ввода от пользователя
  void onPassKeyEntry(NimBLEConnInfo&) override {
    Serial.println("[BLE] camera asks for PIN");
    g_cam.ble = BleState::WaitingPin;
  }

  void onAuthenticationComplete(NimBLEConnInfo& info) override {
    Serial.printf("[BLE] auth complete, encrypted=%d bonded=%d\n", info.isEncrypted(), info.isBonded());
  }
};
static ClientCallbacks s_callbacks;

// Пошук камери: кожне оголошення перевіряємо одразу в обробнику й НІЧОГО не зберігаємо (setMaxResults(0)).
// Раніше getResults() складав у пам’ять КОЖЕН Bluetooth-пристрій поруч (де людно — десятки телефонів): при ~25–30 КБ
// вільної пам’яті вона закінчувалась → NimBLE падав (bad_alloc → abort), а екран отримував «порожні» String і падав
// з LoadProhibited (01.12.2026, журнал USB) — міст перезавантажувався під час кожного пошуку камери.
static volatile bool s_scanHit = false;
static NimBLEAddress s_hitAddr;
static char s_hitName[32] = "";
class CamScanCallbacks : public NimBLEScanCallbacks {
  void onResult(const NimBLEAdvertisedDevice* dev) override {
    if (s_scanHit) return;
    bool mine = dev->isAdvertisingService(SERVICE_UUID);
    for (int b = 0; !mine && b < NimBLEDevice::getNumBonds(); b++) mine = dev->getAddress() == NimBLEDevice::getBondedAddress(b);
    if (!mine) return;
    s_hitAddr = dev->getAddress();
    strlcpy(s_hitName, dev->getName().c_str(), sizeof(s_hitName));
    s_scanHit = true;
  }
};
static CamScanCallbacks s_scanCallbacks;

// ---------- Поиск и подключение ----------
volatile bool g_bleScanPaused = false;
volatile bool g_bleScanning = false;
volatile uint32_t g_httpBusyUntil = 0;   // діагностика: /api/blepause?on=1 — не шукати камеру (радіо лише для Wi-Fi)
static void connectFlow() {
  g_cam.ble = BleState::Scanning;
  if (g_bleScanPaused) { vTaskDelay(pdMS_TO_TICKS(500)); return; }

  // Bluetooth і Wi-Fi ESP32 ділять одне радіо: скан забирає ефір у Wi-Fi, а великі передачі під час скану застрягали.
  // Тож: перші 30 с після втрати камери — 2 с скану (40 %) / 1 с паузи (швидке перепідключення); далі — 1,2 с скану
  // раз на ~16 с. Поки міст шле велике (сторінка, знімок, оновлення) — не скануємо взагалі.
  static uint32_t s_searchSince = 0;
  if ((int32_t)(g_httpBusyUntil - millis()) > 0) { vTaskDelay(pdMS_TO_TICKS(250)); return; }
  if (!s_searchSince) s_searchSince = millis();
  const bool longSearch = millis() - s_searchSince > 30000;
  // Камера вже сполучена — шукаємо її за відомою адресою ПАСИВНО (лише слухаємо): активний скан шле запит кожному
  // BLE-пристрою поруч і ще дужче заважає Wi-Fi. Без сполучення (перше підключення) — активний, як раніше.
  const bool bonded = NimBLEDevice::getNumBonds() > 0;
  NimBLEScan* scan = NimBLEDevice::getScan();
  scan->setActiveScan(!bonded);
  scan->setInterval(longSearch ? 150 : 100);
  scan->setWindow(longSearch ? 30 : 40);
  scan->setMaxResults(0);                          // не зберігати знайдені пристрої (див. CamScanCallbacks)
  scan->setScanCallbacks(&s_scanCallbacks, false);
  s_scanHit = false;
  g_bleScanning = true;
  const uint32_t dur = longSearch ? 1200 : 2000;
  if (scan->start(dur, false, true)) {
    const uint32_t t0 = millis();
    while (!s_scanHit && scan->isScanning() && millis() - t0 < dur + 500) vTaskDelay(pdMS_TO_TICKS(50));
    if (scan->isScanning()) scan->stop();
  }
  g_bleScanning = false;

  if (!s_scanHit) {
    vTaskDelay(pdMS_TO_TICKS(longSearch ? 15000 : 1000));
    return;
  }
  s_searchSince = 0;
  const NimBLEAddress foundAddr = s_hitAddr;

  strlcpy(g_cam.cameraName, s_hitName, sizeof(g_cam.cameraName));
  Serial.printf("[BLE] found camera '%s' %s\n", g_cam.cameraName, foundAddr.toString().c_str());
  g_cam.ble = BleState::Connecting;

  if (!s_client) {
    s_client = NimBLEDevice::createClient();
    s_client->setClientCallbacks(&s_callbacks, false);
    s_client->setConnectTimeout(10 * 1000);
  }

  if (!s_client->connect(foundAddr)) {
    setError("Connect failed");
    vTaskDelay(pdMS_TO_TICKS(1000));
    return;
  }

  // Шифрование/сопряжение. Если камера уже сопряжена — пройдёт без PIN.
  // Иначе вызовется onPassKeyEntry и задача будет ждать cameraSubmitPin().
  // Ключ стираем, только если камера его НЕ ПРИНИМАЕТ три раза подряд (связь есть, а шифрование не включилось, или обрыв
  // «неверная подпись»). Обычный обрыв посреди шифрования — помеха или край дальности: до 24.12.2026 ключ стирался и
  // тогда, и камеру приходилось сопрягать заново с PIN. «Ключа нет» (камеру сбросили) библиотека обрабатывает сама:
  // стирает его и сразу просит PIN.
  static uint8_t s_keyFails = 0;
  if (!s_client->secureConnection() || !s_client->getConnInfo().isEncrypted()) {
    const bool pin = g_cam.ble == BleState::Pairing || g_cam.ble == BleState::WaitingPin;   // дело дошло до PIN
    const bool refused = s_client->isConnected() || s_client->getLastError() == BLE_HS_HCI_ERR(BLE_ERR_CONN_TERM_MIC);
    Serial.printf("[BLE] encryption failed: %d, %s\n", s_client->getLastError(), refused ? "key refused" : "link lost");
    setError(pin ? "Pairing failed (wrong PIN?)" : refused ? "Camera refused the saved key" : "Link lost, retrying");
    NimBLEAddress addr = s_client->getPeerAddress();
    if (s_client->isConnected()) s_client->disconnect();
    if (refused && ++s_keyFails >= 3) { NimBLEDevice::deleteBond(addr); s_keyFails = 0; }
    vTaskDelay(pdMS_TO_TICKS(1500));
    return;
  }
  s_keyFails = 0;

  NimBLERemoteService* svc = s_client->getService(SERVICE_UUID);
  if (!svc) { setError("Camera service not found"); s_client->disconnect(); return; }

  s_outChr = svc->getCharacteristic(OUT_CTRL_UUID);
  NimBLERemoteCharacteristic* in = svc->getCharacteristic(IN_CTRL_UUID);
  if (!s_outChr) { setError("Control characteristic not found"); s_client->disconnect(); return; }

  resetKnownState();   // значения прошлого подключения устарели

  // Сведения о камере: модель (Device Information) и версия протокола
  if (NimBLERemoteService* di = s_client->getService("180A")) {
    if (NimBLERemoteCharacteristic* m = di->getCharacteristic("2A24")) {
      if (m->canRead()) {
        NimBLEAttValue v = m->readValue();
        bytesToText(v.data(), v.size(), s_model, sizeof(s_model));
      }
    }
  }
  if (NimBLERemoteCharacteristic* pv = svc->getCharacteristic(PROTOCOL_UUID)) {
    if (pv->canRead()) {
      NimBLEAttValue v = pv->readValue();
      bytesToText(v.data(), v.size(), s_proto, sizeof(s_proto));
    }
  }

  NimBLERemoteCharacteristic* nameChr = svc->getCharacteristic(DEVICE_NAME_UUID);
  if (nameChr && nameChr->canWrite()) {
    nameChr->writeValue((const uint8_t*)BRIDGE_BLE_NAME, strlen(BRIDGE_BLE_NAME), true);
  }

  // Таймкод и статус питания/готовности
  if (NimBLERemoteCharacteristic* tc = svc->getCharacteristic(TIMECODE_UUID)) {
    s_tcChr = tc;
    Serial.printf("[BLE] timecode characteristic: read=%d notify=%d indicate=%d\n", tc->canRead(), tc->canNotify(), tc->canIndicate());
    if (tc->canNotify() || tc->canIndicate()) {
      const bool okSub = tc->subscribe(tc->canNotify(), [](NimBLERemoteCharacteristic*, uint8_t* d, size_t n, bool) {
        static bool first = true;
        if (first) { first = false; Serial.printf("[BLE] first timecode packet, %u bytes: %02x %02x %02x %02x\n", (unsigned)n, d[0], n > 1 ? d[1] : 0, n > 2 ? d[2] : 0, n > 3 ? d[3] : 0); }
        if (n >= 4) { memcpy(s_tc, d, 4); s_tcValid = true; s_tcLastMs = millis(); }
      }, true);
      Serial.printf("[BLE] timecode subscribe %s\n", okSub ? "ok" : "FAILED");
    } else {
      Serial.println("[BLE] timecode characteristic can't notify");
    }
  } else {
    Serial.println("[BLE] no timecode characteristic");
  }
  s_statusChr = svc->getCharacteristic(STATUS_UUID);
  if (s_statusChr) {
    if (s_statusChr->canRead()) {
      NimBLEAttValue v = s_statusChr->readValue();
      if (v.size()) s_status = v.data()[0];
    }
    if (s_statusChr->canNotify() || s_statusChr->canIndicate()) {
      s_statusChr->subscribe(s_statusChr->canNotify(), [](NimBLERemoteCharacteristic*, uint8_t* d, size_t n, bool) {
        if (n >= 1) s_status = d[0];
      }, true);
    }
  }

  s_inChr = in;
  if (in && (in->canIndicate() || in->canNotify())) {
    Serial.printf("[BLE] incoming characteristic: notify=%d indicate=%d\n", in->canNotify(), in->canIndicate());
    if (!in->subscribe(in->canNotify(), onIncoming, true)) Serial.println("[BLE] subscribe failed");
  }

  txClear();
  g_cam.lastError[0] = 0;
  g_cam.ble = BleState::Connected;
  Serial.printf("[BLE] MTU=%u\n", (unsigned)s_client->getMTU());
  s_autoResyncAt = millis() + 4000;   // дать камере закончить «начальный пакет», потом запросить всё заново
  Serial.printf("[BLE] ready, model='%s' protocol='%s' status=0x%02x\n", s_model, s_proto, s_status);
}

// «Обновить все значения»: запись 0x01 («питание включено») в Camera Status. Проверено на Pocket 4K: камера в ответ
// присылает свой полный набор параметров заново (при обычном подключении набор бывает неполным). Камера уже включена,
// поэтому физически ничего не меняется; во время записи и при неизвестном питании не делаем.
static void doResync() {
  NimBLERemoteCharacteristic* chr = s_statusChr;
  if (!chr || s_status == 0xFF || !(s_status & 0x01)) return;
  if (g_cam.recording) { Serial.println("[BLE] resync skipped: recording"); return; }
  const uint8_t on = 0x01;
  const bool ok = chr->writeValue(&on, 1, true);
  Serial.printf("[BLE] resync (status write) %s\n", ok ? "ok" : "FAILED");
}

static void bleTask(void*) {
  for (;;) {
    if (!s_client || !s_client->isConnected() || !s_outChr) {
      connectFlow();
      continue;
    }
    // Камера Pocket 4K таймкод уведомлениями не шлёт — если их нет, читаем характеристику сами (≈2 раза в секунду)
    if (s_tcChr && s_tcChr->canRead() && millis() - s_tcLastMs > 500) {
      s_tcLastMs = millis();
      NimBLEAttValue v = s_tcChr->readValue();
      if (v.size() >= 4) {
        static bool first = true;
        if (first) { first = false; Serial.printf("[BLE] timecode read: %02x %02x %02x %02x\n", v.data()[0], v.data()[1], v.data()[2], v.data()[3]); }
        memcpy(s_tc, v.data(), 4);
        s_tcValid = true;
      }
    }
    if (s_autoResyncAt && (int32_t)(millis() - s_autoResyncAt) >= 0) {
      s_autoResyncAt = 0;
#if BLE_AUTO_RESYNC
      doResync();
#endif
    }
    TxItem item;
    if (!txPop(item)) {
      xSemaphoreTake(s_qSem, pdMS_TO_TICKS(100));
      if (!txPop(item)) continue;
    }
    if (item.kind == TX_RESYNC) {
      doResync();
    } else if (item.kind == TX_POWER) {
      NimBLERemoteCharacteristic* chr = s_statusChr;
      if (chr && !chr->writeValue(item.data, 1, true)) Serial.println("[BLE] power write failed");
    } else {
      NimBLERemoteCharacteristic* chr = s_outChr;
      if (chr && !chr->writeValue(item.data, item.len, true)) {
        s_nWriteFail++;
        Serial.println("[BLE] write failed");
        // присвоение безопасно повторить один раз (относительную команду — нет: могла дойти, а потерялся лишь ответ)
        if (item.data[7] == 0 && item.data[4] != 10 && s_client && s_client->isConnected()) {
          vTaskDelay(pdMS_TO_TICKS(30));
          chr = s_outChr;
          if (chr) chr->writeValue(item.data, item.len, true);
        }
      }
    }
  }
}

// ---------- Публичный API ----------
void cameraBleBegin() {
  storeBegin();
  s_qMx = xSemaphoreCreateMutex();
  s_qSem = xSemaphoreCreateBinary();
  NimBLEDevice::init(BRIDGE_BLE_NAME);
  NimBLEDevice::setPower(9);  // максимум для ESP32, +9 dBm
  // Сопряжение с вводом PIN (MITM), с сохранением ключей в NVS
  NimBLEDevice::setSecurityAuth(true, true, true);
  NimBLEDevice::setSecurityIOCap(BLE_HS_IO_KEYBOARD_ONLY);
  // стек: за заміром використано ~1,8 КБ (01.12, з камерою) і ~1,2 КБ (02.12, пошук) — 4 КБ із запасом (було 6)
  xTaskCreatePinnedToCore(bleTask, "ble", 4096, nullptr, 2, nullptr, 0);
}

bool cameraSend(const bmd::Packet& p) {
  if (g_cam.ble != BleState::Connected || !s_qMx) return false;
  if (extrasLocked(p.data)) return false;            // заблоковано під час запису
  TxItem item = {};
  item.kind = TX_CCU;
  item.len = p.len;
  memcpy(item.data, p.data, p.len);
  if (!txPush(&item, 1)) return false;
  extrasTrack(p.data);                               // облік положення фокуса — лише для прийнятих
  return true;
}

int cameraSendRaw(const uint8_t* data, size_t len) {
  // Сначала проверяем разметку всех пакетов, и только потом ставим их в очередь
  TxItem items[8];
  int n = 0;
  size_t pos = 0;
  while (pos < len) {
    if (n >= 8 || pos + 4 > len) return -1;
    const size_t cmdLen = data[pos + 1];
    const size_t body = 4 + cmdLen;
    if (body > 64) return -1;
    size_t total = body;
    while (total % 4) total++;
    if (pos + body > len) return -1;                // пакет обрезан
    if (cmdLen < 4 && data[pos + 2] == 0) return -1; // «изменение параметра» короче заголовка
    items[n].kind = TX_CCU;
    items[n].len = (uint8_t)total;
    memset(items[n].data, 0, sizeof(items[n].data));
    memcpy(items[n].data, data + pos, body);        // добивку нулями делаем сами
    n++;
    pos += total;
  }
  if (n == 0) return -1;
  if (g_cam.ble != BleState::Connected || !s_qMx) return -2;
  for (int i = 0; i < n; i++) if (extrasLocked(items[i].data)) return -3;   // блокування під час запису
  if (!txPush(items, n)) return -4;                  // черга повна — клієнт повторить за мить
  for (int i = 0; i < n; i++) {
    extrasTrack(items[i].data);                      // «зайнято» й повтор не рахуються двічі
    // REC/STOP від веба й програм (10.1 «транспорт», присвоєння): міст запам’ятовує стан сам — камера про зупинку не повідомляє
    const uint8_t* d = items[i].data;
    if (d[2] == 0 && d[4] == 10 && d[5] == 1 && d[7] == 0 && d[1] >= 5) camSetRecording(d[8] == 2);
  }
  return n;
}

bool cameraResync() {
  if (g_cam.ble != BleState::Connected || !s_qMx) return false;
  TxItem item = {};
  item.kind = TX_RESYNC;
  return txPush(&item, 1);
}

String cameraDiagJson() {
  char b[140];
  snprintf(b, sizeof b, "{\"queued\":%u,\"merged\":%lu,\"busy\":%lu,\"writeFail\":%lu,\"drops\":%lu,\"dropReason\":%d}",
           (unsigned)s_qCount, (unsigned long)s_nMerged, (unsigned long)s_nBusy, (unsigned long)s_nWriteFail, (unsigned long)s_nDisc, (int)s_lastDisc);
  return b;
}

uint32_t cameraRxCount() { return s_rxCount; }

bool cameraPower(bool on) {
  if (g_cam.ble != BleState::Connected || !s_qMx) return false;
  TxItem item = {};
  item.kind = TX_POWER;
  item.len = 1;
  item.data[0] = on ? 0x01 : 0x00;
  return txPush(&item, 1);
}

bool cameraSubmitPin(uint32_t pin) {
  if (g_cam.ble != BleState::WaitingPin || !s_client) return false;
  g_cam.ble = BleState::Pairing;
  return NimBLEDevice::injectPassKey(s_client->getConnInfo(), pin);
}

void cameraForgetPairing() {
  NimBLEDevice::deleteAllBonds();
  if (s_client && s_client->isConnected()) s_client->disconnect();
  setError("Pairing cleared");
}
