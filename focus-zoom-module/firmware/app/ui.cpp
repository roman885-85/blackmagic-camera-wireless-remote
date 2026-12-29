// FZ-1 — екран SH1106 128×64 (21 × 8 знаків), меню, ручка й кнопки. Знаки, рядки й обмін з екраном — у резиденті.
#include "app.h"
#include "pic.h"
#include <stddef.h>
#include <stdlib.h>

enum : uint8_t { S_SPLASH, S_MAIN, S_MENU, S_EDIT, S_LIMITS, S_INFO, S_RESET };
enum : uint8_t { E_NONE, E_SHORT, E_LONG };
enum : uint8_t { G_CUR = 85, G_DOT = 87 };                // ► і ●

bool g_oled = false;
static uint8_t s_scr = S_SPLASH, s_sel = AX_F, s_item = 0, s_top = 0, s_limAx = AX_F, s_next = 0;
static bool s_second = false, s_redraw = true, s_fresh = false;
static int32_t s_limP1;
static int16_t s_old;
static uint16_t s_detAt, s_drawAt, s_btnAt, s_probeAt, s_t0, s_msgAt;

// ---- написи: пари «українська\0English\0» у CP1251, байт на букву (ключ ставить build.sh); мова — cfg.lang
static_assert(sizeof("Ї") == 2, "build with ./build.sh: the texts must be compiled with -fexec-charset=CP1251");
#define UE(ua, en) ua "\0" en "\0"
#define TR(ua, en) PSTR(UE(ua, en))
static Txt skip(Txt p) { while (pgm_read_byte(p++)) {} return p; }
static Txt nth(Txt p, uint8_t n) { n *= 2; while (n--) p = skip(p); return p; }   // n-та пара списку
static Txt s_msg = nullptr;
static void msg(Txt m) { s_msg = m; s_msgAt = now16(); }

static const char KNOB[] PROGMEM = UE("ДРІБНИЙ", "FINE") UE("СЕРЕДНІЙ", "MEDIUM") UE("ВЕЛИКИЙ", "COARSE");
static const uint16_t KNOB_STEP[3] PROGMEM = {40, 160, 640};   // мікрокроків на клацання: ≈0,16° / 0,6° / 2,6° кільця (1:5,5)
static const char RATE[] PROGMEM = UE("1М", "1M") UE("2М", "2M") UE("250К", "250K");
static const char MODE[] PROGMEM = UE("ФОКУС+ЗУМ", "FOCUS+ZOOM") UE("ФОКУС", "FOCUS") UE("ЗУМ", "ZOOM");
static const char LOCK[] PROGMEM = UE("ПУЛЬТ УВІМКНЕНО", "REMOTE ON") UE("ПУЛЬТ ВИМКНЕНО", "REMOTE OFF");
static const char MENU[] PROGMEM =                         // порядок — як в enum I_… (app.h)
  UE("МЕЖІ ФОКУСА", "FOCUS LIMITS") UE("МЕЖІ ЗУМУ", "ZOOM LIMITS") UE("РЕЖИМ", "MODE")
  UE("ФОКУС ШВИДКІСТЬ", "FOCUS SPEED") UE("ЗУМ ШВИДКІСТЬ", "ZOOM SPEED")
  UE("ФОКУС ПЛАВНІСТЬ", "FOCUS SMOOTHNESS") UE("ЗУМ ПЛАВНІСТЬ", "ZOOM SMOOTHNESS") UE("РОЗГІН", "ACCELERATION")
  UE("ФОКУС РЕВЕРС", "FOCUS REVERSE") UE("ЗУМ РЕВЕРС", "ZOOM REVERSE")
  UE("ФОКУС СТРУМ", "FOCUS CURRENT") UE("ЗУМ СТРУМ", "ZOOM CURRENT") UE("КРОК РУЧКИ", "KNOB STEP") UE("РУЧКА НАПРЯМОК", "KNOB DIRECTION")
  UE("РАДІО КАНАЛ", "RADIO CHANNEL") UE("РАДІО ШВИДКІСТЬ", "RADIO RATE") UE("ЯСКРАВІСТЬ", "BRIGHTNESS")
  UE("ЕКРАН ПОВОРОТ", "SCREEN ROTATION") UE("МОВА / LANGUAGE", "МОВА / LANGUAGE")   // однаково обома мовами — щоб знайшов кожен
  UE("ПОЗИЦІЯ ПРАВИЛЬНА", "POSITION IS CORRECT") UE("ІНФО", "INFO") UE("СКИНУТИ НАЛАШТУВАННЯ", "RESET SETTINGS") UE("ВИХІД", "EXIT");

