// Интерфейс платы на движке ui_engine (полосы 16 строк, плитки 32×16, DMA, отдельная задача) — как в панели Home Assistant.
// Сцена рисуется «в немедленном режиме»: render() рисует весь экран на каждой полосе, а анимации и переходы — просто
// функции времени. Касания и логика — в tick(), его вызывает та же задача.
#include "net_watch.h"
#include "display_ui.h"

#include <Preferences.h>
#include <SPI.h>
#include <WiFi.h>
#include <XPT2046_Touchscreen.h>
#include <esp_system.h>
#include <math.h>

#include "camera_ble.h"
#include "camera_control.h"
#include "camera_extras.h"
#include "camera_store.h"
#include "fz.h"
#include "version.h"
#include "ptz.h"
#include "camera_state.h"
#include "config.h"
#include "ui_engine.h"
#include "ui_help.h"
#include "mem.h"
#include "wifi_manager.h"
#include <vector>

using ui::Canvas;
using ui::W;
using ui::H;

static SPIClass touchSPI(VSPI);
static XPT2046_Touchscreen ts(PIN_TOUCH_CS, PIN_TOUCH_IRQ);

// ============================================================ палитра и мелочи
static const uint16_t C_BLACK = 0x0000, C_WHITE = 0xFFFF, C_KEY = 0x3186, C_CTL = 0x5AEB, C_ON = 0x041F, C_GRAY = 0x8410,
                      C_DIM = 0x18C3, C_RED = 0xF800, C_GREEN = 0x07E0, C_DGREEN = 0x03E0, C_ORANGE = 0xFD20, C_YELLOW = 0xFFE0,
                      C_NAVY = 0x000F, C_MAROON = 0x7800, C_TEAL = 0x03EF;

static uint16_t mix(uint16_t a, uint16_t b, float t) {
  t = t < 0 ? 0 : t > 1 ? 1 : t;
  const int ar = a >> 11, ag = (a >> 5) & 63, ab = a & 31, br = b >> 11, bg = (b >> 5) & 63, bb = b & 31;
  return (uint16_t)(((int)(ar + (br - ar) * t) << 11) | ((int)(ag + (bg - ag) * t) << 5) | (int)(ab + (bb - ab) * t));
}
static float clamp01(float t) { return t < 0 ? 0 : t > 1 ? 1 : t; }
static float easeOut(float t) { t = 1 - clamp01(t); return 1 - t * t * t; }
static float easeBack(float t) { t = clamp01(t); const float c = 1.70158f; const float u = t - 1; return 1 + (c + 1) * u * u * u + c * u * u; }
static float smooth(float t) { t = clamp01(t); return t * t * (3 - 2 * t); }

// ============================================================ настройки (память платы)
static Preferences s_prefs;
struct Settings { uint8_t bright = 255; uint8_t dimIdx = 0; bool flip = false; bool invert = TFT_INVERT_COLORS; bool splash = true; uint8_t lang = 0; } S;
#define TX(uk, en) (S.lang ? (en) : (uk))   // мова інтерфейсу: 0 — українська, 1 — English
static const uint16_t DIM_SECS[4] = {0, 30, 60, 300};
static const char* DIM_UK[4] = {"Вимк.", "30 с", "1 хв", "5 хв"};
static const char* DIM_EN[4] = {"Off", "30 s", "1 min", "5 min"};

static void loadSettings() {
  s_prefs.begin("ui", false);
  S.bright = s_prefs.getUChar("bright", 255);
  S.dimIdx = s_prefs.getUChar("dim", 0) % 4;
  S.flip = s_prefs.getBool("flip", false);
  S.invert = s_prefs.getBool("inv", TFT_INVERT_COLORS);
  S.splash = s_prefs.getBool("splash", true);
  S.lang = s_prefs.getUChar("lang", 0) % 2;
}
static void saveSettings() {
  s_prefs.putUChar("bright", S.bright);
  s_prefs.putUChar("dim", S.dimIdx);
  s_prefs.putBool("flip", S.flip);
  s_prefs.putBool("inv", S.invert);
  s_prefs.putBool("splash", S.splash);
  s_prefs.putUChar("lang", S.lang);
}

// ============================================================ снимок данных для рисования (обновляется раз в 0,4 с)
struct Snap {
  String name, ip, mac, ssid, sta, ap, model, proto;
  int rssi = 0; uint8_t cs = 0xFF; uint32_t heap = 0; WifiLink link = WifiLink::ApOnly; String reason;
};
static Snap N;
static uint32_t s_snapT = 0;
// Копія без «переміщення»: String::move у ядрі Arduino падає (memmove з nullptr), якщо тимчасовий рядок лишився
// порожнім через нестачу пам’яті (01.12.2026: LoadProhibited тут, у N.mac = WiFi.macAddress(), під потоком запитів).
// Блок FZ-1 очима екрана: 0 — немає, 1 — фокус і зум, 2 — лише фокус, 3 — лише зум, 4 — у завантажувачі
static uint8_t s_fzNow = 0, s_fzTold = 0; static bool s_fzUpd = false; static uint32_t s_fzSince = 0;
static uint8_t fzSeen() {
  const fz::State& f = fz::state();
  if (!f.present) return 0;
  if (f.boot.on) return 4;
  return f.info.got ? 1 + (f.info.mode > 2 ? 0 : f.info.mode) : f.st.at && f.st.b[8] < 3 ? 1 : s_fzNow == 4 ? 0 : s_fzNow;   // прошивка 1–2 режиму не має
}
static const char* fzMode(uint8_t m) {
  return m == 2 ? TX("лише фокус", "focus only") : m == 3 ? TX("лише зум", "zoom only") : m == 4 ? TX("чекає на прошивку", "waiting for firmware") : TX("фокус і зум", "focus and zoom");
}
static void put(String& dst, const String& src) { if (src.c_str() && dst != src) dst = src; }
static void put(String& dst, const char* src) { if (src && strcmp(dst.c_str() ? dst.c_str() : "", src) != 0) dst = src; }
static void updateSnap() {
  // Пам’яті обмаль — снимок не оновлюємо (старі значення ще годяться), щоб не відбирати останнє в мережі й Bluetooth
  if (dramBig() < 4096) return;                     // звичайна пам’ять (mem.h), не getMaxAllocHeap() з IRAM
  char b[48];
  snprintf(b, sizeof b, "%s.local", wifiName().c_str() ? wifiName().c_str() : "bmpcc");
  put(N.name, b);
  put(N.ip, bridgeIp());
  uint8_t m[6]; WiFi.macAddress(m);
  snprintf(b, sizeof b, "%02X:%02X:%02X:%02X:%02X:%02X", m[0], m[1], m[2], m[3], m[4], m[5]);
  put(N.mac, b);
  put(N.ssid, wifiSavedSsid());
  put(N.sta, wifiStaIp());
  put(N.ap, wifiApIp());
  put(N.model, cameraModel()[0] ? cameraModel() : (const char*)g_cam.cameraName);
  put(N.proto, cameraProtocol());
  N.rssi = wifiRssi();
  N.cs = cameraStatusFlags();
  N.heap = dramFree();
  N.link = wifiLinkState();
  put(N.reason, wifiReasonText());
}

// ============================================================ страницы, кнопки, состояние
enum class Page { Splash, Main, Menu, Lens, Settings, Info, WifiStatus, WifiList, Entry, Pin, Calib, Help };
static Page s_page = Page::Splash;
static uint32_t s_pageT0 = 0, s_splashT0 = 0;              // коли відкрито сторінку (бігучі рядки спершу стоять)

enum : uint16_t {
  B_NONE = 0, B_REC, B_AF, B_AIRIS, B_MENU, B_ISO_M, B_ISO_P, B_SH_M, B_SH_P, B_WB_M, B_WB_P, B_IR_M, B_IR_P, B_BACK,
  B_M_LENS = 30, B_M_WIFI, B_M_SET, B_M_INFO, B_M_HELP, SL_HELP,
  B_L_FM2 = 40, B_L_FM1, B_L_AF, B_L_FP1, B_L_FP2, B_L_W, B_L_T, B_L_TM, B_L_TP, B_L_ZEBRA, B_L_FA, B_L_FC, SL_FOCUS,
  B_S_DIM = 60, B_S_FLIP, B_S_INV, B_S_SPL, B_S_CAL, SL_BRIGHT, B_S_LANG,
  B_I_NAME = 70, B_I_FORGET, B_I_REBOOT,
  B_W_NETS = 80, B_W_FORGET,
  B_N_UP = 90, B_N_DOWN, B_N_SCAN, B_N_OTHER, B_N_ROW0 = 100,
  B_K0 = 110, B_KCLR = 120, B_KOK,
  B_T_SHIFT = 130, B_T_BKSP, B_T_SYM, B_T_SPACE, B_T_SHOW, B_T_OK, B_T_CANCEL,
  B_C_YES = 140, B_C_NO,
  B_T_CHAR = 0x200,
  B_NET0 = 0x300,                                  // строка списка сетей: B_NET0 + номер сети
};

struct Btn { int16_t x, y, w, h; uint16_t id; };
static const int ROW_Y[4] = {30, 82, 134, 186}, ROW_H = 48;

static const Btn MAIN_BTNS[] = {
  {4, 30, 88, 84, B_REC}, {4, 118, 88, 36, B_AF}, {4, 158, 88, 36, B_AIRIS}, {4, 198, 88, 36, B_MENU},
  {98, 30, 52, 48, B_ISO_M}, {264, 30, 52, 48, B_ISO_P}, {98, 82, 52, 48, B_SH_M}, {264, 82, 52, 48, B_SH_P},
  {98, 134, 52, 48, B_WB_M}, {264, 134, 52, 48, B_WB_P}, {98, 186, 52, 48, B_IR_M}, {264, 186, 52, 48, B_IR_P},
};
static const Btn BACK_BTN = {0, 0, 96, 26, B_BACK};
static const Btn MENU_BTNS[] = {
  {6, 30, 150, 76, B_M_LENS}, {164, 30, 150, 76, B_M_WIFI}, {6, 110, 150, 76, B_M_SET}, {164, 110, 150, 76, B_M_INFO},
  {6, 190, 308, 44, B_M_HELP},
};
static const Btn LENS_BTNS[] = {
  {6, 78, 58, 40, B_L_FM2}, {68, 78, 58, 40, B_L_FM1}, {130, 78, 60, 40, B_L_AF}, {194, 78, 58, 40, B_L_FP1}, {256, 78, 58, 40, B_L_FP2},
  {6, 128, 82, 40, B_L_W}, {92, 128, 82, 40, B_L_T}, {218, 128, 44, 40, B_L_TM}, {268, 128, 44, 40, B_L_TP},
  {6, 182, 100, 46, B_L_ZEBRA}, {112, 182, 100, 46, B_L_FA}, {218, 182, 96, 46, B_L_FC},
};
static const Btn FOCUS_SLIDER = {16, 40, 288, 30, SL_FOCUS};
static const int SET_Y0 = 28, SET_H = 30;
static const Btn SET_ROWS[] = {
  {4, SET_Y0 + 0 * SET_H, 312, SET_H - 2, SL_BRIGHT}, {4, SET_Y0 + 1 * SET_H, 312, SET_H - 2, B_S_DIM},
  {4, SET_Y0 + 2 * SET_H, 312, SET_H - 2, B_S_FLIP}, {4, SET_Y0 + 3 * SET_H, 312, SET_H - 2, B_S_INV},
  {4, SET_Y0 + 4 * SET_H, 312, SET_H - 2, B_S_SPL}, {4, SET_Y0 + 5 * SET_H, 312, SET_H - 2, B_S_CAL},
  {4, SET_Y0 + 6 * SET_H, 312, SET_H - 2, B_S_LANG},
};
static const Btn INFO_BTNS[] = {{4, 190, 154, 44, B_I_FORGET}, {162, 190, 154, 44, B_I_REBOOT}, {4, 25, 312, 20, B_I_NAME}};
static const Btn WSTAT_BTNS[] = {{4, 188, 154, 48, B_W_NETS}, {162, 188, 154, 48, B_W_FORGET}};
static const Btn NET_BTNS[] = {{2, 200, 60, 36, B_N_UP}, {66, 200, 60, 36, B_N_DOWN}, {130, 200, 60, 36, B_N_SCAN}, {194, 200, 124, 36, B_N_OTHER}};
static const int NL_ROWS = 5, NL_Y = 28, NL_H = 32, NL_P = 34;
static Btn s_listRows[NL_ROWS];
static const Btn ENTRY_CANCEL = {236, 28, 80, 28, B_T_CANCEL};
static Btn s_keypad[12];
static Btn s_keys[48];
static int s_nKeys = 0;
static const Btn CONF_YES = {52, 150, 100, 40, B_C_YES}, CONF_NO = {168, 150, 100, 40, B_C_NO};

