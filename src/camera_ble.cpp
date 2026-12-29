#include "camera_ble.h"
#include "camera_extras.h"

#include <NimBLEDevice.h>
#include <esp_attr.h>

#include "ble_beacon.h"
#include "camera_store.h"
#include "config.h"
#include "fz.h"
#include "net_watch.h"
#include "ptz.h"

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

// ---- Повний набір значень (29.12.2026). Після з’єднання Pocket 4K сама надсилає лише 18–24 значення з 36: без об’єктива, носія й 10.1 («пише /
// не пише»). Решта приходить у відповідь на «оновити все». Досі міст просив один раз, рівно за 4 с після з’єднання, і не дивився, чи вийшло.
// А камера спершу зайнята своїм початковим набором: її стан — 1, готова — 3 (29.12 виміряно: за 4,3 с), і раніше прохання вона пропускає. Тож
// набір лишився неповним після трьох пусків моста з чотирьох — і частина функцій не працювала, доки міст не перезапустять. Тепер просимо, щойно
// камера готова, і повторюємо, поки не прийде все: 2.2.16 дістав усі 36 значень за 14 с, з першого прохання.
static const uint32_t FULL_WAIT[] = {10000, 15000, 30000, 60000, 60000, 300000};   // скільки чекати набору після 1-го, 2-го … прохання
static const uint8_t FULL_WAITS = sizeof(FULL_WAIT) / sizeof(FULL_WAIT[0]);
static const uint8_t FULL_REDO = 5;            // стільки прохань не помогло — з’єднатися наново (один раз, поки набір не прийде)
static volatile bool s_full = false;           // повний набір уже прийшов
static volatile uint8_t s_fullTry = 0;         // скільки разів просили
static volatile uint32_t s_fullAt = 0;         // коли просити (знову)
static volatile uint32_t s_wroteAt = 0;        // коли просили востаннє
static volatile uint32_t s_fullFrom = 0, s_fullTook = 0;   // від чого рахуємо (з’єднання чи ввімкнення камери) і за скільки мілісекунд прийшов
static volatile bool s_fullRedone = false;     // заради набору вже з’єднувалися наново
static volatile uint32_t s_got[8] = {};        // різні параметри, що прийшли після прохання (без категорії 9 — вона йде весь час)
static volatile uint8_t s_gotN = 0;
static volatile bool s_gotRec = false;         // серед них 10.1
static void gotClear() { s_gotN = 0; s_gotRec = false; for (auto& g : s_got) g = 0; }
static void fullReset(uint32_t wait) {
  s_full = false; s_fullTry = 0; s_fullTook = 0;
  gotClear();
  s_fullFrom = millis();
  s_fullAt = s_fullFrom + wait;
}