// ---- екранний буфер: L — номери знаків (біт 7 — інверсія), K — вид рядка, V — його число, H — що вже на екрані
enum : uint8_t { R_TEXT, R_BAR, R_BIG, R_LOW };           // R_BIG — знаки вдвічі більші на два рядки: V — стовпець, B — скільки
static uint8_t L[8][21], K[8], B;
static uint16_t V[8], H[8];
static uint8_t s_bigAt = 0;                               // рядки, де зараз великі знаки

static void clr() { memset(L, 0, sizeof L); memset(K, 0, sizeof K); memset(V, 0, sizeof V); }
static uint8_t put(uint8_t r, uint8_t c, const char* s, bool pgm, uint8_t inv) {   // pgm — пара з флеша, інакше рядок з ОЗП
  if (pgm && cfg.lang) s = skip(s);
  while (c < 21) {
    const uint8_t b = pgm ? pgm_read_byte(s) : (uint8_t)*s;
    if (!b) break;
    s++;
    L[r][c++] = r_glyph(b) | inv;
  }
  return c;
}
static uint8_t txt(uint8_t r, uint8_t c, Txt s) { return put(r, c, s, true, 0); }
static uint8_t str(uint8_t r, uint8_t c, const char* s) { return put(r, c, s, false, 0); }
static void right(uint8_t r, const char* s, bool pgm, uint8_t inv) {
  uint8_t n = 0;
  if (pgm) { if (cfg.lang) s = skip(s); n = (uint8_t)strlen_P(s); } else n = (uint8_t)strlen(s);
  if (pgm && cfg.lang) { uint8_t c = (uint8_t)(21 - n); char b; while ((b = (char)pgm_read_byte(s++))) L[r][c++] = r_glyph((uint8_t)b) | inv; }
  else put(r, (uint8_t)(21 - n), s, pgm, inv);
}
static void inv(uint8_t r) { for (uint8_t c = 0; c < 21; c++) L[r][c] |= 0x80; }
static void title(Txt s) { txt(0, 0, s); inv(0); }
static void bar(uint8_t r, uint16_t v) { K[r] = R_BAR; V[r] = v == 0xFFFF ? 255 : (uint16_t)((v * 5UL + 205) / 410); }   // 0..10000 → 0..122
static void big(uint8_t r, uint8_t col, const char* s) {
  B = str(r, 0, s);
  K[r] = R_BIG; K[r + 1] = R_LOW;
  V[r] = col ? col : (uint8_t)(64 - B * 6);               // 0 — посередині
}

static uint16_t hashRow(uint8_t r) {
  uint16_t h = (uint16_t)(0x1D0F + K[r] * 257 + V[r]);
  for (uint8_t c = 0; c < 21; c++) h = (uint16_t)((h << 5) + h + L[r][c]);
  return h;
}
static void forceRedraw() { for (uint8_t r = 0; r < 8; r++) H[r] = (uint16_t)(hashRow(r) + 1); s_bigAt = 0; }

// ---- заставка: зубчасте кільце (дзеркалиться з чверті) і діафрагма, що відкривається (tools/splash.py)
static int16_t s_ia, s_c0, s_s0, s_c1, s_s1;
static uint8_t s_fr = 255, s_pg = 8;                      // кадр; наступна сторінка малюнка
static bool cut(int16_t u, int16_t t) { if (u < 0) { u = -u; t = -t; } u -= s_ia; return t > 0 && u < IRIS_EDGE && u > -IRIS_EDGE; }
static void picPage(uint8_t pg) {
  uint8_t b[64];
  const uint8_t q = pg > 3 ? 7 - pg : pg;
  for (uint8_t i = 0; i < 32; i++) {
    uint8_t v = pgm_read_byte(&RING[q * 32 + i]);
    if (pg > 3) { uint8_t w = 0; for (uint8_t k = 0; k < 8; k++) { w = (uint8_t)(w << 1 | (v & 1)); v >>= 1; } v = w; }
    b[i] = b[63 - i] = v;
  }
  for (uint8_t c = 13; c < 51; c++) {
    const int8_t x = (int8_t)(2 * c - 63);
    int8_t y = (int8_t)(16 * pg - 63);
    int16_t u0 = s_c0 * x + s_s0 * y, u1 = s_c1 * x + s_s1 * y;
    uint8_t m = 0;
    for (uint8_t k = 0; k < 8; k++, y += 2, u0 += 2 * s_s0, u1 += 2 * s_s1) {
      m >>= 1;
      if (x * x + y * y > 38 * 38) continue;
      const int16_t u2 = u1 - u0;
      if (abs(u0) < s_ia && abs(u1) < s_ia && abs(u2) < s_ia) continue;
      if (!cut(u0, u1 + u2) && !cut(u1, u2 - u0) && !cut(u2, -u0 - u1)) m |= 0x80;
    }
    b[c] |= m;
  }
  g_oled = r_oled_img(pg, 0, b, 64);
}
static void frame(uint8_t k) {
  const int8_t* p = IRIS[k];
  s_ia = (int16_t)(uint8_t)pgm_read_byte(p) * 8;
  s_c0 = (int8_t)pgm_read_byte(p + 1); s_s0 = (int8_t)pgm_read_byte(p + 2);
  s_c1 = (int8_t)pgm_read_byte(p + 3); s_s1 = (int8_t)pgm_read_byte(p + 4);
  s_fr = k; s_pg = 1;                                     // діафрагма — на сторінках 1–6
}