static char s_pin[7] = "";
static char s_msg[96] = "";                        // українською літера — 2 байти: у 56 не влазило «Не влучили — торкніться хрестиків ще раз» (76)
static uint32_t s_msgT0 = 0, s_msgUntil = 0;
static uint16_t s_toolsMask = 0;       // включённые Zebra / Focus Assist / False Color — по последним нашим командам

// ---- анимационное состояние
static uint16_t pressId[16];
static float pressV[16];
static float pressOf(uint16_t id) { for (int i = 0; i < 16; i++) if (pressId[i] == id) return pressV[i]; return 0; }
static void pressSet(uint16_t id, float v) {
  int free = -1;
  for (int i = 0; i < 16; i++) { if (pressId[i] == id) { pressV[i] = v; return; } if (!pressId[i] && free < 0) free = i; }
  if (free >= 0) { pressId[free] = id; pressV[free] = v; }
}
static float s_tgl[3];
static uint32_t s_flashT0[4];
static String s_lastVal[4];
static uint32_t s_tickerT0 = 0;
static uint16_t s_barFrom = 0x4208, s_barTo = 0x4208; static uint32_t s_barT0 = 0;
static uint8_t s_curBright = 0;
static uint32_t s_lastTouch = 0;

static volatile int g_otaPct = -1;     // ход обновления по Wi-Fi (−1 — не идёт)
static bool s_confirm = false; static String s_confirmText; static void (*s_confirmAct)() = nullptr; static uint32_t s_confirmT0 = 0;

static bool readRaw(int32_t& rx, int32_t& ry);
static void helpReady();
static bool touchDown() { int32_t x, y; return readRaw(x, y); }
// Перейти на сторінку: dir > 0 — вперед (заходить справа), < 0 — назад (зліва). Рух виконує сама панель (ui::slide).
static void go(Page p, int dir) {
  const uint32_t now = millis();
  s_page = p; s_pageT0 = now; s_snapT = 0;
  if (p == Page::Help) helpReady();                                   // розбити текст на рядки до руху, а не посеред нього
  if (s_msgUntil && now < s_msgUntil) {                               // підказка дочекається кінця переходу й виїде знову
    const uint32_t left = s_msgUntil - now;
    s_msgT0 = now + 360; s_msgUntil = s_msgT0 + (left < 1500 ? 1500 : left);
  }
  ui::slide(dir, touchDown);
  ui::requestFrame();
}

void uiShowMessage(const char* msg) {
  strlcpy(s_msg, msg, sizeof(s_msg));
  s_msgT0 = millis();
  s_msgUntil = s_msgT0 + 2200;
  ui::requestFrame();
}

// ============================================================ тач и калибровка (аффинное преобразование по 4 крестам)
static float s_cal[6]; static bool s_calValid = false;
static const int16_t CAL_X[4] = {24, 295, 295, 24}, CAL_Y[4] = {24, 24, 215, 215};
static int s_calStep = 0, s_calN = 0, s_calCnt = 0; static double s_calSx = 0, s_calSy = 0, s_calRaw[4][2]; static uint32_t s_calLast = 0;

static void calLoad() {
  Preferences p; p.begin("touch", false);
  if (p.getBytesLength("cal") == sizeof(s_cal)) { p.getBytes("cal", s_cal, sizeof(s_cal)); s_calValid = true; }
}
static bool readRaw(int32_t& rx, int32_t& ry) {
  if (!ts.touched()) return false;
  TS_Point p = ts.getPoint();
  if (p.z < 300) return false;
  rx = p.x; ry = p.y;
  return true;
}
static bool readTouch(int16_t& x, int16_t& y) {
  int32_t rx, ry;
  if (!readRaw(rx, ry)) return false;
  if (s_calValid) {
    x = constrain((int)lroundf(s_cal[0] * rx + s_cal[1] * ry + s_cal[2]), 0, 319);
    y = constrain((int)lroundf(s_cal[3] * rx + s_cal[4] * ry + s_cal[5]), 0, 239);
  } else {
    x = constrain(map(rx, TOUCH_X_MIN, TOUCH_X_MAX, 0, 319), 0, 319);
    y = constrain(map(ry, TOUCH_Y_MIN, TOUCH_Y_MAX, 0, 239), 0, 239);
  }
  if (S.flip) { x = 319 - x; y = 239 - y; }               // экран повёрнут на 180° — сенсор остался на месте
  return true;
}
static double det3(const double m[3][3]) {
  return m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
}
static bool solve3(const double A[3][3], const double b[3], double o[3]) {
  const double d = det3(A);
  if (fabs(d) < 1e6) return false;
  for (int k = 0; k < 3; k++) { double M[3][3]; memcpy(M, A, sizeof(M)); for (int i = 0; i < 3; i++) M[i][k] = b[i]; o[k] = det3(M) / d; }
  return true;
}
static bool calCompute() {
  double Sxx = 0, Sxy = 0, Syy = 0, Sx = 0, Sy = 0, bx[3] = {0, 0, 0}, by[3] = {0, 0, 0};
  for (int i = 0; i < 4; i++) {
    const double rx = s_calRaw[i][0], ry = s_calRaw[i][1], tx = CAL_X[i], ty = CAL_Y[i];
    Sxx += rx * rx; Sxy += rx * ry; Syy += ry * ry; Sx += rx; Sy += ry;
    bx[0] += rx * tx; bx[1] += ry * tx; bx[2] += tx; by[0] += rx * ty; by[1] += ry * ty; by[2] += ty;
  }
  const double A[3][3] = {{Sxx, Sxy, Sx}, {Sxy, Syy, Sy}, {Sx, Sy, 4}};
  double ox[3], oy[3];
  if (!solve3(A, bx, ox) || !solve3(A, by, oy)) return false;
  for (int i = 0; i < 4; i++) {
    const double px = ox[0] * s_calRaw[i][0] + ox[1] * s_calRaw[i][1] + ox[2], py = oy[0] * s_calRaw[i][0] + oy[1] * s_calRaw[i][1] + oy[2];
    if (fabs(px - CAL_X[i]) > 30 || fabs(py - CAL_Y[i]) > 30) return false;
  }
  for (int k = 0; k < 3; k++) { s_cal[k] = (float)ox[k]; s_cal[3 + k] = (float)oy[k]; }
  return true;
}
static void calStart() { s_calStep = s_calN = s_calCnt = 0; s_calSx = s_calSy = 0; go(Page::Calib, 1); }
static void calFinish() {
  if (calCompute()) {
    s_calValid = true;
    Preferences p; p.begin("touch", false); p.putBytes("cal", s_cal, sizeof(s_cal));
    uiShowMessage(TX("Сенсор відкалібровано", "Touch calibrated"));
    go(Page::Main, -1);
  } else {
    uiShowMessage(TX("Не влучили — торкніться хрестиків ще раз", "Missed — touch the crosses again"));
    s_calStep = 0;
  }
}
static void calibTouch(uint32_t now) {
  int32_t rx, ry;
  if (readRaw(rx, ry)) {
    s_calLast = now;
    if (++s_calN > 3) { s_calSx += rx; s_calSy += ry; s_calCnt++; }
  } else if (s_calN && now - s_calLast > 120) {
    if (s_calCnt >= 4) {
      s_calRaw[s_calStep][0] = s_calSx / s_calCnt; s_calRaw[s_calStep][1] = s_calSy / s_calCnt;
      if (++s_calStep >= 4) calFinish();
    }
    s_calN = s_calCnt = 0; s_calSx = s_calSy = 0;
  }
}

// ============================================================ Wi-Fi: список сетей и ввод текста
static const int MAX_NETS = 24;
static WifiNet s_nets[MAX_NETS];
static int s_netCount = 0; static bool s_scanning = false;
static float s_listScroll = 0, s_listTarget = -1;      // прокрутка списка сетей в пикселях; target ≥ 0 — плавно доехать
static void startScan() { s_scanning = true; s_netCount = 0; s_listScroll = 0; s_listTarget = -1; }
static float listMax() { const int h = s_netCount * NL_P - (196 - NL_Y); return h > 0 ? (float)h : 0.0f; }

enum class Entry { Ssid, Pass, Name };
static Entry s_entry = Entry::Pass; static Page s_entryBack = Page::WifiList;
static char s_text[64] = "", s_entrySsid[33] = ""; static bool s_show = true;
static uint8_t s_shift = 0, s_sym = 0; static uint32_t s_lastCharAt = 0;
static uint16_t s_cand = B_NONE, s_stable = B_NONE, s_hi = B_NONE; static uint32_t s_candSince = 0, s_stableSince = 0;

static void buildKeypad() {
  const char* order = "123456789C0K";
  for (int i = 0; i < 12; i++) {
    const int col = i % 3, row = i / 3;
    const char c = order[i];
    const uint16_t id = c == 'C' ? B_KCLR : c == 'K' ? B_KOK : (uint16_t)(B_K0 + (c - '0'));
    s_keypad[i] = {(int16_t)(10 + col * 102), (int16_t)(78 + row * 40), 96, 36, id};
  }
  for (int i = 0; i < NL_ROWS; i++) s_listRows[i] = {4, (int16_t)(NL_Y + i * NL_P), 312, NL_H, (uint16_t)(B_N_ROW0 + i)};
}
static const char* K_DIGITS = "1234567890";
static void buildKeys() {
  const char *r2, *r3, *r4;
  if (s_sym == 0) {
    if (s_shift) { r2 = "QWERTYUIOP"; r3 = "ASDFGHJKL"; r4 = "ZXCVBNM"; } else { r2 = "qwertyuiop"; r3 = "asdfghjkl"; r4 = "zxcvbnm"; }
  } else if (s_sym == 1) { r2 = "!@#$%^&*()"; r3 = "-_=+.,?:;"; r4 = "'\"/\\|~`"; } else { r2 = "[]{}<>"; r3 = ""; r4 = ""; }
  const int KY[5] = {60, 96, 132, 168, 204}, KH = 34;
  int n = 0;
  for (int i = 0; i < 10; i++) s_keys[n++] = {(int16_t)(i * 32), (int16_t)KY[0], 32, (int16_t)KH, (uint16_t)(B_T_CHAR + K_DIGITS[i])};
  for (int i = 0; r2[i]; i++) s_keys[n++] = {(int16_t)(i * 32), (int16_t)KY[1], 32, (int16_t)KH, (uint16_t)(B_T_CHAR + r2[i])};
  const int x3 = (320 - (int)strlen(r3) * 32) / 2;
  for (int i = 0; r3[i]; i++) s_keys[n++] = {(int16_t)(x3 + i * 32), (int16_t)KY[2], 32, (int16_t)KH, (uint16_t)(B_T_CHAR + r3[i])};
  s_keys[n++] = {0, (int16_t)KY[3], 44, (int16_t)KH, B_T_SHIFT};
  for (int i = 0; r4[i]; i++) s_keys[n++] = {(int16_t)(44 + i * 32), (int16_t)KY[3], 32, (int16_t)KH, (uint16_t)(B_T_CHAR + r4[i])};
  s_keys[n++] = {268, (int16_t)KY[3], 52, (int16_t)KH, B_T_BKSP};
  s_keys[n++] = {0, (int16_t)KY[4], 48, (int16_t)KH, B_T_SYM};
  s_keys[n++] = {48, (int16_t)KY[4], 128, (int16_t)KH, B_T_SPACE};
  s_keys[n++] = {176, (int16_t)KY[4], 48, (int16_t)KH, B_T_SHOW};
  s_keys[n++] = {224, (int16_t)KY[4], 96, (int16_t)KH, B_T_OK};
  s_nKeys = n;
}
static void entryStart(Entry e, Page back) {
  s_entry = e; s_entryBack = back; s_text[0] = 0; s_show = true; s_shift = 0; s_sym = 0; s_cand = s_stable = s_hi = B_NONE;
  buildKeys();
  go(Page::Entry, 1);
}
static void connectTo(const char* ssid, const char* pass) { wifiSave(String(ssid), String(pass)); go(Page::WifiStatus, 1); }