// ---- «Під’єднана» — це коли камера ще й говорить (29.12.2026). Досі міст показував «Підключено», щойно встановилося з’єднання, і більше
// нічого не перевіряв: не вийшла підписка чи змовкли дані — так і стояло, поки міст не перезапустять рукою.
static volatile bool s_linkUp = false;                 // Bluetooth-з’єднання є (за подіями: стан клієнта бібліотеки змінюється раніше)
static volatile bool s_stop = false;                   // міст зараз перезапуститься — нового з’єднання не починати
static SemaphoreHandle_t s_cliMx = nullptr;            // s_client змінює лише bleTask, решта задач беруть його під цим м’ютексом
struct CliLock { CliLock() { if (s_cliMx) xSemaphoreTake(s_cliMx, portMAX_DELAY); } ~CliLock() { if (s_cliMx) xSemaphoreGive(s_cliMx); } };
static const uint32_t QUIET_MS = 6000;                 // Pocket 4K шле щось ≈2 рази на секунду; мовчить довше — перепитуємо
static const uint32_t ANSWER_MS = 6000;                // і чекаємо відповіді: на «оновити все» вона надсилає всі значення за 1–2 с
static const uint32_t QUIET_MAX = 300000;
static const uint32_t QUIET_REC = 30000;               // а під час запису терпимо пів хвилини
static volatile uint32_t s_lastRx = 0, s_flowSince = 0;   // коли камера щось прислала востаннє; відколи шле рівно (без пауз понад 3 с)
static uint32_t s_sessionRx = 0;                       // s_rxCount на початку з’єднання
static uint32_t s_connectedAt = 0;
static uint32_t s_quietGap = QUIET_MS;                 // скільки мовчання терпимо: камері, якій просто нема чого сказати, — дедалі більше
static uint8_t s_asked = 0;                            // чекаємо відповіді: 1 — просили всі значення, 2 — ще й підписалися наново
static uint32_t s_askedAt = 0, s_askedRx = 0;
static bool s_blindRedo = false;                       // стану не знаємо, мовчить довго — раз уже з’єднувалися наново
static bool s_even = false;                            // у цьому з’єднанні камера вже слала рівно (≥ 15 с без пауз) — отже, вміє
static uint8_t s_staleRow = 0;                         // з’єднань поспіль без жодного значення
static uint8_t s_failRow = 0;                          // невдалих спроб поспіль з’єднатися з камерою, яку видно
static uint32_t s_failSince = 0, s_failAt = 0;
static volatile uint32_t s_nNudge = 0, s_nStale = 0, s_nSubFail = 0, s_nConnFail = 0;   // для /api/diag
static const char* s_lastFail = "";
static uint32_t s_recSince = 0, s_recDropAt = 0;       // запис ішов, коли зв’язок обірвався: відколи і коли обірвався
static int s_rssi = 0;                                 // сигнал камери, коли її знайшли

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

static const char NO_DATA[] = "Camera sends no data, reconnecting";   // за цим текстом програма й сторінка кажуть «з’єднуюсь знову»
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

// Стан камери (біт 0x01 — ввімкнена). Щойно ввімкнули чи вимкнули — усі її значення доведеться брати знову. Зміни одразу після нашого прохання не
// рахуємо: на «оновити все» камера й сама блимає станом, і прохання йшли б по колу.
static void setStatus(uint8_t v) {
  const uint8_t was = s_status;
  s_status = v;
  if (was != 0xFF && ((was ^ v) & 0x01) && millis() - s_wroteAt > 10000) fullReset(4000);
}
// Перечитати стан, якщо камера дає його читати: про зміну вона могла й не сказати.
static void readStatus() {
  NimBLERemoteCharacteristic* st = s_statusChr;
  if (!st || !st->canRead()) return;
  NimBLEAttValue v = st->readValue();
  if (v.size()) setStatus(v.data()[0]);
}

// Чи прийшов повний набір. Без категорії 9 сама камера шле 12–18 різних параметрів, а на «оновити все» — 29, і серед них завжди є 10.1.
static void fullCount(uint8_t cat, uint8_t param) {
  if (s_full || !s_fullTry || cat == 9 || cat > 15 || param > 15) return;
  const uint8_t k = (uint8_t)(cat * 16 + param);
  if (!(s_got[k >> 5] & (1u << (k & 31)))) { s_got[k >> 5] = s_got[k >> 5] | (1u << (k & 31)); s_gotN = s_gotN + 1; }
  if (cat == 10 && param == 1) s_gotRec = true;
  if (s_gotN >= 24 || (s_gotRec && s_gotN >= 16)) { s_fullTook = millis() - s_fullFrom; s_fullRedone = false; s_full = true; }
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
    if (cmdId == 0 && n > 0) { storePut(cat, param, type, p, (uint8_t)n); fullCount(cat, param); }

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
      if (param == 1 && n >= 1) {
        const bool on = p[0] == 2, was = g_cam.recording;
        camSetRecording(on);
        if (on && !was && s_recDropAt && millis() - s_recDropAt < 120000) g_cam.recSince = s_recSince;   // той самий запис: таймер іде далі
        s_recDropAt = 0;
      }
    }

    size_t total = 4 + cmdLen;
    while (total % 4) total++;
    pos += total;
  }
}