static void flushOne() {                                  // за прохід — один змінений рядок (≈4 мс) або сторінка малюнка
  for (uint8_t k = 0; k < 8; k++) {
    const uint8_t r = (uint8_t)((s_next + k) & 7), bit = (uint8_t)(1 << r);
    if (K[r] == R_LOW) continue;
    const uint16_t h = hashRow(r);
    if (h == H[r]) continue;
    H[r] = h;
    s_next = (uint8_t)((r + 1) & 7);
    if (K[r] == R_BIG) {
      if (!(s_bigAt & bit)) { g_oled = r_oled_row(r, L[r + 1]) && r_oled_row((uint8_t)(r + 1), L[r + 1]); H[r + 1] = 0; }   // L[r + 1] — порожній
      s_bigAt |= bit;
      if (g_oled) g_oled = r_oled_big(r, (uint8_t)V[r], L[r], B);
    } else {
      s_bigAt &= (uint8_t)~(bit | (bit >> 1));
      g_oled = K[r] == R_BAR ? r_oled_bar(r, (uint8_t)V[r]) : r_oled_row(r, L[r]);
    }
    if (s_scr == S_SPLASH) { picPage(r); if (K[r] == R_BIG) picPage((uint8_t)(r + 1)); }   // рядок затер малюнок
    return;
  }
  if (s_scr != S_SPLASH) return;
  if (s_pg < 7) { picPage(s_pg++); return; }
  const uint8_t k = (uint8_t)((uint16_t)(now16() - s_t0) / 45);
  if (s_fr < IRIS_FRAMES - 1 && k > s_fr) frame((uint8_t)(s_fr + 1));
}

// ---- числа
char* dec(char* b, int32_t v) {
  char t[11];
  uint8_t n = 0;
  if (v < 0) { *b++ = '-'; v = -v; }
  uint32_t u = (uint32_t)v;
  do { t[n++] = (char)('0' + u % 10); u /= 10; } while (u);
  while (n) *b++ = t[--n];
  *b = 0;
  return b;
}
static char* tenths(char* b, uint16_t v) { b = dec(b, v / 10); *b++ = '.'; *b++ = (char)('0' + v % 10); *b = 0; return b; }
static void fmtPos(char* b, uint8_t ax) {                 // «42.5%» між межами; без меж — «+1234» повних кроків
  const uint16_t p = motionPos10k(ax);
  if (p != 0xFFFF) { b = tenths(b, (uint16_t)((p + 5) / 10)); *b++ = '%'; *b = 0; return; }
  const int32_t s = motionPos(ax) / USTEP;
  if (s >= 0) *b++ = '+';
  dec(b, s);
}
static void fmtVolt(char* b) { b = tenths(b, (uint16_t)((g_mv + 50) / 100)); *b++ = cfg.lang ? 'V' : 'В'; *b = 0; }

