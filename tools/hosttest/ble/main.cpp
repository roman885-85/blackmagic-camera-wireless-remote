// Зв’язок моста з камерою (src/camera_ble.cpp) на комп’ютері: справжній код моста, модель бібліотеки Bluetooth і камери з усіма бідами —
// підписка не вийшла, дані змовкли, з’єднання не вдається, клієнт бібліотеки застряг, камеру вимкнули. Перевіряємо головне: міст
// завжди сам повертає камеру, «під’єднана» означає «дані йдуть», а здорову камеру ніхто не смикає. Запуск — ../run.sh ble
#include "stub/NimBLEDevice.h"
#include "camera_ble.cpp"
#include <sys/wait.h>
#include <deque>
#include <set>
#include <unistd.h>

uint32_t g_ms = 0, g_end = 0; bool g_log = false; SerialT Serial; void (*g_task)(void*) = nullptr;
World W; CameraState g_cam; NimBLEClient* NimBLEDevice::one = nullptr;
static bool g_busy = false, g_fzUpd = false;
bool ptzBusy() { return g_busy; }
namespace fz { bool updating() { return g_fzUpd; } }
bool extrasLocked(const uint8_t*) { return false; } void extrasTrack(const uint8_t*) {}
static int g_sessions = 0; static std::string g_reboot;
// Що надсилає справжня Pocket 4K (записано 29.12.2026): PART — сама після з’єднання, REST — лише у відповідь на «оновити все»; 10.1 — остання
static const int PART[] = {0x002, 0x003, 0x007, 0x102, 0x107, 0x108, 0x109, 0x10A, 0x10C, 0x10E, 0x10F, 0x303, 0x900, 0x901, 0x902, 0x905, 0x906, 0x907, 0xA00, 0xC0F};
static const int REST[] = {0x300, 0x407, 0x908, 0xA05, 0xC00, 0xC01, 0xC02, 0xC03, 0xC04, 0xC05, 0xC09, 0xC0A, 0xC0B, 0xC0C, 0xC0E, 0xA01};
static std::set<int> g_have; static uint32_t o_whole = 0;       // що міст зберіг у цьому з’єднанні; відколи набір повний
static bool whole() { for (int k : PART) if (!g_have.count(k)) return false; for (int k : REST) if (!(k == 0xA01 && W.noRec) && !g_have.count(k)) return false; return true; }
void storeBegin() {} void storeNewSession() { g_sessions++; g_have.clear(); o_whole = 0; }
void storePut(uint8_t c, uint8_t p, uint8_t, const uint8_t*, uint8_t) { g_have.insert(c * 256 + p); if (!o_whole && whole()) o_whole = g_ms; }
#ifdef OLD
void cameraBleStop() {}
static uint32_t s_tried, s_nNudge = 0, s_nConnFail = 100; static bool s_even = true;
#else
void bridgeRestart(Why, const char* why) { g_reboot = why; cameraBleStop(); throw Rebooted{}; }
#endif