static void onIncoming(NimBLERemoteCharacteristic*, uint8_t* data, size_t len, bool) {
  const uint32_t now = millis();
  if (now - s_lastRx > 3000) s_flowSince = now;
  s_lastRx = now;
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
  if (g_cam.recording) { s_recSince = g_cam.recSince; s_recDropAt = millis() | 1; }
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
  void onConnect(NimBLEClient*) override { s_linkUp = true; Serial.println("[BLE] link up"); }

  void onDisconnect(NimBLEClient*, int reason) override {
    Serial.printf("[BLE] disconnected, reason=%d\n", reason);
    s_nDisc++; s_lastDisc = reason;
    s_linkUp = false;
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
volatile uint32_t g_httpBusyUntil = 0;           // доти міст шле чи приймає велике (див. camera_state.h)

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
    s_rssi = dev->getRSSI();
    s_scanHit = true;
  }
};
static CamScanCallbacks s_scanCallbacks;

// ---------- Поиск и подключение ----------
// Характеристики живуть, доки живе з’єднання: наступний connect() їх видаляє.
static void forgetChars() { s_outChr = s_statusChr = s_inChr = s_tcChr = nullptr; }
// Розірвати й дочекатися, поки з’єднання справді немає: connect() за мить до цього відмовляє («Client not disconnected»).
static void dropLink() {
  if (s_client && s_client->isConnected()) s_client->disconnect();
  for (int i = 0; i < 60 && s_linkUp; i++) vTaskDelay(pdMS_TO_TICKS(50));
  forgetChars();
}
// Новий клієнт бібліотеки замість старого: той міг застрягти у стані «ще не роз’єднано» — і тоді connect() відмовляє завжди.
static void newClient() {
  CliLock l;
  NimBLEClient* old = s_client;
  s_client = nullptr;
  forgetChars();
  if (old) NimBLEDevice::deleteClient(old);
}
// Останній засіб — те, що досі робили рукою: перезапуск моста. Лише коли камеру видно, а інше не помогло, нічого не їде, не
// пишеться й не оновлюється, і один раз: поки камера не заговорить, удруге не перезапускаємось (позначка в пам’яті RTC;
// після вмикання живлення там сміття, тому повна мітка).
static const uint32_t TRIED = 0x424C4521;
RTC_NOINIT_ATTR static uint32_t s_tried;
static void lastResort(const char* why) {
  if (s_tried == TRIED || millis() < 90000 || g_cam.recording || ptzBusy() || fz::updating() || (int32_t)(g_httpBusyUntil - millis()) > 0) return;
  s_tried = TRIED;
  bridgeRestart(Why::Camera, why);
}
// Камеру видно, а з’єднатися не вийшло. known — вже сполучена: під час першого сполучення чекають на код, там перезапуск лише завадить.
static void connFailed(const char* why, bool known) {
  s_nConnFail++;
  s_lastFail = why;
  setError(why);
  dropLink();
  vTaskDelay(pdMS_TO_TICKS(1000));
  if (!known) return;
  if (millis() - s_failAt > 120000) s_failRow = 0;  // «поспіль» — це без довгих перерв
  if (!s_failRow) s_failSince = millis();
  s_failAt = millis();
  if (s_failRow < 255) s_failRow++;
  if (s_failRow % 3 == 0) newClient();
  if (s_failRow >= 8 && millis() - s_failSince > 60000) lastResort("camera is seen, but does not connect");
}
// Підписка на дані камери. Бібліотека каже «гаразд» і тоді, коли не знайшла, куди записати підписку (дескриптор 0x2902), — перевіряємо самі.
static bool subscribeIncoming() {
  for (int i = 0; i < 3; i++) {
    NimBLERemoteCharacteristic* in = s_inChr;
    if (!in || !s_client || !s_client->isConnected()) return false;
    if (in->getDescriptor(NimBLEUUID((uint16_t)0x2902)) && in->subscribe(in->canNotify(), onIncoming, true)) return true;
    s_nSubFail++;
    Serial.println("[BLE] subscribe failed");
    vTaskDelay(pdMS_TO_TICKS(300));
  }
  return false;
}
volatile bool g_bleScanPaused = false;           // діагностика: /api/blepause?on=1 — не шукати камеру (радіо лише для Wi-Fi)
volatile bool g_bleScanning = false;
bool cameraLinking() {
  const BleState b = g_cam.ble;
  return b == BleState::Connecting || b == BleState::WaitingPin || b == BleState::Pairing || (b == BleState::Connected && !s_full && millis() - s_fullFrom < 30000);
}
void cameraHoldScan(uint32_t ms) {
  const uint32_t until = millis() + ms;
  if ((int32_t)(g_httpBusyUntil - until) < 0) g_httpBusyUntil = until;
  if (g_bleScanning) NimBLEDevice::getScan()->stop();
}
// ---- сила сигналу радіомодулів nRF24: приймач ESP32 повідомляє її для кожного оголошення
struct Heard { uint16_t n; int32_t sum; int8_t lo, hi; };
static Heard s_heard[2][3];
class EarCallbacks : public NimBLEScanCallbacks {
  void onResult(const NimBLEAdvertisedDevice* dev) override {
    uint8_t who, k;
    if (!beaconIs(dev->getPayload().data(), (int)dev->getPayload().size(), who, k)) return;
    Heard& h = s_heard[who][k];
    const int8_t r = (int8_t)dev->getRSSI();
    if (!h.n) h.lo = h.hi = r; else if (r < h.lo) h.lo = r; else if (r > h.hi) h.hi = r;
    h.sum += r; h.n++;
  }
};
static EarCallbacks s_earCallbacks;
bool cameraEar(uint32_t ms) {
  if (g_bleScanning || s_stop || g_cam.ble != BleState::Connected || cameraLinking()) return false;
  NimBLEScan* scan = NimBLEDevice::getScan();
  if (scan->isScanning()) return false;
  memset(s_heard, 0, sizeof s_heard);
  scan->setActiveScan(false);
  scan->setInterval(50);
  scan->setWindow(45);
  scan->setMaxResults(0);
  scan->setScanCallbacks(&s_earCallbacks, true);   // кожне оголошення, а не лише перше від пристрою
  return scan->start(ms, false, true);
}
int cameraEarJson(char* o, int cap) {
  int k = snprintf(o, cap, "{\"on\":%s", !g_bleScanning && NimBLEDevice::getScan()->isScanning() ? "true" : "false");
  for (int w = 0; w < 2; w++) {
    k += snprintf(o + k, k < cap ? cap - k : 0, w ? ",\"unit\":[" : ",\"own\":[");
    for (int i = 0; i < 3; i++) {
      const Heard& h = s_heard[w][i];
      k += snprintf(o + k, k < cap ? cap - k : 0, "%s[%d,%.1f,%d,%d]", i ? "," : "", h.n, h.n ? (double)h.sum / h.n : 0.0, h.lo, h.hi);
    }
    k += snprintf(o + k, k < cap ? cap - k : 0, "]");
  }
  k += snprintf(o + k, k < cap ? cap - k : 0, "}");
  return k < cap ? k : cap - 1;
}