// ---- налаштування: пункт меню → поле Cfg. Число = поле / unit; межі — у цих одиницях; плавність зберігається як + 1 (0 — не задано)
struct Fld { uint8_t off, unit, lo, hi; };
#define AXF(n, f) (uint8_t)(offsetof(Cfg, ax) + (n) * sizeof(AxisCfg) + offsetof(AxisCfg, f))
static const Fld FLD[] PROGMEM = {
  {offsetof(Cfg, mode), 1, 0, 2},                         // 1 — лише фокус, 2 — лише зум
  {AXF(AX_F, vmax), 50, 2, 30}, {AXF(AX_Z, vmax), 50, 2, 30},   // повних кроків/с: 100–1500
  {AXF(AX_F, sm), 1, 0, 10}, {AXF(AX_Z, sm), 1, 0, 10},
  {offsetof(Cfg, accel), 100, 2, 50},                     // повних кроків/с²: 200–5000
  {AXF(AX_F, inv), 1, 0, 1}, {AXF(AX_Z, inv), 1, 0, 1},
  {AXF(AX_F, cs), 1, 0, 15}, {AXF(AX_Z, cs), 1, 0, 15},   // струм (n + 1) · 31 мА
  {offsetof(Cfg, knob), 1, 0, 2}, {offsetof(Cfg, encInv), 1, 0, 1},
  {offsetof(Cfg, ch), 1, 0, 125}, {offsetof(Cfg, rate), 1, 0, 2},
  {offsetof(Cfg, contrast), 1, 1, 10}, {offsetof(Cfg, flip), 1, 0, 1}, {offsetof(Cfg, lang), 1, 0, 1},
};
static_assert(sizeof FLD / sizeof FLD[0] == I_LANG - I_MODE + 1, "FLD: one row per item with a value");
static Fld fld(uint8_t it) { Fld f; memcpy_P(&f, &FLD[it - I_MODE], sizeof f); return f; }
static bool isSm(uint8_t it) { return it == I_SM_F || it == I_SM_Z; }

int16_t getVal(uint8_t it) {                              // −1 — пункт без значення
  if (it < I_MODE || it > I_LANG) return -1;
  const Fld f = fld(it);
  const uint8_t* p = (const uint8_t*)&cfg + f.off;
  if (isSm(it)) return *p ? *p - 1 : 3;
  return f.unit > 1 ? (int16_t)*(const uint16_t*)p : *p;
}
void rangeOf(uint8_t it, int16_t& lo, int16_t& hi, int16_t& st) { const Fld f = fld(it); lo = f.lo * f.unit; hi = f.hi * f.unit; st = f.unit; }
static void store(uint8_t it, int16_t v) {
  const Fld f = fld(it);
  uint8_t* p = (uint8_t*)&cfg + f.off;
  if (f.unit > 1) *(uint16_t*)p = (uint16_t)v; else *p = (uint8_t)(isSm(it) ? v + 1 : v);
}
void uiClamp() {
  for (uint8_t it = I_MODE; it <= I_LANG; it++) {
    int16_t lo, hi, st;
    rangeOf(it, lo, hi, st);
    const int16_t v = getVal(it);
    if (v < lo) store(it, lo); else if (v > hi) store(it, hi);
  }
}
static void pickAxis() { if (!axOn(s_sel)) s_sel ^= 1; }
static void contrast() { r_oled_cmd(0x81, cfg.contrast >= 10 ? 255 : (uint8_t)(cfg.contrast * 25 + 5)); }
static void screenOn() { g_oled = r_oled_begin(&cfg); if (g_oled) forceRedraw(); }

void setVal(uint8_t it, int16_t v) {
  store(it, v);
  switch (it) {
    case I_MODE: motionStop(AX_Z); motionStop(AX_F); driversReset(); pickAxis(); break;
    case I_INV_F: case I_INV_Z: motionStop(it == I_INV_F ? AX_F : AX_Z); break;   // стане — motionFlip
    case I_CS_F: case I_CS_Z: cfg.ax[it == I_CS_F ? AX_F : AX_Z].csh = (uint8_t)(v / 2); applyCurrents(); break;
    case I_CH: case I_RATE: radioBegin(); break;
    case I_CONTRAST: contrast(); break;
    case I_FLIP: screenOn(); break;
  }
  s_redraw = true;
}
static void fmtVal(uint8_t it, int16_t v, char* b) {
  Txt p = nullptr;
  switch (it) {
    case I_MODE: p = nth(MODE, (uint8_t)v); break;
    case I_INV_F: case I_INV_Z: p = nth(PSTR(UE("НІ", "NO") UE("ТАК", "YES")), (uint8_t)v); break;
    case I_ENC: p = nth(PSTR(UE("ПРЯМ.", "FWD") UE("ЗВОР.", "REV")), (uint8_t)v); break;
    case I_KNOB: p = nth(KNOB, (uint8_t)v); break;
    case I_RATE: p = nth(RATE, (uint8_t)v); break;
    case I_FLIP: p = nth(PSTR(UE("НІ", "NO") UE("180", "180")), (uint8_t)v); break;
    case I_LANG: p = TR("УКР", "ENG"); break;
    case I_CS_F: case I_CS_Z: b = dec(b, (v + 1) * 31); p = TR("МА", "MA"); break;
    default: dec(b, v); return;
  }
  strcpy_P(b, cfg.lang ? skip(p) : p);
}
// Пункти вимкненої осі сховані.
#define BIT(i) (1u << (i))
static bool vis(uint8_t it) {
  if (it > 15 || !cfg.mode) return true;
  const uint16_t off = cfg.mode == 1 ? BIT(I_LIM_Z) | BIT(I_VMAX_Z) | BIT(I_SM_Z) | BIT(I_INV_Z) | BIT(I_CS_Z)
                                     : BIT(I_LIM_F) | BIT(I_VMAX_F) | BIT(I_SM_F) | BIT(I_INV_F) | BIT(I_CS_F);
  return !(off >> it & 1);
}