// ============================================================ значения главного экрана
struct Vals { String status, iso, sh, wb, ir; };
static Vals V;
static const char* bleLabel(BleState s) {
  switch (s) {
    case BleState::Scanning: return TX("Пошук камери…", "Searching camera...");
    case BleState::Connecting: return TX("Підключення…", "Connecting...");
    case BleState::WaitingPin: return TX("Введіть PIN", "Enter PIN");
    case BleState::Pairing: return TX("Сполучення…", "Pairing...");
    case BleState::Connected: return TX("Підключено", "Connected");
    default: return TX("Очікування", "Idle");
  }
}
// Помилка зв'язку з камерою словами: у g_cam.lastError вона англійською (так її читають і програми)
static const char* bleErrorText() {
  if (S.lang) return g_cam.lastError;
  static const char* const T[][2] = {
    {"Connect failed", "не з’єдналася"}, {"Pairing failed (wrong PIN?)", "код не підійшов"},
    {"Camera refused the saved key", "камера не приймає ключ"}, {"Link lost, retrying", "зв’язок обірвався"},
    {"Camera service not found", "камера не відповідає"}, {"Control characteristic not found", "камера не відповідає"},
    {"Pairing cleared", "сполучення скинуто"}, {"Camera sends no data, reconnecting", "дані не йдуть, з’єднуюсь знову"}};
  for (auto& t : T) if (!strcmp(g_cam.lastError, t[0])) return t[1];
  return g_cam.lastError;
}
static String reasonText(const String& r) {
  if (!S.lang) {
    if (r == "network not found") return "мережу не знайдено";
    if (r == "wrong password") return "невірний пароль";
    if (r == "connection failed") return "не вдалося";
    if (r == "disconnected") return "розірвано";
  }
  return r;
}
static uint16_t stateColor(BleState s) {
  switch (s) { case BleState::Connected: return C_DGREEN; case BleState::WaitingPin: return C_ORANGE; case BleState::Pairing: case BleState::Connecting: return C_NAVY; default: return 0x4208; }
}
static void formatValues() {
  const BleState st = g_cam.ble;
  if (s_msgUntil && millis() < s_msgUntil) V.status = s_msg;
  else if (st == BleState::Connected && g_cam.cameraName[0]) V.status = g_cam.cameraName;
  else if (st == BleState::Scanning && g_cam.lastError[0]) V.status = String(bleLabel(st)) + " " + bleErrorText();
  else V.status = bleLabel(st);
  V.iso = g_cam.iso > 0 ? String(g_cam.iso) : String("--");
  if (g_cam.shutterAngleX100 > 0) V.sh = String(g_cam.shutterAngleX100 / 100.0f, 1);
  else if (g_cam.shutterSpeed > 0) V.sh = "1/" + String(g_cam.shutterSpeed);
  else V.sh = "--";
  if (g_cam.wbKelvin > 0) { V.wb = String(g_cam.wbKelvin) + "K"; if (g_cam.wbTint) V.wb += (g_cam.wbTint > 0 ? " +" : " ") + String(g_cam.wbTint); } else V.wb = "--";
  const float f = apertureFNumber();
  if (!isnan(f)) V.ir = "f/" + String(f, f < 10 ? 1 : 0); else if (!isnan(g_cam.apertureNorm)) V.ir = String((int)lroundf(g_cam.apertureNorm * 100)) + "%"; else V.ir = "--";
}

// ============================================================ рисование: примитивы
// Обрезать до n символов (UTF-8: кириллица — 2 байта на символ, резать посреди символа нельзя)
static String clip(const String& s, size_t n) {
  size_t chars = 0, i = 0;
  for (; i < s.length(); i++) {
    if (((uint8_t)s[i] & 0xC0) != 0x80) { if (chars == n - 1 && i + 1 < s.length()) { size_t rest = 0; for (size_t j = i; j < s.length(); j++) if (((uint8_t)s[j] & 0xC0) != 0x80) rest++; if (rest > 1) return s.substring(0, i) + "…"; } chars++; }
  }
  return s;
}

// Текст в поле шириной w: помещается — как обычно (datum задаёт выравнивание внутри поля), не помещается — плавная
// бегущая строка: пауза 1,5 с, медленно до конца (~30 px/с), пауза 1,2 с и обратно. Окно обрезает текст по краям поля.
// Позиция дробная (textSub, 1/16 px) и кадры ~35/с — иначе текст ехал рывками по 1–2 px и рвался.
static bool g_marquee = false;                     // в кадре есть бегущая строка — кадры чаще
static void textFit(Canvas& cv, const String& s, int x, int y, int w, uint8_t font, uint16_t fg, uint8_t datum) {
  const int tw = cv.textW(s.c_str(), font);
  const int hc = datum % 3;
  if (tw <= w) { cv.text(s, hc == 0 ? x : hc == 1 ? x + w / 2 : x + w, y, font, fg, datum); return; }
  g_marquee = true;
  const int over = tw - w + 6;
  const uint32_t move = (uint32_t)over * 1000 / 30, cycle = 1500 + move + 1200 + move;
  const uint32_t p = (ui::frameMs() - s_pageT0) % cycle;
  float k = 0;
  if (p < 1500) k = 0;
  else if (p < 1500 + move) k = smooth((p - 1500) / (float)move);
  else if (p < 2700 + move) k = 1;
  else k = 1 - smooth((p - 2700 - move) / (float)move);
  const float xf = x - over * k;                    // дробова позиція: рух по 1/16 пікселя, без ривків
  int ix = (int)floorf(xf), sub = (int)lroundf((xf - ix) * 16);
  if (sub >= 16) { ix++; sub = 0; }
  cv.clipX(x, x + w);
  cv.textSub(s.c_str(), ix, sub, y, font, fg, datum - hc);
  cv.noClip();
}

static void drawBtn(Canvas& cv, const Btn& b, uint16_t bg, const char* label, uint8_t font = 4, uint16_t fg = C_WHITE, int r = 6) {
  const float p = pressOf(b.id);
  const int in = (int)(p * 3);
  cv.round(b.x + in, b.y + in, b.w - 2 * in, b.h - 2 * in, r, mix(bg, C_WHITE, 0.28f * p));
  if (label[0]) cv.text(label, b.x + b.w / 2, b.y + b.h / 2, font, fg, MC_DATUM);
}
static void statusBar(Canvas& cv, const String& left, uint16_t bg, bool back) {
  cv.rect(0, 0, W, 24, bg);
  int x = 8;
  if (back) {                                            // «назад»: згладжена «таблетка» кольору смуги + векторна стрілка
    const float p = pressOf(B_BACK);
    const uint16_t pill = mix(bg, C_WHITE, 0.18f + 0.32f * p);
    cv.rect(13, 3, 24, 18, pill);                        // середина; краї — півкола з дробовим згладжуванням
    cv.discF(13, 12, 9, pill);
    cv.discF(37, 12, 9, pill);
    cv.lineF(18.5f, 12, 31.5f, 12, 2.2f, C_WHITE);      // стрілка точно по центру таблетки
    cv.lineF(18.5f, 12, 23.5f, 7, 2.2f, C_WHITE);
    cv.lineF(18.5f, 12, 23.5f, 17, 2.2f, C_WHITE);
    x = 54;
  }
  const int nw = cv.textW(N.name.c_str(), 2);
  textFit(cv, left, x, 12, 314 - nw - 12 - x, 2, C_WHITE, ML_DATUM);
  cv.text(N.name, 314, 12, 2, mix(bg, C_WHITE, 0.7f), MR_DATUM);
}
// Индикатор камеры: зелёный с мягким ореолом / оранжевый мигает / три прыгающие точки при поиске
static void bleDot(Canvas& cv, int x, int y, uint32_t now, uint16_t bar) {
  switch (g_cam.ble) {
    case BleState::Connected: {
      const float k = 0.5f + 0.5f * sinf(now / 450.0f);
      cv.discAA(x, y, 8, mix(bar, C_GREEN, 0.25f + 0.25f * k), bar);
      cv.discAA(x, y, 4, C_GREEN, mix(bar, C_GREEN, 0.4f));
      break;
    }
    case BleState::WaitingPin: cv.discAA(x, y, 5, (now / 300) % 2 ? C_WHITE : C_ORANGE, bar); break;
    case BleState::Scanning: case BleState::Connecting: case BleState::Pairing:
      for (int i = 0; i < 3; i++) { const float ph = fmodf(now / 600.0f - i * 0.18f, 1.0f); cv.disc(x - 8 + i * 8, y - (int)(4 * sinf(ph * 3.14159f)), 2, C_WHITE); }
      break;
    default: cv.disc(x, y, 3, C_GRAY);
  }
}

// ============================================================ рисование: страницы
static void drawMain(Canvas& cv, uint32_t now) {
  const uint16_t bar = mix(s_barFrom, s_barTo, smooth((now - s_barT0) / 350.0f));
  cv.rect(0, 0, W, 24, bar);
  bleDot(cv, 14, 12, now, bar);
  // справа имя моста ↔ адрес: каждые 3,2 с сменяются со сдвигом
  const uint32_t phase = (now - s_tickerT0) % 6400, ph = phase % 3200;
  const float k = ph < 250 ? easeOut(ph / 250.0f) : 1.0f;
  cv.text(phase < 3200 ? N.name : N.ip, 314, 12 + (int)((1 - k) * 14), 2, mix(bar, C_WHITE, 0.85f * k), MR_DATUM);
  const int rw = max(cv.textW(N.name.c_str(), 2), cv.textW(N.ip.c_str(), 2));
  int right = 314 - rw - 10;
  if (s_fzNow) {                                                    // блок FZ-1 на зв’язку: «FZ-1»; коли працює одна вісь — «Ф» чи «З»
    const fz::State& f = fz::state();
    const bool bad = s_fzNow == 4 || (f.st.at && !(f.st.b[2] & 64));   // у завантажувачі або без живлення моторів
    const char* t = s_fzNow == 2 ? TX("FZ-1 Ф", "FZ-1 F") : s_fzNow == 3 ? TX("FZ-1 З", "FZ-1 Z") : "FZ-1";
    const int cw = cv.textW(t, 2) + 12;
    cv.round(right - cw, 3, cw, 18, 8, bad ? C_ORANGE : mix(bar, C_WHITE, 0.24f));
    cv.text(t, right - cw / 2, 12, 2, C_WHITE, MC_DATUM);
    right -= cw + 6;
  }
  textFit(cv, V.status, 32, 12, right - 2 - 32, 2, C_WHITE, ML_DATUM);

  const bool rec = g_cam.recording;
  const Btn& rb = MAIN_BTNS[0];
  if (rec) {                                                       // волны вокруг кнопки во время записи
    for (int w = 0; w < 2; w++) {
      const float p = fmodf(now / 1100.0f + w * 0.5f, 1.0f);
      const int e = (int)(p * 4);
      cv.roundLine(rb.x - e, rb.y - e, rb.w + 2 * e, rb.h + 2 * e, 6 + e, mix(C_RED, C_BLACK, p));
    }
    drawBtn(cv, rb, mix(C_RED, 0xFB6D, (0.5f + 0.5f * sinf(now / 260.0f)) * 0.5f), "STOP");
    cv.discAA(rb.x + 14, rb.y + 14, 5, (now / 500) % 2 ? C_WHITE : 0xFBAE, C_RED);
  } else {
    drawBtn(cv, rb, 0x5000, "REC");
  }
  drawBtn(cv, MAIN_BTNS[1], C_TEAL, "AF");
  drawBtn(cv, MAIN_BTNS[2], C_TEAL, "A-IRIS", 2);
  drawBtn(cv, MAIN_BTNS[3], mix(C_KEY, C_ON, 0.45f), TX("МЕНЮ", "MENU"), 2);
  for (int i = 4; i < 12; i++) drawBtn(cv, MAIN_BTNS[i], C_KEY, ((MAIN_BTNS[i].id - B_ISO_M) % 2 == 0) ? "-" : "+");
  const char* labels[4] = {"ISO", g_cam.shutterSpeed > 0 ? TX("ВИТРИМКА", "SHUTTER") : TX("КУТ ЗАТВОРА", "ANGLE"), TX("БАЛАНС БІЛОГО", "WHITE BAL"), TX("ДІАФРАГМА", "IRIS")};
  const String* vals[4] = {&V.iso, &V.sh, &V.wb, &V.ir};
  for (int r = 0; r < 4; r++) {
    const int y = ROW_Y[r];
    textFit(cv, labels[r], 154, y + 2, 106, 2, C_GRAY, TC_DATUM);
    const float f = clamp01((now - s_flashT0[r]) / 500.0f);        // значение только что изменилось — жёлтая вспышка
    cv.text(*vals[r], 207, y + ROW_H - 2, 4, mix(C_YELLOW, C_WHITE, easeOut(f)), BC_DATUM);
  }
}