static void connectFlow() {
  g_cam.ble = BleState::Scanning;
  if (g_bleScanPaused || s_stop) { vTaskDelay(pdMS_TO_TICKS(500)); return; }
  // Попереднє з’єднання ще тримається (камера зайнята нами ж, в ефірі її не видно) — розірвати; не рветься цілу хвилину — Bluetooth завис
  static uint32_t s_stuckAt = 0;
  if (s_linkUp) dropLink();
  if (!s_linkUp) s_stuckAt = 0;
  else if (!s_stuckAt) s_stuckAt = millis() | 1;
  else if (millis() - s_stuckAt > 60000) { s_lastFail = "stuck"; lastResort("Bluetooth link does not close"); }

  // Bluetooth і Wi-Fi ESP32 ділять одне радіо: скан забирає ефір у Wi-Fi, а великі передачі під час скану застрягали.
  // Тож: перші 30 с після втрати камери — 2 с скану (40 %) / 1 с паузи (швидке перепідключення); далі — 1,2 с скану
  // раз на ~9 с (до 29.12.2026 — на ~16: щойно ввімкнену камеру міст міг помітити аж за хвилину). Поки міст шле велике (сторінка, знімок, оновлення) — не скануємо взагалі.
  static uint32_t s_searchSince = 0;
  if ((int32_t)(g_httpBusyUntil - millis()) > 0) { vTaskDelay(pdMS_TO_TICKS(250)); return; }
  if (!s_searchSince) s_searchSince = millis();
  const bool longSearch = millis() - s_searchSince > 30000;
  if (longSearch && !strcmp(g_cam.lastError, NO_DATA)) g_cam.lastError[0] = 0;   // пів хвилини не чути — її вимкнули, а не «з’єднуюсь знову»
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
  static uint32_t s_scanBad = 0;
  if (scan->start(dur, false, true)) {
    s_scanBad = 0;
    const uint32_t t0 = millis();
    while (!s_scanHit && scan->isScanning() && millis() - t0 < dur + 500) vTaskDelay(pdMS_TO_TICKS(50));
    if (scan->isScanning()) scan->stop();
  } else if (!s_scanBad) {
    s_scanBad = millis() | 1;
  } else if (millis() - s_scanBad > 60000) {       // пошук цілу хвилину навіть не починається — Bluetooth моста «завис»
    s_lastFail = "scan";
    lastResort("Bluetooth scan does not start");
  }
  g_bleScanning = false;

  if (!s_scanHit) {
    vTaskDelay(pdMS_TO_TICKS(!longSearch ? 1000 : ptzBusy() ? 15000 : 8000));   // голова їде — ефір потрібніший командам
    return;
  }
  s_searchSince = 0;
  const NimBLEAddress foundAddr = s_hitAddr;

  strlcpy(g_cam.cameraName, s_hitName, sizeof(g_cam.cameraName));
  Serial.printf("[BLE] found camera '%s' %s\n", g_cam.cameraName, foundAddr.toString().c_str());
  g_cam.ble = BleState::Connecting;

  if (!s_client) {
    NimBLEClient* c = NimBLEDevice::createClient();
    if (!c) { connFailed("Connect failed", bonded); return; }        // попередній ще не звільнився
    c->setClientCallbacks(&s_callbacks, false);
    c->setConnectTimeout(10 * 1000);
    CliLock l;
    s_client = c;
  }

  forgetChars();
  if (!s_client->connect(foundAddr)) { connFailed("Connect failed", bonded); return; }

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
    if (!pin && !refused) { connFailed("Link lost, retrying", bonded); return; }
    s_nConnFail++;
    s_lastFail = pin ? "pin" : "key";
    dropLink();
    if (refused && ++s_keyFails >= 3) { NimBLEDevice::deleteBond(addr); s_keyFails = 0; }
    vTaskDelay(pdMS_TO_TICKS(1500));
    return;
  }
  s_keyFails = 0;

  NimBLERemoteService* svc = s_client->getService(SERVICE_UUID);
  if (!svc) { connFailed("Camera service not found", bonded); return; }

  s_outChr = svc->getCharacteristic(OUT_CTRL_UUID);
  NimBLERemoteCharacteristic* in = svc->getCharacteristic(IN_CTRL_UUID);
  static uint8_t s_noIn = 0;                       // «характеристики даних немає» вірю лише з третього разу (обрив посеред пошуку — не рахується)
  if (in) s_noIn = 0; else if (s_noIn < 3 && s_client->isConnected()) s_noIn++;
  if (!s_outChr || (!in && s_noIn < 3)) { connFailed("Control characteristic not found", bonded); return; }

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
  // Далі — лише через свою змінну: s_statusChr обнуляє обробник розриву, а читання чекає на камеру. До 29.12.2026 обрив саме в цю мить
  // валив міст (звертання за нульовою адресою) — він перезавантажувався.
  NimBLERemoteCharacteristic* st = svc->getCharacteristic(STATUS_UUID);
  s_statusChr = st;
  if (st) {
    if (st->canRead()) {
      NimBLEAttValue v = st->readValue();
      if (v.size()) s_status = v.data()[0];
    }
    if (st->canNotify() || st->canIndicate()) {
      st->subscribe(st->canNotify(), [](NimBLERemoteCharacteristic*, uint8_t* d, size_t n, bool) {
        if (n >= 1) setStatus(d[0]);
      }, true);
    }
  }

  s_sessionRx = s_rxCount;
  s_inChr = in;
  if (in && (in->canIndicate() || in->canNotify())) {
    Serial.printf("[BLE] incoming characteristic: notify=%d indicate=%d\n", in->canNotify(), in->canIndicate());
    if (!subscribeIncoming()) { connFailed(s_client->isConnected() ? "Camera sends no data, reconnecting" : "Link lost, retrying", bonded); return; }
  }
  if (!s_client->isConnected()) { connFailed("Link lost, retrying", bonded); return; }      // зв’язок зник, поки читали відомості

  txClear();
  s_failRow = 0;
  s_connectedAt = s_lastRx = s_flowSince = s_askedAt = millis();
  s_asked = 0;
  s_even = false;
  s_quietGap = QUIET_MS;
  g_cam.lastError[0] = 0;
  g_cam.ble = BleState::Connected;
  Serial.printf("[BLE] MTU=%u\n", (unsigned)s_client->getMTU());
  fullReset(4000);                    // дать камере закончить «начальный пакет», потом запросить всё заново (askAll)
  Serial.printf("[BLE] ready, model='%s' protocol='%s' status=0x%02x\n", s_model, s_proto, s_status);
}