// ---- камера
static NimBLERemoteCharacteristic C_in{"in"}, C_out{"out"}, C_tc{"tc"}, C_status{"status"}, C_name{"name"}, C_proto{"proto"}, C_model{"model"};
static uint32_t g_lastNote = 0; static std::vector<uint32_t> g_dropAfter; static bool g_badClient = false;
static std::deque<int> g_burst;
static void burst(bool all) { g_burst.clear(); for (int k : PART) g_burst.push_back(k); if (all) for (int k : REST) if (!(k == 0xA01 && W.noRec)) g_burst.push_back(k); }
static void note() {
  static uint8_t v = 0; uint8_t p[12] = {255, 6, 0, 0, 9, 0, 2, 0, v++, 1, 0, 0};
  if (!g_burst.empty()) {
    p[4] = g_burst.front() >> 8; p[5] = g_burst.front() & 255; g_burst.pop_front();
    if (p[4] == 10 && p[5] == 1) { const uint8_t t[12] = {255, 5, 0, 0, 10, 1, 1, 2, (uint8_t)(W.rec ? 2 : 0), 0, 0, 0}; memcpy(p, t, 12); }   // у відповіді на «оновити все» є й 10.1 — пише чи ні
  }
  W.notes++; g_lastNote = g_ms; if (C_in.f) C_in.f(&C_in, p, 12, false);
}
static void statusNote(uint8_t v) { if (C_status.f) C_status.f(&C_status, &v, 1, true); }
static void down(int why) { NimBLEClient* c = NimBLEDevice::one; W.link = W.sub = false; g_burst.clear(); if (!c || W.lostEvent) return; c->st = NimBLEClient::OFF; W.drops++; if (c->cb) c->cb->onDisconnect(c, why); if (c->del) { delete c; NimBLEDevice::one = nullptr; } }
bool NimBLERemoteCharacteristic::canRead() const { return id == "status" ? W.statusReadable : id == "proto" || id == "model"; }
NimBLEAttValue NimBLERemoteCharacteristic::readValue() { advance(60); if (!W.link) return {}; if (id == "status") { W.statusReads++; return {{(uint8_t)(W.power ? 3 : 2)}}; } return {{'P', '4', 'K'}}; }
bool NimBLERemoteCharacteristic::writeValue(const uint8_t* p, size_t n, bool) {
  const uint8_t said = W.said; advance(40); if (!W.link) return false;
  if (id == "status" && n && p[0] == 1) { W.resyncs++; if (!W.power && said == 2 && W.said == 2) { W.woke++; if (g_log) printf("%8.1f  !! просить у вимкненої, стан у моста %02x\n", g_ms / 1000.0, s_status); } if (W.mute == C_RESYNC) W.mute = C_NONE;
    if (g_ms - W.linkAt < W.readyAt) return true; if (W.deaf > 0) { W.deaf--; return true; }                      // записалося, а камера пропустила повз вуха
    if (W.sub && W.power && W.mute == C_NONE) { burst(true); if (W.said == 3) { statusNote(W.said = W.blink ? 0 : 1); W.statusBack = g_ms + 6000; } } }
  return true;
}
NimBLERemoteDescriptor* NimBLERemoteCharacteristic::getDescriptor(const NimBLEUUID&) { if (desc) return &d; advance(60); if (!W.link) return nullptr; if (id == "in" && W.dscMissing > 0) { W.dscMissing--; return nullptr; } desc = true; return &d; }
bool NimBLERemoteCharacteristic::subscribe(bool, cb c, bool) {
  f = c; if (!getDescriptor(NimBLEUUID((uint16_t)0x2902))) return true;                 // так робить і бібліотека: «гаразд», хоча не підписалася
  advance(40); if (!W.link) return false;
  if (id != "in") return true;
  if (W.subFail > 0) { W.subFail--; return false; }
  if (W.mute == C_RESUB && W.sub) W.mute = C_NONE;
  W.subs++; W.sub = true; W.nextData = g_ms + 300; if (W.power && W.mute == C_NONE) burst(false);
  return true;
}
NimBLERemoteCharacteristic* NimBLERemoteService::getCharacteristic(const NimBLEUUID& u) {
  if (!W.link) return nullptr; advance(20); if (!W.link) return nullptr;
  if (u == OUT_CTRL_UUID) return &C_out; if (u == TIMECODE_UUID) return &C_tc; if (u == STATUS_UUID) return W.noStatus && W.connects < 2 ? nullptr : &C_status; if (u == DEVICE_NAME_UUID) return &C_name; if (u == PROTOCOL_UUID) return &C_proto;
  if (u == IN_CTRL_UUID) { if (W.inMissing > 0) { W.inMissing--; return nullptr; } return &C_in; }
  return &C_model;
}
NimBLERemoteService* NimBLEClient::getService(const NimBLEUUID& u) { static NimBLERemoteService s; if (!W.link) return nullptr; advance(150); if (!W.link) return nullptr; if (u == SERVICE_UUID && W.svcMissing > 0) { W.svcMissing--; return nullptr; } return &s; }
bool NimBLEClient::connect(const NimBLEAddress&) {
  if (st != OFF || g_badClient) { err = 1; return false; }
  if (W.stuckStack) { advance(10000); err = 13; return false; }
  if (W.connFail > 0) { W.connFail--; advance(3000); err = 13; return false; }
  if (!W.visible) { advance(10000); err = 13; return false; }
  advance(150 + (int)(W.r() * 40) * 10);
  for (auto* c : {&C_in, &C_out, &C_tc, &C_status, &C_name, &C_proto, &C_model}) { c->f = nullptr; c->desc = false; }
  st = ON; info.e = false; W.said = 0xFF; W.statusBack = 0; W.link = true; W.sub = false; W.linkAt = g_ms; W.connects++; if (W.mute == C_RECONNECT && W.connects > 1) W.mute = C_NONE;
  if (!g_dropAfter.empty()) { W.dropAt = g_ms + g_dropAfter.front(); g_dropAfter.erase(g_dropAfter.begin()); }
  if (cb) cb->onConnect(this);
  return true;
}
bool NimBLEClient::secureConnection() {
  if (W.lost > 0) { W.lost--; advance(200); down(0x208); err = 0x208; return false; }
  if (W.refuse > 0) { W.refuse--; advance(300); err = 0x205; return false; }
  if (!W.bonded) { W.pins++; if (cb) cb->onPassKeyEntry(info); if (W.pinWrong) { advance(30000); down(0x213); err = 0x213; return false; } advance(5000); W.bonded = true; }
  advance(300); if (!W.link) { err = 0x208; return false; } info.e = true; if (cb) cb->onAuthenticationComplete(info); return true;
}
bool NimBLEClient::disconnect(uint8_t) { if (st != ON || W.lostEvent) return true;   // «немає такого з’єднання»: стан клієнта не міняється
  st = CLOSING; closeAt = g_ms + 60; if (W.stuckClient) { W.link = W.sub = false; closeAt = 0xFFFFFFFF; } return true; }
NimBLEClient* NimBLEDevice::createClient() { if (one) return nullptr; W.clients++; g_badClient = false; if (W.mute == C_CLIENT && W.clients > 1) W.mute = C_NONE; return one = new NimBLEClient(); }
bool NimBLEDevice::deleteClient(NimBLEClient* c) { if (c->st == NimBLEClient::ON || c->st == NimBLEClient::CLOSING) { c->del = true; c->disconnect(); } else { delete c; one = nullptr; } return true; }
bool NimBLEScan::start(uint32_t ms, bool, bool) { if (W.scanFail > 0 || W.stuckStack && false) { W.scanFail--; return false; } on = true; till = g_ms + ms; return true; }

