#include "ui.h"
#include "config.h"
#include "motion.h"
#include "oled.h"
#include "radio.h"
#include "store.h"
#include "tmc.h"

extern uint16_t g_vinMv;
extern bool g_vinOk, g_posTrusted;
void applyCurrents();                    // FZ1.ino: ток в драйверы, когда оси стоят

enum : uint8_t { S_MAIN, S_MENU, S_EDIT, S_LIMITS, S_INFO, S_RESET };
enum : uint8_t { E_NONE, E_SHORT, E_LONG };

static uint8_t s_scr = S_MAIN, s_sel = AX_F, s_item = 0, s_top = 0, s_limAx = AX_F, s_limStep = 0, s_next = 0;
static int32_t s_limP1;
static int16_t s_old;
static bool s_dirty = false, s_redraw = true;
static PGM_P s_msg = nullptr;
static uint32_t s_msgUntil, s_detAt, s_drawAt, s_btnAt, s_probeAt;

// ---- экранный буфер: номера знаков; K — строка-полоса со значением V; H — что уже нарисовано
static uint8_t L[8][21], K[8];
static uint16_t V[8], H[8];

static void clr() { memset(L, 0, sizeof L); memset(K, 0, sizeof K); }
// Надписи — парами «українська\0English», в CP1251 (байт на букву; ключ -fexec-charset ставит build.sh). Язык — cfg.lang.
static_assert(sizeof("Ї") == 2, "build with ./build.sh: the texts must be compiled with -fexec-charset=CP1251");
#define UE(ua, en) ua "\0" en
#define TR(ua, en) PSTR(UE(ua, en))
static PGM_P tr(PGM_P p) { if (cfg.lang) while (pgm_read_byte(p++)) {} return p; }   // пара → надпись на выбранном языке
static uint8_t put(uint8_t r, uint8_t c, const char* s, bool pgm, bool inv) {        // pgm — пара из флеша, иначе строка из ОЗУ
  if (pgm) s = tr(s);
  while (c < 21) {
    const uint8_t b = pgm ? pgm_read_byte(s) : (uint8_t)*s;
    if (!b) break;
    s++;
    const uint8_t g = glyphOf(b);
    L[r][c++] = inv ? (uint8_t)(g | 0x80) : g;
  }
  return c;
}
static uint8_t glen(const char* s, bool pgm) { return (uint8_t)(pgm ? strlen_P(tr(s)) : strlen(s)); }
static void right(uint8_t r, const char* s, bool pgm, bool inv) { put(r, (uint8_t)(21 - glen(s, pgm)), s, pgm, inv); }
static void invRow(uint8_t r) { for (uint8_t c = 0; c < 21; c++) L[r][c] |= 0x80; }
static void bar(uint8_t r, uint16_t v) { K[r] = 1; V[r] = v; }
#define TXT(r, c, ua, en) put(r, c, TR(ua, en), true, false)

static uint16_t hashRow(uint8_t r) {
  uint16_t h = K[r] ? (uint16_t)(0xA5A5 ^ V[r]) : 0x1D0F;
  if (!K[r]) for (uint8_t c = 0; c < 21; c++) h = (uint16_t)((h << 5) + h + L[r][c]);
  return h;
}
static void forceRedraw() { for (uint8_t r = 0; r < 8; r++) H[r] = (uint16_t)(hashRow(r) + 1); }
static void flushOne() {                 // за проход — одна изменившаяся строка (~3 мс по I2C)
  for (uint8_t k = 0; k < 8; k++) {
    const uint8_t r = (uint8_t)((s_next + k) & 7);
    const uint16_t h = hashRow(r);
    if (h == H[r]) continue;
    if (K[r]) oledBar(r, V[r]); else oledText(r, L[r]);
    H[r] = h;
    s_next = (uint8_t)((r + 1) & 7);
    return;
  }
}