static void drawMenu(Canvas& cv, uint32_t now) {
  statusBar(cv, TX("Меню", "Menu"), C_NAVY, true);
  const char* t1[4] = {TX("Фокус", "Focus"), "Wi-Fi", TX("Параметри", "Settings"), TX("Відомості", "Info")};
  const char* t2[4] = {TX("і зум", "& zoom"), "", "", ""};
  const char* sub[4] = {TX("фокус, зум, зебра", "focus, zoom, zebra"), TX("налаштування мережі", "network setup"), TX("екран, сенсор, мова", "screen, touch, language"), TX("міст, камера", "bridge, camera")};
  const uint16_t col[4] = {0x2A4F, C_TEAL, 0x4A49, 0x3A08};
  for (int i = 0; i < 4; i++) {
    const Btn& b = MENU_BTNS[i];
    drawBtn(cv, b, col[i], "", 4, C_WHITE, 10);
    cv.text(t1[i], b.x + b.w / 2, b.y + (t2[i][0] ? 20 : 28), 4, C_WHITE, MC_DATUM);
    if (t2[i][0]) cv.text(t2[i], b.x + b.w / 2, b.y + 44, 4, C_WHITE, MC_DATUM);
    textFit(cv, sub[i], b.x + 6, b.y + 64, b.w - 12, 2, mix(col[i], C_WHITE, 0.6f), MC_DATUM);
  }
  const Btn& hb = MENU_BTNS[4];
  drawBtn(cv, hb, 0x2A69, "", 4, C_WHITE, 10);
  cv.discAA(hb.x + 26, hb.y + hb.h / 2, 13, C_WHITE, mix(0x2A69, C_WHITE, 0.28f * pressOf(hb.id)));
  cv.text("?", hb.x + 26, hb.y + hb.h / 2, 4, 0x2A69, MC_DATUM);
  textFit(cv, TX("Довідка: що вміє міст і як ним користуватись", "Help: what the bridge does and how to use it"), hb.x + 50, hb.y + hb.h / 2, hb.w - 58, 2, C_WHITE, ML_DATUM);
}

static void drawLens(Canvas& cv, uint32_t now) {
  statusBar(cv, TX("Фокус і зум", "Focus & tools"), C_NAVY, true);
  const float f = isnan(g_cam.focusNorm) ? -1 : g_cam.focusNorm;
  const Btn& sl = FOCUS_SLIDER;
  cv.round(sl.x, sl.y + 11, sl.w, 8, 4, C_KEY);
  if (f >= 0) {
    cv.round(sl.x, sl.y + 11, (int)(sl.w * f) + 4, 8, 4, C_ON);
    cv.discAA(sl.x + (int)(sl.w * f), sl.y + 15, 12, C_WHITE, C_BLACK);
  }
  cv.text(TX("ФОКУС", "FOCUS"), 16, 30, 2, C_GRAY, TL_DATUM);
  char dist[24] = "";                                 // Pocket 4K положення фокуса не дає, а дистанцію об’єктива (12.12) — так
  if (f >= 0) snprintf(dist, sizeof(dist), "%d%%", (int)(f * 100));
  else if (!storeText(12, 12, dist, sizeof(dist))) strcpy(dist, "--");
  cv.text(dist, 304, 30, 2, C_WHITE, TR_DATUM);
  const char* fl[5] = {"<<", "<", "AF", ">", ">>"};
  for (int i = 0; i < 5; i++) drawBtn(cv, LENS_BTNS[i], i == 2 ? C_TEAL : C_KEY, fl[i], 4);
  drawBtn(cv, LENS_BTNS[5], C_KEY, TX("W  ширше", "W  wide"), 2);
  drawBtn(cv, LENS_BTNS[6], C_KEY, TX("T  ближче", "T  tele"), 2);
  drawBtn(cv, LENS_BTNS[7], C_KEY, "-", 4);
  drawBtn(cv, LENS_BTNS[8], C_KEY, "+", 4);
  cv.text("TINT", 196, 134, 2, C_GRAY, TC_DATUM);
  cv.text(g_cam.wbKelvin > 0 ? String(g_cam.wbTint) : String("--"), 196, 150, 2, C_WHITE, TC_DATUM);
  const char* tl[3] = {TX("Зебра", "Zebra"), TX("Фокус-асист", "Focus assist"), TX("Псевдоколір", "False color")};
  for (int i = 0; i < 3; i++) {
    const Btn& b = LENS_BTNS[9 + i];
    drawBtn(cv, b, (s_toolsMask >> i) & 1 ? C_ON : C_KEY, tl[i], 2);
  }
}

static void toggleSwitch(Canvas& cv, int x, int y, float k) {
  cv.round(x, y, 46, 24, 12, mix(C_KEY, C_ON, k));
  cv.discAA(x + 12 + (int)(22 * k), y + 12, 9, C_WHITE, mix(C_KEY, C_ON, k));
}
static void drawSettings(Canvas& cv, uint32_t now) {
  statusBar(cv, TX("Параметри", "Settings"), C_NAVY, true);
  const char* labUk[7] = {"Яскравість", "Автозатемнення", "Поворот екрана 180°", "Інверсія кольорів", "Заставка під час запуску", "Калібрування сенсора", "Мова / Language"};
  const char* labEn[7] = {"Brightness", "Auto-dim", "Flip screen 180°", "Invert colors", "Splash at boot", "Touch calibration", "Language / Мова"};
  for (int i = 0; i < 7; i++) {
    const Btn& b = SET_ROWS[i];
    cv.round(b.x, b.y, b.w, b.h, 8, mix(C_DIM, C_KEY, pressOf(b.id)));
    cv.text(S.lang ? labEn[i] : labUk[i], 14, b.y + b.h / 2, 2, C_WHITE, ML_DATUM);
    const int cx = 304;
    if (i == 0) {
      const int sx = 150, sw = 110;
      const float k = (S.bright - 10) / 245.0f;
      cv.round(sx, b.y + b.h / 2 - 4, sw, 8, 4, C_KEY);
      cv.round(sx, b.y + b.h / 2 - 4, (int)(sw * k) + 4, 8, 4, C_ON);
      cv.discAA(sx + (int)(sw * k), b.y + b.h / 2, 9, C_WHITE, C_DIM);
      cv.text(String(S.bright * 100 / 255) + "%", cx, b.y + b.h / 2, 2, C_GRAY, MR_DATUM);
    } else if (i == 1) cv.text(S.lang ? DIM_EN[S.dimIdx] : DIM_UK[S.dimIdx], cx, b.y + b.h / 2, 2, C_YELLOW, MR_DATUM);
    else if (i >= 2 && i <= 4) toggleSwitch(cv, cx - 46, b.y + 2, s_tgl[i - 2]);
    else if (i == 5) cv.text(s_calValid ? TX("повторити ›", "redo ›") : TX("виконати ›", "do it ›"), cx, b.y + b.h / 2, 2, C_YELLOW, MR_DATUM);
    else cv.text(TX("Українська", "English"), cx, b.y + b.h / 2, 2, C_YELLOW, MR_DATUM);
  }
}

static String hms(uint32_t s) { char b[16]; snprintf(b, sizeof(b), "%02u:%02u:%02u", (unsigned)(s / 3600), (unsigned)((s / 60) % 60), (unsigned)(s % 60)); return b; }
static String fzLine() {                                             // «3.1.0 · фокус і зум · реверс: зум · 12,1 В»
  if (!s_fzNow) return TX("не знайдено", "not found");
  const fz::State& f = fz::state();
  char b[80], v[16] = "";
  if (f.info.got && s_fzNow != 4) snprintf(v, sizeof v, "%s · ", f.info.ver);
  else if (f.st.at && s_fzNow != 4) snprintf(v, sizeof v, "fw%d · ", f.st.b[8]);
  snprintf(b, sizeof b, "%s%s", v, fzMode(s_fzNow));
  String s = b;
  if (s_fzNow != 4 && f.info.got && (f.info.inv[0] || f.info.inv[1]))
    s += f.info.inv[0] && f.info.inv[1] ? TX(" · реверс: фокус і зум", " · reversed: focus and zoom") : f.info.inv[0] ? TX(" · реверс: зум", " · reversed: zoom") : TX(" · реверс: фокус", " · reversed: focus");
  if (s_fzNow != 4 && f.st.at) s += (f.st.b[2] & 64) ? String(" · ") + String(f.st.b[7] / 10.0f, 1) + TX(" В", " V") : String(TX(" · немає 12 В", " · no 12 V"));
  return s;
}
static void drawInfo(Canvas& cv, uint32_t now) {
  statusBar(cv, TX("Відомості", "Info"), C_NAVY, true);
  const ui::Stats st = ui::stats();
  const int tilePct = st.tilesTotal ? (int)(100.0f * st.tilesSent / st.tilesTotal) : 0;
  const String rows[10][2] = {
    {TX("Ім’я", "Name"), N.name + TX("  › змінити", "  › rename")}, {TX("Адреса", "Address"), N.ip},
    {TX("Мережа", "Network"), N.sta.length() ? N.ssid + "  " + String(N.rssi) + " dBm" : String(TX("своя точка ", "own AP ")) + AP_SSID},
    {"MAC", N.mac}, {TX("Камера", "Camera"), N.model + (N.proto.length() ? "  v" + N.proto : String(""))},
    {TX("Зв’язок", "Link"), String(bleLabel(g_cam.ble)) + (N.cs == 0xFF ? String("") : String("  st=") + String(N.cs))},
    {TX("Працює", "Uptime"), hms(now / 1000) + TX("  ·  версія ", "  ·  version ") + BRIDGE_VERSION},
    {TX("Система", "System"), String(N.heap / 1024) + TX(" КБ · ", " KB · ") + String(st.fps, 1) + TX(" кадр/с · плитки ", " fps · tiles ") + String(tilePct) + "%"},
    {TX("Голова", "PTZ head"), ptzPresent() ? String(ptzReady() ? TX("nRF24 є, готова", "nRF24 found, ready") : TX("nRF24 є, протокол ще не задано", "nRF24 found, protocol not set yet"))
                                            : String(TX("nRF24 не підключено (P3/P4)", "nRF24 not connected (P3/P4)"))},
    {"FZ-1", fzLine()},
  };
  for (int i = 0; i < 10; i++) {
    const int y = 28 + i * 16;
    cv.text(rows[i][0], 8, y, 2, C_GRAY, TL_DATUM);
    textFit(cv, rows[i][1], 88, y, 226, 2, i == 0 ? C_YELLOW : C_WHITE, TL_DATUM);
  }
  drawBtn(cv, INFO_BTNS[0], C_MAROON, TX("Забути камеру", "Forget camera"), 2);
  drawBtn(cv, INFO_BTNS[1], 0x4208, TX("Перезавантажити", "Reboot"), 2);
}