// ---- екрани
static uint8_t need() { return (uint8_t)((axOn(AX_Z) ? 1 : 0) | (axOn(AX_F) ? 2 : 0)); }
static void statusRow(uint8_t r) {
  Txt p;
  const uint8_t bad = need() & (uint8_t)~g_tmcOk;
  if (s_msg) p = s_msg;
  else if (!g_vinOk) p = TR("НЕМАЄ ЖИВЛЕННЯ 9-12 В", "NO 9-12 V POWER");
  else if (bad == 3) p = TR("ДРАЙВЕРИ БЕЗ ЗВ'ЯЗКУ", "DRIVERS NOT FOUND");
  else if (bad == 1) p = TR("ДРАЙВЕР ЗУМУ: НЕМАЄ", "NO ZOOM DRIVER");
  else if (bad) p = TR("ДРАЙВЕР ФОКУСА: НЕМАЄ", "NO FOCUS DRIVER");
  else if (!g_trust && (cfg.ax[0].cal || cfg.ax[1].cal)) p = TR("ПЕРЕВІРТЕ ПОЗИЦІЮ", "CHECK POSITION");
  else if (cfg.lock) p = nth(LOCK, 1);
  else { txt(r, txt(r, 0, TR("КРОК РУЧКИ: ", "KNOB STEP: ")), nth(KNOB, cfg.knob)); return; }
  txt(r, 0, p);
}
static const char NOLIM[] PROGMEM = UE("МЕЖІ НЕ ЗАДАНО", "LIMITS NOT SET");

static void drawMain() {
  char b[14];
  txt(0, 0, TR("FZ-1", "FZ-1"));
  txt(0, 5, !g_radio ? TR("БЕЗ РАДІО", "NO RADIO") : g_link ? TR("МІСТ ОК", "BRIDGE OK") : TR("БЕЗ МОСТУ", "NO BRIDGE"));
  if (g_mv < 3000) right(0, TR("USB", "USB"), true, 0); else { fmtVolt(b); right(0, b, false, 0); }
  uint8_t r = 1;
  for (uint8_t i = 2; i--;) {                             // фокус, потім зум
    if (!axOn(i)) continue;
    fmtPos(b, i);
    if (!cfg.mode && s_sel == i) L[r][0] = G_CUR;
    txt(r, 1, nth(MODE, i == AX_F ? 1 : 2));
    if (motionMoving(i)) L[r][12] = G_DOT;
    if (cfg.mode) { big(2, 0, b); r = 3; } else right(r, b, false, 0);    // одна вісь — число велике
    r++;
    if (cfg.ax[i].cal) bar(r, motionPos10k(i)); else txt(r, 1, NOLIM);
    r += 2;
  }
  statusRow(6);
  txt(7, 0, TR("ОК-МЕНЮ  НАЗАД-СТОП", "OK-MENU  BACK-STOP"));
}

static void drawMenu() {
  title(TR("МЕНЮ", "MENU"));
  uint8_t at = 0, n = 0;                                  // місце курсора серед видимих пунктів
  for (uint8_t i = 0; i < NITEMS; i++) if (vis(i)) { if (i == s_item) at = n; n++; }
  char b[20];
  char* e = dec(b, at + 1);
  *e++ = '/'; dec(e, n);
  right(0, b, false, 0x80);
  if (at < s_top) s_top = at;
  if (at >= s_top + 7) s_top = (uint8_t)(at - 6);
  n = 0;
  for (uint8_t i = 0; i < NITEMS; i++) {
    if (!vis(i)) continue;
    const uint8_t r = (uint8_t)(1 + n++ - s_top);
    if (r < 1 || r > 7) continue;
    txt(r, 0, nth(MENU, i));
    const int16_t v = getVal(i);
    if (v >= 0) { fmtVal(i, v, b); right(r, b, false, s_scr == S_EDIT && i == s_item ? 0x80 : 0); }
    if (i == s_item && s_scr == S_MENU) inv(r);
  }
}