// ---- числа
static void fmtPct(char* b, uint16_t v) {          // 4250 → «42.5%»
  const uint16_t t = (uint16_t)((v + 5) / 10);
  itoa(t / 10, b, 10);
  uint8_t n = (uint8_t)strlen(b);
  b[n++] = '.'; b[n++] = (char)('0' + t % 10); b[n++] = '%'; b[n] = 0;
}
static void fmtSigned(char* b, int32_t v) { if (v >= 0) { b[0] = '+'; ltoa(v, b + 1, 10); } else ltoa(v, b, 10); }
static void fmtVolt(char* b, uint16_t mv) {        // 12100 → «12.1В»
  const uint16_t d = (uint16_t)((mv + 50) / 100);
  itoa(d / 10, b, 10);
  uint8_t n = (uint8_t)strlen(b);
  b[n++] = '.'; b[n++] = (char)('0' + d % 10); b[n++] = cfg.lang ? 'V' : 'В'; b[n] = 0;
}

// ---- тексты, на которые ссылаются указателем
static const char t_stop[] PROGMEM = UE("СТОП", "STOP");
static const char t_lockOn[] PROGMEM = UE("ПУЛЬТ ВИМКНЕНО", "REMOTE OFF");
static const char t_lockOff[] PROGMEM = UE("ПУЛЬТ УВІМКНЕНО", "REMOTE ON");
static const char t_saved[] PROGMEM = UE("МЕЖІ ЗАПИСАНО", "LIMITS SAVED");
static const char t_near[] PROGMEM = UE("ЗАНАДТО БЛИЗЬКО", "TOO CLOSE");
static const char t_reset[] PROGMEM = UE("НАЛАШТУВАННЯ СКИНУТО", "SETTINGS RESET");
static const char t_posok[] PROGMEM = UE("ПОЗИЦІЮ ПРИЙНЯТО", "POSITION ACCEPTED");
static const char t_k0[] PROGMEM = UE("ДРІБНИЙ", "FINE");
static const char t_k1[] PROGMEM = UE("СЕРЕДНІЙ", "MEDIUM");
static const char t_k2[] PROGMEM = UE("ВЕЛИКИЙ", "COARSE");
static const char* const KNOB[3] PROGMEM = {t_k0, t_k1, t_k2};
static const char t_r0[] PROGMEM = UE("1М", "1M");
static const char t_r1[] PROGMEM = UE("2М", "2M");
static const char t_r2[] PROGMEM = UE("250К", "250K");
static const char* const RATE[3] PROGMEM = {t_r0, t_r1, t_r2};
static const uint16_t KNOB_STEP[3] = {40, 160, 640};   // микрошагов на щелчок (≈0,16° / 0,6° / 2,6° кольца при 1:5,5)

static void msg(PGM_P m) { s_msg = m; s_msgUntil = millis() + 1500; s_redraw = true; }

// ---- меню
static const char m0[] PROGMEM = UE("МЕЖІ ФОКУСА", "FOCUS LIMITS");
static const char m1[] PROGMEM = UE("МЕЖІ ЗУМУ", "ZOOM LIMITS");
static const char m2[] PROGMEM = UE("ФОКУС НАПРЯМОК", "FOCUS DIRECTION");
static const char m3[] PROGMEM = UE("ЗУМ НАПРЯМОК", "ZOOM DIRECTION");
static const char m4[] PROGMEM = UE("ФОКУС ШВИДКІСТЬ", "FOCUS SPEED");
static const char m5[] PROGMEM = UE("ЗУМ ШВИДКІСТЬ", "ZOOM SPEED");
static const char m6[] PROGMEM = UE("ФОКУС СТРУМ", "FOCUS CURRENT");
static const char m7[] PROGMEM = UE("ЗУМ СТРУМ", "ZOOM CURRENT");
static const char m8[] PROGMEM = UE("РОЗГІН", "ACCELERATION");
static const char m9[] PROGMEM = UE("КРОК РУЧКИ", "KNOB STEP");
static const char m10[] PROGMEM = UE("РУЧКА НАПРЯМОК", "KNOB DIRECTION");
static const char m11[] PROGMEM = UE("РАДІО КАНАЛ", "RADIO CHANNEL");
static const char m12[] PROGMEM = UE("РАДІО ШВИДКІСТЬ", "RADIO RATE");
static const char m13[] PROGMEM = UE("ЯСКРАВІСТЬ", "BRIGHTNESS");
static const char m14[] PROGMEM = UE("ЕКРАН ПОВОРОТ", "SCREEN ROTATION");
static const char m15[] PROGMEM = UE("МОВА / LANGUAGE", "МОВА / LANGUAGE");   // одинаково на обоих языках — чтобы нашёл каждый
static const char m16[] PROGMEM = UE("ПОЗИЦІЯ ПРАВИЛЬНА", "POSITION IS CORRECT");
static const char m17[] PROGMEM = UE("ІНФО", "INFO");
static const char m18[] PROGMEM = UE("СКИНУТИ НАЛАШТУВАННЯ", "RESET SETTINGS");
static const char m19[] PROGMEM = UE("ВИХІД", "EXIT");
static const char* const MENU[] PROGMEM = {m0, m1, m2, m3, m4, m5, m6, m7, m8, m9, m10, m11, m12, m13, m14, m15, m16, m17, m18, m19};
static const uint8_t NITEMS = sizeof MENU / sizeof MENU[0];