static void drawWifiStatus(Canvas& cv, uint32_t now) {
  uint16_t bar = C_NAVY; String l2;
  switch (N.link) {
    case WifiLink::Connected: l2 = String(TX("Підключено  ", "Connected  ")) + String(N.rssi) + " dBm"; bar = C_DGREEN; break;
    case WifiLink::Connecting: l2 = TX("Підключення…", "Connecting..."); bar = C_NAVY; break;
    case WifiLink::Failed: l2 = String(TX("Немає зв’язку: ", "No link: ")) + (N.reason.length() ? reasonText(N.reason) : String(TX("повторюю", "retrying"))); bar = C_MAROON; break;
    default: l2 = TX("Працює своя точка доступу", "Using own access point"); bar = 0x4208; break;
  }
  statusBar(cv, "Wi-Fi", bar, true);
  cv.text(TX("Мережа", "Network"), 8, 32, 2, C_GRAY);
  textFit(cv, N.ssid.length() ? N.ssid : String(TX("(не задано)", "(not set)")), 8, 48, 304, 4, C_WHITE, TL_DATUM);
  if (N.link == WifiLink::Connecting) {                              // спиннер: точки по кругу с «хвостом»
    for (int i = 0; i < 8; i++) { const float a = now / 450.0f * 6.2832f - i * 0.7f; cv.disc(296 + (int)(11 * cosf(a)), 94 + (int)(11 * sinf(a)), 1 + (i < 3), mix(C_BLACK, C_WHITE, 1.0f - i / 8.0f)); }
  }
  textFit(cv, l2, 8, 84, 276, 4, C_WHITE, TL_DATUM);
  cv.text(N.sta.length() ? "IP " + N.sta : String(""), 8, 116, 4, C_WHITE);
  cv.text(String(TX("Ім’я  ", "Name  ")) + N.name, 8, 148, 2, C_YELLOW);
  textFit(cv, N.ap.length() ? String(TX("Своя точка ", "AP ")) + AP_SSID + "  " + N.ap : String(TX("Своя точка: вимк.", "Own AP: off")), 8, 166, 304, 2, C_GRAY, TL_DATUM);
  drawBtn(cv, WSTAT_BTNS[0], C_KEY, TX("Мережі", "Networks"), 2);
  drawBtn(cv, WSTAT_BTNS[1], C_MAROON, TX("Забути мережу", "Forget network"), 2);
}

static void drawNetList(Canvas& cv, uint32_t now) {
  if (s_scanning) {
    cv.text(TX("Пошук…", "Scanning..."), 160, 90, 4, C_GRAY, MC_DATUM);
    for (int i = 0; i < 12; i++) { const float a = i * 0.5236f; const float f = fmodf(i / 12.0f - now / 900.0f, 1.0f); cv.disc(160 + (int)(32 * cosf(a)), 150 + (int)(32 * sinf(a)), 3, mix(C_BLACK, C_WHITE, f < 0 ? f + 1 : f)); }
  } else if (s_netCount == 0) cv.text(TX("Мереж не знайдено", "No networks found"), 160, 100, 4, C_GRAY, MC_DATUM);
  else {
    for (int k = 0; k < s_netCount; k++) {                          // все сети, сдвинутые на прокрутку; лишнее закроют полосы сверху и снизу
      const int y = NL_Y + k * NL_P - (int)s_listScroll;
      if (y < NL_Y - NL_P || y > 198) continue;
      const Btn b = {4, (int16_t)y, 312, NL_H, (uint16_t)(B_NET0 + k)};
      const bool isSaved = N.ssid.length() && N.ssid == s_nets[k].ssid;
      cv.round(b.x, b.y, b.w, b.h, 5, mix(isSaved ? C_DGREEN : C_KEY, C_WHITE, 0.25f * pressOf(b.id)));
      textFit(cv, String(s_nets[k].ssid), b.x + 8, b.y + b.h / 2, b.w - 70, 2, C_WHITE, ML_DATUM);
      const int bars = s_nets[k].rssi > -55 ? 4 : s_nets[k].rssi > -67 ? 3 : s_nets[k].rssi > -78 ? 2 : 1;
      for (int q = 0; q < 4; q++) cv.rect(b.x + b.w - 40 + q * 7, b.y + 24 - q * 5 - 4, 5, q * 5 + 4, q < bars ? C_WHITE : C_CTL);
      if (!s_nets[k].open) cv.text("*", b.x + b.w - 48, b.y + b.h / 2, 2, C_YELLOW, MR_DATUM);
    }
    const float mx = listMax();
    if (mx > 0) {                                                       // полоса прокрутки
      const int trackH = 166, thumb = max(20, (int)(trackH * (196.0f - NL_Y) / (s_netCount * NL_P)));
      cv.round(317, NL_Y, 3, trackH, 1, C_DIM);
      cv.round(317, NL_Y + (int)((trackH - thumb) * (s_listScroll / mx)), 3, thumb, 1, C_GRAY);
    }
  }
  cv.rect(0, 197, W, 43, C_BLACK);                                      // низ поверх строк списка
  const bool up = !s_scanning && s_listScroll > 1, down = !s_scanning && s_listScroll < listMax() - 1;
  drawBtn(cv, NET_BTNS[0], up ? C_KEY : 0x18E3, "^", 2, up ? C_WHITE : C_GRAY);
  drawBtn(cv, NET_BTNS[1], down ? C_KEY : 0x18E3, "v", 2, down ? C_WHITE : C_GRAY);
  drawBtn(cv, NET_BTNS[2], C_KEY, TX("Пошук", "Scan"), 2);
  drawBtn(cv, NET_BTNS[3], C_KEY, TX("Інша (прихована)", "Other (hidden)"), 2);
  statusBar(cv, TX("Оберіть мережу", "Select network"), C_NAVY, true);   // поверх строк списка
}

static String entryText() {
  String shown; const size_t n = strlen(s_text);
  const bool recent = ui::frameMs() - s_lastCharAt < 1000;
  if (s_entry == Entry::Pass && !s_show) { for (size_t i = 0; i < n; i++) shown += (i + 1 == n && recent) ? s_text[i] : '*'; } else shown = s_text;
  return shown;
}
static void keyFace(const Btn& b, char* t, uint16_t& bg) {   // t — не меньше 24 байт (UTF-8)
  bg = C_KEY; t[0] = 0;
  if (b.id >= B_T_CHAR) { t[0] = (char)(b.id - B_T_CHAR); t[1] = 0; return; }
  switch (b.id) {
    case B_T_SHIFT: if (s_sym == 0) { strcpy(t, s_shift == 2 ? "CAPS" : "Shft"); bg = s_shift ? C_ON : C_CTL; } else { strcpy(t, s_sym == 1 ? TX("ще", "more") : TX("назад", "back")); bg = C_CTL; } break;
    case B_T_BKSP: strcpy(t, TX("Стер.", "Del")); bg = C_CTL; break;
    case B_T_SYM: strcpy(t, s_sym == 0 ? "123" : "abc"); bg = C_CTL; break;
    case B_T_SPACE: strcpy(t, TX("пробіл", "space")); break;
    case B_T_SHOW: strcpy(t, s_show ? TX("Сховай", "Hide") : TX("Показ", "Show")); bg = s_show ? C_ON : C_CTL; break;
    case B_T_OK: strcpy(t, s_entry == Entry::Pass ? TX("Підкл.", "Connect") : s_entry == Entry::Name ? TX("Зберег.", "Save") : TX("Далі", "Next")); bg = C_DGREEN; break;
    case B_T_CANCEL: strcpy(t, TX("Скасув.", "Cancel")); bg = C_CTL; break;
  }
}
static void drawEntry(Canvas& cv, uint32_t now) {
  String title = s_entry == Entry::Ssid ? String(TX("Назва мережі", "Network name")) : s_entry == Entry::Name ? String(TX("Ім’я моста", "Bridge name")) : String(TX("Пароль: ", "Password: ")) + String(s_entrySsid);
  uint16_t bar = C_NAVY;
  if (s_msgUntil && now < s_msgUntil) { title = s_msg; bar = C_ORANGE; }
  cv.rect(0, 0, W, 24, bar);
  textFit(cv, title, 6, 12, 308, 2, C_WHITE, ML_DATUM);
  cv.roundLine(4, 28, 228, 28, 5, C_WHITE);
  String shown = entryText();
  if ((now / 500) % 2 == 0) shown += '_';
  while (shown.length() > 1 && cv.textW(shown.c_str(), 2) > 212) shown.remove(0, 1);
  cv.text(shown, 10, 42, 2, C_WHITE, ML_DATUM);
  char t[24]; uint16_t bg;
  keyFace(ENTRY_CANCEL, t, bg);
  const bool hc = s_hi == B_T_CANCEL;
  cv.round(ENTRY_CANCEL.x + 1, ENTRY_CANCEL.y + 1, ENTRY_CANCEL.w - 2, ENTRY_CANCEL.h - 2, 4, hc ? C_WHITE : bg);
  cv.text(t, ENTRY_CANCEL.x + ENTRY_CANCEL.w / 2, ENTRY_CANCEL.y + ENTRY_CANCEL.h / 2, 2, hc ? C_BLACK : C_WHITE, MC_DATUM);
  const Btn* hiBtn = nullptr;
  for (int i = 0; i < s_nKeys; i++) {
    const Btn& b = s_keys[i];
    keyFace(b, t, bg);
    const bool hi = (b.id == s_hi);
    if (hi) hiBtn = &b;
    cv.round(b.x + 1, b.y + 1, b.w - 2, b.h - 2, 4, hi ? C_WHITE : bg);
    cv.text(t, b.x + b.w / 2, b.y + b.h / 2, 2, hi ? C_BLACK : C_WHITE, MC_DATUM);
  }
  if (hiBtn && hiBtn->id >= B_T_CHAR) {                      // крупный символ над клавишей — видно, куда попал палец
    const int bw = 46, bh = 46, bx = constrain(hiBtn->x + hiBtn->w / 2 - bw / 2, 0, 320 - bw), by = hiBtn->y - bh - 2;
    cv.round(bx, by, bw, bh, 8, C_WHITE);
    cv.roundLine(bx, by, bw, bh, 8, C_ON);
    char c[2] = {(char)(hiBtn->id - B_T_CHAR), 0};
    cv.text(c, bx + bw / 2, by + bh / 2 + 1, 4, C_BLACK, MC_DATUM);
  }
}

static void drawPin(Canvas& cv, uint32_t now) {
  cv.rect(0, 0, W, 24, C_ORANGE);
  textFit(cv, TX("Введіть PIN з екрана камери", "Enter the PIN shown on camera"), 6, 12, 308, 2, C_WHITE, ML_DATUM);
  for (const Btn& b : s_keypad) {
    char t[12];
    if (b.id == B_KCLR) strcpy(t, TX("СТЕР", "CLR")); else if (b.id == B_KOK) strcpy(t, "OK"); else { t[0] = '0' + (b.id - B_K0); t[1] = 0; }
    drawBtn(cv, b, b.id == B_KOK ? C_DGREEN : b.id == B_KCLR ? C_MAROON : C_KEY, t, 4);
  }
  cv.roundLine(60, 30, 200, 42, 6, C_WHITE);
  char shown[14]; const int n = strlen(s_pin);
  for (int i = 0; i < 6; i++) { shown[i * 2] = i < n ? s_pin[i] : '_'; shown[i * 2 + 1] = ' '; }
  shown[11] = 0;
  cv.text(shown, 160, 51, 4, C_WHITE, MC_DATUM);
}