// ---- спостерігач
static uint32_t o_false = 0, o_first = 0, o_bad = 0, o_badMax = 0, o_badAll = 0, o_flips = 0; static bool o_was = false;
static std::function<void(uint32_t)> g_play; static bool g_beacons = false; static std::string g_ear[4]; static int g_earOk[4] = {-1, -1, -1, -1};
static std::string earNow() { char b[400]; cameraEarJson(b, sizeof b); return b; }
void worldTick() {
  if (g_play) g_play(g_ms);
  NimBLEScan* sc = NimBLEDevice::getScan();
  if (sc->on) { if (W.visible && !W.link && sc->cb && W.r() > pow(1 - W.seen, .01 * sc->duty / .4)) { NimBLEAdvertisedDevice d; sc->cb->onResult(&d); } if (g_ms >= sc->till) sc->on = false; }
  if (sc->on && sc->cb && g_beacons) {                            // маячки модулів nRF24 і чужі пристрої: сила — 40 + чий ×20 + канал ×3, ±2 дБ
    static uint32_t q = 0; q++; NimBLEAdvertisedDevice d; d.cam = false; const uint8_t who = q % 2, k = q / 2 % 3;
    for (int alien = 0; alien < 3; alien++) {
      d.pay = {5, 0xFF, 0xFF, 0xFF, who, (uint8_t)(37 + k)}; d.rssi = (int8_t)(-40 - 20 * who - 3 * k + (int)(q / 6 % 5) - 2);
      if (alien == 1) { d.pay = {5, 0xFF, 0x4C, 0, who, 37}; d.rssi = -5; } if (alien == 2) { d.pay = {7, 0xFF, 0xFF, 0xFF, who, 37, 1, 2}; d.rssi = -5; }
      sc->cb->onResult(&d);
    }
  }
  NimBLEClient* c = NimBLEDevice::one;
  if (c && c->st == NimBLEClient::CLOSING && g_ms >= c->closeAt) down(0x216);
  if (W.link && W.dropAt && g_ms >= W.dropAt) { W.dropAt = 0; down(0x208); }
  if (W.link && W.sub && W.power && W.mute == C_NONE) {
    if (!g_burst.empty() && g_ms % 40 == 0) note(); else if (!W.silent && g_ms >= W.nextData) { W.nextData = g_ms + 300 + (int)(W.r() * 100) * 10; note(); }
  }
  // стан камера повідомляє сама: через statusAt після з’єднання, а далі — щойно зміниться; busy — поки надсилає початковий набір, стан 1
  if (W.link && C_status.f && W.statusAt != 0xFFFFFFFF && g_ms - W.linkAt >= W.statusAt) {
    if (W.statusBack && g_ms >= W.statusBack) W.statusBack = 0;
    const uint8_t now = !W.power ? 2 : W.statusBack ? (W.blink ? 0 : 1) : W.busy && g_ms - W.linkAt < W.readyAt ? 1 : 3; if (now != W.said) { const bool woke = W.said == 2 && now == 3; statusNote(W.said = now); if (woke && W.sub) burst(false); }
  }
  const bool says = g_cam.ble == BleState::Connected; if (says != o_was) { o_was = says; o_flips++; }
  if (says && !W.link) o_false += 10;
  const bool good = says && W.link && (W.silent || !W.power || (g_lastNote && g_ms - g_lastNote < 3000));
  if (good && !o_first) o_first = g_ms;
  o_bad = good ? 0 : o_bad + 10; if (!good) o_badAll += 10; o_badMax = max(o_badMax, o_bad);
}

// Наприкінці камера з’єднана, ввімкнена й говорить — отже, міст мусить мати всі її значення
static std::string all36(bool mayAsk = true) {
  if (g_cam.ble != BleState::Connected || !W.link || !W.sub || !W.power || W.mute != C_NONE || g_cam.recording || !g_burst.empty() || W.deaf > 100 || !mayAsk) return "";
  if (whole()) return ""; char b[120]; snprintf(b, sizeof b, "набір значень неповний: %d із 36, просив %d разів", (int)g_have.size(), W.resyncs); return b;
}
struct Sc { const char* name; uint32_t minutes; std::function<void()> set; std::function<std::string()> judge; };
static std::string bad(const char* f, ...) { char b[200]; va_list a; va_start(a, f); vsnprintf(b, sizeof b, f, a); va_end(a); return b; }
#define NEED(c, ...) if (!(c)) return bad(__VA_ARGS__)
static double S(uint32_t ms) { return ms / 1000.0; }
static std::string calm(double first, int connects = 1) {       // камера на місці, і ніхто її не смикав
  NEED(o_first && S(o_first) <= first, "дані пішли лише за %.1f с", S(o_first)); NEED(g_reboot.empty(), "міст перезапустився: %s", g_reboot.c_str());
  NEED(W.connects <= connects, "з’єднань %d", W.connects); NEED(o_false <= 100, "«під’єднана» без зв’язку %u мс", o_false); return "";
}
static bool g_real = false;                                     // як справжня Pocket 4K (виміряно 29.12.2026): стан повідомляє сама — 1, а за 4,3 с 3; доти прохань не чує
// (5600: з’єднання в моделі налаштовується ще 1,3 с)
static bool g_after = false;                                    // другий старт — після перезапуску заради камери
static std::string reboots(double by) {                        // інше не допомагає: один перезапуск, а після нього — жодного
  if (g_after) { NEED(g_reboot.empty(), "перезапуск удруге: %s", g_reboot.c_str()); return ""; }
  NEED(!g_reboot.empty() && S(g_ms) < by, "не перезапустився (%.0f с)", S(g_ms)); return "";
}