static int16_t getVal(uint8_t it) {
  switch (it) {
    case 2: return cfg.ax[AX_F].inv;
    case 3: return cfg.ax[AX_Z].inv;
    case 4: return (int16_t)cfg.ax[AX_F].vmax;
    case 5: return (int16_t)cfg.ax[AX_Z].vmax;
    case 6: return cfg.ax[AX_F].cs;
    case 7: return cfg.ax[AX_Z].cs;
    case 8: return (int16_t)cfg.accel;
    case 9: return cfg.knob;
    case 10: return cfg.encInv;
    case 11: return cfg.ch;
    case 12: return cfg.rate;
    case 13: return cfg.contrast;
    case 14: return cfg.flip;
    case 15: return cfg.lang;
  }
  return -1;                             // пункт без значения
}
static void setVal(uint8_t it, int16_t v) {
  switch (it) {
    case 2: cfg.ax[AX_F].inv = (uint8_t)v; motionApplyDir(); break;
    case 3: cfg.ax[AX_Z].inv = (uint8_t)v; motionApplyDir(); break;
    case 4: cfg.ax[AX_F].vmax = (uint16_t)v; break;
    case 5: cfg.ax[AX_Z].vmax = (uint16_t)v; break;
    case 6: cfg.ax[AX_F].cs = (uint8_t)v; cfg.ax[AX_F].csh = (uint8_t)(v / 2); applyCurrents(); break;
    case 7: cfg.ax[AX_Z].cs = (uint8_t)v; cfg.ax[AX_Z].csh = (uint8_t)(v / 2); applyCurrents(); break;
    case 8: cfg.accel = (uint16_t)v; break;
    case 9: cfg.knob = (uint8_t)v; break;
    case 10: cfg.encInv = (uint8_t)v; break;
    case 11: cfg.ch = (uint8_t)v; radioBegin(); break;
    case 12: cfg.rate = (uint8_t)v; radioBegin(); break;
    case 13: cfg.contrast = (uint8_t)v; oledContrast((uint8_t)v); break;
    case 14: cfg.flip = (uint8_t)v; oledBegin(cfg.contrast, v); forceRedraw(); break;
    case 15: cfg.lang = (uint8_t)v; break;
  }
}
static void range(uint8_t it, int16_t& lo, int16_t& hi, int16_t& st) {
  lo = 0; hi = 1; st = 1;
  switch (it) {
    case 4: case 5: lo = 100; hi = 1500; st = 50; break;   // полных шагов/с
    case 6: case 7: hi = 15; break;                        // ток: (n+1)·31 мА
    case 8: lo = 200; hi = 5000; st = 100; break;          // полных шагов/с²
    case 9: case 12: hi = 2; break;
    case 11: hi = 125; break;
    case 13: lo = 1; hi = 10; break;
  }
}
static void fmtVal(uint8_t it, int16_t v, char* b) {
  switch (it) {
    case 2: case 3: case 10: strcpy_P(b, tr(v ? TR("ЗВОР.", "REV") : TR("ПРЯМ.", "FWD"))); return;
    case 6: case 7: itoa((v + 1) * 31, b, 10); strcat_P(b, tr(TR("МА", "MA"))); return;
    case 9: strcpy_P(b, tr((PGM_P)pgm_read_word(&KNOB[v]))); return;
    case 12: strcpy_P(b, tr((PGM_P)pgm_read_word(&RATE[v]))); return;
    case 14: strcpy_P(b, tr(v ? TR("180", "180") : TR("НІ", "NO"))); return;
    case 15: strcpy_P(b, v ? PSTR("ENG") : PSTR("УКР")); return;
  }
  itoa(v, b, 10);
}