static void drawCalib(Canvas& cv, uint32_t now) {
  cv.text(TX("Торкніться хрестика", "Touch the cross"), 160, 96, 4, C_WHITE, MC_DATUM);
  cv.text(String(s_calStep + 1) + " / 4", 160, 128, 4, C_WHITE, MC_DATUM);
  cv.text(TX("Стилусом або нігтем, точно в центр", "Use a stylus or a fingernail"), 160, 162, 2, C_GRAY, MC_DATUM);
  if (s_msgUntil && now < s_msgUntil) cv.text(s_msg, 160, 190, 2, C_ORANGE, MC_DATUM);
  const int cx = CAL_X[s_calStep], cy = CAL_Y[s_calStep];
  const float ph = fmodf(now / 900.0f, 1.0f);                       // «пульс» вокруг цели
  cv.ring(cx, cy, 8 + (int)(ph * 14), mix(C_RED, C_BLACK, ph));
  cv.hline(cx - 14, cy, 29, C_RED); cv.vline(cx, cy - 14, 29, C_RED); cv.ring(cx, cy, 8, C_RED);
}

// ---- заставка (4 секунды): кольцо точек, красная «REC»-точка с овершутом, название, этапы запуска, шкала
static void drawSplash(Canvas& cv, uint32_t ms) {
  // Усе тут — дробові координати й радіуси (discF, textSub): цілі пікселі давали ривки — точки кільця стрибали 2↔3 px,
  // червона точка «пульсувала» по 1 px, літери піднімалися сходинками.
  const float t = ms / 1000.0f;
  const float fade = 1.0f - smooth((t - 3.55f) / 0.45f);
  auto C = [&](uint16_t c) { return mix(C_BLACK, c, fade); };
  const float cx = 160, cy = 92;
  for (int i = 0; i < 36; i++) {                                    // кольцо из 36 точек зажигается по кругу, затем бежит блик
    const float a = i / 36.0f * 6.2832f - 1.5708f;
    const float on = easeOut((t - 0.08f - i * 0.018f) / 0.25f);
    float br = 0.35f * on;
    if (t > 0.9f) br = 0.35f + 0.65f * powf(0.5f + 0.5f * cosf(a + 1.5708f - (t - 0.9f) * 4.2f), 3.0f) * on;
    if (on > 0) cv.discF(cx + 58 * cosf(a), cy + 58 * sinf(a), 1.6f + 1.4f * br * on, C(mix(C_KEY, C_WHITE, br)));
  }
  const float g = easeBack((t - 0.55f) / 0.7f);                      // красная точка вырастает «пружиной» и мягко пульсирует
  const float pulse = t > 1.3f ? 1.0f + 0.05f * sinf((t - 1.3f) * 5.0f) : 1.0f;
  const float r = 34 * g * pulse;
  if (r > 0.3f) {
    cv.discF(cx, cy, r + 5, C(C_WHITE));
    cv.discF(cx, cy, r + 3, C_BLACK);
    cv.discF(cx, cy, r, C(C_RED));
    cv.discF(cx - r / 3, cy - r / 3, r / 4 + 1, C(0xFBAE));
  }
  const char* title = "BMPCC BRIDGE";                                // буквы появляются по очереди и поднимаются (плавно, по 1/16 px)
  const int n = strlen(title);
  int x = 160 - n * 8;
  for (int i = 0; i < n; i++) {
    const float k = easeOut((t - 1.35f - i * 0.045f) / 0.35f);
    if (title[i] != ' ' && k > 0) {
      char c[2] = {title[i], 0};
      const float yf = 168 + (1 - k) * 10;
      const int iy = (int)floorf(yf);
      cv.textSub(c, x + 8, 0, iy, 4, C(mix(C_BLACK, C_WHITE, k)), MC_DATUM, (int)lroundf((yf - iy) * 15));
    }
    x += 16;
  }
  cv.text("Bluetooth  →  Wi-Fi", 160, 194, 2, C(mix(C_BLACK, C_GRAY, easeOut((t - 2.0f) / 0.4f))), MC_DATUM);
  String line;                                                       // этапы запуска — реальное состояние
  float at = 0;
  if (t >= 3.2f) { line = String(TX("Камера: ", "Camera: ")) + bleLabel(g_cam.ble); at = 3.2f; }
  else if (t >= 2.8f) {                                               // без склеювання тимчасових String (див. textWidth)
    char b[64];
    if (N.sta.length()) snprintf(b, sizeof b, "Wi-Fi: %s", clip(N.ssid, 18).c_str() ? clip(N.ssid, 18).c_str() : "");
    else if (N.ap.length()) snprintf(b, sizeof b, "%s%s", TX("Wi-Fi: своя точка ", "Wi-Fi: own AP "), AP_SSID);
    else snprintf(b, sizeof b, "%s", TX("Wi-Fi: підключення…", "Wi-Fi: connecting..."));
    line = b; at = 2.8f;
  }
  else if (t >= 2.3f) { line = TX("Екран готовий", "Display ready"); at = 2.3f; }
  if (line.length()) textFit(cv, line, 10, 214, 300, 2, C(mix(C_BLACK, C_WHITE, easeOut((t - at) / 0.25f))), MC_DATUM);
  cv.round(60, 232, 200, 3, 1, C(0x2104));                           // шкала загрузки: кінець — частковим пікселем
  const float bw = 200 * smooth(t / 3.7f);
  const int bwi = (int)bw;
  if (bwi > 0) cv.round(60, 232, bwi, 3, 1, C(C_ON));
  if (bwi < 200) cv.rect(60 + bwi, 232, 1, 3, mix(C(0x2104), C(C_ON), bw - bwi));
}

// ---- справка: текст переносится по ширине экрана, прокрутка пальцем
struct HLine { String s; bool head; int y; };
static std::vector<HLine> s_help;
static int s_helpH = 0, s_helpLang = -1;
static float s_helpScroll = 0;
static float s_dragS0 = 0;
static void freeHelp() {                                           // текст довідки тримаємо лише, поки вона відкрита
  if (s_help.empty()) return;
  std::vector<HLine>().swap(s_help);
  s_helpLang = -1;
}
static void buildHelp() {
  s_help.clear();
  const char* src = S.lang ? HELP_EN : HELP_UK;
  int y = 0;
  const int maxW = 290, LH = 18;
  String para;
  auto flush = [&](const String& p, bool head) {
    if (head) { y += 6; s_help.push_back({p, true, y}); y += LH + 2; return; }
    String line, word;
    for (size_t i = 0; i <= p.length(); i++) {
      const char c = i < p.length() ? p[i] : ' ';
      if (c != ' ') { word += c; continue; }
      if (!word.length()) continue;
      const String tryLine = line.length() ? line + " " + word : word;
      if (Canvas::textWidth(tryLine.c_str(), 2) > maxW && line.length()) { s_help.push_back({line, false, y}); y += LH; line = word; }
      else line = tryLine;
      word = "";
    }
    if (line.length()) { s_help.push_back({line, false, y}); y += LH; }
    y += 4;
  };
  const char* p = src;
  while (*p) {
    const char* e = strchr(p, '\n');
    String ln = e ? String(p).substring(0, e - p) : String(p);
    ln.replace("{key}", wifiKey());                                   // пароль своєї точки — той, що діє зараз
    if (ln.startsWith("# ")) flush(ln.substring(2), true);
    else if (ln.length()) flush(ln, false);
    if (!e) break;
    p = e + 1;
  }
  s_helpH = y;
  s_helpLang = S.lang;
}
static float helpMax() { const int view = 240 - 30; return s_helpH > view ? (float)(s_helpH - view + 8) : 0.0f; }
static void helpReady() { if (s_helpLang != S.lang) buildHelp(); }
static void drawHelp(Canvas& cv, uint32_t now) {
  helpReady();
  for (const HLine& l : s_help) {
    const int y = 30 + l.y - (int)s_helpScroll;
    if (y < 8 || y > 240) continue;
    cv.text(l.s, 10, y, 2, l.head ? C_YELLOW : C_WHITE, TL_DATUM);
  }
  const float mx = helpMax();
  if (mx > 0) {                                                       // полоса прокрутки
    const int trackH = 206, thumb = max(24, (int)(trackH * 210.0f / s_helpH));
    const int ty = 30 + (int)((trackH - thumb) * (s_helpScroll / mx));
    cv.round(312, 30, 4, trackH, 2, C_DIM);
    cv.round(312, ty, 4, thumb, 2, C_GRAY);
  }
  statusBar(cv, TX("Довідка", "Help"), C_NAVY, true);                   // поверх текста
}

static void drawPage(Canvas& cv, Page p, uint32_t now) {
  switch (p) {
    case Page::Splash: drawSplash(cv, now - s_splashT0); break;
    case Page::Main: drawMain(cv, now); break;
    case Page::Menu: drawMenu(cv, now); break;
    case Page::Lens: drawLens(cv, now); break;
    case Page::Settings: drawSettings(cv, now); break;
    case Page::Info: drawInfo(cv, now); break;
    case Page::WifiStatus: drawWifiStatus(cv, now); break;
    case Page::WifiList: drawNetList(cv, now); break;
    case Page::Entry: drawEntry(cv, now); break;
    case Page::Pin: drawPin(cv, now); break;
    case Page::Calib: drawCalib(cv, now); break;
    case Page::Help: drawHelp(cv, now); break;
  }
}

static void renderScene(Canvas& cv) {
  const uint32_t now = ui::frameMs();
  cv.fill(C_BLACK);
  if (s_page == Page::Splash) { drawSplash(cv, now - s_splashT0); return; }
  drawPage(cv, s_page, now);
  if (s_msgUntil && (int32_t)(now - s_msgT0) >= 0 && now < s_msgUntil && s_page != Page::Entry && s_page != Page::Calib) {   // подсказка выезжает сверху и уезжает
    const float in = easeOut((now - s_msgT0) / 220.0f), out = easeOut((s_msgUntil - now) / 220.0f);
    const float k = in < out ? in : out;
    const int y = 28 - (int)((1 - k) * 34);
    cv.round(10, y, 300, 26, 8, 0x2945);
    cv.roundLine(10, y, 300, 26, 8, C_ORANGE);
    textFit(cv, String(s_msg), 18, y + 13, 284, 2, C_WHITE, MC_DATUM);
  }
  const bool fzUpd = g_otaPct < 0 && fz::updating();
  const int pct = fzUpd ? fz::updPct() : (int)g_otaPct;
  if (pct >= 0) {                                                   // оновлення: свого по Wi-Fi або блока FZ-1 по радіо
    cv.rect(0, 0, W, H, C_BLACK);
    cv.text(fzUpd ? TX("Оновлення FZ-1", "FZ-1 update") : TX("Оновлення моста", "Bridge update"), 160, 92, 4, C_WHITE, MC_DATUM);
    cv.round(40, 124, 240, 14, 7, C_DIM);
    cv.round(40, 124, 14 + 226 * pct / 100, 14, 7, C_ON);
    cv.text(String(pct) + "%", 160, 158, 4, C_WHITE, MC_DATUM);
    cv.text(fzUpd ? TX("Не вимикайте міст і FZ-1", "Do not power off the bridge or FZ-1") : TX("Не вимикайте живлення", "Do not power off"), 160, 190, 2, C_GRAY, MC_DATUM);
    return;
  }
  if (s_confirm) {                                                  // диалог подтверждения растёт из центра
    const float k = easeBack((now - s_confirmT0) / 220.0f);
    const int w = (int)(260 * k), h = (int)(130 * k);
    cv.round(160 - w / 2, 120 - h / 2, w, h, 10, 0x2104);
    cv.roundLine(160 - w / 2, 120 - h / 2, w, h, 10, C_GRAY);
    if (k > 0.95f) {
      cv.text(s_confirmText, 160, 100, 2, C_WHITE, MC_DATUM);
      drawBtn(cv, CONF_YES, C_MAROON, TX("Так", "Yes"), 4);
      drawBtn(cv, CONF_NO, C_KEY, TX("Ні", "No"), 4);
    }
  }
}