// «Обновить все значения»: запись 0x01 («питание включено») в Camera Status. Проверено на Pocket 4K: камера в ответ
// присылает свой полный набор параметров заново (при обычном подключении набор бывает неполным). Камера уже включена,
// поэтому физически ничего не меняется; во время записи и у выключенной не просим (0x01 её включил бы). true — просьба записана в камеру.
// Стану камера ще не повідомила — дивимося, чи йдуть дані: вимкнена мовчить.
static bool poweredOn() {
  if (s_status != 0xFF) return s_status & 0x01;
  return s_rxCount != s_sessionRx && (int32_t)(millis() - s_lastRx) < 3000;
}
static bool doResync() {
  NimBLERemoteCharacteristic* chr = s_statusChr;
  if (!chr || !poweredOn()) return false;
  if (g_cam.recording) { Serial.println("[BLE] resync skipped: recording"); return false; }
  const uint8_t on = 0x01, n = s_fullTry;
  s_askedRx = s_rxCount;
  if (!s_full) { gotClear(); s_fullTry = n < 250 ? n + 1 : n; s_fullAt = millis() + FULL_WAIT[min(n, (uint8_t)(FULL_WAITS - 1))]; }   // хто б не просив — рахуємо набір
  s_wroteAt = millis();
  const bool ok = chr->writeValue(&on, 1, true);
  Serial.printf("[BLE] resync (status write) %s\n", ok ? "ok" : "FAILED");
  s_askedAt = millis();
  if (ok && !s_asked) s_asked = 1;                    // відповіді не буде — watchCamera() підпишеться наново, а тоді й з’єднається
  return ok;
}