// ---- экраны
static void statusRow(uint8_t r) {
  if (s_msg && millis() < s_msgUntil) { put(r, 0, s_msg, true, false); return; }
  if (!g_vinOk) { TXT(r, 0, "НЕМАЄ ЖИВЛЕННЯ 9-12 В", "NO 9-12 V POWER"); return; }
  if ((g_tmcOk & 3) != 3) {
    if (!(g_tmcOk & 3)) TXT(r, 0, "ДРАЙВЕРИ БЕЗ ЗВ'ЯЗКУ", "DRIVERS NOT FOUND");
    else if (!(g_tmcOk & 1)) TXT(r, 0, "ДРАЙВЕР ЗУМУ: НЕМАЄ", "NO ZOOM DRIVER");
    else TXT(r, 0, "ДРАЙВЕР ФОКУСА: НЕМАЄ", "NO FOCUS DRIVER");
    return;
  }
  if (!g_posTrusted && (cfg.ax[0].cal || cfg.ax[1].cal)) { TXT(r, 0, "ПЕРЕВІРТЕ ПОЗИЦІЮ", "CHECK POSITION"); return; }
  if (cfg.lock) { put(r, 0, t_lockOn, true, false); return; }
  const uint8_t c = TXT(r, 0, "КРОК РУЧКИ: ", "KNOB STEP: ");
  put(r, c, (PGM_P)pgm_read_word(&KNOB[cfg.knob % 3]), true, false);
}

static void axisRows(uint8_t r, uint8_t ax, PGM_P name) {
  char b[14];
  if (s_sel == ax && s_scr == S_MAIN) L[r][0] = G_CUR;
  put(r, 1, name, true, false);
  const uint16_t p = motionPos10k(ax);
  if (p != 0xFFFF) { fmtPct(b, p); bar((uint8_t)(r + 1), p); }
  else { fmtSigned(b, motionPos(ax) / USTEP); TXT(r + 1, 1, "МЕЖІ НЕ ЗАДАНО", "LIMITS NOT SET"); }
  right(r, b, false, false);
  if (motionMoving(ax)) L[r][12] = G_DOT;
}

static void drawMain() {
  char b[14];
  TXT(0, 0, "FZ-1", "FZ-1");
  if (!g_radioPresent) TXT(0, 5, "БЕЗ РАДІО", "NO RADIO");
  else put(0, 5, TR("РАДІО", "RADIO"), true, millis() - g_radioLastRx < 1000);   // инверсия — мост на связи
  if (g_vinMv < 3000) right(0, TR("USB", "USB"), true, false);
  else { fmtVolt(b, g_vinMv); right(0, b, false, false); }
  axisRows(1, AX_F, TR("ФОКУС", "FOCUS"));
  axisRows(4, AX_Z, TR("ЗУМ", "ZOOM"));
  statusRow(6);
  TXT(7, 0, "ОК-МЕНЮ  НАЗАД-СТОП", "OK-MENU  BACK-STOP");
}