// ============================================================ касания и логика
static bool hitIn(const Btn& b, int x, int y) { return x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h; }
static uint16_t hitList(const Btn* l, int n, int x, int y) { for (int i = 0; i < n; i++) if (hitIn(l[i], x, y)) return l[i].id; return B_NONE; }
static uint16_t hitTest(int x, int y) {
  if (s_confirm) return hitIn(CONF_YES, x, y) ? B_C_YES : hitIn(CONF_NO, x, y) ? B_C_NO : B_NONE;
  if (s_page != Page::Main && s_page != Page::Pin && s_page != Page::Entry && s_page != Page::Calib && hitIn(BACK_BTN, x, y)) return B_BACK;
  switch (s_page) {
    case Page::Main: return hitList(MAIN_BTNS, 12, x, y);
    case Page::Menu: return hitList(MENU_BTNS, 5, x, y);
    case Page::Help: return SL_HELP;
    case Page::Lens: { const uint16_t id = hitList(LENS_BTNS, 12, x, y); if (id) return id; return (y >= 34 && y <= 74) ? SL_FOCUS : B_NONE; }
    case Page::Settings: return hitList(SET_ROWS, 7, x, y);
    case Page::Info: return hitList(INFO_BTNS, 3, x, y);
    case Page::WifiStatus: return hitList(WSTAT_BTNS, 2, x, y);
    case Page::WifiList: {
      const uint16_t id = hitList(NET_BTNS, 4, x, y);
      if (id) return id;
      if (y >= NL_Y && y < 196 && !s_scanning) { const int k = (int)((y - NL_Y + s_listScroll) / NL_P); if (k >= 0 && k < s_netCount) return B_NET0 + k; }
      return B_NONE;
    }
    case Page::Pin: return hitList(s_keypad, 12, x, y);
    case Page::Entry: { if (hitIn(ENTRY_CANCEL, x, y)) return B_T_CANCEL; return hitList(s_keys, s_nKeys, x, y); }
    default: return B_NONE;
  }
}
static bool isRepeatable(uint16_t id) { return (id >= B_ISO_M && id <= B_IR_P) || (id >= B_L_FM2 && id <= B_L_FP2 && id != B_L_AF) || id == B_L_TM || id == B_L_TP || id == B_N_UP || id == B_N_DOWN; }

static bool toolsSend(int bit) {                                       // Zebra / Focus assist / False color: 4.1 (маска + дисплеи)
  s_toolsMask ^= (1 << bit);
  // Второе число — не «где показывать», а «на каких выходах изменить» (проверено на живой камере 23.12.2026). С 0x1F инструменты
  // шли и в HDMI, то есть в эфир; теперь включаем только на экране камеры (1), а выключаем везде.
  const uint8_t d[4] = {(uint8_t)(s_toolsMask & 0xFF), (uint8_t)(s_toolsMask >> 8), (uint8_t)(s_toolsMask ? 0x01 : 0x1F), 0x00};
  if (cameraSend(bmd::build(4, 1, bmd::T_INT16, bmd::ASSIGN, d, 4))) return true;
  s_toolsMask ^= (1 << bit);                                           // не дійшло — кнопка лишається як була
  return false;
}
static void confirmAsk(const char* text, void (*act)()) { s_confirm = true; s_confirmText = text; s_confirmAct = act; s_confirmT0 = millis(); }

static void entryPress(uint16_t id) {
  const size_t maxLen = s_entry == Entry::Pass ? 63 : 32, n = strlen(s_text);
  if (id >= B_T_CHAR) { if (n < maxLen) { s_text[n] = (char)(id - B_T_CHAR); s_text[n + 1] = 0; s_lastCharAt = millis(); } if (s_shift == 1) { s_shift = 0; buildKeys(); } return; }
  switch (id) {
    case B_T_SHIFT: if (s_sym == 0) s_shift = (s_shift + 1) % 3; else s_sym = (s_sym == 1) ? 2 : 1; buildKeys(); break;
    case B_T_SYM: s_sym = s_sym == 0 ? 1 : 0; s_shift = 0; buildKeys(); break;
    case B_T_BKSP: if (n) s_text[n - 1] = 0; break;
    case B_T_SPACE: if (n < maxLen) { s_text[n] = ' '; s_text[n + 1] = 0; s_lastCharAt = millis(); } break;
    case B_T_SHOW: s_show = !s_show; break;
    case B_T_CANCEL: go(s_entryBack, -1); break;
    case B_T_OK:
      if (s_entry == Entry::Ssid) {
        if (!n) { uiShowMessage(TX("Введіть назву мережі", "Enter the network name")); break; }
        strlcpy(s_entrySsid, s_text, sizeof(s_entrySsid)); entryStart(Entry::Pass, Page::WifiList);
      } else if (s_entry == Entry::Name) {
        if (!n) { uiShowMessage(TX("Ім’я не може бути порожнім", "Name cannot be empty")); break; }
        wifiSetName(String(s_text)); uiShowMessage(TX("Збережено. Перезавантажте міст", "Saved. Reboot to apply the new name")); go(s_entryBack, -1);
      } else if (n > 0 && n < 8) uiShowMessage(TX("Пароль: щонайменше 8 символів", "Password: 8 characters or more"));
      else connectTo(s_entrySsid, s_text);
      break;
  }
}

static void onPress(uint16_t id) {
  bool ok = true;
  if (s_confirm) { if (id == B_C_YES && s_confirmAct) { auto a = s_confirmAct; s_confirm = false; a(); } else s_confirm = false; return; }
  switch (id) {
    case B_REC: ok = camRecordToggle(); break;
    case B_AF: ok = camAutoFocus(); break;
    case B_AIRIS: ok = camAutoIris(); break;
    case B_MENU: go(Page::Menu, 1); break;
    case B_ISO_M: ok = camIsoStep(-1); break; case B_ISO_P: ok = camIsoStep(+1); break;
    case B_SH_M: ok = camShutterStep(-1); break; case B_SH_P: ok = camShutterStep(+1); break;
    case B_WB_M: ok = camWbStep(-1); break; case B_WB_P: ok = camWbStep(+1); break;
    case B_IR_M: ok = camIrisStep(-1); break; case B_IR_P: ok = camIrisStep(+1); break;
    case B_BACK: go(s_page == Page::Menu ? Page::Main : s_page == Page::WifiList ? Page::WifiStatus : Page::Menu, -1); break;
    case B_M_LENS: go(Page::Lens, 1); break;
    case B_M_WIFI: go(Page::WifiStatus, 1); break;
    case B_M_SET: go(Page::Settings, 1); break;
    case B_M_INFO: go(Page::Info, 1); break;
    case B_M_HELP: go(Page::Help, 1); break;
    case B_L_FM2: ok = camFocusStep(-0.1f); break; case B_L_FM1: ok = camFocusStep(-0.02f); break;
    case B_L_AF: ok = camAutoFocus(); break;
    case B_L_FP1: ok = camFocusStep(0.02f); break; case B_L_FP2: ok = camFocusStep(0.1f); break;
    case B_L_TM: ok = camTintStep(-1); break; case B_L_TP: ok = camTintStep(+1); break;
    case B_L_ZEBRA: ok = toolsSend(0); break; case B_L_FA: ok = toolsSend(1); break; case B_L_FC: ok = toolsSend(2); break;
    case B_S_DIM: S.dimIdx = (S.dimIdx + 1) % 4; saveSettings(); break;
    case B_S_FLIP: S.flip = !S.flip; ui::setFlip(S.flip); saveSettings(); break;
    case B_S_INV: S.invert = !S.invert; ui::setInvert(S.invert); saveSettings(); break;
    case B_S_SPL: S.splash = !S.splash; saveSettings(); break;
    case B_S_CAL: calStart(); break;
    case B_S_LANG: S.lang ^= 1; saveSettings(); break;
    case B_I_NAME: entryStart(Entry::Name, Page::Info); break;
    case B_I_FORGET: confirmAsk(TX("Забути сполучення з камерою?", "Forget the camera pairing?"), [] { cameraForgetPairing(); uiShowMessage(TX("Сполучення скинуто", "Pairing cleared")); }); break;
    case B_I_REBOOT: confirmAsk(TX("Перезавантажити міст?", "Reboot the bridge?"), [] { bridgeRestart(Why::User, "from the menu"); }); break;
    case B_W_NETS: startScan(); go(Page::WifiList, 1); break;
    case B_W_FORGET: if (wifiSavedSsid().length()) confirmAsk(TX("Забути збережену мережу?", "Forget the saved network?"), [] { wifiForget(); }); break;
    case B_N_UP: s_listTarget = max(0.0f, (s_listTarget >= 0 ? s_listTarget : s_listScroll) - 4 * NL_P); break;
    case B_N_DOWN: s_listTarget = min(listMax(), (s_listTarget >= 0 ? s_listTarget : s_listScroll) + 4 * NL_P); break;
    case B_N_SCAN: startScan(); break;
    case B_N_OTHER: entryStart(Entry::Ssid, Page::WifiList); break;
    case B_KCLR: s_pin[0] = 0; break;
    case B_KOK: if (strlen(s_pin) == 6) { cameraSubmitPin(atol(s_pin)); s_pin[0] = 0; } break;
    default:
      if (id >= B_K0 && id <= B_K0 + 9) { size_t n = strlen(s_pin); if (n < 6) { s_pin[n] = '0' + (id - B_K0); s_pin[n + 1] = 0; } }
      else if (id >= B_NET0 && id < B_NET0 + MAX_NETS) {
        const int k = id - B_NET0;
        if (k < s_netCount) { strlcpy(s_entrySsid, s_nets[k].ssid, sizeof(s_entrySsid)); if (s_nets[k].open) connectTo(s_entrySsid, ""); else entryStart(Entry::Pass, Page::WifiList); }
      } else if (id >= B_T_SHIFT && id <= B_T_CANCEL) entryPress(id);
      else if (id >= B_T_CHAR) entryPress(id);
      break;
  }
  if (!ok) uiShowMessage(extrasLockActive() && g_cam.ble == BleState::Connected ? TX("Заблоковано на час запису", "Locked while recording")
                                                                                 : TX("Камера не готова", "Camera not ready"));
}

static void sliderDrag(uint16_t id, int x, int y) {
  if (id == SL_FOCUS) {
    const float v = constrain((x - FOCUS_SLIDER.x) / (float)FOCUS_SLIDER.w, 0.0f, 1.0f);
    static uint32_t last = 0;
    if (millis() - last > 70) { last = millis(); camSetFocus(v); }
  } else if (id == SL_BRIGHT) {
    const float k = constrain((x - 150) / 110.0f, 0.0f, 1.0f);
    S.bright = (uint8_t)(10 + k * 245);
  }
}

static uint16_t s_held = B_NONE, s_slider = B_NONE;
static uint32_t s_pressMs = 0, s_lastRepeat = 0;
static bool s_down = false, s_moved = false, s_immediate = false;
static int s_gx0 = 0, s_gy0 = 0, s_gLastX = 0, s_gLastY = 0; static uint32_t s_gLastMs = 0;
static float s_vel = 0;                         // скорость прокрутки, px/мс (инерция после отпускания)
static float* s_scroll = nullptr; static float (*s_scrollMax)() = nullptr;
static bool hasBack() { return s_page != Page::Main && s_page != Page::Pin && s_page != Page::Entry && s_page != Page::Calib; }