// Чи камера справді говорить. Мовчить понад 6 с — читаємо її стан, підписуємося ще раз і просимо всі значення; не відповіла й на це —
// з’єднання «глухе» (false): розірвати й під’єднатися знову. Відповіла — їй просто не було чого сказати, наступного разу чекаємо
// вчетверо довше (до 5 хв). Вимкнену (біт живлення 0) не чіпаємо, лише поглядаємо, чи ввімкнули. Під час запису нічого не просимо, а
// з’єднуємося заново лише з камерою, яка щойно слала рівно й раптом замовкла на пів хвилини: запис від з’єднання не залежить, а чи він
// триває, камера скаже сама у відповідь на перше «оновити все» (10.1), як і після звичайного обриву.
static bool watchCamera() {
  if (!s_inChr) return millis() - s_connectedAt < 60000;   // характеристики даних не знайшлося: хвилину керуємо наосліп і шукаємо її знову
  const uint32_t now = millis();
  const int32_t d = (int32_t)(now - s_lastRx);        // s_lastRx пише інша задача: може бути «новішим» за now
  const uint32_t quiet = d > 0 ? (uint32_t)d : 0;
  const bool heard = s_rxCount != s_sessionRx;        // у цьому з’єднанні камера вже щось казала
  if (heard) { s_staleRow = 0; s_tried = 0; }
  if (quiet < 3000 && (int32_t)(now - s_flowSince) > 15000) { s_quietGap = QUIET_MS; s_even = true; s_blindRedo = false; }
  if (s_asked && s_rxCount != s_askedRx) { s_asked = 0; s_quietGap = min(s_quietGap * 4, QUIET_MAX); }   // відповіла
  if (g_cam.recording && !s_even) return true;
  if (s_asked) {
    // без жодного значення кілька з’єднань поспіль — чекаємо дедалі довше, щоб не миготіти «під’єднана / шукаю»
    if (now - s_askedAt < ANSWER_MS << s_staleRow) return true;
    if (s_status != 0xFF && !(s_status & 0x01)) { s_asked = 0; return true; }   // тим часом повідомила, що вимкнена
    if (s_asked == 2) { s_asked = 0; return false; }
  } else {
    const uint32_t gap = g_cam.recording ? max(s_quietGap, QUIET_REC) : s_quietGap;
    if (quiet < gap || now - s_askedAt < gap) return true;
  }
  s_askedAt = now;
  readStatus();
  if (s_status != 0xFF && !(s_status & 0x01)) { s_asked = 0; return true; }
  s_nNudge++;
  Serial.printf("[BLE] camera is silent for %lu s, status 0x%02x — asking\n", (unsigned long)(quiet / 1000), s_status);
  fullReset(4000);                                    // змовкла, може, посеред відповіді: набір перевіряємо заново
  if (!subscribeIncoming()) return false;
  s_askedRx = s_rxCount;
  if (!doResync() && heard && !s_even) {              // попросити нема як, а слово від неї вже було: мовчання — не доказ
    s_asked = 0;
    s_quietGap = min(s_quietGap * 4, QUIET_MAX);
    if (s_quietGap == QUIET_MAX && !s_blindRedo) { s_blindRedo = true; return false; }   // але дві хвилини мовчання — привід з’єднатися наново, один раз
    return true;
  }
  s_askedAt = millis();
  s_asked = 2;
  return true;
}