static void drawMenu() {
  TXT(0, 0, "МЕНЮ", "MENU");
  invRow(0);
  if (s_item < s_top) s_top = s_item;
  if (s_item >= s_top + 7) s_top = (uint8_t)(s_item - 6);
  for (uint8_t k = 0; k < 7 && s_top + k < NITEMS; k++) {
    const uint8_t it = (uint8_t)(s_top + k), r = (uint8_t)(1 + k);
    put(r, 0, (PGM_P)pgm_read_word(&MENU[it]), true, false);
    const int16_t v = getVal(it);
    if (v >= 0) { char b[20]; fmtVal(it, v, b); right(r, b, false, s_scr == S_EDIT && it == s_item); }
    if (it == s_item && s_scr == S_MENU) invRow(r);
  }
}

static void drawLimits() {
  char b[14];
  put(0, 0, s_limAx == AX_F ? TR("МЕЖІ ФОКУСА", "FOCUS LIMITS") : TR("МЕЖІ ЗУМУ", "ZOOM LIMITS"), true, false);
  invRow(0);
  put(2, 0, s_limStep ? TR("2. ДРУГИЙ КРАЙ", "2. OTHER END") : TR("1. ОДИН КРАЙ", "1. ONE END"), true, false);
  TXT(3, 0, "ВЕДІТЬ КІЛЬЦЕ РУЧКОЮ", "TURN RING WITH KNOB");
  TXT(4, 0, "ДО КРАЮ, НЕ ВПРИТУЛ", "TO JUST BEFORE STOP");
  TXT(5, 0, "ПОЗИЦІЯ", "POSITION");
  fmtSigned(b, motionPos(s_limAx) / USTEP);
  right(5, b, false, false);
  if ((s_msg && millis() < s_msgUntil) || !motionIsReady(s_limAx)) statusRow(6);
  else TXT(6, 0, "ОК - ЗАПАМ'ЯТАТИ", "OK - SAVE");
  TXT(7, 0, "НАЗАД - СКАСУВАТИ", "BACK - CANCEL");
}

static void drawInfo() {
  char b[14];
  TXT(0, 0, "ІНФО", "INFO");
  invRow(0);
  TXT(1, 0, "ПРОШИВКА FZ-1 V", "FIRMWARE FZ-1 V");
  itoa(FZ_FW, b, 10); put(1, 15, b, false, false);
  const uint8_t c = TXT(2, 0, "ЖИВЛЕННЯ ", "POWER ");
  if (g_vinMv < 3000) put(2, c, TR("НЕМАЄ (USB)", "NONE (USB)"), true, false); else { fmtVolt(b, g_vinMv); put(2, c, b, false, false); }
  TXT(3, 0, "ДРАЙВЕР ЗУМУ:", "ZOOM DRIVER:"); right(3, (g_tmcOk & 1) ? TR("ОК", "OK") : TR("НЕМАЄ", "NONE"), true, false);
  TXT(4, 0, "ДРАЙВЕР ФОКУСА:", "FOCUS DRIVER:"); right(4, (g_tmcOk & 2) ? TR("ОК", "OK") : TR("НЕМАЄ", "NONE"), true, false);
  if (!g_radioPresent) TXT(5, 0, "РАДІО: НЕМАЄ МОДУЛЯ", "RADIO: NO MODULE");
  else {
    uint8_t k = TXT(5, 0, "РАДІО К", "RADIO CH");
    itoa(cfg.ch, b, 10); k = put(5, k, b, false, false);
    put(5, (uint8_t)(k + 1), (PGM_P)pgm_read_word(&RATE[cfg.rate % 3]), true, false);
  }
  TXT(6, 0, "АДР", "ADR");
  for (uint8_t i = 0; i < 5; i++) {
    static const char HX[] PROGMEM = "0123456789ABCDEF";
    L[6][4 + i * 2] = glyphOf((uint8_t)pgm_read_byte(&HX[cfg.addr[i] >> 4]));
    L[6][5 + i * 2] = glyphOf((uint8_t)pgm_read_byte(&HX[cfg.addr[i] & 15]));
  }
  const uint8_t k = TXT(7, 0, "ПАКЕТІВ ", "PACKETS ");
  ultoa(g_radioRx, b, 10); put(7, k, b, false, false);
  if (g_radioProto) { b[0] = 'V'; b[1] = (char)('0' + g_radioProto); b[2] = 0; right(7, b, false, false); }
}

