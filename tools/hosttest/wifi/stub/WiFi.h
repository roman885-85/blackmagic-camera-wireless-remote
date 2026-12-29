#pragma once
// Модель модуля Wi-Fi з тими самими звичками, що й ядро Arduino 2.0.17: begin() із тим самим записом, поки «підключені», нічого не
// робить; подія розриву приходить пізніше; автоповтор — лише після частини причин і з останнім записом (разом з адресою точки).
#include "Arduino.h"
#include <vector>
enum wl_status_t { WL_IDLE_STATUS = 0, WL_NO_SSID_AVAIL = 1, WL_CONNECTED = 3, WL_CONNECT_FAILED = 4, WL_CONNECTION_LOST = 5, WL_DISCONNECTED = 6 };
enum wifi_auth_mode_t { WIFI_AUTH_OPEN = 0, WIFI_AUTH_WPA2_PSK = 3 };
enum wifi_mode_t { WIFI_STA = 1, WIFI_AP = 2, WIFI_AP_STA = 3 };
#define WIFI_SCAN_RUNNING (-1)
#define WIFI_SCAN_FAILED (-2)
enum { WIFI_ALL_CHANNEL_SCAN = 1 };
enum arduino_event_id_t { ARDUINO_EVENT_WIFI_STA_GOT_IP, ARDUINO_EVENT_WIFI_STA_DISCONNECTED, ARDUINO_EVENT_WIFI_STA_LOST_IP };
struct arduino_event_info_t { struct { uint8_t reason; } wifi_sta_disconnected; };

enum Kind { GOOD_AP, REFUSES, NO_DHCP, NO_NET };                      // працює; не пускає; не дає адреси; пускає, а мережі за нею немає
struct Ap { uint8_t id[6]; std::string ssid; int ch; double rssi; Kind kind = GOOD_AP; bool up = true, open = false; };
struct Rec { uint8_t id[6]; std::string ssid; int ch, rssi; bool open; };
struct Cfg { std::string ssid, pass; int ch = 0; bool lock = false; uint8_t id[6] = {}; bool operator==(const Cfg& o) const { return ssid == o.ssid && pass == o.pass && ch == o.ch && lock == o.lock && !memcmp(id, o.id, 6); } };