// Попросити всі значення, коли камера до цього готова (біт 0x02 її стану; не з’явився за 10 с — просимо й так), і просити знову, поки повний
// набір не прийде. false — не помогло: з’єднатися наново, як досі доводилося робити рукою.
static bool askAll() {
  const uint32_t now = millis();
  if (s_full || (int32_t)(now - s_fullAt) < 0) return true;
  if (s_fullTry && (int32_t)(now - s_lastRx) > 3000) { s_fullAt = now + 250; return true; }   // замовкла зовсім — це вже справа watchCamera()
  if (s_status != 0xFF && !(s_status & 0x01) && (int32_t)(now - s_lastRx) < 3000) {   // каже «вимкнена», а дані йдуть: стан застарів
    s_fullAt = now + 5000;
    readStatus();
    return true;
  }
  const bool settled = s_status != 0xFF && (s_status & 0x02);
  if (g_cam.recording || !poweredOn() || (!settled && now - s_connectedAt < 10000)) { s_fullAt = now + 250; return true; }
  if (s_fullTry >= FULL_REDO && !s_fullRedone) {
    if (ptzBusy() || fz::updating()) { s_fullAt = now + 1000; return true; }   // голова їде — пошук камери забрав би ефір у команд
    s_fullRedone = true;
    return false;
  }
  const uint8_t n = s_fullTry;
  if (!doResync()) {                                  // нема куди писати чи не записалося
    if (s_fullTry == n && n < 250) s_fullTry = n + 1;
    s_fullAt = millis() + (n < FULL_REDO ? 5000 : 300000);
  }
  return true;
}