static void drawReset() {
  TXT(0, 0, "СКИНУТИ НАЛАШТУВАННЯ", "RESET SETTINGS");
  invRow(0);
  TXT(2, 0, "УСІ НАЛАШТУВАННЯ", "ALL SETTINGS");
  TXT(3, 0, "ТА МЕЖІ КІЛЕЦЬ", "AND RING LIMITS");
  TXT(4, 0, "БУДЕ СКИНУТО", "WILL BE RESET");
  TXT(6, 0, "ОК - СКИНУТИ", "OK - RESET");
  TXT(7, 0, "НАЗАД - СКАСУВАТИ", "BACK - CANCEL");
}

static void draw() {
  clr();
  switch (s_scr) {
    case S_MAIN: drawMain(); break;
    case S_MENU: case S_EDIT: drawMenu(); break;
    case S_LIMITS: drawLimits(); break;
    case S_INFO: drawInfo(); break;
    case S_RESET: drawReset(); break;
  }
}

// ---- кнопки: 0 — ручка, 1 — ОК, 2 — НАЗАД
struct Btn { bool st, longSent; uint8_t ev; uint32_t t; };
static Btn s_b[3];
static bool rawBtn(uint8_t i) {
  if (i == 0) return digitalRead(P_ENC_SW) == LOW;
  if (i == 2) return digitalRead(P_BACK) == LOW;
  return analogRead(P_OK) < 1600;        // A7 — только аналоговый; 12 бит, отпущена ≈ 4095
}
static void scanButtons() {
  const uint32_t now = millis();
  for (uint8_t i = 0; i < 3; i++) {
    Btn& b = s_b[i];
    const bool p = rawBtn(i);
    if (p != b.st) {
      if (now - b.t >= 25) {             // дребезг
        b.st = p; b.t = now;
        if (p) b.longSent = false; else if (!b.longSent) b.ev = E_SHORT;
      }
    } else if (p && !b.longSent && now - b.t >= 700) { b.longSent = true; b.ev = E_LONG; }
  }
}
static uint8_t takeBtn(uint8_t i) { const uint8_t e = s_b[i].ev; s_b[i].ev = E_NONE; return e; }

static void leaveMenu() {
  s_scr = S_MAIN;
  if (s_dirty) { storeSave(); s_dirty = false; }
}

static void enterItem() {
  switch (s_item) {
    case 0: case 1:
      s_limAx = s_item == 0 ? AX_F : AX_Z; s_limStep = 0;
      motionFree(s_limAx, true);
      s_scr = S_LIMITS;
      return;
    case 16: g_posTrusted = true; msg(t_posok); leaveMenu(); return;
    case 17: s_scr = S_INFO; return;
    case 18: s_scr = S_RESET; return;
    case 19: leaveMenu(); return;
  }
  if (getVal(s_item) >= 0) { s_old = getVal(s_item); s_scr = S_EDIT; }
}

static void finishLimits(bool ok) {
  if (ok) {
    const int32_t p2 = motionPos(s_limAx);
    if (labs(p2 - s_limP1) < 200) { msg(t_near); return; }   // остаёмся на экране: второй край — дальше
    AxisCfg& c = cfg.ax[s_limAx];
    c.lo = min(s_limP1, p2); c.hi = max(s_limP1, p2); c.cal = 1;
    g_posTrusted = true;
    storeSave();
    msg(t_saved);
  }
  motionStop(s_limAx);
  motionFree(s_limAx, false);
  s_scr = S_MENU;
}