struct WiFiT {
  // ---- світ
  std::vector<Ap> aps; std::string pass = "secret-1"; double noise = 3, hear = 0.95, hearBle = 0.55; bool ble = false; int apClients = 0;
  // ---- стан модуля
  Cfg cfg; bool autoRe = true, apOn = false; wl_status_t st = WL_IDLE_STATUS; int on = -1;                 // on — номер точки, з якою зв’язок
  enum { OFF, LOOK, ASSOC, UP } ph = OFF; uint32_t at = 0; int want = -1; uint32_t lostAt = 0; int disc = -1; uint32_t discAt = 0; bool first = true;
  enum { S_NONE, S_RUN, S_DONE } sc = S_NONE; uint32_t scAt = 0, scStart = 0, scTmo = 0; std::string scName; bool scDrv = false; std::vector<Rec> rec;
  void (*ev)(arduino_event_id_t, arduino_event_info_t) = nullptr;
  int nScan = 0, nScanOwn = 0, nJoin = 0, nStop = 0; uint32_t joinAt = 0, downMs = 0;
  double lvl(int i) { return aps[i].rssi + noise * (rand() / (double)RAND_MAX * 2 - 1); }
  bool heard() { return rand() / (double)RAND_MAX < (ble ? hearBle : hear); }
  void event(arduino_event_id_t e, int reason = 0) { arduino_event_info_t i; i.wifi_sta_disconnected.reason = (uint8_t)reason; if (ev) ev(e, i); }
  void lose(int reason) { disc = reason; discAt = g_ms + 20; ph = OFF; on = -1; }                      // подія — не одразу
  void connect() { if (ph == UP) return; if (scDrv) { return; } ph = LOOK; at = g_ms + (cfg.lock ? 250 : 1900); joinAt = g_ms; nJoin++; }
  void world() {                                                       // раз на 10 мс
    if (disc >= 0 && (int32_t)(g_ms - discAt) >= 0) {
      const int r = disc; disc = -1; st = r == 201 ? WL_NO_SSID_AVAIL : r == 200 ? WL_CONNECTION_LOST : WL_DISCONNECTED; event(ARDUINO_EVENT_WIFI_STA_DISCONNECTED, r);
      if (r != 8 && ((first && !(first = false)) || (autoRe && r >= 200)) && ph == OFF) connect();
    }
    if (ph == LOOK && (int32_t)(g_ms - at) >= 0) {
      want = -1; double b = -1e9;
      for (int i = 0; i < (int)aps.size(); i++) if (aps[i].up && aps[i].ssid == cfg.ssid && !aps[i].open && (!cfg.lock || !memcmp(aps[i].id, cfg.id, 6)) && heard()) { const double l = lvl(i); if (l > -92 && l > b) { b = l; want = i; } }
      if (want < 0) lose(201); else { ph = ASSOC; at = g_ms + (aps[want].kind == REFUSES || cfg.pass != pass ? 1200 : 700); }
    }
    if (ph == ASSOC && (int32_t)(g_ms - at) >= 0) {
      if (!aps[want].up || aps[want].kind == REFUSES || cfg.pass != pass) lose(202);
      else if (aps[want].kind != NO_DHCP) { ph = UP; on = want; st = WL_CONNECTED; lostAt = 0; first = false; event(ARDUINO_EVENT_WIFI_STA_GOT_IP); }
    }
    if (ph == UP && (!aps[on].up || aps[on].rssi < -93)) { if (!lostAt) lostAt = g_ms; else if (g_ms - lostAt > 6000) { lostAt = 0; lose(200); } } else lostAt = 0;
    if (scDrv && (int32_t)(g_ms - scAt) >= 0) { scDrv = false; done(false); }
    if (st != WL_CONNECTED) downMs += 10;
  }
  void done(bool part) {
    for (int i = 0; i < (int)aps.size(); i++) if (aps[i].up && (scName.empty() || aps[i].ssid == scName) && (!part || rand() % 2) && heard()) { const double l = lvl(i); if (l > -92) { Rec r; memcpy(r.id, aps[i].id, 6); r.ssid = aps[i].ssid; r.ch = aps[i].ch; r.rssi = (int)lround(l); r.open = aps[i].open; rec.push_back(r); } }
    std::sort(rec.begin(), rec.end(), [](const Rec& a, const Rec& b) { return a.rssi > b.rssi; }); sc = S_DONE;
  }
  // ---- те, що кличе міст
  wl_status_t status() { return st; }
  wl_status_t begin(const char* n, const char* p, int ch = 0, const uint8_t* id = nullptr) {
    Cfg c; c.ssid = n; c.pass = p; c.ch = ch; if (id) { c.lock = true; memcpy(c.id, id, 6); }
    if (!(c == cfg)) { if (ph == UP || ph == ASSOC || ph == LOOK) lose(8); cfg = c; } else if (st == WL_CONNECTED) return st;
    connect(); return st;
  }
  bool reconnect() { if (ph != OFF) lose(8); connect(); return true; }
  bool disconnect(bool = false, bool = false) { if (ph != OFF) lose(8); return true; }
  void setAutoReconnect(bool v) { autoRe = v; }
  void persistent(bool) {} void setHostname(const char*) {} void setScanMethod(int) {} void mode(int m) { if (m == WIFI_STA) apOn = false; }
  void onEvent(void (*f)(arduino_event_id_t, arduino_event_info_t)) { ev = f; }
  void softAP(const char*, const char*) { apOn = true; } void softAPdisconnect(bool) { apOn = false; } IPAddress softAPIP() { return IPAddress(1); } int softAPgetStationNum() { return apOn ? apClients : 0; }
  IPAddress localIP() { return IPAddress(st == WL_CONNECTED ? 23 : 0); } IPAddress gatewayIP() { return IPAddress(st == WL_CONNECTED ? 10 : 0); }
  int RSSI() { return on >= 0 ? (int)lround(lvl(on)) : 0; } int channel() { return on >= 0 ? aps[on].ch : 0; } uint8_t* BSSID() { return on >= 0 ? aps[on].id : nullptr; }
  int scanNetworks(bool, bool = false, bool = false, uint32_t per = 300, uint8_t = 0, const char* name = nullptr) {
    if (sc == S_RUN) return WIFI_SCAN_RUNNING; scanDelete(); if (scDrv || ph == LOOK || ph == ASSOC) return WIFI_SCAN_FAILED;
    scDrv = true; sc = S_RUN; scStart = g_ms; scTmo = per * 20; scAt = g_ms + 1500 + rand() % 1200; scName = name ? name : ""; nScan++; if (name) nScanOwn++; return WIFI_SCAN_RUNNING;
  }
  int scanComplete() { if (sc == S_RUN && g_ms - scStart > scTmo) sc = S_NONE; return sc == S_DONE ? (int)rec.size() : sc == S_RUN ? WIFI_SCAN_RUNNING : WIFI_SCAN_FAILED; }
  void scanDelete() { rec.clear(); if (sc == S_DONE) sc = S_NONE; }
  void stop() { nStop++; if (scDrv) { scDrv = false; done(true); } }
  String SSID(int i) { return String(rec.at(i).ssid); } int RSSI(int i) { return rec.at(i).rssi; } uint8_t* BSSID(int i) { return rec.at(i).id; } int channel(int i) { return rec.at(i).ch; } wifi_auth_mode_t encryptionType(int i) { return rec.at(i).open ? WIFI_AUTH_OPEN : WIFI_AUTH_WPA2_PSK; }
};
extern WiFiT WiFi;