static std::vector<Sc> scenarios() {
  return {
    {"здорова камера, година", 60, [] {}, [] { NEED(s_even && s_nNudge == 0, "міст перепитував камеру %u разів", s_nNudge); NEED(W.resyncs == 1 && W.subs == 1, "зайві звертання: оновлень %d, підписок %d", W.resyncs, W.subs); NEED(o_flips == 1, "перемикань %u", o_flips); return calm(9); }},
    {"підписка вийшла з третього разу", 5, [] { W.subFail = 2; }, [] { return calm(10); }},
    {"підписка не виходить у трьох з’єднаннях", 5, [] { W.subFail = 9; }, [] { return calm(40, 4); }},
    {"не знайшлося, куди записати підписку (бібліотека каже «гаразд»)", 5, [] { W.dscMissing = 2; }, [] { return calm(12, 1); }},
    {"те саме чотири з’єднання поспіль", 5, [] { W.dscMissing = 12; }, [] { return calm(60, 5); }},
    {"немає характеристики даних у двох з’єднаннях", 5, [] { W.inMissing = 2; }, [] { return calm(30, 3); }},
    {"немає служби камери у трьох з’єднаннях", 5, [] { W.svcMissing = 3; }, [] { return calm(35, 4); }},
    {"мовчить, поки не підписатися ще раз", 5, [] { W.mute = C_RESUB; W.silent = false; }, [] { return calm(40, 3); }},
    {"мовчить, поки не попросити все", 5, [] { W.mute = C_RESYNC; }, [] { return calm(12, 1); }},
    {"мовчить, поки не з’єднатися заново", 5, [] { W.mute = C_RECONNECT; }, [] { return calm(30, 2); }},
    {"мовчить, поки не взяти нового клієнта", 10, [] { W.mute = C_CLIENT; }, [] { return calm(90, 4); }},
    {"мовчить до перезапуску моста", 60, [] { W.mute = C_REBOOT; }, [] {
      if (g_after) { NEED(W.connects < 30, "за годину з’єднувався %d разів", W.connects); }
      return reboots(150); }},
    {"те саме, а голова їде", 30, [] { W.mute = C_REBOOT; g_busy = true; }, [] { NEED(g_reboot.empty(), "перезапуск під час руху голови"); return std::string(); }},
    {"те саме, а прошивається блок FZ-1", 30, [] { W.mute = C_REBOOT; g_fzUpd = true; }, [] { NEED(g_reboot.empty(), "перезапуск під час оновлення блока"); return std::string(); }},
    {"з’єдналася з шостого разу", 5, [] { W.connFail = 5; }, [] { return calm(50); }},
    {"не з’єднується зовсім (Bluetooth моста завис)", 60, [] { W.stuckStack = true; }, [] {
      return reboots(150); }},
    {"зіпсувався клієнт бібліотеки", 5, [] { g_badClient = true; g_play = [](uint32_t) { if (W.clients == 1) g_badClient = true; }; }, [] { return calm(30); }},
    {"клієнт застряг «ще не роз’єднано»", 30, [] { W.stuckClient = true; W.svcMissing = 1; }, [] { return reboots(240); }},
    {"пошук не починається зовсім", 30, [] { W.scanFail = 1 << 30; }, [] { return reboots(240); }},
    {"пошук не починається 5 разів", 5, [] { W.scanFail = 5; }, [] { return calm(20); }},
    {"здорова, але мовчазна: лише відповідає, 3 години", 180, [] { W.silent = true; }, [] { NEED(W.resyncs <= 45, "оновлень %d", W.resyncs); NEED(o_flips == 1, "перемикань %u", o_flips); return calm(9); }},
    {"вимкнена (Bluetooth живий) 30 хв, тоді ввімкнули", 40, [] { W.power = false; g_play = [](uint32_t t) { if (t == 1800000) { W.power = true; W.sub = true; W.mute = C_RESYNC; } }; }, [] {
      NEED(o_flips == 1, "перемикань %u", o_flips); NEED(W.resyncs >= 1 && W.resyncs <= 4, "оновлень %d", W.resyncs); NEED(g_lastNote > g_ms - 3000 && o_badMax < 15000, "після ввімкнення даних немає %.0f с", S(o_badMax)); return calm(9); }},
    {"стан живлення не читається", 60, [] { W.statusReadable = false; }, [] { return calm(9); }},
    {"дані змовкли посеред роботи", 20, [] { g_play = [](uint32_t t) { if (t == 600000) W.mute = C_RECONNECT; }; }, [] { NEED(o_badMax < 25000, "без даних %.0f с", S(o_badMax)); return calm(9, 2); }},
    {"змовкли під час запису: з’єднатися заново, запис і його таймер — далі", 30, [] { g_play = [](uint32_t t) { if (t == 300000) { W.rec = true; camSetRecording(true); W.mute = C_RECONNECT; } }; }, [] {
      NEED(W.resyncs <= 2 && W.connects == 2, "оновлень %d, з’єднань %d", W.resyncs, W.connects); NEED(o_badMax < 50000, "без даних %.0f с", S(o_badMax));
      NEED(g_cam.recording && g_cam.recSince <= 300010, "запис %d, таймер від %.0f с", g_cam.recording, S(g_cam.recSince)); return calm(9, 2); }},
    {"обрив під час запису, а камеру зупинили її кнопкою", 10, [] { g_play = [](uint32_t t) { if (t == 60000) { W.rec = true; camSetRecording(true); } if (t == 120000) { W.rec = false; W.dropAt = t; } }; }, [] {
      NEED(!g_cam.recording, "міст досі думає, що камера пише"); return calm(9, 2); }},
    {"мовчазна камера під час запису: не чіпати зовсім", 60, [] { W.silent = true; g_play = [](uint32_t t) { if (t == 60000) g_cam.recording = true; }; }, [] {
      NEED(W.resyncs <= 3, "оновлень %d", W.resyncs); NEED(o_flips == 1, "перемикань %u", o_flips); return calm(9); }},
    {"мовчазна, і стан не читається", 120, [] { W.silent = true; W.statusReadable = false; }, [] { NEED(o_flips <= 3 && W.connects <= 2, "перемикань %u, з’єднань %d", o_flips, W.connects); return std::string(g_reboot); }},
    {"подія про обрив загубилась: «під’єднана» назавжди", 30, [] { if (!g_after) g_play = [](uint32_t t) { if (t == 300000) W.lostEvent = true, W.dropAt = t; }; }, [] {
      if (g_after) return reboots(0); NEED(!g_reboot.empty() && S(g_ms) < 300 + 150, "не перезапустився (%.0f с)", S(g_ms)); return std::string(); }},
    {"увімкнули сама себе: стан повідомила, значень не прислала", 20, [] { W.power = false; g_play = [](uint32_t t) { if (t == 600000) { W.power = true; W.silent = true; statusNote(3); } }; }, [] {
      NEED(W.resyncs >= 1, "значень не попросили"); NEED(W.notes > 30, "значень прийшло %d", W.notes); return calm(9); }},
    {"просили оновити під час запису", 20, [] { g_play = [](uint32_t t) { if (t == 300000) g_cam.recording = true; if (t == 330000) cameraResync(); if (t == 900000) g_cam.recording = false; }; }, [] { NEED(W.resyncs == 1, "оновлень %d", W.resyncs); return calm(9); }},
    {"камеру вимкнули на годину", 75, [] { g_play = [](uint32_t t) { if (t == 60000) { W.visible = false; down(0x208); } if (t == 3660000) W.visible = true; }; }, [] { NEED(o_badMax < 3600000 + 45000, "повернулась за %.0f с", S(o_badMax) - 3600); return calm(9, 2); }},
    {"кілька пошуків камеру чути погано", 30, [] { W.seen = .15; }, [] { return calm(90); }},
    {"зв’язок рветься щохвилини", 30, [] { g_play = [](uint32_t t) { if (t % 60000 == 0) W.dropAt = t; }; }, [] { NEED(o_badMax < 12000, "без даних %.0f с", S(o_badMax)); return calm(9, 40); }},
    {"зв’язок зник, поки читали відомості", 5, [] { g_dropAfter = {500, 700, 900, 1100}; }, [] { return calm(40, 5); }},
    {"зв’язок зник посеред шифрування", 5, [] { W.lost = 4; }, [] { return calm(40, 5); }},
    {"перше сполучення: коду ніхто не вводить", 60, [] { W.bonded = false; W.pinWrong = true; }, [] { NEED(g_reboot.empty(), "перезапустився під час сполучення"); NEED(W.clients == 1, "клієнтів %d", W.clients); NEED(W.pins > 50, "код питав %d разів", W.pins); return std::string(); }},
    {"перше сполучення", 5, [] { W.bonded = false; }, [] { return calm(15); }},
    {"камера тричі не прийняла ключ", 5, [] { W.refuse = 3; }, [] { NEED(W.bondsDeleted == 1 && W.pins == 1, "стерто ключів %d, код питав %d", W.bondsDeleted, W.pins); return calm(40, 4); }},
    // ---- повний набір значень (29.12.2026): після трьох пусків моста з чотирьох на справжній камері він лишився неповним
    {"як справжня: стан 1, за 4,3 с — 3, а раніше прохань не чує", 5, [] { W.statusReadable = false; W.statusAt = 700; W.busy = true; W.readyAt = 5600; }, [] { NEED(o_whole && o_whole < 12000, "повний набір за %.1f с", S(o_whole)); NEED(W.resyncs == 1, "оновлень %d", W.resyncs); return calm(9); }},
    {"стан повідомила лише за 6 с", 5, [] { W.statusReadable = false; W.statusAt = 6000; }, [] { NEED(o_whole && o_whole < 14000, "повний набір за %.1f с", S(o_whole)); NEED(W.resyncs == 1, "оновлень %d", W.resyncs); return calm(9); }},
    {"стан повідомила лише за 40 с", 5, [] { W.statusReadable = false; W.statusAt = 40000; }, [] { NEED(o_whole && o_whole < 18000, "повний набір за %.1f с", S(o_whole)); NEED(W.resyncs == 1, "оновлень %d", W.resyncs); return calm(9); }},
    {"перші 20 с на прохання не зважає", 5, [] { W.readyAt = 20000; }, [] { NEED(o_whole && o_whole < 40000, "повний набір за %.1f с", S(o_whole)); NEED(W.resyncs == (g_real ? 2 : 3), "оновлень %d", W.resyncs); return calm(9); }},
    {"перші чотири прохання пропустила", 10, [] { W.deaf = 4; }, [] { NEED(o_whole && o_whole < 130000, "повний набір за %.1f с", S(o_whole)); NEED(W.resyncs == 5 && W.connects == 1, "оновлень %d, з’єднань %d", W.resyncs, W.connects); return calm(9); }},
    {"не чує прохань, поки не з’єднатися наново", 10, [] { W.deaf = 5; }, [] { NEED(o_whole && o_whole < 210000, "повний набір за %.1f с", S(o_whole)); NEED(W.resyncs == 6 && W.connects == 2, "оновлень %d, з’єднань %d", W.resyncs, W.connects); return calm(9, 2); }},
    {"характеристики стану не знайшлося", 5, [] { W.noStatus = true; W.statusReadable = false; W.statusAt = 700; }, [] { NEED(o_whole && o_whole < 60000, "повний набір за %.1f с", S(o_whole)); return calm(9, 2); }},
    {"інша модель: повного набору не має зовсім, 3 години", 180, [] { W.deaf = 1 << 30; }, [] { NEED(W.connects <= 2, "з’єднань %d", W.connects); NEED(W.resyncs <= 48, "оновлень %d", W.resyncs); return calm(9, 2); }},
    {"інша модель: у повному наборі немає 10.1", 30, [] { W.noRec = true; }, [] { NEED(W.resyncs == 1 && W.connects == 1, "оновлень %d, з’єднань %d", W.resyncs, W.connects); return calm(9); }},
    {"міст увімкнули, коли камера вже пише", 10, [] { W.rec = true; }, [] { NEED(W.resyncs == 1 && W.connects == 1, "оновлень %d, з’єднань %d", W.resyncs, W.connects); NEED(g_cam.recording, "міст не знає, що камера пише"); return calm(9); }},
    {"набір не прийшов, а камера пише: просити лише після запису", 10, [] { W.deaf = 1; g_play = [](uint32_t t) { if (t == 9000) { W.rec = true; camSetRecording(true); } if (t == 300000) { W.rec = false; camSetRecording(false); if (W.resyncs != 1) W.woke += 100; } }; }, [] {
      NEED(W.woke == 0, "просив під час запису"); NEED(W.resyncs == 2 && o_whole > 300000 && o_whole < 304000, "оновлень %d, повний набір за %.1f с", W.resyncs, S(o_whole)); return calm(9); }},
    {"з’єднатися наново заради набору — не тоді, коли їде голова", 10, [] { W.deaf = 5; g_busy = true; g_play = [](uint32_t t) { if (t == 420000) { if (W.connects != 1) W.woke += 100; g_busy = false; } }; }, [] {
      NEED(W.woke == 0, "розірвав зв’язок, поки їхала голова"); NEED(W.connects == 2 && o_whole > 420000 && o_whole < 440000, "з’єднань %d, повний набір за %.1f с", W.connects, S(o_whole)); return calm(9, 2); }},
    {"камеру ввімкнули кнопкою: стан 2 → 3", 20, [] { W.power = false; W.statusReadable = false; W.statusAt = 700; g_play = [](uint32_t t) { if (t == 600000) W.power = true; }; }, [] {
      NEED(o_whole > 600000 && o_whole < 612000, "повний набір за %.1f с", S(o_whole)); NEED(W.resyncs == 1, "оновлень %d", W.resyncs); return calm(9); }},
    {"вимкнена, а сказала про це аж за 11 с після кожного з’єднання", 30, [] { W.power = false; W.statusReadable = false; W.statusAt = 11000; }, [] {
      NEED(g_reboot.empty() && W.connects == 1, "з’єднань %d, перезапуск: %s", W.connects, g_reboot.c_str()); NEED(W.resyncs == 0, "просив значення у вимкненої: %d", W.resyncs); return std::string(); }},
    {"увімкнули, а про це не сказала (стан можна лише прочитати)", 20, [] { W.power = false; g_play = [](uint32_t t) { if (t == 600000) { W.power = true; } }; }, [] { NEED(o_whole > 600000 && o_whole < 620000, "повний набір за %.1f с", S(o_whole)); return calm(9); }},
    {"стану не знаємо, замовкла одразу після з’єднання — до нового з’єднання", 30, [] { W.statusReadable = false; W.statusAt = 0xFFFFFFFF; g_play = [](uint32_t t) { if (t == 6000) W.mute = C_RECONNECT; }; }, [] {
      NEED(W.connects == 2 && o_badMax < 160000, "з’єднань %d, без даних %.0f с", W.connects, S(o_badMax)); return calm(9, 2); }},
    {"замовкла посеред відповіді на «оновити все»", 10, [] { g_play = [](uint32_t t) { static bool in = false; if (!in && W.resyncs == 1 && g_burst.size() == 3) { in = true; W.mute = C_RESUB; } }; }, [] { return calm(9); }},
    {"інша модель: на прохання блимає станом «вимкнена»", 30, [] { W.statusReadable = false; W.statusAt = 700; W.blink = true; }, [] { NEED(W.resyncs == 1, "оновлень %d", W.resyncs); return calm(9); }},
    {"клієнт просить усе сам", 5, [] { g_play = [](uint32_t t) { if (t == 2000 || t == 60000) cameraResync(); }; }, [] { NEED(W.resyncs == (g_real ? 3 : 2), "оновлень %d", W.resyncs); return calm(9); }},   // перше прохання справжня камера ще не чує
#ifndef OLD
    {"замовкла, а тоді її вимкнули: «з’єднуюсь знову» не висить", 3, [] { g_play = [](uint32_t t) { if (t == 60000) W.mute = C_RECONNECT; if (t == 70000) W.visible = false; }; }, [] { NEED(W.connects == 1 && !g_cam.lastError[0], "з’єднань %d, висить «%s»", W.connects, g_cam.lastError); return std::string(g_reboot); }},
    {"перевірка радіо: маячки чути, камера на місці; під час пошуку — ні", 6, [] { g_beacons = true; W.visible = false; g_play = [](uint32_t t) {
        if (t == 4000 && !g_after) { g_earOk[0] = cameraEar(900); W.visible = true; } if (t == 4000 && g_after) W.visible = true;
        if (t == 90000) g_earOk[1] = cameraEar(1200); if (t == 90600) { g_ear[0] = earNow(); g_earOk[2] = cameraEar(500); } if (t == 91600) g_ear[1] = earNow();
        if (t == 150000) { W.dropAt = t; } if (t == 230000) { g_earOk[3] = cameraEar(300); } if (t == 230200) W.dropAt = t; }; }, [] {
      NEED(g_earOk[0] != 1, "слухав маячки під час пошуку камери"); NEED(g_earOk[1] == 1 && g_earOk[2] == 0 && g_earOk[3] == 1, "почав %d, удруге %d, ще раз %d", g_earOk[1], g_earOk[2], g_earOk[3]);
      NEED(g_ear[0].find("\"on\":true") != std::string::npos && g_ear[1].find("\"on\":false") != std::string::npos, "%s | %s", g_ear[0].c_str(), g_ear[1].c_str());
      int n[6], lo[6], hi[6]; double a[6]; const char* p = g_ear[1].c_str();
      for (int i = 0; i < 6; i++) { p = strstr(p, i % 3 ? ",[" : ":["); NEED(p && sscanf(p + (i % 3 ? 2 : 3), "%d,%lf,%d,%d", &n[i], &a[i], &lo[i], &hi[i]) == 4, "не читається: %s", g_ear[1].c_str()); p += 2; const int m = -40 - 20 * (i / 3) - 3 * (i % 3); NEED(n[i] > 10 && fabs(a[i] - m) < 0.8 && lo[i] == m - 2 && hi[i] == m + 2, "%d: %d шт., %.1f дБм (%d…%d), має бути %d", i, n[i], a[i], lo[i], hi[i], m); }
      NEED(W.connects == 3, "з’єднань %d", W.connects); return calm(g_real ? 40 : 40, 3); }},
    {"міст прощається перед перезапуском", 2, [] { g_play = [](uint32_t t) { static bool in = false; if (t >= 60000 && !in) { in = true; cameraBleStop(); } }; }, [] { NEED(!W.link && W.connects == 1, "зв’язок %d, з’єднань %d", W.link, W.connects); NEED(o_badMax >= 59000, "?"); return std::string(); }},
#endif
  };
}
// Навмання: біди сиплються дві години поспіль, а через хвилину після останньої камера має бути на місці
static void chaos(int seed) {
  W.rnd.seed(seed); W.seen = .3 + .6 * W.r();
  if (W.r() < .7) { W.statusReadable = false; W.statusAt = W.r() < .1 ? 0xFFFFFFFF : W.r() * 15000; } W.readyAt = W.r() < .5 ? 0 : W.r() * 25000; W.busy = W.r() < .5;
  g_play = [](uint32_t t) {
    static uint32_t next = 20000;
    if (t < next || t > 6600000) { if (t > 6600000) { W.visible = W.power = true; g_cam.recording = false; if (W.mute == C_CLIENT) W.mute = C_RECONNECT; W.deaf = min(W.deaf, 3); } return; }
    next = t + 5000 + (int)(W.r() * 18000) * 10;
    switch ((int)(W.r() * 14)) {
      case 13: W.deaf = W.r() * 7; break;
      case 0: W.subFail = W.r() * 7; break; case 1: W.dscMissing = W.r() * 7; break; case 2: W.inMissing = W.r() * 3; break; case 3: W.svcMissing = W.r() * 4; break;
      case 4: if (W.mute == C_NONE) W.mute = (Cure)(1 + (int)(W.r() * 4)); if (W.mute == C_RESYNC && !W.statusReadable && W.statusAt == 0xFFFFFFFF) W.mute = C_RESUB; break; case 5: W.connFail = W.r() * 6; break; case 6: W.dropAt = t; break; case 7: W.lost = W.r() * 3; break;
      case 8: W.visible = !W.visible; if (!W.visible && W.link) W.dropAt = t; break; case 9: if (W.statusReadable || W.statusAt != 0xFFFFFFFF) W.power = !W.power; break; case 10: g_dropAfter = {(uint32_t)(W.r() * 2000)}; W.dropAt = t; break;
      case 11: g_cam.recording = !g_cam.recording; break; case 12: W.visible = W.power = true; g_cam.recording = false; break;
    }
  };
}