static void onInput(int16_t det, uint8_t eE, uint8_t eO, uint8_t eB) {
  const uint32_t now = millis();
  switch (s_scr) {
    case S_MAIN:
      if (det) {
        const uint8_t m = now - s_detAt < 30 ? 4 : now - s_detAt < 70 ? 2 : 1;   // быстро крутят — крупнее
        s_detAt = now;
        motionJog(s_sel, (int32_t)det * KNOB_STEP[cfg.knob % 3] * m);
      }
      if (eE == E_SHORT) s_sel ^= 1;
      if (eE == E_LONG) { cfg.knob = (uint8_t)((cfg.knob + 1) % 3); storeSave(); }
      if (eO == E_SHORT) { s_scr = S_MENU; s_item = 0; s_top = 0; }
      if (eB == E_SHORT) { motionStop(AX_Z); motionStop(AX_F); msg(t_stop); }
      if (eB == E_LONG) { cfg.lock ^= 1; storeSave(); msg(cfg.lock ? t_lockOn : t_lockOff); }
      break;
    case S_MENU:
      if (det) s_item = (uint8_t)constrain((int16_t)s_item + det, 0, NITEMS - 1);
      if (eO == E_SHORT || eE == E_SHORT) enterItem();
      if (eB == E_SHORT) leaveMenu();
      break;
    case S_EDIT: {
      if (det) {
        int16_t lo, hi, st;
        range(s_item, lo, hi, st);
        setVal(s_item, (int16_t)constrain(getVal(s_item) + det * st, lo, hi));
      }
      if (eO == E_SHORT || eE == E_SHORT) { if (getVal(s_item) != s_old) s_dirty = true; s_scr = S_MENU; }
      if (eB == E_SHORT) { if (getVal(s_item) != s_old) setVal(s_item, s_old); s_scr = S_MENU; }
      break;
    }
    case S_LIMITS:
      if (det) motionJog(s_limAx, (int32_t)det * KNOB_STEP[cfg.knob % 3]);
      if (eO == E_SHORT || eE == E_SHORT) {
        if (s_limStep == 0) { s_limP1 = motionPos(s_limAx); s_limStep = 1; }
        else finishLimits(true);
      }
      if (eB == E_SHORT) finishLimits(false);
      break;
    case S_INFO:
      if (eO == E_SHORT || eB == E_SHORT || eE == E_SHORT) s_scr = S_MENU;
      break;
    case S_RESET:
      if (eO == E_SHORT) {
        const int32_t z = motionPos(AX_Z), f = motionPos(AX_F);
        storeDefaults();
        cfg.pos[AX_Z] = z; cfg.pos[AX_F] = f;
        storeSave();
        s_dirty = false;
        motionApplyDir(); applyCurrents(); radioBegin(); oledBegin(cfg.contrast, cfg.flip); forceRedraw();
        msg(t_reset);
        s_scr = S_MAIN;
      }
      if (eB == E_SHORT) s_scr = S_MENU;
      break;
  }
}

void uiBegin() {
  pinMode(P_ENC_SW, INPUT_PULLUP);
  pinMode(P_BACK, INPUT_PULLUP);
  pinMode(P_OK, INPUT);
  oledBegin(cfg.contrast, cfg.flip);
  clr();
  TXT(2, 4, "FZ-1  ФОКУС", "FZ-1  FOCUS");
  TXT(3, 4, "     ТА ЗУМ", "      & ZOOM");
  TXT(5, 4, "ПРОШИВКА 2", "FIRMWARE 2");
  for (uint8_t r = 0; r < 8; r++) { oledText(r, L[r]); H[r] = hashRow(r); }
  s_drawAt = millis() + 700;             // заставка ~0,7 с
}

void uiTick() {
  const uint32_t now = millis();
  if (now - s_btnAt >= 5) { s_btnAt = now; scanButtons(); }
  int16_t det = encTake();
  if (cfg.encInv) det = (int16_t)-det;
  const uint8_t eE = takeBtn(0), eO = takeBtn(1), eB = takeBtn(2);
  if (det || eE || eO || eB) { onInput(det, eE, eO, eB); s_redraw = true; }
  if (!oledOk()) {                       // экрана нет — пробовать раз в 2 с
    if (now - s_probeAt > 2000) { s_probeAt = now; if (oledBegin(cfg.contrast, cfg.flip)) forceRedraw(); }
    return;
  }
  if ((int32_t)(now - s_drawAt) < 0) return;   // заставка
  if (s_redraw || now - s_drawAt >= 100) { s_drawAt = now; s_redraw = false; draw(); }
  flushOne();
}