static void bleTask(void*) {
  for (;;) {
    if (s_stop) { vTaskDelay(pdMS_TO_TICKS(100)); continue; }
    if (!s_client || !s_client->isConnected() || !s_outChr) {
      connectFlow();
      continue;
    }
    if (!watchCamera()) {
      s_nStale++;
      if (s_staleRow < 5) s_staleRow++;
      s_lastFail = "no data";
      setError(NO_DATA);
      dropLink();
      vTaskDelay(pdMS_TO_TICKS(300));
      if (s_staleRow >= 2) newClient();
      if (s_staleRow >= 3) lastResort("camera is connected, but sends no data");
      continue;
    }
    // Камера Pocket 4K таймкод уведомлениями не шлёт — если их нет, читаем характеристику сами (≈2 раза в секунду)
    NimBLERemoteCharacteristic* tc = s_tcChr;
    if (tc && tc->canRead() && millis() - s_tcLastMs > 500) {
      s_tcLastMs = millis();
      NimBLEAttValue v = tc->readValue();
      if (v.size() >= 4) {
        static bool first = true;
        if (first) { first = false; Serial.printf("[BLE] timecode read: %02x %02x %02x %02x\n", v.data()[0], v.data()[1], v.data()[2], v.data()[3]); }
        memcpy(s_tc, v.data(), 4);
        s_tcValid = true;
      }
    }
#if BLE_AUTO_RESYNC
    if (!askAll()) {
      s_lastFail = "not all values";
      dropLink();
      continue;
    }
#endif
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
  s_cliMx = xSemaphoreCreateMutex();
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

// up — скільки секунд триває з’єднання; quiet — скільки секунд камера мовчить; nudges — скільки разів перепитували; stale — скільки разів
// з’єднувалися заново, бо дані не йшли; connFail / subFail — невдалі спроби з’єднатися й підписатися, lastFail — остання причина.
String cameraDiagJson() {
  char b[200];
  snprintf(b, sizeof b, "{\"queued\":%u,\"merged\":%lu,\"busy\":%lu,\"writeFail\":%lu,\"drops\":%lu,\"dropReason\":%d",
           (unsigned)s_qCount, (unsigned long)s_nMerged, (unsigned long)s_nBusy, (unsigned long)s_nWriteFail, (unsigned long)s_nDisc, (int)s_lastDisc);
  String s = b;
  const bool on = g_cam.ble == BleState::Connected;
  const int32_t q = (int32_t)(millis() - s_lastRx);
  snprintf(b, sizeof b, ",\"up\":%lu,\"quiet\":%lu,\"nudges\":%lu,\"stale\":%lu,\"connFail\":%lu,\"subFail\":%lu,\"lastFail\":\"%s\",\"rssi\":%d",
           on ? (unsigned long)((millis() - s_connectedAt) / 1000) : 0UL, on && q > 0 ? (unsigned long)(q / 1000) : 0UL, (unsigned long)s_nNudge,
           (unsigned long)s_nStale, (unsigned long)s_nConnFail, (unsigned long)s_nSubFail, s_lastFail, s_rssi);
  s += b;
  // повний набір значень: чи прийшов, скільки разів просили, за скільки секунд після з’єднання прийшов
  snprintf(b, sizeof b, ",\"full\":%s,\"asks\":%u,\"fullAfter\":%.1f}", on && s_full ? "true" : "false", (unsigned)s_fullTry, s_fullTook / 1000.0);
  s += b;
  return s;
}

void cameraBleStop() {
  s_stop = true;
  if (!s_cliMx) return;
  if (xSemaphoreTake(s_cliMx, pdMS_TO_TICKS(200))) {
    if (s_client && s_client->isConnected()) s_client->disconnect();
    xSemaphoreGive(s_cliMx);
  }
  for (int i = 0; i < 12 && s_linkUp; i++) vTaskDelay(pdMS_TO_TICKS(50));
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
  if (g_cam.ble != BleState::WaitingPin) return false;
  CliLock l;
  if (!s_client) return false;
  g_cam.ble = BleState::Pairing;
  return NimBLEDevice::injectPassKey(s_client->getConnInfo(), pin);
}

void cameraForgetPairing() {
  NimBLEDevice::deleteAllBonds();
  { CliLock l; if (s_client && s_client->isConnected()) s_client->disconnect(); }
  setError("Pairing cleared");
}