static void drawLimits() {
  char b[14];
  title(nth(MENU, s_limAx == AX_F ? I_LIM_F : I_LIM_Z));
  txt(2, 0, nth(PSTR(UE("1. ОДИН КРАЙ", "1. ONE END") UE("2. ДРУГИЙ КРАЙ", "2. OTHER END")), s_second));
  txt(3, 0, TR("ВЕДІТЬ КІЛЬЦЕ РУЧКОЮ", "TURN RING WITH KNOB"));
  txt(4, 0, TR("ДО КРАЮ, НЕ ВПРИТУЛ", "TO JUST BEFORE STOP"));
  txt(5, 0, TR("ПОЗИЦІЯ", "POSITION"));
  const int32_t s = motionPos(s_limAx) / USTEP;
  b[0] = '+'; dec(s < 0 ? b : b + 1, s);
  right(5, b, false, 0);
  if (s_msg || !motionIsReady(s_limAx)) statusRow(6); else txt(6, 0, TR("ОК - ЗАПАМ'ЯТАТИ", "OK - SAVE"));
  txt(7, 0, TR("НАЗАД - СКАСУВАТИ", "BACK - CANCEL"));
}

static void drawInfo() {
  char b[14];
  title(nth(MENU, I_INFO));
  txt(1, 0, TR("ПРОШИВКА", "FIRMWARE"));
  strcpy_P(b, (const char*)(APP_BASE + 12)); right(1, b, false, 0);
  uint8_t c = txt(2, 0, TR("ЖИВЛЕННЯ ", "POWER "));
  if (g_mv < 3000) txt(2, c, TR("НЕМАЄ (USB)", "NONE (USB)")); else { fmtVolt(b); str(2, c, b); }
  for (uint8_t i = 0; i < 2; i++) {
    txt((uint8_t)(3 + i), 0, nth(PSTR(UE("ДРАЙВЕР ЗУМУ:", "ZOOM DRIVER:") UE("ДРАЙВЕР ФОКУСА:", "FOCUS DRIVER:")), i));
    right((uint8_t)(3 + i), nth(PSTR(UE("НЕМАЄ", "NONE") UE("ОК", "OK") UE("ВИМК.", "OFF")), !axOn(i) ? 2 : g_tmcOk >> i & 1), true, 0);
  }
  if (!g_radio) txt(5, 0, TR("РАДІО: НЕМАЄ МОДУЛЯ", "RADIO: NO MODULE"));
  else {
    c = txt(5, 0, TR("РАДІО К", "RADIO CH"));
    dec(b, cfg.ch);
    c = str(5, c, b);
    txt(5, (uint8_t)(c + 1), nth(RATE, cfg.rate));
  }
  txt(6, 0, TR("АДР", "ADR"));
  for (uint8_t i = 0; i < 10; i++) {
    const uint8_t d = i & 1 ? cfg.addr[i >> 1] & 15 : cfg.addr[i >> 1] >> 4;
    L[6][4 + i] = r_glyph((uint8_t)(d < 10 ? '0' + d : 'A' - 10 + d));
  }
  c = txt(7, 0, TR("ПАКЕТІВ ", "PACKETS "));
  dec(b, (int32_t)g_rxN); str(7, c, b);
  if (g_rxProto) { b[0] = 'V'; b[1] = (char)('0' + g_rxProto); b[2] = 0; right(7, b, false, 0); }
}

static void drawReset() {
  title(nth(MENU, I_RESET));
  txt(2, 0, TR("УСІ НАЛАШТУВАННЯ", "ALL SETTINGS"));
  txt(3, 0, TR("ТА МЕЖІ КІЛЕЦЬ", "AND RING LIMITS"));
  txt(4, 0, TR("БУДЕ СКИНУТО", "WILL BE RESET"));
  txt(6, 0, TR("ОК - СКИНУТИ", "OK - RESET"));
  txt(7, 0, TR("НАЗАД - СКАСУВАТИ", "BACK - CANCEL"));
}

