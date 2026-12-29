#pragma once
// Модель NimBLE-Arduino 2.x і самої камери (Pocket 4K): лише те, чим користується src/camera_ble.cpp. Поведінка камери — за журналом
// проєкту: після підписки шле ≈2 сповіщення за секунду; запис 0x01 у Camera Status — надсилає всі значення за 1–2 с.
#include <Arduino.h>
#include <random>
#include <vector>
#define BLE_HS_HCI_ERR(x) (0x200 + (x))
#define BLE_ERR_CONN_TERM_MIC 0x3D
#define BLE_HS_IO_KEYBOARD_ONLY 2

// Що допомагає камері, яка «під’єднана, але мовчить»
enum Cure { C_NONE, C_RESUB, C_RESYNC, C_RECONNECT, C_CLIENT, C_REBOOT };
struct World {
  bool visible = true, bonded = true, power = true;
  double seen = 0.8;                              // імовірність почути камеру за 1 с пошуку з вікном 40 %
  int connFail = 0, svcMissing = 0, inMissing = 0, dscMissing = 0, subFail = 0, refuse = 0, scanFail = 0, lost = 0;   // скільки разів поспіль не вийде
  bool pinWrong = false, statusReadable = true, silent = false;   // silent — камера здорова, але сама не говорить: лише відповідає
  Cure mute = C_NONE;                             // дані не йдуть, поки не зробити цього
  bool stuckClient = false, stuckStack = false;   // клієнт бібліотеки застряг «ще не роз’єднано» / Bluetooth моста — до перезапуску
  bool rec = false;                               // камера пише (вона скаже про це лише у відповіді на «оновити все»)
  bool lostEvent = false;                         // бібліотека не дізналася про обрив: стан клієнта так і лишився «з’єднано»
  uint32_t dropAt = 0, nextData = 0, blockOps = 0;
  // повний набір: стан камера повідомляє сама через statusAt після з’єднання; прохання до readyAt і перші deaf прохань вона пропускає; noRec — без 10.1
  uint32_t statusAt = 0xFFFFFFFF, readyAt = 0, statusBack = 0; int deaf = 0; bool busy = false, noRec = false, noStatus = false, blink = false; uint8_t said = 0xFF;
  // стан
  bool link = false, sub = false; uint32_t linkAt = 0;
  // лічба
  int connects = 0, drops = 0, resyncs = 0, statusReads = 0, subs = 0, clients = 0, notes = 0, pins = 0, bondsDeleted = 0, woke = 0;
  std::mt19937 rnd{1};
  double r() { return std::uniform_real_distribution<double>(0, 1)(rnd); }
};
extern World W;

struct NimBLEUUID { std::string v; NimBLEUUID(const char* c) : v(c) {} NimBLEUUID(uint16_t x) { char b[8]; snprintf(b, sizeof b, "%04X", x); v = b; } bool operator==(const NimBLEUUID& o) const { return v == o.v; } };
struct NimBLEAddress { int a = 0; std::string toString() const { return "90:fd:9f:00:00:01"; } bool operator==(const NimBLEAddress& o) const { return a == o.a; } };
struct NimBLEAttValue { std::vector<uint8_t> d; const uint8_t* data() const { return d.data(); } size_t size() const { return d.size(); } };
struct NimBLEConnInfo { bool e = false; bool isEncrypted() const { return e; } bool isBonded() const { return e; } };
struct NimBLEClient;
struct NimBLERemoteDescriptor {};
struct NimBLERemoteCharacteristic {
  typedef std::function<void(NimBLERemoteCharacteristic*, uint8_t*, size_t, bool)> cb;
  std::string id; cb f; bool desc = false; NimBLERemoteDescriptor d;
  bool canRead() const; bool canWrite() const { return id != "in"; } bool canNotify() const { return id == "tc" || id == "status"; } bool canIndicate() const { return id == "in"; }
  NimBLEAttValue readValue();
  bool writeValue(const uint8_t* p, size_t n, bool);
  NimBLERemoteDescriptor* getDescriptor(const NimBLEUUID&);
  bool subscribe(bool, cb c, bool);
};
struct NimBLERemoteService { NimBLERemoteCharacteristic* getCharacteristic(const NimBLEUUID& u); };
struct NimBLEClientCallbacks { virtual ~NimBLEClientCallbacks() {} virtual void onConnect(NimBLEClient*) {} virtual void onDisconnect(NimBLEClient*, int) {} virtual void onPassKeyEntry(NimBLEConnInfo&) {} virtual void onAuthenticationComplete(NimBLEConnInfo&) {} };
struct NimBLEClient {
  enum { OFF, CONNECTING, ON, CLOSING } st = OFF; NimBLEClientCallbacks* cb = nullptr; NimBLEConnInfo info; int err = 0; bool stuck = false, del = false;
  uint32_t closeAt = 0;
  bool isConnected() const { return st == ON; }
  bool disconnect(uint8_t = 0x13);
  bool connect(const NimBLEAddress&);
  bool secureConnection();
  NimBLEConnInfo& getConnInfo() { return info; }
  int getLastError() const { return err; }
  NimBLEAddress getPeerAddress() const { return {}; }
  NimBLERemoteService* getService(const NimBLEUUID& u);
  int getMTU() const { return 64; }
  void setClientCallbacks(NimBLEClientCallbacks* c, bool) { cb = c; }
  void setConnectTimeout(uint32_t) {}
};
struct NimBLEAdvertisedDevice { std::vector<uint8_t> pay = {2, 1, 6}; int8_t rssi = -61; bool cam = true; bool isAdvertisingService(const NimBLEUUID&) const { return cam && !W.bonded; } NimBLEAddress getAddress() const { return {cam ? 0 : 7}; } std::string getName() const { return ""; } int8_t getRSSI() const { return rssi; } const std::vector<uint8_t>& getPayload() const { return pay; } };
struct NimBLEScanCallbacks { virtual ~NimBLEScanCallbacks() {} virtual void onResult(const NimBLEAdvertisedDevice*) {} };
struct NimBLEScan {
  NimBLEScanCallbacks* cb = nullptr; bool on = false; uint32_t till = 0; double duty = .4;
  void setActiveScan(bool) {} void setInterval(int i) { iv = i; } void setWindow(int w) { duty = (double)w / iv; } void setMaxResults(int) {}
  void setScanCallbacks(NimBLEScanCallbacks* c, bool d) { cb = c; dup = d; }
  bool dup = false;
  bool start(uint32_t ms, bool, bool); bool isScanning() const { return on; } bool stop() { on = false; return true; }
  int iv = 100;
};
struct NimBLEDevice {
  static NimBLEClient* one;
  static int getNumBonds() { return W.bonded ? 1 : 0; } static NimBLEAddress getBondedAddress(int) { return {}; }
  static NimBLEScan* getScan() { static NimBLEScan s; return &s; }
  static NimBLEClient* createClient(); static bool deleteClient(NimBLEClient*);
  static bool deleteBond(const NimBLEAddress&) { W.bonded = false; W.bondsDeleted++; return true; } static bool deleteAllBonds() { W.bonded = false; return true; }
  static bool injectPassKey(const NimBLEConnInfo&, uint32_t) { return true; }
  static void init(const char*) {} static void setPower(int) {} static void setSecurityAuth(bool, bool, bool) {} static void setSecurityIOCap(int) {}
};