int main(int argc, char** argv) {
  setvbuf(stdout, nullptr, _IOLBF, 0);
  auto all = scenarios(); int only = -1; bool after = false; int seeds = 40, from = 0;
  for (int i = 1; i < argc; i++) { if (!strcmp(argv[i], "-v")) g_log = true; else if (!strcmp(argv[i], "--after")) after = true; else if (!strncmp(argv[i], "s=", 2)) seeds = atoi(argv[i] + 2); else if (!strncmp(argv[i], "from=", 5)) from = atoi(argv[i] + 5); else only = atoi(argv[i]); }
  int fails = 0, n = 0;
  auto run = [&](int i) {                                        // у дочірньому процесі: змінні моста — як після вмикання
    if (i >= 5000 && i < 10000) {                                            // обрив у кожну мить налаштування з’єднання: 10, 20… мс після його початку
      const bool late = i > 5300; if (late) { i -= 300; W.statusReadable = false; W.statusAt = 6000; }
      g_end = 60000; g_dropAfter = {(uint32_t)(i - 5000) * 10};
      try { cameraBleBegin(); g_task(nullptr); } catch (Done&) {} catch (Rebooted&) {}
      std::string e = calm(20, 2); if (e.empty()) e = all36(); if (!e.empty()) printf("  FAIL обрив через %d мс після з’єднання%s → %s\n", (i - 5000) * 10, late ? ", стан пізно" : "", e.c_str());
      fflush(stdout); _exit(!e.empty());
    }
    const bool wild = i >= 10000; g_after = after; if (after) s_tried = 0x424C4521;
    g_end = wild ? 7800000 : all[i].minutes * 60000; if (g_real && !wild) { W.statusReadable = false; W.statusAt = 700; W.busy = true; W.readyAt = 5600; } if (wild) chaos(i - 10000); else all[i].set();
    try { cameraBleBegin(); g_task(nullptr); } catch (Done&) {} catch (Rebooted&) {}
    std::string e;
    if (wild) { if (o_false > 3000) e = bad("«під’єднана» без зв’язку %u мс", o_false); else if (!g_reboot.empty()) { if (W.connects < 8 && s_nConnFail < 8) e = "перезапустився зарано: " + g_reboot; else { fflush(stdout); _exit(3); } } else if (o_bad) e = bad("наприкінці без даних %.0f с (%s)", S(o_bad), bleStateName(g_cam.ble)); }
    else { e = all[i].judge(); if (e.empty() && g_reboot.empty()) e = all36(!(W.silent && !W.statusReadable && W.statusAt == 0xFFFFFFFF)); }
    if (e.empty() && W.woke) e = bad("просив значення у вимкненої камери (%d) — увімкнув би її", W.woke);
    if (wild && e.empty()) e = all36();
    if (!e.empty() || !wild) printf("%s %s%s   [%.0f хв · дані за %.1f с · без даних разом %.0f с · з’єднань %d · оновлень %d%s%s]%s%s\n", e.empty() ? "  ok  " : "  FAIL", wild ? bad("навмання %d", i - 10000).c_str() : all[i].name, after && g_real ? " — після перезапуску, стан сама" : g_real && !wild ? " — стан сама" : after ? " — після перезапуску" : "",
      g_ms / 60000.0, S(o_first), S(o_badAll), W.connects, W.resyncs, g_reboot.empty() ? "" : " · перезапуск: ", g_reboot.c_str(), e.empty() ? "" : " → ", e.c_str());
    fflush(stdout); _exit(!e.empty() ? 1 : !g_reboot.empty() && !after && !wild ? 2 : 0);
  };
  auto one = [&](int i) { n++; const pid_t p = fork(); if (!p) run(i); int st = 0; waitpid(p, &st, 0); const int c = WIFEXITED(st) ? WEXITSTATUS(st) : 99; if (c == 99) printf("  FAIL %s %d: міст упав (звертання за хибною адресою)\n", i < 1000 ? all[i].name : i >= 10000 ? "навмання" : "обрив через, ×10 мс:", i >= 10000 ? i - 10000 : i % 1000); if (c == 1 || c == 99) fails++; return c; };
  if (only >= 0) return one(only);
  for (bool real : {false, true}) { g_real = real; for (int i = 0; i < (int)all.size(); i++) if (one(i) == 2 && !after) { after = true; one(i); after = false; } }
  g_real = false;
  for (int k = 1; k <= 250; k++) { one(5000 + k); one(5300 + k); }
  int rebooted = 0; for (int s = 1; s <= seeds; s++) if (one(10000 + from + s) == 3) rebooted++;
  if (rebooted * 8 > seeds) { fails++; printf("  FAIL навмання: перезапусків заради камери забагато — %d із %d\n", rebooted, seeds); }
  printf("ble: сценаріїв %d (навмання %d), помилок %d\n", n, seeds, fails); return fails ? 1 : 0;
}