static void drawSplash() {                                // праворуч від малюнка: 10 знаків
  big(1, 72, "FZ-1");
  char b[14] = "V";
  strcpy_P(b + 1, (const char*)(APP_BASE + 12));
  if (s_fresh) { put(3, 11, TR(" ОНОВЛЕНО ", " UPDATED  "), true, 0x80); }
  str(4, 12, b);
  if (g_vinOk) { if (!(need() & (uint8_t)~g_tmcOk)) txt(5, 11, TR("МОТОРИ ОК", "MOTORS OK")); }
  else if (past(s_t0, 300)) txt(5, 11, TR("БЕЗ 12 В", "NO 12 V"));
  txt(6, 11, !g_radio ? TR("БЕЗ РАДІО", "NO RADIO") : g_link ? TR("МІСТ ОК", "BRIDGE OK") : TR("РАДІО ОК", "RADIO OK"));
  txt(7, 11, nth(MODE, cfg.mode));
}

static void draw() {
  clr();
  switch (s_scr) {
    case S_SPLASH: drawSplash(); break;
    case S_MAIN: drawMain(); break;
    case S_MENU: case S_EDIT: drawMenu(); break;
    case S_LIMITS: drawLimits(); break;
    case S_INFO: drawInfo(); break;
    case S_RESET: drawReset(); break;
  }
}

// ---- кнопки: 0 — ручка, 1 — ОК, 2 — НАЗАД
struct Btn { bool st, longSent; uint8_t ev; uint16_t t; };
static Btn s_b[3];
static bool rawBtn(uint8_t i) {
  if (i == 1) return adcRead(CH_OK) < 1600;               // A7 — лише аналоговий: відпущена ≈ 4095
  return !(PINC & (i ? _BV(P_BACK) : _BV(P_ENC_SW)));
}
static void scanButtons() {
  for (uint8_t i = 0; i < 3; i++) {
    Btn& b = s_b[i];
    const bool p = rawBtn(i);
    if (p != b.st) {
      if (!past(b.t, 25)) continue;                       // брязкіт
      b.st = p; b.t = now16();
      if (p) b.longSent = false; else if (!b.longSent) b.ev = E_SHORT;
    } else if (p && !b.longSent && past(b.t, 700)) { b.longSent = true; b.ev = E_LONG; }
  }
}
static uint8_t takeBtn(uint8_t i) { const uint8_t e = s_b[i].ev; s_b[i].ev = E_NONE; return e; }

bool uiEditing() { return s_scr == S_EDIT || s_scr == S_LIMITS; }
void uiFlip(uint8_t ax, int32_t sum) { if (ax == s_limAx) s_limP1 = sum - s_limP1; }   // перший край, якщо межі саме задають

static void enterItem() {
  switch (s_item) {
    case I_LIM_F: case I_LIM_Z:
      s_limAx = s_item == I_LIM_F ? AX_F : AX_Z; s_second = false;
      motionFree(s_limAx, true);
      s_scr = S_LIMITS;
      break;
    case I_POS: g_trust = true; msg(TR("ПОЗИЦІЮ ПРИЙНЯТО", "POSITION ACCEPTED")); s_scr = S_MAIN; break;
    case I_INFO: s_scr = S_INFO; break;
    case I_RESET: s_scr = S_RESET; break;
    case I_EXIT: s_scr = S_MAIN; break;
    default: s_old = getVal(s_item); s_scr = S_EDIT;
  }
}

static void finishLimits(bool save) {
  if (save) {
    int32_t a = s_limP1, b = motionPos(s_limAx);
    if (a > b) { const int32_t t = a; a = b; b = t; }
    if (b - a < 200) { msg(TR("ЗАНАДТО БЛИЗЬКО", "TOO CLOSE")); return; }   // лишаємося: другий край — далі
    AxisCfg& c = cfg.ax[s_limAx];
    c.lo = a; c.hi = b; c.cal = 1;
    g_trust = true;
    changed();
    msg(TR("МЕЖІ ЗАПИСАНО", "LIMITS SAVED"));
  }
  motionStop(s_limAx);
  motionFree(s_limAx, false);
  s_scr = S_MENU;
}

static void jog(uint8_t ax, int8_t det, bool fast) {
  int32_t d = (int32_t)det * (int16_t)pgm_read_word(&KNOB_STEP[cfg.knob]);
  if (fast) { const uint16_t dt = now16() - s_detAt; if (dt < 30) d *= 4; else if (dt < 70) d *= 2; }   // швидко крутять — більше
  s_detAt = now16();
  motionJog(ax, d);
}