static void freeHelp();
// FZ-1 з’явився, зник або змінив режим роботи — кажемо на будь-якому екрані; так само — чим скінчилося його оновлення
static void fzWatch(uint32_t now) {
  const bool upd = fz::updating();
  if (s_fzUpd && !upd) {
    char b[96];
    if (fz::updPhase() == fz::U_DONE) { snprintf(b, sizeof b, TX("FZ-1 оновлено: %s", "FZ-1 updated: %s"), fz::state().info.ver); uiShowMessage(b); s_fzTold = fzSeen(); }
    else if (fz::updPhase() == fz::U_FAIL) uiShowMessage(TX("FZ-1 не оновлено — спробуйте ще раз", "FZ-1 not updated — try again"));
  }
  s_fzUpd = upd;
  if (upd) return;
  const uint8_t m = fzSeen();
  if (m != s_fzNow) { s_fzNow = m; s_fzSince = now; }
  if (m == s_fzTold || now - s_fzSince < (m ? 300 : 0) || s_page == Page::Splash || s_page == Page::Entry || s_page == Page::Calib) return;
  char b[96];
  if (!m) snprintf(b, sizeof b, "%s", TX("FZ-1: зв’язок втрачено", "FZ-1: connection lost"));
  else snprintf(b, sizeof b, s_fzTold && s_fzTold != 4 ? "FZ-1: %s" : TX("FZ-1 на зв’язку: %s", "FZ-1 connected: %s"), fzMode(m));
  s_fzTold = m;
  uiShowMessage(b);
}
static volatile int8_t s_goTo = -1;                                    // /api/ui?go= — сторінка, яку просять ззовні
static uint32_t tick(uint32_t now) {
  if (now - s_snapT > 400) { s_snapT = now; updateSnap(); }
  fzWatch(now);
  if (s_goTo >= 0) { const Page p = (Page)s_goTo; s_goTo = -1; if (p == Page::WifiList) startScan(); go(p, 1); }
  if (s_page != Page::Help) freeHelp();                               // з довідки пішли — рядки звільнити
  if (s_page == Page::Splash) {                                       // заставка: подсветка плавно разгорается, касания игнорируются
    ui::setBrightness((uint8_t)(S.bright * smooth((now - s_splashT0) / 450.0f)));
    if (now - s_splashT0 >= 4000) {
      s_curBright = S.bright; s_tickerT0 = now;
      if (!s_calValid) calStart(); else go(Page::Main, 1);
    }
    return 28;
  }
  // ---- касания
  int16_t x = 0, y = 0;
  const bool touched = (s_page == Page::Calib) ? false : readTouch(x, y);
  if (touched) s_lastTouch = now;
  // PIN камери: вікно відкривається з будь-якої сторінки, крім введення тексту, списку мереж і калібрування; екран прокидається
  if (g_cam.ble == BleState::WaitingPin && s_page != Page::Pin && s_page != Page::Entry && s_page != Page::Calib && s_page != Page::WifiList && !s_confirm) {
    s_pin[0] = 0; s_lastTouch = now; go(Page::Pin, 1);
  }
  else if (g_cam.ble != BleState::WaitingPin && s_page == Page::Pin) { s_pin[0] = 0; go(Page::Main, -1); }

  if (s_page == Page::Calib) calibTouch(now);
  else if (s_page == Page::Entry) {                                   // клавиатура: подсветка под пальцем, ввод при ОТПУСКАНИИ
    if (s_held != B_NONE) { if (!touched && now - s_lastTouch > 80) s_held = B_NONE; }
    else if (touched) {
      const uint16_t id = hitTest(x, y);
      if (id != s_cand) { s_cand = id; s_candSince = now; }
      else if (now - s_candSince >= 25 && id != s_stable) { s_stable = id; s_stableSince = s_lastRepeat = now; s_hi = id; }
      else if (id == B_T_BKSP && s_stable == id && now - s_stableSince > 500 && now - s_lastRepeat > 120) { s_lastRepeat = now; entryPress(B_T_BKSP); }
    } else if ((s_cand != B_NONE || s_stable != B_NONE) && now - s_lastTouch > 60) {
      const uint16_t commit = s_stable;
      s_cand = s_stable = s_hi = B_NONE;
      if (commit != B_NONE) { pressSet(commit, 1); onPress(commit); }
    }
  } else {
    // Жесты как на телефоне. Обычные кнопки и строки срабатывают при ОТПУСКАНИИ и только если палец не сдвинулся
    // (подсвечиваются сразу); сдвиг пальца прокручивает список/справку (с инерцией); свайп вправо — назад.
    // Мгновенно (при касании, с автоповтором) работают лишь «−/+», шаги фокуса, зум W/T и ползунки.
    if (touched && !s_down) {
      s_down = true; s_gx0 = x; s_gy0 = y; s_gLastY = y; s_gLastMs = now; s_moved = false; s_vel = 0; s_listTarget = -1;
      const uint16_t id = hitTest(x, y);
      s_held = id; s_pressMs = s_lastRepeat = now; s_immediate = false; s_scroll = nullptr;
      if (s_page == Page::Help && id == SL_HELP) { s_scroll = &s_helpScroll; s_scrollMax = helpMax; }
      else if (s_page == Page::WifiList && y >= NL_Y && y < 196) { s_scroll = &s_listScroll; s_scrollMax = listMax; }
      if (s_scroll) s_dragS0 = *s_scroll;
      if (id == SL_FOCUS || id == SL_BRIGHT) { s_slider = id; s_immediate = true; pressSet(id, 1); sliderDrag(id, x, y); }
      else if (id == B_L_W || id == B_L_T) { s_immediate = true; pressSet(id, 1); camSetZoomSpeed(id == B_L_W ? -0.5f : 0.5f); }
      else if (isRepeatable(id)) { s_immediate = true; pressSet(id, 1); onPress(id); }
      else if (id != B_NONE && id != SL_HELP) pressSet(id, 1);
    } else if (touched && s_down) {
      const int dx = x - s_gx0, dy = y - s_gy0;
      if (!s_moved && (abs(dx) > 9 || abs(dy) > 9) && s_slider == B_NONE) {
        s_moved = true;
        if (!s_immediate && s_held != B_NONE) pressSet(s_held, 0);          // это не нажатие, а жест
      }
      if (s_slider != B_NONE) sliderDrag(s_slider, x, y);
      else if (s_moved && s_scroll) {
        *s_scroll = constrain(s_dragS0 - dy, 0.0f, s_scrollMax());
        const uint32_t dt = now - s_gLastMs;
        if (dt > 0) { s_vel = 0.6f * s_vel + 0.4f * ((float)(s_gLastY - y) / dt); s_gLastY = y; s_gLastMs = now; }
      } else if (!s_moved && s_immediate && isRepeatable(s_held) && now - s_pressMs > 500 && now - s_lastRepeat > 140) { s_lastRepeat = now; onPress(s_held); }
    } else if (!touched && s_down && now - s_lastTouch > 70) {
      const int dx = s_gLastX - s_gx0;
      if (s_held == B_L_W || s_held == B_L_T) camSetZoomSpeed(0);
      if (s_slider == SL_BRIGHT) saveSettings();
      if (!s_immediate && !s_moved && s_held != B_NONE && s_held != SL_HELP) onPress(s_held);
      else if (s_moved && !s_scroll && s_slider == B_NONE && dx > 70 && hasBack()) onPress(B_BACK);   // свайп вправо — назад
      if (!(s_moved && s_scroll)) s_vel = 0;
      s_down = false; s_held = s_slider = B_NONE;
    }
    if (touched) s_gLastX = x;
  }
  // инерция прокрутки и плавный доезд списка
  if (!s_down && s_scroll && fabsf(s_vel) > 0.02f) {
    *s_scroll = constrain(*s_scroll + s_vel * 16.0f, 0.0f, s_scrollMax());
    s_vel *= 0.93f;
    if (*s_scroll <= 0 || *s_scroll >= s_scrollMax()) s_vel = 0;
  }
  if (s_listTarget >= 0) { s_listScroll += (s_listTarget - s_listScroll) * 0.3f; if (fabsf(s_listTarget - s_listScroll) < 0.5f) { s_listScroll = s_listTarget; s_listTarget = -1; } }

  // ---- фоновые данные
  if (s_scanning) { const int n = wifiScanResults(s_nets, MAX_NETS); if (n >= 0) { s_netCount = n; s_scanning = false; s_listScroll = 0; } }
  formatValues();
  const String* vs[4] = {&V.iso, &V.sh, &V.wb, &V.ir};
  for (int i = 0; i < 4; i++) if (*vs[i] != s_lastVal[i]) { if (s_lastVal[i].length()) s_flashT0[i] = now; s_lastVal[i] = *vs[i]; }
  const uint16_t barTarget = stateColor(g_cam.ble);
  if (barTarget != s_barTo) { s_barFrom = mix(s_barFrom, s_barTo, smooth((now - s_barT0) / 350.0f)); s_barTo = barTarget; s_barT0 = now; }

  // ---- анимации: нажатия гаснут, переключатели едут, подсветка тускнеет без касаний
  bool anim = fz::updating() || (s_msgUntil && now < s_msgUntil + 50) || (s_confirm && now - s_confirmT0 < 400) || (now - s_barT0 < 400);
  for (int i = 0; i < 16; i++) if (pressId[i]) { if (s_held != pressId[i]) pressV[i] -= 0.13f; if (pressV[i] <= 0) { pressV[i] = 0; pressId[i] = 0; } else anim = true; }
  const float tgtT[3] = {S.flip ? 1.0f : 0.0f, S.invert ? 1.0f : 0.0f, S.splash ? 1.0f : 0.0f};
  for (int i = 0; i < 3; i++) { if (fabsf(tgtT[i] - s_tgl[i]) > 0.01f) { s_tgl[i] += (tgtT[i] - s_tgl[i]) * 0.35f; anim = true; } else s_tgl[i] = tgtT[i]; }
  for (int i = 0; i < 4; i++) if (now - s_flashT0[i] < 520) anim = true;
  // Покой — редкие кадры; фоновые мелочи (пульс индикатора камеры, бегущее имя/адрес) — ≈15 кадров/с; запись — быстрые волны.
  // Что бы ни рисовалось, на экран уходят только изменившиеся плитки 32×16.
  bool ambient = false;
  if (s_slider != B_NONE || s_down || fabsf(s_vel) > 0.02f || s_listTarget >= 0) anim = true;   // жест, инерция, доезд списка
  const bool marquee = g_marquee;                    // в прошлом кадре была бегущая строка
  g_marquee = false;
  if (s_page == Page::Main) { if (g_cam.recording) anim = true; else ambient = true; }
  if ((s_page == Page::WifiList && s_scanning) || (s_page == Page::WifiStatus && N.link == WifiLink::Connecting) || s_page == Page::Calib || s_page == Page::Entry) anim = true;
  if (s_page == Page::Entry && !(s_hi != B_NONE || s_stable != B_NONE)) { anim = false; ambient = true; }

  const uint16_t dimAfter = DIM_SECS[S.dimIdx];
  const uint8_t want = (dimAfter && now - s_lastTouch > dimAfter * 1000UL && !g_cam.recording) ? (uint8_t)max(6, S.bright / 8) : S.bright;
  if (s_curBright != want) {
    const int d = (int)want - (int)s_curBright;
    s_curBright = (uint8_t)((int)s_curBright + (d > 0 ? (d < 12 ? d : 12) : (d > -6 ? d : -6)));
    ui::setBrightness(s_curBright);
    anim = true;
  }
  return (anim || marquee) ? 28 : ambient ? 66 : 120;
}

// ============================================================ публичное
void uiBegin() {
  loadSettings();
  touchSPI.begin(PIN_TOUCH_CLK, PIN_TOUCH_MISO, PIN_TOUCH_MOSI, PIN_TOUCH_CS);
  ts.begin(touchSPI);
  ts.setRotation(1);
  buildKeypad();
  buildKeys();
  calLoad();
  s_tgl[0] = S.flip; s_tgl[1] = S.invert; s_tgl[2] = S.splash;
  s_splashT0 = millis();
  if (S.splash) s_page = Page::Splash;
  else if (!s_calValid) { s_page = Page::Calib; s_calStep = 0; }
  else { s_page = Page::Main; s_curBright = 0; s_tickerT0 = millis(); }
  updateSnap();
  ui::begin(renderScene, tick, 0, S.invert, S.flip);
}
void uiLoop() {}                                    // всё делает задача движка
bool uiEnglish() { return S.lang == 1; }
void uiOtaProgress(int pct) { g_otaPct = pct; ui::requestFrame(); }

// Служебный переход (снимки экранов и показ): /api/ui?go=splash|main|menu|lens|settings|info|wifi|list
bool uiDebugGo(const String& name) {
  const uint32_t now = millis();
  if (name == "splash") { s_splashT0 = now; s_page = Page::Splash; ui::requestFrame(); return true; }
  struct { const char* n; Page p; } map[] = {{"main", Page::Main}, {"menu", Page::Menu}, {"lens", Page::Lens}, {"settings", Page::Settings}, {"help", Page::Help},
                                             {"info", Page::Info}, {"wifi", Page::WifiStatus}, {"list", Page::WifiList}};
  for (auto& m : map) if (name == m.n) { s_goTo = (int8_t)m.p; return true; }   // виконає tick: сторінку міняє лише задача екрана
  return false;
}