static void splashOff() { s_scr = S_MAIN; if (g_oled) screenOn(); }   // налаштувати екран удруге: щойно ввімкнений міг щось пропустити; усі рядки — наново

static void onInput(int8_t det, uint8_t eE, uint8_t eO, uint8_t eB) {
  const bool yes = eO == E_SHORT || eE == E_SHORT, no = eB == E_SHORT;
  switch (s_scr) {
    case S_SPLASH: splashOff();                           // fall through
    case S_MAIN:
      if (det) jog(s_sel, det, true);
      if (eE == E_SHORT && !cfg.mode) s_sel ^= 1;
      if (eE == E_LONG) { cfg.knob = cfg.knob == 2 ? 0 : (uint8_t)(cfg.knob + 1); changed(); }
      if (eO == E_SHORT) { s_scr = S_MENU; s_item = s_top = 0; while (!vis(s_item)) s_item++; }
      if (no) { motionStop(AX_Z); motionStop(AX_F); msg(TR("СТОП", "STOP")); }
      if (eB == E_LONG) { cfg.lock ^= 1; changed(); msg(nth(LOCK, cfg.lock)); }
      break;
    case S_MENU: {
      const int8_t st = det < 0 ? -1 : 1;
      for (; det; det = (int8_t)(det - st)) {
        uint8_t i = s_item;
        do i = (uint8_t)(i + st); while (i < NITEMS && !vis(i));
        if (i >= NITEMS) break;                           // край (0 − 1 = 255 — теж)
        s_item = i;
      }
      if (yes) enterItem(); else if (no) s_scr = S_MAIN;
      break;
    }
    case S_EDIT:
      if (det) {
        int16_t lo, hi, st;
        rangeOf(s_item, lo, hi, st);
        const int16_t v = getVal(s_item) + det * st;
        setVal(s_item, v < lo ? lo : v > hi ? hi : v);
      }
      if (yes) { if (getVal(s_item) != s_old) changed(); s_scr = S_MENU; }
      else if (no) { if (getVal(s_item) != s_old) setVal(s_item, s_old); s_scr = S_MENU; }
      break;
    case S_LIMITS:
      if (det) jog(s_limAx, det, false);
      if (yes) { if (!s_second) { s_limP1 = motionPos(s_limAx); s_second = true; } else finishLimits(true); }
      else if (no) finishLimits(false);
      break;
    case S_INFO: if (yes || no) s_scr = S_MENU; break;
    case S_RESET:
      if (eO == E_SHORT) {
        const int32_t z = motionPos(AX_Z), f = motionPos(AX_F);
        storeDefaults();
        cfg.pos[AX_Z] = z; cfg.pos[AX_F] = f;
        changed();
        driversReset(); radioBegin(); screenOn();
        msg(TR("НАЛАШТУВАННЯ СКИНУТО", "SETTINGS RESET"));
        s_scr = S_MAIN;
      } else if (no) s_scr = S_MENU;
      break;
  }
}

void uiBegin(bool updated) {
  s_fresh = updated;
  pickAxis();
  s_t0 = now16();
  frame(0);
  screenOn();
}

void uiTick() {
  if (past(s_btnAt, 5)) { s_btnAt = now16(); scanButtons(); }
  int8_t det = encTake();
  if (cfg.encInv) det = (int8_t)-det;
  const uint8_t eE = takeBtn(0), eO = takeBtn(1), eB = takeBtn(2);
  if (det || eE || eO || eB) { onInput(det, eE, eO, eB); s_redraw = true; }
  if (past(s_detAt, 1000)) s_detAt = now16() - 1000;      // щоб по колу не вийшло «щойно крутили»
  if (s_msg && past(s_msgAt, 1500)) { s_msg = nullptr; s_redraw = true; }
  if (s_scr == S_SPLASH && past(s_t0, s_fresh ? 3000 : 1800)) { splashOff(); s_redraw = true; }
  // Екран мовчить. Щойно ввімкнений він не відповідає ще до сотень мілісекунд — це не «екрана немає»: питати 10 разів на секунду
  // і почати заставку, коли оживе. Потім — раз на 2 с.
  if (!g_oled) {
    const bool sp = s_scr == S_SPLASH;
    if (past(s_probeAt, sp ? 100 : 2000)) {
      s_probeAt = now16();
      screenOn();
      if (g_oled && sp) { s_t0 = now16(); frame(0); }
    }
    return;
  }
  if (s_redraw || past(s_drawAt, 100)) { s_drawAt = now16(); s_redraw = false; draw(); }
  flushOne();
}
